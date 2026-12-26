package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.PowerManager;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.StatusBarNotification;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * One extra while it is switched on: strip, charge, volume, edge or pop. It says what it wants to show; the Stage it lives on says whether it may
 * and takes its windows away when they have to go. Everything on the main thread.
 *
 * What the Stage calls below runs in a guard: an error there costs only this object. Its windows go, stop() is called, and a second later a new
 * object starts; the second error within two minutes switches this extra off. later(), work(), each() and listen() run in the same guard, and so
 * does all that is measured, laid out, drawn or touched inside its windows. What the phone calls directly (listeners of other classes) does not: an
 * error there ends the process, and is counted all the same.
 */
abstract class Surface {
    /** For where(): also over the lock screen; also during a call; also while the screen is off. */
    static final int LOCKED = 1, CALL = 2, DARK = 4;
    /** Why it has to go, for leave(): the screen went off; it rings or a call began; our dropdown is pulled; the phone was locked; the screen turned; the time is up or bye() was called. */
    static final int OFF = 0, RINGS = 1, DROPDOWN = 2, LOCK = 3, TURNED = 4, TIME = 5;
    /** As a limit, only for something that takes no touches: until hide(), or until the Stage takes it away. */
    static final long STAYS = Long.MAX_VALUE;

    interface Frame {
        /** Milliseconds since the first picture. False: that was the last one. */
        boolean at(long ms);
    }

    // ---- what belongs to the Stage; an extra leaves these alone

    Stage stage;
    String id, known = "", refused;
    boolean dead;
    /** When a finger or a key has last reached it. */
    long used;
    final List<Stage.Shown> shown = new ArrayList<>();
    final List<Stage.Job> jobs = new ArrayList<>();
    final List<Runnable> ends = new ArrayList<>();
    PowerManager.WakeLock lamp;

    // ---- what an extra says about itself. Asked often, so only constants or an option

    /** Where it may be seen at all, besides on a screen that is on and unlocked: LOCKED | CALL | DARK. Never while it rings and never over our dropdown. */
    int where() { return 0; }
    /** Wants the volume keys. The phone is asked for them exactly as long as this extra runs, so this must not change with the moment. */
    boolean keys() { return false; }
    /** Goes by the app in front: only then front() and windows() are called, and front(), window() and alone() say something. */
    boolean follows() { return false; }

    // ---- its life

    /** The look, before start() and again whenever something it goes by has changed: the look, one of its own options (keys that begin with its name), live() or calm(). */
    void skin(Skin s) {}
    /** Switched on, or the process has just come up. */
    void start() {}
    /** Switched off, or it failed. The windows are gone already, and so is all that came from later(), each() and listen(). */
    void stop() {}

    // ---- what happens on the phone. The state it tells of can also be asked for at any time, see below

    void screen(boolean on) {}
    void lock(boolean locked) {}
    /** Our dropdown comes or is gone. */
    void dropdown(boolean open) {}
    /** Nobody, RINGS or CALL, see call(). */
    void call(int state) {}
    /** Size or direction of the screen changed. The windows are gone already. */
    void turned() {}
    /** Another app is in front. null: none, as on the lock screen, or the phone has not said yet which; it comes again as soon as that is known. window: the number the phone gives its window, -1: none. */
    void front(String app, int window) {}
    /** Something about the windows on the screen changed; at most ten times a second, from the top one down. */
    void windows(List<AccessibilityWindowInfo> all) {}
    /** Every single message about windows, at once. Only for what cannot wait for windows(). Which app and which window; never read what is in it. */
    void event(AccessibilityEvent e) {}
    /**
     * A volume key (louder, quieter, mute; no other key ever gets here), if keys() says so. Not asked while the screen is off, while it rings or while our dropdown is open. True: taken. Its release then comes here in any case, whatever happened in between.
     * The phone waits half a second for the answer, everything together. So do the slow part, above all opening a window, with later(0, ...).
     */
    boolean key(KeyEvent e) { return false; }
    /** A message has arrived and the edges may light up. Nothing about it is known here. */
    void light(boolean locked) {}
    /** Only for pop: a message has arrived. n: a copy of what the list shows. known: it is a new version of one that was there. */
    void arrived(StatusBarNotification s, Ranking r, Note n, boolean known) {}
    /** Only for pop: this message is no longer there; it was read elsewhere, put away or taken back. */
    void withdrawn(String key) {}
    /** A finger touched the screen somewhere else while a pane or a window made with whole() is open; any other window needs FLAG_WATCH_OUTSIDE_TOUCH for it. */
    void tap() {}

