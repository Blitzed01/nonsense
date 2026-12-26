package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

/**
 * The long edges of the screen light up when a message arrives: a tube that flickers on, stays a moment and flickers out. Which message counts is decided
 * elsewhere (Extras.lights). Between two steps of the flicker nothing runs and nothing is drawn.
 *
 * With the screen off, if the owner wants that: first a black window, then the screen is switched on behind it, then the light, then the screen goes off
 * again. Whoever touches the screen or picks the phone up meanwhile wants it: then the black is gone at once and the screen stays on.
 */
final class EdgeLight extends Surface {
    /** The steps: how bright, %, and for how many ms. The two long ones follow the owner's choice of the time. */
    private static final int[] LEVEL = {90, 15, 100, 30, 100, 85, 100, 60, 35, 15}, MS = {50, 60, 80, 50, 0, 100, 0, 100, 100, 100};
    private static final int[] STAY = {200, 500, 1250};
    /** No step shorter than this, however fast the look is: quicker flashes are unpleasant. */
    private static final int LEAST = 40;
    /** What it does: nothing; it lights up; it leaves. With the screen off: how does the phone lie; the black window comes; the screen comes; the light; the screen goes. */
    private static final int NOTHING = 0, LIGHT = 1, LEAVES = 2, LIES = 3, BLACK = 4, WAKES = 5, DARK_LIGHT = 6, SLEEPS = 7;
    /** The longest wait, ms: for the first picture; for how the phone lies; for the first black picture; for the screen. */
    private static final int FIRST = 300, ASKED = 500, DRAWN = 500, COMES = 2500;
    /** From the message that the screen is on until its picture can be seen, about. */
    private static final int PANEL = 250;
    /** Under so much charge the screen stays off, %. */
    static final int LOW = 15;
    /** Not more often than this with the screen off, ms, whatever the owner's pause is: a lively chat would keep the screen on. */
    private static final int REST = 30000;
    /** So long the light stays hidden where our pop-up was, ms: it says nothing any more while it flies out. */
    private static final int FLIES = 300;

    private EdgeTube tube;
    private EdgeSense sense;
    private PowerManager.WakeLock awake;
    private int phase, step, shows = -1;
    /** The screen has said it is on; its picture can be seen soon. */
    private boolean on, seen;
    /** Our pop-up has just gone and still flies out. */
    private boolean flies;
    /** Just now the light with the screen off was taken away in the middle, with the screen on. */
    private boolean broken;
    /** When the screen was last switched on for it. */
    private long last = -REST;
    /** The text why the last one with the screen off could not be seen, 0: it could. */
    private int why;
    private final RectF card = new RectF();
    private final Rect at = new Rect();

    private final Runnable next = this::next, begin = this::begin, lies = this::lies, wakes = this::wakes, lights = this::lights, given = this::giveUp, look = this::cut, fade = () -> tube.level(tube.level() * .4f);

    /** With the screen off and over the black window also on a locked phone, whatever is chosen for the lock screen. */
    @Override int where() {
        boolean dark = options().getBoolean(EdgeOptions.DARK, false);
        return (options().getBoolean(EdgeOptions.LOCK, true) || phase >= LIES || dark && !lit() ? LOCKED : 0) | (dark ? DARK : 0);
    }

    @Override void skin(Skin s) {
        if (tube == null) {
            tube = new EdgeTube(context());
            sense = new EdgeSense(context(), () -> later(0, lies), () -> later(0, this::tap));
        }
        tube.take(s.line, fine());
        if (phase == LIGHT) cut();              // the corners of our pop-up are others now
        int n = options().getInt(EdgeOptions.SHOW, 0);          // the button on the page counts it up
        if (shows >= 0 && n != shows) later(0, () -> light(false));
        shows = n;
    }

    /** The cable goes in: somebody is there and the charging picture may come, so the phone is not sent back to sleep. */
    @Override void start() {
        listen(false, i -> {
            if (phase == LIES) gone(null); else if (phase >= BLACK) hide(tube);
        }, Intent.ACTION_POWER_CONNECTED);
    }

    /** As when the phone goes from an app on its side to the upright lock screen. Nobody would switch the screen off again then. */
    @Override void turned() {
        tube.take(skin().line, fine());
        if (broken) service().performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
        broken = false;
    }

    /** For the page: why nothing was to be seen the last time the screen was off. */
    @Override String route() { return why == 0 || !options().getBoolean(EdgeOptions.DARK, false) ? null : context().getString(R.string.edge_last, context().getString(why)); }

    @Override void stop() {
        if (sense != null) sense.stop();
        let();
    }

    /** One that comes while it is lit changes nothing. */
    @Override void light(boolean locked) {
        if (phase != NOTHING || !free()) return;
        if (lit()) go(); else dark();
    }

    // ---- the light

    private void go() {
        tube.black(false);
        bright(0);
        cut();
        tube.drawn = () -> later(0, begin);
        phase = LIGHT;
        step = -1;
        if (!show(tube, whole(), all() + FIRST + 500)) {
            phase = NOTHING;
            return;
        }
        later(FIRST, begin);
        later(400, look);           // should the phone not say that our pop-up is there
    }

    /** Its first picture is there, with the full light of the first step: from now on the time runs. */
    private void begin() {
        if (step >= 0 || phase != LIGHT) return;
        cancel(begin);
        run(0);
    }

    private void run(int i) {
        step = i;
        bright(i);
        later(calm() ? all() : ms(i), next);
    }

    private void next() {
        if (!calm() && step + 1 < LEVEL.length) run(step + 1);
        else if (phase == DARK_LIGHT) sleep();
        else hide(tube);
    }

