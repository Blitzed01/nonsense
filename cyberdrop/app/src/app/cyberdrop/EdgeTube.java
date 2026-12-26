package app.cyberdrop;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;

/**
 * The picture of the edge light: a tube of light along both long edges of the screen, white in the middle, its glow in the outline's colour. All drawn by
 * one shader whose numbers were measured, so there is no picture file. It is drawn anew only when its brightness changes.
 */
final class EdgeTube extends View {
    /** How far the glow reaches in, in pixels of a screen 1440 wide, like all numbers in the shader. */
    private static final float WIDE = 292;
    /**
     * d: how far from the middle of the tube. y: how far from its nearer end. The glow is a near and a far part; at the ends it goes out the softer the
     * farther it is from the tube. The tube itself is 23 wide, runs out into a point at its ends and is, like blown glass, not quite straight. card: a pane of ours that lies there (its middle and half its size) with
     * its corner and its shadow, which falls in the direction of low; it hides the light.
     */
    private static final String TEXT = """
            uniform float tall;
            uniform float k;
            uniform vec4 card;
            uniform vec2 form;
            uniform vec2 low;
            layout(color) uniform vec4 glow;
            float away(vec2 p) {
                vec2 q = abs(p) - card.zw + vec2(form.x);
                return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - form.x;
            }
            vec4 main(vec2 p) {
                p /= k;
                float d = abs(p.x - 28.0 - 0.35 * sin(p.y / 67.0) - 0.2 * sin(p.y / 14.3 + 1.0));
                float y = min(p.y - 86.8, tall - 73.6 - p.y);
                float g = 0.545 / (1.0 + d * d / 650.9) + 0.1752 * exp(-d / 188.4);
                g *= max(0.0, 1.0 - d * d / 54916.0) / (1.0 + exp((5.8 - y) / (20.1 + 0.373 * d)));
                float thin = 1.9 * exp(-y / 40.0) + 14.0 * exp(-max(y, -99.0) / 6.0);
                float r = min(d + thin, 99.0);
                float a = 1.0 - (1.0 - g) * (1.0 - 1.0 / (1.0 + exp((r - 11.14) / 2.545)));
                vec3 c = mix(glow.rgb, vec3(1.0), 1.0 - smoothstep(3.4, 10.6, d + thin * 0.5));
                float s = max(away(p - card.xy - low), 0.0) / 34.0;
                a *= clamp(away(p - card.xy) * k + 0.5, 0.0, 1.0) * (1.0 - form.y * exp(-s * s));
                return vec4(c * a, a);
            }
            """;
    /** The blue of the original light, a little paler than the outline of the same look. Any other colour is taken as it is. */
    private static final int ORIGINAL = 0xFF4BF0FF;

    /** Called once, when it has been drawn for the first time in its window. */
    Runnable drawn;
    /** One for each side. Null: refused by this phone. */
    private final RuntimeShader[] shader = new RuntimeShader[2];
    private final Paint[] paint = {new Paint(Paint.DITHER_FLAG), new Paint(Paint.DITHER_FLAG)};
    private final RectF hole = new RectF();
    private final Path out = new Path();
    private float fine = 1, level, corner, shade;
    private int colour;
    private boolean black;

