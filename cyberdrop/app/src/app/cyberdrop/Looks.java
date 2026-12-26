package app.cyberdrop;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Choreographer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * The look in use, the owner's own ones, and the way to every view that shows it. Main thread only, except now() and ms().
 * There are two of it: chosen() is what the owner has set, and only that is changed, stored and shared by the page; now() is what is drawn. They differ
 * while colours the app has found by itself lie over the chosen ones, so such a colour never gets into the stored line.
 */
final class Looks {
    /** A view that draws in the look. Called before a frame is drawn, never while it is. */
    interface Shows {
        /** Takes over colours and numbers and draws again. While a finger drags a slider this comes in every frame. */
        void skin(Skin s);
        /** The finger is up, or the view has just come: now what takes longer, like new text layouts, or a panel that is closed and has only noted that it is out of date. */
        default void kept(Skin s) {}
    }

    /** A look, and which of the owner's own ones it was when it was chosen; null for one of the app's. This is what is stored, and one step for undo. */
    private static final class Step {
        final Skin skin;
        final String name;

        Step(Skin skin, String name) {
            this.skin = skin;
            this.name = name;
        }

        @Override public boolean equals(Object o) { return o instanceof Step && skin.equals(((Step) o).skin) && Objects.equals(name, ((Step) o).name); }
        @Override public int hashCode() { return skin.hashCode(); }
        @Override public String toString() { return name == null ? skin.toString() : name + " | " + skin; }
    }

    /** Keys of the settings: the line of the look in use, of one that App has put aside after two errors, those of the owner's own looks, and the last one with glass. */
    static final String LOOK = "look", BAD = "look_bad", OWN = "looks", WAS = "glass_was";
    private static final int BACK = 20;

    private static volatile Skin now = Skin.of(Skin.TODAY);
    /** kept is what is stored. chosen is ahead of it while a finger drags. */
    private static Step chosen = new Step(now, null), kept = chosen;
    private static final ArrayDeque<Step> before = new ArrayDeque<>();
    private static int[] found;
    private static Map<String, Skin> own;
    private static final List<Shows> shown = new ArrayList<>();
    /** loose: the look has changed since the views were last told that the finger is up. */
    private static boolean asked, done, loose;
    /** What is drawn is not stored yet. App.stop asks, on whatever thread the error came. */
    static volatile boolean trying;

    private Looks() {}

    /** What is drawn. Any thread: one object that never changes. */
    static Skin now() { return now; }
    /** What the owner has set: the sliders stand on it, and every change starts from it. */
    static Skin chosen() { return chosen.skin; }

    /** How long something takes in this look, given its time at a speed of 100 %. */
    static int ms(int time) { return now.ms(time); }

    /**
     * App.onCreate, before the first view. A phone that has chosen no look yet starts with glass, unless version 1.1's switch for it was off, and with size and darkness
     * as they were chosen earlier. When App had to put a look aside, it is the plain one instead, which asks the least of the phone. Whatever is stored, this does not
     * fail: a look that cannot be read counts as none.
     */
    static void load(Context c) {
        SharedPreferences p = Prefs.of(c);
        boolean stored = p.contains(LOOK), aside = !stored && p.contains(BAD);
        Skin s = earliest(c, !aside && !(!stored && off(p)));
        Step t = new Step(s, null);
        try {
            Skin.Found f = Skin.read(text(c, LOOK), s);
            if (f != null) t = new Step(f.skin, f.name);
            else if (stored) Trail.add("look: what is stored is none");
        } catch (RuntimeException e) {          // a look must never keep the app from starting
            Trail.add("look: " + e);
        }
        if (aside) {
            Skin.Found f = Skin.read(aside(c), s);
            Trail.add("look: put aside after two errors: " + (f == null ? "cannot be read" : f.skin));          // without the name, that is the owner's own word
        }
        chosen = kept = t;
        before.clear();
        own = null;
        show(true);
    }

    /** The switch "Glass" of version 1.1 was off when it was still that which counted. */
    static boolean off(SharedPreferences p) { return Integer.valueOf(Prefs.OFF).equals(p.getAll().get(Prefs.GLASS)); }

