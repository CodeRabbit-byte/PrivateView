package com.privateview;

import java.util.UUID;

/** One personal screen. Pure data + sizing/orientation math (no Minecraft classes). */
public class ScreenData {
    public static final float MIN_SIZE = 0.1f, MAX_SIZE = 128f;

    public enum Anchor { CENTER, BOTTOM, TOP, LEFT, RIGHT }

    public String id = UUID.randomUUID().toString();
    public String name = "Screen";
    public String world = "", dimension = "";
    public boolean wall = true;
    public double x, y, z;               // screen centre
    public float yaw, pitch;             // direction the FRONT of the screen faces (Minecraft convention)
    public float width = 4f, height = 2.25f;
    public float aspect = 16f / 9f;
    public boolean lockRatio = true;
    public Anchor anchor = Anchor.CENTER;
    public String source = "";
    public float volume = 0.8f;
    public boolean loop = true, playing = true;

    /** Unit vector pointing to the screen's right (as seen by a viewer in front of it). */
    public double[] right() {
        double yr = Math.toRadians(yaw);
        return new double[]{Math.cos(yr), 0, Math.sin(yr)};
    }

    /** Unit vector pointing up along the screen surface. */
    public double[] up() {
        double yr = Math.toRadians(yaw), pr = Math.toRadians(pitch);
        return new double[]{-Math.sin(pr) * Math.sin(yr), Math.cos(pr), Math.sin(pr) * Math.cos(yr)};
    }

    /** Unit vector pointing out of the front of the screen. */
    public double[] facing() {
        double yr = Math.toRadians(yaw), pr = Math.toRadians(pitch);
        return new double[]{-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr)};
    }

    public static float snapTo(float v, float step) {
        return step > 0 ? Math.round(v / step) * step : v;
    }

    private static float clamp(float v) {
        return Math.max(MIN_SIZE, Math.min(MAX_SIZE, v));
    }

    /**
     * Resize by width or height. With lockRatio the other side follows (and the pair is scaled
     * together if either side would leave the allowed range). The configured anchor stays fixed.
     */
    public void resize(boolean byWidth, float v, boolean snap, float step) {
        if (snap) v = snapTo(v, step);
        float w = width, h = height;
        if (lockRatio) {
            if (byWidth) { w = v; h = w / aspect; } else { h = v; w = h * aspect; }
            float s = 1f;
            if (w > MAX_SIZE) s = Math.min(s, MAX_SIZE / w);
            if (h > MAX_SIZE) s = Math.min(s, MAX_SIZE / h);
            w *= s; h *= s;
            if (w < MIN_SIZE) { float k = MIN_SIZE / w; w *= k; h *= k; }
            if (h < MIN_SIZE) { float k = MIN_SIZE / h; w *= k; h *= k; }
        } else if (byWidth) w = v; else h = v;
        applySize(clamp(w), clamp(h));
    }

    /** Set both sides at once; shifts the centre so the anchor edge stays put. */
    public void applySize(float w, float h) {
        double dw = w - width, dh = h - height;
        double[] r = right(), u = up();
        switch (anchor) {
            case BOTTOM -> shift(u, dh / 2);
            case TOP -> shift(u, -dh / 2);
            case LEFT -> shift(r, dw / 2);
            case RIGHT -> shift(r, -dw / 2);
            default -> { }
        }
        width = w; height = h;
    }

    private void shift(double[] v, double d) {
        x += v[0] * d; y += v[1] * d; z += v[2] * d;
    }

    /** Keep current width, change the ratio. */
    public void setAspectKeepWidth(float newAspect) {
        boolean l = lockRatio;
        aspect = newAspect;
        lockRatio = true;
        resize(true, width, false, 0);
        lockRatio = l;
    }
}
