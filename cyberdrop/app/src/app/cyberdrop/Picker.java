package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** A field for how strong and how bright a colour is, and below it a strip with all colours. */
final class Picker extends View {
    private static final float FIELD = 168, GAP = 16, STRIP = 30;       // dp of this screen, like everything in Ui

    private final Ui.Changed picked;
    private final Paint hues = new Paint(Paint.ANTI_ALIAS_FLAG), full = new Paint(Paint.ANTI_ALIAS_FLAG), dark = new Paint(Paint.ANTI_ALIAS_FLAG), ring = Look.line(0xFFFFFFFF, 0), edge = Look.line(0xB0000000, 0);
    /** Stays as it is while the colour is grey or black, which have none: it must not jump to red. */
    private float hue;
    private float strong, bright;
    private final float[] hsv = new float[3];
    private final float field, gap, strip, corner, mark;
    private int rgb = -1;
    private boolean onStrip;
    /** So long a finger may rest before it is meant for the colour, ms. */
    private static final int REST = 200;
    private final int slop;
    private float downX, downY;
    /** drag: the finger picks. scrolls: it is not meant for this, or done with it. */
    private boolean drag, scrolls;
    private final Runnable rests = () -> {
        take();
        to(downX, downY, false);
    };

    /** picked: the new colour without opacity, and whether the finger is up. */
    Picker(Context c, Ui.Changed picked) {
        super(c);
        this.picked = picked;
        field = Ui.dp(c, FIELD);
        gap = Ui.dp(c, GAP);
        strip = Ui.dp(c, STRIP);
        corner = Ui.dp(c, 8);
        mark = Ui.dp(c, 9);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        ring.setStrokeWidth(Ui.dp(c, 2.5f));
        edge.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);           // nothing here can be done without seeing it; the code and the colours below it say the same
    }

    /** From elsewhere: a swatch, the field for the code, undo. Tells nobody. */
    void show(int c) {
        if ((c & 0xFFFFFF) == rgb) return;
        rgb = c & 0xFFFFFF;
        Color.colorToHSV(0xFF000000 | rgb, hsv);
        strong = hsv[1];
        bright = hsv[2];
        if (strong > 0 && bright > 0) hue = hsv[0];
        pure();
        invalidate();
    }

    int colour() { return rgb; }

    /** The only thing that is made anew, and only when the finger is on the strip. */
    private void pure() {
        if (getWidth() == 0) return;
        hsv[0] = hue;
        hsv[1] = hsv[2] = 1;
        full.setShader(new LinearGradient(0, 0, getWidth(), 0, 0xFFFFFFFF, Color.HSVToColor(hsv), Shader.TileMode.CLAMP));
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Math.round(field + gap + strip)); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        dark.setShader(new LinearGradient(0, 0, 0, field, 0, 0xFF000000, Shader.TileMode.CLAMP));
        hues.setShader(new LinearGradient(0, 0, w, 0, new int[] {0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000}, null, Shader.TileMode.CLAMP));
        pure();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), top = field + gap;
        c.drawRoundRect(0, 0, w, field, corner, corner, full);          // white to the pure colour, over it nothing to black: exactly what brightness and strength say
        c.drawRoundRect(0, 0, w, field, corner, corner, dark);
        c.drawRoundRect(0, top, w, top + strip, corner, corner, hues);
        mark(c, U.clamp(strong * w, mark, w - mark), U.clamp((1 - bright) * field, mark, field - mark));
        mark(c, U.clamp(hue / 360 * w, mark, w - mark), top + strip / 2);
    }

    private void mark(Canvas c, float x, float y) {
        c.drawCircle(x, y, mark, ring);
        c.drawCircle(x, y, mark + ring.getStrokeWidth() / 2, edge);
    }

    /** Up and down scrolls the page, also from here, as on a slider: only what goes sideways, a tap or a finger that rests first is meant for the colour. Then it may go anywhere. */
    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        // the finger that picks goes while another stays: that ends it
        boolean lifted = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == 0;
        if (a == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            drag = scrolls = false;
            onStrip = downY > field + gap / 2;
            postDelayed(rests, REST);
            return true;
        }
        if (scrolls) return true;
        if (a == MotionEvent.ACTION_CANCEL) {
            done();
            if (drag) picked.to(rgb, true);
            return true;
        }
        float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
        if (!drag && dy > slop) {
            done();
            return true;
        }
        if (!drag && a == MotionEvent.ACTION_MOVE && dx > slop && dx > 1.5f * dy) take();
        if (lifted) done();
        if (lifted || drag && a == MotionEvent.ACTION_MOVE) to(e.getX(), e.getY(), lifted);
        return true;
    }

    private void take() {
        removeCallbacks(rests);
        drag = true;
        getParent().requestDisallowInterceptTouchEvent(true);
    }

    /** Whatever still comes of this touch does nothing. */
    private void done() {
        removeCallbacks(rests);
        scrolls = true;
    }

    @Override protected void onDetachedFromWindow() {
        done();
        super.onDetachedFromWindow();
    }

    private void to(float atX, float atY, boolean last) {
        float x = U.part(atX, 0, getWidth());
        if (onStrip) {
            hue = Math.min(359.9f, x * 360);
            pure();
        } else {
            strong = x;
            bright = 1 - U.part(atY, 0, field);
        }
        hsv[0] = hue;
        hsv[1] = strong;
        hsv[2] = bright;
        rgb = Color.HSVToColor(hsv) & 0xFFFFFF;
        invalidate();
        picked.to(rgb, last);
    }
}
