package app.cyberdrop;

import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** The last things that happened, for the report the owner can copy. Never holds what a notification says. */
final class Trail {
    private static final int MOST = 160;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();

    private Trail() {}

    static void add(String s) {
        Log.i("CyberDrop", s);
        String t = new SimpleDateFormat("HH:mm:ss.SSS ", Locale.ROOT).format(new Date()) + s;
        synchronized (lines) {
            if (lines.size() >= MOST) lines.removeFirst();
            lines.addLast(t);
        }
    }

    private static final Map<String, String> states = new HashMap<>();

    /** How something is, not something that happened: written only when it has changed. */
    static void state(String what, String s) {
        synchronized (lines) { if (s.equals(states.put(what, s))) return; }
        add(what + ": " + s);
    }

    static String text() { synchronized (lines) { return String.join("\n", lines); } }
}
