package app.cyberdrop;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart or an update: starting the process is all it takes, App does the rest. */
public final class Wake extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Trail.add("wake: " + i.getAction());
        Setup.back(c);
    }
}
