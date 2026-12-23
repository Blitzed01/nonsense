package app.cyberdrop;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;

/**
 * Does the phone really draw the live blur? The calls say yes even when nothing is drawn. So: how much fine detail of the screen
 * is still there beside the cards, where only the blur and the darkening lie over it? The answer is kept for this version of the
 * phone's system, this Galaxy theme and this power mode; when one of them changes, it is looked at again.
 */
final class Proof {
    /** FROZEN: drawn, but what moves behind it stands still in it. Only the glass check finds that out. */
    static final int SHARP = -1, UNKNOWN = 0, SOFT = 1, FROZEN = 2;

    private Proof() {}

    private static String key(Context c) { return "blur: " + Build.DISPLAY + (SemBlur.saving(c) ? ", saving" : "") + ", " + SemBlur.theme(c); }

    static int known(Context c) { return Prefs.of(c).getInt(key(c), UNKNOWN); }

    static void note(Context c, int found) {
        SharedPreferences p = Prefs.of(c);
        SharedPreferences.Editor e = p.edit();
        for (String k : p.getAll().keySet()) if (k.startsWith("blur: ") && !k.startsWith("blur: " + Build.DISPLAY)) e.remove(k);        // of an older system
        e.putInt(key(c), found).apply();
    }

    /**
     * How hard the edges in part of a picture are, 0..255: steps from pixel to pixel, squared, so that one hard edge counts for more than
     * the same change spread over many pixels. Needs a picture in main memory.
     */
    static float detail(Bitmap b, Rect r) { return steps(b, r, true); }

    /** Only the steps from one row to the next. Beside a card its neon light gets weaker towards the edge of the screen, but it is the same from row to row. */
    static float rows(Bitmap b, Rect r) { return steps(b, r, false); }

    private static float steps(Bitmap b, Rect r, boolean across) {
        int w = r.width(), h = r.height();
        if (w < 2 || h < 2) return 0;
        int[] p = new int[w * h];
        b.getPixels(p, 0, w, r.left, r.top, w, h);
        long sum = 0;
        for (int y = 0; y < h - 1; y++) for (int x = 0; x < w - 1; x++) {
            int i = y * w + x, a = grey(p[i]), right = across ? a - grey(p[i + 1]) : 0, down = a - grey(p[i + w]);
            sum += right * right + down * down;
        }
        return (float) Math.sqrt(sum / ((across ? 2.0 : 1.0) * (w - 1) * (h - 1)));
    }

    /** Mean brightness of part of a picture, 0..255. */
    static float mean(Bitmap b, Rect r) {
        int w = r.width(), h = r.height();
        if (w < 1 || h < 1) return 0;
        int[] p = new int[w * h];
        b.getPixels(p, 0, w, r.left, r.top, w, h);
        long sum = 0;
        for (int c : p) sum += grey(c);
        return sum / (float) p.length;
    }

    private static int grey(int c) { return ((c >> 16 & 255) * 54 + (c >> 8 & 255) * 183 + (c & 255) * 19) >> 8; }

    /** before: detail of the bare screen, after: with the panel over it, light: what the darkening leaves of it (1 - dim). */
    static int judge(float before, float after, float light) {
        float want = before * light;            // left over if nothing were blurred
        if (want < 4) return UNKNOWN;           // a plain background says nothing: what is left there may be the panel's own light and shadows, up to 2 of them
        return after < want * .35f ? SOFT : after > want * .65f ? SHARP : UNKNOWN;
    }
}
