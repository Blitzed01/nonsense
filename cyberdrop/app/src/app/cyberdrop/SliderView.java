package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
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
        /** Something the glass below depends on has changed. */
        default void moved() {}
    }

    static final float ROW = 48, EDGE = 20, ICON = 21, TRACK_GAP = 20, TRACK = 4, KNOB = 16;
    /** The knob under a finger gets bigger by this share, and by this one where it becomes a lens. */
    private static final float GROWS = .2f, LENS = .9f;
    private static final DecelerateInterpolator SETTLE = new DecelerateInterpolator();

    private final Level level;
    private final Paint rest = Look.fill(0), full = Look.fill(0), back = Look.fill(0);
    private final Look.Ink ink = new Look.Ink();
    private Skin skin;
    private final Drawable low, medium, high, autoOn, autoOff;
    private final int slop;
    private boolean touched, drag, onAuto, card, glass;
    private Glass.Glow glow;
    private float value, downX;
    // only what is drawn: how much of a finger is on the knob, how far it still is from its value, how much of the lit "auto" is there. The phone gets every value at once
    private final Glide grow = new Glide(this::growing), settle = new Glide(v -> { behind = v; redraw(); }), turn = new Glide(v -> { autos = v; redraw(); });
    private float held, behind, autos, clear;           // clear: how far the glass can make a lens of the knob
    private boolean auto;
    private long seen;
    private SliderView leader, copy;
    private Path drop;

    SliderView(Context c, Level level) {
        super(c);
        this.level = level;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        low = Look.icon(c, R.drawable.k_sun_low, 0);
        medium = Look.icon(c, R.drawable.k_sun_medium, 0);
        high = Look.icon(c, R.drawable.k_sun_high, 0);
        autoOn = Look.icon(c, R.drawable.k_auto_on, 0);
        autoOff = Look.icon(c, R.drawable.k_auto_off, 0);
        skin(Looks.now(), false);
        setFocusable(true);
        setContentDescription(c.getString(R.string.brightness));
    }

    /** Draws its own background: the row shown alone while the finger is on the slider. */
    void setCard(boolean on) { card = on; }

    /** Looks like that one in everything that moves: the lone row stands for the one the finger is on. Without that word it shows only the values it is told, as in version 1.0. */
    void follows(SliderView s) {
        leader = s;
        s.copy = this;
    }

    private void growing(float v) {
        held = v;
        redraw();
        level.moved();
    }

    private void redraw() {
        invalidate();
        if (copy != null) copy.invalidate();
        if (glass && held > 0) level.moved();
    }

    /** on: lies on glass; the panel also draws that background as glass. */
    void skin(Skin s, boolean on) {
        skin = s;
        glass = on;
        if (!on) clear = 0;
        if (on && glow == null) glow = new Glass.Glow(0, 0, 9.33f, false);
        if (on) glow.of(s.lit, s.plain == 0xFF000000 ? 0 : .45f * s.share(Skin.GLOW));          // on a light card it would only take away from the bar
        rest.setColor(s.track);
        back.setColor(s.body);
        ink.on(s, on, Skin.CARD);
        ink();
        invalidate();
    }

    /** x, y: where it lies on the screen. */
    void behind(Glass g, float x, float y) { if (ink.behind(g, x, y, x + getWidth(), y + getHeight())) ink(); }

    private void ink() {
        full.setColor(ink.lit);
        Look.tint(low, ink.icon);
        Look.tint(medium, ink.icon);
        Look.tint(high, ink.icon);
        Look.tint(autoOn, ink.icon);
        Look.tint(autoOff, ink.icon);
        invalidate();
    }

    /** A finger came down on the track. Sideways it moves the knob, up or down it is meant for the panel. */
    boolean touched() { return touched; }

    void show(float v) {
        if (drag) return;
        v = U.clamp01(v);
        if (leader != null) {
            value = v;
            invalidate();
            return;
        }
        boolean on = level.auto(), moves = isShown() && SystemClock.uptimeMillis() - seen > 400 && moves();
        if (moves && v != value) settles(v, Math.max(100, Math.min(1000, Math.round(3000 * Math.abs(at() - v)))));      // like Android's own slider
        value = v;
        if (moves && on != auto) turns(on);
        auto = on;
        invalidate();
        if (copy != null) copy.invalidate();
    }

    /** What just opens stands at its value; it glides there only while somebody looks at it. */
    @Override public void onVisibilityAggregated(boolean on) {
        super.onVisibilityAggregated(on);
        if (on) seen = SystemClock.uptimeMillis();
    }

    private boolean moves() { return skin.get(Skin.PRESS) > 0 && !Feel.calm(getContext()); }

    /** From where the knob is drawn now it glides to that value. */
    private void settles(float to, int ms) { settle.go(Math.min(1, skin.share(Skin.PRESS)) * (at() - to), 0, skin.ms(ms), SETTLE); }

    private void turns(boolean on) { turn.go(turn.running() ? autos : on ? 0 : 1, on ? 1 : 0, skin.ms(Math.round(150 * Math.min(1, skin.share(Skin.PRESS)))), null); }

    private void grows(boolean on) {
        if (on ? held == 1 || !moves() : held == 0 && !grow.running()) return;
        grow.go(held, on ? 1 : 0, Feel.calm(getContext()) ? 0 : skin.ms(Math.round(on ? 140 * (1 - held) : 220 * held)), null);
    }

    /** Where the knob is drawn. */
    private float at() { return U.clamp01(value + behind); }

    /** For the glass: how far it can make a lens; how much of a lens the knob is; where its middle is, from the left; half its height; its colour. */
    void lens(float clear) {
        if (clear == this.clear) return;
        this.clear = clear;
        if (held == 0) return;
        invalidate();
        if (copy != null) copy.invalidate();
    }
    float grown() { return held * Math.min(1, skin.share(Skin.PRESS)); }
    float knob() { return U.lerp(left(), right(), at()); }
    float radius() {
        float s = skin.share(Skin.PRESS);
        return U.dp(KNOB / 2) * (1 + held * (s > 1 ? .7f + .3f * s : s) * U.lerp(GROWS, LENS, clear));
    }
    int lit() { return ink.lit; }

    private float left() { return U.f(3) + U.dp(EDGE + ICON + TRACK_GAP); }
    private float right() { return getWidth() - left(); }

    @Override protected void onDraw(Canvas c) {
        SliderView s = leader == null || skin.get(Skin.PRESS) == 0 ? this : leader;
        float cy = getHeight() / 2f, l = left(), r = right(), at = s.at(), x = U.lerp(l, r, at), lens = glass && c.isHardwareAccelerated() ? s.clear * s.grown() : 0;
        float k = Look.corner(skin, 8, getHeight());
        if (card && !glass) c.drawRoundRect(0, 0, getWidth(), getHeight(), k, k, back);
        icon(c, at < .33f ? low : at < .67f ? medium : high, U.f(3) + U.dp(EDGE), cy, 1);
        if (!s.turn.running()) s.auto = level.auto();              // what was seen last, so that it fades from there
        float ax = getWidth() - U.f(3) - U.dp(EDGE + ICON), on = s.turn.running() ? s.autos : s.auto ? 1 : 0;
        if (on < 1) icon(c, autoOff, ax, cy, 1 - on);
        if (on > 0) icon(c, autoOn, ax, cy, on);
        float big = s.radius();
        if (lens <= 0) {
            bar(c, l, r, x, cy, 1);
            Look.knob(c, x, cy, big, skin, full);
            return;
        }
        // the panel has drawn the lens below: over it bar and knob get as thin as they would be behind it
        if (drop == null) drop = new Path();
        drop.rewind();
        drop.addRoundRect(x - Glass.WIDE * big, cy - big, x + Glass.WIDE * big, cy + big, big, big, Path.Direction.CW);
        c.save();
        c.clipOutPath(drop);
        bar(c, l, r, x, cy, 1);
        c.restore();
        if (lens >= 1) return;
        c.save();
        c.clipPath(drop);
        bar(c, l, r, x, cy, 1 - lens);
        full.setAlpha(Math.round(255 * (1 - lens) * (1 - .72f * lens)));
        Look.knob(c, x, cy, big, skin, full);
        full.setAlpha(255);
        c.restore();
    }

    private void bar(Canvas c, float l, float r, float x, float cy, float a) {
        float h = U.dp(TRACK / 2);
        if (a < 1) {
            rest.setAlpha(Math.round((skin.track >>> 24) * a));
            full.setAlpha(Math.round(255 * a));
        }
        c.drawRoundRect(l, cy - h, r, cy + h, h, h, rest);
        c.drawRoundRect(l, cy - h, x, cy + h, h, h, full);
        if (glass) glow.draw(c, l, cy - h, x, cy + h, a);
        rest.setAlpha(skin.track >>> 24);
        full.setAlpha(255);
    }

    private static void icon(Canvas c, Drawable d, float x, float cy, float a) {
        float s = U.dp(ICON);
        d.setBounds(Math.round(x), Math.round(cy - s / 2), Math.round(x + s), Math.round(cy + s / 2));
        d.setAlpha(Math.round(255 * a));
        d.draw(c);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (card) return false;         // only a picture: a finger that comes back while it fades belongs to the row below
                downX = e.getX();
                onAuto = downX > right() + U.dp(TRACK_GAP / 2);
                touched = !onAuto && downX >= left() - U.dp(TRACK_GAP);
                if (touched && Math.abs(downX - knob()) < U.dp(24)) grows(true);            // it answers at once; from farther away it has to come first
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
                    boolean on = level.auto();
                    if (on != auto && moves()) turns(on);
                    auto = on;
                    Feel.tick(this, on ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.TOGGLE_OFF, Feel.MORE);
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
        grows(true);
        fresh = true;
    }

    private void end() {
        if (drag) level.dragging(false);
        touched = drag = onAuto = false;
        grows(false);
    }

    private boolean fresh;          // the first step of a finger: the knob may have been somewhere else

    private void move(float x, boolean last) {
        float before = value, now = U.part(x, left(), right());
        if (fresh && moves()) settles(now, 150);
        value = now;
        level.setLevel(value, last);
        // felt at every tenth of the way, and more clearly at both ends; not just before them, because Feel leaves out what follows too soon
        if (before != now && (now == 0 || now == 1)) Feel.tick(this, HapticFeedbackConstants.SEGMENT_TICK, Feel.MORE);
        else if (!fresh && step(before) != step(now)) Feel.tick(this, HapticFeedbackConstants.SEGMENT_FREQUENT_TICK, Feel.MORE);
        fresh = false;
        redraw();
    }

    private static int step(float v) { return Math.max(1, Math.min(9, Math.round(10 * v))); }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        for (Glide g : new Glide[] {grow, settle, turn}) g.stop();
        held = behind = 0;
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
