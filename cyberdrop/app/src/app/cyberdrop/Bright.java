package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Display;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * How bright the screen is behind a piece of glass, and of what colour. For that the service takes one picture of the screen, makes it small at once,
 * works out a few numbers and throws it away: nothing of it is shown, kept or written down. Whatever goes wrong, nobody hears anything and the careful value stays.
 */
final class Bright {
    /** One place on the screen: the mean of its colours as they are stored, 0..1. */
    static final class Seen {
        /** False: black all over, as protected apps are in a picture, or not on the screen. The rest is 0 then. */
        final boolean known;
        /** light: .2126 r + .7152 g + .0722 b. spot: the same where it is brightest, over a spot as large as an icon; that much it is at most behind one, for the glass is soft. */
        final float r, g, b, light, spot;

        Seen(boolean known, float r, float g, float b, float spot) {
            this.known = known;
            this.r = r;
            this.g = g;
            this.b = b;
            light = .2126f * r + .7152f * g + .0722f * b;
            this.spot = spot;
        }

        /**
         * What glass over it goes by, curve as in Skin.curve(): the mean. But where that would let its brightest spot come out lighter than a white app does under the careful
         * glass, just so much more that it does not, or an icon over the white half of an app could not be read. What lies there may change while the glass stands,
         * so never the very darkest. Not known: 1, the careful value.
         */
        float behind(float curve) { return !known ? 1 : U.clamp01(Math.max(Math.max(LEAST, light), curve <= 0 ? 0 : (spot * (1 + curve) - 1) / curve)); }

        /** And what the colours on that glass go by: the brightness for which it would be made so that it looks as this one does over the brightest spot. */
        float ink(float curve) {
            if (!known) return 1;
            float through = Math.max(LEAST, spot) / (1 + curve * behind(curve));
            return curve * through >= 1 ? 1 : Math.min(1, through / (1 - curve * through));
        }
        int color() { return Color.rgb(r, g, b); }
    }

    /** What the phone does here. Tests put their own in its place, there is no screen to take a picture of. */
    interface Phone {
        boolean able(AccessibilityService s);
        void take(AccessibilityService s, Executor on, AccessibilityService.TakeScreenshotCallback c);
        /** A sixteenth as wide, in main memory. */
        Bitmap small(HardwareBuffer b, ColorSpace c) throws Exception;
    }

    static Phone phone = new Phone() {
        @Override public boolean able(AccessibilityService s) { return Shot.able(s); }
        @Override public void take(AccessibilityService s, Executor on, AccessibilityService.TakeScreenshotCallback c) { s.takeScreenshot(Display.DEFAULT_DISPLAY, on, c); }
        @Override public Bitmap small(HardwareBuffer b, ColorSpace c) throws Exception {
            Bitmap big = Bitmap.wrapHardwareBuffer(b, c);
            if (big == null) throw new IllegalStateException("no bitmap");
            try {
                return shrunk(big, Shot::render);
            } finally {
                big.recycle();
            }
        }
    };

    static final float LEAST = .2f;
    /** Android refuses a second picture within 333 ms; an answer later than LATE is of no use any more. */
    private static final int GAP = 340, LATE = 800;
    /** So much of a place has to be black to count as protected. */
    private static final float BLACK = .98f;
    /** The small picture is half as wide so many times over; and so many icons stand side by side on the screen. */
    private static final int HALVES = 4, ICONS = 16;
    /** One line each in the report, for as long as this process lives: how long it took, what went wrong. */
    private static volatile boolean told, failed;

    /** So many milliseconds until the phone may be asked again, 0: now. */
    static long soon() {
        long since = SystemClock.uptimeMillis() - Shot.asked;
        return Shot.asked != 0 && since >= 0 && since < GAP ? GAP - since : 0;
    }

