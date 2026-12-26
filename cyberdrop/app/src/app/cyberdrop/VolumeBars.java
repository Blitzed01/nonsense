package app.cyberdrop;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * What stands on the glass of the volume bar: on top the sound icon, below it the line with its knob and what kind of volume that is, at the bottom the
 * button that unfolds the others, which then stand beside it. While a finger holds a knob it is a small lens. All lengths are those of the approved page.
 */
@SuppressLint("ViewConstructor")
final class VolumeBars extends View {
    /** In pixels of the 8T: the bar; how far apart the others stand; the line's upper end and length. */
    static final float WIDE = 149, HIGH = 817, SLOT = 112, TOP = 218, LONG = 322;
    private static final float ICON = 62, SOFT = 7;
    /** How fast a line follows, per second: there in about .14 s. */
    private static final float QUICK = 34;
    private static final int GROW = 140, SHRINK = 200, UNFOLD = 300;
    private static final int[] SIGN = {R.drawable.volume_call, R.drawable.volume_note, R.drawable.k_ring, R.drawable.volume_message, R.drawable.k_st_alarm};
    /** How much of a line that cannot be moved now is seen. */
    private static final float FAINT = .4f;
    private static final int NONE = -1, SOUND = -2, MORE = -3;

    /** One line with its knob. */
    private final class Bar {
        final int kind;
        final Drawable sign;
        /** How far up, 0..1, where to, and how fast. */
        float at, to, speed;
        /** Pixels past an end of the line, 0..1 in the finger's hand, and the way there. */
        float past, held, from;
        long since;
        /** A finger is on it; it has let go, but the phone has not said yet what became of it. */
        boolean finger, waits;
        /** The knob has caught up with the finger and goes along at once. */
        boolean caught;

        Bar(int kind, int color) {
            this.kind = kind;
            sign = icon(SIGN[kind], color);
        }

        void go(float v) {
            to = v;
            if (calm) at = v;
            move();
        }

        void grip(boolean on) {
            finger = on;
            from = held;
            since = clock;
            if (calm) held = on ? 1 : 0;
            move();
        }

        /** The next moment; false: all of it is where it belongs. */
        boolean step(float s) {
            float want = finger ? 1 : 0;
            if (held != want) held = calm ? want : U.lerp(from, want, Pane.EASE.getInterpolation(U.clamp01((clock - since) * pace / (finger ? GROW : SHRINK))));
            if (!finger && past != 0) past = Math.abs(past) < .5f ? 0 : past * (float) Math.exp(-QUICK * pace * s);
            if (finger && caught || calm) {
                at = to;
                speed = 0;
            } else {
                float w = QUICK * pace * (finger ? 2 : 1), x = at - to, v = (speed + w * x) * s, e = (float) Math.exp(-w * s);
                at = to + (x + v) * e;
                speed = (speed - w * v) * e;
                if (Math.abs(at - to) < .0008f && Math.abs(speed) < .02f) {
                    at = to;
                    speed = 0;
                    caught = finger;
                }
            }
            return at != to || held != want || past != 0 && !finger;
        }
    }

    private final Volume host;
    private final Pane pane;
    private final Skin skin;
    private final boolean calm, right;
    private final float pace;
    private final Bar[] bars = new Bar[VolumeSound.KINDS];
    /** Which ones stand there, the first at the edge of the screen. */
    private final int[] row = new int[VolumeSound.KINDS];
    private int count;
    private final Drawable[] sound;
    private final Drawable more;
    private int mode = 2;
    private VolumeSound.Levels levels;

    private boolean open;
    /** How far the others can be seen, 0..1. */
    private float shown;

    private final Paint track, lit, glow, cap;
    /** The colours of icons and of what is lit, as they can be read just now. */
    private int icons, color;
    private final Pane.Plate lens = new Pane.Plate();
    private final boolean glass;
    private final float reach, slop;

