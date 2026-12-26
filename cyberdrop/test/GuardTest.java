package app.cyberdrop;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Can it still be read? Without Android, started by run.sh. */
public final class GuardTest {
    private static void same(String what, Object is, Object should) { SkinTest.same(what, is, should); }
    private static void yes(String what, boolean is) { SkinTest.yes(what, is); }

    private static final Skin TODAY = Skin.of(Skin.TODAY), GLASS = Skin.of(Skin.GLASS), CLEAR = Skin.of(Skin.CLEAR);

    private static final int RED = 1;

    private static Skin in(Skin s, int set) { return s.paint(Skin.SETS[set]); }

    private static Skin at(int see, int dim) { return GLASS.with(Skin.SEE, see).with(Skin.DIM, dim); }

    /** This much shows through GLASS and CLEAR at most before the grey text of messages gets hard to read: in the panel, and in a pop-up. */
    private static final int SEE = 77, SEE_POP = 90, CLEAR_SEE = 84, CLEAR_POP = 99;
    /** So dark it has to be behind glass for the original's "Manage", worked out by hand: white, .78 of it below the words, has to go down to a brightness of .127 for 4.2. */
    private static final int FEET = 50;

    /** "TEXTS 4.4" ... , the worst first; "" when all is well. */
    private static String hint(Skin s, boolean floats) {
        StringBuilder o = new StringBuilder();
        for (Guard.Weak w : Guard.check(s, floats)) o.append(o.length() > 0 ? ", " : "").append(new String[] {"titles", "texts", "icons", "lit", "foot", "clock", "tiles"}[w.what]).append(String.format(Locale.ROOT, " %.1f", w.has));
        return o.toString();
    }

    public static void main(String[] a) {
        numbers();
        hints();
        foot();
        better();
        nearest();
        any(new Random(4));
        grid();
        lift();
        SkinTest.end("GuardTest");
    }

    /** Contrast of titles, grey text, and of icons and what is switched on in the colours as they were chosen, over a white app; then of the first three on what floats. Worked out by another program from the same formula. */
    private static void numbers() {
        double[][] all = {
                {1, 0, 16.21, 12.68, 13.32, 15.52, 15.62, 12.29, 12.80},          // look, see
                {1, 30, 11.02, 8.96, 8.86, 10.33, 11.32, 9.19, 9.12},
                {1, 60, 6.64, 5.60, 5.23, 6.09, 7.54, 6.31, 5.97},
                {1, 80, 4.77, 4.28, 3.70, 4.31, 5.74, 5.10, 4.49},
                {1, 100, 3.51, 3.20, 2.69, 3.13, 4.42, 3.98, 3.42},
                {2, 60, 7.22, 6.05, 5.70, 6.64, 8.12, 6.75, 6.45},
                {2, 80, 5.30, 4.55, 4.13, 4.82, 6.32, 5.35, 4.96},
                {2, 100, 3.96, 3.59, 3.05, 3.56, 4.95, 4.43, 3.85}};
        for (double[] v : all) for (int dim : new int[] {0, 55, 100}) {
            Skin s = Skin.of((int) v[0]).with(Skin.SEE, (int) v[1]).with(Skin.DIM, dim);
            int[] c = {s.title, s.soft, s.icon, s.lit};
            for (int k = 0; k < 4; k++) SkinTest.near("look " + v[0] + ", see " + v[1] + ", number " + k, s.contrast(c[k], Skin.CARD, 1), v[2 + k], .01);
            for (int k = 0; k < 3; k++) SkinTest.near("floating in look " + v[0] + ", see " + v[1] + ", number " + k, s.contrast(c[k], Skin.PANE, 1), v[6 + k], .01);
        }
        double[] first = {12.92, 8.77, 12.00, 13.99};
        for (int k = 0; k < 4; k++) SkinTest.near("the original, number " + k, TODAY.contrast(new int[] {TODAY.title, TODAY.soft, TODAY.icon, TODAY.lit}[k], Skin.CARD, 1), first[k], .025);
        SkinTest.near("Manage and Clear all of the original", TODAY.contrast(TODAY.foot, Skin.APP, 1), 4.40, .02);
        // icons of switched-off tiles: look, see, film
        double[][] tiles = {{1, 60, 45, 4.894}, {2, 80, 30, 4.416}, {1, 60, 100, 4.030}, {1, 60, 0, 5.226}, {2, 80, 0, 4.133}, {1, 60, 1, 5.688}, {2, 80, 1, 4.804}, {2, 80, 100, 3.574}, {1, 100, 100, 2.740}};
        for (double[] v : tiles) {
            Skin s = Skin.of((int) v[0]).with(Skin.SEE, (int) v[1]).with(Skin.TINT, (int) v[2]);
            SkinTest.near("tile at " + v[0] + ", " + v[1] + ", " + v[2], s.contrast(s.icon, Skin.TILE, 1), v[3], .005);
            SkinTest.near("the same from the finished colour", Skin.ratio(s.icon, s.disc(1)), v[3], .06);
        }
    }

