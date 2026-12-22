package app.cyberdrop;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** What the owner chose. */
final class Prefs {
    static final String ON = "on", SIZE = "size", DIM = "dim", WHOLE = "whole", REPLACE = "replace", TILES = "tiles";
    static final int SIZE_MIN = 75, SIZE_MAX = 115;

    private Prefs() {}

    static SharedPreferences of(Context c) { return c.getSharedPreferences("options", Context.MODE_PRIVATE); }

    /** The app is switched on. Off means: the phone's own dropdown, as if this app were not there. */
    static boolean on(Context c) { return of(c).getBoolean(ON, true); }
    /** Percent of the 8T's own proportions. */
    static int size(Context c) { return Math.max(SIZE_MIN, Math.min(SIZE_MAX, of(c).getInt(SIZE, 100))); }
    /** How dark the screen behind the panel gets, in percent. 62 is what the 8T uses. */
    static int dim(Context c) { return Math.max(0, Math.min(100, of(c).getInt(DIM, 62))); }
    /** One long swipe opens the whole grid. */
    static boolean whole(Context c) { return of(c).getBoolean(WHOLE, false); }
    /** Also take the place of the phone's own dropdown when that opens another way. */
    static boolean replace(Context c) { return of(c).getBoolean(REPLACE, true); }

    static void put(Context c, String key, boolean v) { of(c).edit().putBoolean(key, v).apply(); }
    static void put(Context c, String key, int v) { of(c).edit().putInt(key, v).apply(); }

    /** Ids of the chosen tiles in order, or null for the standard set. */
    static List<String> tiles(Context c) {
        String s = of(c).getString(TILES, null);
        return s == null ? null : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    static void tiles(Context c, List<String> ids) {
        SharedPreferences.Editor e = of(c).edit();
        if (ids == null) e.remove(TILES);
        else e.putString(TILES, String.join(",", ids));
        e.apply();
    }
}
