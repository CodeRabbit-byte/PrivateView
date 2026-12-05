package com.privateview.video;

import com.privateview.PrivateViewClient;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.FrameGrabber;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * One independent player = one decoder thread (FFmpeg via JavaCV) + one audio line.
 * The render thread only ever calls the cheap getters/setters and consumeFrame().
 * Decoding stops automatically while the screen isn't being drawn (see touch()).
 */
public final class VideoPlayer {
    public enum State { IDLE, LOADING, PLAYING, PAUSED, ENDED, ERROR }

    public interface FrameSink { void accept(ByteBuffer rgba, int w, int h); }

    private static final Pattern DIRECT =
            Pattern.compile("(?i).*\\.(mp4|m4v|webm|mkv|mov|avi|ogv|m3u8|mpd|ts)(\\?.*)?$");

    private volatile State state = State.IDLE;
    private volatile String error = "";
    private volatile double position, duration;
    private volatile int videoW, videoH;
    private volatile boolean playing = true, loop = true, pauseWhenHidden = true;
    private volatile float gain = 1f;
    private volatile long lastTouch = System.nanoTime();
    private volatile double seekReq = -1;

    private Decoder decoder;
    private final Object frameLock = new Object();
    private ByteBuffer frameBuf;
    private int fw, fh;
    private boolean fresh;

