package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;

/** The brightness row: sun, track with a round knob, auto button. */
final class SliderView extends View {
    interface Level {
        /** Position on the track, 0..1. */
        float level();
        boolean auto();
        void setLevel(float v, boolean last);
        void setAuto(boolean on);
        void dragging(boolean on);
    }

    static final float ROW = 48, EDGE = 20, ICON = 21, TRACK_GAP = 20, TRACK = 4, KNOB = 16;

    private final Level level;
    private final Paint rest = Look.fill(Look.TRACK), full = Look.fill(Look.YELLOW), back = Look.fill(Look.PANEL);
    private final Drawable low, medium, high, autoOn, autoOff;
    private final int slop;
    private boolean touched, drag, onAuto, card, glass;
    private Glass.Glow glow;
    private float value, downX;

    SliderView(Context c, Level level) {
        super(c);
        this.level = level;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        low = Look.icon(c, R.drawable.k_sun_low, Look.CYAN);
        medium = Look.icon(c, R.drawable.k_sun_medium, Look.CYAN);
        high = Look.icon(c, R.drawable.k_sun_high, Look.CYAN);
        autoOn = Look.icon(c, R.drawable.k_auto_on, Look.CYAN);
        autoOff = Look.icon(c, R.drawable.k_auto_off, Look.CYAN);
        setFocusable(true);
        setContentDescription(c.getString(R.string.brightness));
    }

    /** Draws its own background: the row shown alone while the finger is on the slider. */
    void setCard(boolean on) { card = on; }

    /** Lies on glass; the panel also draws that background as glass. */
    void setGlass(boolean on) {
        glass = on;
        if (on && glow == null) glow = new Glass.Glow(Look.YELLOW, .072f, 9.33f, false);
        rest.setColor(on ? Glass.GROOVE : Look.TRACK);
        invalidate();
    }

    /** A finger came down on the track. Sideways it moves the knob, up or down it is meant for the panel. */
    boolean touched() { return touched; }

    void show(float v) {
        if (drag) return;
        value = U.clamp01(v);
        invalidate();
    }

    private float left() { return U.f(3) + U.dp(EDGE + ICON + TRACK_GAP); }
    private float right() { return getWidth() - left(); }

    @Override protected void onDraw(Canvas c) {
        float cy = getHeight() / 2f, h = U.dp(TRACK / 2), l = left(), r = right(), x = U.lerp(l, r, value);
        if (card && !glass) c.drawRoundRect(0, 0, getWidth(), getHeight(), U.dp(8), U.dp(8), back);
        icon(c, value < .33f ? low : value < .67f ? medium : high, U.f(3) + U.dp(EDGE), cy);
        icon(c, level.auto() ? autoOn : autoOff, getWidth() - U.f(3) - U.dp(EDGE + ICON), cy);
        c.drawRoundRect(l, cy - h, r, cy + h, h, h, rest);
        c.drawRoundRect(l, cy - h, x, cy + h, h, h, full);
        if (glass) glow.draw(c, l, cy - h, x, cy + h, 1);
        c.drawCircle(x, cy, U.dp(KNOB / 2), full);
    }

    private static void icon(Canvas c, Drawable d, float x, float cy) {
        float s = U.dp(ICON);
        d.setBounds(Math.round(x), Math.round(cy - s / 2), Math.round(x + s), Math.round(cy + s / 2));
        d.draw(c);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (card) return false;         // only a picture: a finger that comes back while it fades belongs to the row below
                downX = e.getX();
                onAuto = downX > right() + U.dp(TRACK_GAP / 2);
                touched = !onAuto && downX >= left() - U.dp(TRACK_GAP);
                return onAuto || touched;
            case MotionEvent.ACTION_MOVE:
                if (touched && !drag && Math.abs(e.getX() - downX) > slop) begin();
                if (drag) move(e.getX(), false);
                return true;
            case MotionEvent.ACTION_UP:
                if (touched) {
                    if (!drag) begin();             // a tap brings the knob there as well
                    move(e.getX(), true);
                } else if (onAuto && e.getX() > right() && e.getY() >= 0 && e.getY() <= getHeight()) {
                    performClick();
                    level.setAuto(!level.auto());
                    invalidate();
                }
                end();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (drag) level.setLevel(value, true);
                end();
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void begin() {
        drag = true;
        getParent().requestDisallowInterceptTouchEvent(true);
        level.dragging(true);
    }

    private void end() {
        if (drag) level.dragging(false);
        touched = drag = onAuto = false;
    }

    private void move(float x, boolean last) {
        value = U.part(x, left(), right());
        level.setLevel(value, last);
        invalidate();
    }

    @Override public boolean performClick() { return super.performClick(); }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName(SeekBar.class.getName());
        i.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0, 100, value * 100));
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        i.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int action, Bundle a) {
        int way = action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -1 : 0;
        if (way == 0) return super.performAccessibilityAction(action, a);
        value = U.clamp01(value + way * .05f);
        level.setLevel(value, true);
        invalidate();
        return true;
    }
}
