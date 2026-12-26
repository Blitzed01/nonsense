package app.cyberdrop;

import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Insets;
import android.graphics.RectF;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.SparseBooleanArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.WindowInsets;
import android.view.WindowManager;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * The volume bar. The volume keys come here before the phone sees them; the volume is changed without the phone's own panel, and this bar shows it.
 * Whenever it is not sure that a press is meant for the volume, it leaves the key to the phone.
 */
final class Volume extends Surface {
    /**
     * A first press counts when the key is let go, at the latest so long after it went down: until then it may be half of a pair, the screenshot (power and
     * quieter) or the phone's own shortcut (both volume keys). Android 17 holds a volume key back for just that time before it hands it over, and then nothing is
     * left to wait for. With the bar on the screen each press counts at once.
     */
    static final int PAIR = 150;
    /** The phone sends no repeats to us while a key is held, so they are made here: the first, the others, and for how long at most. */
    static final int HOLD = 380, AGAIN = 85, LONGEST = 12000;
    /** When to look what became of a change. The phone makes it a moment after it was asked. */
    private static final int[] LOOKS = {15, 50, 130, 320};
    /** The phone lets us change nothing: after so many presses in vain the keys are its own again, for so long. */
    private static final int VAIN = 2, REST = 30000;

    private VolumeSound sound;
    private Pane pane;
    private VolumeBars bars;
    private Skin look;
    private boolean leaves;
    /** Pixels the glass keeps from the edge besides its usual distance: the camera's hole, buttons at the side. */
    private float edge;

    private VolumeSound.Levels levels;

    @Override int where() { return LOCKED | CALL; }
    @Override boolean keys() { return true; }
    /** The apps that keep the keys. */
    @Override boolean follows() { return true; }

    // ---- its life

