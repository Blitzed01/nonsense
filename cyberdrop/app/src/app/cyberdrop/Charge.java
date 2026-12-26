package app.cyberdrop;

import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The charging picture when the cable goes in, or the phone is laid on a charger. The screen gets soft and dark, three windows of glass jump in, it
 * stands for two seconds and goes. The window takes no touches at all, so on the lock screen finger and PIN work at once below it; a tap ends it.
 */
final class Charge extends Surface {
    /** How long it fades in and out, when the windows begin to come and how long that takes. */
    private static final int FADE = 300, WAIT = 100, COME = 1300;
    /** In which the windows go by another brightness behind them, as a pane does. */
    private static final int GLIDE = 200;
    /** A cable that is loose: so long after it was put in, putting it in again counts for nothing. */
    private static final int LOOSE = 4000;
    /** But a plug may lose contact for a moment while it is pushed in. What that has cut off comes once more, when the cable has then been in for so long. */
    private static final int STEADY = 1000;
    /** So often it switches the light on by itself. After that not until the cable was left alone for so long: a bad pad would light up the bedroom all night. */
    private static final int LAMPS = 2, ALONE = 600000;
    /** The screen may go on so much later than the cable is in: then it starts with the screen. */
    private static final int LATE = 1500;
    /** With the screen off: so long it waits for the light. */
    private static final int LIGHT = 1000;
    private static final Interpolator EASE = new PathInterpolator(.05f, .7f, .1f, 1);

    private FrameLayout all;
    private Soft soft;
    private ChargePicture picture;
    private LayoutParams at;
    private ChargePlayer player;

