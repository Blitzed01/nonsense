package app.cyberdrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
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

    final Tile tile;
    /** Touches further from the middle than this belong to the neighbour: with six in a row the views overlap. Below a tile without a name lies the slider. */
    float reach = Float.MAX_VALUE;
    private final Paint disc = Look.fill(Look.YELLOW), ring = Look.line(Look.TILE_RING, U.f(3)), press = Look.fill(Look.PRESS);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private StaticLayout label;
    private CharSequence labelText = "";
    private float labelAlpha = 1f, on, off = 1f, down;
    private final int slop;
    private boolean glass;
    private Paint rim;
    private int iconRes, iconColor, shownState = -1;
    private Drawable icon;
    private ValueAnimator fade, pulse;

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

    /** The panel draws the switched-off disc as glass below this view; the lit one gets a glass rim. */
    void setGlass(boolean on) {
        if (glass == on) return;
        glass = on;
        if (on && rim == null) {
            rim = Look.line(0xFFFFFFFF, U.f(2.2f));
            rim.setShader(new LinearGradient(0, 0, 0, U.dp(DISC), new int[] {0xB0FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x70FFFFFF}, new float[] {0, .32f, .72f, 1}, Shader.TileMode.CLAMP));
        }
        shownState = -1;
        show(false);
    }

    /** How much of the switched-off look is there. */
    float off() { return tile.state == Tile.NONE ? off * .35f : off; }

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
            final float on0 = on, off0 = off, on1 = state == Tile.ON ? 1 : 0, off1 = 1 - on1;
            final int c0 = iconColor;
            if (fade != null) fade.cancel();
            if (animate && isShown()) {
                fade = ValueAnimator.ofFloat(0, 1).setDuration(350);
                fade.setInterpolator(Look.STANDARD);
                fade.addUpdateListener(a -> {
                    float f = (float) a.getAnimatedValue();
                    on = U.lerp(on0, on1, f);
                    off = U.lerp(off0, off1, f);
                    setIconColor(Look.mix(c0, color, f));
                    invalidate();
                    if (glass && getParent() instanceof QsCard) ((QsCard) getParent()).moved();
                });
                fade.start();
            } else {
                on = on1;
                off = off1;
                setIconColor(color);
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

    private void setIconColor(int c) {
        iconColor = c;
        if (icon != null) Look.tint(icon, c);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float out = Math.abs(e.getX() - getWidth() / 2f) - reach;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return out <= 0 && (labelAlpha > 0 || e.getY() <= U.dp(DISC + 8)) && super.onTouchEvent(e);
        if (out <= slop) return super.onTouchEvent(e);
        MotionEvent left = MotionEvent.obtain(e);           // gone over to the neighbour, so it is no tap
        left.setAction(MotionEvent.ACTION_CANCEL);
        super.onTouchEvent(left);
        left.recycle();
        return true;
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        float d = isPressed() ? 1 : 0;
        if (d != down) {
            down = d;
            invalidate();
        }
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (pulse != null) pulse.cancel();
        if (fade != null) fade.cancel();
        pulse = fade = null;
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
        if (on > 0) {
            disc.setAlpha(Math.round(255 * on));
            c.drawCircle(cx, cy, r, disc);
            if (glass) {
                rim.setAlpha(Math.round(255 * on));
                c.drawCircle(cx, cy, r - rim.getStrokeWidth() / 2, rim);
            }
        }
        if (down > 0) c.drawCircle(cx, cy, r, press);
        if (icon != null) {
            icon.setBounds(Math.round(cx - half), Math.round(cy - half), Math.round(cx + half), Math.round(cy + half));
            icon.setAlpha(pulse != null ? Math.round(255 * (float) pulse.getAnimatedValue()) : 255);
            icon.draw(c);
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
