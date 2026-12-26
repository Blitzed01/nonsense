package app.cyberdrop;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Counts what goes wrong, for each extra by itself: the second error within two minutes switches that one off, and nothing else.
 * Each of the two processes has a file of its own for this. An extra that has a window open is marked on disk: whoever is still marked
 * when the process starts again was there when it ended.
 */
final class Faults {
    private static final long SPAN = 120000;
    private static Faults here;
    /** Whose code runs on this thread right now. */
    private static final ThreadLocal<String> working = new ThreadLocal<>();

    private final Context c;
    private final boolean apart = App.extra;
    private final SharedPreferences p;
    private final File marks;

    private Faults(Context c) {
        this.c = c.getApplicationContext() == null ? c : c.getApplicationContext();
        p = this.c.getSharedPreferences(apart ? "extra" : "extra_main", Context.MODE_PRIVATE);
        marks = new File(this.c.getFilesDir(), apart ? "showing" : "showing_main");
    }

    static synchronized Faults of(Context c) { return here == null ? here = new Faults(c) : here; }

    /** From here on this thread works for that extra; null: for none. Returns who it was before. */
    static String working(String id) {
        String before = working.get();
        working.set(id);
        return before;
    }

    // ---- counting

    /** One more. True: that was the second within two minutes, and now it is off. */
    synchronized boolean add(String id, String what) {
        long now = System.currentTimeMillis();
        int n = now - p.getLong(id + "_at", 0) < SPAN ? p.getInt(id + "_n", 0) + 1 : 1;
        SharedPreferences.Editor e = p.edit().putInt(id + "_n", n < 2 ? n : 0).putLong(id + "_at", now).putString(id + "_why", what);
        if (n >= 2) e.putInt(id + "_off", turn(id));
        e.commit();             // this process may not live much longer
        Extras.One o = Extras.of(id);
        if (n >= 2 && !apart && o != null && o.apart) Prefs.of(c).edit().putInt(id + "_off", turn(id)).putString(id + "_why", what).commit();       // its settings failed, which are in this process; written where the other one's report goes
        Trail.add(id + ": error" + (n < 2 ? "" : ", the second, switched off") + ": " + what);
        return n >= 2;
    }

    /** Nobody can be named. The third within two minutes switches off all that live here. In the dropdown's process App counts these. */
    private synchronized void nameless(String what) {
        if (!apart) return;
        long now = System.currentTimeMillis();
        int n = now - p.getLong("_at", 0) < SPAN ? p.getInt("_n", 0) + 1 : 1;
        SharedPreferences.Editor e = p.edit().putInt("_n", n < 3 ? n : 0).putLong("_at", now);
        if (n >= 3) for (Extras.One o : Extras.ALL) if (o.apart) e.putInt(o.id + "_off", turn(o.id)).putString(o.id + "_why", what);
        e.commit();
        Trail.add("extras: error of nobody in particular" + (n < 3 ? "" : ", the third, all switched off") + ": " + what);
    }

    /** Goes up each time the owner switches an extra on: what was switched off for errors belongs to one turn and is over with the next. */
    private int turn(String id) { return Prefs.of(c).getInt(id + "_turn", 0); }
    boolean off(String id) { return p.getInt(id + "_off", -1) == turn(id); }
    String why(String id) { return p.getString(id + "_why", ""); }

    /** What the settings page wants to know: who is switched off, since which turn and why. */
    synchronized JSONObject report() {
        JSONObject o = new JSONObject();
        try {
            for (Extras.One x : Extras.ALL) if (x.apart == apart && off(x.id)) o.put(x.id, new JSONObject().put("off", turn(x.id)).put("why", why(x.id)));
        } catch (JSONException e) { /* only for numbers that are none */ }
        return o;
    }

    // ---- marks

    /** Before its first window comes, after its last one is gone. One small file: quick, and it outlives any end of the process. */
    void mark(String id, boolean on) {
        File f = new File(marks, id);
        try {
            if (on) marks.mkdirs();
            if (on) f.createNewFile(); else f.delete();
        } catch (IOException | SecurityException e) {
            Trail.add(id + ": no mark, " + e);
        }
    }

    private List<String> marked() {
        List<String> all = new ArrayList<>();
        for (Extras.One o : Extras.ALL) if (new File(marks, o.id).exists()) all.add(o.id);
        return all;
    }

