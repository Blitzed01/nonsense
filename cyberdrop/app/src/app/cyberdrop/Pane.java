package app.cyberdrop;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.RuntimeShader;
import android.os.SystemClock;
import android.view.AttachedSurfaceControl;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import java.util.function.Consumer;

/**
 * A floating piece of glass in the look of the dropdown's cards: a message that has just come, the volume bar. It lies alone over whatever app is
 * there, so it is denser than a card, has a shadow and a glow around it, and a light runs over it when it comes.
 *
 * The phone's live blur shines through it, but that keeps to its place: it follows no movement, no fading, no growing. So a pane is dense as long as
 * it moves and turns clear when it has come to rest; before it moves away it turns dense first. Without the live blur it
 * stays solid; in a look without glass it is a card like the original's. All places in pixels of the screen.
 */
final class Pane extends ViewGroup {
    /** Comes quickly and takes its time to arrive; how the concept does it. */
    static final Interpolator EASE = new PathInterpolator(.05f, .7f, .1f, 1);
    private static final Interpolator LEAVE = t -> t * t, STEADY = t -> t;
    /** Milliseconds in which it turns clear and dense again, and in which it goes by another brightness behind it. */
    private static final int CLEAR = 160, DENSE = 32, GLIDE = 200;

    /** What stands on the glass: exactly as large as the glass, and moves with it. */
    final FrameLayout inside;
    /** How the glass itself is drawn. What is changed here before it is shown stays so until the next skin(). */
    final Plate plate = new Plate();

    private final Soft under;
    private final Face face;
    private Skin skin;
    private boolean calm;
    /** The phone's live blur is used here. */
    private boolean live, leaving, dragged, held;
    /** On its way out it was sent somewhere else than it came from; something of it moves. */
    private boolean thrown, moving;
    /** Where the Stage has measured how bright it is behind it, and what glass over that place goes by. Counts only until the pane is gone. */
    private Rect[] places = {};
    private Bright.Seen[] seen;
    /** What the colours on it go by: how bright it is behind it on the brightest spot, see Bright.Seen.ink(). */
    private float ink = 1;
    /** The largest it may become, empty: it stays as it is. */
    private final RectF most = new RectF();
    /** Where it rests; where it was before it began to grow or shrink; how large it is now; where its contents are laid out. */
    private final RectF rest = new RectF(), was = new RectF(), now = new RectF(), full = new RectF();
    /** Where the blur lies. It cannot move or grow, so it goes to a new place only when it is as weak as can be. */
    private final RectF spot = new RectF();
    /** The window's place on the screen, the space the drawing may use in it. */
    private final Rect window = new Rect(), space = new Rect(), room = new Rect();
    private float corner, slideX, slideY, small = 1, awayX, awayY, shrunk = 1, born = 2.4f, dragX, dragY, pace = 1;
    private int in = 420, out = 260, sweepAfter = 120, sweepFor = 950, soft;
    /** Its way begins on the screen, so it has to fade as well; it fades now. */
    private boolean near = true, fades = true;
    private final Way place = new Way(), size = new Way(), back = new Way(), clear = new Way(), sweep = new Way(), press = new Way(), light = new Way();
    private final Way[] all = {place, size, back, clear, sweep, press, light};
    private Consumer<Runnable> guard = Runnable::run;
    private Runnable finger = () -> {};
    private Consumer<Boolean> moves = v -> {};
    /** It goes by another brightness behind it. */
    Runnable bright = () -> {};

    /** live: the phone's live blur can be used, see Surface.live(). */
    Pane(Context c, Skin s, boolean live) {
        super(c);
        calm = Surface.calm(c);
        setClipChildren(false);
        addView(under = new Soft(c));
        addView(face = new Face(c));
        addView(inside = new FrameLayout(c));
        size.set(1);
        light.set(1);
        skin(s, live);
    }

    // ---- before it is shown

    /** Where it rests on the screen, and the radius of its corners. If it is there already it glides to the new place; show() has to follow then, for a window that is large enough. */
    Pane at(float x, float y, float w, float h, float corner) {
        this.corner = corner;
        if (isAttachedToWindow()) {
            resize(x, y, w, h, 300);
            return this;
        }
        whole(rest, x, y, w, h);
        stand();
        return this;
    }

