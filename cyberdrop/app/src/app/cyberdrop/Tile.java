package app.cyberdrop;

import android.content.Context;

/** One switch in the grid. The view shows what is in these fields; they are only touched on the main thread. */
abstract class Tile {
    /** Not available here, off, on. */
    static final int NONE = 0, OFF = 1, ON = 2;

    /** What the phone says. Filled on the worker thread, taken over on the main thread. */
    static final class Now {
        /** 1 on, 0 off, or the step of a tile that has more than two. -1: there is nothing to switch. */
        int value = -1;
        int icon, state = OFF;
        CharSequence label;
    }

    final String id;
    final int name, plain;
    int icon, state = OFF, value = -1;
    /** Shown instead of the name, for example the Wi-Fi network. */
    CharSequence label;
    /** A switch was pressed and the phone has not confirmed it yet. */
    boolean busy;
    /** What the last tap asked for. */
    int goal = -1;
    /** Counts the taps, so an older attempt notices that a newer one took over. */
    volatile int turn;

    Tile(String id, int name, int icon) {
        this.id = id;
        this.name = name;
        this.plain = this.icon = icon;
    }

    /** Reads the phone's real state. Worker thread; may throw. */
    abstract void read(Context c, Now n) throws Exception;

    /** The value a tap asks for. */
    int next() { return value > 0 ? 0 : 1; }

    /** Tries the first, second... way to that value. False: there is no such way. Worker thread; may throw. */
    boolean set(Context c, int goal, int way) throws Exception { return false; }

    /** How the tile looks with that value, before the phone confirms it. */
    void guess(int goal, Now n) { n.state = goal > 0 ? ON : OFF; }

    /** How long the phone may take to follow one way, in ms. */
    int patience() { return 2500; }

    /** For tiles that start something instead of switching: does it and returns true. Main thread. */
    boolean press(DropService s) { return false; }

    /** Settings pages for a long press, best first. */
    String[] pages() { return new String[0]; }

    void take(Now n) {
        value = n.value;
        state = n.state;
        icon = n.icon != 0 ? n.icon : plain;
        label = n.label;
    }

    CharSequence text(Context c) { return label != null && label.length() > 0 ? label : c.getString(name); }
}
