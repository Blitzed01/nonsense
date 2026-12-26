package app.cyberdrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Switch;

/** A tile: yellow disc when on, hollow ring with a cyan icon when off, its name below; or in the shape and the colours of the look. */
final class TileView extends View {
    static final float CELL = 50, DISC = 52, ICON = 21, LABEL_GAP = 6, LABEL = 10;
    /** On glass a tile under a finger gets bigger by this share. */
    static final float GROWS = .07f;
    /** And by this one more until a long press counts. */
    private static final float MORE = .05f;
    /** So much bigger the icon gets for a moment when a tap has switched the tile. */
    private static final float POP = .12f;
    /** A colour that spreads has a soft edge: up to this share of its radius all of it is there. */
    static final float SHARP = .93f;
    /** How far the corners of each shape are from its middle, for a radius of 1. */
    private static final float[] FAR = {1, 1.32f, 1.42f, 1.14f, 1.32f};
    /** ms: what the phone reports so long after a tap is still the tap's doing. */
    private static final int MINE = 2500;

    final Tile tile;
    /** Touches further from the middle than this belong to the neighbour: with six in a row the views overlap. Below a tile without a name lies the slider. */
    float reach = Float.MAX_VALUE;
    private final Paint disc = Look.fill(0), ring = Look.line(0, 1), press = Look.fill(0);
    private final Look.Ink ink = new Look.Ink();
    private Skin skin;
    private Path outer, inner, brim;        // only for a shape that is no circle and has no even corners
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private StaticLayout label;
    private CharSequence labelText = "";
    private float labelAlpha = 1f, on, off = 1f, there = 1f, held, touchX, touchY, radius = U.dp(DISC / 2);
    private final int slop;
    private boolean glass, down, film;
    private int iconRes, iconColor, shownState = -1;
    private Drawable icon;
    private ValueAnimator pulse;
    private final Glide fade = new Glide(this::fading), hold = new Glide(this::holding), pop = new Glide(this::popping), close = new Glide(this::closing);
    // On the way to another state: what there was when that began. front: the new colour spreads as a circle that is clipped by the tile. It begins where the finger was,
    // and when it is as big as the tile its middle is the tile's. comes: inside of it the tile is lit, else outside
    private float on0, on1, off0, there0, there1, fromX, fromY;
    private int color0, otherColor;
    private boolean front, comes, finger;
    private Drawable other;                 // the icon outside of the circle: it is always there in a colour that can be read
    private Path circle;
    private Paint spread;                   // the lit disc with such an edge, where this view draws it itself
    private Shader inside, outside;
    private Matrix place;
    private long tapped = -MINE, downAt;
    private float popped;
    // the ring that closes until a long press counts. closed: how much of that time has gone; counted: it has, now the ring fades
    private float closed, whole, top;
    private boolean counted, back;
    private int wayShape;
    private float wayRadius;
    private Paint closer;
    private Path piece;
    private PathMeasure way;
    private Drawable[] steps;               // Wi-Fi that is being switched on
    private long since;

    TileView(Context c, Tile t) {
        super(c);
        tile = t;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        text.setTypeface(Look.regular(c));
        text.setTextSize(U.dp(LABEL));
        setClickable(true);
        setLongClickable(true);
        setFocusable(true);
        skin(Skin.of(Skin.TODAY), false);           // the page for arranging the tiles stays as it is
        show(false);
    }

    /** on: the panel draws the disc as glass below this view, dark or lit. */
    void skin(Skin s, boolean on) {
        skin = s;
        if (glass != on && front) {         // from now on somebody else draws the disc
            fade.stop();
            fading(1);
        }
        glass = on;
        ring.setColor(s.ring);
        ring.setStrokeWidth(U.f(s.ringWidth));
        press.setColor(s.press);
        text.setColor(s.text);
        paths();
        ink.on(s, on, Skin.TILE);
        ink();
        invalidate();
    }

    /** From its middle to its edge, whatever its shape. */
    void radius(float r) {
        if (r == radius) return;
        radius = r;
        paths();
        invalidate();
    }

