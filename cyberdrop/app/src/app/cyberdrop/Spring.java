package app.cyberdrop;

import android.view.Choreographer;

/** A value that glides to its goal, picking up the finger's speed. It does not go beyond it, except where the look wants a swing. Can be caught at any moment. */
final class Spring implements Choreographer.FrameCallback {
    interface To { void set(float v); }

    private final To to;
    private final float stiffness, near;
    private float value, speed, goal;
    private double w, pace = 1, swing = 1;          // swing: the damping, 1 for none
    private long last;
    private boolean running;
    private Runnable then;

    /** near: how close to the goal counts as there. */
    Spring(float stiffness, float near, To to) {
        this.stiffness = stiffness;
        this.near = near;
        this.to = to;
    }

    boolean running() { return running; }
    float goal() { return goal; }

    /** How fast and with how much swing it goes from now on: Skin.pace and Skin.damping. */
    void like(float pace, float damping) {
        this.pace = pace;
        swing = damping;
    }

    void stop() {
        if (running) Choreographer.getInstance().removeFrameCallback(this);
        running = false;
        then = null;
    }

    void go(float from, float goal, float speed, Runnable then) {
        stop();
        this.value = from;
        this.goal = goal;
        float way = goal - from;
        // a finger faster than the spring would carry it past the goal, so then the spring gets just stiff enough to stop there
        w = Math.max(Math.sqrt(stiffness) * pace, way == 0 ? 0 : speed / way);
        this.speed = way == 0 ? 0 : speed;
        this.then = then;
        last = 0;
        running = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** Pushed away from where it belongs, or while it is on its way back there: out as far as the push carries it, and back. */
    void push(float from, float goal, float speed) {
        go(from, goal, 0, null);
        w = Math.sqrt(stiffness) * pace;
        this.speed = speed;
    }

    @Override public void doFrame(long now) {
        if (!running) return;
        float dt = last == 0 ? 1 / 120f : Math.min((now - last) / 1e9f, 1 / 20f);
        last = now;
        // critically damped, solved exactly for this step
        double x = value - goal;
        if (swing >= 1) {
            double b = speed + w * x, e = Math.exp(-w * dt);
            value = (float) (goal + (x + b * dt) * e);
            speed = (float) ((b - w * (x + b * dt)) * e);
        } else {
            double n = swing * w, d = w * Math.sqrt(1 - swing * swing), e = Math.exp(-n * dt), b = (speed + n * x) / d, k = Math.cos(d * dt), s = Math.sin(d * dt);
            value = (float) (goal + e * (x * k + b * s));
            speed = (float) (e * ((b * d - n * x) * k - (x * d + n * b) * s));
        }
        if (Math.abs(value - goal) < near && Math.abs(speed) < near * 20) {
            running = false;
            value = goal;
            Runnable t = then;
            then = null;
            to.set(goal);
            if (t != null) t.run();
        } else {
            to.set(value);
            if (running) Choreographer.getInstance().postFrameCallback(this);
        }
    }
}
