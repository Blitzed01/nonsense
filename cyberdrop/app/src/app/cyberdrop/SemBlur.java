package app.cyberdrop;

import android.content.Context;
import android.database.ContentObserver;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Samsung's own live blur behind a window (android.view.SemBlurInfo). Android's public one draws nothing on One UI up to 9.
 * Everything goes by name, so the app also runs where these calls are missing or have changed.
 */
final class SemBlur {
    /** Radius in screen pixels that One UI uses behind its own panel. */
    static final int PANEL = 250;

    /** Reasons why there is no live blur, see off(). */
    static final String REDUCED = "less transparency and blur is on", SAVER = "power saving", MISSING = "not on this phone", NOTHING = "looked at: nothing is drawn", THEMED = "a Galaxy theme", UNSEEN = "a Galaxy theme, not looked at yet", FROZE = "looked at: it stands still";

    private static Constructor<?> builder;
    private static Method radius, color, corner, gradient, adjust, build, set;
    private static int window;
    private static String missing;

    static {
        try {
            Class<?> info = Class.forName("android.view.SemBlurInfo"), b = Class.forName("android.view.SemBlurInfo$Builder");
            window = mode(info);
            builder = b.getConstructor(int.class);
            radius = find(b, "setRadius", int.class);
            color = find(b, "setBackgroundColor", int.class);
            corner = find(b, "setBackgroundCornerRadius", float.class);
            build = find(b, "build");
            set = find(View.class, "semSetBlurInfo", info);
            gradient = maybe(b, "setBlurGradient", float.class, float.class, float.class);
            adjust = maybe(b, "setBGColorAdjustment", float.class, float.class, float.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            missing = e.toString();
        }
    }

    private SemBlur() {}

    /** Live, taken from what lies below the window. Samsung's own library passes a plain 0. */
    private static int mode(Class<?> info) {
        try {
            return info.getField("BLUR_MODE_WINDOW").getInt(null);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    /** Samsung's libraries call the same things "hidden_..." on some versions. */
    private static Method find(Class<?> c, String name, Class<?>... args) throws NoSuchMethodException {
        try {
            return c.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            Method m = c.getDeclaredMethod("hidden_" + name, args);
            m.setAccessible(true);
            return m;
        }
    }

    private static Method maybe(Class<?> c, String name, Class<?>... args) {
        try {
            return find(c, name, args);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /** Null: everything was found. Else what is missing. */
    static String missing() { return missing; }
    static boolean hasGradient() { return gradient != null; }

    /**
     * Puts a live blur below everything the view's window draws, as large as the view. Call it only when something changed.
     * While the window can be seen, never go below 1: at 0 one developer saw the blur stay behind as a ghost.
     */
    static boolean put(View v, int r) { return put(v, r, Float.NaN, 0, 0, false); }

    /** The same in the shape of a card: round is the radius of its corners in pixels. */
    static boolean put(View v, int r, float round) {
        if (missing != null) return false;
        try {
            Object b = builder.newInstance(window);
            radius.invoke(b, r);
            color.invoke(b, 0);
            corner.invoke(b, round);
            set.invoke(v, build.invoke(b));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            missing = "refused: " + (e.getCause() != null ? e.getCause() : e);
            Trail.add("live blur " + missing);
            return false;
        }
    }

    /** zero, full: where the blur ends and up to where it is full, as shares of the view counted from the edge the angle names: 180 top, 0 bottom, 90 left, 270 right. */
    static boolean put(View v, int r, float zero, float full, float angle, boolean adjusted) {
        if (missing != null) return false;
        try {
            Object b = builder.newInstance(window);
            radius.invoke(b, r);
            color.invoke(b, 0);
            corner.invoke(b, 0f);
            if (!Float.isNaN(zero) && gradient != null) gradient.invoke(b, zero, full, angle);
            if (adjusted && adjust != null) adjust.invoke(b, .10f, .18f, .75f);
            set.invoke(v, build.invoke(b));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            missing = "refused: " + (e.getCause() != null ? e.getCause() : e);
            Trail.add("live blur " + missing);
            return false;
        }
    }

    /** After the window is gone or hidden, never while it can be seen. */
    static void none(View v) {
        if (set == null) return;                // a call that has failed since does not mean that there is no blur from before
        try {
            set.invoke(v, (Object) null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Trail.add("live blur off: " + e);
        }
    }

    // ---- when the phone draws no blur although the calls work

    private static final String THEME = "current_sec_active_themepackage";

    /** Why there is no live blur right now, or null. Checked when the panel is built and when one of these settings changes. */
    static String off(Context c) {
        if (reduced(c)) return REDUCED;             // first: then the owner wants no soft picture either
        if (missing != null) return MISSING;
        int found = Proof.known(c);
        if (found == Proof.FROZEN) return Findings.trip(c) ? null : FROZE;         // the check has just sent the owner to look at it himself
        if (found == Proof.SHARP) return saving(c) ? SAVER : theme(c).isEmpty() ? NOTHING : THEMED;
        // not looked at yet. Where pictures cannot tell, a theme counts like power saving: better a soft picture than sharp text behind the cards
        return found == Proof.SOFT ? null : saving(c) ? SAVER : Prefs.blind(c) && !theme(c).isEmpty() ? UNSEEN : null;
    }

    static boolean saving(Context c) { return c.getSystemService(PowerManager.class).isPowerSaveMode(); }

    /** The Galaxy theme in use, "" for none. Samsung's own menus drop their blur with one; whether the phone does so too is looked at. */
    static String theme(Context c) { return read(c, THEME); }

    /** The same for the report: whether, but not which. */
    static String themed(Context c) {
        try {
            String s = Settings.System.getString(c.getContentResolver(), THEME);
            return s == null || s.isEmpty() ? "none" : "YES";
        } catch (RuntimeException e) {
            return "cannot be read";
        }
    }

    private static String read(Context c, String key) {
        try {
            String s = Settings.System.getString(c.getContentResolver(), key);
            return s == null ? "" : s;
        } catch (RuntimeException e) {          // newer versions may keep such keys from apps
            return "";
        }
    }

    private static String reduceKey;

    /** The setting's key is only known to the phone; Samsung's libraries ask for it the same way. */
    static String reduceKey() {
        if (reduceKey != null) return reduceKey;
        String k = null;
        try {
            Method m = Settings.System.class.getDeclaredMethod("hidden_SEM_ACCESSIBILITY_REDUCE_TRANSPARENCY");
            m.setAccessible(true);
            k = (String) m.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            try {
                k = (String) Settings.System.class.getField("SEM_ACCESSIBILITY_REDUCE_TRANSPARENCY").get(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError f) {
                // not known on this version: looking at the screen (Proof) still finds out
            }
        }
        return reduceKey = k == null || k.equals("not_supported") ? "" : k;
    }

    private static boolean reduced(Context c) { return !reduceKey().isEmpty() && read(c, reduceKey()).equals("1"); }

    static void watch(Context c, ContentObserver o) {
        try {
            c.getContentResolver().registerContentObserver(Settings.System.getUriFor(THEME), false, o);
            if (!reduceKey().isEmpty()) c.getContentResolver().registerContentObserver(Settings.System.getUriFor(reduceKey()), false, o);
        } catch (RuntimeException e) {
            Trail.add("blur settings: " + e);           // then the next opening of the app or a restart finds out
        }
    }

    /** The names of all calls the phone's blur builder really has, for the check's report. */
    static String calls() {
        try {
            java.util.TreeSet<String> all = new java.util.TreeSet<>();
            for (Method m : Class.forName("android.view.SemBlurInfo$Builder").getDeclaredMethods()) if (!m.isSynthetic()) all.add(m.getName() + (m.getParameterCount() == 0 ? "" : "/" + m.getParameterCount()));
            return String.join(" ", all);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return "none";
        }
    }

    /** How strong the blur is while the finger pulls: One UI and Android both are done long before the panel is. */
    static float curve(float open) { return curve(open, .6f); }

    /** arrive: how far open the panel is when all of it is there. */
    static float curve(float open, float arrive) {
        float x = U.clamp01(open / arrive), y = 1 - x;
        return 1 - .5f * (1 - (float) Math.cos(Math.PI * y * y));
    }
}
