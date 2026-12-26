package app.cyberdrop;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * The windows of the glass check: eight boxes, each made in another way, and a strip over the status bar in three ways. The boxes belong to the
 * accessibility service and are made exactly like the panel's window. No box takes a touch, every window goes by itself after a while,
 * and all of them go at once when the page is left or the dropdown opens.
 */
final class Trial {
    interface Maker { LayoutParams at(int w, int h, String name); }
    interface Page {
        /** All windows are gone although the page did not ask for it. late: because they had been there long enough, else because the dropdown opened. */
        void gone(boolean late);
    }

    static final int COUNT = 8;
    /** What stripes below a box keep if nothing is blurred: the film of a card takes some of them already. */
    static final float[] CLEAR = {1, 1, .38f, 1, 1, .38f, .38f, 1};
    /** So many ms, then the windows go, whatever happened to the page. */
    private static final int BOXES = 120000, STRIP = 90000;
    private static final int BLUR = Skin.radius(StripView.SOFT), DOWN = 120;        // of the strip: radius, and how far it reaches down into the app, in pixels of a screen 1440 wide

    final Shot shot;
    /** Which box each window is; empty while there are none. */
    private final List<Box> all = new ArrayList<>();
    private final Context context;
    private final WindowManager windows;
    private final Maker maker;
    private final Page page;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Shot.Pics first, last;
    private View strip;
    private Runnable unhang;
    private volatile int answer = -1;
    private final Runnable late = () -> leave(true);

    Trial(Context c, WindowManager w, Maker m, Shot shot, Page page) {
        context = c;
        windows = w;
        maker = m;
        this.shot = shot;
        this.page = page;
    }

    // ---- pictures

    /** A picture arrived that nobody asked for by look(): the first one is the still background of boxes 6 and 7. */
    void picture(Shot.Pics p) {
        last = p;
        if (first != null) return;
        first = p;
        for (Box b : all) b.show(p);
    }

    boolean hasPicture() { return first != null; }

    /** The newest picture since the last call, or null. */
    Shot.Pics newest() {
        Shot.Pics p = last;
        last = null;
        return p;
    }

    /** A picture in which the box with this index should be missing. */
    void without(int i) { if (i < all.size()) shot.take(all.get(i)); }

    // ---- the boxes

    boolean boxes() { return !all.isEmpty(); }

    /** Puts them there, at full strength. where: their places on the screen. */
    void boxes(Rect[] where, float scale) {
        close();
        main.postDelayed(late, BOXES);
        for (int i = 0; i < where.length; i++) {
            LayoutParams p = maker.at(where[i].width(), where[i].height(), "Glass check " + (i + 1));
            p.x = where[i].left;
            p.y = where[i].top;
            Box b = new Box(context, i + 1, where[i], scale);
            b.show(first);
            try {
                windows.addView(b, p);
                all.add(b);
            } catch (RuntimeException e) {          // the service is just ending
                Trail.add("glass check: no window, " + e);
                close();
                return;
            }
        }
    }

    void tick(int i, boolean on) { if (i < all.size()) all.get(i).tick(on); }

    /** The blur of boxes 1 and 2 with this radius. */
    void radius(int r) { for (int i = 0; i < 2 && i < all.size(); i++) all.get(i).soften(r); }

    /** All at full strength and to be seen again. */
    void full() {
        for (Box b : all) {
            b.setVisibility(View.VISIBLE);
            b.now = -1;             // said again in any case: the window may have got a new surface
            b.open(1);
        }
    }

    /** The first two windows half see-through: does the blur below them get half as strong too? */
    void fade(float a) {
        for (int i = 0; i < 2 && i < all.size(); i++) {
            LayoutParams p = (LayoutParams) all.get(i).getLayoutParams();
            p.alpha = a;
            windows.updateViewLayout(all.get(i), p);
        }
    }

    /** A: down to 1, hidden, then taken away, as the panel does it. B: hidden at full strength. C: down to 0 while it can be seen, then hidden. */
    void hide(char way) {
        for (Box b : all) {
            if (way == 'A') b.soften(1);
            if (way == 'C') b.soften(0);
            b.setVisibility(View.INVISIBLE);
            if (way == 'A') b.post(b::none);
        }
    }

