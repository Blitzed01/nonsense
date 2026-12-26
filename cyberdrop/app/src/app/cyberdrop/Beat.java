package app.cyberdrop;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import java.util.function.LongConsumer;

/**
 * The clock of everything that moves in the extras: calls once before the next picture, with the time in milliseconds. The phone's own animations will
 * not do, power saving stops them. And should the phone send no pictures, as to an app that has shown nothing for some seconds, this goes on with ten
 * steps a second: what has begun to come arrives. Main thread only.
 */
final class Beat implements Choreographer.FrameCallback, Runnable {
    private static final int LATE = 100;
    private static final Handler main = new Handler(Looper.getMainLooper());

    private final LongConsumer to;
    private boolean on;

    Beat(LongConsumer to) { this.to = to; }

    /** Asks for the next one. */
    void next() {
        if (on) return;
        on = true;
        Choreographer.getInstance().postFrameCallback(this);
        main.postDelayed(this, LATE);
    }

    void stop() {
        if (!on) return;
        on = false;
        Choreographer.getInstance().removeFrameCallback(this);
        main.removeCallbacks(this);
    }

    /** The next one is still to come. */
    boolean on() { return on; }

    @Override public void doFrame(long t) { beat(t / 1000000); }
    @Override public void run() { beat(SystemClock.uptimeMillis()); }

    private void beat(long ms) {
        stop();
        to.accept(ms);
    }
}
