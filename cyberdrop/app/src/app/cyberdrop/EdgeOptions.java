package app.cyberdrop;

import android.content.Context;
import android.widget.LinearLayout;
import java.util.Set;

/** The edge light on the settings page, and its part of the rule for which messages it lights up (see Extras.lights). */
final class EdgeOptions extends Extras.One {
    static final String GAP = "edge_gap", WITHOUT = "edge_without", STRENGTH = "edge_strength", TIME = "edge_time", LOCK = "edge_lock", DARK = "edge_dark", SHOW = "edge_show";
    /** The least strength, %: with less there would be nothing to see. */
    static final int WEAK = 30;

    EdgeOptions() { super("edge", "Edge", R.string.edge_name, R.string.edge_text, true, true); }

    @Override Surface make() { return new EdgeLight(); }

    @Override void options(ExtrasPage page, LinearLayout into) {
        page.bar(into, R.string.edge_strength, WEAK, 100, STRENGTH, 100);
        page.choice(into, R.string.edge_time, TIME, 1, R.string.edge_short, R.string.edge_normal, R.string.edge_long);
        page.toggle(into, R.string.edge_lock, 0, LOCK, true);
        page.toggle(into, R.string.edge_dark, R.string.edge_dark_more, DARK, false);
        page.bar(into, R.string.edge_gap, 2, 60, GAP, 5);
        page.apps(into, R.string.edge_without, R.string.apps_tap, WITHOUT);
        page.button(into, R.string.edge_show, false, () -> {
            if (Extras.alive()) Prefs.put(page, SHOW, (Prefs.of(page).getInt(SHOW, 0) + 1) % 1000); else page.say(page.getString(R.string.edge_soon));
        });
        page.know(into, id, R.string.edge_dark_know);
    }

    /** Milliseconds that have to pass before the next one. */
    static long gap(Context c) { return 1000L * Prefs.of(c).getInt(GAP, 5); }
    /** Apps whose messages do not light it up. */
    static Set<String> without(Context c) { return Extras.apps(c, WITHOUT); }
}
