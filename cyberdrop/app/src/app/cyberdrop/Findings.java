package app.cyberdrop;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the glass check has found out: numbers and answers, kept until it is started again, what the app makes of them, and the report.
 * Numbers and answers only: no picture and nothing that was read on the screen ever gets in here.
 */
final class Findings {
    /** Where the check is: 1..6, and since when. Kept, so that it goes on after the way to the home screen even if this process ended meanwhile. */
    private static final String STEP = "step", AT = "at", BEGAN = "began", OPEN = "open", TRIP = "trip", LENT = "lent", HAD = "had", COUNTS = "counts", BUILD = "build";
    /** In the note about the first strip: the phone never said whether it hangs there. */
    static final String SILENT = "the phone's answer did not come";
    private static final long LONG = 30 * 60000L, WAY = 10 * 60000L;
    private static final int MOST = 5900;

    /** The strip over the status bar: hung onto the app's window, a window with Android 17's new right, a plain window. */
    static final int HUNG = 1, RIGHT = 2, PLAIN = 3;

    private Findings() {}

    static SharedPreferences of(Context c) { return c.getSharedPreferences("check", Context.MODE_PRIVATE); }

    // ---- how far it is

    static void begin(Context c) {
        boolean lent = lent(c), counts = counts(c);
        String had = had(c);
        SharedPreferences.Editor e = of(c).edit().clear().putInt(STEP, 1).putLong(AT, System.currentTimeMillis()).putLong(BEGAN, System.currentTimeMillis()).putBoolean(OPEN, true).putBoolean(LENT, lent).putBoolean(COUNTS, counts).putString(BUILD, Build.FINGERPRINT);
        if (lent && had != null) e.putString(HAD, had);
        e.commit();
    }

    /** Seconds since it was started. */
    static long seconds(Context c) { return Math.max(0, System.currentTimeMillis() - of(c).getLong(BEGAN, System.currentTimeMillis())) / 1000; }

    static void step(Context c, int n) { of(c).edit().putInt(STEP, n).putLong(AT, System.currentTimeMillis()).putBoolean(OPEN, true).commit(); }

    /** The step to go on with, 0: from the start. */
    static int step(Context c) {
        SharedPreferences p = of(c);
        return p.getBoolean(OPEN, false) && Math.abs(System.currentTimeMillis() - p.getLong(AT, 0)) < LONG ? p.getInt(STEP, 0) : 0;
    }

    /** Closed by the owner. What was found out stays, but the next time begins at the start. */
    static void leave(Context c) { of(c).edit().putBoolean(OPEN, false).remove(TRIP).commit(); }

    /** The owner is on the way to the home screen to look at the dropdown: it is glass then even if that is switched off, and opening the app leads back to the check. */
    static void trip(Context c, boolean on) {
        SharedPreferences.Editor e = of(c).edit();
        if (on) e.putLong(TRIP, System.currentTimeMillis());
        else e.remove(TRIP);
        e.commit();
    }

    /** The extras' process never opens the check's file: two processes must not have the same one open. */
    static boolean trip(Context c) { return !App.extra && of(c).contains(TRIP) && Math.abs(System.currentTimeMillis() - of(c).getLong(TRIP, 0)) < WAY; }

    /** The check got itself the right for windows over other apps, only for the strip, and has yet to give it back. */
    static boolean lent(Context c) { return of(c).getBoolean(LENT, false); }
    static void lent(Context c, boolean on) {
        SharedPreferences.Editor e = of(c).edit().putBoolean(LENT, on);
        if (!on) e.remove(HAD);
        else if (!lent(c)) e.putString(HAD, "");
        e.commit();
    }

    /** What both rights were before that, in the words of the phone's shell: the old one, the new one. "": nothing was changed yet; null: version 1.1 did not write it down. */
    static String had(Context c) { return of(c).getString(HAD, null); }
    static void had(Context c, String words) { of(c).edit().putString(HAD, words).commit(); }

    /** The check made the phone count how it puts its pictures together, and has yet to end that. */
    static boolean counts(Context c) { return of(c).getBoolean(COUNTS, false); }
    static void counts(Context c, boolean on) { of(c).edit().putBoolean(COUNTS, on).commit(); }

    // ---- numbers and answers

    static void put(Context c, String key, String v) { of(c).edit().putString(key, v).commit(); }
    static String get(Context c, String key) { return of(c).getString(key, null); }
    private static String get(Context c, String key, String or) { return of(c).getString(key, or); }

