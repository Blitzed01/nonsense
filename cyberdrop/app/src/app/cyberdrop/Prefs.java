package app.cyberdrop;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** What the owner chose. */
final class Prefs {
    static final String ON = "on", SIZE = "size", DIM = "dim", DIMMED = "dimmed", WHOLE = "whole", REPLACE = "replace", TILES = "tiles", GLASS = "glass", BROKE = "broke", SOFT = "soft", POUR = "pour", MOVES = "moves", PANE = "pane", SKIPS = "skips", BLIND = "blind";
    static final int SIZE_MIN = 75, SIZE_MAX = 115;
    private static final int DARK = 62;

    private Prefs() {}

    static SharedPreferences of(Context c) { return c.getSharedPreferences("options", Context.MODE_PRIVATE); }

    /** The app is switched on. Off means: the phone's own dropdown, as if this app were not there. */
    static boolean on(Context c) { return of(c).getBoolean(ON, true); }
    /** Percent of the 8T's own proportions. */
    static int size(Context c) { return Math.max(SIZE_MIN, Math.min(SIZE_MAX, of(c).getInt(SIZE, 100))); }
    /** How dark the screen behind the panel gets, in percent. 62 is what the 8T uses; behind glass it is a little less, until the owner moves the slider. */
    static int dim(Context c, boolean glass) {
        int d = Math.max(0, Math.min(100, of(c).getInt(DIM, DARK)));
        return glass && d == DARK && !of(c).getBoolean(DIMMED, false) ? Glass.DIM : d;
    }
    /** One long swipe opens the whole grid. */
    static boolean whole(Context c) { return of(c).getBoolean(WHOLE, false); }
    /** Also take the place of the phone's own dropdown when that opens another way. */
    static boolean replace(Context c) { return of(c).getBoolean(REPLACE, true); }

    /** 0 the best this phone can do, else Glass.FLAT + 1, Glass.LIVE + 1, Glass.PICTURE + 1 or Glass.CARDS + 1. */
    static int glass(Context c) { return of(c).getInt(GLASS, 0); }
    /** Off: the solid cards of version 1.0, and nothing of the glass runs. */
    static boolean glassy(Context c) { return glass(c) != Glass.FLAT + 1; }
    /** Not the owner switched the glass off but the app itself, after an error (App.flat). */
    static boolean broke(Context c) { return of(c).getBoolean(BROKE, false) && !glassy(c); }
    /** Radius of the live blur in pixels of a screen 1440 wide. */
    static int soft(Context c) { return Math.max(0, Math.min(400, of(c).getInt(SOFT, Glass.BLUR))); }
    /** The live blur comes down with the finger instead of growing everywhere at once. */
    static boolean pour(Context c) { return of(c).getBoolean(POUR, false); }
    /** A picture that stands for the background follows a moving one, slowly. */
    static boolean moves(Context c) { return of(c).getBoolean(MOVES, true); }
    /** The live blur in a window of its own, for phones where it is not drawn in the panel's. Found out by the glass check. */
    static boolean pane(Context c) { return of(c).getBoolean(PANE, false); }
    /** The phone really leaves our own window out of its pictures. Until the glass check has seen it, none is taken while the panel is there. */
    static boolean skips(Context c) { return of(c).getBoolean(SKIPS, false); }
    /** The owner sees the live blur, but the service's pictures do not show it: then they say nothing about it, not even after an update. Found out by the glass check. */
    static boolean blind(Context c) { return of(c).getBoolean(BLIND, false); }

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