    EdgeTube(Context c) {
        super(c);
        try {
            for (int i = 0; i < 2; i++) shader[i] = new RuntimeShader(TEXT);
        } catch (RuntimeException e) {          // then plain colours have to do
            Trail.add("edge shader refused: " + e.getMessage());
        }
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** line: the outline's colour. fine: pixels of this screen for one of a screen 1440 wide. */
    void take(int line, float fine) {
        this.fine = fine;
        int c = (line | 0xFF000000) == (0xFF000000 | Skin.SETS[0][0]) ? ORIGINAL : line | 0xFF000000;
        colour = c;
        for (int i = 0; i < 2 && shader[1] != null; i++) {
            shader[i].setColorUniform("glow", c);
            paint[i].setShader(shader[i]);
        }
        place();
    }

    /** Where everything is, in the pixels of the shaders. The second one draws the same turned round, and on its side both are turned by a quarter. */
    private void place() {
        invalidate();
        if (getWidth() == 0) return;
        if (shader[1] == null) plain();
        boolean wide = getWidth() > getHeight();
        float s = Math.min(getWidth(), getHeight()) / fine, l = Math.max(getWidth(), getHeight()) / fine;
        float x = hole.centerX() / fine, y = hole.centerY() / fine, w = hole.width() / fine / 2, h = hole.height() / fine / 2;
        for (int i = 0; i < 2 && shader[1] != null; i++) {
            RuntimeShader q = shader[i];
            int to = i == 0 ? 1 : -1;
            float a = wide ? y : x, b = wide ? l - x : y;
            q.setFloatUniform("k", fine);
            q.setFloatUniform("tall", l);
            if (hole.isEmpty()) q.setFloatUniform("card", -9999, -9999, 0, 0); else q.setFloatUniform("card", i == 0 ? a : s - a, i == 0 ? b : l - b, wide ? h : w, wide ? w : h);
            q.setFloatUniform("form", corner / fine, hole.isEmpty() ? 0 : shade);
            q.setFloatUniform("low", wide ? 10 * to : 0, wide ? 0 : 10 * to);
        }
    }

    /** So far from the edge, so strong, %, without a shader; the same along the tube from its end on. */
    private static final float[] AT = {0, 7, 12, 18, 20, 25, 31, 36, 38, 44, 49, 57, 73, 92, 135, 199, 263}, ENDS = {0, 50, 80, 90, 120, 180};
    private static final int[] HOW = {42, 48, 60, 82, 92, 100, 100, 92, 82, 60, 48, 37, 25, 18, 10, 4, 0}, THERE = {3, 12, 28, 80, 95, 100};

    /** Nearly the same light with plain colours, without the thin ends. */
    private void plain() {
        float l = Math.max(getWidth(), getHeight());
        int[] a = new int[AT.length], b = new int[2 * ENDS.length];
        float[] x = new float[AT.length], y = new float[2 * ENDS.length];
        for (int i = 0; i < a.length; i++) {
            a[i] = Look.alpha(HOW[i] == 100 ? 0xFFFFFFFF : colour, HOW[i] / 100f);
            x[i] = AT[i] / WIDE;
        }
        for (int i = 0; i < ENDS.length; i++) {
            b[i] = b[b.length - 1 - i] = Look.alpha(0xFF000000, THERE[i] / 100f);
            y[i] = ENDS[i] * fine / l;
            y[y.length - 1 - i] = 1 - y[i];
        }
        ComposeShader s = new ComposeShader(new LinearGradient(0, 0, WIDE * fine, 0, a, x, Shader.TileMode.CLAMP), new LinearGradient(0, 0, 0, l, b, y, Shader.TileMode.CLAMP), BlendMode.DST_IN);
        for (Paint p : paint) p.setShader(s);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { place(); }

    /** 0 dark .. 1. */
    void level(float v) {
        if (v == level) return;
        level = v;
        invalidate();
    }

    float level() { return level; }

    /** The whole screen is black behind it: for a screen that was off. */
    void black(boolean v) {
        if (v == black) return;
        black = v;
        invalidate();
    }

    boolean black() { return black; }

    /** A pane of ours that lies there, in pixels of the screen, or an empty one: it hides the light and throws its shadow on it, as if it lay above it. */
    void hole(RectF r, float corner, float shade) {
        if (hole.equals(r) && corner == this.corner && shade == this.shade) return;
        hole.set(r);
        this.corner = corner;
        this.shade = shade;
        out.reset();
        if (!r.isEmpty()) out.addRoundRect(r, corner, corner, Path.Direction.CW);
        place();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight(), n = c.save();
        if (black) c.drawColor(Color.BLACK, BlendMode.SRC);
        if (level > 0) {
            for (Paint p : paint) p.setAlpha(Math.round(255 * Math.min(1, level)));
            if (shader[1] == null && !hole.isEmpty()) c.clipOutPath(out);
            if (w > h) {                        // on its side the same two edges of the phone light up
                c.translate(w, 0);
                c.rotate(90);
            }
            int s = Math.min(w, h), l = Math.max(w, h);
            c.drawRect(0, 0, WIDE * fine, l, paint[0]);
            c.rotate(180, s / 2f, l / 2f);
            c.drawRect(0, 0, WIDE * fine, l, paint[1]);
        }
        c.restoreToCount(n);
        Runnable r = drawn;
        drawn = null;
        if (r != null) r.run();
    }
}
