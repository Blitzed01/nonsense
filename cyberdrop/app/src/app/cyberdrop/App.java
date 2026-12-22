package app.cyberdrop;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Method;

/** Start of the process: opens hidden calls, keeps errors from piling up, repairs the setup. */
public final class App extends Application {
    private static final String ERRORS = "errors", LAST = "error", AT = "error_at";

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        guard();
        openHidden();
    }

    @Override public void onCreate() {
        super.onCreate();
        Shell.init(this);
        Setup.heal(this);
    }

    /**
     * An error ends the process quietly and the system starts the services again. Three errors within two minutes
     * switch the app off, so a fault here can never keep the owner from the phone's own dropdown.
     */
    private void guard() { Thread.setDefaultUncaughtExceptionHandler((t, e) -> stop(this, e)); }

    /** Notes the error and ends the process. */
    static void stop(Context c, Throwable e) {
        try {
            Log.e("CyberDrop", "stopped", e);
            SharedPreferences p = Prefs.of(c);
            long now = System.currentTimeMillis();
            int n = now - p.getLong(AT, 0) < 120000 ? p.getInt(ERRORS, 0) + 1 : 1;
            SharedPreferences.Editor d = p.edit().putInt(ERRORS, n).putLong(AT, now).putString(LAST, Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\n" + Log.getStackTraceString(e));
            if (n >= 3) d.putBoolean(Prefs.ON, false).putInt(ERRORS, 0);
            d.commit();
            // after a second error the system would wait half an hour before it starts the services again
            c.getSystemService(AlarmManager.class).set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 2500,
                    PendingIntent.getBroadcast(c, 0, new Intent(c, Wake.class).setAction("again"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } catch (Throwable x) {
            Log.e("CyberDrop", "and could not note it", x);
        } finally {
            Process.killProcess(Process.myPid());
            System.exit(10);
        }
    }

    /** The same rule for the ways to end that no program notices itself: a fault in native code, or the system lost patience. */
    static void countEnds(Context c) {
        SharedPreferences p = Prefs.of(c);
        long now = System.currentTimeMillis(), since = Math.max(now - 120000, p.getLong("ends", 0));
        int n = 0;
        try {
            for (ApplicationExitInfo i : c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 8)) {
                int r = i.getReason();
                if (i.getTimestamp() > since && (r == ApplicationExitInfo.REASON_CRASH || r == ApplicationExitInfo.REASON_CRASH_NATIVE || r == ApplicationExitInfo.REASON_ANR)) n++;
            }
        } catch (RuntimeException e) { /* then only what guard() counts */ }
        if (n < 3) return;
        Trail.add("app: ended " + n + " times in two minutes, switched off");
        p.edit().putBoolean(Prefs.ON, false).putLong("ends", now).putString(LAST, "ended " + n + " times by the system").commit();
    }

    /** The last error as text for the settings screen, or null. */
    static String lastError(Context c) { return Prefs.of(c).getString(LAST, null); }
    static void forgetError(Context c) { Prefs.of(c).edit().remove(LAST).remove(ERRORS).remove(AT).apply(); }

    /** Lets this app call framework methods that are not in the public documentation. Everything that uses them can do without. */
    private static void openHidden() {
        try {
            Method forName = Class.class.getDeclaredMethod("forName", String.class), get = Class.class.getDeclaredMethod("getDeclaredMethod", String.class, Class[].class);
            Class<?> vm = (Class<?>) forName.invoke(null, "dalvik.system.VMRuntime");
            Object runtime = ((Method) get.invoke(vm, "getRuntime", null)).invoke(null);
            ((Method) get.invoke(vm, "setHiddenApiExemptions", new Class[] {String[].class})).invoke(runtime, new Object[] {new String[] {"L"}});
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w("CyberDrop", "hidden calls stay closed", e);
        }
    }
}