    private static void hints() {
        // the looks of the app itself, each with all of its sets of colours, in the panel and on what floats
        for (Skin s : new Skin[] {TODAY, GLASS, CLEAR}) for (int k = 0; k < Skin.SETS.length; k++) {
            same("set " + k + " with " + s, hint(in(s, k), false), "");
            same("set " + k + ", floating, with " + s, hint(in(s, k), true), "");
        }
        same("a little more of the app does it", hint(CLEAR.with(Skin.SEE, CLEAR_SEE), false) + "/" + hint(CLEAR.with(Skin.SEE, CLEAR_SEE + 1), false), "/texts 4.4");
        // what it does not look for, as its comment says: a purely green app. If it is to count one day, these numbers change
        int green = CLEAR.shown(Skin.CARD, 0, 1, 0);
        SkinTest.near("grey text of Clear over pure green", Skin.ratio(Skin.mix(green, CLEAR.soft | 0xFF000000, (CLEAR.soft >>> 24) / 255f), green), 3.77, .03);
        SkinTest.near("its icons", Skin.ratio(CLEAR.icon, green), 3.42, .03);
        green = GLASS.shown(Skin.CARD, 0, 1, 0);
        yes("Glass is fine there", Skin.ratio(GLASS.icon, green) > 4.7 && Skin.ratio(Skin.mix(green, GLASS.soft | 0xFF000000, (GLASS.soft >>> 24) / 255f), green) > 4.7);
        same("the original, too light behind", hint(TODAY.with(Skin.DIM, 40), false), "foot 2.0");
        same("the original, a little lighter", hint(TODAY.with(Skin.DIM, 61), false), "foot 4.2");
        same("80", hint(at(80, 55), false), "texts 4.3");
        for (int dim = FEET; dim <= 100; dim++) same("100, however dark it is between the cards", hint(at(100, dim), false), "texts 3.2, titles 3.5, icons 3.8");
        same("60, 0", hint(at(60, 0), false), "foot 1.2, clock 2.5");
        same("100, 0", hint(at(100, 0), false), "foot 1.2, clock 2.5, texts 3.2, titles 3.5, icons 3.8");
        same("another colour goes towards white there, so it needs less", hint(in(GLASS.with(Skin.DIM, 39), RED), false) + "/" + hint(in(GLASS.with(Skin.DIM, 36), RED), false), "/foot 4.0");
        same("much film", hint(GLASS.with(Skin.TINT, 100), false), "");
        same("much film and very clear", hint(at(100, 55).with(Skin.TINT, 100), false), "texts 3.2, titles 3.5, icons 3.8");
        same("much film, no matter without glass", hint(TODAY.with(Skin.TINT, 100), false), "");
        same("pop-ups have no tiles and no clock", hint(at(60, 0).with(Skin.TINT, 100), true), "");
        same("pop-ups at 100", hint(at(100, 62), true), "texts 4.0, titles 4.4");
        // what is lit is drawn so that it can be seen, whatever its colour is, and on glass icons are too. Without glass those are drawn as they are
        same("white glass", hint(GLASS.paint(Skin.BODY, 0xFFFFFF), false), "");
        same("dark icons", hint(GLASS.paint(Skin.ICON, 0x400000), false), "");
        same("black switches", hint(GLASS.paint(Skin.LIT, 0), false), "");
        same("dark icons without glass", hint(TODAY.paint(Skin.ICON, 0x400000), false), "icons 1.0");
        same("black switches without glass", hint(TODAY.paint(Skin.LIT, 0), false), "");
        // how clear the glass may be before something is hard to read, and how dark it has to be behind the clock; from the other program
        for (int see = 0; see <= 100; see++) {
            same("see " + see, Guard.check(at(see, 55), false).isEmpty(), see <= SEE);
            same("see " + see + ", floating", Guard.check(at(see, 55), true).isEmpty(), see <= SEE_POP);
            same("see " + see + " of Clear", Guard.check(CLEAR.with(Skin.SEE, see), false).isEmpty(), see <= CLEAR_SEE);
            same("see " + see + " of Clear, floating", Guard.check(CLEAR.with(Skin.SEE, see), true).isEmpty(), see <= CLEAR_POP);
            same("darkness " + see, Guard.check(at(60, see), false).isEmpty(), see >= FEET);
            same("darkness " + see + ", the clock", told(at(60, see), Guard.CLOCK), see < 27);
        }
        for (int t = 0; t <= 100; t++) same("film " + t, told(at(100, 55).with(Skin.TINT, t), Guard.TILES), false);
        // nobody is told about a hair's breadth: 4.5 is wanted, but only below 4.45 there is a hint. What is drawn counts
        for (int look = 1; look < 3; look++) for (int see = 0; see <= 100; see++) for (int k = 0; k < Skin.SETS.length; k++) {
            Skin s = in(Skin.of(look).with(Skin.SEE, see), k);
            float has = s.contrast(s.drawn(Skin.ICON, Skin.CARD, 1), Skin.CARD, 1), text = s.contrast(s.soft, Skin.CARD, 1);
            same("texts with " + text, told(s, Guard.TEXTS), text < 4.45f);
            same("icons with " + has, told(s, Guard.ICONS), has < 4.45f);
        }
        // the worst comes first
        for (int see = 0; see <= 100; see += 5) for (int dim = 0; dim <= 60; dim += 5) {
            float last = 0;
            for (Guard.Weak w : Guard.check(at(see, dim), false)) {
                yes("weaker than it should be", w.has < w.wants && w.has >= 1);
                yes("in order", w.has / w.wants >= last);
                last = w.has / w.wants;
            }
        }
    }

