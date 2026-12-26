package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Region;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The centre of the app: a clear strip over the status bar catches the swipe, a window above everything shows the panel, and
 * what the panel asks for is done here. An accessibility service, because only such a service may lie above the status bar.
 */
public final class DropService extends AccessibilityService implements Looks.Shows, PanelView.Host, Watcher.Host, NoteService.Reader, Signals.Host {
    /** The service while it runs. Main thread only. */
    static DropService running;

    private static final int KEEP = LayoutParams.FLAG_LAYOUT_IN_SCREEN | LayoutParams.FLAG_HARDWARE_ACCELERATED;
    private static final int ASLEEP = LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCHABLE;
    /** Gets keys and touches, but leaves the keyboard of the app below alone. */
    private static final int AWAKE = LayoutParams.FLAG_ALT_FOCUSABLE_IM;

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler work;
    private WindowManager windows;
    private Watcher watcher;
    private Signals signals;
    private Light light;
    private Map<String, Tile> tiles;
    // these three are there only while glass is switched on, or while the glass check needs them
    private HandlerThread drawer;
    private Shot shot;
    private View pane;
    private int route, way = R.string.glass_off;
    private Trial trial;
    private boolean checking;
    /** How often the panel was opened since this process began. */
    int opened;
    private volatile List<Tile> shown = List.of();

    private PanelView panel;
    private LayoutParams panelAt;
    private Strip strip;
    private LayoutParams stripAt;
    private View holder;
    private final Rect screen = new Rect();
    private Configuration builtFor;
    private StatusInfo status = new StatusInfo();
    private List<Note> notes = List.of();
    private float level = .5f;
    private boolean automatic, up;
    /** A picture of the panel has reached the screen since it was woken. Before that it takes no touch and replaces nothing. */
    private boolean drawn, awake, covering;
    /** One with glass has reached it since this service began. That is prepared when it is drawn for the first time, and a slow phone that is busy starting needs seconds for it. */
    private boolean ever;
    /** The panel's picture was asked for before the phone's own dropdown came: it shows the app, and is still good when that one has gone. */
    private boolean clean;
    private long levelMine, quiet;

    // ---- start and end

    @Override protected void onServiceConnected() {
        if (up) end();
        up = true;
        running = this;
        Trail.add("service: on, Android " + Build.VERSION.SDK_INT + ", " + Build.DISPLAY);
        App.countEnds(this);
        Setup.want(this, true);
        thread = new HandlerThread("work");
        thread.start();
        work = new Handler(thread.getLooper());
        windows = getSystemService(WindowManager.class);
        signals = new Signals(this, main, this);
        light = new Light(this, work);
        tiles = Tiles.all(signals);
        watcher = new Watcher(this, this);
        Shot.asked = 0;                                 // the phone counts anew for each connection
        parts();
        if (!built()) return;
        watcher.start();
        IntentFilter f = new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        registerReceiver(away, f, Context.RECEIVER_EXPORTED);
        work.post(signals::start);
        refresh(0);
        NoteService.reader = this;
        if (NoteService.running != null) {
            notes(NoteService.running.list());
            NoteService.running.ringing();
        }
        Shell.wake();
        Extras.host(this);
        Looks.add(this);
    }

    @Override public boolean onUnbind(Intent i) {
        end();
        return super.onUnbind(i);
    }

    @Override public void onDestroy() {
        end();
        super.onDestroy();
    }

    private void end() {
        main.removeCallbacks(retry);
        if (!up) return;
        up = false;
        Trail.add("service: off");
        if (running == this) running = null;
        Extras.host(null);
        Looks.remove(this);
        if (NoteService.reader == this) NoteService.reader = null;
        watcher.stop();
        signals.stop();
        forget(away);
        if (trial != null) trial.interrupt();
        trial = null;
        checking = false;
        noParts();
        main.removeCallbacksAndMessages(null);
        tearDown();
        thread.quitSafely();
        Context app = getApplicationContext();
        Handler later = new Handler(Looper.getMainLooper());
        // this app itself took it off the phone's list for a moment: now that it has really ended, back on
        if (Setup.away(app)) later.postDelayed(() -> Setup.back(app), 300);
        // else gone from that list while this app goes on: the owner switched it off, so leave it off
        else later.postDelayed(() -> { if (running == null && !Setup.listed(app) && !Setup.away(app)) Setup.want(app, false); }, 700);
    }

    private void forget(BroadcastReceiver r) {
        try {
            unregisterReceiver(r);
        } catch (IllegalArgumentException e) { /* never got that far */ }
    }

    /** The owner changed something in the app. */
    void renew() {
        if (!up) return;
        stale = false;
        shown = Tiles.chosen(this, tiles);
        parts();
        rebuild();
        rearranged();
    }

    // ---- windows

    private static LayoutParams at(int w, int h, int flags, String name) {
        LayoutParams p = new LayoutParams(w, h, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, KEEP | flags, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);
        p.setCanPlayMoveAnimation(false);
        p.windowAnimations = 0;
        p.softInputMode = LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        // Whoever has the focus says what a swipe from the top edge means. Without this the phone takes the finger away from
        // the strip after a few millimetres and gives it to its own status bar.
        p.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        p.setTitle(name);
        return p;
    }

    private void build() {
        WindowMetrics m = windows.getMaximumWindowMetrics();
        builtFor = new Configuration(getResources().getConfiguration());
        screen.set(m.getBounds());
        U.fit(screen.width(), screen.height(), Prefs.size(this));
        Context c = new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_NoActionBar);
        if (shown.isEmpty()) shown = Tiles.chosen(this, tiles);

