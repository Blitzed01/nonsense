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
    /** This is the process of the extras (see ExtraService). It has its own rules for errors and never touches what belongs to the dropdown. */
    static boolean extra = String.valueOf(getProcessName()).endsWith(":extra");

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        guard();
        openHidden();
    }

    @Override public void onCreate() {
        super.onCreate();
        if (extra) return;              // it is told the look, ready made
        Looks.load(this);
        Shell.init(this);
        Setup.heal(this);
        Extras.start(this);
    }

    /**
     * An error ends the process quietly and the system starts the services again. The second one within two minutes puts the look aside, glass and all: the dropdown
     * works without it. Three with the 8T's own look switch the app off, so a fault here can never keep the owner from the phone's own dropdown.
     * What Faults counts for an extra, in this process a pop-up, does not count here.
     */
    private void guard() { Thread.setDefaultUncaughtExceptionHandler((t, e) -> { if (extra) Faults.end(this, e); else stop(this, e); }); }

    /** Notes the error and ends the process. */
    static void stop(Context c, Throwable e) {
        try {
            Log.e("CyberDrop", "stopped", e);
            boolean pop = Faults.note(c, e) || trying();        // a pop-up's error counts for the pop-ups and not for the dropdown
            SharedPreferences p = Prefs.of(c);
            long now = System.currentTimeMillis();
            int n = pop ? 0 : caught(p, now) + 1;
            boolean glass = glass(c), look = n >= 2 && (glass || !plain(p));
            SharedPreferences.Editor d = p.edit().putString(LAST, Build.MODEL + ", Android " + Build.VERSION.RELEASE + (look ? less(glass) : "") + "\n" + Log.getStackTraceString(e));
            if (!pop) d.putInt(ERRORS, n).putLong(AT, now);
            if (look) flat(c, d);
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

    /** The error came with a look that is not stored: a finger was still on a slider. The next start draws what was there before, and that one is innocent. */
    private static boolean trying() {
        try {
            return Looks.trying;
        } catch (Throwable e) {         // Looks may be what fails
            return false;
        }
    }

    /** How many errors of the last two minutes are noted. */
    private static int caught(SharedPreferences p, long now) {
        long gone = now - p.getLong(AT, 0);
        return gone >= 0 && gone < NEAR ? p.getInt(ERRORS, 0) : 0;
    }

    /** Glass is in use: by the look, or because the check needs it whatever that says. */
    private static boolean glass(Context c) { return glassy(Prefs.of(c)) || Findings.trip(c) || Findings.step(c) > 0; }

    private static boolean glassy(SharedPreferences p) {
        Skin s = look(p);
        return s == null || s.glassy;
    }

    /** The look in use asks no more of the phone than version 1.0 did: there is nothing that could be put aside. */
    private static boolean plain(SharedPreferences p) {
        Skin s = look(p);
        return s != null && s.with(Skin.SIZE, 100).with(Skin.DIM, 50).equals(Skin.of(Skin.TODAY).with(Skin.DIM, 50));
    }

    /** What the next start would begin with, read from what is stored: Looks itself is not asked, because it may be at fault. Null: that cannot be read, and may be what fails. */
    private static Skin look(SharedPreferences p) {
        try {
            Object s = p.getAll().get(Looks.LOOK);
            if (s == null) return Skin.of(p.contains(Looks.BAD) || Looks.off(p) ? Skin.TODAY : Skin.GLASS);
            Skin.Found f = Skin.read((String) s, Skin.of(Skin.TODAY));
            return f == null ? null : f.skin;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String less(boolean glass) { return glass ? ", glass switched off" : ", look put aside"; }

    /**
     * The 8T's own look from the next start on, and the first page says why. With a look that has glass, the switch there brings it back.
     * A check that is under way ends too: it would bring the glass back.
     */
    private static void flat(Context c, SharedPreferences.Editor d) {
        SharedPreferences p = Prefs.of(c);
        if (!plain(p)) {
            if (glassy(p)) d.putBoolean(Prefs.BROKE, true).remove(Looks.WAS);          // the switch brings back the one used last, and that is this one
            Looks.told(p, d, false);
            aside(p, d);
        }
        d.putInt(ERRORS, 0);
        Findings.leave(c);
    }

    /**
     * Looks itself is not asked for this, because it may be at fault too. The look a phone starts with is not stored; then only the mark is set, which keeps
     * Looks from starting with it again.
     */
    private static void aside(SharedPreferences p, SharedPreferences.Editor d) {
        Object look = p.getAll().get(Looks.LOOK);           // of whatever type
        if (look != null || !p.contains(Looks.BAD)) d.putString(Looks.BAD, look == null ? "" : look.toString()).remove(Looks.LOOK);
    }

    /**
     * The same rule for the ways to end that no program notices itself: a fault in native code, or the system lost patience. Before the windows are built.
     * One fault in native code is enough for the glass. This app has no such code of its own, so it comes from drawing, and after a second one the system
     * would wait half an hour before it starts the services again. What was before this version, or seems to lie ahead because the clock was set back, does not count,
     * nor does an end that Faults has counted for a pop-up.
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
                if (r != ApplicationExitInfo.REASON_CRASH && r != ApplicationExitInfo.REASON_CRASH_NATIVE && r != ApplicationExitInfo.REASON_ANR || Faults.took(c, at)) continue;
                if (r == ApplicationExitInfo.REASON_CRASH_NATIVE && at > now - DAY) drawing++;
                if (at > now - NEAR) n++;
            }
        } catch (RuntimeException e) { /* then only what guard() counts */ }
        int caught = n > 0 ? caught(p, now) : 0;        // without one of these guard() has seen to it itself
        n += caught;
        boolean glass = glass(c), look = drawing > 0 && glass || n >= 2 && (glass || !plain(p));
        if (!look && n < 3) return;
        String why = "ended by the system" + (drawing > 0 ? " because of a fault in native code" : " " + n + " times in two minutes") + (Findings.step(c) > 0 ? ", in step " + Findings.step(c) + " of the glass check" : "") + (look ? less(glass) : ", switched off");
        Trail.add("app: " + why);
        SharedPreferences.Editor d = p.edit().putLong(ENDS, now);
        if (caught == 0) d.putString(LAST, why);        // else the text of the error is there, which says more
        if (look) flat(c, d);
        else d.putBoolean(Prefs.ON, false).putInt(ERRORS, 0);
        d.commit();
        if (look) Looks.load(c);               // no window is built yet, and the extras hear of it too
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
