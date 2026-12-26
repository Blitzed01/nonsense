package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.HardwareBufferRenderer;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.hardware.SyncFence;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewTreeObserver;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * A picture of the screen behind the panel, asked for when the finger comes down, and four small softened copies of it.
 * Nothing is ever stored: the full picture is given back at once, the copies go when the panel is closed.
 */
final class Shot {
    static final class Pics {
        /** Softness in screen pixels (sigma): about 2, 9, 27 and 80. Steps of three, so two of them can be mixed without a double image. */
        final Bitmap fine, mid, soft, deep;
        final int w, h;
        /** How much the softest copy differs from the one before it, 0..255; -1 for the first since the panel was closed. */
        float moved = -1;

        Pics(Bitmap fine, Bitmap mid, Bitmap soft, Bitmap deep, int w, int h) {
            this.fine = fine;
            this.mid = mid;
            this.soft = soft;
            this.deep = deep;
            this.w = w;
            this.h = h;
            light = measure();
        }

        final Light light;

        /** From the copy that is about as soft as the cards show it. On the worker thread, like all that makes a picture. */
        private Light measure() {
            Bitmap b = null;
            try {
                b = readable(soft);
                int w = b.getWidth(), h = b.getHeight();
                if (w < Light.ACROSS || h < Light.DOWN) return Light.NONE;
                int[] p = new int[w * h];
                b.getPixels(p, 0, w, 0, 0, w, h);
                float[] most = new float[Light.ACROSS * Light.DOWN], least = new float[most.length];
                java.util.Arrays.fill(least, 1);
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int c = p[y * w + x], i = y * Light.DOWN / h * Light.ACROSS + x * Light.ACROSS / w;
                    float v = (.2126f * (c >> 16 & 255) + .7152f * (c >> 8 & 255) + .0722f * (c & 255)) / 255;
                    if (v > most[i]) most[i] = v;
                    if (v < least[i]) least[i] = v;
                }
                return new Light(most, least, this.w, this.h);
            } catch (RuntimeException | LinkageError | OutOfMemoryError e) {        // then it counts as unknown
                Trail.add("brightness: " + e);
                return Light.NONE;
            } finally {
                if (b != null && b != soft) b.recycle();
            }
        }
    }

    /** How bright it is behind the panel where it is brightest and where it is darkest, in fields: what the colours of a look have to be readable over. 0 black, 1 white. Never changes. */
    static final class Light {
        static final int ACROSS = 12, DOWN = 26;
        /** Nobody knows: the worst it can be. */
        static final Light NONE = new Light(null, null, 1, 1);
        private final float[] most, least;
        private final float wide, high;

        private Light(float[] most, float[] least, int w, int h) {
            this.most = most;
            this.least = least;
            wide = w / (float) ACROSS;
            high = h / (float) DOWN;
        }

        /** Both together, in each field the brighter one at its brightest and the darker one at its darkest. */
        Light and(Light o) {
            if (most == null || o.most == null) return NONE;
            float[] m = most.clone(), l = least.clone();
            for (int i = 0; i < m.length; i++) {
                m[i] = Math.max(m[i], o.most[i]);
                l[i] = Math.min(l[i], o.least[i]);
            }
            return new Light(m, l, Math.round(wide * ACROSS), Math.round(high * DOWN));
        }

        /**
         * The highest (bright) or lowest brightness within a part of the screen. A field beside it counts the more the nearer it is, and all of it once it is touched:
         * so nothing jumps when that part moves, and it is never taken for easier to read than it is.
         */
        float at(float l, float t, float r, float b, boolean bright) {
            if (most == null) return bright ? 1 : 0;
            float x = Math.max(0, l / wide), y = Math.max(0, t / high), right = Math.min(ACROSS, r / wide), below = Math.min(DOWN, b / high), v = 0;
            for (int j = Math.max(0, Math.min(DOWN - 1, (int) y) - 1), n = Math.min(DOWN - 1, (int) below + 1); j <= n; j++) for (int i = Math.max(0, Math.min(ACROSS - 1, (int) x) - 1), m = Math.min(ACROSS - 1, (int) right + 1); i <= m; i++) {
                float k = near(i, x, right) * near(j, y, below);
                if (k > 0) v = Math.max(v, k * (bright ? most[j * ACROSS + i] : 1 - least[j * ACROSS + i]));
            }
            return bright ? v : 1 - v;
        }

        /** 1 where field i is touched by what lies from a to b, 0 when a whole field is between them. */
        private static float near(int i, float a, float b) { return 1 - Math.min(1, Math.max(0, Math.max(a - i - 1, i - b))); }
    }

    private static final int GAP = 340;         // Android refuses a second picture within 333 ms
    private static final int LATE = 1500;       // no answer after so many ms: there will be none
    private static final int SLOW = 300;        // from here on a picture is worth a line in the log
    private static final int HANGS = 1500;      // ms for one softened copy. A slow phone may need them for its first; a late picture just fades in
    private static final int COUNTS = 50;       // so many ms after leaveOut() the mark counts, should the phone not say so
    /** Less than this (Pics.moved) and nothing moves behind the panel. */
    static final float STILL = .5f;
    private static final ColorSpace SRGB = ColorSpace.get(ColorSpace.Named.SRGB);

    private final AccessibilityService service;
    private final Handler work, main = new Handler(Looper.getMainLooper());
    private final Consumer<Pics> got;
    private final boolean able;
    private volatile int turn;
    /** When this process last asked for a picture, whoever it was (see Bright): the phone counts them all together. */
    static long asked;
    private boolean waits;
    private int[] made;                         // the softest copy of the picture that is just being made; worker thread only
    private volatile int[] last;                // that of the last one that got through, the next is measured against it: one that was thrown away nobody has seen
    private boolean told;                       // how long the first one took stands in the log; worker thread only
    /** How many ms the phone needed for the last picture of look(). */
    volatile int took;

    /** got is called on the main thread. */
    Shot(AccessibilityService s, Handler work, Consumer<Pics> got) {
        service = s;
        this.work = work;
        this.got = got;
        able = able(s);
        if (!able) Trail.add("pictures: the phone does not allow them yet");
    }

    boolean able() { return able; }

    /** What the phone itself goes by for the running service. */
    static boolean able(AccessibilityService s) {
        AccessibilityServiceInfo i = s.getServiceInfo();
        return i != null && (i.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT) != 0;
    }

    /** Call it first thing when the finger comes down, before the panel is woken. own: the panel, so that it never sees itself; or null. */
    void take(View own) {
        if (!able) return;
        int mine = ++turn;
        waits = true;
        long wait = asked + GAP - SystemClock.uptimeMillis();
        if (asked != 0 && wait > 0) main.postDelayed(() -> { if (mine == turn) take(own); }, wait);          // somebody else may have asked meanwhile
        else ask(mine, own);
    }

    /** A picture is wanted, but the phone has not been asked for it yet: it will show the screen as it is then, not as it is now. */
    boolean waits() { return waits; }

    /** The panel is closed, or the check left: nothing more is asked for, and whatever still arrives is thrown away. */
    void drop() {
        turn++;
        waits = false;
        last = null;
    }

    /**
     * The screen exactly as it is, panel included, a quarter as wide and in main memory. For checks only, from the main thread.
     * got is called exactly once, on the worker or the main thread: with null when the phone refuses or does not answer.
     */
    void look(Consumer<Bitmap> got) {
        if (!able) {
            got.accept(null);
            return;
        }
        int mine = ++turn;                      // no other picture meanwhile, and nothing left out: here the panel has to be seen
        waits = false;
        long wait = Math.max(asked == 0 ? 0 : asked + GAP - SystemClock.uptimeMillis(), left != null ? 50 : 0);
        putBack();
        if (wait > 0) {
            main.postDelayed(() -> { if (mine == turn) look(got); else got.accept(null); }, wait);
            return;
        }
        long t0 = asked = SystemClock.uptimeMillis();
        AtomicBoolean said = new AtomicBoolean();
        Consumer<Bitmap> once = b -> { if (said.compareAndSet(false, true)) got.accept(b); };
        main.postDelayed(() -> once.accept(null), LATE);
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, work::post, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                    int ms = (int) (SystemClock.uptimeMillis() - t0);
                    Bitmap big = null, seen = null;
                    try (HardwareBuffer b = r.getHardwareBuffer()) {
                        big = Bitmap.wrapHardwareBuffer(b, r.getColorSpace());
                        if (big != null) seen = readable(quarter(big, Shot::render));
                    } catch (Exception | LinkageError | OutOfMemoryError e) {
                        Trail.add("look: " + e);
                    } finally {
                        if (big != null) big.recycle();
                    }
                    took = ms;
                    once.accept(seen);
                }

                @Override public void onFailure(int code) {
                    Trail.add("look refused: " + code);
                    once.accept(null);
                }
            });
        } catch (RuntimeException | LinkageError e) {
            Trail.add("look: " + e);
            once.accept(null);
        }
    }

    static Bitmap readable(Bitmap b) { return b.copy(Bitmap.Config.ARGB_8888, false); }

    private void ask(int mine, View own) {
        boolean[] sent = {false};
        Runnable go = () -> {
            if (sent[0] || mine != turn) return;
            sent[0] = true;
            shoot(mine);
        };
        if (leaveOut(own, go)) main.postDelayed(go, COUNTS);
        else go.run();
    }

    private void shoot(int mine) {
        long t0 = asked = SystemClock.uptimeMillis();
        waits = false;
        Runnable done = () -> { if (mine == turn) putBack(); };        // the mark of a newer picture is not this one's to take away; one that nobody wants any more goes by itself, see leaveOut()
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, work::post, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                    main.post(done);
                    long t1 = SystemClock.uptimeMillis();
                    Pics p = null;
                    try (HardwareBuffer b = r.getHardwareBuffer()) {
                        if (mine == turn) p = make(b, r.getColorSpace());
                    } catch (Exception | LinkageError | OutOfMemoryError e) {
                        Trail.add("picture: " + e);
                    }
                    Pics q = p;
                    if (q == null) return;
                    long t2 = SystemClock.uptimeMillis();
                    // not each of them: there is one for every pull, and one a second while something moves behind the panel
                    if (!told || t2 - t0 > SLOW) Trail.add("picture after " + (t1 - t0) + " + " + (t2 - t1) + " ms");
                    told = true;
                    int[] now = made;
                    made = null;
                    main.post(() -> {
                        if (mine != turn) return;
                        last = now;
                        got.accept(q);
                    });
                }

                @Override public void onFailure(int code) {
                    main.post(done);
                    Trail.add("picture refused: " + code);
                }
            });
        } catch (RuntimeException | LinkageError e) {
            done.run();
            Trail.add("picture: " + e);
        }
    }

    // ---- the panel's own surface is left out of the picture, only for that moment (hidden calls, see App.openHidden)

    private boolean waiting;
    private SurfaceControl left;
    /** The picture is taken, or it never comes: the owner's own screenshots show the panel again. */
    private final Runnable back = this::putBack;

    /** True: the panel is there and got its mark. That counts only from the phone's next frame on, a picture asked for before still shows the panel: go runs as soon as it does. */
    private boolean leaveOut(View own, Runnable go) {
        if (own == null) return false;
        waiting = true;
        main.removeCallbacks(back);
        main.postDelayed(back, 1000);
        if (flag(surface(own), go)) return true;
        // the panel sleeps without a surface: the new one is marked just before its first frame
        own.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                own.getViewTreeObserver().removeOnPreDrawListener(this);
                if (waiting) flag(surface(own), null);
                return true;
            }
        });
        return false;
    }

    private boolean flag(SurfaceControl s, Runnable go) {
        if (s == null || !mark(s, true, go == null ? null : () -> main.post(go))) return false;
        left = s;
        return true;
    }

    private void putBack() {
        waiting = false;
        main.removeCallbacks(back);
        if (left != null) mark(left, false, null);
        left = null;
    }

    private static SurfaceControl surface(View v) {
        try {
            SurfaceControl s = v.getViewRootImpl() == null ? null : v.getViewRootImpl().getSurfaceControl();
            return s != null && s.isValid() ? s : null;
        } catch (LinkageError | RuntimeException e) {
            return null;
        }
    }

    /** counts: runs, on any thread, as soon as the phone goes by it; or null. */
    private static boolean mark(SurfaceControl s, boolean on, Runnable counts) {
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            if (!s.isValid()) return false;
            t.setSkipScreenshot(s, on);
            if (counts != null) t.addTransactionCommittedListener(Runnable::run, counts::run);
            t.apply();
            return true;
        } catch (LinkageError | RuntimeException e) {
            Trail.add("skip flag: " + e);
            return false;
        }
    }

    // ---- the copies

    /** Worker thread only. */
    private Pics make(HardwareBuffer buffer, ColorSpace space) throws Exception {
        Bitmap big = Bitmap.wrapHardwareBuffer(buffer, space);
        if (big == null) throw new IllegalStateException("no bitmap");
        Pics p;
        try {
            p = copies(big, Shot::render);
        } finally {
            big.recycle();
        }
        int w = p.deep.getWidth(), h = p.deep.getHeight();
        int[] before = last, now = new int[w * h];
        readable(p.deep).getPixels(now, 0, w, 0, 0, w, h);
        if (black(now, w)) return null;
        made = now;
        if (before != null) p.moved = moved(before, now);
        return p;
    }

    /** Mean difference of two pictures, 0..255. */
    static float moved(int[] a, int[] b) {
        if (a.length != b.length) return 255;
        long sum = 0;
        for (int i = 0; i < a.length; i++) for (int s = 0; s < 24; s += 8) sum += Math.abs((a[i] >> s & 255) - (b[i] >> s & 255));
        return sum / 3f / a.length;
    }

    /** A protected app (bank, copy-protected film) comes out black, only the phone's own bars are there. Then better no picture than black edges. */
    static boolean black(int[] p, int w) {
        int h = p.length / w;
        for (int i = h * 12 / 100 * w; i < h * 88 / 100 * w; i++) if ((p[i] & 0xFCFCFC) != 0) return false;
        return true;
    }

    interface Render { Bitmap draw(RenderNode n, int w, int h) throws Exception; }

    /**
     * Half as wide twice: together the mean of 4 x 4 pixels. Drawn plainly, as for Bright, because a shader of our own would hold on to the full picture (18 MB) until Java next
     * clears its memory, which in a process that sleeps may be hours.
     */
    private static Bitmap quarter(Bitmap big, Render out) throws Exception {
        Bitmap half = Bright.half(big, out);
        try {
            return Bright.half(half, out);
        } finally {
            half.recycle();
        }
    }

    static Pics copies(Bitmap big, Render out) throws Exception {
        Bitmap fine = quarter(big, out);
        int w = (fine.getWidth() + 1) / 2, h = (fine.getHeight() + 1) / 2;
        Consumer<Canvas> half = c -> {
            c.scale(.5f, .5f);
            c.drawBitmap(fine, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
        };
        return new Pics(fine, out.draw(node(w, h, 9 / 8f, half), w, h), out.draw(node(w, h, 27 / 8f, half), w, h), out.draw(node(w, h, 80 / 8f, half), w, h), big.getWidth(), big.getHeight());
    }

    /**
     * Softens a small picture and draws glass of every kind once where nobody sees it: the phone prepares a shader when it is first used, for each way of laying it over
     * what is there, and the first pull should not wait for that. route: how the glass is made now, that comes first. Worker thread.
     */
    static void warm(int route) {
        int n = 512;
        try {
            Pics p = copies(render(node(n, n, 0, c -> c.drawColor(0xFF808080)), n, n), Shot::render);       // like the real one it has to lie on the graphics chip already
            for (int r : route == Glass.LIVE ? new int[] {Glass.LIVE, Glass.PICTURE} : new int[] {Glass.PICTURE, Glass.LIVE}) {
                Glass g = new Glass(ms -> { });
                if (Looks.now().glassy) g.skin(Looks.now());
                g.made(r);
                g.size(n, 64);
                g.show(p);
                SystemClock.sleep(2);                   // at the very moment it comes a picture is not to be seen yet
                render(node(n, n, 0, c -> {
                    g.begin(0);
                    if (r == Glass.PICTURE) g.backdrop(c, n, n, 1);
                    g.darken(c, n, n, .5f, 1);
                    for (float a : new float[] {1, .5f}) g.card(c, Glass.CARD, 8, 8, n - 8, n - 8, 46, Look.CYAN, a);       // at rest, and on its way
                    g.disc(c, 128, 128, 64, Glass.RING, 1);
                    g.lit(c, 384, 128, 64, 1, 0, true);
                    g.words(c, 64, 256, 448, 320, 1);
                    g.clear(c, n, 64, .5f, 1, 1);
                }), n, n);
            }
        } catch (Exception | LinkageError | OutOfMemoryError e) {
            Trail.add("warm: " + e);
        }
    }

    /** A drawing, softened by sigma (in its own pixels). RenderEffect counts in "radius": sigma = 0.57735 r + 0.5. */
    private static RenderNode node(int w, int h, float sigma, Consumer<Canvas> drawing) {
        RenderNode n = new RenderNode("glass");
        n.setPosition(0, 0, w, h);
        drawing.accept(n.beginRecording(w, h));
        n.endRecording();
        if (sigma <= .5f) return n;
        float r = (sigma - .5f) / .57735f;
        n.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
        RenderNode root = new RenderNode("glass root");
        root.setPosition(0, 0, w, h);
        RecordingCanvas c = root.beginRecording(w, h);
        c.drawRenderNode(n);
        root.endRecording();
        return root;
    }

    /** Draws off the screen into a new picture that stays on the graphics chip. */
    static Bitmap render(RenderNode n, int w, int h) throws Exception {
        try (HardwareBuffer b = HardwareBuffer.create(w, h, HardwareBuffer.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT); HardwareBufferRenderer r = new HardwareBufferRenderer(b)) {
            r.setContentRoot(n);
            CountDownLatch done = new CountDownLatch(1);
            HardwareBufferRenderer.RenderResult[] result = {null};
            r.obtainRenderRequest().setColorSpace(SRGB).draw(Runnable::run, x -> {
                result[0] = x;
                done.countDown();
            });
            if (!done.await(HANGS, TimeUnit.MILLISECONDS)) throw new IllegalStateException("too slow");
            if (result[0].getStatus() != HardwareBufferRenderer.RenderResult.SUCCESS) throw new IllegalStateException("status " + result[0].getStatus());
            try (SyncFence f = result[0].getFence()) {
                f.await(Duration.ofMillis(HANGS));
            }
            Bitmap out = Bitmap.wrapHardwareBuffer(b, SRGB);
            if (out == null) throw new IllegalStateException("no picture");
            return out;
        }
    }
}
