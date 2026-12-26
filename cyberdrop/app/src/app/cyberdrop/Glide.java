package app.cyberdrop;

import android.animation.TimeInterpolator;
import android.os.SystemClock;

/**
 * A value on its way for a fixed time, like Android's own ValueAnimator, but nothing is made new when it starts, so it can start anew at every touch.
 * It also moves where the phone has its animations switched off, because the owner can want them here all the same: ask Feel.calm() before.
 */
final class Glide {
    private final Spring.To to;
    private final Play play = new Play(this::at);
    private float from, goal, lasts;
    private TimeInterpolator curve;
    private boolean running;

    Glide(Spring.To to) { this.to = to; }

    /** When the goal is reached this is false already. */
    boolean running() { return running; }

    void stop() {
        play.stop();
        running = false;
    }

    /** curve: null for even steps. */
    void go(float from, float goal, int ms, TimeInterpolator curve) { go(from, goal, (long) (ms * Play.scale()), -1, curve); }

    /** The same for something that has to end with a time of the phone, whatever its animations are set to and however late the first frame comes. */
    void exactly(float from, float goal, long ms, TimeInterpolator curve) { go(from, goal, ms, SystemClock.uptimeMillis(), curve); }

    private void go(float from, float goal, long ms, long since, TimeInterpolator curve) {
        stop();
        this.from = from;
        this.goal = goal;
        this.curve = curve;
        lasts = ms;
        if (ms <= 0) {
            to.set(goal);
            return;
        }
        running = true;
        play.go(since);
    }

    private boolean at(float ms) {
        if (!running) return false;
        float t = ms / lasts;
        running = t < 1;
        to.set(running ? from + (goal - from) * (curve == null ? t : curve.getInterpolation(t)) : goal);
        return running;
    }
}
