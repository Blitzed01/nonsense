package app.cyberdrop;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** What the owner chose. */
final class Prefs {
    static final String ON = "on", SIZE = "size", DIM = "dim", DIMMED = "dimmed", WHOLE = "whole", REPLACE = "replace", TILES = "tiles", GLASS = "glass", BROKE = "broke", GROUND = "ground", POUR = "pour", PANE = "pane", SKIPS = "skips", BLIND = "blind";
    static final int SIZE_MIN = 75, SIZE_MAX = 115;
    private static final int DARK = 62;

    private Prefs() {}

    /** The extras' process reads what it was told, never the file: two processes must not open the same one. */
    static SharedPreferences of(Context c) { return App.extra ? Told.here(c) : c.getSharedPreferences("options", Context.MODE_PRIVATE); }

    /** The app is switched on. Off means: the phone's own dropdown, as if this app were not there. */
    static boolean on(Context c) { return of(c).getBoolean(ON, true); }
    /** Percent of the 8T's own proportions. */
    static int size(Context c) { return Math.max(SIZE_MIN, Math.min(SIZE_MAX, of(c).getInt(SIZE, 100))); }
    /** How dark versions 1.0 and 1.1 made the screen behind the panel, in percent: what a phone without a stored look starts with. 62 is what the 8T uses; behind glass it was a little less, until the owner moved the slider. */
    static int dim(Context c, boolean glass) {
        int d = Math.max(0, Math.min(100, of(c).getInt(DIM, DARK)));
        return glass && d == DARK && !of(c).getBoolean(DIMMED, false) ? Glass.DIM : d;
    }
    /** The same without glass, as version 1.0 has stored it. */
    static int dim(Context c) { return dim(c, false); }
    /** One long swipe opens the whole grid. */
    static boolean whole(Context c) { return of(c).getBoolean(WHOLE, false); }
    /** Also take the place of the phone's own dropdown when that opens another way. */
    static boolean replace(Context c) { return of(c).getBoolean(REPLACE, true); }

    /** How the glass has to be made whatever else speaks for or against it: Glass.LIVE + 1, Glass.PICTURE + 1 or Glass.CARDS + 1; 0: the best this phone can do. Whether there is any says the look. */
    static int glass(Context c) {
        int g = of(c).getInt(GLASS, 0);
        return g == OFF ? 0 : g;
    }
    /** What version 1.1 has stored there when its switch "Glass" was off. Only Looks asks, as long as no look is stored. */
    static final int OFF = Glass.FLAT + 1;
    /** The look in use has glass. Without it the cards are solid, and nothing of the glass runs. */
    static boolean glassy(Context c) { return Extras.look(c).glassy; }
    /** Not the owner took the glass away but the app itself, after an error (App.flat). */
    static boolean broke(Context c) { return of(c).getBoolean(BROKE, false) && !glassy(c); }
    /** What lies behind the glass: 2 the phone's live blur, 1 a picture that follows, 0 one that stands still. Where there is no live blur, 2 is like 1. */
    static int ground(Context c) { return Math.max(0, Math.min(2, of(c).getInt(GROUND, 2))); }
    static void ground(Context c, int v) {
        put(c, GROUND, v);
        if (DropService.running != null) DropService.running.decide();
    }
    /** The live blur comes down with the finger instead of growing everywhere at once. No page has a switch for it. */
    static boolean pour(Context c) { return of(c).getBoolean(POUR, false); }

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