    /** When the cable went in last, and when it did while the screen was off, 0: not; when it went in or out last. All in time that goes on while the phone sleeps. */
    private long plugged, dark, changed;
    /** The cable went out before the picture stood, so it is still to come; it has come once more already. */
    private boolean owed, again;
    private int lamps;
    /** The last time it was to switch the screen on the phone did not do it. */
    private boolean stayed;
    /** When it began to move, 0: it has not yet; when it began to leave; how strong it was then, and how long it may take. */
    private long began, left, way;
    private float was;
    /** The phone has refused the blur. */
    private boolean ticks, refused;
    private long tagged, moved, known;
    /** When its window was last taken away. */
    private long off = -LATE;
    private int watts;
    /** Counts the taps on "Show it now". */
    private int tries = -1;
    private final Set<String> cameras = ConcurrentHashMap.newKeySet();
    /** Which app a window belongs to, for the last forty that said so. */
    private final Map<Integer, String> names = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, String> e) { return size() > 40; }
    };
    /** It is to begin as soon as the app in front has said which one it is, or the screen may be looked at. */
    private boolean asks;

    @Override int where() { return LOCKED | (options().getBoolean(ChargeOptions.DARK, false) ? DARK : 0); }
    @Override String route() {
        if (stayed && options().getBoolean(ChargeOptions.DARK, false)) return context().getString(R.string.charge_stayed);
        return options().getInt(ChargeFilm.IN, 0) > 0 ? context().getString(calm() ? R.string.charge_film_calm : R.string.charge_film_on) : null;
    }

    @Override void skin(Skin s) {
        if (all == null) {
            all = new FrameLayout(context());
            all.addView(soft = new Soft(context()));
            all.addView(picture = new ChargePicture(context()));
        }
        // may come while it is showing: the phone's saving mode ends with the cable, and with that the glass comes back
        picture.take(s, live(), screen(), fine());
        refused = false;
        if (!live()) soft.set(0, 0, 0); else if (began > 0) blur();
        int t = options().getInt(ChargeOptions.TRY, 0);
        boolean show = tries >= 0 && t != tries;
        tries = t;
        if (show) {
            hide(all);
            begin();
        }
    }

    @Override void start() {
        cameras.add("com.sec.android.app.camera");
        work(this::findCameras);
        listen(false, i -> plugged(), Intent.ACTION_POWER_CONNECTED);
        listen(false, i -> unplugged(), Intent.ACTION_POWER_DISCONNECTED);
    }

    private void findCameras() {
        for (String a : new String[] {MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, MediaStore.INTENT_ACTION_VIDEO_CAMERA})
            for (ResolveInfo r : context().getPackageManager().queryIntentActivities(new Intent(a), 0)) if (r.activityInfo != null) cameras.add(r.activityInfo.packageName);
    }

    // ---- when

    /** The cable is in. The battery itself still says "not charging" for some seconds, so nobody asks it. */
    private void plugged() {
        long now = SystemClock.elapsedRealtime();
        boolean loose = plugged > 0 && now - plugged < LOOSE;
        plugged = now;
        touched(now);
        if (showing() && left == 0) return;
        if (!loose) owed = again = false; else if (!owed) return;
        if (!lit() && !lamp()) dark = now; else if (loose) later(STEADY, steady); else begin();
    }

    private void unplugged() {
        touched(SystemClock.elapsedRealtime());
        cancel(steady);
        if (showing(all) && left == 0) owed = !again && !stood(); else if (dark > 0 || asks) owed = !again;
        dark = 0;
        asks = false;
        bye();
    }

    private final Runnable steady = () -> {
        if (!owed || showing() || !lit() && !lamp()) return;
        again = true;
        begin();
    };

    /** All three windows are there, so the owner has seen it. */
    private boolean stood() { return began > 0 && (calm() || SystemClock.uptimeMillis() - began >= ms(WAIT + COME)); }

    private void touched(long now) {
        if (now - changed >= ALONE) lamps = 0;
        changed = now;
    }

    /** With the screen off: it may switch the light on. */
    private boolean lamp() { return (where() & DARK) != 0 && lamps < LAMPS; }

    @Override void screen(boolean on) {
        if (!on) return;
        if (showing(all)) {
            stayed = false;
            go();
        } else if (dark > 0 && SystemClock.elapsedRealtime() - dark < LATE) begin();
        dark = 0;
    }

    @Override void turned() { skin(skin()); }
    @Override void tap() { bye(); }

    @Override void event(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String app = e.getPackageName().toString();
        if (e.getWindowId() != -1) names.put(e.getWindowId(), app);
        if (showing() && cameras.contains(app)) bye();
    }

    // ---- what

    /**
     * Not over the camera. Looked at now and not remembered: after a photo the phone may have been locked, and the camera may have been there before
     * this process. An app that has not said anything since then is asked for its name, on a thread of its own, because it may hang.
     */
    private void begin() {
        AccessibilityWindowInfo w = app();
        String app = w == null ? "" : names.get(w.getId());
        asks = app == null;
        if (!asks) {
            begin(app);
            return;
        }
        long from = SystemClock.uptimeMillis();
        slow(() -> {
            String name = name(w);
            later(0, () -> {
                if (!asks) return;
                asks = false;
                if (SystemClock.uptimeMillis() - from < LATE) begin(name);
            });
        });
    }

    /** Somebody has just looked at the screen, the volume bar perhaps: it waits until it may look as well, a third of a second at most, or its glass would be dense for as long as it stands. */
    private void begin(String app) {
        long ms = !cameras.contains(app) && looks() ? soon() : 0;
        if (ms == 0) {
            now(app);
            return;
        }
        asks = true;
        later(ms, () -> {
            if (!asks) return;
            asks = false;
            now(app);
        });
    }

    /** The app in front, null: none, as on the lock screen. */
    private AccessibilityWindowInfo app() {
        AccessibilityWindowInfo top = null;
        for (AccessibilityWindowInfo w : service().getWindows())
            if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && !w.isInPictureInPictureMode() && (top == null || w.isActive() && !top.isActive())) top = w;
        return top;
    }

    /** Only the name of the app; nothing of what is in the window. */
    private static String name(AccessibilityWindowInfo w) {
        try {
            AccessibilityNodeInfo n = w.getRoot(0);
            return n == null || n.getPackageName() == null ? "" : n.getPackageName().toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private void now(String app) {
        owed = false;
        if (cameras.contains(app)) return;
        began = left = tagged = moved = 0;
        watts = 0;
        picture.in = picture.step = 0;
        picture.tagged = picture.moved = 1;
        battery();
        boolean film = !calm() && options().getInt(ChargeFilm.IN, 0) > 0 && ChargeFilm.file(context(), ChargeFilm.LAST, false).exists();
        player = film ? new ChargePlayer(context(), this::work, r -> later(0, r)) : null;
        picture.picture = null;
        picture.number = film ? 0 : -1;
        bright();
        at = whole();
        at.preferredRefreshRate = 120;
        if (!show(all, at, LIGHT + length())) return;
        if (lit()) {
            go();
            return;
        }
        lamps++;
        // the window first, then the light: so the lock screen is not seen without it for long. It lets go of the light with the window
        wake((int) Math.min(12000, LIGHT + length() + FADE));
        later(LIGHT, () -> {
            if (!showing(all)) return;          // the cable is out again
            boolean on = context().getSystemService(PowerManager.class).isInteractive();            // lit() is told of it a moment later, by a busy phone too late
            if (!on && !stayed) trail("the phone did not switch the screen on");
            stayed = !on;
            go();
        });
    }

    /** The last picture still stands or has only just gone. */
    private boolean same() { return showing(all) || SystemClock.uptimeMillis() - off < 200; }
    /** It wants to know how bright it is behind its windows. */
    private boolean looks() { return live() && lit() && free() && !same(); }

    /**
     * How bright it is behind each window, asked for just before they come; until the answer is there, and if there is none, they are as dense as over a
     * white app. When the last picture still stands or has only just gone, what was true for that is true for this one.
     */
    private void bright() {
        if (same()) return;
        known = 0;
        picture.known = 1;
        picture.behind();
        if (!looks()) return;
        look(v -> {
            if (!showing(all)) return;
            picture.behind(v);
            picture.known = 0;
            known = SystemClock.uptimeMillis();
            if (began > 0) ticks();
        }, picture.windows());
    }

    /** From the first picture until it leaves. */
    private long length() { return player != null ? WAIT + (ChargeFilm.LAST + 1) * 1000 / ChargePlayer.RATE : ms(WAIT + COME) + 1000 * Math.max(1, Math.min(8, options().getInt(ChargeOptions.STAY, 2))); }
    private int ms(int v) { return Math.round(v / skin().pace); }

    private void go() {
        if (began > 0 || left > 0 || !showing(all)) return;
        began = SystemClock.uptimeMillis();
        keep(all, length());
        if (player != null) player.at(0, false);
        ticks();
        later(LOOK, look);
    }

    /** Goes on before every picture as long as something moves, and only then. */
    private void ticks() {
        if (ticks) return;
        ticks = true;
        rate(120);
        each(ms -> {
            ticks = step();
            if (!ticks) rate(0);
            return ticks;
        });
    }

    private void rate(int v) {
        if (at.preferredRefreshRate == v || !showing(all)) return;
        at.preferredRefreshRate = v;
        update(all);
    }

    /** False: nothing moves any more. */
    private boolean step() {
        if (began == 0 || !showing(all)) return false;
        long now = SystemClock.uptimeMillis();
        boolean still = calm(), on = false;
        float t = now - began;
        if (left > 0) {
            float f = Math.min(1, (now - left) / (float) way);
            picture.in = was * (1 - f * f);
            on = f < 1;
        } else {
            picture.in = still ? 1 : EASE.getInterpolation(U.clamp01(t / ms(FADE)));
            on = picture.in < 1;
        }
        blur();
        if (player == null) {
            picture.step = still ? 1 : U.clamp01((t - ms(WAIT)) / ms(COME));
            on |= picture.step < 1;
        } else {
            on |= film((int) ((t - WAIT) * ChargePlayer.RATE / 1000));
        }
        picture.tagged = tagged == 0 || still ? 1 : U.clamp01((now - tagged) / (float) ms(FADE));
        picture.moved = moved == 0 || still ? 1 : Look.STANDARD.getInterpolation(U.clamp01((now - moved) / 200f));
        picture.known = known == 0 || still ? 1 : U.clamp01((now - known) / (float) ms(GLIDE));
        picture.invalidate();
        return on || picture.tagged < 1 || picture.moved < 1 || picture.known < 1;
    }

    private boolean film(int n) {
        if (n < 0) return true;
        if (n <= ChargeFilm.LAST) player.at(n, picture.printed());
        if (player.broken()) {              // somebody has cleared our files: then the drawn one, at once
            trail("the original pictures cannot be read");
            player = null;
            picture.picture = null;
            picture.number = -1;
            began = SystemClock.uptimeMillis() - ms(WAIT);
            keep(all, length());
            return true;
        }
        picture.picture = player.picture();
        picture.number = Math.min(n, ChargeFilm.LAST);
        return n <= ChargeFilm.LAST;
    }

    /** The phone's blur does not fade with the window, so it gets stronger and weaker by itself. */
    private void blur() {
        if (refused || !live()) return;
        float a = picture.in, share = a * a * (3 - 2 * a);
        refused = !soft.set(skin().brief, share, 0);
        if (refused) picture.take(skin(), false, screen(), fine());         // solid windows, and darker around them
    }

    @Override int leave(Object what, int why, int most) {
        if (began == 0 || calm()) return 0;
        way = Math.max(1, Math.min(most, ms(FADE)));
        left = SystemClock.uptimeMillis();
        was = picture.in;
        ticks();
        return (int) way;
    }

    @Override void gone(Object what) {
        off = SystemClock.uptimeMillis();
        began = known = 0;
        cancel(look);
        player = null;
        picture.picture = null;
    }

    // ---- the battery

    private static final int LOOK = 300;
    private final Runnable look = this::look;

    /** The charge goes up and the charger tells its strength while the picture stands. */
    private void look() {
        if (!showing(all) || left > 0) return;
        battery();
        later(LOOK, look);
    }

    /** The phone keeps the last message about its battery, so nobody has to listen all day long. */
    private void battery() {
        Intent i = context().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), of = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int w = fast(watts(i.getIntExtra("max_charging_current", 0), i.getIntExtra("max_charging_voltage", 0)), i);
        long now = SystemClock.uptimeMillis();
        if (w != 0 && watts == 0 && began > 0) tagged = now;            // it comes in by itself; and once there it stays, whatever charger and phone still agree on
        if (w > 0 || watts == 0) watts = w;
        if (!picture.say(level < 0 || of <= 0 ? -1 : Math.max(0, Math.min(100, level * 100 / of)), watts) || began == 0) return;
        if (picture.moved == 0) moved = now;
        ticks();
    }

    /** Microampere times microvolt; 0 for what cannot be true. */
    static int watts(int current, int voltage) {
        double w = current / 1e6 * (voltage / 1e6);
        return current <= 0 || voltage <= 0 || w < 1 || w > 250 ? 0 : (int) Math.round(w);
    }

    /** What the yellow line says: 25, 45 or 65; 0: none, the charger is a slow one; -1: a fast one that does not say how fast. */
    private static int fast(int w, Intent i) {
        if (w >= 20) return w < 35 ? 25 : w < 55 ? 45 : 65;
        // Samsung's own word for it, where it is there. A small number does not count against that: the phone passes a higher one on up to five seconds late
        Object o = i.getExtras() == null ? null : i.getExtras().get("hv_charger");
        return Boolean.TRUE.equals(o) || o instanceof Integer && (Integer) o > 0 ? -1 : 0;
    }
}
