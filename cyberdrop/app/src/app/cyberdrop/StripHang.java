package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * The strip hung onto the app's own window, made as in the glass check. It lies above the app and below the phone's clock, and moves, shrinks and goes with the app.
 * It takes no touches at all, and the app is not told: no permission, no notice, nothing it could mind.
 */
final class StripHang {
    /** Two pictures, in which the blur is gone. */
    private static final int AFTER = 35;

    /** What the phone does here, one for each Strip; tests put their own in its place. */
    interface Phone {
        /** Hangs it on; the answer comes on any thread, 0 is good. Returned is what takes it away again. */
        Runnable hang(AccessibilityService s, View v, LayoutParams p, int window, IntConsumer answer);
        /** What hangs there already once more, onto the same window: that may be on a new surface by now. If it hangs there still, nothing happens. */
        default void again(AccessibilityService s, int window, IntConsumer answer) {}
        /** For a phone that gives no answer: finds out in another way, after hang() or again(), whether the app has it; null: there is no such window just now. The answer comes on any thread. False: there is no other way. */
        default boolean ask(AccessibilityService s, int window, Consumer<Boolean> there) { return false; }
        /** It will not be asked again. */
        default void end() {}
    }

    static Supplier<Phone> phone = Hook::new;

    final StripView view;
    /** The phone has said something about it; it has begun to come; the app did not have it when it was asked, and how often. */
    boolean answered, in, astray;
    int asked;
    private final Phone hook;
    private Runnable off;

    StripHang(Phone hook, StripView v) {
        this.hook = hook;
        view = v;
    }

    void open(AccessibilityService s, LayoutParams p, int window, IntConsumer answer) { off = hook.hang(s, view, p, window, answer); }
    boolean on(Phone p) { return hook == p; }
    void again(AccessibilityService s, int window, IntConsumer answer) { if (off != null) hook.again(s, window, answer); }
    boolean ask(AccessibilityService s, int window, Consumer<Boolean> there) { return hook.ask(s, window, there); }

    // ---- does this phone answer at all?

    /** Android can leave the answer away altogether, neither yes nor no: that is a switch in the phone's system, so what was found out about it counts only for this very version. */
    private static final String ANSWERS = "answers ", SILENT = "silent ";

    /** Only the extras' process opens this file. */
    private static SharedPreferences own(Context c) { return c.getSharedPreferences("strip", Context.MODE_PRIVATE); }

    /** No use waiting for an answer. The strip's own experience counts first, then what the glass check has seen. */
    static boolean silent(Context c) {
        String s = own(c).getString("phone", "");
        return s.equals(SILENT + Build.FINGERPRINT) || !s.equals(ANSWERS + Build.FINGERPRINT) && Prefs.of(c).getBoolean(StripOptions.SILENT, false);
    }

    static void learn(Context c, boolean silent) {
        String s = (silent ? SILENT : ANSWERS) + Build.FINGERPRINT;
        if (!s.equals(own(c).getString("phone", ""))) own(c).edit().putString("phone", s).apply();
    }