    private static boolean told(Skin s, int what) {
        for (Guard.Weak w : Guard.check(s, false)) if (w.what == what) return true;
        return false;
    }

    /** "Manage" and "Clear all" without glass: told exactly when they cannot be read, over a white app or over a black one. */
    private static void foot() {
        for (int dim = 0; dim <= 100; dim++) for (int icon : new int[] {0x000000, 0x003C40, 0x516D11, 0x808080, 0xC00000, 0x00F0FF, 0xFFFFFF}) for (int body : new int[] {0x1B1D1F, 0xF4F4F4}) {
            Skin s = TODAY.with(Skin.DIM, dim).paint(Skin.ICON, icon).paint(Skin.BODY, body);
            float has = Math.min(Skin.ratio(s.foot, Skin.mix(0xFFFFFFFF, 0xFF000000, dim / 100f)), Skin.ratio(s.foot, 0xFF000000));
            if (Math.abs(has - Skin.FEET) > .05) same("foot " + Skin.hex(s.foot) + " at darkness " + dim + " has " + has, told(s, Guard.FOOT), has < Skin.FEET);
        }
        same("black ones on the app itself", hint(TODAY.with(Skin.DIM, 0).paint(new int[] {0, 0, 0, 0xF4F4F4}), false), "foot 1.0");
        same("dark enough for white ones", hint(TODAY.with(Skin.DIM, 54).paint(new int[] {0, 0, 0, 0xF4F4F4}), false), "");
    }