    /** right: it lies at the right edge and unfolds to the left. */
    VolumeBars(Context c, Volume host, Pane pane, Skin s, boolean live, boolean calm, boolean right) {
        super(c);
        this.host = host;
        this.pane = pane;
        this.calm = calm;
        this.right = right;
        skin = s;
        pace = s.pace;
        icons = pane.drawn(Skin.ICON);
        color = pane.drawn(Skin.LIT);
        for (int i = 0; i < bars.length; i++) bars[i] = new Bar(i, icons);
        sound = new Drawable[] {icon(R.drawable.k_silence, icons), icon(R.drawable.k_vibrate, icons), icon(R.drawable.volume_sound, icons), icon(R.drawable.k_dnd, icons)};
        more = icon(R.drawable.volume_more, icons);
        track = Look.fill(s.track);
        lit = Look.fill(color);
        reach = U.dp(4) / 2 + U.f(SOFT) * 5;
        glow = s.glassy && !s.pale && s.share(Skin.GLOW) > 0 ? new Paint() : null;          // on a light card it would only take away from the bar
        cap = new Paint();
        glass = s.glassy;
        lens.take(s, live);
        lens.alone = live;
        lens.own = .12f;
        lens.see = .6f;
        lens.curve = s.curve;
        lens.width = U.f(2);
        lens.rim *= 1.2f;
        lens.gloss = s.gloss;
        lens.shade = .3f;
        if (s.plain != 0xFFFFFFFF) {            // a light card: so little of its own colour would be a dark hole in it, so it is a drop of that glass with a touch of the knob's colour
            lens.own = s.own(Skin.PANE);
            lens.see = s.see(Skin.PANE);
            lens.curve = s.curve(Skin.PANE);
        }
        glows();
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        if (Build.VERSION.SDK_INT >= 35) setRequestedFrameRate(120);           // asked for only with the pictures it draws, and it draws none while nothing moves
        put(VolumeSound.MUSIC, false);
    }

    /** What is lit, its glow and the lens. The glow of the approved page: strongest at the line, a third of it 7 pixels away. */
    private void glows() {
        lit.setColor(color);
        lens.line = color;
        lens.body = skin.plain == 0xFFFFFFFF ? skin.face() : Skin.mix(skin.body, skin.face(), .2f);
        if (glow == null) return;
        float half = U.dp(4) / 2, soft = U.f(SOFT), strong = skin.share(Skin.GLOW) * .45f;
        int n = 12;
        int[] out = new int[n], both = new int[2 * n];
        float[] far = new float[n], wide = new float[2 * n];
        for (int i = 0; i < n; i++) {
            float d = i == 0 ? 0 : (i - 1) * soft * 5 / (n - 2);
            out[i] = Look.alpha(color, i == n - 1 ? 0 : strong * (float) Math.exp(-d / soft));
            far[i] = i == 0 ? 0 : (half + d) / reach;
            both[n + i] = both[n - 1 - i] = out[i];
            wide[n + i] = .5f + far[i] / 2;
            wide[n - 1 - i] = .5f - far[i] / 2;
        }
        glow.setShader(new LinearGradient(-reach, 0, reach, 0, both, wide, Shader.TileMode.CLAMP));
        cap.setShader(new RadialGradient(0, 0, reach, out, far, Shader.TileMode.CLAMP));
    }

    /** How bright it is behind the glass is known now, so the colours may be nearer to the chosen ones. With the original's they stay the same. */
    void bright() {
        int i = pane.drawn(Skin.ICON), l = pane.drawn(Skin.LIT);
        if (i == icons && l == color) return;
        icons = i;
        color = l;
        for (Bar b : bars) Look.tint(b.sign, i);
        for (Drawable d : sound) Look.tint(d, i);
        Look.tint(more, i);
        glows();
        invalidate();
    }

    private Drawable icon(int id, int color) {
        Drawable d = Look.icon(getContext(), id, color);
        int r = Math.round(U.f(ICON) / 2);
        d.setBounds(-r, -r, r, r);
        return d;
    }

    // ---- what it shows

    /** kind: the one at the edge. The others follow; that of calls only while there is one. */
    void put(int kind, boolean call) {
        count = 0;
        row[count++] = kind;
        for (int i = 0; i < VolumeSound.KINDS; i++) if (i != kind && (i != VolumeSound.CALL || call)) row[count++] = i;
        say();
        invalidate();
    }

    /** The one at the edge. */
    int kind() { return row[0]; }
    boolean open() { return open; }
    /** How much wider the glass is with all others unfolded. */
    static float most() { return U.f(SLOT) * (VolumeSound.KINDS - 1); }
    float width() { return width(open); }
    /** And how wide it is, or would be, with the others there. */
    float width(boolean open) { return U.f(WIDE) + (open ? U.f(SLOT) * (count - 1) : 0); }
    boolean held() {
        for (Bar b : bars) if (b.finger) return true;
        return false;
    }

    /** The levels as they are now. The lines glide there; the one in the owner's hand stays with him. at once: it has just come. */
    void take(VolumeSound.Levels l, boolean atOnce) {
        levels = l;
        mode = l.quiet ? 3 : l.ringer;
        for (Bar b : bars) {
            if (b.finger || b.waits) continue;
            b.go(l.share(b.kind));
            if (atOnce) {
                b.at = b.to;
                b.speed = 0;
            }
        }
        say();
        invalidate();
    }

