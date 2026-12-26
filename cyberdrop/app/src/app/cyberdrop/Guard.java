package app.cyberdrop;

import java.util.ArrayList;
import java.util.List;

/**
 * Says whether text and icons can still be read with a white and with a black app behind the panel. It never changes anything by itself:
 * the owner is told. It judges what is drawn: on glass icons and what is lit are lightened where the app behind them asks for it (Skin.drawn), so there is a hint
 * about them only where that is not enough. No Android classes in here either, so plain tests can use it (cyberdrop/test).
 * Two things it does not look for. Glass makes what lies behind more colourful, so an app that is purely green, cyan or yellow all over can be worse than a white one:
 * with "clear" grey text has 3.8 over such a green and icons 3.4. And without glass grey "Manage" and "Clear all" on an app that is hardly darkened can be harder to read over a grey one.
 */
final class Guard {
    /** What can be hard to read: titles, the grey text of messages, icons and the date, what is switched on, "Manage" and "Clear all", the clock above the panel, icons of switched-off tiles (with the gloss on them, unless icons and cards are those of a ready set). */
    static final int TITLES = 0, TEXTS = 1, ICONS = 2, LIT = 3, FOOT = 4, CLOCK = 5, TILES = 6;

    static final class Weak {
        /** One of the seven above. The page has the words for it. */
        final int what;
        /** The contrast it has and the one it should have. */
        final float has, wants;

        Weak(int what, float has, float wants) {
            this.what = what;
            this.has = has;
            this.wants = wants;
        }
    }

    /** How far below what it should have a look has to be before anybody is told: nobody sees less than that. */
    private static final float NEAR = .05f;

    /** What each of the seven should have. */
    private static final float[] WANTS = {Skin.WORDS, Skin.WORDS, Skin.WORDS, Skin.SIGN, Skin.FEET + NEAR, Skin.WORDS, Skin.SIGN};       // icons: the date and the buttons of a message are text in this colour
    /** So much light the soft shadow at the top of the screen leaves where the clock is. */
    private static final float TOP = .64f;
    /** And on glass the one below "Manage" and "Clear all" (Glass.words). Measured. "No notifications" lies on the same and is white, so it never is the harder one to read. */
    private static final float BELOW = .78f;
    /** There a little less will do: "clear", as the owner has approved it, has 4.23. */
    private static final float LESS = .15f;

    private Guard() {}

    /** What is hard to read in this look, the worst first; empty when all is well. floats: in a pop-up or the volume bar instead of in the panel. */
    static List<Weak> check(Skin s, boolean floats) {
        List<Weak> out = new ArrayList<>();
        for (int w = TITLES; w <= TILES; w++) if (!fine(s, w, floats)) out.add(new Weak(w, has(s, w, floats), WANTS[w]));
        out.sort((a, b) -> Float.compare(a.has / a.wants, b.has / b.wants));
        return out;
    }

    /** Without glass the clock lies on the 8T's black bar, and a tile has the colour of the card. What floats has none of the last three. */
    private static boolean fine(Skin s, int what, boolean floats) {
        return what >= FOOT && (floats || what != FOOT && !s.glassy) || has(s, what, floats) >= WANTS[what] - NEAR - (what == FOOT && s.glassy ? LESS : 0);
    }

    /** Its contrast over a white app or over a black one, whichever is less. */
    private static float has(Skin s, int what, boolean floats) {
        int on = what == TILES ? Skin.TILE : what >= FOOT ? Skin.APP : floats ? Skin.PANE : Skin.CARD;
        return Math.min(over(s, what, on, what == CLOCK ? TOP : 1), over(s, what, on, 0));
    }

    /** Whether that is hardest to read over a white app; else over a black one. */
    static boolean white(Skin s, int what, boolean floats) {
        int on = what == TILES ? Skin.TILE : what >= FOOT ? Skin.APP : floats ? Skin.PANE : Skin.CARD;
        return over(s, what, on, what == CLOCK ? TOP : 1) <= over(s, what, on, 0);
    }

    private static float over(Skin s, int what, int on, float light) {
        if (what == FOOT && s.glassy) return s.contrast(s.bare(light), on, BELOW * light);
        int colour = what == TITLES ? s.title : what == TEXTS ? s.soft : what == FOOT ? s.foot : what == CLOCK ? 0xFFFFFFFF : s.drawn(what == LIT ? Skin.LIT : Skin.ICON, on, light);
        return what == TILES ? s.sign(colour, light) : s.contrast(colour, on, light);
    }

    /**
     * For the button "Make it readable": the look without a hint that lies nearest to this one; this one itself if it has none.
     * Null: neither darkness nor the glass nor a darker card can help, nor a light one that is lighter still, nor without glass another shade of the icons.
     */
    static Skin better(Skin s) { return better(s, false); }