    @Override void skin(Skin s) {
        if (sound == null) sound = new VolumeSound(context());
        boolean there = pane != null && showing(pane) && !leaves && levels != null && !s.equals(look);
        int kind = there ? bars.kind() : 0;
        look = s;
        if (pane != null) hide(pane);
        boolean right = right();
        Insets i = context().getSystemService(WindowManager.class).getMaximumWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout() | WindowInsets.Type.navigationBars());
        edge = right ? i.right : i.left;
        float w = U.f(VolumeBars.WIDE), far = w + U.f(40.5f) + edge;
        int room = (int) Math.ceil(VolumeBars.most());
        RectF r = place(w, right);
        pane = new Pane(context(), s, live()).at(r.left, r.top, r.width(), r.height(), corner()).from(right ? far : -far, 0, 1).times(360, 240).light(2.2f, 100, 800).room(right ? room : 0, 0, right ? 0 : room, 0);
        pane.plate.lightUnder = 0;              // the knob itself lights up in the hand
        bars = new VolumeBars(context(), this, pane, s, live(), calm(), right);
        pane.inside.addView(bars);
        leave = Collections.emptySet();
        work(() -> {
            Set<String> apps = Extras.apps(context(), VolumeOptions.LEAVE, VolumeOptions.cameras(context()));
            later(0, () -> leave = apps);
        });
        if (there) later(0, () -> { if (!showing(pane)) come(kind, levels); });         // another look while it can be seen: it is there again in that one
    }

    @Override void bright(Pane p) { if (p == pane) bars.bright(); }

    /** That of the approved page, and none larger than the look's own: with hard corners the bar has them too. */
    private float corner() { return Math.min(U.dp(8), U.f(skin().round)); }

    private boolean right() { return options().getInt(VolumeOptions.SIDE, VolumeOptions.RIGHT) == VolumeOptions.RIGHT; }

    /** Where the glass lies at this width. Upright it is where the approved page has it, near the keys; lying down in the middle. */
    private RectF place(float w, boolean right) {
        float h = U.f(VolumeBars.HIGH), gap = U.f(18) + edge, x = right ? screen().width() - w - gap : gap, y = wide() ? (screen().height() - h) / 2 : U.f(697.5f);
        return new RectF(x, y, x + w, y + h);
    }

    @Override void start() {
        listen(false, i -> { if (showing(pane)) look(); }, "android.media.VOLUME_CHANGED_ACTION", AudioManager.RINGER_MODE_CHANGED_ACTION, NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        try {
            context().getSystemService(CameraManager.class).registerAvailabilityCallback(cameras, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException e) {          // then the list of apps has to do
            Log.w("CyberDrop", "cameras", e);
        }
    }

    @Override void stop() {
        try {
            context().getSystemService(CameraManager.class).unregisterAvailabilityCallback(cameras);
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "cameras", e);
        }
    }

    /** Its place was worked out for the other direction. */
    @Override void turned() { skin(skin()); }
    @Override void call(int state) { enough(); }
    @Override void dropdown(boolean open) { enough(); }
    @Override void screen(boolean on) { enough(); }
    /** The others are unfolded and a finger goes on with something else. A single bar may stay its time: in a game there is always a finger. */
    @Override void tap() { if (bars.open()) bye(); }

    @Override int leave(Object what, int why, int most) {
        leaves = true;
        return super.leave(what, why, most);
    }

    @Override void gone(Object what) {
        if (what != pane || showing(pane)) return;
        leaves = false;
        bars.rest();
        RectF r = place(U.f(VolumeBars.WIDE), right());
        pane.at(r.left, r.top, r.width(), r.height(), corner());
    }

    @Override String route() { return SystemClock.uptimeMillis() < until ? context().getString(R.string.volume_vain) : null; }

    // ---- keys

    /** The key that is down and was taken, 0: none. The other one may come meanwhile, but is never taken then. */
    private int key;
    private int way;
    /** It has not counted yet. */
    private boolean open;
    private long since;
    /** Apps that keep the keys. */
    private Set<String> leave = Collections.emptySet();
    /** Which input devices are the phone's own keys. */
    private final SparseBooleanArray own = new SparseBooleanArray();

    /** The phone waits for the answer, so this only decides, by what is known already; all else comes later. Every down that was taken gets its up. */
    @Override boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (k != key) return true;
            // an up that the Stage has made itself, because the phone will not send one or has already taken the key back, begins and ends at the same time
            boolean counts = open && e.getEventTime() > e.getDownTime();
            enough();
            key = 0;
            int by = way;
            if (counts) later(0, () -> step(by));  // on its own: the next press may be here before this one has counted
            return true;
        }
        if (e.getRepeatCount() > 0) return true;
        long now = SystemClock.uptimeMillis(), age = Math.max(0, now - e.getDownTime());
        if (key != 0 && now - since > LONGEST) key = 0;         // nobody holds one that long: its release was lost, or the other key would be the phone's for ever
        if (key != 0) {                 // both: that is the phone's own shortcut
            enough();
            return false;
        }
        if (k == KeyEvent.KEYCODE_VOLUME_MUTE || !phones(e.getDeviceId()) || !ours()) return false;
        key = k;
        way = k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1;
        since = now;
        open = true;
        later(showing(pane) && !leaves ? 0 : Math.max(0, PAIR - age), press);
        later(Math.max(AGAIN, HOLD - age), again);
        return true;
    }

    /** Not when the app in front wants the keys for itself, or may: a camera is running. In a call it is the picture of a video call. */
    private boolean ours() {
        String app = front();                   // null: not known yet
        return (locked() || app == null || !leave.contains(app)) && (running.isEmpty() || call() != 0) && SystemClock.uptimeMillis() >= until;
    }

    /** The keys at the side of the phone. Not those of a keyboard, a headset or a remote, and not what an app sends. */
    private boolean phones(int device) {
        int i = own.indexOfKey(device);
        if (i >= 0) return own.valueAt(i);
        InputDevice d = InputDevice.getDevice(device);
        if (d == null) return false;
        boolean v = !d.isVirtual() && !d.isExternal();
        own.put(device, v);
        return v;
    }

    private final Runnable press = this::press, again = this::again;

    private void press() {
        open = false;
        cancel(press);
        step(way);
    }

    private void again() {
        if (key == 0 || !lit() || SystemClock.uptimeMillis() - since > LONGEST) return;
        if (open) press(); else if (!busy && todo == 0) step(way);
        later(AGAIN, again);
    }

    /** The key that is down does nothing more, whatever becomes of it. */
    private void enough() {
        open = false;
        cancel(press);
        cancel(again);
    }

    // ---- the volume

    /** The second thread is asking the phone for a step; how many more have been wished meanwhile. */
    private boolean busy;
    private int todo;
    /** A press waits to be judged: as long as it does, a volume that moves is the one the phone has chosen for the keys. Something has moved since the first such press. */
    private boolean waits, moved;
    /** Presses in vain; until when the phone has the keys back. */
    private int vain;
    private long until;

    private void step(int by) {
        if (busy) {
            todo = Math.max(-3, Math.min(3, todo + by));
            return;
        }
        ask(by);
    }

    private void ask(int by) {
        busy = true;
        work(() -> {
            VolumeSound.Levels before = sound.read();
            for (int i = Math.abs(by); i > 0; i--) sound.step(by);
            VolumeSound.Levels after = sound.read();
            later(0, () -> asked(before, after));
        });
    }

    private void asked(VolumeSound.Levels before, VolumeSound.Levels after) {
        busy = false;
        boolean there = showing(pane);
        if (!there || leaves) {
            if (there) leaves = !show(pane, time()) && leaves; else come(guess(), before);
        } else {
            keep(pane, time());
        }
        if (waits) seen(before); else levels = before;          // the press before this one may have moved it since the last look
        waits = true;
        seen(after);
        looks();
        int more = todo;
        todo = 0;
        if (more != 0) ask(more);
    }

    private void come(int kind, VolumeSound.Levels l) {
        bars.put(kind, call() == CALL);
        bars.take(l, true);
        pane.grows(place(bars.width(true), right()));
        leaves = !show(pane, time()) && leaves;
    }

    private long time() { return options().getInt(VolumeOptions.SECONDS, 3) * 1000L; }

    /** Which volume the keys most likely change; what has moved a moment later says it for certain. */
    private int guess() { return call() == CALL ? VolumeSound.CALL : VolumeSound.MUSIC; }

    /**
     * Looks a few times what the phone has made of it, then judges by one more look whether it does what we ask at all. Never by the time since the press: while this
     * process is busy, say with the first picture of the bar, all of that comes much later.
     */
    private void looks() {
        cancel(judge);
        for (Runnable r : glances) cancel(r);
        for (int i = 0; i < glances.length; i++) later(LOOKS[i], glances[i]);
        later(LOOKS[LOOKS.length - 1] + 60, judge);
    }

    private final Runnable[] glances = new Runnable[LOOKS.length];
    { for (int i = 0; i < glances.length; i++) glances[i] = this::look; }
    private boolean looking;

    private void look() {
        if (looking) return;
        looking = true;
        work(() -> {
            VolumeSound.Levels l = sound.read();
            later(0, () -> {
                looking = false;
                seen(l);
            });
        });
    }

    private void seen(VolumeSound.Levels l) {
        int k = levels == null ? -1 : l.moved(levels);
        levels = l;
        if (k >= 0 && waits && !bars.held()) {
            moved = true;
            if (!bars.open() && k != bars.kind()) bars.put(k, call() == CALL);
        }
        bars.take(l, false);
    }

    private final Runnable judge = () -> work(() -> {
        VolumeSound.Levels l = sound.read();
        later(0, () -> judge(l));
    });

    /** Nothing has moved although there was room: "do not disturb", the sound comes from another device, or the phone does not allow it. Its own panel knows more then. */
    private void judge(VolumeSound.Levels l) {
        seen(l);
        if (busy) return;               // the next press is on its way and is judged with this one
        if (moved) vain = 0; else if (!levels.end(bars.kind(), way)) vain++;
        waits = moved = false;
        if (vain < VAIN) return;
        vain = VAIN - 1;                // after that time a single one is enough
        until = SystemClock.uptimeMillis() + REST;
        enough();
        trail("the phone did not change the volume, so it gets the keys for " + REST / 1000 + " s");
        bye();
    }

    // ---- cameras

    private final Set<String> known = new HashSet<>(), running = new HashSet<>();
    /** The phone calls this directly, so nothing in it may fail. A camera counts as running only if it was free before: some are never there at all. */
    private final CameraManager.AvailabilityCallback cameras = new CameraManager.AvailabilityCallback() {
        @Override public void onCameraAvailable(String id) {
            known.add(id);
            running.remove(id);
        }

        @Override public void onCameraUnavailable(String id) { if (known.contains(id)) running.add(id); }
    };

    // ---- fingers

    /** What the owner has dragged each volume to and the phone has not been told yet, or -1; his finger has let go of it. */
    private final int[] wish = {-1, -1, -1, -1, -1};
    private final boolean[] ends = new boolean[VolumeSound.KINDS];
    private boolean sets;

    /** The owner drags a knob to this level; last: and has let go of it there. */
    void drag(int kind, int level, boolean last) {
        if (last) ends[kind] = true; else wish[kind] = level;
        if (!sets) set();
    }

    /** Only one at a time, and of a quick finger's levels only the newest. */
    private void set() {
        for (int k = 0; k < wish.length; k++) {
            int kind = k, level = wish[k];
            if (level >= 0) {
                wish[k] = -1;
                sets = true;
                work(() -> {
                    sound.set(kind, level);
                    later(0, () -> {
                        sets = false;
                        set();
                    });
                });
                return;
            }
            if (ends[k]) {
                ends[k] = false;
                settle(k);
            }
        }
    }

    /** The finger is gone. The line goes to where the volume really is; the phone may have refused the last bit, or asks first. */
    private void settle(int kind) {
        later(60, () -> {
            bars.free(kind);
            look();
        });
    }

    /** The sound icon. */
    void sound() {
        work(() -> {
            sound.turn();
            VolumeSound.Levels l = sound.read();
            later(0, () -> {
                levels = l;             // the ring's volume goes along, but that was no key
                bars.take(l, false);
            });
        });
    }

    void unfold() {
        boolean on = !bars.open(), right = right();
        if (on) bars.put(bars.kind(), call() == CALL);
        bars.unfold(on);
        RectF r = place(bars.width(), right);
        pane.resize(r.left, r.top, r.width(), r.height(), 300);
        update(pane);
    }

    /** The phone's own page about sound. Over the lock screen it could not be seen. */
    void page() {
        if (locked()) return;
        bye();
        try {
            service().startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w("CyberDrop", "sound page", e);
        }
    }
}