    // ---- control (any thread) -------------------------------------------------------------
    public synchronized void open(String src, double startSec, int maxHeight, String ytdlp) {
        stopDecoder();
        state = State.LOADING; error = ""; position = startSec; duration = 0; videoW = videoH = 0;
        seekReq = startSec > 0.5 ? startSec : -1;
        decoder = new Decoder(src, maxHeight, ytdlp);
        Thread t = new Thread(decoder, "PrivateView-Decoder");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void close() { stopDecoder(); state = State.IDLE; }
    private void stopDecoder() { if (decoder != null) { decoder.stop(); decoder = null; } }
    public synchronized boolean isOpen() { return decoder != null; }

    public void setPlaying(boolean v) { playing = v; }
    public void setLoop(boolean v) { loop = v; }
    public void setPauseWhenHidden(boolean v) { pauseWhenHidden = v; }
    public void setGain(float g) { gain = Math.max(0f, g); }
    public void touch() { lastTouch = System.nanoTime(); }
    public long lastTouchNanos() { return lastTouch; }
    public void seek(double sec) { seekReq = Math.max(0, sec); }
    public void restart() { seekReq = 0; }

    public State state() { return state; }
    public String error() { return error; }
    public double position() { return position; }
    public double duration() { return duration; }
    /** Width/height of the video, or 0 if not known yet. */
    public double aspect() { return videoH > 0 ? videoW / (double) videoH : 0; }

    public String statusLine() {
        return switch (state) {
            case IDLE -> "No video loaded";
            case LOADING -> "Loading...";
            case PLAYING -> "Playing  " + videoW + "x" + videoH;
            case PAUSED -> "Paused  " + videoW + "x" + videoH;
            case ENDED -> "Finished";
            case ERROR -> "Error: " + error;
        };
    }

    /** Render thread: hands over the newest decoded RGBA frame (once). */
    public boolean consumeFrame(FrameSink sink) {
        synchronized (frameLock) {
            if (!fresh) return false;
            fresh = false;
            sink.accept(frameBuf, fw, fh);
            return true;
        }
    }

    private boolean hiddenNow() {
        return pauseWhenHidden && System.nanoTime() - lastTouch > 750_000_000L;
    }

    // ---- source resolving -------------------------------------------------------------------
    private static String resolve(String src, String ytdlp) {
        String s = src.trim();
        if (s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
        String low = s.toLowerCase();
        if (low.startsWith("http://") || low.startsWith("https://")) {
            if (DIRECT.matcher(s).matches()) return s;
            String r = viaYtDlp(s, ytdlp);
            return r != null ? r : s;
        }
        if (low.startsWith("file:")) s = Path.of(URI.create(s)).toString();
        if (!Files.isRegularFile(Path.of(s))) throw new IllegalStateException("File not found: " + s);
        return s;
    }

    /** Optional: if yt-dlp is installed it turns page links (YouTube etc.) into a direct stream URL. */
    private static String viaYtDlp(String url, String exe) {
        try {
            if (exe == null || exe.isBlank()) exe = "yt-dlp";
            Process p = new ProcessBuilder(exe, "-g", "--no-playlist",
                    "-f", "best[ext=mp4][protocol^=http]/best[protocol^=http]/best", url)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            String line;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                line = br.readLine();
            }
            if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
            return line != null && line.startsWith("http") ? line : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String friendly(Throwable t) {
        if (t instanceof IllegalStateException) return t.getMessage();
        if (t instanceof UnsatisfiedLinkError || t instanceof NoClassDefFoundError
                || t instanceof ExceptionInInitializerError)
            return "Video engine (FFmpeg) failed to load - see logs/latest.log";
        String m = String.valueOf(t.getMessage());
        if (m.contains("avformat_open_input") || m.contains("Could not open") || m.contains("No such file"))
            return "Can't open this video. Check the file, or use a direct .mp4/.webm link.";
        return "Playback error: " + (m.length() > 80 ? m.substring(0, 80) : m);
    }

    // ---- decoder thread ---------------------------------------------------------------------
    private final class Decoder implements Runnable {
        private final String src, ytdlp;
        private final int maxH;
        private volatile boolean stop;
        private volatile SourceDataLine line;
        private Thread thread;

        // clock state (decoder thread only)
        private boolean audioStarted, wallSet, wasPaused, needFrame = true, ended;
        private long audioBaseUs, linePos0, wallBase, pausedAt;
        private byte[] abuf = new byte[0];

        Decoder(String src, int maxH, String ytdlp) { this.src = src; this.maxH = maxH; this.ytdlp = ytdlp; }

        void stop() {
            stop = true;
            SourceDataLine l = line;
            if (l != null) try { l.flush(); } catch (Exception ignored) { }
            if (thread != null) thread.interrupt();
        }

        @Override public void run() {
            thread = Thread.currentThread();
            FFmpegFrameGrabber g = null;
            try {
                String url = resolve(src, ytdlp);
                g = new FFmpegFrameGrabber(url);
                g.setPixelFormat(avutil.AV_PIX_FMT_RGBA);
                g.setSampleMode(FrameGrabber.SampleMode.SHORT); // interleaved signed 16-bit (javacv 1.5.12 has no INTERLEAVED)
                g.setSampleFormat(avutil.AV_SAMPLE_FMT_S16);
                g.setAudioChannels(2);
                g.setSampleRate(44100);
                if (url.startsWith("http")) { g.setOption("reconnect", "1"); g.setOption("rw_timeout", "15000000"); }
                g.start();
                // cap decode resolution (FFmpeg's scaler does the downscale, which is fast)
                if (maxH > 0 && g.getImageHeight() > maxH) {
                    int nw = ((int) Math.round(g.getImageWidth() * (double) maxH / g.getImageHeight())) & ~1;
                    g.stop();
                    g.setImageWidth(nw); g.setImageHeight(maxH);
                    g.start();
                }
                videoW = g.getImageWidth(); videoH = g.getImageHeight();
                duration = Math.max(0, g.getLengthInTime() / 1_000_000.0);
                if (g.getAudioStream() >= 0) {
                    try {
                        AudioFormat af = new AudioFormat(44100f, 16, 2, true, false);
                        SourceDataLine l = AudioSystem.getSourceDataLine(af);
                        l.open(af, 88200);
                        line = l;
                    } catch (Exception e) {
                        PrivateViewClient.LOGGER.warn("No audio output: {}", e.toString());
                    }
                }
                mainLoop(g);
            } catch (InterruptedException ignored) {
                // normal shutdown
            } catch (Throwable t) {
                if (!stop) {
                    state = State.ERROR;
                    error = friendly(t);
                    PrivateViewClient.LOGGER.warn("Playback failed for {}", src, t);
                }
            } finally {
                SourceDataLine l = line;
                if (l != null) try { l.stop(); l.flush(); l.close(); } catch (Exception ignored) { }
                if (g != null) try { g.stop(); g.release(); } catch (Throwable ignored) { }
            }
        }

        private void mainLoop(FFmpegFrameGrabber g) throws Exception {
            int emptyLoops = 0;
            while (!stop) {
                double sr = seekReq;
                if (sr >= 0) { seekReq = -1; doSeek(g, sr); needFrame = true; }
                boolean run = playing && !hiddenNow() && !ended;
                if (!run && !needFrame) {
                    if (!wasPaused) {
                        wasPaused = true; pausedAt = System.nanoTime();
                        if (line != null && audioStarted) line.stop();
                        if (!ended) state = State.PAUSED;
                    }
                    Thread.sleep(15);
                    continue;
                }
                if (run && wasPaused) {
                    wasPaused = false;
                    if (wallSet) wallBase += System.nanoTime() - pausedAt;
                    if (line != null && audioStarted) line.start();
                }
                Frame f = g.grab();
                if (f == null) {                       // end of stream
                    if (loop && ++emptyLoops < 3) { doSeek(g, 0); needFrame = false; }
                    else if (loop) { Thread.sleep(200); emptyLoops = 0; }
                    else { ended = true; state = State.ENDED; position = duration; }
                    continue;
                }
                if (f.image != null) {
                    emptyLoops = 0;
                    long ts = f.timestamp;
                    if (!wallSet) { wallBase = System.nanoTime() - ts * 1000; wallSet = true; }
                    if (!needFrame) pace(ts);
                    publish(f);
                    position = ts / 1_000_000.0;
                    needFrame = false;
                    if (state == State.LOADING || state == State.ENDED) state = run ? State.PLAYING : State.PAUSED;
                    else if (run) state = State.PLAYING;
                } else if (f.samples != null && line != null && run) {
                    if (!audioStarted) { audioBaseUs = f.timestamp; linePos0 = line.getMicrosecondPosition(); }
                    writeAudio(f);
                    if (!audioStarted) { audioStarted = true; line.start(); }
                }
            }
        }

        private void doSeek(FFmpegFrameGrabber g, double sec) throws Exception {
            g.setTimestamp((long) (Math.max(0, sec) * 1_000_000));
            SourceDataLine l = line;
            if (l != null) { l.stop(); l.flush(); }
            audioStarted = false; wallSet = false; wasPaused = false; ended = false;
            if (state == State.ENDED) state = State.LOADING;
        }

        /** Audio is the master clock when the video has sound, otherwise the wall clock. */
        private long masterUs() {
            SourceDataLine l = line;
            if (l != null && audioStarted) return audioBaseUs + (l.getMicrosecondPosition() - linePos0);
            return (System.nanoTime() - wallBase) / 1000;
        }

        private void pace(long tsUs) throws InterruptedException {
            while (!stop) {
                long wait = tsUs - masterUs();
                if (wait <= 0) return;
                if (seekReq >= 0 || !playing || hiddenNow()) return;
                long ns = Math.min(wait * 1000, 4_000_000L);
                Thread.sleep(ns / 1_000_000L, (int) (ns % 1_000_000L));
            }
        }

        private void publish(Frame f) {
            ByteBuffer src = (ByteBuffer) f.image[0];
            int w = f.imageWidth, h = f.imageHeight, stride = f.imageStride;
            synchronized (frameLock) {
                int need = w * h * 4;
                if (frameBuf == null || frameBuf.capacity() < need)
                    frameBuf = ByteBuffer.allocateDirect(need).order(ByteOrder.nativeOrder());
                fw = w; fh = h;
                frameBuf.clear();
                for (int y = 0; y < h; y++) {
                    ByteBuffer s = src.duplicate();
                    s.limit(y * stride + w * 4).position(y * stride);
                    frameBuf.put(s);
                }
                frameBuf.flip();
                fresh = true;
            }
        }

        private void writeAudio(Frame f) {
            if (f.samples == null || f.samples.length == 0 || !(f.samples[0] instanceof ShortBuffer sb0)) return;
            ShortBuffer sb = sb0.duplicate();
            sb.rewind();
            int n = sb.remaining();
            if (abuf.length < n * 2) abuf = new byte[n * 2];
            float gn = gain;
            for (int i = 0; i < n; i++) {
                int v = Math.round(sb.get() * gn);
                v = Math.max(-32768, Math.min(32767, v));
                abuf[2 * i] = (byte) v;
                abuf[2 * i + 1] = (byte) (v >> 8);
            }
            line.write(abuf, 0, n * 2);
        }
    }
}
