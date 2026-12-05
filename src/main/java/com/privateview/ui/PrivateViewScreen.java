package com.privateview.ui;

import com.privateview.*;
import com.privateview.ScreenData.Anchor;
import com.privateview.video.VideoPlayer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.Supplier;

/**
 * The PrivateView menu: a dark panel on the left. The game keeps running and the world stays
 * visible on the right, so resizing is a live preview.
 */
public class PrivateViewScreen extends Screen {
    private static final int PW = 332, X = 10, W = PW - 20, BH = 18, ROW = 21;
    private static final String[] PRESET_NAMES = {"Tiny", "Small", "Medium", "Large", "XL"};
    private static final float[] PRESET_W = {0.5f, 1.5f, 4f, 8f, 16f};
    private static final float[] STEPS = {0.0625f, 0.25f, 1f, 5f};
    private static final int[] QUALITY = {360, 480, 720, 1080};

    private enum Tab {
        CREATE("Create"), SCREENS("My Screens"), LIBRARY("Library"), SETTINGS("Settings");
        final String label;
        Tab(String l) { label = l; }
    }
    private enum Sub { SIZE, PLACE, VIDEO }

    private static Tab tab = Tab.CREATE;
    private static Sub sub = Sub.SIZE;
    private static String selectedId;
    private static int libPage = 0, presetIdx = 2, stepIdx = 1;
    private static String createSource = "";

    private record Lbl(int x, int y, String text, int color) { }
    private final List<Lbl> labels = new ArrayList<>();

    private String status = "";
    private long statusUntil;
    private boolean confirmDelete;
    private boolean ui;                         // true while we set widget values ourselves

    private SliderWidgetX wSlider, hSlider, tlSlider, yawSlider;
    private TextFieldWidget wField, hField;
    private final TextFieldWidget[] coordFields = new TextFieldWidget[3];
    private ScreenInstance videoInst;
    private int videoStatusY;

    public PrivateViewScreen() { super(Text.literal("PrivateView")); }

    // ============================================================================================
    // widget helpers
    // ============================================================================================
    private ButtonWidget btn(int x, int y, int w, String text, Runnable r) {
        ButtonWidget b = ButtonWidget.builder(Text.literal(text), bb -> r.run()).dimensions(x, y, w, BH).build();
        addDrawableChild(b);
        return b;
    }

    private ButtonWidget toggle(int x, int y, int w, Supplier<String> label, Runnable action) {
        ButtonWidget b = ButtonWidget.builder(Text.literal(label.get()), bb -> {
            action.run();
            bb.setMessage(Text.literal(label.get()));
        }).dimensions(x, y, w, BH).build();
        addDrawableChild(b);
        return b;
    }

