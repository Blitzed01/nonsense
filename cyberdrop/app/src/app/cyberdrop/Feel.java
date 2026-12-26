package app.cyberdrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;

/** How much may move, and how much the phone may vibrate: the phone's own setting, and over it the owner's two choices. They belong to the phone, not to a look. */
final class Feel {
    /** Keys of the settings. CALM: 0 as the phone says, 1 animations always, 2 calm. BUZZ: 0 none, 1 those of version 1.0, 2 more. */
    static final String CALM = "calm", BUZZ = "buzz";
    /** For tick(): was there from the start; comes only with the choice "More". */
    static final int BEFORE = 1, MORE = 2;
    private static final int APART = 50;
    private static long last;

    private Feel() {}

    /** Nothing bends, bounces, grows or flashes, and what would fade is there at once; the panel still follows the finger. To be asked when a movement begins, not in every frame. */
    static boolean calm(Context c) {
        int k = Prefs.of(c).getInt(CALM, 0);
        return k == 2 || k != 1 && (!ValueAnimator.areAnimatorsEnabled() || Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1) == 0);
    }

    /** A short vibration under the finger. The phone makes it, so it stays silent when touch vibration is switched off there. Never from a method that draws. */
    static void tick(View v, int constant, int level) {
        if (level > Prefs.of(v.getContext()).getInt(BUZZ, BEFORE)) return;
        long now = SystemClock.uptimeMillis();
        if (level > BEFORE && now - last < APART) return;          // many small ones in a row would be one long rattle
        last = now;
        v.performHapticFeedback(constant);
    }

    /** For what does something when it is held: the phone itself lets that be felt, unless the owner wants no vibration. */
    static View.OnLongClickListener held(Runnable r) {
        return new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                r.run();
                last = SystemClock.uptimeMillis();          // felt right after this: no small one on top of it
                return true;
            }

            @Override public boolean onLongClickUseDefaultHapticFeedback(View v) { return Prefs.of(v.getContext()).getInt(BUZZ, BEFORE) >= BEFORE; }
        };
    }
}