    /** The look a phone starts with: the darkness is the owner's only if the slider for it was ever moved, else the look's own. */
    private static Skin earliest(Context c, boolean glass) {
        return earlier(earlier(Skin.of(glass ? Skin.GLASS : Skin.TODAY), Skin.SIZE, () -> Prefs.size(c)), Skin.DIM, () -> Prefs.dim(c, glass));
    }

    /** Size and darkness as the first versions of the app have stored them. */
    private static Skin earlier(Skin s, int which, IntSupplier stored) {
        try {
            return s.with(which, stored.getAsInt());
        } catch (ClassCastException e) {        // something else lies under that name
            return s;
        }
    }

    private static String text(Context c, String key) {
        try {
            return Prefs.of(c).getString(key, null);
        } catch (ClassCastException e) {
            return null;
        }
    }

    // ---- changing it

    /** From the next frame on everything looks like this. A finger on a slider calls it many times per frame; the views hear of it once. */
    static void set(Skin s) {
        if (s.equals(chosen.skin)) return;
        chosen = new Step(s, chosen.name);
        show(false);
    }

    /** The finger is up: this is what counts from now on, also after a restart, and it is one step for undo. */
    static void keep(Context c) {
        if (chosen.equals(kept)) {
            if (loose) show(true);              // moved away and back again: nothing to store, but the views have drawn other looks since
            return;
        }
        before.push(kept);
        if (before.size() > BACK) before.removeLast();
        store(c);
    }

    private static void store(Context c) {
        boolean size = chosen.skin.get(Skin.SIZE) != kept.skin.get(Skin.SIZE);
        Step was = kept;
        kept = chosen;
        Skin s = kept.skin;
        // size and darkness also go where the first version of the app looks for them; the darkness only from a plain look, because there it is that look's own
        SharedPreferences.Editor e = Prefs.of(c).edit().putString(LOOK, kept.toString()).putInt(Prefs.SIZE, s.get(Skin.SIZE));
        if (!s.glassy) e.putInt(Prefs.DIM, s.get(Skin.DIM));
        if (s.glassy || was.skin.glassy) e.remove(Prefs.BROKE);          // the glass is the owner's own choice again; another size or colour without it is not
        told(Prefs.of(c), e, s.glassy);
        if (was.skin.glassy && !s.glassy) e.putString(WAS, was.toString());
        e.apply();
        show(true);
        if (size && DropService.running != null) DropService.running.soon();       // every length is worked out anew, so the windows are built again
    }

    /** Version 1.1 looks here for its switch "Glass", should the phone ever go back to it. An order for a certain kind of glass (Prefs.glass) stays. */
    static void told(SharedPreferences p, SharedPreferences.Editor e, boolean glass) {
        Object g = p.getAll().get(Prefs.GLASS);
        if (glass && off(p)) e.remove(Prefs.GLASS);
        else if (!glass && (g == null || g.equals(0))) e.putInt(Prefs.GLASS, Prefs.OFF);
    }

    static boolean canUndo() { return !before.isEmpty() || !chosen.equals(kept); }

    /** One step back, and that counts at once. Something that was never kept is the first to go. */
    static void undo(Context c) {
        if (!canUndo()) return;
        boolean dragged = !chosen.equals(kept);
        chosen = dragged ? kept : before.pop();
        if (dragged) show(true);
        else store(c);
    }

    /** What is drawn from now on. last: no finger is on it any more. Then the extras hear of it too, those in the other process as well: not with a frame, there may be none. */
    private static void show(boolean last) {
        loose = !last;
        trying = !chosen.equals(kept);
        Skin s = chosen.skin;
        for (int i = Skin.LINE; found != null && i <= Skin.ICON; i++) {
            if (found[i] == -1) continue;
            s = s.paint(i, found[i]);
            if (i != Skin.LINE) s = Guard.lift(s, i);
        }
        boolean same = s.equals(now);
        now = s;
        if (last) Extras.changed();
        if (same && !last || shown.isEmpty()) return;       // whoever comes later gets all of it from add()
        done |= last;
        if (asked) return;
        asked = true;
        Choreographer.getInstance().postFrameCallback(t -> {
            boolean k = done;
            asked = done = false;               // first: a view may set the look again, or come and go, while it takes this one over
            for (Shows v : new ArrayList<>(shown)) {
                if (shown.contains(v)) v.skin(now);
                if (k && shown.contains(v)) v.kept(now);
            }
        });
    }

