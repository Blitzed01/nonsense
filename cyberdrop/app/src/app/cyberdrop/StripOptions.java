package app.cyberdrop;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.widget.LinearLayout;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** The strip on the settings page, what is known about the ways of making it, and the right it borrows. */
final class StripOptions extends Extras.One {
    /** Apps it stands over; it ends sooner below the clock. */
    static final String APPS = "strip_apps", TITLE = "strip_title";
    /** What the glass check has found out, see way() and not(). */
    static final String WAY = "strip_way", NOT = "strip_not", SILENT = "strip_silent";
    /** Counts until the owner has chosen. Not on this phone: then it is nowhere. */
    static final String FIRST = "com.instagram.android";
    /** The three ways, numbered as in the glass check: hung onto the app's window, a window with Android 17's new right, a plain window. */
    static final int HUNG = 1, RIGHT = 2, PLAIN = 3;

    StripOptions() { super("strip", "Strip", R.string.strip_name, R.string.strip_text, true, true); }

    @Override Surface make() { return new Strip(); }
    /** Whoever has run the glass check is not sent there again. */
    @Override int text(Context c) { return way.applyAsInt(c) < 0 ? text : R.string.strip_text_known; }

    @Override void options(ExtrasPage page, LinearLayout into) {
        page.apps(into, R.string.strip_apps, R.string.strip_apps_more, APPS, FIRST);
        page.toggle(into, R.string.strip_title, R.string.strip_title_more, TITLE, false);
        Skin s = Extras.look(page);
        into.addView(Ui.text(page, page.getString(R.string.strip_look, s.get(Skin.STRIP), s.get(Skin.FADE)), 16, 0xFFFFFFFF, false), Ui.wide(page, 8));
        page.button(into, R.string.strip_look_open, false, () -> page.go(new Intent(page, LookActivity.class).putExtra(LookActivity.STRIP, true)));
        page.know(into, id, needs(page) ? new int[] {R.string.strip_facts, R.string.strip_power, R.string.strip_right} : new int[] {R.string.strip_facts, R.string.strip_power});
    }

    // ---- what the glass check knows; tests put their own in its place

    /** The first way that looked right to the owner; 0: none of the three did; -1: nobody knows. */
    static ToIntFunction<Context> way = StripOptions::found;
    /** Ways the owner has seen and said no to, one bit each (1 << HUNG ...). */
    static ToIntFunction<Context> not = StripOptions::refused;

    private static int found(Context c) {
        int w = Findings.strip(c);
        return w < 0 && refused(c) == (1 << HUNG | 1 << RIGHT | 1 << PLAIN) ? 0 : w;            // he said no to all of them, and another theme since does not change that
    }

    private static int refused(Context c) {
        int all = 0;
        for (int i = HUNG; i <= PLAIN; i++) if ("no".equals(Findings.get(c, "line" + i)) || "no".equals(Findings.get(c, "clock" + i))) all |= 1 << i;
        return all;
    }

    @Override void more(Context c, Map<String, Object> into) {
        into.put(WAY, way.applyAsInt(c));
        into.put(NOT, not.applyAsInt(c));
        into.put(SILENT, Findings.silent(c));
    }

    // ---- the right

    /** Only the two ways with a window of its own need it. */
    static boolean needs(Context c) {
        int w = way.applyAsInt(c);
        return w != HUNG && w != 0;
    }

    @Override String waits(Context c) {
        int w = way.applyAsInt(c);
        boolean hangs = w == HUNG || w == 0 || w < 0 && (not.applyAsInt(c) & 1 << HUNG) == 0;
        if (hangs || Settings.canDrawOverlays(c)) return null;
        return Prefs.of(c).getBoolean(StripRight.NO[0], false) ? c.getString(R.string.strip_away) : Shell.ready() ? null : c.getString(R.string.x_shizuku);
    }

    @Override String remains(Context c) {
        if (!StripRight.lent(c)) return null;
        if (!Settings.canDrawOverlays(c)) turned(c, false);         // the owner has taken it away himself, as the page tells him: then nothing is borrowed any more
        return c.getString(R.string.strip_remains);
    }
    @Override void turned(Context c, boolean on) { Shell.later(() -> StripRight.fit(c)); }
    @Override void helper(Context c) { StripRight.fit(c); }
    /** What stays behind "Undo everything" says for all rights together. */
    @Override void undo(Context c, List<String> left) { StripRight.fit(c); }
}