    // ---- reading pictures; all rectangles in the picture's own pixels

    /** Mean difference of the same place in two pictures, 0..255. */
    static float moved(Bitmap a, Bitmap b, Rect r) {
        int w = r.width(), h = r.height();
        if (w < 1 || h < 1) return 0;
        int[] p = new int[w * h], q = new int[w * h];
        a.getPixels(p, 0, w, r.left, r.top, w, h);
        b.getPixels(q, 0, w, r.left, r.top, w, h);
        long sum = 0;
        for (int i = 0; i < p.length; i++) for (int s = 0; s < 24; s += 8) sum += Math.abs((p[i] >> s & 255) - (q[i] >> s & 255));
        return sum / 3f / p.length;
    }

    /**
     * How soft stripes were made (sigma, in pixels of the screen), from the share of their detail that is left; pitch: from one stripe to the next.
     * A blur leaves of stripes only their lowest wave, .69 of the detail of hard ones, and that gets weaker with the square of sigma.
     */
    static float sigma(float left, float pitch) { return left >= .69f ? 0 : (float) (pitch / (2 * Math.PI) * Math.sqrt(-2 * Math.log(Math.max(.004f, left) / .69f))); }

    // ---- what the app makes of it

    /** The live blur works in the panel's own window; only in a window below it; not at all; or nobody knows. And from weigh(): first ask the owner about box 2, or box 3. */
    static final int OWN = 2, BELOW = 1, NONE = -1, OPEN_QUESTION = 0, ASK_2 = 12, ASK_3 = 13;

    /**
     * What one side alone says. found: what the measuring says about boxes 1 to 8 (Proof.SOFT, SHARP, UNKNOWN), null when nothing was measured. tapped: the numbers
     * of the boxes that blur something for the owner, "" for none, null when he was not asked.
     */
    static int blur(int[] found, String tapped) {
        if (tapped != null) return tapped.contains("3") || tapped.contains("7") ? OWN : tapped.contains("1") || tapped.contains("2") || tapped.contains("8") ? BELOW : NONE;
        if (found == null) return OPEN_QUESTION;
        return found[2] == Proof.SOFT ? OWN : found[1] == Proof.SOFT ? BELOW : found[1] == Proof.SHARP && found[2] == Proof.SHARP ? NONE : OPEN_QUESTION;
    }

    /** What the measuring said, kept for the owner's turn; plain: box 2, which has nothing but the blur, was soft. */
    static void measured(Context c, int blur, boolean plain) { of(c).edit().putInt("measured", blur).putBoolean("plain", plain).commit(); }
    static int measured(Context c) { return of(c).getInt("measured", OPEN_QUESTION); }
    static boolean plain(Context c) { return of(c).getBoolean("plain", false); }

    /**
     * What both sides together say. seen and plain: see measured(). two, three: "yes" or "no" when the owner was asked about just that one box, else null.
     * A card looks half like frosted glass even without any blur, and pictures need not show a blur that is there. So neither side is believed against the other:
     * where only one of them sees a blur, one straight question decides, two at most. Where both do, but not in the same place, a window of its own is right in either case.
     */
    static int weigh(int seen, boolean plain, String tapped, String two, String three) {
        int eyes = blur(null, tapped);
        boolean bare = tapped.contains("1") || tapped.contains("2") || tapped.contains("8"), odd = tapped.contains("4") || tapped.contains("5");    // no Samsung is known to blur these two
        if (seen == eyes) return eyes;
        if (seen > 0) {
            if (eyes > 0 && plain) return BELOW;
            String said = plain ? two : three;
            if (said == null) return plain ? ASK_2 : ASK_3;
            if (said.equals("yes") || odd) return seen;             // who calls those soft and these not has mixed something up: then what was measured stays
            if (plain || !bare) return NONE;
        } else if (eyes == OWN) {
            if (three == null) return ASK_3;
            if (three.equals("yes")) return OWN;
        }
        if (!bare && !(eyes == NONE && odd)) return NONE;
        if (seen == OPEN_QUESTION && bare && !odd) return BELOW;    // nothing is in those three but the blur, and nothing speaks against it
        return two == null ? ASK_2 : two.equals("yes") ? BELOW : NONE;
    }

    static int weigh(Context c) { return weigh(measured(c), plain(c), get(c, "tapped", ""), get(c, "two"), get(c, "three")); }

    /** Things moved behind the boxes, but not in the blur. Holds until the owner sees with his own eyes that they do. */
    static boolean frozen(Context c) { return "yes".equals(get(c, "frozen")); }