    /** The button. The wanted looks are from the other program, which tries all of them. */
    private static void better() {
        yes("nothing to do", Guard.better(GLASS) == GLASS && Guard.better(CLEAR) == CLEAR);
        same("Clear, clearer", Guard.better(CLEAR.with(Skin.SEE, 95).with(Skin.DIM, 42)), CLEAR.with(Skin.DIM, FEET).with(Skin.SEE, CLEAR_SEE));
        same("80, 42", Guard.better(at(80, 42)), at(SEE, FEET));
        same("100, 0", Guard.better(at(100, 0)), at(SEE, FEET));
        same("60, 0", Guard.better(at(60, 0)), at(60, FEET));
        same("very clear, much film", Guard.better(at(100, 55).with(Skin.TINT, 100)), at(SEE, 55).with(Skin.TINT, 100));
        same("darkness alone never makes a card better", Guard.better(at(100, 100)), at(SEE, 100));
        same("the original, too light behind", Guard.better(TODAY.with(Skin.DIM, 40)), TODAY);
        // without glass a colour is drawn as it was chosen, so another shade of it is the way out, and only of the one that is to blame
        same("dark icons without glass get lighter", Guard.better(TODAY.paint(Skin.ICON, 0x400000)), Guard.lift(TODAY.paint(Skin.ICON, 0x400000), Skin.ICON));
        same("black switches have their ring", Guard.better(TODAY.paint(Skin.LIT, 0)), Guard.lift(TODAY.paint(Skin.LIT, 0), Skin.LIT));
        for (int body : new int[] {0xFFFFFF, 0xF4F4F4, 0xD8D8D8, 0xB0B0B0}) for (int[] set : Skin.SETS) {
            Skin white = TODAY.paint(set).paint(Skin.BODY, body), help = Guard.better(white);
            yes("yellow and cyan on a light card: " + white, !fine(white, false) && help != null && fine(help, false) && fine(Guard.better(white, true), true));
            if (body >= 0xD8D8D8) same("and the card stays", help.body, white.body);
        }
        // cards of another colour. If less see-through is not enough, the colour gets darker, and not only the glass goes
        same("grey glass", Guard.better(GLASS.paint(Skin.BODY, 0x4D4D4D)), at(51, 55).paint(Skin.BODY, 0x4D4D4D));
        same("grey clear glass", Guard.better(CLEAR.paint(Skin.BODY, 0x4D4D4D)), CLEAR.with(Skin.SEE, 55).paint(Skin.BODY, 0x4D4D4D));
        same("red glass", Guard.better(GLASS.paint(Skin.BODY, 0xFF3148)), at(23, 55).paint(Skin.BODY, 0xFF3148));
        same("red glass, with pop-ups", Guard.better(GLASS.paint(Skin.BODY, 0xFF3148), true), at(55, 55).paint(Skin.BODY, 0x991D2B));
        yes("white glass is fine, its icons are drawn dark", Guard.better(GLASS.paint(Skin.BODY, 0xFFFFFF)).body == 0xFFFFFFFF);
        // with black writing the card has to be lighter, because over a black app .62 of it is all there is
        Skin light = with(1, 55, 60, 45, 0x101010, 0x202020, 0xB4B4B4), b = Guard.better(light);
        same("a light card that is not light enough", hint(light, false), "texts 3.8, titles 4.0, icons 4.2");
        yes("gets lighter: " + b, b != null && fine(b, false) && Skin.light(b.body) > Skin.light(light.body) && b.get(Skin.SEE) == 60);
        same("black on a green card is fine", hint(with(0, 62, 0, 0, 0, 0, 0x29B44A), false), "");
        same("neither white nor black can be read on this one", hint(with(0, 62, 0, 0, 0, 0, 0xE65F1E), false), "texts 4.2");
        b = Guard.better(with(0, 62, 0, 0, 0, 0, 0xE65F1E));
        yes("a darker card would hide its black icons, a lighter one does not: " + b, b != null && fine(b, false) && Skin.light(b.body) > Skin.light(0xE65F1E));
        Skin dark = with(0, 0, 0, 0, 0xDFE9F2, 0x202020, 0x1B1D1F);
        same("another thing is harder to read now", hint(dark, false), "foot 1.2");
        b = Guard.better(dark);
        yes("darkness is all it takes, the switches have a ring: " + b, fine(b, false) && b.icon == dark.icon && b.body == dark.body && b.lit == dark.lit && b.get(Skin.DIM) > 0);
        same("and nothing is to blame then", hint(dark.with(Skin.DIM, 80), false), "");
        // with a pop-up in use that has to be readable too. On a light card, or a red one, the panel can be fine and the pop-up not
        Skin s = with(1, 55, 20, 45, 0xFFFFFF, 0xFFFFFF, 0x808080);
        yes("pop-ups count only when they are asked for", hint(s, false).isEmpty() && !hint(s, true).isEmpty() && Guard.better(s) == s);
        b = Guard.better(s, true);
        same("pop-ups", hint(b, false) + hint(b, true), "");
        yes("changed: " + b, !b.equals(s));
    }

    /** It really is the nearest: every look with fewer steps has a hint. A step of see counts four, one of the film one. Darkness is only as much as it takes. */
    private static void nearest() {
        for (Skin s : new Skin[] {CLEAR, at(80, 42), at(90, 45).with(Skin.TINT, 80), at(100, 0).with(Skin.TINT, 100), CLEAR.with(Skin.SEE, 100).with(Skin.TINT, 100), in(at(100, 10), RED), in(at(95, 40), 3), GLASS.paint(Skin.BODY, 0x4D4D4D), GLASS.paint(Skin.BODY, 0xFF3148)}) near(s, false);
    }