    /** Everything as large as it is when it rests. */
    private void stand() {
        was.set(rest);
        now.set(rest);
        full.set(rest);
        spot.set(rest);
        size.set(1);
    }

    /** Whole pixels, or the outline would be blurred. */
    private static void whole(RectF r, float x, float y, float w, float h) {
        r.set(Math.round(x), Math.round(y), Math.round(x) + Math.round(w), Math.round(y) + Math.round(h));
    }

    /** From how far away it slides in, and how large it is there. It leaves the same way. If it does not come from outside the screen, it fades too. */
    Pane from(float dx, float dy, float scale) {
        slideX = dx;
        slideY = dy;
        small = scale;
        return this;
    }

    /** Milliseconds for the way in and out, in a look with the usual speed. */
    Pane times(int in, int out) {
        this.in = in;
        this.out = out;
        return this;
    }

    /** How much wider its lit edge is when it is new; when the light starts to run over it and how long that takes. Milliseconds, 0: none. */
    Pane light(float born, int sweepAfter, int sweepFor) {
        this.born = born;
        this.sweepAfter = sweepAfter;
        this.sweepFor = sweepFor;
        return this;
    }

    /** Space the window keeps free on each side, for resize() and drag(). What is not glass lets all touches through. */
    Pane room(int left, int top, int right, int bottom) {
        room.set(left, top, right, bottom);
        return this;
    }

    /** The largest place it may grow to with resize(). What lies behind it there is looked at together with the rest, for later its own window would be in the way. */
    Pane grows(RectF to) {
        whole(most, to.left, to.top, to.width(), to.height());
        return this;
    }

    /** The window it needs on a screen like this. */
    Rect needs(Rect screen) {
        RectF r = new RectF(rest);
        if (isAttachedToWindow()) r.union(now);
        r.left -= room.left;
        r.top -= room.top;
        r.right += room.right;
        r.bottom += room.bottom;
        RectF far = new RectF(rest);
        far.offset(slideX, slideY);
        near = far.intersects(screen.left, screen.top, screen.right, screen.bottom);
        r.union(far);
        int m = Plate.margin();
        r.inset(-m, -m);
        r.roundOut(window);
        if (!window.intersect(screen)) window.set(screen);
        return new Rect(window);
    }

    /** Another look, or the phone's live blur has come or gone; also while it is there. */
    void skin(Skin s, boolean blur) {
        skin = s;
        live = blur && s.glassy && s.radius > 0;
        if (!live) clear.set(0);
        plate.take(s, live);
        pace = s.pace;
        soft = live ? Math.max(8, s.brief) : 0;
        if (isAttachedToWindow()) show();
    }

    /**
     * How bright it is behind it, 0 black to 1 white (.2126 r + .7152 g + .0722 b of the colours as they are): the darker, the more shines through. The
     * Stage finds it out each time the pane comes (Stage.measure) and then calls Surface.bright(). Until then it counts as white, so that what stands on
     * it can be read in any case. Glides there while it can be seen.
     */
    Pane behind(float v) {
        ink = v = U.clamp01(v);
        if (v == light.to) return this;
        if (isAttachedToWindow()) light.go(v, 0, ms(GLIDE), STEADY); else light.set(v);
        go();
        return this;
    }

    /** Where the Stage has to look before it comes. */
    Rect[] places() {
        Rect r = new Rect(), m = new Rect();
        rest.roundOut(r);
        most.roundOut(m);
        return m.isEmpty() ? new Rect[] {r} : new Rect[] {r, m};
    }

    /** This is what the Stage has seen there. Not known: the careful value stays. */
    void seen(Rect[] at, Bright.Seen[] v) {
        places = at;
        seen = v;
        lighter();
    }

    /** It comes anew, and what was true the last time says nothing about now. */
    void forget() {
        if (seen == null) return;
        seen = new Bright.Seen[0];
        lighter();
        seen = null;
    }

    /** Goes by the place it has now. Where nobody has looked something white may be. */
    private void lighter() {
        if (seen == null) return;
        Rect r = new Rect();
        rest.roundOut(r);
        float v = 1, i = 1;
        for (int k = seen.length - 1; k >= 0; k--) if (places[k].contains(r)) {
            v = seen[k].behind(plate.curve);
            i = seen[k].ink(plate.curve);
        }
        if (v == light.to && i == ink) return;
        behind(v);
        ink = i;
        bright.run();
    }