    /** The dropdown goes by it from now on. */
    static void use(Context c, int blur) {
        if (blur == OPEN_QUESTION || SemBlur.REDUCED.equals(SemBlur.off(c))) return;       // set to less transparency nothing can be found out about the blur
        boolean usual = !SemBlur.saving(c) && SemBlur.theme(c).isEmpty();
        // without a blur both stay as they are: power saving or a theme takes it away for a while, later it still needs that window
        if (blur != NONE) Prefs.put(c, Prefs.PANE, blur == BELOW);
        if (blur != NONE ? measured(c) != OPEN_QUESTION : usual) Prefs.put(c, Prefs.BLIND, blur != NONE && measured(c) == NONE);
        Proof.note(c, blur == NONE ? Proof.SHARP : frozen(c) ? Proof.FROZEN : Proof.SOFT);
        Trail.add("glass check: live blur " + (blur == OWN ? "in the panel's window" : blur == BELOW ? "in a window of its own" : "not usable") + (blur != NONE && frozen(c) ? ", but it stands still" : ""));
    }

    /**
     * The first way of making the strip that looked right to the owner. 0: he saw all three, or the phone refused them, and none was right. -1: nobody knows, because
     * one of them was not there to be looked at, or because the phone draws no live blur that it could be made of.
     */
    static int strip(Context c) {
        boolean all = Proof.known(c) == Proof.SOFT || Proof.known(c) == Proof.FROZEN;
        for (int i = HUNG; i <= PLAIN; i++) {
            String line = get(c, "line" + i, ""), clock = get(c, "clock" + i, "");
            if (line.equals("yes") && clock.equals("yes")) return i;
            all &= line.equals("no") || clock.equals("no") || get(c, "strip" + i, "").startsWith("failed");
        }
        return all ? 0 : -1;
    }

    /**
     * The phone says nothing about whether the strip hangs on the app; so the check has seen it, on this very system. Version 1.1 did not write down on which one that was.
     * But the check has also found out whether the blur is drawn, and that is known for this system only.
     */
    static boolean silent(Context c) {
        String on = get(c, BUILD);
        if (!get(c, "strip1", "").contains(SILENT) || on == null && Proof.known(c) == Proof.UNKNOWN) return false;
        if (on == null) put(c, BUILD, on = Build.FINGERPRINT);
        return on.equals(Build.FINGERPRINT);
    }

    /** What "appops get" says about one right, in a word. */
    static String right(String out, String name) {
        Matcher m = Pattern.compile("(?m)^(?:Uid mode: )?" + name + ": (\\w+)").matcher(out);
        return m.find() ? m.group(1) : out.contains("Unknown operation string: " + name) ? "not known to this phone" : out.contains("No operations") ? "not set" : "no answer";
    }

    // ---- the report

    /** Frame times as the phone counted them, in one short line. */
    static String frames(String out) {
        StringBuilder s = new StringBuilder();
        String[][] all = {{"Total frames rendered: (\\d+)", "%s frames"}, {"Janky frames: \\d+ \\(([\\d.]+)%\\)", ", late %s %%"}, {"50th percentile: (\\d+)ms", ", ms 50/90/95/99: %s"}, {"90th percentile: (\\d+)ms", "/%s"}, {"95th percentile: (\\d+)ms", "/%s"},
                {"99th percentile: (\\d+)ms", "/%s"}, {"totalFrames\\s*=\\s*(\\d+)", "; compositor %s frames"}, {"missedFrames\\s*=\\s*(\\d+)", ", missed %s"}, {"clientCompositionFrames\\s*=\\s*(\\d+)", ", on the graphics chip %s"},
                {"averageFrameDuration\\s*=\\s*([\\d.]+)", ", ms per frame %s"}, {"averageRenderEngineTiming\\s*=\\s*([\\d.]+)", ", of that drawing %s"}};
        for (String[] a : all) {
            Matcher m = Pattern.compile(a[0]).matcher(out);
            if (m.find()) s.append(String.format(Locale.ROOT, a[1], m.group(1)));
        }
        return s.length() == 0 ? "no numbers" : s.toString();
    }

    private static final Pattern NAME = Pattern.compile("(?<![\\w.])(?!app\\.cyberdrop|android\\.|java\\.|com\\.android\\.|com\\.samsung\\.android\\.)[a-z][a-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*){2,}");

    /** Our own log names no apps; an answer of the phone might. */
    static String clean(String s) { return NAME.matcher(s).replaceAll("(app)"); }

