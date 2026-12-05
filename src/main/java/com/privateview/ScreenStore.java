package com.privateview;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Local-only persistence: config/privateview/screens.json. Nothing here ever touches the network. */
public final class ScreenStore {
    public static class LibraryEntry { public String name = ""; public String source = ""; }

    public static class Settings {
        public float masterVolume = 1f;
        public int renderDistance = 64;
        public int maxVideoHeight = 720;
        public boolean hideAll = false;
        public boolean pauseHidden = true;
        public boolean snap = true;
        public float snapStep = 0.0625f;
        public boolean lockRatioDefault = true;
        public String ytdlp = "yt-dlp";
    }

    public static class Config {
        public List<ScreenData> screens = new ArrayList<>();
        public List<LibraryEntry> library = new ArrayList<>();
        public Settings settings = new Settings();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Config cfg = new Config();
    private static long dirtyAt = 0;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("privateview").resolve("screens.json");
    }

    public static void load() {
        Path f = file();
        if (!Files.exists(f)) return;
        try (Reader r = Files.newBufferedReader(f)) {
            Config c = GSON.fromJson(r, Config.class);
            if (c != null) {
                if (c.screens == null) c.screens = new ArrayList<>();
                if (c.library == null) c.library = new ArrayList<>();
                if (c.settings == null) c.settings = new Settings();
                cfg = c;
            }
        } catch (Exception e) {
            PrivateViewClient.LOGGER.warn("Could not read screens.json, starting fresh", e);
        }
    }

    public static synchronized void saveNow() {
        dirtyAt = 0;
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("screens.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp)) { GSON.toJson(cfg, w); }
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            PrivateViewClient.LOGGER.warn("Could not save screens.json", e);
        }
    }

    /** Called often while sliders move; the actual write is debounced. */
    public static void markDirty() { if (dirtyAt == 0) dirtyAt = System.currentTimeMillis(); }

    public static void tickSave() {
        if (dirtyAt != 0 && System.currentTimeMillis() - dirtyAt > 1000) saveNow();
    }

    public static Settings settings() { return cfg.settings; }
    public static List<LibraryEntry> library() { return cfg.library; }

    public static List<ScreenData> screensFor(String world, String dim) {
        List<ScreenData> out = new ArrayList<>();
        for (ScreenData d : cfg.screens) if (world.equals(d.world) && dim.equals(d.dimension)) out.add(d);
        return out;
    }

    public static boolean contains(String id) {
        for (ScreenData d : cfg.screens) if (d.id.equals(id)) return true;
        return false;
    }

    public static void add(ScreenData d) { cfg.screens.add(d); saveNow(); }
    public static void remove(String id) { cfg.screens.removeIf(d -> d.id.equals(id)); saveNow(); }

    public static void addLibrary(String name, String source) {
        for (LibraryEntry e : cfg.library) if (e.source.equals(source)) return;
        LibraryEntry e = new LibraryEntry();
        e.name = name; e.source = source;
        cfg.library.add(e);
        saveNow();
    }

    public static void removeLibrary(LibraryEntry e) { cfg.library.remove(e); saveNow(); }
}
