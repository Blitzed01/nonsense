package app.cyberdrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Switch;

/** A round tile: yellow disc when on, hollow ring with a cyan icon when off, its name below. */
final class TileView extends View {
    static final float CELL = 50, DISC = 52, ICON = 21, LABEL_GAP = 6, LABEL = 10;
    /** On glass a tile under a finger gets bigger by this share. */
    static final float GROWS = .07f;

    final Tile tile;
    /** Touches further from the middle than this belong to the neighbour: with six in a row the views overlap. Below a tile without a name lies the slider. */
    float reach = Float.MAX_VALUE;
    private final Paint disc = Look.fill(Look.YELLOW), ring = Look.line(Look.TILE_RING, U.f(3)), press = Look.fill(Look.PRESS);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private StaticLayout label;
    private CharSequence labelText = "";
    private float labelAlpha = 1f, on, off = 1f, there = 1f, held, touchX, touchY;
    private final int slop;
    private boolean glass, down, film;
    private int iconRes, iconColor, shownState = -1;
    private Drawable icon;
    private ValueAnimator fade, pulse, hold;

    TileView(Context c, Tile t) {
        super(c);
        tile = t;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        text.setTypeface(Look.regular(c));
        text.setTextSize(U.dp(LABEL));
        text.setColor(Look.TEXT);
        setClickable(true);
        setLongClickable(true);
        setFocusable(true);
        show(false);
    }

    /** The panel draws the disc as glass below this view, dark or lit. */
    void setGlass(boolean on) {
        if (glass == on) return;
        glass = on;
        shownState = -1;
        show(false);
    }

    /** For the glass: how much of it is there (a tile that can do nothing right now has only a hint of it), how much of the lit look, how much of a finger is on it and where that came down, from the middle of the disc. */
    float there() { return there; }
    float on() { return on; }
    float held() { return held; }
    float touchX() { return touchX; }
    float touchY() { return touchY; }

    /** 0: only the disc is drawn, 1: the name too. */
    void setLabelAlpha(float a) {
        if (a == labelAlpha) return;
        labelAlpha = a;
        invalidate();
    }

    /** Takes over what the tile says now. */
    void show(boolean animate) {
        CharSequence t = tile.text(getContext());
        if (!TextUtils.equals(t, labelText)) {
            labelText = t;
            label = null;
        }
        int state = tile.state;
        setContentDescription(t);
        if (tile.icon != iconRes) {
            iconRes = tile.icon;
            icon = Look.icon(getContext(), iconRes, iconColor);
        }
        int color = state == Tile.ON ? Look.TILE_ICON_ON : state == Tile.OFF ? Look.TILE_ICON_OFF : glass ? 0x7300F0FF : Look.TILE_ICON_NONE;
        if (state != shownState) {
            shownState = state;
            final float on0 = on, off0 = off, there0 = there, on1 = state == Tile.ON ? 1 : 0, off1 = 1 - on1, there1 = state == Tile.NONE ? .35f : 1;
            final int c0 = iconColor;
            if (fade != null) fade.cancel();
            if (animate && isShown()) {
                fade = ValueAnimator.ofFloat(0, 1).setDuration(350);
                fade.setInterpolator(Look.STANDARD);
                fade.addUpdateListener(a -> {
                    float f = (float) a.getAnimatedValue();
                    on = U.lerp(on0, on1, f);
                    off = U.lerp(off0, off1, f);
                    there = U.lerp(there0, there1, f);
                    setIconColor(Look.mix(c0, color, f));
                    redraw();
                });
                fade.start();
            } else {
                on = on1;
                off = off1;
                there = there1;
                setIconColor(color);
                redraw();
            }
        }
        if (tile.busy != (pulse != null)) {
            if (tile.busy) {
                pulse = ValueAnimator.ofFloat(1f, .45f).setDuration(425);
                pulse.setRepeatMode(ValueAnimator.REVERSE);
                pulse.setRepeatCount(ValueAnimator.INFINITE);
                pulse.addUpdateListener(a -> invalidate());
                pulse.start();
            } else {
                pulse.cancel();
                pulse = null;
            }
        }
        invalidate();
    }

