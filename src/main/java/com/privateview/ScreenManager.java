package com.privateview;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Which screens belong to the world/dimension the player is in, and their runtime instances. */
public final class ScreenManager {
    private static final Map<String, ScreenInstance> MAP = new HashMap<>();
    private static String world = "", dim = "";
    private static List<ScreenData> cur = List.of();

    public static String world() { return world; }
    public static String dimension() { return dim; }
    public static List<ScreenData> current() { return cur; }

    public static ScreenInstance get(ScreenData d) {
        return MAP.computeIfAbsent(d.id, k -> new ScreenInstance(d));
    }

    public static void tick(MinecraftClient c) {
        if (c.world == null || c.player == null) {
            if (!MAP.isEmpty()) unloadAll();
            cur = List.of();
            return;
        }
        world = worldKey(c);
        dim = c.world.getRegistryKey().getValue().toString();
        cur = ScreenStore.screensFor(world, dim);
        MAP.entrySet().removeIf(e -> {
            boolean live = ScreenStore.contains(e.getKey());
            if (!live) e.getValue().dispose();
            return !live;
        });
        long now = System.nanoTime();
        for (ScreenInstance i : MAP.values()) i.idleCheck(now);
        ScreenStore.tickSave();
    }

    private static String worldKey(MinecraftClient c) {
        if (c.isInSingleplayer() && c.getServer() != null)
            return "sp:" + c.getServer().getSaveProperties().getLevelName();
        ServerInfo si = c.getCurrentServerEntry();
        return si != null ? "mp:" + si.address : "other";
    }

    public static void unloadAll() {
        for (ScreenInstance i : MAP.values()) i.dispose();
        MAP.clear();
        Placeholders.closeAll();
    }
}