    private static void near(Skin s, boolean floats) {
        Skin b = Guard.better(s, floats);
        String what = s + (floats ? ", floating" : "") + " than " + b;
        int steps = steps(s, b), nearer = 0;
        for (int v = s.get(Skin.SEE); v >= 0; v--) for (int t = s.get(Skin.TINT); t >= 0; t--) {
            Skin q = b.with(Skin.SEE, v).with(Skin.TINT, t);
            if (steps(s, q) >= steps) break;
            if (fine(q, floats) || fine(q.with(Skin.DIM, 100), floats)) nearer++;
        }
        same("nearer to " + what, nearer, 0);
        yes("no darker than it takes, " + what, b.get(Skin.DIM) == s.get(Skin.DIM) || !fine(b.with(Skin.DIM, b.get(Skin.DIM) - 1), floats));
    }

    /** The same for looks of any colours, half of them with a light card. Null: there is none at all. */
    private static void any(Random r) {
        int found = 0, other = 0, none = 0;
        for (int n = 0; n < 3000; n++) {
            boolean card = r.nextBoolean();                     // a light card with dark icons
            int body = card ? 0x909090 + (r.nextInt(0x70) << 16 | r.nextInt(0x70) << 8 | r.nextInt(0x70)) : r.nextInt(0x1000000) & 0x7F7F7F, dark = card ? 0x3F3F3F : 0xFFFFFF, light = card ? 0 : 0x808080;
            if (n % 8 == 0) dark = light = 0x606060;            // hard to read on any card, until without glass they get another shade
            Skin s = with(n % 8 == 0 ? 0 : r.nextInt(3), r.nextInt(101), r.nextInt(101), r.nextInt(101), r.nextInt(0x1000000) & dark | light, r.nextInt(0x1000000) & dark | light, body);
            boolean floats = r.nextInt(3) == 0;
            Skin b = Guard.better(s, floats);
            String what = s + (floats ? ", floating" : "");
            if (fine(s, floats)) {
                yes("left alone: " + what, b == s);
                continue;
            }
            if (b != null) yes("readable: " + what + " -> " + b, fine(b, floats));
            if (b != null && b.body == s.body) {
                if (b.icon != s.icon || b.lit != s.lit) yes("only without glass, " + what, !s.glassy);
                else if (found++ < 150) near(s, floats);
                continue;
            }
            // the colour of the card is the last thing to be changed, and only when all of them are tried there is none
            if (!s.glassy) {
                yes("without glass there is always a way: " + what, b != null);
                continue;
            }
            if (b == null ? none++ < 60 : other++ < 60) for (int i = 0; i <= (b == null ? 20 : 0); i++) for (int see = s.get(Skin.SEE); see >= 0; see -= 1 + see / 25) for (int t = 0; t < 3; t++)
                yes("there is one: " + what, !fine(s.paint(Skin.BODY, Skin.mix(s.body, 0xFF000000, i / 20f)).with(Skin.DIM, 100).with(Skin.TINT, s.get(Skin.TINT) * t / 2).with(Skin.SEE, see), floats));
        }
        yes("enough of them: " + found + ", " + other + ", " + none, found > 100 && other > 50 && none == 0);
    }

    private static boolean fine(Skin s, boolean floats) { return Guard.check(s, false).isEmpty() && (!floats || Guard.check(s, true).isEmpty()); }

    private static Skin with(int base, int dim, int see, int tint, int icon, int lit, int body) { return Skin.of(base).with(Skin.DIM, dim).with(Skin.SEE, see).with(Skin.TINT, tint).paint(Skin.ICON, icon).paint(Skin.LIT, lit).paint(Skin.BODY, body); }

    private static int steps(Skin a, Skin b) { return 4 * (a.get(Skin.SEE) - b.get(Skin.SEE)) + a.get(Skin.TINT) - b.get(Skin.TINT); }

