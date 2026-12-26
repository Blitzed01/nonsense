package app.cyberdrop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/** Colours of the Cyberpunk theme, OnePlus Sans, the icons and the motion curves. */
final class Look {
    static final int CYAN = 0xFF00F0FF, YELLOW = 0xFFFCEE0A, PANEL = 0xFF1B1D1F, BETWEEN = 0xFF323435;
    static final int TEXT = 0xD8FFFFFF, TEXT2 = 0x89FFFFFF, STATUS = 0xB2FFFFFF, RED = 0xFFC41442;
    static final int TILE_RING = 0xFF3E6C70, TILE_ICON_ON = 0xD8000000, TILE_ICON_OFF = CYAN, TILE_ICON_NONE = 0xFF275358;
    static final int TRACK = 0x1EFFFFFF, PRESS = 0x30FFFFFF;
    static final int NOTE_TITLE = 0xDDFFFFFF, NOTE_TEXT = 0xB2FFFFFF;
    /** The same on glass, where thin grey writing is harder to read; and the empty part of a progress bar there. */
    static final int GLASS_TITLE = 0xEDFFFFFF, GLASS_TEXT = 0xD1FFFFFF, GLASS_TRACK = 0x4EFFFFFF;

    static final Interpolator STANDARD = new PathInterpolator(.4f, 0f, .3f, 1f), AUXILIARY = new PathInterpolator(.33f, 0f, .67f, 1f), EASE = new PathInterpolator(.05f, .7f, .1f, 1f);

    private static Typeface light, regular, medium;

    private Look() {}

    static Typeface light(Context c) { return light != null ? light : (light = font(c, R.font.ops_light, "sans-serif-light")); }
    static Typeface regular(Context c) { return regular != null ? regular : (regular = font(c, R.font.ops_regular, "sans-serif")); }
    static Typeface medium(Context c) { return medium != null ? medium : (medium = font(c, R.font.ops_medium, "sans-serif-medium")); }

    private static Typeface font(Context c, int id, String or) {
        try {
            return c.getResources().getFont(id);
        } catch (Resources.NotFoundException e) {
            return Typeface.create(or, Typeface.NORMAL);
        }
    }

    /** A private copy of an icon, drawn in one colour. */
    static Drawable icon(Context c, int id, int color) {
        Drawable d = c.getResources().getDrawable(id, null).mutate();
        tint(d, color);
        return d;
    }

    static void tint(Drawable d, int color) {
        int at = (color * 0x9E3779B1) >>> 26, i = 0;
        while (i < 3 && dyes[at + i] != null && dyes[at + i].color != color) i++;         // colours that would share a place lie next to each other
        Dye f = dyes[at + i];
        if (f == null || f.color != color) dyes[at + i] = f = new Dye(color);
        d.setColorFilter(f.filter);
    }

    /** One filter for all icons of a colour: while a slider is dragged most colours stay what they are, and nothing new is made for them. */
    private static final class Dye {
        final int color;
        final PorterDuffColorFilter filter;

        Dye(int color) {
            this.color = color;
            filter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
    }
    private static final Dye[] dyes = new Dye[64 + 3];

    /**
     * What is lit and what has the icons' colour, as both can be read on one piece of ground. That depends on how bright it is behind the glass there, so it is
     * worked out when the look, the ground or that brightness changes, and never while drawing.
     */
    static final class Ink {
        /** lit: for lines and words; what is filled with it asks Skin.face() and Skin.rim(). */
        int lit = YELLOW, icon = CYAN;
        private Skin skin;
        private boolean glass, gives;
        private int on, body;
        private float behind = -1;

        /** on: the kind of glass an icon lies on; body: its own colour. True: one of the two colours is another one now. */
        boolean on(Skin s, boolean glass, int on, int body) {
            skin = s;
            this.glass = glass;
            this.on = on;
            this.body = body;
            float worst = worst();
            gives = glass && (s.drawn(Skin.LIT, lies(), body, worst) != s.lit || s.drawn(Skin.ICON, on, body, worst) != s.icon);
            if (behind < 0 || !gives) behind = worst;
            return work();
        }

        boolean on(Skin s, boolean glass, int on) { return on(s, glass, on, s.body); }

