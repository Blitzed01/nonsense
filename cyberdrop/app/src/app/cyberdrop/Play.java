package app.cyberdrop;

import android.animation.ValueAnimator;
import android.content.Context;

/** Something that takes its time and then has arrived: tells before every picture how long it has been going on. Can be cut short or begun anew at any moment. */
final class Play {
    /** False: it has arrived, no further picture is needed. */
    interface To { boolean at(float ms); }

    private final To to;
    private final Beat beat = new Beat(this::beat);
    private long from;

    Play(To to) { this.to = to; }

    boolean running() { return beat.on(); }
    void stop() { beat.stop(); }

    /** The time begins with the next picture. */
    void go() { go(-1); }

    /** It began at this moment, by SystemClock.uptimeMillis(). */
    void go(long since) {
        beat.stop();
        from = since;
        to.at(0);
        beat.next();
    }

    private void beat(long now) {
        if (from < 0) from = now;
        if (to.at(Math.max(0, now - from)) && !beat.on()) beat.next();
    }

    /** How long something takes, in this look and with what the phone says about the speed of movements; 0 where nothing is to move. The choice "always" counts more than a phone that has switched them off. */
    static float time(Context c, Skin s, int ms) {
        if (Feel.calm(c)) return 0;
        return s.ms(ms) * scale();
    }

    /** What the phone says about the speed of movements; where it has them switched off they run at their own, for somebody who wants them all the same. */
    static float scale() {
        float k = ValueAnimator.getDurationScale();
        return k > 0 ? k : 1;
    }
}
