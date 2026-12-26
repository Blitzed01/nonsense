package app.cyberdrop;

import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.LinkedHashSet;

/** The rights the app needs: which it has, how it gets them all at once through Shizuku, and how it repairs itself later without. */
final class Setup {
    private static final String LIST = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, WANTED = "wanted";

    private Setup() {}

    static ComponentName drop(Context c) { return new ComponentName(c, DropService.class); }
    static ComponentName notes(Context c) { return new ComponentName(c, NoteService.class); }
    static ComponentName extra(Context c) { return new ComponentName(c, ExtraService.class); }

    // ---- what is there

    /** May write the phone's settings itself; only a computer or Shizuku can give this. */
    static boolean secure(Context c) { return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED; }
    static boolean writes(Context c) { return secure(c) || Settings.System.canWrite(c); }
    static boolean ready(Context c) { return DropService.running != null && listens(c) && writes(c); }
    static boolean listens(Context c) { return c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(notes(c)); }
    static boolean awake(Context c) { return c.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName()); }

    /** Sees messages with one-time codes in full. */
    static boolean codes(Context c) {
        try {
            return c.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow("android:receive_sensitive_notifications", Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (IllegalArgumentException e) {
            return true;            // older than Android 15: nothing is hidden
        }
    }

    /** The accessibility service is switched on. */
    static boolean listed(Context c) { return listed(c, drop(c)); }

    static boolean listed(Context c, ComponentName me) {
        for (String s : services(c)) if (me.equals(ComponentName.unflattenFromString(s))) return true;
        return false;
    }

    private static LinkedHashSet<String> services(Context c) {
        LinkedHashSet<String> all = new LinkedHashSet<>();
        String s = null;
        try {
            s = Settings.Secure.getString(c.getContentResolver(), LIST);
        } catch (SecurityException e) { /* then as if there were none */ }
        if (s != null) for (String x : s.split(":")) if (!x.isEmpty()) all.add(x);
        return all;
    }

    /** Switches the accessibility service on or off and leaves all others alone. */
    static boolean list(Context c, boolean on) { return list(c, drop(c), on); }

    /** One at a time: the extras' service comes and goes on a thread of its own, and each call writes the whole list. */
    static synchronized boolean list(Context c, ComponentName me, boolean on) {
        LinkedHashSet<String> all = services(c);
        all.removeIf(s -> me.equals(ComponentName.unflattenFromString(s)));
        if (on) all.add(me.flattenToString());
        try {
            boolean done = Settings.Secure.putString(c.getContentResolver(), LIST, String.join(":", all));
            if (on) Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return done;
        } catch (SecurityException e) {
            return false;
        }
    }

    // ---- everything at once, as the shell that Shizuku runs

    /** Blocks; not for the main thread. Safe to repeat. Returns null when all is well, otherwise what the phone answered. */
    static String all(Context c) {
        String p = c.getPackageName(), n = notes(c).flattenToString();
        Shell.Result r = Shell.sh(String.join("\n",
                "pm grant " + p + " android.permission.WRITE_SECURE_SETTINGS",
                "pm grant " + p + " android.permission.READ_PHONE_STATE",
                "pm grant " + p + " android.permission.POST_NOTIFICATIONS",         // without it the phone drops the service's short messages
                "cmd appops set " + p + " WRITE_SETTINGS allow",
                "cmd appops set " + p + " ACCESS_RESTRICTED_SETTINGS allow",
                "cmd appops set " + p + " AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore",
                "cmd appops set " + p + " CONTROL_AUDIO_PARTIAL allow",
                "cmd appops set " + p + " CONTROL_AUDIO allow",
                "cmd deviceidle whitelist +" + p,
                // the right to see codes counts from the moment the listener is allowed, so it comes first
                "cmd appops set " + p + " RECEIVE_SENSITIVE_NOTIFICATIONS allow",
                "cmd notification disallow_listener " + n,
                "cmd notification allow_listener " + n), 20);
        if (r == null) return c.getString(R.string.shizuku_silent);
        if (!listed(c) && !list(c, true)) {
            LinkedHashSet<String> all = services(c);
            all.add(drop(c).flattenToString());
            Shell.sh("settings put secure " + LIST + " '" + String.join(":", all) + "'", 10);
        }
        want(c, true);
        for (int i = 0; i < 20 && !(DropService.running != null && listens(c)); i++) {
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                break;
            }
        }
        return listed(c) && listens(c) && writes(c) ? null : r.out;
    }

    // ---- repair

    /** The owner wants the service on. Cleared when they switch it off in the phone's settings, so nothing works against them. */
    static void want(Context c, boolean on) {
        SharedPreferences.Editor e = Prefs.of(c).edit().putBoolean(WANTED, on);
        if (!on) e.remove(AWAY);            // then it stays off
        e.commit();
    }
    private static boolean wanted(Context c) { return Prefs.of(c).getBoolean(WANTED, false); }

    /**
     * The owner has switched everything off, so the service goes from the phone's list. But while kinds of messages are still without the phone's own pop-up, a call in
     * one of them is seen only because this service opens its page: then it stays, without a dropdown, until Shizuku has put them back, and goes by itself (see
     * PopChannels.settle). Any thread.
     */
    static void off(Context c, boolean now) {
        if (now) Prefs.of(c).edit().putBoolean(GOES, true).commit();
        if (!Prefs.of(c).getBoolean(GOES, false) || !Prefs.on(c) && PopChannels.lowered(c) > 0) return;
        Prefs.of(c).edit().remove(GOES).commit();
        if (!Prefs.on(c) && secure(c)) list(c, false);
    }

    /** It is only still there for that. */
    static boolean goes(Context c) { return !Prefs.on(c) && Prefs.of(c).getBoolean(GOES, false) && secure(c) && listed(c); }

    private static final String GOES = "goes";

    /** This app itself took the service off the list for a moment. Noted before it does so: whatever happens in between, back() puts it there again. */
    private static final String AWAY = "away", AGAIN = "again", TRIES = "again_tries";
    private static final int MOST = 2;

    static boolean away(Context c) { return Prefs.of(c).getBoolean(AWAY, false); }

    /**
     * What a service may do belongs to its connection with the phone. An update makes a new one with the new list of abilities, unless the old one
     * was still alive at that moment; then the service has to go and come back once. True if it does so now.
     * Twice at most for each installed version, so that nothing can go round in circles; asked: the owner pressed a button, that always counts.
     */
    static boolean again(Context c, boolean asked) {
        if (!secure(c) || !listed(c) || away(c)) return false;
        SharedPreferences p = Prefs.of(c);
        long at = 0;
        try {
            at = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException e) { /* cannot be: it is this app */ }
        int tries = p.getLong(AGAIN, 0) == at ? p.getInt(TRIES, 0) : 0;
        if (!asked && tries >= MOST) return false;
        if (!p.edit().putLong(AGAIN, at).putInt(TRIES, tries + 1).commit()) return false;
        return leave(c, 3000);
    }

    /** Off the list, and back on it as soon as the service has really ended (DropService.end), after so many ms at the latest. Should this process die in between, an alarm wakes it. */
    private static boolean leave(Context c, int ms) {
        if (!Prefs.of(c).edit().putBoolean(AWAY, true).commit()) return false;
        c.getSystemService(AlarmManager.class).set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + ms + 2000,
                PendingIntent.getBroadcast(c, 1, new Intent(c, Wake.class).setAction("back"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        Trail.add("service: off and on again");
        if (!list(c, false)) {
            back(c);
            return false;
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> back(c), ms);
        return true;
    }

    /** Puts the service back if this app took it off. Runs at every start of the process too. */
    static void back(Context c) {
        if (away(c) && (list(c, true) || !secure(c))) Prefs.of(c).edit().remove(AWAY).commit();
    }

    /** After a start, an update or a forced stop the service may be missing from the phone's list. Looks a few times and puts it back. */
    static void heal(Context c) {
        back(c);
        Handler h = new Handler(Looper.getMainLooper());
        for (int s : new int[] {2, 6, 15}) h.postDelayed(() -> {
            if (DropService.running != null || !wanted(c) || !secure(c)) return;
            if (!listed(c)) list(c, true);
            // on the list and still not running: the phone set it aside after errors. It needs to see the entry go and come back.
            else if (s == 15) leave(c, 1200);
        }, s * 1000L);
    }
}