    /**
     * This window has to go, and from now on it takes no touches. Start its way out and say how many milliseconds that takes; most is all there is: 300,
     * for the dropdown 140. Then it is taken away. Not called when it goes at once: the screen went off, the phone was locked, the screen turned. As it
     * is here, a pane leaves the way it came, and anything else is gone at once.
     */
    int leave(Object what, int why, int most) { return what instanceof Pane ? ((Pane) what).out(most) : 0; }
    /** This one is gone now. */
    void gone(Object what) {}

    /** This pane goes by another brightness behind it: it has got its own, has grown, or comes anew and nothing is known yet. Take colours that go by it again, pane.drawn(...). May come before the pane can be seen, and not at all. */
    void bright(Pane p) {}

    /** One short line for the page and the report about how it works at the moment, or null. */
    String route() { return null; }

    // ---- what an extra may ask

    /** For making views. */
    final Context context() { return stage.context; }
    /** In the extras' process the ExtraService, for pop the DropService. */
    final AccessibilityService service() { return stage.service; }
    /** The owner's options, for reading; in both processes. Written only by the settings page. */
    final SharedPreferences options() { return Prefs.of(stage.context); }
    final Skin skin() { return stage.skin; }
    /** The phone can draw its live blur right now, and the look asks for one. */
    final boolean live() { return stage.live(); }
    /** The owner has switched animations off for the whole phone: come and go without movement. When that changes, skin() is called. */
    final boolean calm() { return calm(stage.context); }
    static boolean calm(Context c) { return Feel.calm(c); }
    final boolean lit() { return stage.lit; }
    final boolean locked() { return stage.locked; }
    /** 0, RINGS or CALL. */
    final int call() { return stage.call; }
    final boolean dropdown() { return stage.dropdown; }
    final String front() { return stage.front; }
    final int window() { return stage.window; }
    /** The app in front has the whole screen: no split screen, no small window. */
    final boolean alone() { return stage.alone; }
    final Rect screen() { return stage.screen; }
    final boolean wide() { return stage.screen.width() > stage.screen.height(); }
    /** Pixels of this screen for one of a screen 1440 wide: in those the look says how far the blur reaches (Skin.radius) and the strip's length (Skin.FADE). Soft works it in by itself. */
    final float fine() { return Soft.fine(stage.screen); }
    /** Height of the status bar in pixels, also while it is hidden. */
    final int bar() { return stage.bar(); }
    /** The status bar can be seen, so the app in front is not in full screen. Asks the phone, about a millisecond. */
    final boolean barSeen() { return stage.barSeen(); }
    /** May it show something right now? show() asks the same. */
    final boolean free() { return stage.free(this); }

    /**
     * How bright and of what colour the screen is at these places (pixels of the screen) just now, for what is no pane: a pane is asked for by itself. Call
     * it before the own window opens, or that is in it. The service takes a picture for it, which nobody ever sees; got gets one Seen for each place, about
     * a tenth of a second later. False: not now, because one was asked for less than 340 ms ago, the phone does not allow it or the screen is off. True and
     * nothing comes: refused, or too late (800 ms). Never as a habit, only when something begins.
     */
    final boolean look(Consumer<Bright.Seen[]> got, Rect... where) { return stage.look(this, got, where); }
    /** Another extra fills the screen just now, and look() would see that one and not the app. */
    final boolean filled() { return stage.filled(this); }
    /** So many milliseconds until look() can be asked, as somebody has just done it; 0: now. */
    final long soon() { return Bright.soon(); }

    // ---- windows. There is no other way to open one