    /** What it goes by, or is on its way to. */
    float behind() { return light.to; }

    /**
     * The look's colour for icons (Skin.ICON) or for what is lit (Skin.LIT) as it can be read on this pane: the chosen one, or lighter where the brightness behind
     * asks for it. On a light card it gets darker, and there black is the hardest case, whatever the brightest spot is. For whoever draws on it; ask again after skin() and behind(), not in every picture.
     */
    int drawn(int which) { return live ? skin.drawn(which, Skin.PANE, skin.pale ? 0 : ink) : skin.solid(which, Skin.PANE); }

    /** This pane where writing on it is hardest to read: colours of other apps are made readable against that. */
    int hardest() { return live ? skin.over(skin.plain == 0xFF000000 ? 0 : 1) : skin.body; }

    /** guard: runs what is ours; finger: held() has changed; moves: something of it begins to move, or nothing does any more. */
    void lives(Consumer<Runnable> guard, Runnable finger, Consumer<Boolean> moves) {
        this.guard = guard;
        this.finger = finger;
        this.moves = moves;
    }

    // ---- moving

    /** Comes in, or back when it is on its way out. By itself when its window opens. */
    void in() {
        calm = Surface.calm(getContext());
        if (thrown) {                   // from where it has got to back to its place, and next time out the usual way
            dragX = offX();
            dragY = offY();
            back.set(1);
            back.go(0, 0, ms(260), EASE);
            place.set(1);
            thrown = dragged = false;
            way();
        }
        leaving = false;
        if (place.v < 1) place.go(1, 0, ms(in), EASE); else place.set(1);
        touches();
        requestLayout();
        go();
    }

    /** It comes and leaves as from() says. */
    private void way() {
        awayX = slideX;
        awayY = slideY;
        shrunk = small;
        fades = near;
    }

    /** Turns dense, when it is clear: the blur does not come along, so it goes before anything moves. Returns how long that takes of so many milliseconds. */
    private int dense(int ms) {
        if (ms <= 0 || clear.v <= 0 || !under.on()) return 0;
        int first = Math.min(DENSE, ms / 2);
        clear.go(0, 0, first, STEADY);
        clear.start = SystemClock.uptimeMillis();
        return first;
    }

    /** Leaves the way it came, in no more than so many milliseconds. Returns how many it takes. */
    int out(int most) {
        calm = Surface.calm(getContext());
        int ms = Math.min(ms(out), most), left = place.left(time);
        if (leaving && left <= most) return left;       // it is going already
        leaving = true;
        int first = dense(ms);
        place.go(0, first, ms - first, LEAVE);
        place.start = SystemClock.uptimeMillis();       // not with the next picture: when these milliseconds are over the window is gone
        go();
        return ms;
    }

    /** Leaves by going so far from where it is now, for example in the direction of the finger. */
    int out(int most, float dx, float dy) {
        float x = offX(), y = offY();
        dragX = x;
        dragY = y;
        back.set(1);
        place.set(1);
        awayX = dx;
        awayY = dy;
        shrunk = 1;
        fades = leaving = false;
        thrown = true;
        return out(most);
    }

    /** Follows a finger: so far from its place. */
    void drag(float dx, float dy) {
        dragX = dx;
        dragY = dy;
        dragged = dx != 0 || dy != 0;
        back.set(1);
        go();
    }

    /** Glides back to its place. */
    void settle() {
        if (!dragged) return;
        dragged = false;
        back.go(0, 0, ms(260), EASE);
        go();
    }

    /** Grows or shrinks to another place within the room the window has. Its contents get the larger one of the two sizes until it is done. */
    void resize(float x, float y, float w, float h, int ms) {
        RectF to = new RectF();
        whole(to, x, y, w, h);
        if (to.equals(rest)) return;            // it is there, or on its way there
        calm = Surface.calm(getContext());
        was.set(now);
        rest.set(to);
        lighter();
        full.set(w * h >= was.width() * was.height() ? rest : was);
        int all = ms(ms), first = dense(all);
        if (all == 0) clear.set(0);
        size.set(0);
        size.go(1, first, all - first, EASE);
        if (!size.on) full.set(rest);           // without movement nothing comes after this
        requestLayout();
        touches();
        go();
    }

