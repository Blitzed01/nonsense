package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/**
 * What is to be seen of the strip. With the phone's live blur: nothing is drawn, the phone softens what lies below, fully down to the end of the status bar and less and
 * less from there to the lower edge. Without: the app's own colour runs out softly below the status bar; behind the clock nothing changes.
 */
final class StripView extends View {
    /** How soft it is at full strength (sigma), pixels of a screen 1440 wide: as on the approved page. */
    static final float SOFT = 80;
    private static final int STEPS = 8;

    private final boolean glass;
    private final int radius, bar;
    private final float most, fine;
    private final Paint paint = new Paint(Paint.DITHER_FLAG);
    private int now, color, drawn, tall;
    private float on;

    /** strength: of the look, 0..1; bar: height of the status bar. */
    StripView(Context c, boolean glass, float strength, float fine, int bar, int color) {
        super(c);
        this.glass = glass;
        this.bar = bar;
        this.color = color;
        most = strength;
        this.fine = fine;
        radius = Math.max(1, Math.round(radius(1)));
        setWillNotDraw(glass);
    }

    boolean glass() { return glass; }
    int color() { return color; }
    /** How much of it is there, 0..1. */
    float on() { return on; }

    /** The phone has taken the live blur. */
    boolean blurred() { return now > 0; }

    /** As little blur as there is, before the window goes. False: it is that already, or was never there. */
    boolean down() {
        if (now <= 1) return false;
        on(0);
        return true;
    }

    void on(float v) {
        on = U.clamp01(v);
        if (glass) blur(); else invalidate();
    }

    void color(int v) {
        if (v == color) return;
        color = v;
        shade();
        invalidate();
    }

    /** The phone's radius for this share of it. */
    private float radius(float on) { return Skin.radius(SOFT * most * on) * fine; }

    /** Never 0 while it can be seen, and in steps: each one is a message to the phone. */
    private void blur() {
        if (!isAttachedToWindow() || getHeight() == 0) return;
        int r = Math.min(radius, Math.max(1, Math.round(radius(on) / 4) * 4));
        if (on >= 1) r = radius;
        if (r == now) return;
        boolean first = now == 0;
        now = SemBlur.put(this, r, 1, bar / (float) getHeight(), 180, false) ? r : 0;
        if (first) postInvalidateOnAnimation();         // it may miss the picture it was asked for in
    }

    /** The colour below the status bar: all of it at the line, then less and less, without a visible beginning or end. */
    private void shade() {
        if (glass || getHeight() <= bar || color == drawn && tall == getHeight()) return;
        drawn = color;
        tall = getHeight();
        int[] c = new int[STEPS + 1];
        for (int i = 0; i <= STEPS; i++) {
            float t = i / (float) STEPS;
            c[i] = Look.alpha(color, 1 - t * t * (3 - 2 * t));
        }
        paint.setShader(new LinearGradient(0, bar, 0, getHeight(), c, null, Shader.TileMode.CLAMP));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        shade();
        if (glass) post(this::blur);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (glass) post(this::blur);
    }

    @Override protected void onDraw(Canvas c) {
        if (glass || on <= 0 || paint.getShader() == null) return;
        paint.setAlpha(Math.round(255 * on * most));
        c.drawRect(0, bar, getWidth(), getHeight(), paint);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (now > 0) new Handler(Looper.getMainLooper()).post(() -> { if (!isAttachedToWindow()) SemBlur.none(this); });
        now = 0;
    }
}