    private TextFieldWidget field(int x, int y, int w, String init, Consumer<String> onChange) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, BH, Text.empty());
        f.setMaxLength(1024);
        f.setText(init);
        f.setChangedListener(onChange);
        addDrawableChild(f);
        return f;
    }

    private SliderWidgetX slide(int x, int y, int w, double t, DoubleFunction<String> label, DoubleConsumer change) {
        SliderWidgetX s = new SliderWidgetX(x, y, w, BH, t, label, change);
        addDrawableChild(s);
        return s;
    }

    private void label(int y, String text) { labels.add(new Lbl(X, y, text, 0xFFAAB2C0)); }

    private void say(String s) { status = s; statusUntil = System.currentTimeMillis() + 4500; }

    private static String fmt(float v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    private static Float parse(String s) {
        try { return Float.parseFloat(s.trim().replace(',', '.')); } catch (Exception e) { return null; }
    }

    private static String mmss(double sec) {
        int s = (int) Math.max(0, sec);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static String shorten(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 1) + "…"; }

    // size <-> slider position (logarithmic: fine control when small, reach when huge)
    private static double tFromSize(float s) {
        return MathHelper.clamp(Math.log(s / ScreenData.MIN_SIZE) / Math.log(ScreenData.MAX_SIZE / ScreenData.MIN_SIZE), 0, 1);
    }
    private static float sizeFromT(double t) {
        return (float) (ScreenData.MIN_SIZE * Math.pow(ScreenData.MAX_SIZE / ScreenData.MIN_SIZE, t));
    }

    private ScreenData sel() {
        List<ScreenData> l = ScreenManager.current();
        if (l.isEmpty()) return null;
        for (ScreenData d : l) if (d.id.equals(selectedId)) return d;
        selectedId = l.get(0).id;
        return l.get(0);
    }

    // ============================================================================================
    // layout
    // ============================================================================================
    @Override
    protected void init() {
        labels.clear();
        wSlider = hSlider = tlSlider = yawSlider = null;
        wField = hField = null;
        videoInst = null;
        ui = true;

        int y = 18;
        int tw = (W - 6) / 4;
        for (Tab t : Tab.values()) {
            String label = (t == tab ? "§b" : "") + t.label;
            btn(X + t.ordinal() * (tw + 2), y, tw, label, () -> { tab = t; confirmDelete = false; clearAndInit(); });
        }
        y += ROW + 2;

        switch (tab) {
            case CREATE -> buildCreate(y);
            case SCREENS -> buildScreens(y);
            case LIBRARY -> buildLibrary(y);
            case SETTINGS -> buildSettings(y);
        }

        int by = height - BH - 6;
        btn(X, by, W / 2 - 2, "Save configuration", () -> { ScreenStore.saveNow(); say("Saved."); });
        btn(X + W / 2 + 2, by, W / 2 - 2, "Close", this::close);
        ui = false;
    }

    // ---------------------------------------------------------------- CREATE
    private void buildCreate(int y) {
        label(y + 5, "Place a new screen"); y += 16;
        int half = W / 2 - 2;
        btn(X, y, half, "+ Wall Screen", () -> create(true));
        btn(X + half + 4, y, half, "+ Floating Screen", () -> create(false));
        y += ROW;
        label(y, "Wall: aim at a wall, then click.  Floating: appears in front of you."); y += 16;

        label(y + 5, "Starting size"); y += 16;
        int pw = (W - 8) / 5;
        for (int i = 0; i < 5; i++) {
            int idx = i;
            btn(X + i * (pw + 2), y, pw, (idx == presetIdx ? "§b" : "") + PRESET_NAMES[i],
                    () -> { presetIdx = idx; clearAndInit(); });
        }
        y += ROW;
        label(y, "Width " + fmt(PRESET_W[presetIdx]) + " blocks (16:9). Resize anytime in My Screens."); y += 20;

        label(y + 5, "Video (optional - file path or link)"); y += 16;
        field(X, y, W - 62, createSource, s -> createSource = s);
        btn(X + W - 60, y, 60, "Browse...", () -> {
            String p = FilePicker.pickVideo();
            if (p != null) { createSource = p; ScreenStore.addLibrary(Path.of(p).getFileName().toString(), p); clearAndInit(); }
        });
        y += ROW;
        List<ScreenStore.LibraryEntry> lib = ScreenStore.library();
        if (!lib.isEmpty()) {
            btn(X, y, W, "Pick from library...", () -> { tab = Tab.LIBRARY; clearAndInit(); });
        }
    }

    private void create(boolean wall) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ScreenData d = new ScreenData();
        d.wall = wall;
        d.world = ScreenManager.world();
        d.dimension = ScreenManager.dimension();
        d.name = (wall ? "Wall " : "Floating ") + (ScreenManager.current().size() + 1);
        d.width = PRESET_W[presetIdx];
        d.aspect = 16f / 9f;
        d.height = d.width / d.aspect;
        d.lockRatio = ScreenStore.settings().lockRatioDefault;
        d.source = createSource.trim();
        boolean ok = wall ? Placement.wall(mc, d) : Placement.floating(mc, d);
        if (!ok) { say("Look at the side of a wall block first."); return; }
        if (!d.source.isEmpty()) ScreenStore.addLibrary(libName(d.source), d.source);
        ScreenStore.add(d);
        selectedId = d.id;
        tab = Tab.SCREENS; sub = Sub.SIZE;
        clearAndInit();
        say("Created " + d.name + ". Resize it below.");
    }

    private static String libName(String src) {
        String s = src.trim();
        int q = s.indexOf('?');
        if (q > 0) s = s.substring(0, q);
        int i = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        return shorten(i >= 0 && i < s.length() - 1 ? s.substring(i + 1) : s, 40);
    }

    // ---------------------------------------------------------------- SCREENS
    private void buildScreens(int y) {
        List<ScreenData> list = ScreenManager.current();
        ScreenData d = sel();
        if (d == null) {
            label(y + 4, "No screens in this world yet.");
            label(y + 18, "Open the Create tab to place one.");
            return;
        }
        int n = list.size(), idx = list.indexOf(d);
        btn(X, y, 20, "<", () -> { selectedId = list.get((idx - 1 + n) % n).id; confirmDelete = false; clearAndInit(); });
        field(X + 22, y, W - 22 - 22 - 64, d.name, s -> { d.name = s; ScreenStore.markDirty(); });
        btn(X + W - 62 - 20, y, 20, ">", () -> { selectedId = list.get((idx + 1) % n).id; confirmDelete = false; clearAndInit(); });
        btn(X + W - 60, y, 60, confirmDelete ? "§cSure?" : "Delete", () -> {
            if (!confirmDelete) { confirmDelete = true; clearAndInit(); return; }
            confirmDelete = false;
            ScreenStore.remove(d.id);
            ScreenManager.tick(MinecraftClient.getInstance());
            selectedId = null;
            clearAndInit();
            say("Deleted.");
        });
        y += ROW;

        int sw = (W - 4) / 3;
        String[] names = {"Size", "Position", "Video"};
        for (Sub s : Sub.values()) {
            btn(X + s.ordinal() * (sw + 2), y, sw, (s == sub ? "§b" : "") + names[s.ordinal()],
                    () -> { sub = s; confirmDelete = false; clearAndInit(); });
        }
        y += ROW + 2;

        switch (sub) {
            case SIZE -> buildSize(y, d);
            case PLACE -> buildPlace(y, d);
            case VIDEO -> buildVideo(y, d);
        }
    }

    // ---- size (the important page)
    private void buildSize(int y, ScreenData d) {
        wSlider = slide(X, y, W, tFromSize(d.width), t -> "Width: " + fmt(sizeFromT(t)) + " blocks",
                t -> { if (!ui) setSize(d, true, sizeFromT(t), ScreenStore.settings().snap); });
        y += ROW;
        stepper(y, d, true); y += ROW;
        hSlider = slide(X, y, W, tFromSize(d.height), t -> "Height: " + fmt(sizeFromT(t)) + " blocks",
                t -> { if (!ui) setSize(d, false, sizeFromT(t), ScreenStore.settings().snap); });
        y += ROW;
        stepper(y, d, false); y += ROW + 2;

        int bw = (W - 4) / 3;
        toggle(X, y, bw, () -> "Ratio lock: " + (d.lockRatio ? "ON" : "OFF"), () -> {
            d.lockRatio = !d.lockRatio;
            if (d.lockRatio) d.aspect = d.width / d.height;
            ScreenStore.markDirty();
        });
        toggle(X + bw + 2, y, bw, () -> "Snap: " + (ScreenStore.settings().snap ? "1/16" : "off"), () -> {
            ScreenStore.settings().snap = !ScreenStore.settings().snap;
            ScreenStore.markDirty();
        });
        toggle(X + 2 * (bw + 2), y, bw, () -> "Anchor: " + cap(d.anchor.name()), () -> {
            d.anchor = Anchor.values()[(d.anchor.ordinal() + 1) % Anchor.values().length];
            ScreenStore.markDirty();
        });
        y += ROW;

        label(y + 5, "Quick size"); y += 15;
        int pw = (W - 8) / 5;
        for (int i = 0; i < 5; i++) {
            float w = PRESET_W[i];
            btn(X + i * (pw + 2), y, pw, PRESET_NAMES[i], () -> {
                boolean l = d.lockRatio;
                d.aspect = d.width / d.height;
                d.lockRatio = true;
                d.resize(true, w, false, 0);
                d.lockRatio = l;
                ScreenStore.markDirty();
                refreshSize(d);
            });
        }
        y += ROW;

        label(y + 5, "Set shape"); y += 15;
        int rw = (W - 6) / 4;
        String[] rn = {"Video", "16:9", "21:9", "4:3"};
        for (int i = 0; i < 4; i++) {
            int k = i;
            btn(X + i * (rw + 2), y, rw, rn[i], () -> {
                double a = switch (k) {
                    case 0 -> ScreenManager.get(d).player.aspect();
                    case 1 -> 16.0 / 9;
                    case 2 -> 21.0 / 9;
                    default -> 4.0 / 3;
                };
                if (a <= 0) { say("Video size not known yet."); return; }
                d.setAspectKeepWidth((float) a);
                ScreenStore.markDirty();
                refreshSize(d);
            });
        }
        y += ROW;
        label(y + 2, "Live preview: the screen changes in the world as you drag.");
    }

    private static String cap(String s) { return s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT); }

    private void stepper(int y, ScreenData d, boolean byWidth) {
        int bx = X;
        btn(bx, y, 36, "-1", () -> nudge(d, byWidth, -1f)); bx += 38;
        btn(bx, y, 46, "-1/16", () -> nudge(d, byWidth, -0.0625f)); bx += 48;
        int fw = W - 172;
        TextFieldWidget f = field(bx, y, fw, fmt(byWidth ? d.width : d.height), s -> {
            if (ui) return;
            Float v = parse(s);
            if (v != null && v >= ScreenData.MIN_SIZE) setSize(d, byWidth, v, false);
        });
        bx += fw + 2;
        btn(bx, y, 46, "+1/16", () -> nudge(d, byWidth, 0.0625f)); bx += 48;
        btn(bx, y, 36, "+1", () -> nudge(d, byWidth, 1f));
        if (byWidth) wField = f; else hField = f;
    }

    private void nudge(ScreenData d, boolean byWidth, float delta) {
        setSize(d, byWidth, (byWidth ? d.width : d.height) + delta, false);
    }

    private void setSize(ScreenData d, boolean byWidth, float v, boolean snap) {
        ScreenStore.Settings st = ScreenStore.settings();
        d.resize(byWidth, v, snap, st.snapStep);
        ScreenStore.markDirty();
        refreshSize(d);
    }

    private void refreshSize(ScreenData d) {
        boolean was = ui;
        ui = true;
        if (wSlider != null) wSlider.set(tFromSize(d.width));
        if (hSlider != null) hSlider.set(tFromSize(d.height));
        if (wField != null && !wField.isFocused()) wField.setText(fmt(d.width));
        if (hField != null && !hField.isFocused()) hField.setText(fmt(d.height));
        ui = was;
    }

    // ---- position / rotation
    private void buildPlace(int y, ScreenData d) {
        String[] ax = {"X", "Y", "Z"};
        for (int i = 0; i < 3; i++) {
            int k = i;
            labels.add(new Lbl(X, y + 5, ax[i], 0xFFAAB2C0));
            btn(X + 14, y, 22, "-", () -> moveAxis(d, k, -STEPS[stepIdx]));
            coordFields[i] = field(X + 38, y, W - 38 - 24, fmt((float) coord(d, i)), s -> {
                if (ui) return;
                Float v = parse(s);
                if (v != null) { setCoord(d, k, v); ScreenStore.markDirty(); }
            });
            btn(X + W - 22, y, 22, "+", () -> moveAxis(d, k, STEPS[stepIdx]));
            y += ROW;
        }
        yawSlider = slide(X, y, W, ((d.yaw % 360) + 360) % 360 / 360.0, t -> "Rotation (yaw): " + Math.round(t * 360) + "°",
                t -> { if (!ui) { d.yaw = Math.round(t * 360); ScreenStore.markDirty(); } });
        y += ROW;
        slide(X, y, W, (d.pitch + 90) / 180.0, t -> "Tilt (pitch): " + Math.round(t * 180 - 90) + "°",
                t -> { if (!ui) { d.pitch = Math.round(t * 180 - 90); ScreenStore.markDirty(); } });
        y += ROW + 2;

        int bw = (W - 4) / 3;
        toggle(X, y, bw, () -> "Step: " + fmt(STEPS[stepIdx]), () -> stepIdx = (stepIdx + 1) % STEPS.length);
        btn(X + bw + 2, y, bw, "Rotate 90°", () -> {
            d.yaw = (d.yaw + 90) % 360;
            ScreenStore.markDirty();
            if (yawSlider != null) yawSlider.set(((d.yaw % 360) + 360) % 360 / 360.0);
        });
        btn(X + 2 * (bw + 2), y, bw, "Face me", () -> {
            Placement.faceMe(MinecraftClient.getInstance(), d);
            ScreenStore.markDirty();
            clearAndInit();
        });
        y += ROW;
        btn(X, y, W, d.wall ? "Move to the wall I'm looking at" : "Move in front of me", () -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            boolean ok = d.wall ? Placement.wall(mc, d) : Placement.floating(mc, d);
            if (!ok) { say("Look at the side of a wall block."); return; }
            ScreenStore.markDirty();
            clearAndInit();
        });
        y += ROW;
        label(y + 2, d.wall ? "Wall screen: only visible from its front side." : "Floating screen: visible from both sides.");
    }

    private static double coord(ScreenData d, int i) { return i == 0 ? d.x : i == 1 ? d.y : d.z; }
    private static void setCoord(ScreenData d, int i, double v) { if (i == 0) d.x = v; else if (i == 1) d.y = v; else d.z = v; }

    private void moveAxis(ScreenData d, int i, float delta) {
        setCoord(d, i, coord(d, i) + delta);
        ScreenStore.markDirty();
        boolean was = ui;
        ui = true;
        coordFields[i].setText(fmt((float) coord(d, i)));
        ui = was;
    }

    // ---- video
    private void buildVideo(int y, ScreenData d) {
        ScreenInstance inst = ScreenManager.get(d);
        videoInst = inst;
        label(y + 5, "Video file path or link"); y += 16;
        TextFieldWidget src = field(X, y, W - 112, d.source, s -> { });
        btn(X + W - 110, y, 48, "Load", () -> loadSource(d, src.getText()));
        btn(X + W - 60, y, 60, "Browse...", () -> {
            String p = FilePicker.pickVideo();
            if (p != null) { src.setText(p); loadSource(d, p); }
        });
        y += ROW + 2;

        int bw = (W - 4) / 3;
        toggle(X, y, bw, () -> d.playing ? "Pause" : "Play", () -> {
            if (inst.player.state() == VideoPlayer.State.ENDED) { inst.player.restart(); d.playing = true; }
            else d.playing = !d.playing;
            ScreenStore.markDirty();
        });
        btn(X + bw + 2, y, bw, "Restart", () -> { inst.player.restart(); d.playing = true; ScreenStore.markDirty(); clearAndInit(); });
        toggle(X + 2 * (bw + 2), y, bw, () -> "Loop: " + (d.loop ? "ON" : "OFF"), () -> { d.loop = !d.loop; ScreenStore.markDirty(); });
        y += ROW;

        tlSlider = slide(X, y, W, 0,
                t -> mmss(t * inst.player.duration()) + " / " + mmss(inst.player.duration()),
                t -> { if (!ui && inst.player.duration() > 0) inst.player.seek(t * inst.player.duration()); });
        y += ROW;
        slide(X, y, W, d.volume, t -> "Volume: " + Math.round(t * 100) + "%",
                t -> { if (!ui) { d.volume = (float) t; ScreenStore.markDirty(); } });
        y += ROW + 4;
        videoStatusY = y;
        label(y + 40, "Local files and direct links (.mp4 .webm .m3u8) work. Page links need yt-dlp.");
    }

    private void loadSource(ScreenData d, String s) {
        d.source = s.trim();
        d.playing = true;
        ScreenManager.get(d).reload();
        if (!d.source.isEmpty()) ScreenStore.addLibrary(libName(d.source), d.source);
        ScreenStore.saveNow();
        say(d.source.isEmpty() ? "Video cleared." : "Loading video...");
    }

    // ---------------------------------------------------------------- LIBRARY
    private void buildLibrary(int y) {
        List<ScreenStore.LibraryEntry> lib = ScreenStore.library();
        ScreenData d = sel();
        label(y + 2, d == null ? "Create a screen first, then click a video to play it." : "Click a video to play it on: " + shorten(d.name, 24));
        label(y + 14, "Tip: drag & drop video files onto this window to add them.");
        y += 28;
        int per = 5, pages = Math.max(1, (lib.size() + per - 1) / per);
        libPage = MathHelper.clamp(libPage, 0, pages - 1);
        for (int i = libPage * per; i < Math.min(lib.size(), libPage * per + per); i++) {
            ScreenStore.LibraryEntry e = lib.get(i);
            btn(X, y, W - 22, shorten(e.name, 44), () -> {
                ScreenData t = sel();
                if (t == null) { say("Create a screen first."); return; }
                loadSource(t, e.source);
                say("Playing \"" + shorten(e.name, 26) + "\" on " + t.name);
            });
            btn(X + W - 20, y, 20, "x", () -> { ScreenStore.removeLibrary(e); clearAndInit(); });
            y += ROW;
        }
        if (lib.isEmpty()) { label(y + 4, "Your library is empty."); y += ROW; }
        if (pages > 1) {
            btn(X, y, 30, "<", () -> { libPage--; clearAndInit(); });
            labels.add(new Lbl(X + W / 2 - 14, y + 5, (libPage + 1) + " / " + pages, 0xFFAAB2C0));
            btn(X + W - 30, y, 30, ">", () -> { libPage++; clearAndInit(); });
            y += ROW;
        }
        y += 4;
        TextFieldWidget url = field(X, y, W - 62, "", s -> { });
        url.setPlaceholder(Text.literal("Paste a video link..."));
        btn(X + W - 60, y, 60, "Add link", () -> {
            String s = url.getText().trim();
            if (s.isEmpty()) return;
            ScreenStore.addLibrary(libName(s), s);
            clearAndInit();
        });
        y += ROW;
        btn(X, y, W, "Add video file...", () -> {
            String p = FilePicker.pickVideo();
            if (p != null) { ScreenStore.addLibrary(Path.of(p).getFileName().toString(), p); clearAndInit(); }
        });
    }

    @Override
    public void onFilesDropped(List<Path> paths) {
        int n = 0;
        for (Path p : paths) {
            String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.matches(".*\\.(mp4|m4v|mov|webm|mkv|avi)$")) {
                ScreenStore.addLibrary(p.getFileName().toString(), p.toAbsolutePath().toString());
                n++;
            }
        }
        say(n > 0 ? "Added " + n + " video(s) to the library." : "That isn't a supported video file.");
        if (tab == Tab.LIBRARY) clearAndInit();
    }

    // ---------------------------------------------------------------- SETTINGS
    private void buildSettings(int y) {
        ScreenStore.Settings s = ScreenStore.settings();
        slide(X, y, W, s.masterVolume, t -> "Master volume: " + Math.round(t * 100) + "%",
                t -> { if (!ui) { s.masterVolume = (float) t; ScreenStore.markDirty(); } });
        y += ROW;
        slide(X, y, W, (s.renderDistance - 16) / 240.0, t -> "Screen render distance: " + (16 + Math.round(t * 240 / 8) * 8) + " blocks",
                t -> { if (!ui) { s.renderDistance = 16 + (int) (Math.round(t * 240 / 8) * 8); ScreenStore.markDirty(); } });
        y += ROW;
        toggle(X, y, W, () -> "Video quality cap: " + s.maxVideoHeight + "p  (lower = lighter)", () -> {
            int i = 0;
            for (int k = 0; k < QUALITY.length; k++) if (QUALITY[k] == s.maxVideoHeight) i = k;
            s.maxVideoHeight = QUALITY[(i + 1) % QUALITY.length];
            ScreenStore.markDirty();
            say("Applies the next time a video is loaded.");
        });
        y += ROW;
        toggle(X, y, W, () -> "Hide all screens: " + (s.hideAll ? "YES" : "no"), () -> { s.hideAll = !s.hideAll; ScreenStore.markDirty(); });
        y += ROW;
        toggle(X, y, W, () -> "Pause videos nobody is looking at: " + (s.pauseHidden ? "ON" : "off"), () -> { s.pauseHidden = !s.pauseHidden; ScreenStore.markDirty(); });
        y += ROW;
        toggle(X, y, W, () -> "New screens start with ratio lock: " + (s.lockRatioDefault ? "ON" : "off"), () -> { s.lockRatioDefault = !s.lockRatioDefault; ScreenStore.markDirty(); });
        y += ROW + 2;
        label(y + 2, "yt-dlp program (optional, for YouTube-style page links)"); y += 14;
        field(X, y, W, s.ytdlp, v -> { s.ytdlp = v; ScreenStore.markDirty(); });
    }

    // ============================================================================================
    // frame
    // ============================================================================================
    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void renderBackground(DrawContext c, int mx, int my, float delta) { /* keep the world visible for live preview */ }

    @Override
    public void render(DrawContext c, int mx, int my, float delta) {
        c.fill(0, 0, PW, height, 0xE60E1015);
        c.fill(PW - 1, 0, PW, height, 0xFF3B82F6);
        c.drawText(textRenderer, "PrivateView", X, 6, 0xFF7CB4FF, true);

        if (tlSlider != null && videoInst != null && !tlSlider.isFocused() && videoInst.player.duration() > 0) {
            boolean was = ui;
            ui = true;
            tlSlider.set(videoInst.player.position() / videoInst.player.duration());
            ui = was;
        }

        super.render(c, mx, my, delta);

        for (Lbl l : labels) c.drawText(textRenderer, l.text, l.x, l.y, l.color, false);

        if (videoInst != null) {
            int col = videoInst.player.state() == VideoPlayer.State.ERROR ? 0xFFFF7B7B : 0xFFE6EAF2;
            int ly = videoStatusY;
            for (OrderedText t : textRenderer.wrapLines(Text.literal(videoInst.player.statusLine()), W)) {
                c.drawText(textRenderer, t, X, ly, col, false);
                ly += 10;
            }
        }
        if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
            c.drawText(textRenderer, shorten(status, 52), X, height - BH - 20, 0xFF9FE6A0, false);
        }
    }

    @Override
    public void close() {
        ScreenStore.saveNow();
        MinecraftClient.getInstance().setScreen(null);
    }

    // ============================================================================================
    /** Slider on a 0..1 scale with a live label and a callback; set() updates it without firing the callback. */
    private static final class SliderWidgetX extends SliderWidget {
        private final DoubleFunction<String> label;
        private final DoubleConsumer change;

        SliderWidgetX(int x, int y, int w, int h, double v, DoubleFunction<String> label, DoubleConsumer change) {
            super(x, y, w, h, Text.empty(), MathHelper.clamp(v, 0, 1));
            this.label = label;
            this.change = change;
            updateMessage();
        }

        @Override protected void updateMessage() { if (label != null) setMessage(Text.literal(label.apply(value))); }
        @Override protected void applyValue() { if (change != null) change.accept(value); }
        void set(double v) { value = MathHelper.clamp(v, 0, 1); updateMessage(); }
    }
}