    /**
     * Asks how it looks at these places (pixels of the screen) just now. Main thread; got comes on it too, at most once, and not at all when the phone refuses, when it
     * takes too long or something fails. wanted: somebody still waits for it, asked on any thread. False: the phone cannot be asked now, and nothing happens.
     */
    static boolean ask(AccessibilityService s, Handler work, Handler main, Rect screen, BooleanSupplier wanted, Consumer<Seen[]> got, Rect... where) {
        try {
            if (soon() > 0 || !phone.able(s)) return false;
            long t0 = SystemClock.uptimeMillis();
            Shot.asked = t0;                // the dropdown's own pictures count as well, see Shot
            boolean wide = screen.width() > screen.height();
            Rect all = new Rect(screen);
            Rect[] places = new Rect[where.length];
            for (int i = 0; i < places.length; i++) places[i] = new Rect(where[i]);
            // a thread that has ended takes nothing any more, but the picture has to be given back in any case
            phone.take(s, r -> { if (!work.post(r)) r.run(); }, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                    long t1 = SystemClock.uptimeMillis();
                    Bitmap b = null;
                    try (HardwareBuffer h = r.getHardwareBuffer()) {
                        if (!wanted.getAsBoolean() || t1 - t0 > LATE) return;
                        b = phone.small(h, r.getColorSpace());
                        if (b.getWidth() > b.getHeight() != wide) return;           // the phone was turned just now
                        Seen[] v = new Seen[places.length];
                        for (int i = 0; i < v.length; i++) v[i] = mean(b, all, places[i]);
                        long t2 = SystemClock.uptimeMillis();
                        if (!told) Trail.add("brightness behind: known after " + (t1 - t0) + " + " + (t2 - t1) + " ms");
                        told = true;
                        main.post(() -> { if (SystemClock.uptimeMillis() - t0 <= LATE && wanted.getAsBoolean()) got.accept(v); });
                    } catch (Throwable e) {
                        fails(e.toString());
                    } finally {
                        if (b != null) b.recycle();
                    }
                }

                @Override public void onFailure(int code) { fails("refused, " + code); }
            });
            return true;
        } catch (RuntimeException | LinkageError e) {
            fails(e.toString());
            return false;
        }
    }

    private static void fails(String why) {
        if (!failed) Trail.add("brightness behind: " + why);
        failed = true;
    }

    /** b: the whole screen, made small. */
    static Seen mean(Bitmap b, Rect screen, Rect at) {
        float x = b.getWidth() / (float) screen.width(), y = b.getHeight() / (float) screen.height();
        int l = Math.max(0, (int) ((at.left - screen.left) * x)), t = Math.max(0, (int) ((at.top - screen.top) * y));
        int w = Math.min(b.getWidth(), (int) Math.ceil((at.right - screen.left) * x)) - l, h = Math.min(b.getHeight(), (int) Math.ceil((at.bottom - screen.top) * y)) - t;
        if (w <= 0 || h <= 0) return new Seen(false, 0, 0, 0, 0);
        int[] p = new int[w * h];
        b.getPixels(p, 0, w, l, t, w, h);
        long red = 0, green = 0, blue = 0;
        int black = 0;
        for (int c : p) {
            if ((c & 0xFFFFFF) == 0) black++;
            red += c >> 16 & 255;
            green += c >> 8 & 255;
            blue += c & 255;
        }
        float n = p.length * 255f;
        if (black >= p.length * BLACK) return new Seen(false, 0, 0, 0, 0);
        // what is only partly in this place does not count for its brightest spot
        int x0 = (at.left - screen.left) * x > l ? 1 : 0, y0 = (at.top - screen.top) * y > t ? 1 : 0;
        int x1 = (at.right - screen.left) * x < l + w ? w - 1 : w, y1 = (at.bottom - screen.top) * y < t + h ? h - 1 : h;
        int side = Math.max(1, Math.round(Math.min(b.getWidth(), b.getHeight()) / (float) ICONS));
        return new Seen(true, red / n, green / n, blue / n, x0 < x1 && y0 < y1 ? spot(p, w, x0, y0, x1, y1, side) : spot(p, w, 0, 0, w, h, side));
    }

    /** The brightest mean of all squares with this side in there. A place that is narrower: over its whole width. */
    private static float spot(int[] p, int w, int l, int t, int r, int b, int side) {
        int n = r - l, m = b - t, x = Math.min(side, n), y = Math.min(side, m);
        long[] sum = new long[(n + 1) * (m + 1)];           // of all above and to the left
        long most = 0;
        for (int i = 1; i <= m; i++) for (int j = 1; j <= n; j++) {
            int c = p[(t + i - 1) * w + l + j - 1], at = i * (n + 1) + j;
            sum[at] = sum[at - 1] + sum[at - n - 1] - sum[at - n - 2] + 2126 * (c >> 16 & 255) + 7152 * (c >> 8 & 255) + 722 * (c & 255);
            if (i >= y && j >= x) most = Math.max(most, sum[at] - sum[at - x] - sum[at - y * (n + 1)] + sum[at - y * (n + 1) - x]);
        }
        return most / (2550000f * x * y);
    }

    /**
     * Made on the graphics chip, 18 MB would take too long to read. Half as large again and again, each dot the mean of 2 x 2. Not with a shader: that would hold on to
     * the full picture until Java next clears its memory, which in a process that sleeps may be hours; a drawing lets go of it as soon as it is thrown away.
     */
    static Bitmap shrunk(Bitmap big, Shot.Render out) throws Exception {
        Bitmap b = big;
        try {
            for (int i = 0; i < HALVES; i++) {
                Bitmap half = half(b, out);
                if (b != big) b.recycle();
                b = half;
            }
            Bitmap small = b.copy(Bitmap.Config.ARGB_8888, false);
            if (small == null) throw new IllegalStateException("cannot be read");
            return small;
        } finally {
            if (b != big) b.recycle();
        }
    }

    /** Half as wide and high: each pixel the mean of 2 x 2. */
    static Bitmap half(Bitmap b, Shot.Render out) throws Exception {
        int w = (b.getWidth() + 1) / 2, h = (b.getHeight() + 1) / 2;
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        RenderNode n = new RenderNode("brightness");
        n.setPosition(0, 0, w, h);
        RecordingCanvas c = n.beginRecording(w, h);
        c.drawBitmap(b, null, new Rect(0, 0, w, h), p);         // for the last column of an odd width, which the next one covers only half
        c.scale(.5f, .5f);
        c.drawBitmap(b, 0, 0, p);
        n.endRecording();
        try {
            return out.draw(n, w, h);
        } finally {
            n.discardDisplayList();
        }
    }
}
