package com.privateview;

import com.privateview.video.VideoPlayer;
import net.minecraft.util.Identifier;

import java.util.Objects;

/** Runtime side of a ScreenData: its own player and texture. Created lazily, freed when long unseen. */
public final class ScreenInstance {
    private static int counter = 0;

    public final ScreenData data;
    public final VideoPlayer player = new VideoPlayer();
    private final TextureHolder video = new TextureHolder("screen/" + (counter++));
    private boolean hasFrame;
    private String loadedSource, parkedSource = "";
    private double resumeSec;

    public ScreenInstance(ScreenData data) { this.data = data; }

    /** Force the source to be opened again from the start (after the source or file changed). */
    public void reload() {
        player.close();
        loadedSource = null; parkedSource = ""; resumeSec = 0; hasFrame = false;
    }

    /** Render thread, called only for screens that are actually drawn this frame. */
    public Identifier prepare() {
        ScreenStore.Settings st = ScreenStore.settings();
        player.touch();
        player.setPauseWhenHidden(st.pauseHidden);
        String src = data.source == null ? "" : data.source.trim();
        if (!Objects.equals(src, loadedSource)) {
            boolean resume = src.equals(parkedSource);
            if (!resume) hasFrame = false;
            loadedSource = src;
            if (src.isEmpty()) player.close();
            else player.open(src, resume ? resumeSec : 0, st.maxVideoHeight, st.ytdlp);
        }
        player.setPlaying(data.playing);
        player.setLoop(data.loop);
        if (player.consumeFrame(video::upload)) hasFrame = true;
        if (hasFrame && player.state() != VideoPlayer.State.ERROR) return video.id();
        if (src.isEmpty()) return Placeholders.id(Placeholders.Kind.IDLE);
        return Placeholders.id(player.state() == VideoPlayer.State.ERROR
                ? Placeholders.Kind.ERROR : Placeholders.Kind.LOADING);
    }

    /** Tick: free decoder + audio for screens nobody has looked at for a while (position is remembered). */
    public void idleCheck(long nowNanos) {
        if (loadedSource != null && !loadedSource.isEmpty() && player.isOpen()
                && nowNanos - player.lastTouchNanos() > 30_000_000_000L) {
            resumeSec = player.position();
            parkedSource = loadedSource;
            player.close();
            loadedSource = null;
        }
    }

    public void dispose() {
        player.close();
        video.close();
    }
}