    private void paths() {
        if (skin.get(Skin.PRESS) > 0) edge(radius, skin.get(Skin.SHAPE), U.f(2.5f + 1.5f * Math.min(2, skin.share(Skin.PRESS))));
        if (skin.get(Skin.SHAPE) < 3) return;
        if (outer == null) {
            outer = new Path();
            inner = new Path();
            brim = new Path();
        }
        Look.shape(outer, skin.get(Skin.SHAPE), radius);
        Look.shape(inner, skin.get(Skin.SHAPE), radius - ring.getStrokeWidth() / 2);
        Look.shape(brim, skin.get(Skin.SHAPE), radius - U.f(skin.rimWidth) / 2);
    }

    /** x, y: where it lies on the screen. */
    void behind(Glass g, float x, float y) {
        if (getVisibility() != VISIBLE || !ink.behind(g, x, y, x + getWidth(), y + U.dp(DISC))) return;
        ink();
        invalidate();
    }

    private void ink() {
        disc.setColor(skin.face());
        if (spread != null) spread.setColorFilter(new PorterDuffColorFilter(skin.face(), PorterDuff.Mode.SRC_IN));
        if (!fade.running()) setIconColor(wants());
    }

    /** The colour of the icon in the present state. */
    private int wants() { return shownState == Tile.ON ? Skin.onLit(skin.face()) : shownState == Tile.OFF ? ink.icon : skin.none; }

    /** The colour of what is lit, as it can be seen here. The glass makes disc and ring of it, see Skin.face(). */
    int lit() { return ink.lit; }

    /** For the glass: how much of it is there (a tile that can do nothing right now has only a hint of it), how much of the lit look, how much of a finger is on it and where that came down, from the middle of the disc. */
    float there() { return there; }
    float on() { return on; }
    float held() { return held * skin.share(Skin.PRESS); }
    float touchX() { return touchX; }
    float touchY() { return touchY; }
    /** By how much it is bigger than at rest. */
    float grows() { return glass ? GROWS * held() + MORE * skin.share(Skin.PRESS) * ring() : 0; }