    /** floats: a pop-up or the volume bar has to be readable too. Only for a tap: this may take some thousand looks. */
    static Skin better(Skin s, boolean floats) {
        if (fine(s, floats)) return s;
        if (!s.glassy) {                    // the card of a colour that was chosen is the last to change
            Skin t = shades(s, floats);
            if (t != null) return t;
        }
        // darkness lies only behind what is written on the app itself, and nothing else helps there. So it is found on its own; well below 100 white can be read
        Skin dark = s;
        while (dark.get(Skin.DIM) < 100 && !(fine(dark, FOOT, false) && fine(dark, CLOCK, false))) dark = dark.with(Skin.DIM, dark.get(Skin.DIM) + 1);
        Skin best = nearest(dark, floats, Integer.MAX_VALUE);
        if (best != null) return best;
        // the card's own colour is too light, or, where the writing on it is black, not light enough: over a black app less than two thirds of it are left. A twentieth
        // of the way to black or white counts as much as five steps of SEE, or all of the glass would go before the colour does. No dark card is turned into a light one
        for (int i = 1, least = Integer.MAX_VALUE; i <= 20 && 20 * i < least; i++) for (int end : new int[] {0xFF000000, 0xFFFFFFFF}) {
            if (end == 0xFFFFFFFF && s.plain == end) continue;
            Skin t = nearest(dark.paint(Skin.BODY, Skin.mix(s.body, end, i / 20f)), floats, least - 20 * i);
            if (t == null) continue;
            best = t;
            least = 20 * i + steps(dark, t);
        }
        for (int i = 1; best == null && !s.glassy && i <= 20; i++) for (int end : new int[] {0xFFFFFFFF, 0xFF000000})
            if (best == null && (end != 0xFFFFFFFF || s.plain != end)) best = shades(s.paint(Skin.BODY, Skin.mix(s.body, end, i / 20f)), floats);
        return best;
    }

    /**
     * Without glass icons are drawn as they are, so yellow ones stay yellow on a white card: then they get another shade there. What is switched on needs none, see Skin.face().
     * Null: that is not all it takes.
     */
    private static Skin shades(Skin s, boolean floats) {
        Skin t = lift(s, Skin.ICON);
        while (t.get(Skin.DIM) < 100 && !fine(t, FOOT, false)) t = t.with(Skin.DIM, t.get(Skin.DIM) + 1);
        return fine(t, floats) ? t : null;
    }

    /**
     * Less see-through, less colour on the tiles: the fewest steps of both together. A step of TINT counts a quarter, because only the switched-off tiles change by it.
     * Every step is tried: on a light card less of either can also make something harder to read.
     * least: only what takes fewer steps than that; null when there is none.
     */
    private static Skin nearest(Skin s, boolean floats, int least) {
        int see = s.get(Skin.SEE), tint = s.get(Skin.TINT);
        Skin best = null;
        for (int v = see; v >= 0 && 4 * (see - v) < least; v--) {
            Skin t = s.with(Skin.SEE, v);
            boolean words = true;               // and what else does not change by TINT
            for (int w = TITLES; w <= LIT && words; w++) words = fine(t, w, false) && (!floats || fine(t, w, true));
            for (int f = tint; words && f >= 0 && 4 * (see - v) + tint - f < least; f--) {
                Skin q = t.with(Skin.TINT, f);
                if (!fine(q, TILES, false)) continue;
                best = q;
                least = steps(s, q);
            }
        }
        return best;
    }

    private static int steps(Skin from, Skin to) { return 4 * (from.get(Skin.SEE) - to.get(Skin.SEE)) + from.get(Skin.TINT) - to.get(Skin.TINT); }

    private static boolean fine(Skin s, boolean floats) { return check(s, false).isEmpty() && (!floats || check(s, true).isEmpty()); }

    /**
     * For a colour the app has found by itself, not the owner: this look with it (ICON or LIT) made lighter, on a light card darker, until it can be read,
     * and only as far as it takes. That is for the look without glass, where icons are drawn as they are; for the rest Skin.drawn sees to it.
     */
    static Skin lift(Skin s, int which) {
        if (s.glassy) return s;
        for (int i = 0; ; i++) {
            Skin t = s.paint(which, Skin.mix(s.colour(which), s.plain, i / 20f));
            if (i == 20 || !weak(t, which, false) && !weak(t, which, true)) return t;
        }
    }

    private static boolean weak(Skin s, int which, boolean floats) {
        for (Weak w : check(s, floats)) if (which == Skin.LIT ? w.what == LIT : w.what == ICONS || w.what == TILES) return true;
        return false;
    }
}