    /** At the start of the process, before any window: whoever is still marked had one open when it ended. */
    synchronized void left() {
        end = 0;
        for (String id : marked()) {
            String why = ended(new File(marks, id).lastModified());
            mark(id, false);
            if (why != null) add(id, why);
        }
        if (end > 0) p.edit().putString("ends", end + "," + p.getString("ends", "").replaceAll("^((?:[^,]*,){3}).*", "$1")).commit();
    }

    /** When the end that left() has just found happened. */
    private long end;

    /** An end of the dropdown's process at this time was counted here, for a pop-up that was open. App leaves it out: once is enough. After left(). */
    static boolean took(Context c, long at) { return ("," + of(c).p.getString("ends", "")).contains("," + at + ","); }

    /** How this process ended after that time, or null when no extra can be blamed for it: an update, a restart of the phone, "Force stop", no memory left. */
    private String ended(long since) {
        if (since < System.currentTimeMillis() - SystemClock.elapsedRealtime()) return null;
        String me = c.getPackageName() + (apart ? ":extra" : "");
        try {
            for (ApplicationExitInfo i : c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 0)) {       // the newest comes first
                if (!me.equals(i.getProcessName()) || i.getTimestamp() < since) continue;
                int r = i.getReason();
                boolean own = r == ApplicationExitInfo.REASON_CRASH || r == ApplicationExitInfo.REASON_CRASH_NATIVE || r == ApplicationExitInfo.REASON_ANR || r == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                        || r == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE || r == ApplicationExitInfo.REASON_EXIT_SELF || r == ApplicationExitInfo.REASON_UNKNOWN;
                if (own) end = i.getTimestamp();
                return own ? "ended by the phone, reason " + r + " " + i.getDescription() : null;
            }
        } catch (RuntimeException e) { /* then without a reason */ }
        return "the process ended while it was on the screen";
    }

    // ---- errors that nobody caught, for example while a window is drawn

    /** The extras' process: count it and end. The phone starts the service again by itself, and the windows are gone with the process. */
    static void end(Context c, Throwable e) {
        try {
            Log.e("CyberDrop", "extras stopped", e);
            note(c, e);
        } finally {
            Process.killProcess(Process.myPid());
            System.exit(10);
        }
    }

    /** The main thread hangs with a window on the screen. Any thread. */
    static void hung(Context c) {
        Thread t = new Thread(() -> {       // on a thread of its own: should that hang too, the end comes all the same
            Faults f = of(c);
            if (f.marked().isEmpty()) f.nameless("did not answer any more");
            for (String id : f.marked()) {
                f.add(id, "did not answer any more");
                f.mark(id, false);
            }
        });
        t.start();
        try {
            t.join(1500);
        } catch (InterruptedException e) { /* then without */ }
        Process.killProcess(Process.myPid());
    }

    /** Finds out whose error it was and counts it. True: it was one of the extras. Throws nothing. */
    static boolean note(Context c, Throwable e) {
        try {
            return of(c).blame(e);
        } catch (Throwable x) {
            Log.e("CyberDrop", "and could not note it", x);
            return false;
        }
    }

    private synchronized boolean blame(Throwable e) {
        String what = text(e), who = working.get();
        if (who == null) who = named(e);
        List<String> there = marked();
        if (who != null) add(who, what);
        else if (there.isEmpty()) nameless(what);
        else for (String id : there) add(id, what);         // the trace names none of them, so it counts for each that was on the screen
        for (String id : there) mark(id, false);            // it is counted, or it was not theirs
        return who != null || !there.isEmpty();
    }

    /** The extra whose class stands nearest to the error, or null. All classes of an extra start with its name, that is what makes this work. In the dropdown's process it can be any: their settings are here. */
    String named(Throwable e) {
        for (int deep = 0; e != null && deep < 8; e = e.getCause(), deep++) {
            for (StackTraceElement s : e.getStackTrace()) for (Extras.One o : Extras.ALL) if ((o.apart || !apart) && s.getClassName().startsWith("app.cyberdrop." + o.classes)) return o.id;
        }
        return null;
    }

    /** One line: what it was and where. In the dropdown's process without the message, which could repeat a piece of a notification. */
    static String text(Throwable e) {
        StringBuilder s = new StringBuilder(e.getClass().getSimpleName());
        if (App.extra && e.getMessage() != null) s.append(": ").append(e.getMessage(), 0, Math.min(160, e.getMessage().length()));
        int n = 0;
        for (StackTraceElement x : e.getStackTrace()) if (x.getClassName().startsWith("app.cyberdrop.") && n++ < 2) s.append(n == 1 ? " at " : " from ").append(x.getClassName().substring(14)).append(':').append(x.getLineNumber());
        return s.toString();
    }
}