    /**
     * Colours the app has found by itself, from the phone's own palette for example: outline, switched on, icons, with or without opacity in front; exactly -1
     * leaves the chosen one, so white has to come without. They lie over the chosen ones until this is called with null, without glass made lighter until they can be read.
     */
    static void found(int[] colours) {
        found = colours == null ? null : colours.clone();
        show(true);
    }

    // ---- the views

    /** onAttachedToWindow: whatever has changed while the view was away is taken over at once. */
    static void add(Shows v) {
        if (!shown.contains(v)) shown.add(v);
        v.skin(now);
        v.kept(now);
    }

    /** onDetachedFromWindow. */
    static void remove(Shows v) { shown.remove(v); }

    // ---- choosing another one: each counts at once and is one step for undo

    /**
     * One of the app's own: glass, darkness and movement from it, everything else stays. Coming from glass, the plain one has the darkness it had last, so that
     * "8T original" is again what the owner had before there was glass; a second tap brings the 8T's own.
     */
    static void use(Context c, int base) {
        Skin s = chosen.skin.on(base);
        use(c, base == Skin.TODAY && chosen.skin.glassy ? earlier(s, Skin.DIM, () -> Prefs.dim(c)) : s);
    }

    /** One of the owner's own, by its name, with the present size: that suits a hand, not a look. */
    static void use(Context c, String name) {
        Skin s = mine(c).get(name);
        if (s != null) use(c, new Step(s.with(Skin.SIZE, chosen.skin.get(Skin.SIZE)), name));
    }

    /**
     * The switch "Glass" on the first page. Off is version 1.0 again, in the darkness the owner has set for the glass, if any. On brings the glass look that was in use last,
     * an own one under its name, or the one App had to put aside; colours, size and shape stay as they are now.
     */
    static void glass(Context c, boolean on) {
        if (on == chosen.skin.glassy) return;
        if (!on) {
            int d = chosen.skin.get(Skin.DIM);
            if (d == start(c).get(Skin.DIM)) use(c, Skin.TODAY);
            else use(c, chosen.skin.on(Skin.TODAY).with(Skin.DIM, d));
            return;
        }
        Skin.Found f = Skin.read(text(c, WAS), chosen.skin), bad = Prefs.of(c).contains(BAD) ? Skin.read(aside(c), chosen.skin) : null;
        // App.flat takes WAS away together with a look that has glass. If there is one, it is newer than what was put aside
        if (f != null && f.skin.glassy) use(c, new Step(chosen.skin.on(f.skin), f.name));
        else if (bad != null && bad.skin.glassy) again(c);
        else use(c, earlier(chosen.skin.on(Skin.GLASS), Skin.DIM, () -> Prefs.dim(c, true)));
    }

    /** The same by the owner's own hand: the switch on the first page, and the page's button for a look without glass. */
    static void switched(Context c, boolean on) {
        glass(c, on);
        tried(c);
    }

    /** What went wrong before counts no longer, and the dropdown follows at once instead of with the next frame. */
    private static void tried(Context c) {
        App.again(c);
        if (DropService.running != null) DropService.running.decide();
    }

    /** Any other, from the clipboard for example. */
    static void use(Context c, Skin s) { use(c, new Step(s, null)); }

    private static void use(Context c, Step s) {
        chosen = s;
        if (s.equals(kept)) show(true);
        else keep(c);
    }

    // ---- where it started: for the mark of the one in use, the tick on a slider and "Reset"

    /** Which of the owner's own looks is in use, also after changes to it. Null: one of the app's, chosen().base says which. */
    static String name(Context c) { return mine(c).containsKey(chosen.name) ? chosen.name : null; }

    /** That look itself: compare with Skin.differs, go back with Skin.reset. The size belongs to no look, its own value is 100. */
    static Skin start(Context c) {
        Skin s = mine(c).get(chosen.name);
        return s == null ? Skin.of(chosen.skin.base) : s.with(Skin.SIZE, 100);
    }

    /** Whether anything is different from what choosing it again would bring. */
    static boolean changed(Context c) {
        Skin s = chosen.skin, own = mine(c).get(chosen.name);
        return !s.equals(own == null ? s.on(s.base) : own.with(Skin.SIZE, s.get(Skin.SIZE)));
    }

    /** The line for the clipboard and the report, with the name in front of an own one. */
    static String line() { return chosen.toString(); }

