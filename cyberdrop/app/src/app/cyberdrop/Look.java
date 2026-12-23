package app.cyberdrop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Paint;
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

    /** What texts and icons with colours of their own have to be readable on. */
    static int under = PANEL;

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

    static void tint(Drawable d, int color) { d.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)); }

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

    static int alpha(int color, float a) { return color & 0xFFFFFF | Math.round((color >>> 24) * U.clamp01(a)) << 24; }

    static int mix(int a, int b, float t) {
        return Color.argb(Math.round(U.lerp(a >>> 24, b >>> 24, t)), Math.round(U.lerp(a >> 16 & 255, b >> 16 & 255, t)),
                Math.round(U.lerp(a >> 8 & 255, b >> 8 & 255, t)), Math.round(U.lerp(a & 255, b & 255, t)));
    }
}
