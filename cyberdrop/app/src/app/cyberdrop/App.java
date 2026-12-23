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
    private static final String ERRORS = "errors", LAST = "error", AT = "error_at", ENDS = "ends";
    private static final long NEAR = 120000, DAY = 86400000;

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
     * An error ends the process quietly and the system starts the services again. The second one within two minutes switches the glass off: the dropdown
     * works without it. Three without glass switch the app off, so a fault here can never keep the owner from the phone's own dropdown.
     */
    private void guard() { Thread.setDefaultUncaughtExceptionHandler((t, e) -> stop(this, e)); }

    /** Notes the error and ends the process. */
    static void stop(Context c, Throwable e) {
        try {
            Log.e("CyberDrop", "stopped", e);
            SharedPreferences p = Prefs.of(c);
            long now = System.currentTimeMillis();
            int n = caught(p, now) + 1;
            boolean glass = n >= 2 && glass(c);
            SharedPreferences.Editor d = p.edit().putInt(ERRORS, n).putLong(AT, now).putString(LAST, Build.MODEL + ", Android " + Build.VERSION.RELEASE + (glass ? ", glass switched off" : "") + "\n" + Log.getStackTraceString(e));
            if (glass) flat(c, d);
            else if (n >= 3) d.putBoolean(Prefs.ON, false).putInt(ERRORS, 0);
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

    /** How many errors of the last two minutes are noted. */
    private static int caught(SharedPreferences p, long now) {
        long gone = now - p.getLong(AT, 0);
        return gone >= 0 && gone < NEAR ? p.getInt(ERRORS, 0) : 0;
    }

    /** Glass is in use: by the owner's choice, or because the check needs it whatever the switch says. */
    private static boolean glass(Context c) { return Prefs.glassy(c) || Findings.trip(c) || Findings.step(c) > 0; }

    /** Solid cards from the next start on, and the first page says why. A check that is under way ends too: it would bring the glass back. */
    private static void flat(Context c, SharedPreferences.Editor d) {
        if (Prefs.glassy(c)) d.putInt(Prefs.GLASS, Glass.FLAT + 1).putBoolean(Prefs.BROKE, true);
        d.putInt(ERRORS, 0);
        Findings.leave(c);
    }

    /**
     * The same rule for the ways to end that no program notices itself: a fault in native code, or the system lost patience. Before the windows are built.
     * One fault in native code is enough for the glass. This app has no such code of its own, so it comes from drawing, and after a second one the system
     * would wait half an hour before it starts the services again. What was before this version, or seems to lie ahead because the clock was set back, does not count.
     */
    static void countEnds(Context c) {
        SharedPreferences p = Prefs.of(c);
        long now = System.currentTimeMillis(), since = Math.max(past(p.getLong(ENDS, 0), now), past(installed(c), now));
        int n = 0, drawing = 0;
        try {
            for (ApplicationExitInfo i : c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 0)) {
                int r = i.getReason();
                long at = i.getTimestamp();
                if (at <= since || at > now || !c.getPackageName().equals(i.getProcessName())) continue;
                if (r == ApplicationExitInfo.REASON_CRASH_NATIVE && at > now - DAY) drawing++;
                if (at > now - NEAR && (r == ApplicationExitInfo.REASON_CRASH || r == ApplicationExitInfo.REASON_CRASH_NATIVE || r == ApplicationExitInfo.REASON_ANR)) n++;
            }
        } catch (RuntimeException e) { /* then only what guard() counts */ }
        if (n > 0) n += caught(p, now);         // without one of these guard() has seen to it itself
        boolean glass = (drawing > 0 || n >= 2) && glass(c);
        if (!glass && n < 3) return;
        String why = "ended by the system" + (drawing > 0 ? " because of a fault in native code" : " " + n + " times in two minutes") + (Findings.step(c) > 0 ? ", in step " + Findings.step(c) + " of the glass check" : "") + (glass ? ", glass switched off" : ", switched off");
        Trail.add("app: " + why);
        SharedPreferences.Editor d = p.edit().putLong(ENDS, now).putString(LAST, why);
        if (glass) flat(c, d);
        else d.putBoolean(Prefs.ON, false).putInt(ERRORS, 0);
        d.commit();
    }

    private static long past(long t, long now) { return t > now ? 0 : t; }

    private static long installed(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {           // cannot be: it is this app
            return 0;
        }
    }

    /** The glass gets another try: what happened before no longer counts. */
    static void again(Context c) { Prefs.of(c).edit().putLong(ENDS, System.currentTimeMillis()).remove(ERRORS).apply(); }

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
