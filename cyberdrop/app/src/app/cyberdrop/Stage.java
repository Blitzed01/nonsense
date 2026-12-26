package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Where the extras of one process live. Knows what the phone is doing, tells them, opens their windows and takes these away when they have to go,
 * whatever the extra itself thinks: they lie above everything, even above the phone's "not responding" and its power menu.
 * One is in the ExtraService, one in the DropService while pop-ups are on. Main thread only, except run() and what says so.
 */
final class Stage {
    /** One thing an extra shows. */
    static final class Shown {
        final Object what;
        private final Runnable remove;
        private LayoutParams at;
        private Root root;
        private WindowManager by;
        /** The time it was given; when that is over, 0 while it is on its way out; when it has to be gone, whatever happens. */
        private long limit, end, last;
        /** Since when it takes touches, 0 while it does not. */
        private long since;

        private Shown(Object what, Runnable remove) {
            this.what = what;
            this.remove = remove;
        }
    }

    static final class Job implements Runnable {
        private final Stage stage;
        private final Surface s;
        private final Runnable r;

        private Job(Stage stage, Surface s, Runnable r) {
            this.stage = stage;
            this.s = s;
            this.r = r;
        }

        @Override public void run() {
            s.jobs.remove(this);
            stage.run(s, r);
        }
    }

    /** The outermost view of every window: what is measured, laid out, drawn and touched inside it runs in the guard as well. */
    private final class Root extends FrameLayout {
        private final Surface s;
        private final WindowManager by;
        private boolean broken;
        /** Comes in with the first pass, which is guarded: as a child from the beginning, its onAttachedToWindow() would not be. */
        private View first;

        Root(Surface s, View v, WindowManager by) {
            super(context);
            this.s = s;
            this.by = by;
            first = v;
            setClipChildren(false);
        }

        /**
         * Takes the window away. The phone's live blur must not be cut off at full strength, or it may flash or stay behind: down to as little as there
         * is, nothing to be seen any more, and two pictures later the window goes. Where the blur has come down by itself it goes at once.
         */
        void leave() {
            if (closed || !down(this)) {
                end();
                return;
            }
            setVisibility(INVISIBLE);
            going.add(this);
            main.postDelayed(end, AFTER);
        }

        private final Runnable end = this::end;

        private boolean down(View v) {
            if (v instanceof Soft) return ((Soft) v).down();
            if (v instanceof StripView) return ((StripView) v).down();
            boolean any = false;
            if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) any |= down(((ViewGroup) v).getChildAt(i));
            return any;
        }

        /** The contents go first: an error while they are let go would keep the phone from ever taking the window away. */
        void end() {
            going.remove(this);
            main.removeCallbacks(end);
            first = null;
            String before = Faults.working(s.id);
            try {
                removeAllViews();
            } catch (Throwable e) {
                broken(e);
            } finally {
                Faults.working(before);
            }
            try {
                by.removeViewImmediate(this);
            } catch (IllegalArgumentException e) {          // the system was faster, or it never got there
                Log.w("CyberDrop", s.id + ": already gone", e);
            } catch (Throwable e) {                         // now it stays on the screen as long as this process lives
                new Handler(Looper.getMainLooper()).post(() -> {
                    Faults.working(s.id);
                    throw new IllegalStateException("a window that would not go", e);
                });
            }
        }

        /** Not at once: this is the middle of a pass over all views. */
        private void broken(Throwable e) {
            if (!broken) main.post(() -> failed(s, e));
            broken = true;
        }

