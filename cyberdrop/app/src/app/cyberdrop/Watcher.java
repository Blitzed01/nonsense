package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Notices the phone's own dropdown and puts ours in its place, and knows when the phone is locked. Main thread only.
 *
 * The system interface offers "dismiss the shade" as a system action exactly while its shade is open and the phone is unlocked;
 * that needs no window titles and no language. Should a phone not do this, its shade window is recognised instead, by the name
 * it announces or, on a Samsung, by its size after One UI has said that the shade opens.
 */
final class Watcher {
    interface Host {
        /** The phone's own shade is opening: cover it at once. */
        void cover();
        /** It is gone again. */
        void uncover();
        /** Something about lock or shade changed: see whether the strip may stay. */
        void rearranged();
        void locked();
    }

    /** ASIDE: our panel could not be shown, so the phone's own dropdown is left alone until the phone was locked once. */
    static final int LOCKED = 0, ARMED = 1, WANTED = 2, THEIRS = 3, ASIDE = 4;
    private static final int DISMISS = AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE;
    private static final String UI = "com.android.systemui";
    private static final String[] SAMSUNG = {"EXPANDED", "COLLAPSED", "ANIMATING", "STARTED"};

    private final AccessibilityService service;
    private final Host host;
    private final KeyguardManager keyguard;
    private final ActivityManager activities;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Set<String> paneNames = new HashSet<>();
    private int mode = LOCKED, tries, shadeWindow = -1;
    private boolean open, covering;
    /** The action was seen at least once, so this phone reports it and windows need not be guessed at. */
    private boolean actionWorks;
    /** One UI has said that its shade opens. */
    private boolean said;
    private long saidAt, lastCheck;
    /** The phone took the finger from the strip, so its shade is wanted by nobody. */
    private boolean taken;
    private long unlockedAt = -10000, popUpAt = -10000;
    private boolean waiting, popped;

    Watcher(AccessibilityService service, Host host) {
        this.service = service;
        this.host = host;
        keyguard = service.getSystemService(KeyguardManager.class);
        activities = service.getSystemService(ActivityManager.class);
    }

    void start() {
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        // only the system can send these, but "user present" comes from its interface, so the receiver has to be open
        service.registerReceiver(screen, f, Context.RECEIVER_EXPORTED);
        // Samsung holds accessibility events back while its shade opens, but announces the shade itself
        IntentFilter s = new IntentFilter();
        for (String x : SAMSUNG) s.addAction("com.samsung.systemui.statusbar." + x);
        service.registerReceiver(shade, s, Context.RECEIVER_EXPORTED);
        readPaneNames();
        rearm();
    }

    void stop() {
        h.removeCallbacksAndMessages(null);
        for (BroadcastReceiver r : new BroadcastReceiver[] {screen, shade}) {
            try {
                service.unregisterReceiver(r);
            } catch (IllegalArgumentException e) { /* start() did not get that far */ }
        }
    }

    int mode() { return mode; }
    boolean armed() { return mode == ARMED; }

    /** Is the phone's own shade open now? */
    boolean theirsOpen() {
        try {
            for (AccessibilityNodeInfo.AccessibilityAction a : service.getSystemActions()) {
                if (a.getId() == DISMISS) {
                    actionWorks = true;
                    return true;
                }
            }
        } catch (RuntimeException e) { /* the connection is just going away */ }
        return (!actionWorks || said) && openByWindow();        // One UI has two panels, and may offer the action for one of them only
    }

    /** Something may have changed. Only changes count, never the mere presence of the shade. */
    void look() {
        boolean now = theirsOpen();
        if (!now) {
            h.removeCallbacks(recheck);
            waiting = false;
        }
        if (now == open) return;
        if (now && mode == ARMED && !taken) {
            // the phone reports an open shade for a moment while the lock screen goes away, and while a pop-up is swiped away
            long t = SystemClock.uptimeMillis();
            int wait = t - unlockedAt < 1500 ? 250 : popped || t - popUpAt < 1000 ? 800 : 0;
            if (wait > 0) {
                if (!waiting) h.postDelayed(recheck, wait);
                waiting = true;
                return;
            }
        }
        opened(now);
    }

