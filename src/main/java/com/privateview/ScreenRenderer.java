package com.privateview;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Draws every screen as a textured quad in the world, on the client only (no entities, no blocks,
 * nothing the server or other players can see). Screens that are out of range, behind you, or
 * viewed from behind a wall are skipped and, because they are not "touched", their decoders pause.
 *
 * VERSION-SENSITIVE: the event, context accessors, Camera#getCameraPos and RenderLayer factory
 * names are the places that can differ in 1.21.11. See README "If the build fails".
 */
public final class ScreenRenderer {

    public static void render(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return;
        ScreenStore.Settings st = ScreenStore.settings();
        if (st.hideAll) return;
        List<ScreenData> list = ScreenManager.current();
        if (list.isEmpty()) return;

        Camera cam = mc.gameRenderer.getCamera();
        Vec3d cp = cam.getCameraPos();                                               // [C]
        Vec3d look = Vec3d.fromPolar(cam.getPitch(), cam.getYaw());
        double vfov = Math.toRadians(mc.options.getFov().getValue());
        double aspect = mc.getWindow().getFramebufferWidth() / (double) Math.max(1, mc.getWindow().getFramebufferHeight());
        double th = Math.tan(vfov / 2), tw = th * aspect;
        double diag = Math.atan(Math.hypot(th, tw));                                 // half-angle to the screen corner

        MatrixStack ms = ctx.matrices();
        for (ScreenData d : list) {
            double dx = d.x - cp.x, dy = d.y - cp.y, dz = d.z - cp.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double r = 0.5 * Math.hypot(d.width, d.height);
            if (dist > st.renderDistance + r) continue;

            if (d.wall) {                                                            // wall screens: front side only
                double[] f = d.facing();
                if (-(f[0] * dx + f[1] * dy + f[2] * dz) <= 0) continue;
            }
            if (dist > r) {                                                          // cheap view-cone test
                double dot = (look.x * dx + look.y * dy + look.z * dz) / dist;
                double ang = Math.acos(MathHelper.clamp(dot, -1, 1));
                if (ang > diag + Math.asin(Math.min(1, r / dist))) continue;
            }

            ScreenInstance inst = ScreenManager.get(d);
            Identifier tex = inst.prepare();
            float fall = dist <= 8 ? 1f : (float) MathHelper.clamp(1 - (dist - 8) / 40, 0, 1);
            inst.player.setGain(st.masterVolume * d.volume * fall);

            ms.push();
            ms.translate(dx, dy, dz);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-d.yaw));
            ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(d.pitch));
            quad(ctx, ms, tex, d.width / 2f, d.height / 2f);
            ms.pop();
        }
    }

    private static void quad(WorldRenderContext ctx, MatrixStack ms, Identifier tex, float hw, float hh) {
        VertexConsumer vc = ctx.consumers().getBuffer(RenderLayers.entityCutoutNoCull(tex));   // [D]
        Matrix4f m = ms.peek().getPositionMatrix();
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        int ov = OverlayTexture.DEFAULT_UV;
        // Constant "up" normal keeps the brightness the same from every angle.
        vc.vertex(m, -hw, -hh, 0).color(255, 255, 255, 255).texture(0, 1).overlay(ov).light(light).normal(0, 1, 0);
        vc.vertex(m,  hw, -hh, 0).color(255, 255, 255, 255).texture(1, 1).overlay(ov).light(light).normal(0, 1, 0);
        vc.vertex(m,  hw,  hh, 0).color(255, 255, 255, 255).texture(1, 0).overlay(ov).light(light).normal(0, 1, 0);
        vc.vertex(m, -hw,  hh, 0).color(255, 255, 255, 255).texture(0, 0).overlay(ov).light(light).normal(0, 1, 0);
    }
}