        @Override protected void onMeasure(int w, int h) {
            String before = Faults.working(s.id);
            try {
                View v = first;
                first = null;
                if (v != null) addViewInLayout(v, -1, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                super.onMeasure(w, h);
            } catch (Throwable e) {
                setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
                broken(e);
            } finally {
                Faults.working(before);
            }
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            if (broken) return;
            String before = Faults.working(s.id);
            try {
                super.onLayout(changed, l, t, r, b);
            } catch (Throwable e) {
                broken(e);
            } finally {
                Faults.working(before);
            }
        }

        @Override protected void dispatchDraw(Canvas c) {
            if (broken) return;
            String before = Faults.working(s.id);
            try {
                super.dispatchDraw(c);
            } catch (Throwable e) {
                broken(e);
            } finally {
                Faults.working(before);
            }
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (broken || s.dead) return false;
            String before = Faults.working(s.id);
            try {
                if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) s.tap(); else s.used = SystemClock.uptimeMillis();
                return super.dispatchTouchEvent(e);
            } catch (Throwable x) {
                broken(x);
                return true;
            } finally {
                Faults.working(before);
            }
        }
    }

    /** Between two looks at the windows; a finger may hold a pane that much longer than its time. */
    private static final int LOOK = 100, HOLD = 30000;
    /** Two pictures, in which a blur is gone. */
    private static final int AFTER = 35;
    /** So long after a window that filled the screen has gone, a picture of the screen may still show it. */
    private static final int THROUGH = 200;
    /** How long the way out may take, by the reason (see Surface.leave). None when the phone is locked: what a message says must not be seen then. */
    private static final int[] WAY = {0, 300, 140, 0, 0, 300};
    /** The most for a window that takes touches; and the most it gets by asking for more again and again, counted from the last finger or key. */
    private static final long MOST = 60000, ALL = 180000;
    /** So long something may ring without a word that it is over. */
    private static final long RINGS = 300000;
    /**
     * The phone waits 500 ms for the answer to a key and then goes on by itself. Android 17 may hold a volume key back for up to 150 ms before it hands it to us and
     * counts only from then on; but it does not say so, and with the key's own time, from its going down, this is right in both cases. Later than the first the
     * extra is not asked any more, later than the second its answer does not count.
     */
    private static final int LATE = 430, TOO_LATE = 480;

    final AccessibilityService service;
    /** Dark, like the panel's. */
    final Context context;
    private final boolean apart;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Faults faults;
    private final WindowManager windows, ordinary;
    private final PowerManager power;
    private final KeyguardManager keyguard;
    private final AudioManager audio;
    private final Runnable changed;
    private final List<Surface> all = new ArrayList<>();
    /** Volume keys that are down and were taken, and by whom. */
    private final Map<Integer, Surface> held = new HashMap<>();
    /** Windows that cannot be seen any more and are about to go. */
    private final List<Root> going = new ArrayList<>();
    /** Which app a window belongs to, for the last forty that said so. */
    private final Map<Integer, String> names = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, String> e) { return size() > 40; }
    };
    private HandlerThread thread, looks;
    private Handler second, eyes;
    private boolean closed, filtering, asked;
    private long looked = -LOOK, quiet, filled = -THROUGH;

    Skin skin;
    boolean lit, locked, dropdown, alone;
    int call, window = -1;
    String front;
    final Rect screen = new Rect();

    /** changed: called when an extra was switched off for errors or came back, so that the page can say so. */
    Stage(AccessibilityService service, Runnable changed) {
        this.service = service;
        this.changed = changed;
        apart = App.extra;
        context = new ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_NoActionBar);
        faults = Faults.of(service);
        windows = service.getSystemService(WindowManager.class);
        // a window of the ordinary kind (2038) must not carry the service's token, or it would lie as high as the service's own
        ordinary = service.getApplicationContext().getSystemService(WindowManager.class);
        power = service.getSystemService(PowerManager.class);
        keyguard = service.getSystemService(KeyguardManager.class);
        audio = service.getSystemService(AudioManager.class);
        lit = power.isInteractive();
        locked = keyguard.isKeyguardLocked();
        call = state(audio.getMode());
        screen.set(windows.getMaximumWindowMetrics().getBounds());
        skin = Extras.look(service);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        // only the system can send these, but "user present" comes from its interface, so the receiver has to be open
        service.registerReceiver(phone, f, Context.RECEIVER_EXPORTED);
        service.registerReceiver(saving, new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        SemBlur.watch(service, blur);
        service.getContentResolver().registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, blur);
        audio.addOnModeChangedListener(main::post, modes);
        service.registerComponentCallbacks(turns);
    }

    void close() {
        if (closed) return;
        for (Surface s : new ArrayList<>(all)) end(s);
        closed = true;
        for (Root r : new ArrayList<>(going)) r.end();
        main.removeCallbacksAndMessages(null);
        asks(false);
        if (watcher != null) watcher.quit();
        if (thread != null) thread.quitSafely();
        if (looks != null) looks.quitSafely();
        service.unregisterReceiver(phone);
        service.unregisterReceiver(saving);
        service.getContentResolver().unregisterContentObserver(blur);
        audio.removeOnModeChangedListener(modes);
        service.unregisterComponentCallbacks(turns);
    }

    // ---- who is on it

    /** The switches, the look or an option may have changed. */
    void take() {
        if (closed) return;
        main.removeCallbacks(again);
        skin = Extras.look(context);
        if (apart) Looks.set(skin);         // for views that ask Looks; nothing is stored here
        if (apart) U.fit(screen.width(), screen.height(), skin.get(Skin.SIZE));       // in the dropdown's process the DropService does it
        boolean come = false;
        for (Extras.One o : Extras.ALL) {
            if (o.apart != apart) continue;
            Surface s = on(o.id);
            boolean want = Extras.wanted(context, o) && !faults.off(o.id);
            if (s != null && !want) end(s);
            if (s == null && want) {
                Surface n;
                try {
                    n = o.make();
                } catch (Throwable e) {
                    Log.w("CyberDrop", o.id, e);
                    count(o.id, e);
                    main.post(changed);
                    continue;
                }
                n.stage = this;
                n.id = o.id;
                n.known = known(o.id);
                all.add(n);
                run(n, () -> {
                    n.skin(skin);
                    n.start();
                });
                come = true;
            } else if (want && !s.known.equals(known(o.id))) {
                s.known = known(o.id);
                run(s, () -> s.skin(skin));
            }
        }
        filter();
        if (come) follow();
    }

    private final Runnable again = this::again;

    private void again() {
        take();
        changed.run();
    }

    private Surface on(String id) {
        for (Surface s : all) if (s.id.equals(id)) return s;
        return null;
    }

    boolean live() { return skin.glassy && skin.radius > 0 && Glass.brief(context); }

    /** Power saving, a theme or the setting for less transparency may take the phone's live blur away and bring it back; and the owner may switch animations off. */
    private final BroadcastReceiver saving = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { take(); }
    };
    private final ContentObserver blur = new ContentObserver(main) {
        @Override public void onChange(boolean self) { take(); }
    };

    /** What an extra goes by: the look, whether the live blur can be had and animations are wanted, and its own options. */
    private String known(String id) {
        TreeMap<String, Object> m = new TreeMap<>(Prefs.of(context).getAll());
        m.keySet().removeIf(k -> !k.startsWith(id + "_") || k.equals(id + "_turn") || k.equals(id + "_off") || k.equals(id + "_why") || k.equals(id + Told.RUNS));
        return skin + " " + live() + " " + Surface.calm(context) + " " + m;
    }

    /** Takes everything of this extra away and lets go of it. */
    private void end(Surface s) {
        if (s.dead) return;
        s.dead = true;                  // from here on nothing of it runs any more
        all.remove(s);
        for (Shown w : new ArrayList<>(s.shown)) remove(s, w);
        for (Job j : new ArrayList<>(s.jobs)) main.removeCallbacks(j);
        s.jobs.clear();
        for (Runnable r : s.ends) r.run();
        dark(s);
        String before = Faults.working(s.id);
        try {
            s.stop();
        } catch (Throwable e) {
            Log.w("CyberDrop", s.id + " did not end well", e);
        } finally {
            Faults.working(before);
        }
        time();
    }

    // ---- the guard

    /** Runs something of an extra. Whatever goes wrong there costs only that extra. Any thread. */
    boolean run(Surface s, Runnable r) {
        if (s.dead) return false;
        String before = Faults.working(s.id);
        try {
            r.run();
            return true;
        } catch (Throwable e) {
            if (Looper.myLooper() == Looper.getMainLooper()) failed(s, e); else main.post(() -> failed(s, e));
            return false;
        } finally {
            Faults.working(before);
        }
    }

    /** Its windows go, and a new one starts a second later; after the second error within two minutes none does. */
    private void failed(Surface s, Throwable e) {
        if (s.dead) return;
        Log.w("CyberDrop", s.id, e);
        end(s);
        if (count(s.id, e)) filter();           // not after the first one: asking for the keys again would break off a touch
        changed.run();
    }

    /** True: that was the second. */
    private boolean count(String id, Throwable e) {
        boolean off = faults.add(id, Faults.text(e));
        if (!off) main.postDelayed(again, 1000);
        return off;
    }

    /** What an extra says about itself, in the guard as well. After an error: no. */
    private boolean says(Surface s, BooleanSupplier q) {
        boolean[] v = {false};
        run(s, () -> v[0] = q.getAsBoolean());
        return v[0];
    }

    private int where(Surface s) {
        int[] v = {0};
        run(s, () -> v[0] = s.where());
        return v[0];
    }

    private interface Tell { void to(Surface s); }

    private void tell(Tell t) { for (Surface s : new ArrayList<>(all)) run(s, () -> t.to(s)); }

    // ---- what happens on the phone

    private final BroadcastReceiver phone = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_USER_PRESENT.equals(i.getAction())) lock();
            else screen(Intent.ACTION_SCREEN_ON.equals(i.getAction()));
        }
    };

    private void screen(boolean on) {
        overdue();
        boolean was = lit;
        lit = on;
        if (!on) {
            away(NOWHERE, Surface.OFF);
            for (int k : new ArrayList<>(held.keySet())) release(k);
        }
        lock();
        if (on) for (int t : new int[] {200, 1000, 3000}) main.postDelayed(this::lock, t);        // with a lock delay it comes later, and it goes without a word
        if (was != on) tell(s -> s.screen(on));
    }

    private void lock() {
        if (closed || keyguard.isKeyguardLocked() == locked) return;
        locked = !locked;
        if (!locked) wondered = -1;
        if (locked) away(Surface.LOCKED, Surface.LOCK);
        boolean now = locked;
        tell(s -> s.lock(now));
        main.post(this::follow);        // no app is in front now, or one is again, and that need not be said by a window
    }

    private final AudioManager.OnModeChangedListener modes = m -> { if (!closed) ring(state(m)); };

    static int state(int mode) {
        return mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_CALL_SCREENING ? Surface.RINGS : mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ? Surface.CALL : 0;
    }

    private void ring(int now) {
        overdue();
        if (now == call) return;
        call = now;
        if (now != 0) away(now == Surface.RINGS ? NOWHERE : Surface.CALL, Surface.RINGS);
        tell(s -> s.call(now));
    }

    /** A message rings or wants the whole screen, or the last of them is gone. Of alarms, and of calls with the phone on silent, the AudioManager says nothing. */
    void urgent(boolean on) {
        quiet = on ? SystemClock.uptimeMillis() + RINGS : 0;
        if (on) away(NOWHERE, Surface.RINGS); else follow();         // it is over, and of an alarm nobody else says so
    }

    private boolean rings() { return call == Surface.RINGS || SystemClock.uptimeMillis() < quiet; }

    void dropdown(boolean open) {
        overdue();
        if (dropdown == open) return;
        dropdown = open;
        if (open) away(NOWHERE, Surface.DROPDOWN);
        tell(s -> s.dropdown(open));
    }

    private final ComponentCallbacks turns = new ComponentCallbacks() {
        @Override public void onConfigurationChanged(Configuration c) { if (!closed) size(); }
        @Override public void onLowMemory() {}
    };

    private void size() {
        Rect r = windows.getMaximumWindowMetrics().getBounds();
        if (r.equals(screen)) return;
        screen.set(r);
        if (apart) U.fit(r.width(), r.height(), skin.get(Skin.SIZE));
        away(NOWHERE, Surface.TURNED);
        if (apart) tell(Surface::turned);
        else main.post(() -> { if (!closed) tell(Surface::turned); });          // the phone tells the DropService after this one, and only then the scale is right
    }

    void light(boolean locked) { tell(s -> s.light(locked)); }
    void arrived(StatusBarNotification n, Ranking r, Note o, boolean known) { tell(s -> s.arrived(n, r, o, known)); }
    void withdrawn(String key) { tell(s -> s.withdrawn(key)); }

    /** Only which app and which window, never what is in it. */
    void event(AccessibilityEvent e) {
        if (closed) return;
        overdue();
        for (Surface s : all) if (s.showing()) {        // the phone can be locked without the screen going off, and says nothing
            lock();
            break;
        }
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName() != null && e.getWindowId() != -1) names.put(e.getWindowId(), e.getPackageName().toString());
        tell(s -> s.event(e));
        follow();
    }

    /** Looks at the windows soon, but only when an extra goes by them. */
    private void follow() {
        boolean want = false;
        for (Surface s : new ArrayList<>(all)) want |= says(s, s::follows);
        if (!want) return;
        main.removeCallbacks(look);
        if (SystemClock.uptimeMillis() - looked < LOOK) main.postDelayed(look, LOOK); else look.run();
    }

    private final Runnable look = this::look;

    private void look() {
        looked = SystemClock.uptimeMillis();
        lock();
        size();
        List<AccessibilityWindowInfo> list = service.getWindows();
        AccessibilityWindowInfo top = null;
        for (AccessibilityWindowInfo w : list) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || w.isInPictureInPictureMode()) continue;
            if (top == null || w.isActive() && !top.isActive()) top = w;
        }
        if (top == null) {              // the phone is just changing over, or something of its own fills the screen; but when it is locked no app is in front
            if (locked && (window != -1 || front != null)) {
                window = -1;
                front = null;
                tell(s -> s.front(null, -1));
            }
        } else {
            Rect r = new Rect();
            top.getBoundsInScreen(r);
            alone = r.contains(screen);
            int id = top.getId();
            String app = names.get(id);
            if (app == null) ask(top);
            if (id != window || app != null && !app.equals(front)) {
                window = id;
                front = app;
                tell(s -> s.front(app, id));
            }
        }
        tell(s -> s.windows(list));
    }

    private int wondered = -1;
    /** So long an app gets that did not say its name, until it is asked for the second time. */
    private static final int SLOW = 3000;

    /**
     * An app that was there before this process has said nothing. So its window is asked once which app it belongs to, for that and nothing of what is in it, and
     * not on the main thread: an app that hangs may take seconds. When it does not answer, it is asked once more a little later, and again after unlocking.
     */
    private void ask(AccessibilityWindowInfo w) {
        int id = w.getId();
        if (id == wondered) return;
        wondered = id;
        ask(w, id, true);
    }

    private void ask(AccessibilityWindowInfo w, int id, boolean more) {
        eyes().post(() -> {
            String app = null;
            try {
                AccessibilityNodeInfo n = w.getRoot(0);
                if (n != null && n.getPackageName() != null) app = n.getPackageName().toString();
            } catch (RuntimeException e) {
                Log.w("CyberDrop", "which app", e);
            }
            String name = app;
            if (name == null && more) main.postDelayed(() -> { if (!closed && id == window && !names.containsKey(id)) ask(w, id, false); }, SLOW);
            if (name != null) main.post(() -> {
                if (closed || names.putIfAbsent(id, name) != null) return;           // meanwhile it has said so itself
                follow();
            });
        });
    }

    int bar() { return windows.getMaximumWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top; }
    boolean barSeen() { return windows.getMaximumWindowMetrics().getWindowInsets().isVisible(WindowInsets.Type.statusBars()); }

    // ---- keys

    /**
     * Each change here breaks off a touch that is just going on, so it happens only when an extra that uses keys is switched on or off. And once at the
     * start of the extras' process: the phone still goes by what the one before it has asked for.
     */
    private void filter() {
        boolean want = false;
        for (Surface s : new ArrayList<>(all)) want |= says(s, s::keys);
        if (want == filtering && (asked || !apart)) return;
        AccessibilityServiceInfo i = service.getServiceInfo();
        if (i == null) return;
        i.flags = want ? i.flags | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS : i.flags & ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        service.setServiceInfo(i);
        filtering = want;
        asked = true;
        time();
    }

    /** True: taken. A press and its release always go the same way, or the phone would hold a key down that nobody touches. The phone hands us every key, also those of a keyboard: only the volume keys go any further. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN && k != KeyEvent.KEYCODE_VOLUME_MUTE) return false;
        boolean up = e.getAction() == KeyEvent.ACTION_UP, first = !up && e.getRepeatCount() == 0;
        if (first) release(k);          // the phone has kept the last release to itself
        Surface s = up ? held.remove(k) : held.get(k);
        if (s != null) {
            s.used = SystemClock.uptimeMillis();
            run(s, () -> s.key(e));
            return true;
        }
        if (!first || closed) return false;
        overdue();
        if (dropdown || rings() || late(e) > LATE || !power.isInteractive()) return false;
        for (Surface x : new ArrayList<>(all)) {
            if (!says(x, x::keys)) continue;
            x.used = SystemClock.uptimeMillis();
            if (!says(x, () -> x.key(e))) continue;
            held.put(k, x);
            if (late(e) <= TOO_LATE) return true;
            Trail.add(x.id + ": needed too long for a key, " + late(e) + " ms");
            release(k);
            return false;
        }
        return false;
    }

    private static long late(KeyEvent e) { return SystemClock.uptimeMillis() - e.getEventTime(); }

    /** The extra gets the release of a key that the phone will not send: when the screen has gone off, or when the answer came too late. Else it would go on for ever. */
    private void release(int k) {
        Surface s = held.remove(k);
        long now = SystemClock.uptimeMillis();
        if (s != null) run(s, () -> s.key(new KeyEvent(now, now, KeyEvent.ACTION_UP, k, 0)));
    }

    // ---- windows

    boolean free(Surface s) {
        lock();
        return against(s) == null;
    }

    /** Why this extra may not show anything now, or null. */
    private String against(Surface s) {
        int w = where(s);
        return closed || s.dead ? "it has ended" : dropdown ? "the dropdown is open" : rings() ? "it rings"
                : call == Surface.CALL && (w & Surface.CALL) == 0 ? "there is a call" : !lit && (w & Surface.DARK) == 0 ? "the screen is off" : locked && (w & Surface.LOCKED) == 0 ? "the phone is locked" : null;
    }

    boolean show(Surface s, View v, LayoutParams p, long limit) {
        harmless(s, v, p);
        WindowManager by = p.type == LayoutParams.TYPE_ACCESSIBILITY_OVERLAY ? windows : ordinary;
        Shown old = find(s, v);
        if (old != null) {              // already there, perhaps on its way out
            if (against(s) != null) return false;
            old.at = p;
            if (v instanceof Pane) {
                ((Pane) v).in();
                p.preferredRefreshRate = ((Pane) v).moves() ? 120 : 0;
            }
            by.updateViewLayout(old.root, p);
            old.last = 0;
            keep(s, v, limit);
            return true;
        }
        if (v.getParent() instanceof Root) ((Root) v.getParent()).end();        // its last window was just about to go
        Pane pane = v instanceof Pane ? (Pane) v : null;
        if (pane != null) {
            pane.lives(r -> run(s, r), () -> finger(s, pane), moves -> rate(s, v, moves));
            pane.bright = () -> run(s, () -> s.bright(pane));
            pane.forget();
            if (s.dead) return false;
        }
        Root root = new Root(s, v, by);
        Shown w = new Shown(v, root::leave);
        w.at = p;
        w.by = by;
        w.root = root;
        return show(s, w, () -> {
            if (pane != null && pane.glass()) measure(s, w, pane);          // before its window is there, so that it is not in the picture itself
            by.addView(root, p);
        }, limit);
    }

    /**
     * Asks once how bright it is where the pane will rest and may grow to. No answer, or one that comes too late, changes nothing. Nor is anybody asked while
     * another extra fills the screen.
     */
    private void measure(Surface s, Shown w, Pane p) {
        if (filled(s)) return;
        Rect[] at = p.places();
        look(s, v -> { if (find(s, p) == w && w.end != 0) p.seen(at, v); }, at);
    }

    /** Another extra fills the screen, or did so until just now: the charging picture makes it dark, the edges glow, and when that goes the app may be white again. */
    boolean filled(Surface s) {
        for (Surface x : all) for (Shown w : x.shown) if (x != s && fills(w)) return true;
        return SystemClock.uptimeMillis() - filled < THROUGH;
    }

    private static boolean fills(Shown w) { return w.at != null && w.at.width == LayoutParams.MATCH_PARENT; }

    /** With the screen off there is nothing to be seen. */
    boolean look(Surface s, Consumer<Bright.Seen[]> got, Rect... where) {
        return !closed && !s.dead && lit && Bright.ask(service, eyes(), main, screen, () -> !closed && !s.dead, v -> run(s, () -> got.accept(v)), where);
    }

    /** The thread for what the phone or an app is asked. Not the one of work(): an app that hangs may keep an answer back for seconds, and the volume must not wait for that. */
    private Handler eyes() {
        if (looks == null) {
            looks = new HandlerThread("extras eyes");
            looks.start();
            eyes = new Handler(looks.getLooper());
        }
        return eyes;
    }

    boolean show(Surface s, Object what, Runnable add, Runnable remove, long limit) {
        if (find(s, what) == null) return show(s, new Shown(what, remove), add, limit);
        keep(s, what, limit);
        return true;
    }

    private boolean show(Surface s, Shown w, Runnable add, long limit) {
        overdue();
        lock();
        String no = against(s);
        if (no != null) {
            if (!no.equals(s.refused)) Trail.add(s.id + ": not shown, " + no);
            s.refused = no;
            return false;
        }
        s.refused = null;
        if (s.shown.isEmpty()) faults.mark(s.id, true);
        s.shown.add(w);
        w.end = w.last = SystemClock.uptimeMillis() + 10000;
        try {
            add.run();
        } catch (Throwable e) {         // whoever has another way to show it may go on with that
            remove(s, w);
            throw e;
        }
        keep(s, w.what, limit);
        return true;
    }

    /** Its time stands still while a finger is on it, and starts anew after that. */
    private void finger(Surface s, Pane p) {
        Shown w = find(s, p);
        if (w != null && !p.held()) keep(s, p, w.limit); else time();
    }

    /** 120 pictures a second only for what moves. */
    private void rate(Surface s, View v, boolean moves) {
        Shown w = find(s, v);
        if (w == null || w.at.preferredRefreshRate == (moves ? 120 : 0)) return;
        w.at.preferredRefreshRate = moves ? 120 : 0;
        w.by.updateViewLayout(w.root, w.at);
    }

    Shown find(Surface s, Object what) {
        for (Shown w : s.shown) if (w.what == what) return w;
        return null;
    }

    /** What lies over most of the screen takes no touches, or the phone could not be used any more. Of a pane only the glass counts, for only that takes any. */
    private void harmless(Surface s, View v, LayoutParams p) {
        float w = v instanceof Pane ? ((Pane) v).rest().width() : p.width, h = v instanceof Pane ? ((Pane) v).rest().height() : p.height;
        if (!touchable(p) || w >= 0 && w < screen.width() * .6f || h >= 0 && h < screen.height() * .6f) return;
        p.flags |= LayoutParams.FLAG_NOT_TOUCHABLE;
        Trail.add(s.id + ": too large to take touches");
    }

    private static boolean touchable(LayoutParams p) { return p != null && (p.flags & LayoutParams.FLAG_NOT_TOUCHABLE) == 0; }

    void update(Surface s, View v) {
        Shown w = find(s, v);
        if (w == null) return;
        harmless(s, v, w.at);
        if (w.end == 0) w.at.flags |= LayoutParams.FLAG_NOT_TOUCHABLE;          // on its way out
        w.by.updateViewLayout(w.root, w.at);
        if (touchable(w.at) && w.end > SystemClock.uptimeMillis() + MOST) keep(s, v, w.limit);          // it takes touches now? Then not for long
    }

    void keep(Surface s, Object what, long limit) {
        Shown w = find(s, what);
        if (w == null || w.last != 0 && w.end == 0) return;         // on its way out already
        w.limit = limit;
        long now = SystemClock.uptimeMillis();
        if (!touchable(w.at)) w.since = 0; else if (w.since == 0) w.since = now;
        w.end = limit == Surface.STAYS ? Surface.STAYS : now + limit;
        if (w.since > 0) w.end = Math.max(now, Math.min(Math.min(w.end, now + MOST), Math.max(w.since, s.used) + ALL));
        w.last = w.end == Surface.STAYS ? Surface.STAYS : w.end + WAY[Surface.TIME] + 200;
        time();
    }

    void hide(Surface s, Object what) {
        Shown w = find(s, what);
        if (w == null) return;
        remove(s, w);
        time();
    }

    private void remove(Surface s, Shown w) {
        if (!s.shown.remove(w)) return;
        if (fills(w)) filled = SystemClock.uptimeMillis();
        try {
            w.remove.run();
        } catch (Throwable e) {         // the system was faster, or it never got there
            Log.w("CyberDrop", s.id + ": already gone", e);
        }
        if (s.shown.isEmpty()) {
            faults.mark(s.id, false);
            dark(s);
        }
        run(s, () -> s.gone(w.what));
    }

    /** A situation in which nothing may be seen, whatever where() says. */
    private static final int NOWHERE = 0;

    /** Everything goes that may not be seen in this situation. */
    private void away(int allowed, int why) {
        for (Surface s : new ArrayList<>(all)) if (allowed == NOWHERE || (where(s) & allowed) == 0) away(s, why);
    }

    void away(Surface s, int why) {
        for (Shown w : new ArrayList<>(s.shown)) away(s, w, why);
        time();
    }

    /** The extra says how it leaves, and gets no more than the time there is. It takes no touches from now on. */
    private void away(Surface s, Shown w, int why) {
        int most = WAY[why];
        int[] ms = {0};
        if (!s.shown.contains(w) || most > 0 && !run(s, () -> ms[0] = s.leave(w.what, why, most)) || !s.shown.contains(w)) return;       // it is gone meanwhile
        if (most == 0 || ms[0] <= 0) {
            remove(s, w);
            return;
        }
        long gone = SystemClock.uptimeMillis() + Math.min(most, ms[0]);
        if (w.end != 0 || gone < w.last) w.last = gone;
        w.end = 0;
        if (!touchable(w.at)) return;
        w.at.flags |= LayoutParams.FLAG_NOT_TOUCHABLE;
        try {
            w.by.updateViewLayout(w.root, w.at);
        } catch (RuntimeException e) { /* it is gone already */ }
    }

    // ---- the limit: enforced by a message, by everything else that happens here, and in the extras' process by a second thread

    private final Runnable tick = this::overdue;
    private static boolean held(Shown w) { return w.what instanceof Pane && ((Pane) w.what).held(); }

    /** Whose time is up leaves; who should be gone is taken away. */
    private void overdue() {
        long now = SystemClock.uptimeMillis();
        for (Surface s : new ArrayList<>(all)) for (Shown w : new ArrayList<>(s.shown)) {
            if (w.end != 0 && now >= w.end && held(w) && now < w.end + HOLD) continue;
            if (now >= w.last) remove(s, w);
            else if (w.end != 0 && now >= w.end) away(s, w, Surface.TIME);
        }
        time();
    }

    /** Asks for the next look at the clock. */
    private void time() {
        long now = SystemClock.uptimeMillis(), next = Surface.STAYS, last = going.isEmpty() ? Surface.STAYS : now + AFTER;
        boolean stays = filtering;
        for (Surface s : all) for (Shown w : s.shown) {
            stays |= w.last == Surface.STAYS;
            long at = w.end == 0 ? w.last : w.end;
            next = Math.min(next, at <= now && at != 0 ? now + 500 : at);           // held by a finger: look again
            last = Math.min(last, w.end == 0 || w.last == Surface.STAYS || !held(w) ? w.last : w.last + HOLD);
        }
        main.removeCallbacks(tick);
        if (next != Surface.STAYS) main.postAtTime(tick, next);
        dog(last);
        asks(stays);
    }

    /** So long this process' main thread may be busy with one thing, ms: as long as the phone itself waits for an app. Less is no sure sign of a hang while the phone is very busy. */
    private static final int SIGN = 5000;
    private HandlerThread watcher;
    private Handler ear;

    /**
     * If this process' main thread hangs, nobody takes the windows away. So a second thread looks after the last limit: it asks the main thread for a
     * sign of life, and when none comes ends the process. The phone removes the windows with it and starts the service again.
     */
    private void dog(long last) {
        if (!apart) return;             // the dropdown's process is left to the phone
        if (ear != null) ear.removeCallbacksAndMessages(watcher);
        if (last != Surface.STAYS) ear().postAtTime(this::alive, watcher, last + 1000);
    }

    private Handler ear() {
        if (watcher == null) {
            watcher = new HandlerThread("extras watch");
            watcher.start();
            ear = new Handler(watcher.getLooper());
        }
        return ear;
    }

    /** On the second thread: a sign of life in time, or this process ends. The question goes ahead of all that waits there: behind pictures that are slow to draw it would come too late. */
    private void alive() {
        AtomicBoolean alive = new AtomicBoolean();
        main.postAtFrontOfQueue(() -> alive.set(true));
        ear.postAtTime(() -> { if (!alive.get()) Faults.hung(service); }, watcher, SystemClock.uptimeMillis() + SIGN);
    }

    private boolean asking;
    private final BroadcastReceiver wakes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { alive(); }
    };

    /**
     * A window that stays has no limit to go by, and with the keys taken each one waits half a second for a process that hangs. So as long as there is
     * such a thing the main thread is asked each time the screen goes on.
     */
    private void asks(boolean v) {
        if (!apart || v == asking) return;
        asking = v;
        if (v) service.registerReceiver(wakes, new IntentFilter(Intent.ACTION_SCREEN_ON), null, ear(), Context.RECEIVER_NOT_EXPORTED); else service.unregisterReceiver(wakes);
    }

    // ---- for the extras

    void later(Surface s, long ms, Runnable r) {
        if (s.dead) return;
        Job j = new Job(this, s, r);
        if (Looper.myLooper() == Looper.getMainLooper()) s.jobs.add(j); else main.post(() -> s.jobs.add(j));
        main.postDelayed(j, ms);
    }

    void cancel(Surface s, Runnable r) {
        for (Job j : new ArrayList<>(s.jobs)) if (j.r == r) {
            main.removeCallbacks(j);
            s.jobs.remove(j);
        }
    }

    void work(Surface s, Runnable r) {
        if (s.dead) return;
        if (thread == null) {
            thread = new HandlerThread("extras work");
            thread.start();
            second = new Handler(thread.getLooper());
        }
        second.post(() -> run(s, r));
    }

    void slow(Surface s, Runnable r) { if (!s.dead) eyes().post(() -> run(s, r)); }

    void listen(Surface s, boolean open, Consumer<Intent> to, String... actions) {
        IntentFilter f = new IntentFilter();
        for (String a : actions) f.addAction(a);
        BroadcastReceiver b = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { run(s, () -> to.accept(i)); }
        };
        service.registerReceiver(b, f, open ? Context.RECEIVER_EXPORTED : Context.RECEIVER_NOT_EXPORTED);
        s.ends.add(() -> service.unregisterReceiver(b));
    }

    @SuppressWarnings("deprecation") void wake(Surface s, int ms) {
        dark(s);
        s.lamp = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "CyberDrop:" + s.id);
        s.lamp.setReferenceCounted(false);
        s.lamp.acquire(Math.min(12000, ms));
    }

    private static void dark(Surface s) {
        if (s.lamp != null && s.lamp.isHeld()) s.lamp.release();
        s.lamp = null;
    }

    /** For the page: how each one works at the moment. */
    Map<String, String> routes() {
        Map<String, String> m = new HashMap<>();
        tell(s -> {
            String r = s.route();
            if (r != null) m.put(s.id, r);
        });
        return m;
    }

    /** For the report. */
    String now() {
        StringBuilder s = new StringBuilder("screen " + (lit ? "on" : "off") + (locked ? ", locked" : "") + (dropdown ? ", dropdown open" : "") + ", call " + call + (filtering ? ", keys" : "") + (alone ? "" : ", app not alone"));
        for (Surface x : all) s.append("; ").append(x.id).append(x.shown.isEmpty() ? "" : " showing");
        return s.toString();
    }
}
