package com.privateview;

import net.minecraft.client.MinecraftClient;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;

/** Where new / moved screens go. */
public final class Placement {

    /** Put the screen flat on the wall block face the player is looking at. Returns false if not looking at a wall. */
    public static boolean wall(MinecraftClient mc, ScreenData d) {
        if (mc.player == null) return false;
        HitResult hr = mc.player.raycast(24.0, 1.0f, false);
        if (hr.getType() != HitResult.Type.BLOCK) return false;
        BlockHitResult bhr = (BlockHitResult) hr;
        Direction side = bhr.getSide();
        if (side.getAxis().isVertical()) return false;
        Vec3d p = bhr.getPos();
        Vec3i n = side.getVector();
        d.wall = true;
        d.x = p.x + n.getX() * 0.01;     // 1 cm off the wall so it never z-fights
        d.y = p.y;
        d.z = p.z + n.getZ() * 0.01;
        d.pitch = 0;
        d.yaw = (float) Math.toDegrees(Math.atan2(-n.getX(), n.getZ()));
        ScreenStore.Settings st = ScreenStore.settings();
        if (st.snap) {                   // snap the centre to the 1/16 block grid along the wall
            d.y = ScreenData.snapTo((float) d.y, st.snapStep);
            if (n.getX() == 0) d.x = ScreenData.snapTo((float) d.x, st.snapStep);
            if (n.getZ() == 0) d.z = ScreenData.snapTo((float) d.z, st.snapStep);
        }
        return true;
    }

    /** Float the screen in front of the player, facing them. */
    public static boolean floating(MinecraftClient mc, ScreenData d) {
        if (mc.player == null) return false;
        Vec3d eye = mc.player.getEyePos();
        Vec3d look = mc.player.getRotationVec(1f);
        double dist = Math.max(3.0, d.width * 0.9);
        d.wall = false;
        d.x = eye.x + look.x * dist;
        d.y = eye.y;
        d.z = eye.z + look.z * dist;
        d.yaw = mc.player.getYaw() + 180f;
        d.pitch = 0;
        return true;
    }

    /** Turn a floating screen to face the player. */
    public static void faceMe(MinecraftClient mc, ScreenData d) {
        if (mc.player == null) return;
        double dx = mc.player.getX() - d.x, dz = mc.player.getZ() - d.z;
        d.yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
    }
}
