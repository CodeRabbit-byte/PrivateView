package com.privateview;

import net.minecraft.util.Identifier;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Small generated textures shown while a screen has no video yet (also the live outline while resizing). */
public final class Placeholders {
    public enum Kind { IDLE, LOADING, ERROR }

    private static final TextureHolder[] HOLDERS = new TextureHolder[3];
    private static final int[] BORDER = {0x3B82F6, 0xF59E0B, 0xEF4444};

    public static Identifier id(Kind k) {
        TextureHolder t = HOLDERS[k.ordinal()];
        if (t == null) {
            t = new TextureHolder("placeholder/" + k.name().toLowerCase());
            HOLDERS[k.ordinal()] = t;
            t.upload(build(BORDER[k.ordinal()]), 128, 72);
        }
        return t.id();
    }

    public static void closeAll() {
        for (int i = 0; i < HOLDERS.length; i++) {
            if (HOLDERS[i] != null) { HOLDERS[i].close(); HOLDERS[i] = null; }
        }
    }

    private static ByteBuffer build(int border) {
        int w = 128, h = 72;
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = 0x14161C;
                if (x < 3 || y < 3 || x >= w - 3 || y >= h - 3) rgb = border;
                else if (Math.abs(x * h - y * w) < w * 1.2 || Math.abs((w - 1 - x) * h - y * w) < w * 1.2) rgb = 0x1E222B;
                b.put((byte) (rgb >> 16)).put((byte) (rgb >> 8)).put((byte) rgb).put((byte) 255);
            }
        }
        b.flip();
        return b;
    }
}