    /** The phone has answered: from now on this one shows what it says. */
    void free(int kind) { bars[kind].waits = false; }

    void unfold(boolean on) {
        open = on;
        turned = clock;
        before = shown;
        if (calm) shown = on ? 1 : 0;
        move();
    }

    /** It is off the screen: the next time it comes as a single bar at rest. */
    void rest() {
        up(false);
        open = false;
        shown = 0;
        for (Bar b : bars) {
            b.finger = b.waits = false;
            b.held = b.past = 0;
            b.at = b.to;
        }
    }

    private void say() {
        if (levels != null) setContentDescription(getContext().getString(R.string.volume_name) + " " + Math.round(100 * levels.share(row[0])) + " %");
    }

    // ---- moving

    private long clock, turned;
    private float before;
    private boolean runs, first;

    private void move() {
        invalidate();
        if (runs) return;
        runs = first = true;
        base = clock;
        host.each(step);
    }

    private long base;
    private final Surface.Frame step = this::step;

    private boolean step(long ms) {
        long now = base + ms;
        float s = first ? 0 : Math.min(64, now - clock) / 1000f;
        first = false;
        clock = now;
        boolean on = false;
        for (Bar b : bars) on |= b.step(s);
        if (shown != (open ? 1 : 0)) {
            shown = U.lerp(before, open ? 1 : 0, Pane.EASE.getInterpolation(U.clamp01((clock - turned) * pace / UNFOLD)));
            on |= shown != (open ? 1 : 0);
        }
        invalidate();
        return runs = on;
    }

    // ---- drawing

    private float middle(int place) { return right ? getWidth() - U.f(WIDE / 2 + SLOT * place) : U.f(WIDE / 2 + SLOT * place); }

    @Override protected void onDraw(Canvas c) {
        for (int i = count - 1; i >= 0; i--) {
            float a = (i == 0 ? 1 : shown) * (levels != null && levels.muted(row[i]) ? FAINT : 1);
            if (a > .01f) draw(c, bars[row[i]], middle(i), a);
        }
        draw(c, sound[mode], middle(0), U.f(94), pressed == SOUND ? .55f : 1);
        draw(c, more, middle(0), U.f(HIGH - 28 - ICON / 2), pressed == MORE ? .55f : 1);
    }

    private static void draw(Canvas c, Drawable d, float x, float y, float a) {
        c.save();
        c.translate(x, y);
        d.setAlpha(Math.round(255 * a));
        d.draw(c);
        c.restore();
    }

    private void draw(Canvas c, Bar b, float x, float a) {
        float half = U.dp(4) / 2, top = U.f(TOP), foot = top + U.f(LONG), y = foot - (foot - top) * U.clamp01(b.at) + b.past, end = Math.max(foot, y);
        c.save();
        c.translate(x, 0);
        int t = track.getAlpha(), full = lit.getAlpha();
        track.setAlpha(Math.round(t * a));
        c.drawRoundRect(-half, Math.min(top, y), half, end, half, half, track);
        track.setAlpha(t);
        lit.setAlpha(Math.round(full * a));
        if (end - y > half * 2) {
            c.drawRoundRect(-half, a < 1 ? Math.min(end, y + U.dp(7)) : y, half, end, half, half, lit);          // while it fades it must not shine through the knob
            if (glow != null) glow(c, y + half, end - half, a);
        }
        float r = U.dp(8) * (glass ? 1 + b.held * .7f : 1);
        lit.setAlpha(Math.round(full * a * (glass ? 1 - .72f * b.held : 1)));
        Look.knob(c, 0, y, r, skin, lit);
        lit.setAlpha(full);
        if (glass && b.held > .01f) {
            lens.band = r * .7f;
            lens.strength = .9f * b.held;
            lens.glow = .4f * b.held;
            lens.behind = pane.plate.behind;
            lens.draw(c, -r, y - r * 1.3f, r, y + r * 1.3f, r, b.held);
        }
        c.restore();
        draw(c, b.sign, x, U.f(611 + ICON / 2), a);
    }

    private void glow(Canvas c, float from, float to, float a) {
        int v = Math.round(255 * a);
        glow.setAlpha(v);
        cap.setAlpha(v);
        c.drawRect(-reach, from, reach, to, glow);
        c.save();
        c.translate(0, from);
        c.drawArc(-reach, -reach, reach, reach, 180, 180, true, cap);
        c.translate(0, to - from);
        c.drawArc(-reach, -reach, reach, reach, 0, 180, true, cap);
        c.restore();
    }