    private void bright(int i) { tube.level((calm() ? 1 : LEVEL[i] / 100f) * Math.max(EdgeOptions.WEAK, Math.min(100, options().getInt(EdgeOptions.STRENGTH, 100))) / 100f); }

    private int ms(int i) { return MS[i] > 0 ? Math.max(LEAST, Math.round(MS[i] / skin().pace)) : STAY[Math.max(0, Math.min(2, options().getInt(EdgeOptions.TIME, 1)))]; }

    private int all() {
        int n = 0;
        for (int i = 0; i < MS.length; i++) n += ms(i);
        return n;
    }

    /** Something needs the screen: out in two steps, as a tube goes out. The black window goes at once. */
    @Override int leave(Object what, int why, int most) {
        boolean dark = phase >= LIES;
        still();
        phase = LEAVES;
        if (dark || calm()) return 0;
        int n = Math.min(60, most / 2);
        fade.run();
        later(n, fade);
        return 2 * n;
    }

    @Override void gone(Object what) {
        still();
        let();
        broken = phase == WAKES || phase == DARK_LIGHT;
        if (broken) later(0, () -> broken = false);         // turned() comes at once or not at all
        phase = NOTHING;
    }

    /** Nothing that was to come still comes. */
    private void still() {
        for (Runnable r : new Runnable[] {next, begin, lies, wakes, lights, given, look, fade}) cancel(r);
        tube.drawn = null;
        sense.stop();
    }

    // ---- our own pop-up lies above the light. The phone sorts the windows of our two services by which of them came first, so it is cut out here

    @Override void event(AccessibilityEvent e) {
        if (phase != LIGHT || flies || !options().getBoolean(Extras.POP.id, false)) return;
        if (!card.isEmpty()) {
            if (pop()) cut();
            else {
                flies = true;
                cancel(look);
                later(FLIES, look);
            }
        } else {
            cut();                      // it still slides in from above, and what is said of it is where it will rest: the light ends there before it does
        }
    }

    private void cut() {
        flies = false;
        if (!options().getBoolean(Extras.POP.id, false) || !pop()) at.setEmpty();
        card.set(at);
        tube.hole(card, U.f(skin().round), skin().glassy ? .75f : .4f);
    }

    /** Where our pop-up rests, into at. */
    private boolean pop() {
        for (AccessibilityWindowInfo w : service().getWindows()) if (w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && w.getTitle() != null && w.getTitle().toString().equals("Cyber Dropdown pop")) {
            w.getBoundsInScreen(at);
            return true;
        }
        return false;
    }

    // ---- with the screen off

    private void dark() {
        int charge = context().getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (charge >= 0 && charge < LOW || SystemClock.elapsedRealtime() - last < REST) return;
        awake = context().getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CyberDrop:edge light");
        awake.setReferenceCounted(false);
        awake.acquire(ASKED + DRAWN + COMES);           // or the phone falls asleep in between
        phase = LIES;
        later(ASKED, lies);
        sense.start();
    }

    private void let() {
        if (awake != null && awake.isHeld()) awake.release();
        awake = null;
    }

    /** How the phone lies is known, or it does not say. */
    private void lies() {
        if (phase != LIES) return;
        cancel(lies);
        sense.enough();
        int no = sense.against();
        if (no != 0) unseen(no);
        if (no != 0 || !free()) {
            gone(null);
            return;
        }
        phase = BLACK;
        tube.level(0);
        tube.hole(new RectF(), 0, 0);
        tube.black(true);
        tube.drawn = () -> later(0, wakes);
        if (!show(tube, whole(), DRAWN + COMES + PANEL + all() + 1500)) {
            gone(null);
            return;
        }
        later(DRAWN, wakes);
    }

    /** The black picture is there: whatever comes with the screen, it is behind it. */
    private void wakes() {
        if (phase != BLACK) return;
        cancel(wakes);
        later(COMES, given);
        if (context().getSystemService(PowerManager.class).isInteractive()) return;         // somebody was faster, and screen() comes in a moment
        phase = WAKES;
        on = seen = false;
        last = SystemClock.elapsedRealtime();
        wake(COMES + PANEL + all() + 1500);
    }

    @Override void screen(boolean on) {
        if (!on) return;
        if (phase == LIES || phase == BLACK) {          // that was not us: somebody looks at the phone
            if (phase == BLACK) hide(tube); else gone(null);
            light(locked());
        } else if (phase == WAKES && !this.on) {
            this.on = true;
            lights();
        }
    }

    /** The screen says it is on before anything can be seen on it. */
    private void lights() {
        if (phase != WAKES) return;
        if (!seen && context().getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getState() == Display.STATE_ON) {
            seen = true;
            later(PANEL, lights);
        } else if (!seen) {
            later(50, lights);
        } else {
            cancel(given);
            phase = DARK_LIGHT;
            why = 0;
            run(0);
        }
    }

    private void giveUp() {
        unseen(R.string.edge_why_off);
        hide(tube);
    }

    /** It could not be seen. Into the report only when the reason is another one than the last time, or a night full of messages would fill it. */
    private void unseen(int why) {
        if (why != this.why) trail("stays dark, " + context().getString(why));
        this.why = why;
    }

    /** Off again. The black window goes when the screen has gone off, or, if the phone will not be locked, with the phone's own time for the screen. */
    private void sleep() {
        phase = SLEEPS;
        sense.stop();           // whoever picks it up now finds a phone that wakes by itself
        tube.level(0);
        if (service().performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) keep(tube, 2500);
        else {
            trail("the phone did not switch the screen off");
            keep(tube, 10000);
        }
    }

    /** Somebody uses the phone: nothing black before it any more, and it stays on. */
    @Override void tap() { if (phase >= WAKES) hide(tube); }
    @Override void lock(boolean locked) { if (!locked && phase >= WAKES) hide(tube); }
}