    /**
     * Opens a window. False: not now (dropdown, call, lock, screen off), and nothing happened. After limit milliseconds it leaves in any case, and
     * only it; a limit over 60 s, or STAYS, is only for windows that take no touches, and even with keep() one that takes some is gone three minutes after
     * the last finger or key. A window over most of the screen never takes touches; of a pane only the glass counts.
     * Called again for something that is already there its time starts anew, and it comes back if it was on its way out.
     * What the phone refuses it says with an exception; who has another way may catch it and go on.
     */
    final boolean show(View v, LayoutParams p, long limit) { return stage.show(this, v, p, limit); }
    /** A pane: the window is made around it, its way and its glow. Its time stands still while a finger is on it, and starts anew after that. */
    final boolean show(Pane p, long limit) {
        Rect r = p.needs(stage.screen);
        LayoutParams a = small(r.left, r.top, r.width(), r.height());
        a.flags |= LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        a.preferredRefreshRate = 120;           // until it has come to rest
        return stage.show(this, p, a, limit);
    }
    /** Something that is no window of its own, for example a surface hung onto another app's. remove must work whatever has happened meanwhile. */
    final boolean show(Object what, Runnable add, Runnable remove, long limit) { return stage.show(this, what, add, remove, limit); }
    /** Its time starts anew; not when it is on its way out. */
    final void keep(Object what, long limit) { stage.keep(this, what, limit); }
    /** Gone at once, without a way out. */
    final void hide(Object what) { stage.hide(this, what); }
    /** Everything this extra shows leaves the way leave() says. */
    final void bye() { stage.away(this, TIME); }
    final boolean showing() { return !shown.isEmpty(); }
    final boolean showing(Object what) { return stage.find(this, what) != null; }
    /** After changing the LayoutParams the window was opened with. */
    final void update(View v) { stage.update(this, v); }

    /** For small things: this place on the screen, touches only inside. */
    final LayoutParams small(int x, int y, int w, int h) { return params(x, y, w, h, LayoutParams.FLAG_NOT_TOUCH_MODAL); }
    /** For a picture over the whole screen. All touches go to what lies below, tap() tells of them. What moves as long as it is there may set preferredRefreshRate = 120. */
    final LayoutParams whole() { return params(0, 0, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.FLAG_NOT_TOUCHABLE | LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH); }

    private LayoutParams params(int x, int y, int w, int h, int flags) {
        LayoutParams p = new LayoutParams(w, h, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_LAYOUT_IN_SCREEN | LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | LayoutParams.FLAG_HARDWARE_ACCELERATED | flags, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = x;
        p.y = y;
        p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);
        p.setCanPlayMoveAnimation(false);
        p.windowAnimations = 0;
        p.softInputMode = LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        p.setTitle("Cyber Dropdown " + id);
        return p;
    }

    // ---- time, threads, messages: all in the guard, all over when this object is

    /** Runs it so many milliseconds from now. */
    final void later(long ms, Runnable r) { stage.later(this, ms, r); }
    /** Not any more. */
    final void cancel(Runnable r) { stage.cancel(this, r); }
    /** Runs it on a second thread. The answer comes back with later(0, ...). */
    final void work(Runnable r) { stage.work(this, r); }
    /** The same for what may take seconds, above all a question to another app, which may hang: nothing that work() has to do waits for it. */
    final void slow(Runnable r) { stage.slow(this, r); }
    /** Calls f before every picture until it says false. */
    final void each(Frame f) { new Clock(f); }
    /** Listens to broadcasts. open: also from other apps and not only from the system itself. */
    final void listen(boolean open, Consumer<Intent> to, String... actions) { stage.listen(this, open, to, actions); }
    /** Switches the screen on for something that was asked for with the screen off (DARK): at most 12 s, and let go as soon as nothing is shown any more. */
    final void wake(int ms) { stage.wake(this, ms); }
    /** A line for the report. Never what a message says or who it is from. */
    final void trail(String s) { Trail.add(id + ": " + s); }

    private final class Clock implements LongConsumer, Runnable {
        private final Frame f;
        private final Beat beat = new Beat(this);
        private long first = -1, now;

        Clock(Frame f) {
            this.f = f;
            beat.next();
        }

        @Override public void accept(long ms) {
            now = ms;
            stage.run(Surface.this, this);
        }

        @Override public void run() {
            if (first < 0) first = now;
            if (f.at(now - first)) beat.next();
        }
    }
}
