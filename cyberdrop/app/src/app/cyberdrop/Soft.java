package app.cyberdrop;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

/**
 * A place where the phone softens what lies behind the window: its own live blur, the same as behind the dropdown, as large as this view. It follows
 * no movement, no fading and no growing. So it gets stronger when everything has come to rest, and weak again before something moves.
 */
final class Soft extends View {
    private int now;
    private float corner, fine;

    Soft(Context c) {
        super(c);
        measure();
    }

    private void measure() { fine = fine(getContext().getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds()); }

    /** Pixels of a screen this large for one of a screen 1440 wide: how far the look's blur reaches is said in those. */
    static float fine(Rect screen) { return Math.min(screen.width(), screen.height()) / 1440f; }

    /**
     * That share, 0..1, of a radius in pixels of a screen 1440 wide (Skin.radius); corner: of its shape, in pixels of this one. False: there is none, because
     * the look has no blur or the phone refuses, so what lies over it has to be solid.
     */
    boolean set(int radius, float share, float corner) {
        this.corner = corner;
        if (radius < 1) {
            down();
            return false;
        }
        // never below 1 while the window is there, never away before the window is: both leave traces on some phones. In steps, each one is a message to the phone
        int full = Math.max(1, Math.round(radius * fine)), r = share >= 1 ? full : Math.max(1, Math.round(full * share / 4) * 4);
        if (r == now) return true;
        boolean first = now == 0, done = SemBlur.put(this, r, corner);
        now = done ? r : 0;
        if (first && done) postInvalidateOnAnimation();         // it may miss the picture it was asked for in
        return done;
    }

    boolean on() { return now > 0; }

    /** As little as there is, before the window goes. False: it is that already, or was never there. */
    boolean down() {
        if (now <= 1) return false;
        now = SemBlur.put(this, 1, corner) ? 1 : 0;
        return true;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        measure();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (now > 0) new Handler(Looper.getMainLooper()).post(() -> { if (now == 0) SemBlur.none(this); });         // unless it is in another window by then
        now = 0;
    }
}
