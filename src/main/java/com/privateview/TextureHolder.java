package com.privateview;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * A dynamic GPU texture we stream RGBA frames into. Render thread only.
 *
 * VERSION-SENSITIVE (1.21.11 renderer rewrite): the NativeImageBackedTexture constructor and the
 * CommandEncoder.writeToTexture overload below are the two lines most likely to need a tweak.
 * See README "If the build fails".
 */
public final class TextureHolder {
    private final Identifier id;
    private NativeImageBackedTexture tex;
    private int w, h;

    public TextureHolder(String path) { this.id = Identifier.of(PrivateViewClient.MOD_ID, path); }

    public Identifier id() { return id; }

    public void upload(ByteBuffer rgba, int width, int height) {
        if (tex == null || width != w || height != h) {
            close();
            tex = new NativeImageBackedTexture(id.toString(), width, height, false);   // [A]
            MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
            w = width; h = height;
            // Optional smoother scaling for big downscales (uncomment if your build has it):
            // tex.setFilter(true, false);
        }
        RenderSystem.getDevice().createCommandEncoder().writeToTexture(                // [B]
                tex.getGlTexture(),
                rgba.duplicate().order(ByteOrder.nativeOrder()),
                NativeImage.Format.RGBA, 0, 0, 0, 0, width, height);
    }

    public void close() {
        if (tex != null) {
            MinecraftClient.getInstance().getTextureManager().destroyTexture(id);
            tex = null;
        }
        w = h = 0;
    }
}