    /** Grows and shrinks the blur three times as a pull does, within 4.2 seconds. */
    void pull() {
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1).setDuration(700);
        a.setRepeatCount(5);
        a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        a.addUpdateListener(x -> { for (Box b : all) b.open((float) x.getAnimatedValue()); });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) { full(); }
        });
        a.start();
    }

    // ---- the strip over the status bar

    /** Shows it in one way (Findings.HUNG, RIGHT, PLAIN). Null when it is there, else what went wrong. */
    String strip(Activity a, android.accessibilityservice.AccessibilityService s, int way, int bar, float scale) {
        close();
        int h = bar + Math.round(DOWN * scale);
        LayoutParams p = new LayoutParams(a.getWindow().getDecorView().getWidth(), h, LayoutParams.TYPE_APPLICATION_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCHABLE | LayoutParams.FLAG_LAYOUT_IN_SCREEN | LayoutParams.FLAG_LAYOUT_NO_LIMITS | LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);
        p.windowAnimations = 0;
        p.setTitle("Glass check strip");
        View v = strip = new View(way == Findings.HUNG ? s : a.getApplicationContext());
        answer = -1;
        try {
            if (way == Findings.HUNG) hang(a, s, v, p);
            else over(a, v, p, way == Findings.RIGHT);
        } catch (RuntimeException | LinkageError e) {
            close();
            return e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage().substring(0, Math.min(120, e.getMessage().length())));
        }
        main.postDelayed(late, STRIP);
        v.post(() -> SemBlur.put(v, Math.round(BLUR * scale), 1f, bar / (float) h, 180, false));
        return null;
    }

    /** What the phone said to hanging it on: 0 is good, everything above is a refusal, -1 nothing yet. */
    int answer() { return answer; }

    /** Hung onto the page's own window, as it would be onto an app's: below the phone's bar, and it moves along with the app. */
    private void hang(Activity a, android.accessibilityservice.AccessibilityService s, View v, LayoutParams p) {
        int id = -1;
        for (AccessibilityWindowInfo w : s.getWindows()) if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && w.isActive()) id = w.getId();
        if (id < 0) throw new IllegalStateException("the page's window was not found");
        SurfaceControlViewHost host = new SurfaceControlViewHost(s, a.getWindowManager().getDefaultDisplay(), new Binder());
        unhang = host::release;
        p.inputFeatures |= LayoutParams.INPUT_FEATURE_NO_INPUT_CHANNEL;         // takes no touches at all
        host.setView(v, p);
        SurfaceControlViewHost.SurfacePackage k = host.getSurfacePackage();
        SurfaceControl c = k.getSurfaceControl();
        unhang = () -> {
            try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                t.reparent(c, null).apply();
            }
            k.release();
            host.release();
        };
        s.attachAccessibilityOverlayToWindow(id, c, Runnable::run, code -> {
            Trail.add("glass check: strip hung on, answer " + code + " (0 is good)");
            answer = code;
        });
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            t.setLayer(c, 1).setVisibility(c, true).apply();
        }
    }

    /**
     * A window of its own. The new right puts it below the icons of the phone's bar; a plain one lies there too, but Android makes it paler (80 %), because it lets
     * touches through. Over other apps it would have to do that as well, so the owner judges it as pale as it would be.
     */
    private void over(Activity a, View v, LayoutParams p, boolean right) {
        WindowManager w = a.getApplicationContext().getSystemService(WindowManager.class);
        if (right) p.setSystemApplicationOverlay(true);
        w.addView(v, p);
        unhang = () -> w.removeViewImmediate(v);
    }

    // ---- the end

    private void leave(boolean late) {
        close();
        page.gone(late);
    }

    /** The dropdown opens, or the service ends. */
    void interrupt() { leave(false); }

    /** Hides everything that is there, at once, and takes it away as soon as nothing of it is to be seen: the blur of a window that just vanishes might stay behind. */
    void close() {
        main.removeCallbacksAndMessages(null);
        List<Box> old = new ArrayList<>(all);
        View s = strip;
        Runnable u = unhang;
        all.clear();
        strip = null;
        unhang = null;
        if (old.isEmpty() && u == null) return;
        for (Box b : old) {
            b.soften(1);
            b.setVisibility(View.INVISIBLE);
        }
        if (s != null) {
            SemBlur.put(s, 1);
            s.setVisibility(View.INVISIBLE);
        }
        // a handler of its own: the next close() empties the other one
        new Handler(Looper.getMainLooper()).post(() -> {
            for (Box b : old) remove(() -> windows.removeViewImmediate(b));
            if (u != null) remove(u);
        });
    }

    private static void remove(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException | LinkageError e) {
            Trail.add("glass check: gone already, " + e.getClass().getSimpleName());
        }
    }

    // ----

    private static final class Box extends FrameLayout {
        private final int kind;
        private final String number;
        private final Rect at;
        private final float scale;
        private final Glass glass = new Glass(this::postInvalidateDelayed);
        private final Paint line = Look.line(0xFF000000, 2), back = Look.fill(0xE6000000), text = Look.fill(0xFFFFFFFF), mark = Look.line(0xFF000000, 1), lit = Look.fill(Look.YELLOW);
        private boolean ticked;
        private float open = 1;
        private int now = -1;

        Box(Context c, int kind, Rect at, float scale) {
            super(c);
            this.kind = kind;
            number = String.valueOf(kind);
            this.at = at;
            this.scale = scale;
            setWillNotDraw(false);
            text.setTextSize(64 * scale);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Look.medium(c));
            mark.setStrokeWidth(11 * scale);
            mark.setStrokeCap(Paint.Cap.ROUND);
            glass.soft(px(Glass.BLUR));
            if (kind == 5) try {
                SurfaceView s = new SurfaceView(c);
                s.getHolder().setFormat(PixelFormat.TRANSLUCENT);
                float r = 44 * scale;
                s.setBlurRegions(List.of(new android.view.RoundedRectBlurRegion(new RectF(0, 0, at.width(), at.height()), new float[] {r, r, r, r, r, r, r, r}, 1, px(100))));
                addView(s);
            } catch (LinkageError | RuntimeException e) {
                Trail.add("glass check, 5: " + e);
            }
        }

        private int px(int v) { return Math.round(v * scale); }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (kind == 4) try {
                com.android.internal.graphics.drawable.BackgroundBlurDrawable d = getViewRootImpl().createBackgroundBlurDrawable();
                d.setBlurRadius(px(100));
                d.setCornerRadius(44 * scale);
                setBackground(d);
            } catch (LinkageError | RuntimeException e) {
                Trail.add("glass check, 4: " + e);
            }
            open(1);
        }

        void show(Shot.Pics p) {
            glass.show(p);
            invalidate();
        }

        void tick(boolean on) {
            ticked = on;
            invalidate();
        }

        private int most() { return kind == 1 ? px(90) : kind == 2 || kind == 8 ? px(SemBlur.PANEL) : kind == 3 || kind == 7 ? px(Glass.BLUR) : 0; }

        void open(float o) {
            open = o;
            int r = Math.round(most() * SemBlur.curve(o));
            soften(r == most() ? r : Math.max(1, r / 4 * 4));       // the same steps as the panel
            invalidate();
        }

        void soften(int r) {
            if (most() == 0 || r == now && kind != 8) return;
            now = r;
            if (kind == 8 && r > 0) SemBlur.put(this, r, Math.max(.05f, Glass.ends(open)), Math.min(.7f, Glass.fullTo(open)), 180, false);
            else SemBlur.put(this, r);
        }

        void none() {
            if (most() == 0 || getVisibility() == VISIBLE) return;
            now = -1;
            SemBlur.none(this);
        }

        @Override protected void onDraw(Canvas c) {
            if (kind != 3 && kind != 6 && kind != 7) {
                c.drawRect(1, 1, getWidth() - 1, getHeight() - 1, line);
                return;
            }
            c.save();
            c.translate(-at.left, -at.top);         // the glass draws in screen pixels
            glass.begin(0, -2, -1, 1e6f, 2e6f, 1, 1);
            if (kind == 6) glass.pane(c, at);
            glass.card(c, Glass.CARD, at.left, at.top, at.right, at.bottom, 46 * scale, Look.CYAN, 1);
            if (kind != 3) glass.disc(c, at.right - 260 * scale, at.top + .3f * at.height(), Math.min(91 * scale, .26f * at.height()), Glass.RING, 1);      // not over the stripes, they are for measuring
            c.restore();
        }

        /** The number, and the owner's tick: above everything, always sharp. */
        @Override protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            float r = 52 * scale, x = 76 * scale, y = 76 * scale;
            c.drawCircle(x, y, r, back);
            c.drawText(number, x, y - (text.ascent() + text.descent()) / 2, text);
            if (!ticked) return;
            x = getWidth() - 76 * scale;
            c.drawCircle(x, y, r, lit);
            c.drawLine(x - .42f * r, y + .04f * r, x - .1f * r, y + .36f * r, mark);
            c.drawLine(x - .1f * r, y + .36f * r, x + .46f * r, y - .32f * r, mark);
        }
    }
}
