package app.cyberdrop;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import java.lang.reflect.Method;

/** Screen brightness as the phone's own slider sees it: 0 to 1 along the track. Reading and writing happen on the worker thread. */
final class Light {
    private static final int STEP = 33, PERCENT = 1;
    // the shape of the slider's curve (hybrid log-gamma, as in Android's own SystemUI)
    private static final float R = .5f, A = .17883277f, B = .28466892f, C = .55991073f;

    private final Context c;
    private final Handler work;
    private final DisplayManager displays;
    private Method get, set;
    private float want;
    private boolean waiting;
    private long last;

    Light(Context c, Handler work) {
        this.c = c;
        this.work = work;
        displays = c.getSystemService(DisplayManager.class);
        try {       // Android 17 speaks the slider's own language
            get = DisplayManager.class.getMethod("getBrightness", int.class, int.class);
            set = DisplayManager.class.getMethod("setBrightness", int.class, float.class, int.class);
        } catch (NoSuchMethodException e) {
            get = set = null;
        }
    }

    /** -1 when the phone does not say. */
    float read() {
        if (get != null) {
            try {
                float v = (float) get.invoke(displays, 0, PERCENT);
                if (v >= 0) return U.clamp01(v / 100);
            } catch (ReflectiveOperationException | RuntimeException e) {
                Log.w("CyberDrop", "brightness", e);
            }
        }
        int v = number(Settings.System.SCREEN_BRIGHTNESS, -1);
        return v < 0 ? -1 : toTrack((v - 1) / 254f);
    }

    boolean auto() { return number(Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1; }

    void auto(boolean on) {
        work.post(() -> {
            try {
                Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, on ? 1 : 0);
            } catch (RuntimeException e) {
                Log.w("CyberDrop", "automatic brightness", e);
            }
        });
    }

    private int number(String key, int or) {
        try {
            return Settings.System.getInt(c.getContentResolver(), key, or);
        } catch (RuntimeException e) {
            return or;
        }
    }

    /** From any thread, as often as the finger moves. */
    void write(float v) {
        synchronized (this) {
            want = U.clamp01(v);
            if (waiting) return;
            waiting = true;
        }
        work.postDelayed(this::apply, Math.max(0, STEP - (SystemClock.uptimeMillis() - last)));
    }

    private void apply() {
        float v;
        synchronized (this) {
            v = want;
            waiting = false;
        }
        last = SystemClock.uptimeMillis();
        try {
            if (set != null) set.invoke(displays, 0, v * 100, PERCENT);
            else Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 1 + Math.round(254 * toLight(v)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w("CyberDrop", "brightness", e);
            if (set != null) {          // refused: the old way needs less
                set = null;
                apply();
            }
        }
    }

    static float toLight(float x) {
        float v = x <= R ? (x / R) * (x / R) : (float) Math.exp((x - C) / A) + B;
        return U.clamp(v, 0, 12) / 12;
    }

    static float toTrack(float light) {
        float n = U.clamp01(light) * 12;
        return U.clamp01(n <= 1 ? (float) Math.sqrt(n) * R : A * (float) Math.log(n - B) + C);
    }
}
