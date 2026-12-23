package app.cyberdrop;

import android.view.Choreographer;

/** A value that glides to its goal without overshoot, picking up the finger's speed. Can be caught at any moment. */
final class Spring implements Choreographer.FrameCallback {
    interface To { void set(float v); }

    private final To to;
    private final float stiffness, near;
    private float value, speed, goal;
    private double w;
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
        w = Math.max(Math.sqrt(stiffness), way == 0 ? 0 : speed / way);
        this.speed = way == 0 ? 0 : speed;
        this.then = then;
        last = 0;
        running = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long now) {
        if (!running) return;
        float dt = last == 0 ? 1 / 120f : Math.min((now - last) / 1e9f, 1 / 20f);
        last = now;
        // critically damped, solved exactly for this step
        double x = value - goal, b = speed + w * x, e = Math.exp(-w * dt);
        value = (float) (goal + (x + b * dt) * e);
        speed = (float) ((b - w * (x + b * dt)) * e);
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