    private void opened(boolean now) {
        open = now;
        Trail.add("shade: " + (now ? "open" : "closed") + (actionWorks ? "" : " (by window)") + ", mode " + mode);
        if (!now) {
            h.removeCallbacks(dismiss);
            if (covering) {
                covering = false;
                host.uncover();
            }
            if (mode == THEIRS) rearm();
        } else if (mode == WANTED) {
            h.removeCallbacks(giveUp);
            mode = THEIRS;
            host.rearranged();
        } else if (mode == ARMED) {
            checkLock();
            if (mode != ARMED) return;
            if (!Prefs.on(service) || !Prefs.replace(service) && !taken) {
                mode = THEIRS;
                host.rearranged();
                return;
            }
            covering = true;
            host.cover();
        }
    }

    private final Runnable recheck = this::checkAgain;

    private void checkAgain() {
        waiting = false;
        if (mode != ARMED || open || !theirsOpen()) return;
        if (SystemClock.uptimeMillis() - unlockedAt > 1500) {
            opened(true);
            return;
        }
        // still there: it was opened on the lock screen, by the owner
        open = true;
        mode = THEIRS;
        Trail.add("shade: open since the lock screen");
        host.rearranged();
    }

    /** Is one of the phone's pop-ups on the screen? True: there was one, and now it is gone. */
    boolean popUp(boolean there) {
        boolean gone = popped && !there;
        if (gone) popUpAt = SystemClock.uptimeMillis();
        popped = there;
        return gone;
    }

    /** The phone took the finger away from the strip: its shade will open any moment, or not at all. */
    void expect() {
        covering = taken = true;
        for (int t : new int[] {0, 40, 100, 200, 350, 550}) h.postDelayed(this::look, t);
        h.removeCallbacks(settled);
        h.postDelayed(settled, 900);
    }

    private final Runnable settled = this::settle;

    private void settle() {
        taken = false;
        if (open || !covering) return;
        covering = false;
        host.uncover();
    }

    /**
     * Ours can be seen, so theirs may go; never the other way round, or there might be no dropdown at all.
     * A collapse request is ignored while a finger still drags the shade, so it is repeated until the shade is gone.
     */
    void dismissTheirs() {
        if (!covering) return;
        tries = 0;
        h.removeCallbacks(dismiss);
        dismiss.run();
    }

    private final Runnable dismiss = new Runnable() {
        @Override public void run() {
            if (mode != ARMED || !theirsOpen()) {
                look();
                return;
            }
            if (++tries > 75) {             // six seconds: something else is going on, leave it to the owner
                covering = false;
                mode = THEIRS;
                host.uncover();
                host.rearranged();
                return;
            }
            if (tries == 12) Shell.later(() -> Shell.go("cmd statusbar collapse"));
            if ((tries & 1) == 0 || !collapse(service)) service.performGlobalAction(DISMISS);
            h.postDelayed(this, 80);
        }
    };

