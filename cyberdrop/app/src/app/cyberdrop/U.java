package app.cyberdrop;

/**
 * Sizes. The design is written in the OnePlus 8T's own pixels (1080 wide, 2.625 px per dp) and scaled to this screen,
 * so it keeps the 8T's proportions whatever density or "minimum width" is set on the phone.
 */
final class U {
    static final float DP = 2.625f;
    /** Pixels of this screen for one pixel of the 8T. */
    static float k = 1f;

    private U() {}

    static void fit(int width, int height, int percent) {
        float side = Math.min(width, height);
        // Lying down, two rows of tiles have to fit the short side.
        k = side / 1080f * percent / 100f * (width > height ? .85f : 1f);
        if (!(k > .05f)) k = .05f;
    }

    /** 8T pixels to pixels, exact. */
    static float f(float v) { return v * k; }
    /** 8T pixels to whole pixels. */
    static int px(float v) { return Math.round(v * k); }
    /** 8T dp to pixels, exact. */
    static float dp(float v) { return v * DP * k; }
    /** 8T dp to whole pixels. */
    static int idp(float v) { return Math.round(v * DP * k); }

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    static float clamp(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }
    static float clamp01(float v) { return clamp(v, 0f, 1f); }
    /** 0..1 with a soft beginning and end. */
    static float smooth(float t) { return t * t * (3 - 2 * t); }
    /** Where v lies between a and b, as 0..1. */
    static float part(float v, float a, float b) { return clamp01((v - a) / (b - a)); }
}