        strip = new Strip(c);
        windows.addView(strip, stripAt = at(LayoutParams.MATCH_PARENT, Math.max(1, bar(m.getWindowInsets())), LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL, "Cyber Dropdown strip"));
        panel = new PanelView(c, this);
        if (shot != null && Prefs.pane(this)) {             // above the strip, below the panel
            pane = new View(c);
            pane.setVisibility(View.INVISIBLE);
            windows.addView(pane, at(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, ASLEEP, "Cyber Dropdown glass"));
            panel.setPane(pane);
        }
        glass();
        panel.setTiles(shown);
        panel.setNotes(notes);
        panel.setStatus(status);
        panel.setBrightness(level);
        insets(m.getWindowInsets());
        panel.setVisibility(View.INVISIBLE);        // nothing is drawn, nothing is touched, but it is there in a moment
        panelAt = at(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, ASLEEP, "Cyber Dropdown");
        panelAt.preferredRefreshRate = 120;
        windows.addView(panel, panelAt);            // added later, so it lies above the strip
        Trail.state("screen", screen.width() + "x" + screen.height() + ", bar " + stripAt.height + ", hole " + hole(m.getWindowInsets()) + ", scale " + U.k);
    }

    /**
     * False: Android has let go of this service already, because it was switched off, or off and on again, at this very moment, and takes no windows from it.
     * That is no error of this app and must not count as one. The next connection comes by itself; should none come, there is another try, and the fourth refusal counts.
     */
    private boolean built() {
        try {
            build();
            refused = 0;
            return true;
        } catch (WindowManager.BadTokenException e) {
            if (++refused > 3) throw e;
            Trail.add("service: let go of already, no windows");
            end();
            main.postDelayed(retry, 1000);
            return false;
        }
    }

    private int refused;
    private final Runnable retry = () -> { if (!up) onServiceConnected(); };

    private void tearDown() {
        letGo();
        if (panel != null) panel.still();
        boolean blurred = panel != null && route == Glass.LIVE && panel.getVisibility() == View.VISIBLE;
        if (blurred) SemBlur.put(pane != null ? pane : panel, 1);
        for (View v : new View[] {panel, pane, strip}) {
            if (v == null) continue;
            // a blur is never taken away in full view: down to 1, hidden, and only then gone. By a handler of its own, the service may be ending
            if (blurred && v != strip) {
                v.setVisibility(View.INVISIBLE);
                new Handler(Looper.getMainLooper()).post(() -> remove(v));
            } else {
                remove(v);
            }
        }
        panel = null;
        pane = null;
        strip = null;
        Extras.dropdown(this, false);
    }

    private void remove(View v) {
        try {
            windows.removeViewImmediate(v);
        } catch (IllegalArgumentException e) { /* the system was faster */ }
    }

    private void rebuild() {
        boolean open = awake || panel.pulled(), whole = panel.isWhole();       // not one that is just closing
        float risen = panel.risen();
        if (!open && shot != null && panel.getVisibility() == View.VISIBLE) shot.drop();        // a picture still on its way to that one would stay with the new one
        tearDown();
        if (!built()) return;
        signals.watch(false);
        once = open;
        if (open) {
            clean = false;          // the picture from before went with the old panel
            if (route != Glass.LIVE) look();        // the phone may still be turning, with the old panel on the screen: the edges on live blur can wait for the picture that follow() asks for
            wakePanel();
            panel.rise(risen);
            panel.showNow(whole);
        }
    }

    private static int bar(WindowInsets i) { return i.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top; }

    /** Middle of a camera hole at the top, 0 for none. The box a phone gives for it may start at the very edge, so its lower end counts. */
    private float hole(WindowInsets i) {
        DisplayCutout d = i.getDisplayCutout();
        Rect r = d == null ? null : d.getBoundingRectTop();
        if (r == null || r.isEmpty() || r.width() > screen.width() / 6) return 0;
        return r.bottom - Math.min(r.width(), r.height()) / 2f;
    }

    private void insets(WindowInsets i) { panel.setInsets(bar(i), i.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom, hole(i)); }

    @Override public void onConfigurationChanged(Configuration c) {
        if (!up) return;
        int what = builtFor.diff(c);
        if ((what & (android.content.pm.ActivityInfo.CONFIG_DENSITY | android.content.pm.ActivityInfo.CONFIG_LOCALE | android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE
                | android.content.pm.ActivityInfo.CONFIG_ORIENTATION | android.content.pm.ActivityInfo.CONFIG_LAYOUT_DIRECTION)) != 0) rebuild();
        rearranged();
        refresh(100);
    }

    /** Looks whether the status bar is there and the phone unlocked, and shows or hides the strip accordingly. */
    @Override public void rearranged() {
        if (!up) return;
        work.removeCallbacks(measure);
        work.post(measure);
    }

    private int missed;             // looks in a row that came to nothing
    private final Runnable measure = () -> {
        WindowMetrics m;
        boolean seen;
        int pop;
        try {
            m = windows.getMaximumWindowMetrics();
            WindowInsets i = m.getWindowInsets();
            pop = popUp(bar(i));
            // a bar that was swiped in over a full-screen app counts as hidden, but it is on the list of windows
            seen = (i.isVisible(WindowInsets.Type.statusBars()) || barListed(bar(i))) && pop != SMALL;
        } catch (RuntimeException e) {
            // the phone was just changing its windows: what this look was for, such as a pop-up that has gone, may come with no other word
            missed = (missed + 1) % 3;
            if (missed > 0) work.postDelayed(this.measure, 150);
            return;
        }
        missed = 0;
        main.post(() -> {
            if (!up) return;
            if (watcher.popUp(pop != NONE)) {
                popUpGone = panel.getVisibility() == View.VISIBLE;
                follow(500);
            }
            arrange(m, seen);
        });
    };

    private void arrange(WindowMetrics m, boolean seen) {
        if (!up || panel == null || strip.down) return;
        if (!m.getBounds().equals(screen)) {
            rebuild();
            if (!up) return;
        } else {
            insets(m.getWindowInsets());
            int h = Math.max(1, bar(m.getWindowInsets()));
            if (h != stripAt.height) {
                stripAt.height = h;
                windows.updateViewLayout(strip, stripAt);
            }
        }
        boolean use = seen && watcher.armed() && Prefs.on(this);
        int v = use ? View.VISIBLE : View.INVISIBLE;
        if (strip.getVisibility() == v) return;
        strip.setVisibility(v);
        Trail.state("strip", (use ? "on" : "off") + ", mode " + watcher.mode() + ", bar " + seen);
    }

    private boolean barListed(int height) {
        Rect r = new Rect();
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
            w.getBoundsInScreen(r);
            if (r.top <= 0 && r.height() > 0 && r.height() <= 2 * height && r.width() > screen.width() / 2) return true;
        }
        return false;
    }

    private static final int NONE = 0, SMALL = 1, CARD = 2;

    /**
     * Is one of the phone's pop-ups at the top of the screen? A small one lies mostly within the status bar, so fingers up there are meant for it;
     * of a card only the reserved space around it reaches that far, and the strip can stay.
     */
    private int popUp(int height) {
        Rect r = new Rect();
        Region g = new Region();
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
            w.getRegionInScreen(g);
            g.getBounds(r);
            if (r.top > 2 * height || r.bottom < height * 5 / 4 || r.height() > screen.height() / 2 || r.width() < screen.width() / 3) continue;
            if (r.bottom > height * 5 / 2) return CARD;
            if (r.width() < screen.width() * 19 / 20) return SMALL;
        }
        return NONE;
    }

    // ---- the strip and the finger on it

    /** Holds the focus from the first touch until the panel can take it; see at(). Adding a window works at once, changing one does not. */
    private void hold() {
        if (holder != null) return;
        holder = new View(this);
        try {
            windows.addView(holder, at(1, 1, LayoutParams.FLAG_NOT_TOUCHABLE | LayoutParams.FLAG_ALT_FOCUSABLE_IM, "Cyber Dropdown focus"));
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "no focus", e);
            holder = null;
        }
    }

    private void letGo() {
        if (holder == null) return;
        try {
            windows.removeViewImmediate(holder);
        } catch (IllegalArgumentException e) { /* already gone */ }
        holder = null;
    }

    private final class Strip extends View {
        private final int slop;
        private VelocityTracker speed;
        private float downX, downY;
        private boolean down, pulled;

        Strip(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            // the phone may have been locked a moment ago; and a finger that was turned away stays so until it lifts
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN ? !watcher.armed() : !down) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    hold();                 // first of all, before the finger has moved
                    look();                 // and the screen as it is now
                    down = true;
                    pulled = false;
                    downX = e.getX();
                    downY = e.getY();
                    if (speed != null) speed.recycle();
                    speed = VelocityTracker.obtain();
                    speed.addMovement(e);
                    wakePanel();
                    panel.pullBegin(Prefs.whole(getContext()));
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    panel.pullBoth();
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    if (e.getActionIndex() == 0) downY += e.getY(1) - e.getY(0);       // the other finger goes on
                    break;
                case MotionEvent.ACTION_MOVE:
                    follow(e);
                    break;
                case MotionEvent.ACTION_UP:
                    follow(e);              // a quick flick may have no other event than this one
                    speed.computeCurrentVelocity(1000);
                    done();
                    if (pulled) {
                        panel.pullEnd(speed.getYVelocity());
                    } else {
                        panel.hide(false);
                        if (Math.abs(e.getX() - downX) < slop) tap(Math.round(e.getRawX()), Math.round(e.getRawY()));
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    follow(e);              // a pop-up may take the finger before any other event got here
                    done();
                    Trail.add("strip: finger taken after " + Math.round(e.getY() - downY) + " px, " + (e.getEventTime() - e.getDownTime()) + " ms");
                    if (!pulled || !awake && !panel.pulled()) {     // or it was closed meanwhile, by the lock or a call
                        panel.hide(false);
                        break;
                    }
                    // the phone gave the finger to its own dropdown: ours opens by itself, and theirs is sent away behind it
                    quiet = SystemClock.uptimeMillis() + 800;
                    judge();
                    panel.cover(true);
                    panel.show(Prefs.whole(getContext()));
                    covering = true;
                    watcher.expect();
            }
            return true;
        }

        private void follow(MotionEvent e) {
            speed.addMovement(e);
            float dy = e.getY() - downY;
            if (!pulled && dy > slop) {
                pulled = true;
                downY += slop;
                dy -= slop;
            }
            if (pulled) panel.pull(dy);
        }

        private void done() {
            down = false;
            rearranged();
        }
    }

    /** A tap on the strip was meant for what lies under it, for example the chip of a running call. */
    private void tap(int x, int y) {
        work.post(() -> {
            try {
                AccessibilityNodeInfo n = null;
                Rect r = new Rect();
                Region g = new Region();
                for (AccessibilityWindowInfo w : getWindows()) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                    w.getRegionInScreen(g);
                    w.getBoundsInScreen(r);
                    if (g.contains(x, y) && r.height() < screen.height() / 2) n = clickable(w.getRoot(), x, y);
                    if (n != null) break;
                }
                Trail.add("strip: tap" + (n == null ? "" : ", passed on: " + n.performAction(AccessibilityNodeInfo.ACTION_CLICK)));
                setCacheEnabled(false);         // looking into a window makes the phone send every other app's events here as well
            } catch (RuntimeException e) {
                Log.w("CyberDrop", "tap", e);
            }
        });
    }

    private static AccessibilityNodeInfo clickable(AccessibilityNodeInfo n, int x, int y) {
        if (n == null || !n.isVisibleToUser()) return null;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (!r.contains(x, y)) return null;
        for (int i = n.getChildCount() - 1; i >= 0; i--) {
            AccessibilityNodeInfo hit = clickable(n.getChild(i), x, y);
            if (hit != null) return hit;
        }
        return n.isClickable() ? n : null;
    }

    // ---- the panel comes and goes

    private void wakePanel() {
        if (panel.getVisibility() == View.VISIBLE) return;
        Extras.dropdown(this, true);
        drawn = false;
        PanelView p = panel;
        p.getViewTreeObserver().registerFrameCommitCallback(() -> {
            if (p == panel) main.removeCallbacks(blank);        // on a phone that was busy for so long it is due as well by now, and would come before the next line
            main.post(() -> { if (p == panel) drawn(); });
        });
        main.removeCallbacks(blank);
        main.postDelayed(blank, ever || route == Glass.FLAT ? 2000 : 4000);
        Signals.time(this, status);
        panel.setStatus(status);
        main.removeCallbacks(quietNotes);
        panel.setNotes(notes);
        if (pane != null) pane.setVisibility(View.VISIBLE);
        panel.setVisibility(View.VISIBLE);
        signals.watch(true);
        refresh(0);
        main.removeCallbacks(second);
        main.postDelayed(second, 1000);
        if (NoteService.running != null) NoteService.running.refresh();
        Shell.wake();
        Shell.warm();
        if (trial != null) trial.interrupt();           // the windows of the check may lie above the panel
    }

    private void drawn() {
        main.removeCallbacks(blank);
        if (!up || drawn || panel.getVisibility() != View.VISIBLE) return;
        drawn = true;
        ever |= route != Glass.FLAT;
        if (awake) wideAwake();
        if (covering) watcher.dismissTheirs();
        follow(500);
        if (route == Glass.LIVE && Proof.known(this) == Proof.UNKNOWN && !Prefs.blind(this)) main.postDelayed(prove, 1200);
    }

    // ---- glass

    /** Starts what the glass needs, or ends it: with the switch off there is no thread, nothing listens, and nobody asks for a picture. */
    private void parts() {
        boolean want = Prefs.glassy(this) || checking || Findings.trip(this);
        main.removeCallbacks(over);
        if (want && !Prefs.glassy(this)) main.postDelayed(over, 11 * 60000L);           // the check was left and never came back: off again
        if (want == (shot != null)) return;
        if (!want) {
            noParts();
            return;
        }
        drawer = new HandlerThread("glass", android.os.Process.THREAD_PRIORITY_DISPLAY);
        drawer.start();
        Handler pictures = new Handler(drawer.getLooper());
        shot = new Shot(this, pictures, this::picture);
        int now = Glass.route(this, shot.able());
        if (now != Glass.FLAT) pictures.post(() -> Shot.warm(now));
        registerReceiver(saving, new IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        SemBlur.watch(this, looks);
        able();
    }

    private final Runnable over = this::renew;

    private void noParts() {
        if (shot == null) return;
        for (Runnable r : new Runnable[] {fresh, prove, repair}) main.removeCallbacks(r);
        shot.drop();
        shot = null;
        drawer.quitSafely();
        drawer = null;
        forget(saving);
        getContentResolver().unregisterContentObserver(looks);
    }

    /** After an update the phone may still go by what the service was allowed before. Only when nobody notices: no panel, no finger, no check. */
    private final Runnable repair = () -> {
        if (up && shot != null && !shot.able() && !awake && panel.getVisibility() != View.VISIBLE && !strip.down && !checking) Setup.again(getApplicationContext(), false);
    };

    private void able() {
        main.removeCallbacks(repair);
        if (shot != null && !shot.able()) main.postDelayed(repair, 3000);
    }

    private void picture(Shot.Pics p) {
        if (!up || panel == null) return;
        if (trial != null && panel.getVisibility() != View.VISIBLE) {
            trial.picture(p);
            return;
        }
        if (p.moved >= 0 && panel.picture() != null) {      // without one this is its first, whatever was before: that one belonged to the panel before the phone was turned
            if (p.moved < Shot.STILL) return;       // nothing moves behind the panel: no need to look again
            panel.restless();
            if (route == Glass.LIVE) {              // the phone's own blur follows by itself, but not the colours that have to be readable over it
                if (panel.lit(p)) follow(2000);
                return;
            }
            follow(1000);
        } else if (panel.openness() >= 1) {
            follow(500);                            // it came late: whether something moves is still to be seen
        }
        panel.setPicture(p);
    }

    private final BroadcastReceiver saving = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { decide(); }
    };
    private final android.database.ContentObserver looks = new android.database.ContentObserver(main) {
        @Override public void onChange(boolean self) { decide(); }
    };

    /** Something says anew how the glass is made. */
    void decide() {
        if (!up || panel == null) return;
        parts();
        glass();
    }

    // ---- the look: the panel takes over colours and numbers by itself

    @Override public void skin(Skin s) {}

    /** The finger is up: only now is it worth deciding anew how the glass is made, starting what that needs, or ending it. */
    @Override public void kept(Skin s) { if (up && panel != null && s.differs(worn, Skin.BLUR, Skin.SEE)) decide(); }

    /** The look the last decision was made with. */
    private Skin worn = Looks.now();

    /** Makes the panel anew, but never under a finger and never while it is open. */
    void soon() {
        if (up && (panel.getVisibility() == View.VISIBLE || strip.down)) stale = true;
        else renew();
    }

    private boolean stale;

    /** The page of the look is gone. While the phone lies on its side that has worked with another scale than the panel has. */
    void fit() {
        if (!up) return;
        float k = U.k;
        U.fit(screen.width(), screen.height(), Prefs.size(this));
        if (U.k != k) soon();
    }

    /** Decides anew how the glass is made: when the panel is built, and when power saving, the theme or the transparency setting changes. */
    private void glass() {
        seen = Proof.UNKNOWN;
        worn = Looks.now();
        route = shot == null ? Glass.FLAT : Glass.route(this, shot.able());
        Glass.wear(panel, route, true);
        if (shot == null) {
            way = R.string.glass_off;
            return;
        }
        String off = SemBlur.off(this);
        way = route == Glass.LIVE ? R.string.glass_live : route == Glass.FLAT ? SemBlur.REDUCED.equals(off) ? R.string.glass_reduced : R.string.glass_blind
                : route == Glass.CARDS ? R.string.glass_cards : SemBlur.SAVER.equals(off) ? R.string.glass_saver : SemBlur.THEMED.equals(off) ? R.string.glass_themed : SemBlur.UNSEEN.equals(off) ? R.string.glass_unseen : SemBlur.MISSING.equals(off) ? R.string.glass_missing : SemBlur.NOTHING.equals(off) ? R.string.glass_nothing
                : SemBlur.FROZE.equals(off) ? R.string.glass_frozen : off == null && Prefs.glass(this) == 0 ? Prefs.ground(this) == 1 ? R.string.glass_follows : R.string.glass_still : R.string.glass_picture;
        Trail.state("glass", new String[] {"flat", "live", "picture", "picture in the cards"}[route] + ", live blur " + (off == null ? "possible" : off) + ", pictures " + shot.able());
    }

    /** How the glass is made: Glass.FLAT, LIVE, PICTURE or CARDS; and in words for the owner. */
    int route() { return route; }
    int way() { return way; }
    boolean pictures() { return shot == null ? Shot.able(this) : shot.able(); }

    @Override public void noBlur() { main.post(() -> { if (up) glass(); }); }

    /** One of the phone's pop-ups has gone while the panel was open: the picture behind it may still show that one. */
    private boolean popUpGone;
    /**
     * One look is due even where nothing is followed (the phone saves power, or the background has to stand still): the panel was made anew while it was open, or the phone's
     * own dropdown lay below it. The picture from then may show the old panel or that dropdown, or be missing.
     */
    private boolean once;

    /** Not while the panel itself still moves, and not while the phone's own dropdown lies below it. */
    private final Runnable fresh = () -> {
        if (!up || shot == null || panel.getVisibility() != View.VISIBLE) return;
        if (awake && !covering && panel.openness() >= 1) {
            if (popUpGone && route != Glass.LIVE) shot.drop();      // the new one counts then, however little it differs from the one before
            popUpGone = once = false;
            shot.take(panel);
        } else {
            follow(300);
        }
    };

    /**
     * Does something move behind the panel? A look half a second after it is there. Where a picture stands for the background,
     * a newer one takes its place once a second as long as something moves. The phone's own blur needs only this one look, for the edges, unless the look in use has a colour
     * that depends on how bright it is behind it: then one every two seconds, as long as something moves.
     */
    private void follow(int ms) {
        main.removeCallbacks(fresh);
        if (route == Glass.LIVE && pane != null) return;        // blur in a window of its own is not left out of the picture: it would look as if something had moved
        if (looks() && Prefs.skips(this) && (once || follows())) main.postDelayed(fresh, ms);
    }

    private boolean follows() { return Prefs.ground(this) > 0 && !SemBlur.saving(this); }

    /** A picture of what lies below, before anything of the panel is drawn. */
    private void look() { if (looks() && panel.getVisibility() != View.VISIBLE) shot.take(panel); }

    /** Pictures are of use. Over the live blur not when nothing shows through the cards, unless it still has to be found out whether that blur is there. */
    private boolean looks() { return route != Glass.FLAT && (route != Glass.LIVE || panel.skin().see(Skin.TILE) > 0 || Proof.known(this) == Proof.UNKNOWN); }

    /** What the last look said. It counts only when the next opening says the same: the app behind may have changed in between. */
    private int seen;

    private boolean provable() { return up && awake && !covering && route == Glass.LIVE && panel.settled(); }

    /** Once per system version, theme and power mode: is the live blur really there? Looks at the narrow stripes left and right of the cards. */
    private final Runnable prove = () -> {
        if (!provable()) return;
        Shot.Pics before = panel.picture();
        if (before == null) return;
        float light = 1 - panel.dim();
        shot.look(now -> {
            if (now == null) return;
            android.graphics.Bitmap then = Shot.readable(before.fine);
            int w = Math.min(now.getWidth(), then.getWidth()), h = Math.min(now.getHeight(), then.getHeight()), side = Math.max(2, U.px(20) / 4);
            Rect l = new Rect(0, h * 22 / 100, side, h * 88 / 100), r = new Rect(w - side, l.top, w, l.bottom);
            float a = Proof.rows(then, l) + Proof.rows(then, r), b = Proof.rows(now, l) + Proof.rows(now, r);
            int found = Proof.judge(a, b, light);
            Trail.add("live blur: detail " + a + " before, " + b + " now, " + (found == Proof.SOFT ? "drawn" : found == Proof.SHARP ? "NOT drawn" : "cannot tell"));
            main.post(() -> {
                if (found == Proof.UNKNOWN || !provable()) return;       // shut in the meantime: then the picture proves nothing
                if (found != seen) {
                    seen = found;
                    return;
                }
                Proof.note(this, found);
                if (found == Proof.SHARP) noBlur();
            });
        });
    };

    /** The glass check wants to show its windows. What the glass needs is there for it even if that is switched off. */
    Trial check(Trial.Page page) {
        if (!up) return null;
        if (trial != null) trial.close();
        checking = true;
        parts();
        return trial = new Trial(new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_NoActionBar), windows, (w, h, name) -> at(w, h, ASLEEP, name), shot, page);
    }

    /** The check is left: all its windows go, and the panel is made anew with what was found out. */
    void checked() {
        if (!up) return;
        if (trial != null) trial.close();
        trial = null;
        if (!checking) return;
        checking = false;
        Extras.changed();               // what it found out about the strip goes to the extras' process by StripOptions.more()
        if (shot != null && panel.getVisibility() != View.VISIBLE) shot.drop();         // nobody waits for the check's pictures any more. An open panel does wait for its own
        able();
        soon();
    }

    /** No picture came. Whatever the reason: the owner must still have a dropdown, so the phone's own is left alone. */
    private final Runnable blank = () -> {
        if (!up || drawn || panel.getVisibility() != View.VISIBLE) return;
        Trail.add("panel: no picture, the phone's own dropdown stays");
        watcher.stepAside();
        panel.hide(false);
    };

    private final Runnable second = new Runnable() {
        @Override public void run() {
            if (!up || panel.getVisibility() != View.VISIBLE) return;
            panel.tick();
            main.postDelayed(this, 1000);
        }
    };

    private void flags(int f) {
        if (panelAt.flags == (KEEP | f)) return;
        panelAt.flags = KEEP | f;
        windows.updateViewLayout(panel, panelAt);
    }

    /** Asks for so many pictures a second, 0 for as many as the phone thinks right. */
    private void rate(float r) {
        main.removeCallbacks(rest);
        if (panelAt.preferredRefreshRate == r) return;
        panelAt.preferredRefreshRate = r;
        windows.updateViewLayout(panel, panelAt);
    }

    /** Glass that lies open and still wants no 120 pictures a second: over a moving wallpaper the phone would make its blur anew for each. */
    private final Runnable rest = () -> { if (up && awake && route != Glass.FLAT) rate(0); };

    @Override public void touched(boolean on) {
        rate(120);
        if (!on) main.postDelayed(rest, 4000);          // by then the longest swing is over
    }

    @Override public void going(boolean open) {
        if (open && !awake) opened++;           // a mere touch does not count
        awake = open;
        rate(120);
        if (open) main.postDelayed(rest, 4000);
        if (!open) {            // a tap right after closing belongs to the app below
            flags(ASLEEP);
            letGo();
        } else if (drawn) {
            wideAwake();
        }
    }

    private void wideAwake() {
        flags(AWAKE);
        if (holder == null) return;
        // the panel has the focus once this frame is out; only then may the holder go, or the app below would get it for a moment
        PanelView p = panel;
        p.getViewTreeObserver().registerFrameCommitCallback(() -> main.post(() -> { if (p == panel && panelAt.flags == (KEEP | AWAKE)) letGo(); }));
        p.invalidate();
    }

    @Override public void closed() {
        awake = covering = once = false;
        if (shot != null) shot.drop();
        able();
        main.removeCallbacks(fresh);
        main.removeCallbacks(prove);
        main.removeCallbacks(blank);
        rate(120);
        flags(ASLEEP);
        letGo();
        panel.setVisibility(View.INVISIBLE);
        if (pane != null) pane.setVisibility(View.INVISIBLE);
        signals.watch(false);
        main.removeCallbacks(second);
        watcher.look();
        rearranged();
        Extras.dropdown(this, false);
        if (stale) main.post(() -> { if (stale && panel.getVisibility() != View.VISIBLE && !strip.down) renew(); });
    }

    /** Opens the panel without a finger. */
    void open(boolean whole) {
        if (!up || !watcher.armed()) return;
        hold();
        look();
        wakePanel();
        panel.show(whole);
    }

    void hide() { if (up && panel.isOpen()) panel.hide(true); }

    String signals() { return up ? watcher.signals() + ", mode " + watcher.mode() + ", bar " + stripAt.height + ", dark mode " + (Tiles.darkLocked() ? "locked" : "open") : "-"; }

    void main(Runnable r) { main.post(() -> { if (up) r.run(); }); }

    // ---- the phone's own dropdown

    /**
     * It is coming: is there a picture from before? A closed panel has none, and one that has still to be asked for will show it.
     * Only the first word counts: once the phone has taken the finger, cover() follows, and by then the late picture has been asked for too.
     */
    private void judge() { if (!covering) clean = panel.getVisibility() == View.VISIBLE && shot != null && !shot.waits(); }

    @Override public void cover() {
        Trail.add("shade: theirs opens, ours takes over");
        quiet = SystemClock.uptimeMillis() + 800;
        boolean open = awake && panel.isOpen();
        judge();
        if (!open) hold();              // an open panel has the focus already
        wakePanel();
        panel.cover(true);
        if (!open) panel.show(Prefs.whole(this));
        covering = true;
        if (drawn) watcher.dismissTheirs();
    }

    @Override public void uncover() {
        if (!up) return;
        covering = false;
        panel.cover(false);
        if (route == Glass.FLAT || !panel.isOpen()) return;
        if (clean) {
            if (follows()) return;
            once = true;        // it was asked for before, but perhaps only just
            follow(500);
            return;
        }
        // only now is the app to be seen behind it: a new picture without the panel in it, or else none
        shot.drop();
        if (Prefs.skips(this)) shot.take(panel); else panel.setPicture(null);
        follow(500);            // not before: it would throw this one away and ask again
    }
    @Override public void locked() {
        if (!up) return;
        if (!strip.down) strip.setVisibility(View.INVISIBLE);       // at once; arrange() brings it back
        panel.hide(false);
    }

    /** Shows the phone's own panel once. */
    void theirs(boolean quick) {
        panel.hide(false);
        main.postDelayed(() -> watcher.openTheirs(quick), 80);
    }

    private final BroadcastReceiver away = new BroadcastReceiver() {
        /** Home, recent apps and the like. The check's own page is not told when the recent apps open over it, and its boxes would lie on them. */
        @Override public void onReceive(Context c, Intent i) {
            if (!up || SystemClock.uptimeMillis() <= quiet) return;
            if (trial != null) trial.interrupt();
            hide();
        }
    };

    @Override public void onSystemActionsChanged() { if (up) watcher.look(); }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (!up || getPackageName().contentEquals(String.valueOf(e.getPackageName()))) return;
        watcher.onEvent(e);
        Extras.event(e);
        // the power menu lies below this panel, and below the boxes of the check
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getContentChangeTypes() != 0 || !String.valueOf(e.getClassName()).toLowerCase(java.util.Locale.ROOT).contains("globalactions")) return;
        if (trial != null) trial.interrupt();
        hide();
    }

    @Override public void onInterrupt() {}

    // ---- reading

    /** Reads everything on the worker thread, soon. */
    private void refresh(long in) {
        if (!up) return;
        work.removeCallbacks(reader);
        work.postDelayed(reader, in);
    }

    private final Runnable reader = () -> {
        StatusInfo s = signals.read();
        Map<Tile, Tile.Now> now = new IdentityHashMap<>();
        for (Tile t : shown) now.put(t, read(t));
        float l = light.read();
        boolean a = light.auto();
        main.post(() -> {
            if (!up) return;
            status = s;
            panel.setStatus(s);
            for (Map.Entry<Tile, Tile.Now> e : now.entrySet()) take(e.getKey(), e.getValue());
            panel.showTiles(true);
            brightness(l, a);
        });
    };

    private Tile.Now read(Tile t) {
        Tile.Now n = new Tile.Now();
        try {
            t.read(this, n);
        } catch (Exception e) {         // a phone may refuse any of these; that must not cost more than this tile
            Log.w("CyberDrop", t.id, e);
            n = new Tile.Now();
        }
        return n;
    }

    private void take(Tile t, Tile.Now n) {
        if (t.busy && n.value != t.goal) return;        // still on its way
        t.busy = false;
        t.take(n);
    }

    @Override public void changed() { if (up) work.post(() -> refresh(90)); }

    @Override public void brightness() {
        if (!up) return;
        work.post(() -> {
            float l = light.read();
            boolean a = light.auto();
            main.post(() -> { if (up) brightness(l, a); });
        });
    }

    private void brightness(float l, boolean a) {
        automatic = a;
        if (l < 0 || SystemClock.uptimeMillis() < levelMine) return;       // the finger knows better
        level = l;
        panel.setBrightness(l);
    }

    // ---- notifications

    @Override public void notes(List<Note> list) {
        notes = list;
        if (!up) return;
        main.removeCallbacks(quietNotes);
        // while nobody looks there is no hurry, and a running download would ask for new cards every second
        if (panel.getVisibility() == View.VISIBLE) panel.setNotes(list);
        else main.postDelayed(quietNotes, 700);
    }

    private final Runnable quietNotes = () -> { if (up) panel.setNotes(notes); };

    @Override public void urgent() {
        if (trial != null) trial.interrupt();
        if (!up || !panel.isOpen()) return;
        Trail.add("panel: makes way for a call");
        hide();
    }

    @Override public void filter() { changed(); }

    // ---- tiles

    @Override public void tile(Tile t) {
        if (t.press(this)) return;
        if (t.state == Tile.NONE) {
            tileSettings(t);
            return;
        }
        t.goal = t.next();
        t.busy = true;
        int turn = ++t.turn, goal = t.goal;
        Trail.add("tile " + t.id + ": " + t.value + " to " + goal);
        Tile.Now n = new Tile.Now();
        t.guess(goal, n);
        t.state = n.state;
        if (n.icon != 0) t.icon = n.icon;
        t.value = goal;                 // a second tap goes back
        panel.showTiles(true);
        work.post(() -> attempt(t, goal, turn, 0));
    }

    /** Worker thread. Tries one way after the other until the phone reports what was asked for. */
    private void attempt(Tile t, int goal, int turn, int way) {
        if (t.turn != turn || !up) return;
        if (way > 2) {
            Tile.Now n = read(t);
            main.post(() -> failed(t, turn, n));
            return;
        }
        // the shell can take a moment, and other tiles should not wait for it
        Shell.later(() -> {
            boolean done = false;
            try {
                done = t.set(this, goal, way);
            } catch (Exception e) {
                Trail.add("tile " + t.id + " way " + way + ": " + e);
            }
            boolean go = done;
            if (up) work.post(() -> check(t, goal, turn, way, go ? SystemClock.uptimeMillis() + t.patience() : 0, 60));
        });
    }

    private void check(Tile t, int goal, int turn, int way, long until, long wait) {
        if (t.turn != turn || !up) return;
        Tile.Now n = read(t);
        if (n.value == goal) {
            Trail.add("tile " + t.id + ": " + goal + " by way " + way);
            main.post(() -> {
                if (!up || t.turn != turn) return;
                take(t, n);
                panel.showTiles(true);
            });
            refresh(400);
        } else if (SystemClock.uptimeMillis() < until) {
            work.postDelayed(() -> check(t, goal, turn, way, until, Math.min(500, wait * 2)), wait);
        } else {
            attempt(t, goal, turn, way + 1);
        }
    }

    private void failed(Tile t, int turn, Tile.Now n) {
        if (!up || t.turn != turn) return;
        Trail.add("tile " + t.id + ": no way worked, shell " + Shell.ready());
        t.busy = false;
        t.take(n);
        panel.showTiles(true);
        if (t.pages().length == 0) return;
        if (!Shell.ready()) Toast.makeText(this, R.string.needs_shizuku, Toast.LENGTH_LONG).show();
        go(t.pages());
    }

    @Override public void tileSettings(Tile t) { if (t.pages().length > 0) go(t.pages()); }

    // ---- brightness

    @Override public float level() { return level; }
    @Override public boolean auto() { return automatic; }

    @Override public void setLevel(float v, boolean last) {
        level = v;
        levelMine = SystemClock.uptimeMillis() + 700;
        light.write(v);
    }

    @Override public void setAuto(boolean on) {
        automatic = on;
        light.auto(on);
        refresh(300);
    }

    @Override public void dragging(boolean on) {}

    @Override public void volume(int way) {
        AudioManager a = getSystemService(AudioManager.class);
        int[] kinds = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION}, before = new int[kinds.length];
        for (int i = 0; i < kinds.length; i++) before[i] = a.getStreamVolume(kinds[i]);
        a.adjustVolume(way > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        main.postDelayed(() -> {
            if (!up) return;
            int k = 0;
            for (int i = kinds.length - 1; i >= 0; i--) if (a.getStreamVolume(kinds[i]) != before[i]) k = i;
            panel.showLevel(k == 0 ? R.drawable.t_note : k == 3 ? R.drawable.k_st_alarm : R.drawable.k_ring, a.getStreamVolume(kinds[k]) / (float) Math.max(1, a.getStreamMaxVolume(kinds[k])));
        }, 60);
    }

    // ---- opening things

    boolean go(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            hide();
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    /** The first of these settings pages the phone has. */
    boolean go(String... pages) {
        for (String p : pages) if (go(new Intent(p))) return true;
        return go(new Intent(Settings.ACTION_SETTINGS));
    }

    /** Closes the panel first, for what must not have it in the picture. */
    void after(int action) {
        panel.hide(false);
        main.postDelayed(() -> performGlobalAction(action), 220);
    }

    @Override public void date() { if (!go(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR))) go(Settings.ACTION_DATE_SETTINGS); }
    @Override public void clock() { if (!go(new Intent(AlarmClock.ACTION_SHOW_ALARMS))) go(Settings.ACTION_DATE_SETTINGS); }
    @Override public void battery() { go(Intent.ACTION_POWER_USAGE_SUMMARY); }
    @Override public void carrier() { go("android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS", Settings.ACTION_NETWORK_OPERATOR_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS); }
    @Override public void gear() { go(Settings.ACTION_SETTINGS); }
    @Override public void gearHeld() { go(new Intent(this, MainActivity.class)); }
    @Override public void edit() { go(new Intent(this, EditActivity.class)); }
    @Override public void manage() { go("android.settings.ALL_APPS_NOTIFICATION_SETTINGS", "android.settings.NOTIFICATION_SETTINGS"); }

    static Bundle options() { return may(ActivityOptions.makeBasic()); }

    private static Bundle may(ActivityOptions o) { return o.setPendingIntentBackgroundActivityStartMode(Build.VERSION.SDK_INT >= 36 ? 3 : ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle(); }

    /** The app opens out of what was tapped, as far as that can be seen, if the phone does such a thing for an app; or null. */
    private Bundle out(View from) {
        Rect r = new Rect();
        if (from == null || !from.isAttachedToWindow() || Feel.calm(this) || !from.getLocalVisibleRect(r) || r.isEmpty()) return null;
        try {
            return may(ActivityOptions.makeClipRevealAnimation(from, r.left, r.top, r.width(), r.height()));
        } catch (RuntimeException | LinkageError e) {
            Trail.add("open out of a message: " + e);
            return null;
        }
    }

    private boolean fire(PendingIntent p) { return fire(p, null); }

    private boolean fire(PendingIntent p, View from) {
        if (p == null) return false;
        try {
            Bundle o = p.isActivity() ? out(from) : null;
            boolean sent = false;
            if (o != null) try {
                p.send(this, 0, null, null, null, null, o);
                sent = true;
            } catch (RuntimeException e) {                  // the app has to open, however it looks
                Trail.add("open out of a message: refused, " + e);
            }
            if (!sent) p.send(this, 0, null, null, null, null, options());
            if (p.isActivity()) hide();
            return true;
        } catch (PendingIntent.CanceledException e) {       // its app was stopped or updated
            return false;
        }
    }

    @Override public void open(Note n, View from) {
        PendingIntent p = n.open;
        if (p == null && n.media != null) p = new MediaController(this, n.media).getSessionActivity();
        if (!fire(p, from)) return;
        hide();             // also when the tap goes to a service first that opens the page
        if (n.autoCancel && NoteService.running != null) NoteService.running.dismiss(List.of(n));
    }

    @Override public void act(Note n, Note.Action a, View from) {
        if (a.input == null) {
            fire(a.intent);
        } else {
            ReplyActivity.next = a;
            ReplyActivity.to = n;
            go(new Intent(this, ReplyActivity.class));
        }
    }

    @Override public void guts(Note n, int what) {
        if (what == NoteCard.SNOOZE) {
            if (NoteService.running != null) NoteService.running.snooze(n, 3600000);
            return;
        }
        Intent app = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, n.pkg);
        if (n.channel.isEmpty() || !go(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, n.pkg).putExtra(Settings.EXTRA_CHANNEL_ID, n.channel))) go(app);
    }

    @Override public void dismiss(Note n) { if (NoteService.running != null) NoteService.running.dismiss(List.of(n)); }

    /** Closes the panel, too, when nothing is left that could be cleared. */
    @Override public void clearAll(List<Note> list) {
        if (NoteService.running != null) NoteService.running.dismiss(list);
        Set<String> out = new HashSet<>();
        for (Note n : list) out.add(n.key);
        for (Note n : notes) if (n.dismissable() && !out.contains(n.key)) return;
        hide();
    }

    @Override public MediaCard media(MediaSession.Token t) { return new MediaCard(panel.getContext(), new MediaController(this, t), this); }

    /** For layouts other apps bring along: their dark variant, and the panel closes when a button in there opens something. */
    @Override public Context remoteContext() {
        Configuration c = new Configuration(getResources().getConfiguration());
        c.uiMode = c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK | Configuration.UI_MODE_NIGHT_YES;
        return new ContextWrapper(createConfigurationContext(c)) {
            @Override public void startIntentSender(IntentSender s, Intent fill, int mask, int values, int extra, Bundle o) throws IntentSender.SendIntentException {
                super.startIntentSender(s, fill, mask, values, extra, o);
                if (opensScreen(s)) hide();
            }
        };
    }

    private static boolean opensScreen(IntentSender s) {
        Parcel p = Parcel.obtain();
        try {
            s.writeToParcel(p, 0);
            p.setDataPosition(0);
            PendingIntent i = PendingIntent.CREATOR.createFromParcel(p);
            return i == null || i.isActivity();
        } catch (RuntimeException e) {
            return true;
        } finally {
            p.recycle();
        }
    }
}