    RectF rest() { return new RectF(rest); }
    /** A finger is on it. */
    boolean held() { return held; }
    /** It has come to rest. */
    boolean still() { return !beat.on() && !leaving && place.v == 1; }
    boolean moves() { return moving; }
    /** The screen shines through it, so it matters how bright that is. */
    boolean glass() { return live; }

    /** How long something takes in this look. */
    private int ms(int time) { return calm ? 0 : Math.round(time / pace); }
    private float drag(float d) { return d * back.v; }
    private float offX() { return U.lerp(awayX, 0, place.v) + drag(dragX); }
    private float offY() { return U.lerp(awayY, 0, place.v) + drag(dragY); }

    // ---- the clock

    private long time;
    private final Runnable step = this::step;
    private final Beat beat = new Beat(t -> {
        time = t;
        guard.accept(step);
    });

    private void go() {
        if (!isAttachedToWindow()) return;
        beat.next();
        if (!moving && (dragged || runs())) moves.accept(moving = true);
    }

    private boolean runs() {
        for (Way w : all) if (w.on) return true;
        return false;
    }

    private void step() {
        boolean grew = size.on;
        for (Way w : all) w.step(time);
        if (grew && !size.on && !full.equals(rest)) {
            full.set(rest);
            requestLayout();
        }
        show();
        if (runs()) go();
        else if (moving && !leaving && !dragged) moves.accept(moving = false);
    }

    /** Puts everything where it is at this moment. */
    private void show() {
        float x = offX(), y = offY(), k = U.lerp(shrunk, 1, place.v), a = fades ? place.v : 1;
        now.set(U.lerp(was.left, rest.left, size.v), U.lerp(was.top, rest.top, size.v), U.lerp(was.right, rest.right, size.v), U.lerp(was.bottom, rest.bottom, size.v));
        put(face, x, y, k);
        put(inside, x, y, k);
        inside.setAlpha(a);
        if (size.on) {
            now.roundOut(space);
            space.offset(-window.left - inside.getLeft(), -window.top - inside.getTop());
            inside.setClipBounds(space);
        } else {
            inside.setClipBounds(null);
        }
        if (clear.v <= 0 && !spot.equals(rest)) {
            soften();
            spot.set(rest);
            requestLayout();
        }
        // the outline hides the last few pixels of the way
        boolean there = live && !leaving && !size.on && !dragged && k > .995f && Math.abs(x) + Math.abs(y) < U.f(4);
        if (live && clear.to != (there ? 1 : 0)) {
            clear.go(there ? 1 : 0, 0, calm ? 0 : there ? CLEAR : DENSE, STEADY);
            go();
        }
        soften();
        plate.clear = clear.v;
        plate.behind = light.v;
        plate.born = U.lerp(born, 1, place.v);
        plate.sweep = sweep.on ? sweep.v : -1;
        plate.press = press.v;
        face.alpha = a;
        face.invalidate();
    }

    private void put(View v, float x, float y, float k) {
        v.setPivotX(now.centerX() - window.left - v.getLeft());
        v.setPivotY(now.centerY() - window.top - v.getTop());
        v.setTranslationX(x);
        v.setTranslationY(y);
        v.setScaleX(k);
        v.setScaleY(k);
    }

    private void soften() {
        if (!live) under.down();        // away with the window
        if (!live || clear.v <= 0 && !under.on() || under.set(soft, clear.v, corner)) return;
        live = false;                   // refused
        plate.solid();
    }