    /** The blur has come down by now, or it does here: a cut at full strength may stay behind. */
    void close() {
        Runnable r = off;
        off = null;
        if (r == null) return;
        view.down();
        view.getRootView().setVisibility(View.INVISIBLE);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                r.run();
            } catch (RuntimeException | LinkageError e) {
                Trail.add("strip: gone already, " + e.getClass().getSimpleName());
            }
        }, AFTER);
    }

    /**
     * The one surface that is hung on, again and again, as long as the strip is switched on. Android keeps every surface it was ever given for this until the
     * service ends: a new one for each page of an app would pile up in the phone. While it hangs nowhere there is nothing in it and it cannot be seen.
     */
    static final class Hook implements Phone {
        /** Android gives up on an app that does not answer after five seconds. */
        private static final int LONG = 4000;

        private SurfaceControlViewHost host;
        private SurfaceControlViewHost.SurfacePackage pack;
        private FrameLayout box;
        private int wide, high;
        private HandlerThread thread;
        /** What was asked last and is not answered yet, or was never answered: the app has still to hang it on. */
        private volatile Object open;
        /** The question the thread has still to come back with. */
        private volatile Object asks;

        @Override public Runnable hang(AccessibilityService s, View v, LayoutParams p, int window, IntConsumer answer) {
            if (box != null && box.getChildCount() > 0) off(box.getChildAt(0));         // was just about to go
            if (host != null && (wide != p.width || high != p.height)) release();       // another length, or another size of the screen
            try {
                if (host == null) make(s, p);
                box.addView(v, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                box.setVisibility(View.VISIBLE);
                on(s, window, answer);
            } catch (RuntimeException | LinkageError e) {
                release();
                throw e;
            }
            return () -> off(v);
        }

        private void on(AccessibilityService s, int window, IntConsumer answer) {
            SurfaceControl c = pack.getSurfaceControl();
            Object me = open = new Object();
            long since = SystemClock.uptimeMillis();
            s.attachAccessibilityOverlayToWindow(window, c, Runnable::run, code -> {
                done(me, since);
                answer.accept(code);
            });
            try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                t.setLayer(c, 1).setVisibility(c, true).apply();
            }
        }

        /** After five seconds the phone answers for an app that hangs, and that one may still do it. */
        private void done(Object me, long since) { if (open == me && SystemClock.uptimeMillis() - since < LONG) open = null; }

        @Override public void again(AccessibilityService s, int window, IntConsumer answer) { if (pack != null) on(s, window, answer); }

        /**
         * The app itself hangs the strip onto its window, on its main thread, and works off what it is asked in the order in which it comes. So when it answers a question that
         * was put after that, the strip hangs. It is asked for its window and nothing that is in it. None: it is just not to be seen.
         */
        @Override public boolean ask(AccessibilityService s, int window, Consumer<Boolean> there) {
            if (asks != null) leave();
            if (thread == null) (thread = new HandlerThread("strip asks")).start();
            Object me = open, mine = asks = new Object();
            return new Handler(thread.getLooper()).post(() -> {
                long t = SystemClock.uptimeMillis();
                Boolean yes = null;
                try {
                    for (AccessibilityWindowInfo w : s.getWindows()) if (w.getId() == window) yes = w.getRoot(0) != null;
                } catch (RuntimeException e) { /* it is gone already */ }
                if (asks == mine) asks = null;
                done(me, t);
                there.accept(yes);
            });
        }

        /** The thread still waits for an app that does not answer; the next question gets another one. */
        private void leave() {
            if (thread != null) thread.quitSafely();
            thread = null;
            asks = null;
        }

        private void make(AccessibilityService s, LayoutParams p) {
            Display d = s.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            box = new FrameLayout(s);
            wide = p.width;
            high = p.height;
            host = new SurfaceControlViewHost(s, d, (IBinder) new Binder());
            p.inputFeatures |= LayoutParams.INPUT_FEATURE_NO_INPUT_CHANNEL;
            host.setView(box, p);
            pack = host.getSurfacePackage();
        }

        private void off(View v) {
            if (box == null || v.getParent() != box) return;
            box.setVisibility(View.INVISIBLE);
            box.removeView(v);
            if (pack == null) return;
            if (open != null) {         // an app that hangs would hang it on later, away from where it is by then: let it have this one
                open = null;
                leave();
                release();
                return;
            }
            try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                t.reparent(pack.getSurfaceControl(), null).apply();
            }
        }

        private void release() {
            SurfaceControlViewHost h = host;
            SurfaceControlViewHost.SurfacePackage k = pack;
            host = null;
            pack = null;
            box = null;
            if (k != null) k.release();
            if (h != null) h.release();
        }

        /** After the last one has gone. */
        @Override public void end() {
            leave();
            new Handler(Looper.getMainLooper()).postDelayed(this::release, 2 * AFTER);
        }
    }
}
