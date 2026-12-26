package app.cyberdrop;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;

/**
 * The right to appear on top, borrowed for the strip as long as it is switched on: "over other apps", and Android 17's new one, with which such a window stands in
 * nobody's way. What it was before is written down first and put back afterwards; a right the owner had given himself is never touched, and one he takes away while
 * it is borrowed stays away until he switches the strip off. Dropdown's process only.
 */
final class StripRight {
    /** What the phone does here; tests put their own in its place. */
    interface Phone {
        boolean ready();
        /** AppOpsManager.MODE_..., or -1: this phone knows no such right. */
        int mode(Context c, String name);
        boolean run(String line);
    }

    static Phone phone = new Phone() {
        @Override public boolean ready() { return Shell.ready(); }
        @Override public int mode(Context c, String name) {
            try {
                return c.getSystemService(AppOpsManager.class).unsafeCheckOpRawNoThrow("android:" + name.toLowerCase(java.util.Locale.ROOT), Process.myUid(), c.getPackageName());
            } catch (IllegalArgumentException e) {
                return -1;
            }
        }
        @Override public boolean run(String line) { return Shell.go(line); }
    };

    private static final String[] NAME = {"SYSTEM_ALERT_WINDOW", "SYSTEM_APPLICATION_OVERLAY"};
    /** What each was before it was borrowed; there only as long as it is. */
    private static final String[] KEY = {"strip_had_over", "strip_had_right"};
    /** The owner has taken it away meanwhile. */
    static final String[] NO = {"strip_no_over", "strip_no_right"};
    private static final String NEWS = "strip_news";
    /** The words of the phone's shell, in the order of AppOpsManager.MODE_... */
    private static final String[] WORD = {"allow", "ignore", "deny", "default", "foreground"};

    private StripRight() {}

    /** Something is borrowed. */
    static boolean lent(Context c) { return Prefs.of(c).contains(KEY[0]) || Prefs.of(c).contains(KEY[1]); }

    /** Makes it as it should be now: takes what is missing, puts back what is no longer needed. Not on the main thread. As often as you like, and from everywhere. */
    static synchronized void fit(Context c) {
        boolean want = Extras.runs(c, Extras.STRIP) && StripOptions.needs(c), news = false;
        SharedPreferences p = Prefs.of(c);
        for (int i = 0; i < NAME.length; i++) {
            int now = phone.mode(c, NAME[i]);
            String had = p.getString(KEY[i], null);
            if (now < 0) continue;
            boolean has = now == AppOpsManager.MODE_ALLOWED;
            if (!want && p.contains(NO[i])) p.edit().remove(NO[i]).commit();
            // the phone's settings write a clear no; "default" is what this app itself (the glass check) or a clean-up leaves behind
            if (had != null && !has && (!want || now != AppOpsManager.MODE_DEFAULT)) {
                SharedPreferences.Editor e = p.edit().remove(KEY[i]);
                if (want) e.putBoolean(NO[i], true);
                e.commit();
                had = null;
                Trail.add("strip: " + NAME[i] + " was taken away");
            }
            boolean need = want && !p.getBoolean(NO[0], false) && !p.getBoolean(NO[i], false);         // without the old right the new one is of no use
            if (need == has || !need && had == null || !phone.ready()) continue;
            if (need && had == null && !p.edit().putString(KEY[i], WORD[Math.min(now, WORD.length - 1)]).commit()) continue;
            // the new right goes by the app as a whole, the old one by its package
            String who = (i == 0 ? "" : "--uid ") + c.getPackageName() + " " + NAME[i] + " ";
            boolean done = phone.run("cmd appops set " + who + (need ? "allow" : had));
            if (phone.mode(c, NAME[i]) != AppOpsManager.MODE_ALLOWED && (need || done)) p.edit().remove(KEY[i]).commit();          // nothing is borrowed (any more)
            Trail.add("strip: " + NAME[i] + (need ? " borrowed" : " put back") + (done ? "" : ", refused"));
            news |= need && done;
        }
        if (news) p.edit().putInt(NEWS, p.getInt(NEWS, 0) + 1).commit();        // tells the strip that it can be made in a way it could not before
    }
}