    // ---- as a view

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        thrown = moving = leaving = dragged = held = false;
        way();
        for (Way w : all) w.set(w == light ? w.to : 0);
        stand();                        // its last window may have gone while it was growing
        show();
        in();
        if (plate.run > 0 && sweepFor > 0 && !calm) sweep.go(1, ms(sweepAfter), ms(sweepFor), STEADY);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        beat.stop();
    }

    /** Or what stands on it would light up under a finger only after a tenth of a second. */
    @Override public boolean shouldDelayChildPressedState() { return false; }

    /** Only the glass takes touches; what is around it belongs to the app below. */
    private void touches() {
        AttachedSurfaceControl s = isAttachedToWindow() ? getRootSurfaceControl() : null;
        if (s == null) return;
        Rect r = new Rect();
        rest.roundOut(r);
        r.offset(-window.left, -window.top);
        s.setTouchableRegion(new Region(r));
    }

    @Override protected void onMeasure(int w, int h) {
        inside.measure(exactly(full.width()), exactly(full.height()));
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
    }

    private static int exactly(float v) { return MeasureSpec.makeMeasureSpec(Math.round(v), MeasureSpec.EXACTLY); }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int x = Math.round(full.left) - window.left, y = Math.round(full.top) - window.top, m = Plate.margin();
        inside.layout(x, y, x + inside.getMeasuredWidth(), y + inside.getMeasuredHeight());
        x = Math.round(spot.left) - window.left;
        y = Math.round(spot.top) - window.top;
        under.layout(x, y, x + Math.round(spot.width()), y + Math.round(spot.height()));
        RectF f = new RectF(rest);
        f.union(was);
        f.inset(-m, -m);
        f.roundOut(space);
        face.layout(space.left - window.left, space.top - window.top, space.right - window.left, space.bottom - window.top);
        show();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        boolean up = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL;
        if (a == MotionEvent.ACTION_OUTSIDE) return false;
        if (plate.lightUnder > 0 && (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE)) {
            plate.pressX = e.getX() - face.getLeft() - face.getTranslationX();
            plate.pressY = e.getY() - face.getTop() - face.getTranslationY();
            face.invalidate();
        }
        if (a == MotionEvent.ACTION_DOWN || up) {
            held = !up;
            press.go(held ? plate.lightUnder : 0, 0, calm ? 0 : held ? 90 : 220, STEADY);
            go();
            finger.run();
        }
        super.dispatchTouchEvent(e);
        return true;                    // the whole touch, or held() would never end
    }

    private final class Face extends View {
        float alpha = 1;

        Face(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            float x = window.left + getLeft(), y = window.top + getTop();
            plate.draw(c, now.left - x, now.top - y, now.right - x, now.bottom - y, corner, alpha);
        }
    }

    /** A number on its way from one value to another. */
    private static final class Way {
        float v, to;
        boolean on;
        private float from;
        private long start;
        private int after, ms;
        private Interpolator curve;

        void set(float v) {
            this.v = to = v;
            on = false;
        }

        void go(float to, int after, int ms, Interpolator curve) {
            if (ms <= 0) {
                set(to);
                return;
            }
            from = v;
            this.to = to;
            this.after = after;
            this.ms = ms;
            this.curve = curve;
            start = -1;
            on = true;
        }

        void step(long t) {
            if (!on) return;
            if (start < 0) start = t;
            float x = (t - start - after) / (float) ms;
            v = x <= 0 ? from : x >= 1 ? to : U.lerp(from, to, curve.getInterpolation(x));
            on = x < 1;
        }

        /** Milliseconds it still needs. */
        int left(long t) { return !on ? 0 : start < 0 ? after + ms : (int) Math.max(0, start + after + ms - t); }
    }

    /**
     * The drawing of a pane by itself: for windows that hold more than one (charging), and for a small lens on another pane (the volume's knob).
     * Can be drawn several times in one picture with different values. Lengths in pixels, strengths 0..1.
     */
    static final class Plate {
        /** What shines through while the blur is not there, sharp as it is then. */
        private static final float DIM = .06f;

        /**
         * Its own colour and how much of it there is; on top of that comes what lies behind: how much of it, and how much less the brighter it is there.
         * behind: that brightness, 0..1; 1 as long as nobody knows it. See through().
         */
        int body;
        float own, see, curve, behind = 1;
        /** 1: the blur is there. 0: it is not, so next to nothing shines through. */
        float clear = 1;
        /** The outline: colour, width, strength. */
        int line;
        float width, strength;
        /** Width of the lit edge; the light on it; shine from above; glow of the outline's colour around it; shadow. */
        float band, rim, gloss, glow, shade;
        /** A light that runs over it, from its top left to its bottom right: where it is, 0 before it and 1 past it, -1 none; its strength. */
        float sweep, run;
        /** How much wider the lit edge is than usual. */
        float born;
        /** The light under a finger: where, and its strength; lightUnder: how strong it gets in this look. */
        float pressX, pressY, press, lightUnder;
        /** What was drawn into this window before does not shine through, only what lies behind the window: for panes that lie over each other or over a darkened window. */
        boolean alone;
        private float thin;
        private final RuntimeShader shader;
        private final Paint paint = new Paint(), fill = Look.fill(0), edge = Look.line(0, 1), hole = Look.fill(0);

        Plate() {
            RuntimeShader s = null;
            try {
                s = new RuntimeShader(TEXT);
            } catch (RuntimeException e) {      // then plain colours have to do
                Trail.add("pane shader refused: " + e.getMessage());
            }
            shader = s;
            paint.setShader(s);
            hole.setBlendMode(BlendMode.DST_OUT);
        }

        /** Everything as the look has it, for a floating pane. live: something softened shines through. */
        Plate take(Skin s, boolean live) { return take(s, live, Skin.PANE); }

        /** The same for another kind of glass: Skin.WINDOW and Skin.REAR, the windows of the charging picture in front and behind. */
        Plate take(Skin s, boolean live, int on) {
            body = s.body;
            clear = behind = 1;
            if (live && s.glassy) mix(s, on); else solid();
            line = s.line;
            width = U.f(s.width);
            strength = born = 1;
            band = U.f(26);
            rim = s.glassy ? s.get(Skin.RIM) / 100f : 0;
            glow = s.glassy ? s.get(Skin.GLOW) / 100f : 0;
            run = s.glassy ? s.get(Skin.SWEEP) / 100f : 0;
            lightUnder = s.glassy ? s.get(Skin.PRESS) / 100f : 0;
            shade = s.glassy ? .75f : .4f;
            thin = s.polish * .5f;
            gloss = press = 0;
            sweep = -1;
            return this;
        }

        /**
         * What the look says about how much shines through; nothing else here asks for that. The colours of what lies behind stay as the phone's blur has them:
         * Skin.colourful needs a picture.
         */
        private void mix(Skin s, int on) {
            own = s.own(on);
            see = s.see(on);
            curve = s.curve(on);
        }

        void solid() {
            own = 1;
            see = curve = 0;
        }

        /** The share of what lies behind that reaches the eye. */
        float through() {
            float all = see / (1 + curve * behind);
            return U.lerp(Math.min(all, DIM), all, clear);
        }

        /** How much it covers. A light colour of its own needs more than the rest leaves, or it would turn grey over something dark. */
        float cover() { return Math.max(1 - through(), share() * Math.max(Color.red(body), Math.max(Color.green(body), Color.blue(body))) / 255f); }
        private float share() { return U.lerp(1, own, clear); }

        /** How far glow and shadow reach around it. */
        static int margin() { return (int) Math.ceil(U.f(52.5f)); }

        void draw(Canvas c, float l, float t, float r, float b, float corner, float alpha) {
            if (alpha <= 0 || r <= l || b <= t) return;
            corner = Math.min(corner, Math.min(r - l, b - t) / 2);
            float cover = cover(), own = share() / 255;
            if (alone) {
                hole.setAlpha(Math.round(255 * alpha));
                c.drawRoundRect(l, t, r, b, corner, corner, hole);
            }
            if (shader == null || !c.isHardwareAccelerated()) {         // a shader like this exists only on the graphics chip
                fill.setColor(Look.alpha(body, Math.max(cover, .93f) * alpha));
                c.drawRoundRect(l, t, r, b, corner, corner, fill);
                if (width <= 0) return;
                float o = width / 2;
                edge.setStrokeWidth(width);
                edge.setColor(Look.alpha(line, strength * alpha));
                c.drawRoundRect(l + o, t + o, r - o, b - o, corner - o, corner - o, edge);
                return;
            }
            float u = U.k * .75f, m = margin();         // the numbers in the shader are pixels of a screen 1440 wide
            shader.setFloatUniform("box", (l + r) / 2, (t + b) / 2, (r - l) / 2, (b - t) / 2);
            shader.setFloatUniform("form", corner, width, Math.max(1, band * born), m);
            shader.setFloatUniform("body", Color.red(body) * own, Color.green(body) * own, Color.blue(body) * own, cover);
            shader.setFloatUniform("line", Color.red(line) / 255f, Color.green(line) / 255f, Color.blue(line) / 255f, strength);
            shader.setFloatUniform("light", rim, gloss, glow, shade);
            shader.setFloatUniform("sweep", sweep * ((r - l) * .83f + (b - t) * .55f + 700 * u) - 350 * u, 170 * u, sweep < 0 ? 0 : run, thin);
            shader.setFloatUniform("press", pressX, pressY, 205 * u, press);
            shader.setFloatUniform("more", u, alpha);
            c.drawRect(l - m, t - m, r + m, b + m, paint);
        }

        /** Light falls from the top left. The edge is clearer than the rest, but its own colour stays in full there too. In order: the glass, light on its edge, shine, the light that runs over it, the finger's, the outline; around it glow and shadow. */
        static final String TEXT = """
                uniform vec4 box;
                uniform vec4 form;
                uniform vec4 body;
                uniform vec4 line;
                uniform vec4 light;
                uniform vec4 sweep;
                uniform vec4 press;
                uniform vec2 more;
                float away(vec2 p) {
                    vec2 q = abs(p) - box.zw + vec2(form.x);
                    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - form.x;
                }
                vec4 main(vec2 p) {
                    vec2 c = p - box.xy;
                    float u = more.x;
                    float d = away(c);
                    float inside = clamp(0.5 - d, 0.0, 1.0);
                    vec2 n = vec2(away(c + vec2(1.0, 0.0)) - away(c - vec2(1.0, 0.0)), away(c + vec2(0.0, 1.0)) - away(c - vec2(0.0, 1.0)));
                    float lit = dot(n / max(length(n), 0.0001), vec2(-0.5145, -0.8575));
                    float two = pow(max(abs(lit), 0.0001), 2.6) * (lit > 0.0 ? 1.0 : 0.62);
                    vec4 o = vec4(0.0);
                    if (inside > 0.0) {
                        float deep = max(-d, 0.0);
                        float t = clamp(deep / form.z, 0.0, 1.0);
                        float edge = 1.0 - smoothstep(0.0, 1.0, t);
                        float a = max(body.w - (1.0 - body.w) * edge * sweep.w, max(body.r, max(body.g, body.b)));
                        vec3 g = min(body.rgb, vec3(a));
                        float behind = deep - form.y;
                        float hair = (behind - 1.6 * u) / (1.5 * u);
                        g += light.x * step(0.0, behind) * two * (exp(-max(behind, 0.0) / (form.z * 0.34)) * 0.20 + exp(-hair * hair) * 0.34) * vec3(0.93, 1.0, 1.0);
                        g += vec3(light.y * smoothstep(0.15, 1.0, 0.5 - c.y / (2.0 * box.w)) * 0.16 * smoothstep(0.0, 0.5, t));
                        float ring = form.y > 0.0 ? clamp(0.5 + form.y * 0.5 - abs(deep - form.y * 0.5), 0.0, 1.0) : 0.0;
                        float s = (dot(c + box.zw, vec2(0.83, 0.55)) - sweep.x) / sweep.y;
                        float run = sweep.z * exp(-s * s);
                        g += run * (ring * 1.1 + exp(-max(behind, 0.0) / (18.0 * u)) * 0.18) * line.rgb;
                        vec2 q = (p - press.xy) / press.z;
                        g += press.w * (exp(-dot(q, q)) * 0.16 + edge * 0.10) * vec3(0.55, 1.0, 1.0);
                        float k = ring * clamp(line.w * mix(1.0, 0.42 + two * 0.95, light.x * step(0.01, light.x)), 0.0, 1.0);
                        g = mix(g, line.rgb * (1.0 + run * 0.4) + vec3(two * light.x * 0.22), k);
                        a = mix(a, 1.0, k);
                        o = vec4(clamp(g, vec3(0.0), vec3(a)), a) * inside;
                    }
                    if (inside < 1.0) {
                        float far = max(d, 0.0);
                        float glow = light.z * exp(-far / (15.0 * u)) * (0.35 + two);
                        float low = max(away(c - vec2(0.0, 10.0 * u)), 0.0) / (34.0 * u);
                        float shade = light.w * exp(-low * low);
                        o += vec4(line.rgb * glow, max(shade, glow)) * (1.0 - inside) * (1.0 - smoothstep(form.w * 0.7, form.w, far));
                    }
                    return o * more.y;
                }
                """;
    }
}