    // ---- the owner's own looks, by name

    /** A copy: change it and give it back. */
    static Map<String, Skin> own(Context c) { return new LinkedHashMap<>(mine(c)); }

    /** False, and nothing is stored: there are more than Skin.MOST, and only so many would be read again. */
    static boolean own(Context c, Map<String, Skin> m) {
        if (m.size() > Skin.MOST) return false;
        Prefs.of(c).edit().putString(OWN, lines(m)).apply();
        own = null;
        return true;
    }

    private static Map<String, Skin> mine(Context c) { return own != null ? own : (own = lines(text(c, OWN))); }

    /**
     * The look in use becomes an own one with this name, in place of one that has it already. False: there are enough of them, or it cannot have that name
     * (Skin.name gives null: nothing is left of it, or it is the word for one of the app's own looks).
     */
    static boolean save(Context c, String as) {
        Map<String, Skin> m = own(c);
        String n = Skin.name(as);
        if (n == null || m.size() >= Skin.MOST && !m.containsKey(n)) return false;
        boolean another = !m.containsKey(n) && !n.equals(chosen.name);
        m.put(n, chosen.skin);
        own(c, m);
        keep(c);
        if (another) steps(c, n, null);
        call(c, n);
        return true;
    }

    /** False: it cannot have that name, or another one has it. */
    static boolean rename(Context c, String old, String as) {
        Map<String, Skin> m = mine(c), out = new LinkedHashMap<>();
        String n = Skin.name(as);
        if (n == null || !m.containsKey(old) || m.containsKey(n) && !n.equals(old)) return false;
        for (Map.Entry<String, Skin> e : m.entrySet()) out.put(e.getKey().equals(old) ? n : e.getKey(), e.getValue());
        own(c, out);
        if (!n.equals(old)) steps(c, n, null);
        steps(c, old, n);                       // undo leads back to it under its new name, and so does the switch "Glass"
        if (old.equals(kept.name)) call(c, n);
        else if (n.equals(kept.name)) call(c, null);
        return true;
    }

    /** Another name for the steps back that have this one. Null: they are from a look that was deleted, and must not be taken for the one that gets its name now. */
    private static void steps(Context c, String old, String name) {
        List<Step> all = new ArrayList<>(before);
        before.clear();
        for (Step s : all) before.add(old.equals(s.name) ? new Step(s.skin, name) : s);
        for (String key : new String[] {WAS, BAD}) {
            Skin.Found f = Skin.read(text(c, key), chosen.skin);
            if (f != null && old.equals(f.name)) Prefs.of(c).edit().putString(key, new Step(f.skin, name).toString()).apply();
        }
    }

    /** Only the name of the look in use is another one. No step for undo, because nothing would be seen of it. */
    private static void call(Context c, String name) {
        chosen = new Step(chosen.skin, name);
        kept = new Step(kept.skin, name);
        Prefs.of(c).edit().putString(LOOK, kept.toString()).apply();
    }

    /** Also reads several looks from the clipboard, one per line, and writes them for it. */
    static Map<String, Skin> lines(String s) { return Skin.lines(s, chosen.skin); }
    static String lines(Map<String, Skin> m) { return Skin.lines(m); }

    // ---- a look that App has put aside after two errors. The page says so, with "Try again" and "Delete"

    /** Its line, or null. */
    static String aside(Context c) {
        if (!Prefs.of(c).contains(BAD)) return null;
        String s = text(c, BAD);
        // empty: it was the one a phone starts with, which is not stored
        return s == null || s.isEmpty() ? earliest(c, true).toString() : s;
    }

    /** It gets another try, in the present size: that may be another one since. What went wrong with it before no longer counts. */
    static void again(Context c) {
        Skin.Found f = Skin.read(aside(c), chosen.skin);
        if (f != null) use(c, new Step(f.skin.with(Skin.SIZE, chosen.skin.get(Skin.SIZE)), f.name));
        forget(c);
        tried(c);
    }

    /** The look in use is stored along with it, because without any the phone would start with glass again. */
    static void forget(Context c) { Prefs.of(c).edit().putString(LOOK, kept.toString()).remove(BAD).remove(Prefs.BROKE).apply(); }

    /** The way back after that: the line aside() gave. */
    static void aside(Context c, String line) { Prefs.of(c).edit().putString(BAD, line).apply(); }
}