    /** While a new colour spreads: how big its circle is, for a tile of radius 1, or below 0; its middle, from that of the disc; how much of the lit look is inside of it, and outside. */
    float front() { return front ? FAR[skin.get(Skin.SHAPE)] * (1 - (comes ? off * off : on * on)) : -1; }
    float frontX() { return fromX * (comes ? off : on); }
    float frontY() { return fromY * (comes ? off : on); }
    float inside() { return U.lerp(on, comes ? 1 : 0, spreads()); }
    float outside() { return U.lerp(on, comes ? 0 : 1, spreads()); }
    /** How much of the ring of a switched-off tile is there. It stays until the new colour has all but reached it. */
    float rim() { return front ? U.lerp(off, Math.min(1, 4 * off), spreads()) : off; }
    /** 1: the colour spreads, 0: it fades in as on the 8T, and what lies between. */
    private float spreads() { return Math.min(1, skin.share(Skin.PRESS)); }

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
            if (front) other = Look.icon(getContext(), iconRes, otherColor);
        }
        if (state != shownState) {
            boolean switched = state != Tile.NONE && (shownState == Tile.ON || shownState == Tile.OFF), moves = animate && isShown() && !Feel.calm(getContext());
            shownState = state;
            on0 = on;
            off0 = off;
            there0 = there;
            on1 = state == Tile.ON ? 1 : 0;
            there1 = state == Tile.NONE ? .35f : 1;
            color0 = iconColor;
            fade.stop();
            if (moves) {
                int ms = 350;
                if (front) ms = Math.max(120, Math.round(ms * Math.abs(on1 - on0)));        // back before it was there: the circle turns round
                else if (switched && spreads() > 0 && on + on1 == 1) spread();             // out of the middle of a cross-fade it goes on as one
                fade.go(0, 1, skin.ms(ms), Look.STANDARD);
            } else {
                fading(1);
            }
        }
        if (tile.busy != (pulse != null)) {
            if (tile.busy) {
                pulse = ValueAnimator.ofFloat(1f, .45f).setDuration(Feel.calm(getContext()) ? 0 : skin.ms(425));          // 0: it is only paler as long as it is busy
                pulse.setRepeatMode(ValueAnimator.REVERSE);
                pulse.setRepeatCount(ValueAnimator.INFINITE);
                pulse.addUpdateListener(a -> invalidate());
                pulse.start();
            } else {
                pulse.cancel();
                pulse = null;
            }
        }
        fills();
        invalidate();
    }

    private void fading(float v) {
        on = U.lerp(on0, on1, v);
        off = U.lerp(off0, 1 - on1, v);
        there = U.lerp(there0, there1, v);
        if (!fade.running()) {
            front = false;
            other = null;
        }
        if (front) colours(); else setIconColor(v >= 1 ? wants() : Look.mix(color0, wants(), v));
        redraw();
    }

    /** The new colour begins to spread: from the finger, or from the middle when the tile has changed by itself. */
    private void spread() {
        front = true;
        comes = on1 == 1;
        boolean mine = SystemClock.uptimeMillis() - tapped < MINE;
        tapped = -MINE;
        float far = (float) Math.hypot(touchX, touchY), k = !mine ? 0 : Math.min(1, .8f * radius / Math.max(1, far));
        fromX = k * touchX;
        fromY = k * touchY;
        if (mine && !pop.running()) pop.go(0, 1, skin.ms(350), null);
        other = Look.icon(getContext(), iconRes, otherColor = iconColor);
        if (circle == null) circle = new Path();
        if (glass || spread != null) return;
        inside = new RadialGradient(0, 0, 1, new int[] {0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFF}, new float[] {0, SHARP, 1}, Shader.TileMode.CLAMP);
        outside = new RadialGradient(0, 0, 1, new int[] {0xFFFFFF, 0xFFFFFF, 0xFFFFFFFF}, new float[] {0, SHARP, 1}, Shader.TileMode.CLAMP);
        place = new Matrix();
        spread = Look.fill(0);
        spread.setColorFilter(new PorterDuffColorFilter(skin.face(), PorterDuff.Mode.SRC_IN));
    }

    private void colours() {
        int a = Look.mix(ink.icon, skin.none, (1 - there) / .65f), b = Skin.onLit(skin.face()), o = Look.mix(a, b, outside());
        setIconColor(Look.mix(a, b, inside()));
        if (o != otherColor) Look.tint(other, otherColor = o);
    }

    private void popping(float v) {
        popped = v < .34f ? U.smooth(v / .34f) : 1 - U.smooth((v - .34f) / .66f);
        invalidate();
    }

    /** Wi-Fi on its way: its arcs fill one after the other, as on the 8T, instead of fading like all the other icons. */
    private void fills() {
        boolean fills = pulse != null && tile.state == Tile.ON && tile.id.equals("wifi") && spreads() == 1 && !Feel.calm(getContext());
        if (fills == (steps != null)) return;
        steps = !fills ? null : new Drawable[] {Look.icon(getContext(), R.drawable.k_wifi_1, iconColor), Look.icon(getContext(), R.drawable.k_wifi_2, iconColor), Look.icon(getContext(), R.drawable.k_wifi_3, iconColor), Look.icon(getContext(), R.drawable.k_wifi_4, iconColor)};
        since = SystemClock.uptimeMillis();
    }

    /** On glass the panel has to draw anew too. */
    private void redraw() {
        invalidate();
        if (glass && getParent() instanceof QsCard) ((QsCard) getParent()).moved();
    }

    private void setIconColor(int c) {
        if (c == iconColor) return;
        iconColor = c;
        if (icon != null) Look.tint(icon, c);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float out = Math.abs(e.getX() - getWidth() / 2f) - reach;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (out > 0 || labelAlpha <= 0 && e.getY() > U.dp(DISC + 8)) return false;
            downAt = e.getDownTime();
            close.stop();
            finger = true;
            counted = false;
            closed = 0;
            touchX = e.getX() - getWidth() / 2f;
            touchY = e.getY() - U.dp(DISC / 2);
            return super.onTouchEvent(e);
        }
        if (out <= slop) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                finger = false;                 // the tile may stay pressed a little longer
                closes(false);
            }
            if (e.getActionMasked() == MotionEvent.ACTION_UP && !counted) tapped = SystemClock.uptimeMillis();
            return super.onTouchEvent(e);
        }
        MotionEvent left = MotionEvent.obtain(e);           // gone over to the neighbour, so it is no tap
        left.setAction(MotionEvent.ACTION_CANCEL);
        super.onTouchEvent(left);
        left.recycle();
        finger = false;
        return true;
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (isPressed() == down) return;
        down = !down;
        boolean calm = Feel.calm(getContext()), moves = glass && !calm;
        film = down && !moves;
        if (moves || held > 0) hold(down && moves);
        closes(down && finger && !calm);
        invalidate();
    }

    /** On glass a tile grows a little under the finger and lights up from there, instead of only getting paler. */
    private void hold(boolean on) {
        hold.go(held, on ? 1 : 0, Feel.calm(getContext()) ? 0 : skin.ms(Math.round(on ? 120 * (1 - held) : 260 * held)), null);
    }

    private void holding(float v) {
        held = v;
        redraw();
    }

    // ---- until a long press counts

    /** The ring runs once round the tile in the time that is left, so that it is closed the moment the press counts; let go before, it runs back. */
    private void closes(boolean on) {
        if (counted || skin.get(Skin.PRESS) == 0 && closed == 0) return;
        int all = ViewConfiguration.getLongPressTimeout();
        long gone = SystemClock.uptimeMillis() - downAt;
        if (on && gone < all) close.exactly(gone / (float) all, 1, Math.max(1, all - gone - 16), null);
        else if (closed > 0) close.go(closed, 0, on || Feel.calm(getContext()) ? 0 : skin.ms(Math.round(150 * closed)), null);
        else close.stop();
    }

    private void closing(float v) {
        float before = ring();
        closed = v;
        if (counted || ring() != before) redraw();          // nothing to be seen as long as it may still be a tap
    }

    /** How far the ring is closed. */
    private float ring() {
        if (counted) return closed;
        float wait = ViewConfiguration.getTapTimeout() / (float) ViewConfiguration.getLongPressTimeout();
        return closed <= wait ? 0 : U.smooth((closed - wait) / (1 - wait));
    }

    @Override public boolean performLongClick() {
        boolean done = super.performLongClick();
        if (done && closed > 0) {
            counted = true;
            close.go(1, 0, skin.ms(200), null);
        }
        return done;
    }

    /** The edge of the tile as a way for the ring, from the top round to the right. */
    private void edge(float r, int s, float w) {
        if (way != null && wayShape == s && closer.getStrokeWidth() == w && r == wayRadius) return;
        wayShape = s;
        wayRadius = r;
        if (way == null) {
            way = new PathMeasure();
            piece = new Path();
            closer = Look.line(0, 1);
            closer.setStrokeCap(Paint.Cap.ROUND);
        }
        closer.setStrokeWidth(w);
        Path p = new Path();
        r -= w / 2;
        float k = Math.max(0, Look.tile(s, radius) - w / 2);
        if (!Look.shape(p, s, r)) p.addRoundRect(-r, -r, r, r, k, k, Path.Direction.CW);
        way.setPath(p, true);
        whole = way.getLength();
        float[] at = new float[2], to = new float[2];
        float best = Float.MAX_VALUE;
        for (int i = 0; i < 360; i++) {
            way.getPosTan(whole * i / 360, at, to);
            float d = Math.abs(at[0]) + Math.abs(at[1] + r);
            if (d >= best) continue;
            best = d;
            top = whole * i / 360;
            back = to[0] < 0;
        }
    }

    private void ring(Canvas c, float x, float y, float k) {
        float p = counted ? 1 : ring(), n = whole * p, a = back ? top - n : top, b = a + n;
        boolean dark = on > .5f;
        if (dark) k *= 1 - 1.5f * closer.getStrokeWidth() / wayRadius;          // within the lit disc: along its edge it would look like a notch
        closer.setColor(dark ? Skin.onLit(skin.face()) : ink.lit);
        closer.setAlpha(Math.round(closer.getAlpha() * spreads() * (counted ? closed : Math.min(1, 6 * p))));
        piece.rewind();
        if (a < 0) way.getSegment(a + whole, whole, piece, true);
        way.getSegment(Math.max(0, a), Math.min(whole, b), piece, true);
        if (b > whole) way.getSegment(0, b - whole, piece, true);
        c.save();
        c.translate(x, y);
        c.scale(k, k);
        c.drawPath(piece, closer);
        c.restore();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (pulse != null) pulse.cancel();
        pulse = null;
        steps = null;
        for (Glide g : new Glide[] {fade, hold, pop, close}) g.stop();
        held = popped = closed = 0;
        front = false;
        other = null;
        shownState = -1;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        show(false);
    }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = U.dp(DISC / 2), r = radius, half = U.dp(ICON / 2);
        if (off > 0 && !glass) {
            ring.setAlpha(Math.round(255 * rim()));
            shape(c, cx, cy, r - ring.getStrokeWidth() / 2, inner, ring);
        }
        float grown = 1 + grows(), wide = grown * r * front(), fx = cx + frontX(), fy = cy + frontY();
        if (front) {
            circle.rewind();
            circle.addCircle(fx, fy, wide * (1 + SHARP) / 2 / SHARP, Path.Direction.CW);
        }
        if (on > 0 && !glass) {
            float even = front ? (1 - spreads()) * on : on;             // the share of the lit look that is the same inside and outside
            disc.setAlpha(Math.round(255 * even));
            if (even > 0) shape(c, cx, cy, r, outer, disc);
            if (front) {
                float k = Math.max(1, wide / SHARP);
                place.setScale(k, k);
                boolean path = skin.get(Skin.SHAPE) >= 3;           // these are drawn around 0, 0
                place.postTranslate(path ? fx - cx : fx, path ? fy - cy : fy);
                Shader s = comes ? inside : outside;
                s.setLocalMatrix(place);
                spread.setShader(s);
                spread.setAlpha(Math.round(255 * spreads() / (1 - even)));
                shape(c, cx, cy, r, outer, spread);
            }
            if (skin.rim(ink.lit) != 0) {
                ring.setColor(skin.rim(ink.lit));
                if (front) {                    // as far as the colour has come
                    c.save();
                    c.clipPath(circle);
                    rim(c, cx, cy, r, inside());
                    c.restore();
                    c.save();
                    c.clipOutPath(circle);
                    rim(c, cx, cy, r, outside());
                    c.restore();
                } else {
                    rim(c, cx, cy, r, on);
                }
                ring.setColor(skin.ring);
            }
        }
        if (film) shape(c, cx, cy, r, outer, press);
        if (icon != null) {
            float k = grown * (1 + POP * skin.share(Skin.PRESS) * popped);
            int step = steps == null ? -1 : (int) ((SystemClock.uptimeMillis() - since) / 333 % 4);
            if (!front) {
                icon(c, step < 0 ? icon : steps[step], iconColor, cx, cy, half, k);
            } else {
                c.save();
                c.clipPath(circle);
                icon(c, step < 0 ? icon : steps[step], iconColor, cx, cy, half, k);
                c.restore();
                c.save();
                c.clipOutPath(circle);
                icon(c, step < 0 ? other : steps[step], otherColor, cx, cy, half, k);
                c.restore();
            }
        }
        if (closed > 0 && way != null && ring() > 0) ring(c, cx, cy, grown);
        if (labelAlpha > 0 && labelText.length() > 0) {
            int w = Math.max(1, getWidth() - U.idp(4));
            if (label == null || label.getWidth() != w) {
                label = StaticLayout.Builder.obtain(labelText, 0, labelText.length(), text, w).setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build();
            }
            text.setAlpha(Math.round((skin.text >>> 24) * labelAlpha));
            c.save();
            if (glass) c.clipRect(0, 0, getWidth(), getHeight());         // what the card does for it elsewhere
            c.translate((getWidth() - w) / 2f, U.dp(DISC + LABEL_GAP));
            label.draw(c);
            c.restore();
        }
    }

    /** The thin ring of a lit tile whose colour does not stand out by itself, see Skin.face(). */
    private void rim(Canvas c, float x, float y, float r, float a) {
        if (a <= 0) return;
        float w = U.f(skin.rimWidth);
        ring.setAlpha(Math.round(255 * a));
        ring.setStrokeWidth(w);
        shape(c, x, y, r - w / 2, brim, ring);
        ring.setStrokeWidth(U.f(skin.ringWidth));
    }

    private void icon(Canvas c, Drawable d, int color, float x, float y, float half, float k) {
        if (steps != null) Look.tint(d, color);
        d.setBounds(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half));
        d.setAlpha(pulse != null && steps == null ? Math.round(255 * (float) pulse.getAnimatedValue()) : 255);
        if (k != 1) {
            c.save();
            c.scale(k, k, x, y);
        }
        d.draw(c);
        if (k != 1) c.restore();
    }

    private void shape(Canvas c, float x, float y, float r, Path p, Paint with) {
        int s = skin.get(Skin.SHAPE);
        if (s == 0) {
            c.drawCircle(x, y, r, with);
        } else if (s < 3) {
            float k = Math.max(0, Look.tile(s, radius) - radius + r);         // the middle of a line runs along the same corner as its outer edge
            c.drawRoundRect(x - r, y - r, x + r, y + r, k, k, with);
        } else {
            c.save();
            c.translate(x, y);
            c.drawPath(p, with);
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