    /** Allowed for an app that targets Android 11 or older and has a running accessibility service. */
    private static boolean collapse(Context c) {
        try {
            Object bar = c.getSystemService("statusbar");
            bar.getClass().getMethod("collapsePanels").invoke(bar);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** The owner asked for the phone's own panel. */
    void openTheirs(boolean quickSettings) {
        mode = WANTED;
        host.rearranged();
        service.performGlobalAction(quickSettings ? AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS : AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS);
        h.removeCallbacks(giveUp);
        h.postDelayed(giveUp, 1500);
    }

    private final Runnable giveUp = () -> { if (mode == WANTED) rearm(); };

    void stepAside() {
        h.removeCallbacks(dismiss);
        h.removeCallbacks(settled);
        h.removeCallbacks(giveUp);
        covering = taken = false;
        mode = ASIDE;
        host.rearranged();
    }

    // ---- lock

    void checkLock() {
        boolean locked = locked();
        if (locked && mode != LOCKED) lockNow();
        else if (!locked && mode == LOCKED) {
            unlockedAt = SystemClock.uptimeMillis();
            rearm();
        }
    }

    /** On the lock screen, and while one app is pinned to the screen, the phone's own rules hold. */
    private boolean locked() { return keyguard.isKeyguardLocked() || activities.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE; }

    private void lockNow() {
        h.removeCallbacks(dismiss);
        h.removeCallbacks(giveUp);
        h.removeCallbacks(recheck);
        covering = taken = said = waiting = false;
        mode = LOCKED;
        host.locked();
        host.rearranged();
    }

    private void rearm() {
        open = theirsOpen();        // open before we were ready: leave it to the owner
        mode = locked() ? LOCKED : open ? THEIRS : ARMED;
        host.rearranged();
    }

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                lockNow();
                return;
            }
            checkLock();            // screen on: with a lock delay there may be no lock at all
            if (mode == LOCKED) for (int t : new int[] {200, 1000, 3000}) h.postDelayed(Watcher.this::checkLock, t);
        }
    };

    private final BroadcastReceiver shade = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = String.valueOf(i.getAction());
            Trail.add("one ui: " + a.substring(a.lastIndexOf('.') + 1));
            if (a.endsWith("EXPANDED")) {
                said = true;
                saidAt = SystemClock.uptimeMillis();
            } else if (a.endsWith("COLLAPSED")) {
                said = false;
            }
            look();
            for (int t : new int[] {60, 150, 300, 800}) h.postDelayed(Watcher.this::look, t);
        }
    };

    // ---- window events

    void onEvent(AccessibilityEvent e) {
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && UI.contentEquals(String.valueOf(e.getPackageName()))) {
            int pane = AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_APPEARED | AccessibilityEvent.CONTENT_CHANGE_TYPE_PANE_TITLE;
            List<CharSequence> t = e.getText();
            if ((e.getContentChangeTypes() & pane) != 0 && !t.isEmpty() && paneNames.contains(String.valueOf(t.get(0)))) shadeWindow = e.getWindowId();
        }
        long now = SystemClock.uptimeMillis();
        h.removeCallbacks(late);
        if (now - lastCheck < 100) {
            h.postDelayed(late, 100);
            return;
        }
        late.run();
    }

    private final Runnable late = this::check;

    private void check() {
        lastCheck = SystemClock.uptimeMillis();
        checkLock();
        look();
        host.rearranged();
    }

    /** The names the system interface gives its shade, in the phone's language. */
    private void readPaneNames() {
        try {
            Context ui = service.createPackageContext(UI, 0).createConfigurationContext(new Configuration(Resources.getSystem().getConfiguration()));
            for (String n : new String[] {"accessibility_desc_notification_shade", "accessibility_desc_quick_settings", "accessibility_desc_qs_notification_shade"}) {
                int id = ui.getResources().getIdentifier(n, "string", UI);
                if (id != 0) paneNames.add(ui.getResources().getString(id));
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException e) { /* then only the system action is left */ }
    }

    /** Second way: the window that carried one of those names has the focus, or One UI has just spoken; and it fills most of the screen, which a pop-up does not. */
    private boolean openByWindow() {
        if (shadeWindow == -1 && !said) return false;
        int w = service.getResources().getDisplayMetrics().widthPixels, tall = service.getResources().getDisplayMetrics().heightPixels;
        for (AccessibilityWindowInfo i : service.getWindows()) {
            if (i.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
            Region r = new Region();
            i.getRegionInScreen(r);
            Rect b = r.getBounds();
            if (b.width() < w * 9 / 10 || b.height() < tall / 2) continue;
            // our own panel takes the focus as soon as it covers theirs
            if (said || i.getId() == shadeWindow && (covering || i.isFocused() || i.isActive())) return true;
        }
        if (said && SystemClock.uptimeMillis() - saidAt > 700) said = false;
        return false;
    }

    /** For the report. */
    String signals() {
        StringBuilder ids = new StringBuilder();
        for (AccessibilityNodeInfo.AccessibilityAction a : service.getSystemActions()) ids.append(' ').append(a.getId());
        return "actions" + ids + ", shade " + (actionWorks ? "seen" : "not seen") + ", window " + shadeWindow + ", names " + paneNames.size();
    }
}