    /** The last error in one line: what and where, not the words that came with it; they might hold something of the owner's. */
    static String fault(String last) {
        String[] l = last.split("\n");
        if (l.length < 2) return last.substring(0, Math.min(200, last.length()));
        Matcher m = Pattern.compile("at app\\.cyberdrop\\.([^\\s(]+)\\(([^)]*)\\)").matcher(last);
        return l[1].split(":")[0].trim() + (m.find() ? " in " + m.group(1) + ", " + m.group(2) : "") + (l[0].contains("glass switched off") ? ", glass switched off" : l[0].contains("look put aside") ? ", look put aside" : "");
    }

    static final String[] ROUTE = {"solid", "live blur", "still picture", "still picture in the cards"};

    /** The answer to a straight question about one box. */
    private static String straight(Context c, int box) {
        String s = get(c, box == 2 ? "two" : "three");
        return s == null ? "" : ", box " + box + " alone: " + (s.equals("yes") ? "blurred" : "not blurred");
    }

    /** facts: the state of the phone and the app, a line each; way: what the dropdown is made of now; log: the app's own record. */
    static String report(Context c, String facts, String way, String log) {
        StringBuilder s = new StringBuilder("Cyber Dropdown, glass check\n").append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append(" (").append(Build.VERSION.SDK_INT).append("), ").append(Build.DISPLAY).append('\n').append(facts.trim())
                .append("\n\nMEASURED\n");
        String[] boxes = {"live 90", "live 250", "live 102 below a card", "Android's blur 100", "surface blur 100", "still picture, bent edge", "live 102, bent edge", "live 250 from the top"};
        s.append("boxes: detail left %, light %, moves (the bare page moves ").append(get(c, "bare", "-")).append(")\n");
        for (int i = 1; i <= boxes.length; i++) s.append(i).append(' ').append(boxes[i - 1]).append(": ").append(get(c, "box" + i, "-")).append('\n');
        String[][] lines = {{"strength", "strength"}, {"fade", "window faded to half"}, {"hideA", "hide A (1, hidden, off)"}, {"hideB", "hide B (hidden at full strength)"}, {"hideC", "hide C (0, hidden)"}, {"skips", "own window left out of pictures"},
                {"shots", "ms for a picture, least/middle/most"}, {"frames", "frames, boxes growing"}, {"tripFrames", "frames, home screen"}, {"caching", "phone keeps ready layers (enable_layer_caching)"}, {"strip1", "strip 1 hung onto the app"}, {"strip2", "strip 2 own window, new right"}, {"strip3", "strip 3 plain window (80 %)"}, {"note", "not measured"}};
        for (String[] l : lines) if (get(c, l[0]) != null) s.append(l[1]).append(": ").append(get(c, l[0])).append('\n');
        s.append("\nANSWERS\n");
        String tapped = get(c, "tapped");
        s.append("boxes that blur the stripes: ").append(tapped == null ? "skipped" : tapped.isEmpty() ? "none" : tapped).append(straight(c, 2)).append(straight(c, 3)).append(Prefs.blind(c) ? "; the service's pictures do NOT show the blur" : "").append('\n');
        for (int i = HUNG; i <= PLAIN; i++) s.append("strip ").append(i).append(": line gone ").append(get(c, "line" + i, "-")).append(", clock sharp ").append(get(c, "clock" + i, "-")).append('\n');
        String trip = get(c, "tripWay");
        s.append("home screen").append(trip == null ? "" : " with " + ROUTE[Integer.parseInt(trip)]).append(": background ").append(get(c, "background", "skipped")).append("; seen ").append(get(c, "seen", "skipped")).append("; dropdown opened ").append(get(c, "pulls", "-")).append(" times\n");
        s.append("\nNOW\n").append(way).append("\n\nLOG\n");
        String head = clean(s.toString());
        if (head.length() > MOST - 400) head = head.substring(0, MOST - 400) + "\nLOG\n";
        // as many of the last lines as fit
        String[] all = clean(log).split("\n");
        int from = all.length, room = MOST - head.length();
        while (from > 0 && room - Math.min(300, all[from - 1].length()) - 1 >= 0) room -= Math.min(300, all[--from].length()) + 1;
        StringBuilder tail = new StringBuilder();
        for (int i = from; i < all.length; i++) tail.append(all[i], 0, Math.min(300, all[i].length())).append('\n');
        return (head + tail).trim();
    }
}
