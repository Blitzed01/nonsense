package app.cyberdrop;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Asks once whether anybody could see the screen: not while the phone lies face down, and not with something right in front of it, as in a pocket. After
 * that it only feels whether somebody picks the phone up, until stop().
 */
final class EdgeSense implements SensorEventListener {
    /** Down is where the back of the phone points when it lies on the table: about 9.8. Under this it hangs over or lies on its face. */
    private static final float OVER = -5;
    /** Centimetres. */
    private static final float NEAR = 5;
    /** So far from where it lay, on any axis: picked up, about 18 degrees. Each time the mean of so many ms, for the message itself may make the phone shake. */
    private static final float MOVED = 3;
    private static final int MEAN = 250;

    private final SensorManager m;
    /** Told once when it is known how the phone lies; told when it is picked up. */
    private final Runnable told, moved;
    private Sensor front;
    private Float down, near;
    private float far = NEAR;
    /** It listens; somebody still waits for the answer; the sensor for what is in front was asked too. */
    private boolean on, waits, asked;
    /** What came since then, and how the phone lay at first, once that is known. */
    private final float[] sum = new float[3], rest = new float[3];
    private boolean lay;
    private long since;
    private int n;

    EdgeSense(Context c, Runnable told, Runnable moved) {
        m = c.getSystemService(SensorManager.class);
        this.told = told;
        this.moved = moved;
    }

    void start() {
        stop();
        down = near = null;
        lay = false;
        n = 0;
        Sensor a = m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        front = m.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        Handler h = new Handler(Looper.getMainLooper());
        on = waits = true;
        if (a != null) m.registerListener(this, a, SensorManager.SENSOR_DELAY_UI, h);
        asked = front != null && m.registerListener(this, front, SensorManager.SENSOR_DELAY_UI, h);
        if (front != null) far = Math.min(NEAR, front.getMaximumRange());
    }

    /** The answer is known or no longer waited for: from now on only whether it is picked up. */
    void enough() {
        waits = false;
        if (on && asked) m.unregisterListener(this, front);
        asked = false;
    }

    void stop() {
        if (on) m.unregisterListener(this);
        on = false;
    }

    /** 0: it can be seen, as far as the phone knows. Else the text why not. A phone that does not say how it lies is left in the dark. */
    int against() { return down == null ? R.string.edge_why_lies : down < OVER ? R.string.edge_why_down : near != null && near < far ? R.string.edge_why_near : 0; }

    @Override public void onSensorChanged(SensorEvent e) {
        if (!on || e.values.length == 0) return;
        if (e.sensor.getType() == Sensor.TYPE_PROXIMITY) near = e.values[0];
        else if (e.values.length > 2) {
            down = e.values[2];
            lies(e.values);
        }
        if (!waits || down == null || asked && near == null) return;
        enough();
        told.run();
    }

    private void lies(float[] v) {
        long now = SystemClock.uptimeMillis();
        if (n == 0) {
            since = now;
            sum[0] = sum[1] = sum[2] = 0;
        }
        for (int i = 0; i < 3; i++) sum[i] += v[i];
        n++;
        if (now - since < MEAN) return;
        boolean away = false;
        for (int i = 0; i < 3; i++) {
            float mean = sum[i] / n;
            if (!lay) rest[i] = mean; else away |= Math.abs(mean - rest[i]) > MOVED;
        }
        lay = true;
        n = 0;
        if (away) moved.run();
    }

    @Override public void onAccuracyChanged(Sensor s, int a) {}
}
