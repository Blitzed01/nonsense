package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Status bar, charging, volume and edge light, in a process of their own (":extra"): whatever goes wrong here, the dropdown goes on.
 * What is switched on and how it looks it is told by the dropdown's process (see Extras and Told); it decides nothing about that itself.
 * The phone keeps this service apart from DropService in everything: its own connection, its own windows, its own count of errors.
 */
public final class ExtraService extends AccessibilityService {
    private static final Binder mine = new Binder();

    private Stage stage;
    private IBinder life;

    @Override protected void onServiceConnected() {
        end(false);                             // the phone may connect a second time
        Faults.of(this).left();
        stage = new Stage(this, () -> say(Extras.HEALTH));
        registerReceiver(orders, new IntentFilter(Extras.ORDER), Context.RECEIVER_NOT_EXPORTED);
        Trail.add("extras: on");
        stage.take();
        say(Extras.HELLO);
        wake();
    }

    /**
     * When the phone has to start several services again it lets ten seconds pass between any two, and this one may well have come first. But it starts at
     * once what waits for a process that is there. So the dropdown's process is started from here: with that its services are back.
     */
    private void wake() { sendBroadcast(new Intent(this, Wake.class).setAction("extras")); }

    @Override public boolean onUnbind(Intent i) {
        end(true);
        return super.onUnbind(i);
    }

    @Override public void onDestroy() {
        end(true);
        super.onDestroy();
    }

    private void end(boolean tell) {
        if (stage == null) return;
        stage.close();
        stage = null;
        unregisterReceiver(orders);
        if (tell) say(Extras.OUT);              // was it the owner, in the phone's settings? The other side can see that
    }

    // ---- from the dropdown's process

    private final BroadcastReceiver orders = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String what = Told.what(c, i);
            if (stage == null) return;
            if (what.equals(Extras.STATE)) {
                Told t = Told.here(c);
                t.take(i.getStringExtra("state"));
                Bundle b = i.getBundleExtra("life");
                living(b == null ? null : b.getBinder("life"));
                stage.dropdown(t.open());
                if (t.rings()) stage.urgent(true);
                stage.take();
                say(Extras.HEALTH);
            } else if (what.equals(Extras.OPEN)) {
                stage.dropdown(i.getBooleanExtra(Extras.OPEN, false));
            } else if (what.equals(Extras.LIGHT)) {
                stage.light(i.getBooleanExtra("locked", true));
            } else if (what.equals(Extras.URGENT)) {
                stage.urgent(i.getBooleanExtra(Extras.URGENT, false));
            } else if (what.equals(Extras.ASK)) {
                say(Extras.HEALTH);
            } else if (what.equals(Extras.LEAVE)) {
                disableSelf();                  // nothing needs it any more, and the app may not change the phone's list
            }
        }
    };

    /** When the dropdown's process ends, its dropdown is gone too, and nobody would say so. */
    private void living(IBinder b) {
        if (b == null || b == life) return;
        life = b;
        try {
            b.linkToDeath(() -> new Handler(Looper.getMainLooper()).post(() -> {
                if (life != b) return;
                life = null;
                if (stage == null) return;
                stage.dropdown(false);
                wake();
            }), 0);
        } catch (RemoteException e) {
            life = null;
        }
    }

    /** How it is here: what was switched off for errors, how each one works, the last things that happened. */
    private void say(String what) {
        Intent i = Told.message(this, Extras.REPORT, what);
        try {
            JSONObject o = new JSONObject().put("off", Faults.of(this).report()).put("trail", Trail.text());
            if (stage != null) o.put("routes", new JSONObject(stage.routes())).put("now", stage.now());
            i.putExtra("health", o.toString());
        } catch (JSONException e) { /* only for numbers that are none */ }
        Bundle b = new Bundle();
        b.putBinder("life", mine);
        sendBroadcast(i.putExtra("life", b));
    }

    // ---- from the phone

    @Override protected boolean onKeyEvent(KeyEvent e) { return stage != null && stage.key(e); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { if (stage != null) stage.event(e); }
    @Override public void onInterrupt() {}
}