    // ---- fingers

    private int pressed = NONE;
    /** The knob in the owner's hand; the one whose line he has touched beside the knob, until the finger moves: then he has that one in his hand. */
    private Bar drags, near;
    /** How far from the knob's middle the finger took it; where it came down. The level it has asked for last. */
    private float grab, start;
    /** The finger that came down first. The others do nothing. NONE: it is gone, whoever else is still there. */
    private int finger = NONE;
    private int asked;
    private boolean longer;
    private final Runnable hold = this::hold;

    private void hold() {
        longer = true;
        pressed = NONE;
        invalidate();
        host.page();
    }

    private float length() { return U.f(LONG); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            finger = e.getPointerId(0);
            down(e.getX(), e.getY());
            return true;
        }
        if (finger == NONE) return true;
        int i = e.findPointerIndex(finger);
        boolean lost = a == MotionEvent.ACTION_CANCEL || i < 0, off = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == i;
        if (!lost) move(e.getX(i), e.getY(i));
        if (!lost && !off) return true;
        finger = NONE;
        up(a == MotionEvent.ACTION_UP && !longer);
        return true;
    }

    private void move(float x, float y) {
        if (near != null && Math.abs(y - start) > slop) {
            grab = y - knob(near);
            grip(near);
        }
        if (drags != null) drag(y); else if (pressed != NONE && button(x, y) != pressed) up(false);
    }

    /** Which button lies there: large ones, they are pressed without looking. */
    private int button(float x, float y) {
        if (Math.abs(x - middle(0)) > U.f(WIDE / 2)) return NONE;
        return y < U.f(TOP - 40) ? SOUND : y > U.f(HIGH - 28 - ICON - 24) ? MORE : NONE;
    }

    /** Where its middle is, or will be in a moment. */
    private float knob(Bar b) { return U.f(TOP) + length() * (1 - b.to); }

    /** A knob never jumps to a finger: with headphones on that could be a shock. Beside it the finger moves it as if it were on it, and a tap is one step. */
    private void down(float x, float y) {
        up(false);
        longer = false;
        int b = button(x, y);
        if (b != NONE) {
            pressed = b;
            if (b == MORE && !host.locked()) host.later(ViewConfiguration.getLongPressTimeout(), hold);
            invalidate();
            return;
        }
        if (levels == null) return;
        int i = Math.round((right ? middle(0) - x : x - middle(0)) / U.f(SLOT));
        if (i < 0 || i >= (open ? count : 1)) return;
        Bar at = bars[row[i]];
        if (levels.muted(at.kind)) return;
        start = y;
        grab = y - knob(at);
        if (Math.abs(grab) < U.f(48)) grip(at); else if (y >= U.f(TOP) && y <= U.f(TOP) + length()) near = at;
    }

    private void grip(Bar b) {
        near = null;
        drags = b;
        b.caught = false;
        asked = levels.level(b.kind, b.to);
        b.waits = false;
        b.grip(true);
    }

    /** A tap on the line: one step towards the finger. */
    private void nudge(Bar b) {
        int now = levels.level(b.kind, b.to), level = levels.level(b.kind, levels.share(b.kind, now + (start < knob(b) ? 1 : -1)));
        if (level == now) return;
        b.waits = true;
        b.go(levels.share(b.kind, level));
        host.drag(b.kind, level, false);
        host.drag(b.kind, level, true);
    }

    private void drag(float y) {
        float v = (U.f(TOP) + length() - y + grab) / length(), over = v < 0 ? -v : v > 1 ? v - 1 : 0, give = U.f(12);
        drags.to = U.clamp01(v);
        drags.past = over == 0 ? 0 : Math.signum(-v) * give * (1 - (float) Math.exp(-over * length() / (give * 4)));
        move();
        int level = levels.level(drags.kind, v);
        if (level == asked) return;
        asked = level;
        host.drag(drags.kind, level, false);
    }

    private void up(boolean good) {
        host.cancel(hold);
        int b = pressed;
        pressed = NONE;
        if (b != NONE) invalidate();
        Bar d = drags, n = near;
        drags = near = null;
        if (d != null) {
            d.grip(false);
            d.waits = true;
            d.go(levels.share(d.kind, asked));
            host.drag(d.kind, asked, true);
        }
        if (good && n != null) nudge(n);
        if (good && b == SOUND) host.sound(); else if (good && b == MORE) host.unfold();
    }
}