    /** On glass the panel has to draw anew too. */
    private void redraw() {
        invalidate();
        if (glass && getParent() instanceof QsCard) ((QsCard) getParent()).moved();
    }

    private void setIconColor(int c) {
        iconColor = c;
        if (icon != null) Look.tint(icon, c);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float out = Math.abs(e.getX() - getWidth() / 2f) - reach;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (out > 0 || labelAlpha <= 0 && e.getY() > U.dp(DISC + 8)) return false;
            touchX = e.getX() - getWidth() / 2f;
            touchY = e.getY() - U.dp(DISC / 2);
            return super.onTouchEvent(e);
        }
        if (out <= slop) return super.onTouchEvent(e);
        MotionEvent left = MotionEvent.obtain(e);           // gone over to the neighbour, so it is no tap
        left.setAction(MotionEvent.ACTION_CANCEL);
        super.onTouchEvent(left);
        left.recycle();
        return true;
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (isPressed() == down) return;
        down = !down;
        boolean moves = glass && ValueAnimator.areAnimatorsEnabled();
        film = down && !moves;
        if (moves || held > 0) hold(down && moves);
        invalidate();
    }

    /** On glass a tile grows a little under the finger and lights up from there, instead of only getting paler. */
    private void hold(boolean on) {
        if (hold != null) hold.cancel();
        hold = ValueAnimator.ofFloat(held, on ? 1 : 0).setDuration(Math.round(on ? 120 * (1 - held) : 260 * held));
        hold.setInterpolator(null);
        hold.addUpdateListener(a -> {
            held = (float) a.getAnimatedValue();
            redraw();
        });
        hold.start();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (pulse != null) pulse.cancel();
        if (fade != null) fade.cancel();
        if (hold != null) hold.cancel();
        pulse = fade = hold = null;
        held = 0;
        shownState = -1;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        show(false);
    }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = U.dp(DISC / 2), r = U.dp(DISC / 2), half = U.dp(ICON / 2);
        if (off > 0 && !glass) {
            ring.setAlpha(Math.round(255 * off));
            c.drawCircle(cx, cy, r - ring.getStrokeWidth() / 2, ring);
        }
        if (on > 0 && !glass) {
            disc.setAlpha(Math.round(255 * on));
            c.drawCircle(cx, cy, r, disc);
        }
        if (film) c.drawCircle(cx, cy, r, press);
        if (icon != null) {
            icon.setBounds(Math.round(cx - half), Math.round(cy - half), Math.round(cx + half), Math.round(cy + half));
            icon.setAlpha(pulse != null ? Math.round(255 * (float) pulse.getAnimatedValue()) : 255);
            if (held > 0) {
                c.save();
                c.scale(1 + GROWS * held, 1 + GROWS * held, cx, cy);
            }
            icon.draw(c);
            if (held > 0) c.restore();
        }
        if (labelAlpha > 0 && labelText.length() > 0) {
            int w = Math.max(1, getWidth() - U.idp(4));
            if (label == null || label.getWidth() != w) {
                label = StaticLayout.Builder.obtain(labelText, 0, labelText.length(), text, w).setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build();
            }
            text.setAlpha(Math.round((Look.TEXT >>> 24) * labelAlpha));
            c.save();
            c.translate((getWidth() - w) / 2f, U.dp(DISC + LABEL_GAP));
            label.draw(c);
            c.restore();
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
        super.onInitializeAccessibilityNodeInfo(i);
        i.setClassName(Switch.class.getName());
        i.setCheckable(true);
        i.setChecked(tile.state == Tile.ON);
    }

    @Override public boolean hasOverlappingRendering() { return false; }
}