    /** All over: null or without a hint, never lighter behind, never clearer, and nothing touched that is not its business. */
    private static void grid() {
        int none = 0;
        for (int base = 0; base < 3; base++) for (int body : new int[] {0x1B1D1F, 0x000000, 0x4D4D4D, 0xFF3148, 0xDFE9F2, 0xFFFFFF}) for (int see = 0; see <= 100; see += 10) for (int dim = 0; dim <= 100; dim += 10) {
            int floats = (see + dim) / 10 % 2;                      // every second one with pop-ups
            Skin s = Skin.of(base).with(Skin.SEE, see).with(Skin.DIM, dim).with(Skin.TINT, (see + dim) * 7 % 101).with(Skin.GIVE, 7).with(Skin.SIZE, 80).paint(Skin.BODY, body), b = Guard.better(s, floats == 1);
            String what = s + (floats == 1 ? ", floating" : "");
            List<Guard.Weak> weak = Guard.check(s, false);
            if (weak.isEmpty() && (floats == 0 || Guard.check(s, true).isEmpty())) {
                yes("left alone: " + what, b == s);
                continue;
            }
            if (b == null) {
                none++;
                continue;
            }
            yes("readable: " + what + " -> " + b, Guard.check(b, false).isEmpty() && (floats == 0 || Guard.check(b, true).isEmpty()));
            same("darker behind only for what lies on the app itself: " + what, b.get(Skin.DIM) == dim || !fine(b.with(Skin.DIM, b.get(Skin.DIM) - 1), floats == 1), true);
            yes("not clearer: " + what, b.get(Skin.SEE) <= see);
            yes("no more film: " + what, b.get(Skin.TINT) <= s.get(Skin.TINT));
            if (base == 0) same("nothing shows through anyway: " + what, b.get(Skin.SEE) + b.get(Skin.TINT), see + s.get(Skin.TINT));
            yes("the card only darker, or lighter where the writing on it is black: " + what, Skin.light(b.body) <= Skin.light(s.body) || s.plain == 0xFF000000);
            same("nothing else: " + what, b.with(Skin.DIM, dim).with(Skin.SEE, see).with(Skin.TINT, s.get(Skin.TINT)).paint(Skin.BODY, body).paint(Skin.ICON, base == 0 ? s.colour(Skin.ICON) : b.colour(Skin.ICON)).paint(Skin.LIT, base == 0 ? s.colour(Skin.LIT) : b.colour(Skin.LIT)), s);
            if (base > 0) same("and the darkness where it has to be: " + what, b.get(Skin.DIM), Math.max(dim, FEET));
        }
        same("with the original's colours there is always a way", none, 0);
    }

    /** Colours the app finds by itself: without glass readable in the end on every card, and changed only as far as it takes. */
    private static void lift() {
        for (int base = 0; base < 3; base++) for (int see = 0; see <= 100; see += 20) for (int dim = 0; dim <= 100; dim += 25) for (int body : new int[] {0x1B1D1F, 0x000000, 0xF4F4F4, 0x7A0010}) for (int c : new int[] {0x0D86FF, 0xFF0000, 0x8000FF, 0x000000, 0xFFFFFF, 0x00F0FF, 0x3D3DFF, 0x808080}) for (int which : new int[] {Skin.ICON, Skin.LIT}) {
            Skin s = Skin.of(base).with(Skin.SEE, see).with(Skin.DIM, dim).paint(Skin.BODY, body).paint(which, c), t = Guard.lift(s, which);
            String what = Skin.hex(c) + " as " + which + " in " + s + " -> " + Skin.hex(t.colour(which));
            if (base > 0) {                     // there it is drawn lighter where it takes that, and stays what it is
                yes("left alone on glass: " + what, t == s);
                continue;
            }
            same("nothing else: " + what, t.paint(which, c), s);
            boolean fine = quiet(t, which);
            // black or white is the end of it: more there is not
            yes("readable: " + what, fine || t.colour(which) == (s.plain & 0xFFFFFF));
            if (quiet(s, which)) yes("left alone: " + what, t.equals(s));
            else if (fine) yes("not further than it takes: " + what, closer(s, t, which));
        }
        color("violet", Guard.lift(TODAY.paint(Skin.ICON, 0x8000FF), Skin.ICON).icon, 0xFFAC59FF);
        color("cyan on a light card", Guard.lift(TODAY.paint(Skin.BODY, 0xF4F4F4), Skin.ICON).icon, 0xFF007880);
    }

    private static void color(String what, int is, int should) { SkinTest.color(what, is, should); }

    /** No hint about this colour, neither in the panel nor on what floats. */
    private static boolean quiet(Skin s, int which) {
        for (int k = 0; k < 2; k++) for (Guard.Weak w : Guard.check(s, k == 1)) if (which == Skin.LIT ? w.what == Guard.LIT : w.what == Guard.ICONS || w.what == Guard.TILES) return false;
        return true;
    }

    /** One twentieth less would not do. */
    private static boolean closer(Skin s, Skin t, int which) {
        for (int i = 1; i <= 20; i++) if (Skin.mix(s.colour(which), s.plain, i / 20f) == (0xFF000000 | t.colour(which))) return !quiet(s.paint(which, Skin.mix(s.colour(which), s.plain, (i - 1) / 20f)), which);
        return false;
    }
}