        /** A lit tile is no glass that could be dyed: it lies on the card. */
        private int lies() { return on == Skin.TILE ? Skin.CARD : on; }
        /** Where writing is hardest to read: white over a white app, black over a black one. */
        private float worst() { return skin.plain(on, body) == 0xFF000000 ? 0 : 1; }

        /** Looks how bright it is behind this part of the screen. True: that makes one of the colours another one. */
        boolean behind(Glass g, float l, float t, float r, float b) {
            if (!gives) return false;           // it can be read whatever lies behind: so it is with the original's colours
            float v = g.light(l, t, r, b, worst() == 1);
            if (v == behind) return false;
            behind = v;
            return work();
        }

        private boolean work() {
            int a = lit, b = icon;
            lit = glass ? skin.drawn(Skin.LIT, lies(), body, behind) : full(Skin.LIT);
            icon = glass ? skin.drawn(Skin.ICON, on, body, behind) : full(Skin.ICON);
            return a != lit || b != icon;
        }

        private int full(int which) {
            if (body == skin.body || !skin.glassy) return skin.solid(which, lies());
            return NoteCard.Contrast.readable(which == Skin.LIT ? skin.lit : skin.icon, body, which == Skin.LIT ? Skin.SIGN : Skin.WORDS);
        }
    }

    /** The corner of a small box: as on the 8T where the cards have the 8T's, and with theirs less or more. high: of the box. */
    static float corner(Skin s, float dp, float high) { return Math.min(U.dp(dp) * s.round / 33, high / 2); }

    /** The outline of a tile as a path around 0, 0, or false: a circle or a box with even corners, see tile(). */
    static boolean shape(Path p, int shape, float r) {
        p.rewind();
        if (shape == 3) {                       // both as in OxygenOS, in a box of 100
            p.moveTo(0, -r);
            p.cubicTo(-.8f * r, -r, -r, -.8f * r, -r, 0);
            p.cubicTo(-r, .8f * r, -.8f * r, r, 0, r);
            p.cubicTo(.8f * r, r, r, .8f * r, r, 0);
            p.cubicTo(r, -.8f * r, .8f * r, -r, 0, -r);
            p.close();
        } else if (shape == 4) {
            float k = DROP * r;
            p.addRoundRect(-r, -r, r, r, new float[] {r, r, r, r, k, k, r, r}, Path.Direction.CW);
        }
        return shape >= 3;
    }

    /** The corner of a tile so large: round, a little round, or none. */
    static float tile(int shape, float r) { return shape == 1 ? DROP * r : shape == 2 ? 0 : r; }
    /** The small corner of the rounded square and of the drop: 12 of 100, which is this share of half of it. */
    static final float DROP = .24f;

    static Paint fill(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        return p;
    }

    static Paint line(int color, float width) {
        Paint p = fill(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        return p;
    }

    /** A round knob in what is lit; p has that colour, as Skin.drawn() says, and its opacity. It is filled with the chosen colour and has a ring in this one where they differ, see Skin.face(). */
    static void knob(Canvas c, float x, float y, float r, Skin s, Paint p) {
        int lit = p.getColor(), rim = s.rim(lit | 0xFF000000);
        if (rim == 0) {
            c.drawCircle(x, y, r, p);
            return;
        }
        float w = Math.min(U.f(s.rimWidth), r / 2);
        p.setColor(s.face() & 0xFFFFFF | lit & 0xFF000000);
        c.drawCircle(x, y, r - w / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setColor(lit);
        c.drawCircle(x, y, r - w / 2, p);
        p.setStyle(Paint.Style.FILL);
    }

    static int alpha(int color, float a) { return color & 0xFFFFFF | Math.round((color >>> 24) * U.clamp01(a)) << 24; }

    static int mix(int a, int b, float t) {
        return Color.argb(Math.round(U.lerp(a >>> 24, b >>> 24, t)), Math.round(U.lerp(a >> 16 & 255, b >> 16 & 255, t)),
                Math.round(U.lerp(a >> 8 & 255, b >> 8 & 255, t)), Math.round(U.lerp(a & 255, b & 255, t)));
    }
}
