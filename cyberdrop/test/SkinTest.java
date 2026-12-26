package app.cyberdrop;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The look as numbers and as text, without Android. Started by run.sh; prints what is wrong and ends with 1 then. */
public final class SkinTest {
    /** What the app has in it, word by word. Whoever changes a number behind a word breaks this on purpose: old lines have to look the same for ever. */
    static final String TODAY = "today | blur 0 dim 62 see 0 rim 0 bend 0 tint 0 glow 0 strip 100 fade 120 mirror 0 | sweep 0 press 0 melt 0 arrive 50 speed 100 bounce 0"
            + " | line 00f0ff lit fcee0a icon 00f0ff glass 1b1d1f | size 100 round 33 width 30 shape 0 | give 0 edge 0 glitch 0";
    static final String GLASS = "glass | blur 44 dim 55 see 60 rim 75 bend 46 tint 45 glow 16 strip 100 fade 120 mirror 0 | sweep 100 press 100 melt 100 arrive 50 speed 100 bounce 0"
            + " | line 00f0ff lit fcee0a icon 00f0ff glass 1b1d1f | size 100 round 33 width 30 shape 0 | give 56 edge 0 glitch 0";
    static final String CLEAR = "clear | blur 30 dim 50 see 80 rim 100 bend 64 tint 30 glow 26 strip 100 fade 120 mirror 0 | sweep 100 press 100 melt 100 arrive 50 speed 100 bounce 0"
            + " | line 00f0ff lit fcee0a icon 00f0ff glass 1b1d1f | size 100 round 33 width 30 shape 0 | give 56 edge 0 glitch 0";
    /** Lines as people have them: from before the strip's length and the movements had words, and from before size, shape and give had some. */
    static final String OLD = "glass | blur 44 dim 55 see 60 rim 75 bend 46 tint 45 glow 16 strip 100 | line 00f0ff lit fcee0a icon 00f0ff glass 1b1d1f";
    static final String NEW = "glass | blur 44 dim 55 see 60 rim 75 bend 46 tint 45 glow 16 strip 100 fade 120 mirror 0 | sweep 100 press 100 melt 100 arrive 50 speed 100 bounce 0"
            + " | line 00f0ff lit fcee0a icon 00f0ff glass 1b1d1f";
    static final int NUMBERS = 23, WORDS = NUMBERS + 4 + 1;

    static int failed, checked;
    private static String where = "";

    static void same(String what, Object is, Object should) {
        checked++;
        if (is == null ? should == null : is.equals(should)) return;
        if (failed++ < 60) System.out.println("WRONG" + where + "  " + what + "\n    is      " + is + "\n    should  " + should);
    }
    static void yes(String what, boolean is) { same(what, is, true); }
    static void color(String what, int is, int should) { same(what, String.format(Locale.ROOT, "%08X", is), String.format(Locale.ROOT, "%08X", should)); }
    static void near(String what, float is, double should, double by) { if (Math.abs(is - should) > by || Float.isNaN(is)) same(what, is, (float) should); else checked++; }

    static void end(String name) {
        System.out.println(name + ": " + checked + " checks, " + (failed == 0 ? "all fine" : failed + " WRONG"));
        System.exit(failed == 0 ? 0 : 1);
    }

    public static void main(String[] a) throws Exception {
        if (a.length > 0) constants(new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8"));
        card();
        pane();
        ink();
        soft();
        drawn();
        gloss(new Random(22));
        wild(new Random(5));
        foot();
        // a phone in Turkish makes another letter of a big I, one in Arabic or Persian writes other digits
        for (String l : new String[] {"en-US", "tr-TR", "ar-EG", "fa-IR"}) {
            Locale.setDefault(Locale.forLanguageTag(l));
            where = "  (" + l + ")";
            frozen();
            original();
            glass();
            other();
            sets();
            there(new Random(l.hashCode()));
            pages();
            custom();
            broken();
            several();
            talk();
            cut(new Random(13));
            names(new Random(7));
            own(new Random(9));
            noise(new Random(11));
            frozen();                       // and nothing of the above has changed them
        }
        end("SkinTest");
    }

    // ---- values

    private static void frozen() {
        String[] line = {TODAY, GLASS, CLEAR};
        float[][] hidden = {{1, 0, 1, 1, 0, 0}, {.62f, .6f, 1.25f, 1.35f, .75f, .35f}, {.62f, .8f, 1.45f, 1.5f, 1, .5f}};         // own, see, curve, colourful, polish, gloss
        for (int b = 0; b < 3; b++) {
            Skin s = Skin.of(b);
            same("line of look " + b, s.toString(), line[b]);
            same("hidden values of look " + b, Arrays.toString(new float[] {s.own, s.see, s.curve, s.colourful, s.polish, s.gloss}), Arrays.toString(hidden[b]));
            for (int k = 0; k < NUMBERS; k++) yes("within its range: " + b + ", " + k, s.get(k) >= Skin.MIN[k] && s.get(k) <= Skin.MAX[k]);
        }
        // a narrower range would change old lines too
        same("smallest", Arrays.toString(Skin.MIN), "[0, 0, 0, 0, 0, 0, 0, 0, 20, 0, 0, 0, 0, 0, 50, 0, 75, 0, 0, 0, 0, 0, 0]");
        same("largest", Arrays.toString(Skin.MAX), "[110, 100, 100, 150, 120, 100, 80, 100, 240, 1, 200, 200, 200, 100, 200, 100, 115, 60, 60, 4, 80, 100, 2]");
    }

    /** The first version of the app, number by number. */
    private static void original() {
        Skin s = Skin.of(Skin.TODAY);
        color("line", s.line, 0xFF00F0FF);
        color("lit", s.lit, 0xFFFCEE0A);
        color("icon", s.icon, 0xFF00F0FF);
        color("body", s.body, 0xFF1B1D1F);
        color("between", s.between, 0xFF323435);
        color("ring", s.ring, 0xFF3E6C70);
        color("none", s.none, 0xFF275358);
        color("onLit", s.onLit, 0xD8000000);
        color("title", s.title, 0xDDFFFFFF);
        color("text", s.text, 0xD8FFFFFF);
        color("soft", s.soft, 0xB2FFFFFF);
        color("track", s.track, 0x1EFFFFFF);
        color("groove", s.groove, 0x1EFFFFFF);
        color("press", s.press, 0x30FFFFFF);
        color("pressCard", s.pressCard, 0x18FFFFFF);
        color("plain", s.plain, 0xFFFFFFFF);
        color("foot", s.foot, 0xFF00F0FF);
        for (int d = 0; d <= 100; d++) color("foot stays cyan at darkness " + d, s.with(Skin.DIM, d).foot, 0xFF00F0FF);
        same("dark", s.dark, .62f);
        same("cover", s.cover, 1f);
        same("floating", s.floating, 1f);
        same("width", s.width, 3f);
        same("ringWidth", s.ringWidth, 3f);
        same("round", s.round, 33f);
        same("give", s.give, 0f);
        same("radius", s.radius, 0);
        same("sigma", s.sigma, 0f);
        same("pace", s.pace, 1f);
        same("damping", s.damping, 1f);
        yes("not glassy", !s.glassy);
        yes("the original's colours", s.original && !s.paint(Skin.BODY, 0x1B1D20).original);
        for (float b = 0; b <= 1; b += .25f) {
            color("card", s.card(b), 0xFF1B1D1F);
            color("over", s.over(b), 0xFF1B1D1F);
            color("disc", s.disc(b), 0xFF1B1D1F);
            for (int on = Skin.CARD; on <= Skin.REAR; on++) {
                color("over a coloured app", s.shown(on, b, 1 - b, .3f), 0xFF1B1D1F);
                color("in the cover's colour", s.shown(on, 0xFFABCDEF, b, 1 - b, .3f), 0xFFABCDEF);
                same("nothing comes through", s.through(on, b), 0f);
                color("paint", s.pane(on, b), 0xFF1B1D1F);
            }
        }
        // glass values do nothing in a look without glass
        Skin t = s;
        for (int k : new int[] {Skin.BLUR, Skin.SEE, Skin.RIM, Skin.BEND, Skin.TINT, Skin.GLOW}) t = t.with(k, Skin.MAX[k]);
        same("cover without glass", t.cover + " " + t.floating + " " + t.see + " " + t.tile + " " + t.lift, "1.0 1.0 0.0 0.0 0.0");
        color("tile without glass", t.disc(1), 0xFF1B1D1F);
        color("title without glass", t.title, 0xDDFFFFFF);
        same("radius without glass", t.radius, 0);
        same("sigma without glass", t.sigma, 0f);
        color("text without glass", t.soft, 0xB2FFFFFF);
        color("track without glass", t.track, 0x1EFFFFFF);
        color("groove without glass", t.groove, 0x1EFFFFFF);
    }

    /** The same against Look.java itself, which goes on holding them for the app's own pages. */
    private static void constants(String look) {
        Skin s = Skin.of(Skin.TODAY);
        Object[][] all = {{"CYAN", s.line}, {"CYAN", s.icon}, {"YELLOW", s.lit}, {"PANEL", s.body}, {"BETWEEN", s.between}, {"TEXT", s.text}, {"STATUS", s.soft}, {"TILE_RING", s.ring},
                {"TILE_ICON_ON", s.onLit}, {"TILE_ICON_NONE", s.none}, {"TRACK", s.track}, {"TRACK", s.groove}, {"PRESS", s.press}, {"NOTE_TITLE", s.title}, {"NOTE_TEXT", s.soft}};
        for (Object[] c : all) {
            Matcher m = Pattern.compile("\\b" + c[0] + " = 0x([0-9A-F]{8})").matcher(look);
            if (m.find()) color("Look." + c[0], (int) c[1], (int) Long.parseLong(m.group(1), 16));
            else same("Look." + c[0], "not found", "a number");
        }
    }

    private static void glass() {
        Skin s = Skin.of(Skin.GLASS), c = Skin.of(Skin.CLEAR);
        yes("glassy", s.glassy && c.glassy);
        near("cover", s.cover, .7333, .0001);
        near("cover of clear", c.cover, .6735, .0001);
        near("cover at 100", s.with(Skin.SEE, 100).cover, .5556, .0001);
        near("floating", s.floating, .7846, .0001);
        near("floating of clear", c.floating, .7383, .0001);
        same("nothing comes through", s.with(Skin.SEE, 0).cover + " " + s.with(Skin.SEE, 0).floating, "1.0 1.0");
        same("radius", s.radius, 102);
        same("radius at its end", s.with(Skin.BLUR, 110).radius, 250);
        same("sigma", s.sigma, 44f);
        // softness and radius as measured on the owner's phone, there and back
        float[][] seen = {{0, 0}, {4.3f, 8}, {7.8f, 16}, {10.7f, 24}, {44, 102}, {91, 250}};
        for (float[] v : seen) {
            same("radius for " + v[0], Skin.radius(v[0]), (int) v[1]);
            near("softness of " + v[1], Skin.softness(v[1]), v[0], .15);
        }
        same("pop-ups and the charging picture", Skin.of(Skin.GLASS).brief + " " + Skin.of(Skin.CLEAR).brief + " " + Skin.of(Skin.TODAY).brief, "77 52 0");
        for (int r : new int[] {77, 102}) same("the look \"glass\" as in version 1.1, on both screens", Skin.softness(r) + "", .43f * r + "");
        same("never more", Skin.radius(110) + " " + Skin.softness(400), "250 91.0");
        for (int v = 1; v <= 91; v++) {
            yes("more is more, at " + v, Skin.radius(v) > Skin.radius(v - 1));
            near("there and back, " + v, Skin.softness(Skin.radius(v)), v, .3);
            same("the look says the same, " + v, s.with(Skin.BLUR, v).radius, Skin.radius(v));
        }
        same("arrive", s.arrive, .6f);
        for (int v = 0; v <= 100; v++) near("arrive at " + v + ", as on the page with the first drafts", s.with(Skin.ARRIVE, v).arrive, .25 + .7 * v / 100, .0001);
        same("faster", s.with(Skin.SPEED, 200).pace, 2f);
        near("swing", s.with(Skin.BOUNCE, 100).damping, .4, .0001);
        same("give in the 8T's pixels", s.give, 42f);
        same("share", s.with(Skin.SWEEP, 150).share(Skin.SWEEP), 1.5f);
        color("film", s.film, 0xFF00A1AB);
        color("halo", s.halo, 0xF2289AA3);         // as version 1.1 has it; the formula alone gives A2
        near("ring of a tile", s.ringWidth, 2.4, .0001);
        near("tile", s.tile, .108, .0001);
        near("lift", s.lift, .0485, .0001);
        near("tile at 100", s.with(Skin.TINT, 100).tile, .24, .0001);
        near("lift at 100", s.with(Skin.TINT, 100).lift, .065, .0001);
        near("lift at 1", s.with(Skin.TINT, 1).lift, .0353, .0001);
        // the three areas that can be glass, each by its own number: background, cards, tiles
        Skin off = s.with(Skin.TINT, 0);
        near("no colour, no glass", off.lift + off.tile, 0, 0);
        for (float v = 0; v <= 1; v += .25f) same("there is the card, over " + v, off.disc(v), off.card(v));
        Skin solid = s.with(Skin.SEE, 0);
        same("a solid card", solid.card(1), solid.card(0));
        yes("with clear tiles on it", Skin.ratio(solid.disc(1), solid.disc(0)) > 1.4 && solid.disc(1) == s.with(Skin.SEE, 40).disc(1));
        for (int k = 1; k < 3; k++) {
            Skin sharp = Skin.of(k).with(Skin.BLUR, 0);
            yes("sharp between the cards and soft in them", sharp.sharp && sharp.sigma == Skin.of(k).sigma && sharp.radius == Skin.of(k).radius && !Skin.of(k).with(Skin.BLUR, 1).sharp);
        }
        yes("without glass nothing of it counts", !Skin.of(Skin.TODAY).sharp && Skin.of(Skin.TODAY).radius == 0);
        // where the phone makes no glass: the look without it
        Skin flat = c.with(Skin.DIM, 40).with(Skin.WIDTH, 12).with(Skin.SHAPE, 3).paint(Skin.SETS[2]).flat(), plain = Skin.of(Skin.TODAY).with(Skin.DIM, 40).with(Skin.WIDTH, 12).with(Skin.SHAPE, 3).paint(Skin.SETS[2]);
        yes("nothing of the glass is left in it", !flat.glassy && flat.see == 0 && flat.radius == 0 && flat.own(Skin.TILE) == 1 && flat.lift == 0 && flat.cover == 1);
        same("the colours of its writing", flat.title + " " + flat.soft + " " + flat.track + " " + flat.groove + " " + flat.none + " " + flat.between + " " + flat.foot + " " + flat.ringWidth + " " + flat.dark, plain.title + " " + plain.soft + " " + plain.track + " " + plain.groove + " " + plain.none + " " + plain.between + " " + plain.foot + " " + plain.ringWidth + " " + plain.dark);
        yes("a look without glass stays itself", plain.flat() == plain);
        yes("it still moves as the look it is, and one without glass as in version 1.0", flat.flows && !plain.flows && !flat.equals(plain) && flat.with(Skin.DIM, 41).get(Skin.DIM) == 41 && c.flows && flat.equals(c.with(Skin.DIM, 40).with(Skin.WIDTH, 12).with(Skin.SHAPE, 3).paint(Skin.SETS[2]).flat()));
        for (int k = 1; k < 3; k++) for (int[] set : Skin.SETS) yes("a colour that can be read stays as it was chosen", java.util.Arrays.equals(colours(Skin.of(k).paint(set).flat()), colours(Skin.of(Skin.TODAY).paint(set))));
        for (int light : new int[] {0xFFFFFF, 0xF2F4F6, 0xE0E0E0}) {
            Skin pale = s.paint(Skin.BODY, light).flat();
            yes("the date can be read on a light card", pale.contrast(pale.icon, Skin.CARD, 1) >= 4.4);
            yes("what is lit too, and filled it keeps its colour", pale.contrast(pale.solid(Skin.LIT, Skin.CARD), Skin.CARD, 1) >= 2.9 && pale.face() == (0xFF000000 | s.colour(Skin.LIT)));
            yes("card and outline stay", pale.body == (0xFF000000 | light) && pale.colour(Skin.LINE) == s.colour(Skin.LINE));
            Skin own = Skin.of(Skin.TODAY).paint(Skin.BODY, light);
            yes("chosen without glass it is drawn as it is", own.icon == (0xFF000000 | s.colour(Skin.ICON)) && own.flat() == own);
        }
        color("none", s.none, 0x7300F0FF);
        color("between", s.between, 0x21FFFFFF);
        for (Skin g : new Skin[] {s, c, s.with(Skin.SEE, 0), c.with(Skin.SEE, 100).with(Skin.DIM, 0)}) {
            color("title", g.title, 0xEDFFFFFF);
            color("soft", g.soft, g.get(Skin.SEE) == 100 ? 0xD8FFFFFF : 0xD1FFFFFF);
            color("groove", g.groove, 0x4EFFFFFF);
            color("track", g.track, 0x29FFFFFF);
            color("text", g.text, 0xD8FFFFFF);
            color("press", g.press, 0x30FFFFFF);
        }
        // thin, but never gone
        same("ring without an outline", s.with(Skin.WIDTH, 0).ringWidth, 2f);
        same("no outline", s.with(Skin.WIDTH, 0).width, 0f);
        // the other colour sets
        color("ring of red", Skin.of(Skin.TODAY).paint(Skin.LINE, 0xFF3148).paint(Skin.BODY, 0x1F1416).ring, 0xFF704348);
        color("ring of green", Skin.of(Skin.TODAY).paint(Skin.LINE, 0x2BFF88).paint(Skin.BODY, 0x141F19).ring, 0xFF427056);
        color("film of another colour", s.paint(Skin.ICON, 0xFF0000).film, 0xFFAB0000);
        // what stands on a light card is black, on a dark switch white
        Skin w = s.paint(Skin.BODY, 0xFFFFFF);
        color("light glass", w.plain, 0xFF000000);
        color("light glass, title", w.title, 0xED000000);
        color("light glass, soft", w.soft, 0xD1000000);
        color("light glass, groove", w.groove, 0x4E000000);
        color("light glass, line", w.between, 0x21000000);
        Skin q = w.on(Skin.TODAY);
        color("light card", q.plain, 0xFF000000);
        color("light card, line", q.between, 0xFFE6E6E6);
        color("dark switch", s.paint(Skin.LIT, 0x202080).onLit, 0xD8FFFFFF);
        // without glass these two lie on the darkened app itself: a colour too dark for it gives way to white
        color("foot of a dark colour", Skin.of(Skin.TODAY).paint(Skin.ICON, 0x8020C0).foot, 0xFFFFFFFF);
        color("foot of a light colour", Skin.of(Skin.TODAY).paint(Skin.ICON, 0xFFE0E0).foot, 0xFFFFE0E0);
        color("foot on glass", s.paint(Skin.ICON, 0x8020C0).foot, 0xFF8020C0);
        near("black on white", Skin.ratio(0xFF000000, 0xFFFFFFFF), 21, .001);
        near("the original's own", Skin.of(Skin.TODAY).contrast(0xFF00F0FF, Skin.APP, 1), 4.40, .02);
    }

    /** From one look to another. */
    private static void other() {
        Skin mine = Skin.of(Skin.CLEAR);
        for (int k = 0; k < NUMBERS; k++) mine = mine.with(k, (Skin.MIN[k] + Skin.MAX[k] + 1) / 2);
        for (int k = 0; k < 4; k++) mine = mine.paint(k, 0xFF102030 + k);
        for (int k = 0; k < 4; k++) same("colour " + k, mine.colour(k), 0x102030 + k);
        for (int b = 0; b < 3; b++) {
            Skin s = mine.on(b), p = Skin.of(b);
            same("base", s.base, b);
            for (int k = 0; k < NUMBERS; k++) same("preset " + b + ", number " + k, s.get(k), k >= Skin.SIZE && k <= Skin.SHAPE || k >= Skin.STRIP && k <= Skin.MIRROR ? mine.get(k) : p.get(k));
            for (int k = 0; k < 4; k++) same("preset " + b + ", colour " + k, s.colour(k), mine.colour(k));
            yes("glass and movement as it started", !s.differs(p, Skin.BLUR, Skin.GLOW) && !s.differs(p, Skin.SWEEP, Skin.BOUNCE) && !s.differs(p, Skin.GIVE, Skin.GLITCH));
            yes("the rest not", s.differs(p, Skin.SIZE, Skin.SHAPE) && s.differs(p, Skin.STRIP, Skin.STRIP) && s.differs(p, Skin.FADE, Skin.FADE) && s.differs(p, Skin.MIRROR, Skin.MIRROR));
            yes("a strip that somebody has switched on is there in every look", p.get(Skin.STRIP) == 100 && Skin.of(Skin.GLASS).on(b).get(Skin.STRIP) == 100);
            // the line of the first drafts for the plain look says 0
            same("a strip of no strength does not go from look to look", mine.with(Skin.STRIP, 0).on(b), s.with(Skin.STRIP, 100));
            same("one of hardly any does", mine.with(Skin.STRIP, 1).on(b), s.with(Skin.STRIP, 1));
        }
        // "Reset" goes back to the look it came from, whichever that was
        Skin from = Skin.of(Skin.GLASS).with(Skin.SEE, 33).with(Skin.PRESS, 10).with(Skin.ROUND, 7).paint(Skin.LINE, 0xFF0000);
        int[][] part = {{Skin.BLUR, Skin.GLOW}, {Skin.STRIP, Skin.MIRROR}, {Skin.SWEEP, Skin.BOUNCE}, {Skin.SIZE, Skin.SHAPE}, {Skin.GIVE, Skin.GLITCH}, {Skin.PRESS, Skin.PRESS}, {0, NUMBERS - 1}};
        for (int[] q : part) {
            Skin s = mine.reset(from, q[0], q[1]);
            for (int k = 0; k < NUMBERS; k++) same("reset " + q[0] + ".." + q[1] + ", number " + k, s.get(k), k >= q[0] && k <= q[1] ? from.get(k) : mine.get(k));
            same("the kind of glass goes with its numbers only", s.base, q[0] == Skin.BLUR ? Skin.GLASS : Skin.CLEAR);
            yes("reset", mine.differs(from, q[0], q[1]) && !s.differs(from, q[0], q[1]));
        }
        same("reset everything", mine.reset(from, 0, NUMBERS - 1).paint(from.colours()), from);
        yes("another kind of glass is another glass, whatever the numbers", Skin.read(GLASS.replace("glass |", "clear |"), mine).skin.differs(Skin.of(1), Skin.BLUR, Skin.GLOW));
        yes("but no other movement", !Skin.read(GLASS.replace("glass |", "clear |"), mine).skin.differs(Skin.of(1), Skin.SWEEP, Skin.BOUNCE));
        for (int k = 0; k < NUMBERS; k++) {
            same("not below, " + k, mine.with(k, Integer.MIN_VALUE).get(k), Skin.MIN[k]);
            same("not above, " + k, mine.with(k, Integer.MAX_VALUE).get(k), Skin.MAX[k]);
        }
        yes("equal", Skin.of(1).equals(Skin.of(1)) && Skin.of(1).hashCode() == Skin.of(1).hashCode() && !Skin.of(1).equals(Skin.of(2)) && !Skin.of(1).equals(null));
        yes("not equal", !Skin.of(1).equals(Skin.of(1).with(Skin.GLITCH, 1)) && !Skin.of(1).equals(Skin.of(1).paint(Skin.LIT, 1)));
        yes("the same numbers under another word are another look", !Skin.read(GLASS.replace("glass |", "clear |"), mine).skin.equals(Skin.of(1)));
    }

    /** Ready colours. Whoever changes them changes what the page offers, not what somebody has chosen. */
    private static void sets() {
        same("sets", Arrays.deepToString(Skin.SETS), Arrays.deepToString(new int[][] {{0x00F0FF, 0xFCEE0A, 0x00F0FF, 0x1B1D1F}, {0xFF3148, 0xFF3148, 0xFF6B78, 0x1F1416}, {0x2BFF88, 0xC6FF3D, 0x2BFF88, 0x141F19}, {0xB25CFF, 0xFCEE0A, 0xCF9BFF, 0x1A1524}, {0xDFE9F2, 0xFFFFFF, 0xDFE9F2, 0x1C2026}}));
        for (int b = 0; b < 3; b++) for (int[] c : Skin.SETS) {
            Skin s = Skin.of(b).paint(c);
            same("all four", Arrays.toString(s.colours()), Arrays.toString(c));
            same("one by one", s, Skin.of(b).paint(0, c[0]).paint(1, c[1]).paint(2, c[2]).paint(3, c[3]));
            yes("nothing but colours", !s.differs(Skin.of(b), 0, NUMBERS - 1));
            // as Android hands colours out, with the opacity in front
            Skin o = Skin.of(b).paint(new int[] {0xFF000000 | c[0], 0xFF000000 | c[1], 0x80000000 | c[2], 0xFF000000 | c[3]});
            same("without their opacity", o, s);
            yes("the same colours in it", o.original == s.original && o.film == s.film && o.halo == s.halo && o.ring == s.ring && o.none == s.none && o.foot == s.foot);
            color("text on all of them is white", s.plain, 0xFFFFFFFF);
        }
        int[] c = Skin.of(1).colours();
        c[0] = 1;
        same("a copy", Skin.of(1).colour(0), 0x00F0FF);
        int was = Skin.SETS[0][Skin.ICON];
        Skin.SETS[0][Skin.ICON] = 0xFF0000;
        color("whoever writes into a set does not change the original", Skin.of(1).icon, 0xFF00F0FF);
        yes("which stays the original", Skin.of(1).original && !Skin.of(1).paint(Skin.SETS[0]).original);
        Skin.SETS[0][Skin.ICON] = was;
    }

    // ---- what shows through a card, worked out once more: the formula of the approved page and its numbers, written down here a second time and on purpose

    /** Glass and clear: curve and colourfulness. */
    private static final double[] BEND = {0, 1.25, 1.45}, RICH = {1, 1.35, 1.5};
    /** Card, pane, tile, music, front window, windows behind it: share of the own colour, and by how much see and the curve are multiplied. */
    private static final double[][] ON = {{.62, 1, 1}, {.78, .92, 1.25}, {.62, 1.12, 1.75}, {.8, 1, 1}, {.5, .92, 1.25}, {.5, .736, 1.25}};

    /** Red, green and blue, 0..255 and not rounded, of glass with this colour over that. */
    private static double[] page(int look, int on, int body, int icon, double see, double tint, double... behind) {
        // a tile without any colour is no glass of its own: there lies the card. One that has some stays clear, however solid the card is
        if (on == Skin.TILE && tint == 0) on = Skin.CARD;
        if (on == Skin.TILE) see = Math.max(40, see);
        double light = .2126 * behind[0] + .7152 * behind[1] + .0722 * behind[2], through = see / 100 * ON[on][1] / (1 + BEND[look] * ON[on][2] * light);
        double[] o = new double[3];
        for (int k = 0; k < 3; k++) {
            o[k] = ON[on][0] * (body >> 16 - 8 * k & 255) / 255 + through * Math.max(0, light + RICH[look] * (behind[k] - light));
            if (on == Skin.TILE) o[k] = o[k] * (1 - .24 * tint / 100) + .67 * (icon >> 16 - 8 * k & 255) / 255 * .24 * tint / 100 + (.035 + .03 * tint / 100) * (k == 0 ? .85 : 1);
            o[k] = 255 * Math.min(1, o[k]);
        }
        return o;
    }

    /** Rounded as it should be; where it lies in the middle between two levels either will do. */
    private static void level(String what, int is, double[] should) {
        boolean fine = is >>> 24 == 255;
        for (int k = 0; k < 3; k++) fine &= Math.abs((is >> 16 - 8 * k & 255) - should[k]) < .5001;
        if (fine) checked++;
        else same(what, String.format(Locale.ROOT, "%08X", is), String.format(Locale.ROOT, "%.3f %.3f %.3f", should[0], should[1], should[2]));
    }

    private static void card() {
        // the numbers of the decision as they are, one by one
        Skin g = Skin.of(Skin.GLASS), c = Skin.of(Skin.CLEAR);
        for (Skin s : new Skin[] {g, c}) for (int on = 0; on < ON.length; on++) {
            near("own of " + on, s.own(on), ON[on][0], .00001);
            near("see of " + on, s.see(on), (s == g ? .6 : .8) * ON[on][1], .00001);
            near("curve of " + on, s.curve(on), (s == g ? 1.25 : 1.45) * ON[on][2], .00001);
        }
        color("Glass over a white app", g.card(1), 0xFF555657);
        color("Glass over a black app", g.card(0), 0xFF111213);
        color("Clear over a white app", c.card(1), 0xFF646566);
        color("a pop-up over a white app", g.over(1), 0xFF4C4E4F);
        color("a tile over a white app", g.disc(1), 0xFF495E60);
        color("Glass over a green app", g.shown(Skin.CARD, 0, 1, 0), 0xFF116B13);
        near("over a white app, .2667 of it", g.through(1), .6 / 2.25, .00001);
        near("over a black one, all of see", g.through(0), .6, .00001);
        near("where something moves", g.through(.35f), .6 / 1.4375, .00001);
        same("not beyond white and black", g.through(3) + " " + g.through(-1), g.through(1) + " " + g.through(0));
        for (int look = 1; look < 3; look++) for (int see = 0; see <= 100; see++) {
            Skin s = Skin.of(look).with(Skin.SEE, see).with(Skin.DIM, see * 37 % 101).with(Skin.TINT, see * 53 % 101);
            int tint = s.get(Skin.TINT), body = see % 3 == 0 ? 0x1B1D1F : see % 3 == 1 ? 0x4D4D4D : 0xDFE9F2, icon = see % 2 == 0 ? 0x00F0FF : 0xFFD1D5;
            s = s.paint(Skin.BODY, body).paint(Skin.ICON, icon);
            for (int b = 0; b <= 50; b++) {
                double v = b / 50.;
                String what = " at see " + see + " in look " + look + " over " + v;
                level("card" + what, s.card((float) v), page(look, Skin.CARD, body, icon, see, tint, v, v, v));
                level("over" + what, s.over((float) v), page(look, Skin.PANE, body, icon, see, tint, v, v, v));
                level("disc" + what, s.disc((float) v), page(look, Skin.TILE, body, icon, see, tint, v, v, v));
                near("through" + what, s.through((float) v), see / 100. / (1 + BEND[look] * v), .00001);
            }
            for (int on = 0; on < ON.length; on++) for (int r = 0; r <= 4; r++) for (int q = 0; q <= 4; q++) for (int b = 0; b <= 4; b++) {
                String what = on + " at see " + see + " in look " + look + " over " + r + q + b;
                level("on " + what, s.shown(on, r / 4f, q / 4f, b / 4f), page(look, on, body, icon, see, tint, r / 4., q / 4., b / 4.));
                level("with another colour, on " + what, s.shown(on, 0xFF8A3C10, r / 4f, q / 4f, b / 4f), page(look, on, 0x8A3C10, icon, see, tint, r / 4., q / 4., b / 4.));
            }
        }
        // the panel's darkness lies between the cards, not in them
        for (int dim = 0; dim <= 100; dim += 10) for (float b = 0; b <= 1; b += .25f) {
            Skin s = c.with(Skin.DIM, dim);
            same("darkness " + dim, s.card(b) + " " + s.over(b) + " " + s.disc(b), c.card(b) + " " + c.over(b) + " " + c.disc(b));
            int v = Math.round(255 * b * (1 - dim / 100f));
            yes("but on the app itself", apart(s.shown(Skin.APP, b, b, b), v * 0x010101) <= 1);
        }
    }

    /** Painted over a screen as bright as was thought, it comes out as it says. And with the glass gone it is the card's own colour. */
    private static void pane() {
        for (int look = 0; look < 3; look++) for (int body : new int[] {0x1B1D1F, 0x000000, 0x4D4D4D, 0xFF3148, 0xDFE9F2, 0xFFFFFF}) for (int see = 0; see <= 100; see += 5) for (int on = Skin.CARD; on <= Skin.REAR; on++) {
            Skin s = Skin.of(look).with(Skin.SEE, see).with(Skin.TINT, see).paint(Skin.BODY, body);
            for (int b = 0; b <= 255; b += 51) {
                int paint = s.pane(on, b / 255f), shown = s.shown(on, b / 255f, b / 255f, b / 255f), laid = laid(paint, b);
                int bare = s.shown(on, 0, 0, 0), lightest = Math.max(bare >> 16 & 255, Math.max(bare >> 8 & 255, bare & 255)), lost = Math.max(0, lightest - (paint >>> 24));     // no paint is lighter than its opacity
                yes("paint " + Skin.hex(body) + " on " + on + " at " + see + " over " + b + " in look " + look, apart(laid, shown) <= 1 + lost);
                if (b == 255 && (on == Skin.CARD && see <= 85 || on == Skin.PANE && see <= 60 || body == 0x1B1D1F)) same("in full where nothing is known: " + Skin.hex(body) + " on " + on + " at " + see, lost, 0);
            }
            same("nothing is known", s.pane(on), s.pane(on, 1));
        }
        // a very clear tile over something dark: more than all of it comes through, and there is no less than no opacity
        for (int look = 1; look < 3; look++) for (int see = 85; see <= 100; see++) for (int tint : new int[] {1, 30}) for (int on = Skin.CARD; on <= Skin.REAR; on++) for (int b = 0; b <= 255; b += 5) {
            Skin s = Skin.of(look).with(Skin.SEE, see).with(Skin.TINT, tint);
            double through = see / 100. * ON[on][1] / (1 + BEND[look] * ON[on][2] * b / 255) * (on == Skin.TILE ? 1 - .24 * tint / 100 : 1);
            int paint = s.pane(on, b / 255f), shown = s.shown(on, b / 255f, b / 255f, b / 255f);
            String what = " of " + on + " at see " + see + ", tint " + tint + " over " + b + " in look " + look;
            near("opacity" + what, paint >>> 24, 255 * Math.max(0, 1 - through), .501);
            for (int k = 0; k <= 16; k += 8) yes("not lighter than it should be" + what, (laid(paint, b) >> k & 255) <= (shown >> k & 255) + 1);
        }
        Skin s = Skin.of(Skin.GLASS);
        // the music card with the colour of a cover, not with the cards'
        for (int cover : new int[] {0x412D2F, 0x9A9A9A, 0xE0C040}) for (int b = 0; b <= 255; b += 51) {
            float light = b / 255f;
            int shown = s.shown(Skin.MUSIC, cover, light, light, light), paint = s.pane(Skin.MUSIC, cover, light), bare = s.shown(Skin.MUSIC, cover, 0, 0, 0);
            int lost = Math.max(0, Math.max(bare >> 16 & 255, Math.max(bare >> 8 & 255, bare & 255)) - (paint >>> 24));
            yes("the music card with " + Skin.hex(cover) + " over " + b, apart(laid(paint, b), shown) <= 1 + lost && (b < 255 || lost == 0));
            near("white on it, " + Skin.hex(cover) + " over " + b, s.contrast(0xFFFFFFFF, Skin.MUSIC, cover, light), Skin.ratio(0xFFFFFFFF, shown), .15);
            same("without a colour it is the cards', over " + b, s.pane(Skin.MUSIC, light) + " " + s.contrast(-1, Skin.MUSIC, light), s.pane(Skin.MUSIC, s.body, light) + " " + s.contrast(-1, Skin.MUSIC, s.body, light));
        }
        near("white on a grey cover", s.contrast(0xFFFFFFFF, Skin.MUSIC, 0x9A9A9A, 1), 1.84, .01);
        near("on a yellow one", s.contrast(0xFFFFFFFF, Skin.MUSIC, 0xE0C040, 1), 1.34, .01);
        near("on a dark one", s.contrast(0xFFFFFFFF, Skin.MUSIC, 0x412D2F, 1), 5.27, .02);
        for (Skin t : new Skin[] {s, Skin.of(Skin.CLEAR), Skin.of(Skin.TODAY)}) {
            same("cover", t.pane(Skin.CARD) >>> 24, Math.round(255 * t.cover));
            same("floating", t.pane(Skin.PANE) >>> 24, Math.round(255 * t.floating));
        }
        color("Glass", s.pane(Skin.CARD), 0xBB17191A);
        color("solid", s.with(Skin.SEE, 0).pane(Skin.CARD), 0xFF111213);
    }

    /** The colour of the text: the better of white and black for the grey one, in the panel and on what floats, over a white app and over a black one. White as long as it can be read. */
    private static void ink() {
        int[] step = {0, 0x33, 0x66, 0x80, 0x99, 0xB4, 0xCC, 0xF4, 0xFF};
        for (int b = 0; b < 3; b++) for (int see = b == 0 ? 100 : 0; see <= 100; see += 20) for (int dim = 0; dim <= 100; dim += 25) for (int r : step) for (int g : step) for (int v : step) {
            Skin s = Skin.of(b).with(Skin.SEE, see).with(Skin.DIM, dim).paint(Skin.BODY, r << 16 | g << 8 | v);
            int strong = b == 0 ? 0xB2000000 : 0xD1000000;
            float white = weakest(s, strong | 0xFFFFFF), black = weakest(s, strong);
            if (Math.abs(white - black) < .0001) continue;
            String what = Skin.hex(s.body) + " at " + see + ", " + dim + " in look " + b + ", white " + white + ", black " + black;
            yes("white or black: " + what, (s.plain == 0xFFFFFFFF || s.plain == 0xFF000000) && (s.soft & 0xFFFFFF) == (s.plain & 0xFFFFFF) && (s.title & 0xFFFFFF) == (s.plain & 0xFFFFFF) && (s.text & 0xFFFFFF) == (s.plain & 0xFFFFFF));
            same("the better of the two, " + what, s.plain == 0xFFFFFFFF, white >= black);
            yes("white stays where it can be read, " + what, white < 4.45f || s.plain == 0xFFFFFFFF);
        }
        // colours somebody may really take, without glass and with it
        Object[][] all = {{0, 0, 62, 0x00B4FF}, {0, 0, 62, 0x29B44A}, {0, 0, 62, 0xFF8000}, {1, 90, 55, 0xF4F4F4}, {1, 100, 55, 0xF4F4F4}, {1, 60, 55, 0xFFFFFF}, {2, 80, 50, 0xDFE9F2}};
        for (Object[] a : all) {
            Skin s = Skin.of((int) a[0]).with(Skin.SEE, (int) a[1]).with(Skin.DIM, (int) a[2]).paint(Skin.BODY, (int) a[3]);
            color("black on " + Skin.hex(s.body), s.plain, 0xFF000000);
            yes("and no white that nobody sees on " + Skin.hex(s.body), weakest(s, s.soft) > 1.4 * weakest(s, s.soft | 0xFFFFFF));
            same("darkness does not count inside a card", s.with(Skin.DIM, 0).plain + " " + s.with(Skin.DIM, 100).plain, s.plain + " " + s.plain);
        }
        for (int c : new int[] {0x00B4FF, 0x29B44A, 0xFF8000}) yes("grey text on " + Skin.hex(c), weakest(Skin.of(Skin.TODAY).paint(Skin.BODY, c), Skin.of(Skin.TODAY).paint(Skin.BODY, c).soft) >= 4.45f);
    }

    /** The grey text of messages has the page's strength, and up to that of the names of tiles where it could not be read over a white app otherwise. */
    private static void soft() {
        String[] is = new String[3];
        for (int b = 0; b < 3; b++) {
            is[b] = "";
            for (int[] c : Skin.SETS) is[b] += Skin.hex(Skin.of(b).paint(c).soft >>> 24) + " ";
        }
        same("of all sets in all looks", String.join("/ ", is), "0000b2 0000b2 0000b2 0000b2 0000b2 / 0000d1 0000d1 0000d1 0000d1 0000d1 / 0000d1 0000d1 0000d1 0000d1 0000d4 ");
        for (int look = 1; look < 3; look++) for (int body : new int[] {0x1B1D1F, 0x1C2026, 0x4D4D4D, 0xF4F4F4}) for (int see = 0, last = 0; see <= 100; see++) {
            Skin s = Skin.of(look).with(Skin.SEE, see).paint(Skin.BODY, body);
            int a = s.soft >>> 24, ink = s.soft & 0xFFFFFF;
            float has = weakest(s, s.soft);
            String what = "grey text on " + Skin.hex(body) + " at " + see + ", " + a + ", " + has;
            yes(what, a >= 0xD1 && a <= 0xD8 && (a >= last || ink == 0));
            yes("readable, or it cannot be stronger: " + what, has >= 4.5f || a == 0xD8);
            yes("not stronger than it takes: " + what, a == 0xD1 || weakest(s, a - 1 << 24 | ink) < 4.5f);
            last = a;
        }
    }

    /** Contrast of an opaque colour on glass over a grey as bright as that, from the page's formula. */
    private static double sees(int look, int on, int body, int icon, double see, double tint, int ink, double light) {
        double[] p = page(look, on, body, icon, see, tint, light, light, light);
        double a = bright(p[0], p[1], p[2]), b = bright(ink >> 16 & 255, ink >> 8 & 255, ink & 255);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }
    private static double bright(double... c) {
        double o = 0;
        for (int k = 0; k < 3; k++) o += new double[] {.2126, .7152, .0722}[k] * (c[k] / 255 <= .04045 ? c[k] / 255 / 12.92 : Math.pow((c[k] / 255 + .055) / 1.055, 2.4));
        return o;
    }

    private static int far(int a, int b) { return Math.max(Math.abs((a >> 16 & 255) - (b >> 16 & 255)), Math.max(Math.abs((a >> 8 & 255) - (b >> 8 & 255)), Math.abs((a & 255) - (b & 255)))); }

    /** What the look wants of each: text on a card, a sign on a tile, and what is switched on is one everywhere. */
    private static double wants(int which, int on) { return which == Skin.LIT || on == Skin.TILE ? 3 : 4.5; }

    /**
     * The approved colours can be read over whatever brightness: as they are where that will do, and lighter only as far as it takes. Both leave no choice how fast that goes:
     * 7 levels for a hundredth of light at most, and more only for cyan on the music card, where nothing but its red is left to be raised, which hardly counts.
     */
    private static void drawn() {
        for (int look = 0; look < 3; look++) for (int set = 0; set < Skin.SETS.length; set++) for (int on = Skin.CARD; on <= Skin.REAR; on++) for (int which = 0; which < 4; which++) {
            int[] c = Skin.SETS[set];
            Skin s = Skin.of(look).paint(c);
            int own = 0xFF000000 | c[which], last = s.drawn(which, on, 0);
            double see = s.get(Skin.SEE), tint = s.get(Skin.TINT), limit = wants(which, on);
            String of = "colour " + which + " of set " + set + " on " + on + " in look " + look;
            boolean lighter = false;
            for (int i = 0; i <= 100; i++) {
                float light = i / 100f;
                int is = s.drawn(which, on, light);
                String what = of + " over " + light + ": " + Skin.hex(is);
                yes("opaque, " + what, is >>> 24 == 255);
                if (look == 0 || which == Skin.LINE || which == Skin.BODY) {
                    color("never another, " + what, is, own);
                    continue;
                }
                double chosen = sees(look, on, c[3], c[2], see, tint, own, light), has = sees(look, on, c[3], c[2], see, tint, is, light);
                if (chosen >= limit + .0001) color("as it was chosen, " + what, is, own);
                yes("readable, " + what + ", " + has, has >= limit - .0001);
                yes("no lighter than it takes, " + what + ", " + has, is == own || has < limit + .09);
                yes("no jump, " + what + " after " + Skin.hex(last), far(is, last) <= (on == Skin.MUSIC ? 22 : 7));
                yes("only lighter, " + what, (is >> 16 & 255) >= (own >> 16 & 255) && (is >> 8 & 255) >= (own >> 8 & 255) && (is & 255) >= (own & 255));
                lighter |= is != own;
                last = is;
            }
            // over a dark app all of them are the approved ones, over a white one only these are not
            if (look > 0) {
                color("over a dark app, " + of, s.drawn(which, on, .1f), own);
                if (on == Skin.CARD) same("over a white app, " + of, lighter, look == 1 ? which == Skin.ICON && (set == 1 || set == 3) || which == Skin.LIT && set == 1 : which == Skin.ICON && set < 4 || which == Skin.LIT && set == 1);
            }
        }
        Skin c = Skin.of(Skin.CLEAR), r = Skin.of(Skin.GLASS).paint(Skin.SETS[1]);
        color("the original's cyan on Glass", Skin.of(Skin.GLASS).drawn(Skin.ICON, Skin.CARD, 1), 0xFF00F0FF);
        color("and on Clear, over a white app", c.drawn(Skin.ICON, Skin.CARD, 1), 0xFF0BFBFF);
        color("not over a light grey one", c.drawn(Skin.ICON, Skin.CARD, .6f), 0xFF00F0FF);
        color("red over a dark app", r.drawn(Skin.LIT, Skin.CARD, .1f), 0xFFFF3148);
        color("its icons", r.drawn(Skin.ICON, Skin.CARD, .1f), 0xFFFF6B78);
        color("beyond white is white", r.drawn(Skin.ICON, Skin.CARD, 7), r.drawn(Skin.ICON, Skin.CARD, 1));
        color("beyond black is black", r.drawn(Skin.ICON, Skin.CARD, -7), 0xFFFF6B78);
        // where the phone cannot make glass the card's colour lies there in full
        for (int look = 0; look < 3; look++) for (int[] t : Skin.SETS) for (int which = 0; which < 4; which++) for (int on = Skin.CARD; on <= Skin.TILE; on++) color("solid, approved", Skin.of(look).paint(t).solid(which, on), 0xFF000000 | t[which]);
        for (int body : new int[] {0x4D4D4D, 0x7A0010, 0xF4F4F4}) for (int ink : new int[] {0x00F0FF, 0xFF0000, 0x203040, 0x808080}) for (int which = Skin.LIT; which <= Skin.ICON; which++) {
            Skin s = Skin.of(Skin.GLASS).paint(Skin.BODY, body).paint(which, ink);
            int is = s.solid(which, Skin.PANE);
            String what = "solid " + Skin.hex(ink) + " as " + which + " on " + Skin.hex(body) + ": " + Skin.hex(is);
            yes(what, Skin.ratio(is, s.body) >= wants(which, Skin.PANE) - .0001 || is == s.plain);
            if (Skin.ratio(s.colour(which), s.body) >= wants(which, Skin.PANE)) color(what, is, 0xFF000000 | ink);
        }
        // on the lit disc
        for (int[] t : Skin.SETS) for (int look = 0; look < 3; look++) for (int i = 0; i <= 20; i++) color("icon on what is lit", Skin.onLit(Skin.of(look).paint(t).drawn(Skin.LIT, Skin.CARD, i / 20f)), 0xD8000000);
        color("on a dark one", Skin.onLit(0xFF102060), 0xD8FFFFFF);
        // what is lit keeps the chosen colour, with a ring that can be seen where the colour itself does not stand out: darker on a light card, lighter on a dark one
        for (int look = 0; look < 3; look++) for (int card : new int[] {0xF2F2F2, 0xE8DCC8, 0xB9E3E6, 0xFFFFFF, 0x1C1E20, 0x1F1416, 0x3A3A3A}) for (int lit : new int[] {0xFCEE0A, 0x00F0FF, 0xFFFFFF, 0xFF3148, 0x101010, 0x2060FF, 0xB25CFF, 0x8A0F1E}) {
            Skin s = Skin.of(look).paint(Skin.BODY, card).paint(Skin.LIT, lit);
            yes("light", s.pale == card > 0x808080);
            color("the chosen one", s.face(), 0xFF000000 | lit);
            for (int on = Skin.CARD; on <= Skin.PANE; on++) for (int i = 0; i <= 20; i++) {
                int d = s.drawn(Skin.LIT, on, i / 20f), rim = s.rim(d);
                yes("card or ring, one of them ends it", s.contrast(rim == 0 ? s.face() : rim, on, i / 20f) >= 2.98f);
                same("no ring where it is not needed", rim == 0, d == s.lit);
                if (rim != 0) yes("darker or lighter", Skin.light(rim) < Skin.light(s.lit) == s.pale);
            }
            int d = s.solid(Skin.LIT, Skin.CARD);
            yes("solid", Skin.ratio(s.rim(d) == 0 ? s.lit : s.rim(d), s.body) >= 2.98f);
            color("the same where the phone makes no glass", s.flat().face(), 0xFF000000 | lit);
        }
        // the ring is as thin as one of a switched-off tile, and wider only where the chosen colour is hardly another one than the card's
        for (int look = 0; look < 3; look++) {
            Skin s = Skin.of(look);
            for (int[] t : Skin.SETS) same("thin", s.paint(t).rimWidth, s.ringWidth);
            same("blue on dark", s.paint(Skin.LIT, 0x2060FF).rimWidth, s.ringWidth);
            near("lit as the card", s.paint(Skin.LIT, s.colour(Skin.BODY)).rimWidth, 2.5 * s.ringWidth, .001);
            float last = s.paint(Skin.LIT, 0x000000).paint(Skin.BODY, 0).rimWidth;
            for (int i = 1; i <= 80; i++) {
                float is = s.paint(Skin.LIT, i * 0x10101).paint(Skin.BODY, 0).rimWidth;
                yes("no jump while a colour is being chosen", is <= last && last - is < .1f);
                last = is;
            }
            same("far enough", last, s.ringWidth);
        }
        // how much of a progress bar is full can be seen, also in a colour that had to be changed to be seen at all
        for (int look = 1; look < 3; look++) for (int[] p : new int[][] {{0xFFFFFF, 0xFFFFFF}, {0x1B1D1F, 0x1B1D1F}, {0, 0}, {0x303030, 0x303030}, {0x000000, 0x1B1D1F}, {0xE6E6FA, 0xFFFFFF}}) for (int on = Skin.CARD; on <= Skin.PANE; on++) {
            Skin s = Skin.of(look).paint(Skin.LIT, p[0]).paint(Skin.BODY, p[1]);
            int last = s.groove;
            for (int i = 0; i <= 100; i++) {
                int d = s.drawn(Skin.LIT, on, i / 100f), g = s.groove(d), card = on == Skin.CARD ? s.card(i / 100f) : s.over(i / 100f);
                float full = Skin.ratio(d, card), empty = Skin.ratio(Skin.mix(card, g | 0xFF000000, (g >>> 24) / 255f), card);
                yes("full " + full + ", empty " + empty + " in " + s + " over " + i, full / empty >= 1.5f || full < 2.9f);
                if (i > 0) yes("no jump", Math.abs((g >>> 24) - (last >>> 24)) <= 7);
                last = g;
            }
        }
        for (int look = 0; look < 3; look++) for (int[] t : Skin.SETS) for (int i = 0; i <= 20; i++) color("as approved", Skin.of(look).paint(t).groove(Skin.of(look).paint(t).drawn(Skin.LIT, Skin.CARD, i / 20f)), Skin.of(look).groove);
        int rings = 0;
        for (int look = 0; look < 3; look++) for (int t = 0; t < Skin.SETS.length; t++) for (int i = 0; i <= 20; i++) for (int on = Skin.CARD; on <= Skin.PANE; on++) {
            Skin s = Skin.of(look).paint(Skin.SETS[t]);
            boolean ring = s.rim(s.drawn(Skin.LIT, on, i / 20f)) != 0;
            if (ring) rings++;
            yes("of the ready sets only Red needs one, and only over a bright app", !ring || t == 1 && look > 0 && i > 5);
            if (t == 1 && look == 1 && i == 20) yes("Red over a white app", ring);
        }
        yes("Red has one", rings > 0);
        same("the look's own", Skin.of(1).paint(Skin.LIT, 0x102060).onLit, 0xD8FFFFFF);
    }

    /** With colours of one's own an icon on a switched-off tile can be read below the gloss too, and a lit tile stands out although it is a little darker than its colour. The sets are as they were. */
    private static void gloss(Random r) {
        int more = 0;
        for (int n = 0; n < 3000; n++) {
            int look = 1 + r.nextInt(2), ink = r.nextInt(0x1000000), body = r.nextInt(0x1000000) & 0x3F3F3F;
            Skin s = Skin.of(look).with(Skin.SEE, r.nextInt(101)).with(Skin.TINT, r.nextInt(101)).paint(new int[] {0, ink, ink, body});
            for (int i = 0; i <= 20; i++) {
                float l = i / 20f;
                double[] p = page(look, Skin.TILE, body, ink, s.get(Skin.SEE), s.get(Skin.TINT), l, l, l);
                for (int k = 0; k < 3; k++) p[k] = Math.min(255, p[k] + (s.tile > 0 ? 255 * .115 * s.gloss : 0));
                int is = s.drawn(Skin.ICON, Skin.TILE, l);
                double under = bright(p[0], p[1], p[2]), has = (bright(is >> 16 & 255, is >> 8 & 255, is & 255) + .05) / (under + .05);
                yes("below the gloss " + has + ", " + Skin.hex(is) + " over " + l + " in " + s, has >= 2.999 || is == -1);
                near("what Guard is told", s.sign(is, l), Math.max(has, 1 / has), .01);
                int d = s.drawn(Skin.LIT, Skin.CARD, l);
                p = page(look, Skin.CARD, body, ink, s.get(Skin.SEE), s.get(Skin.TINT), l, l, l);
                has = (bright(.955 * (d >> 16 & 255), .955 * (d >> 8 & 255), .955 * (d & 255)) + .05) / (bright(p[0], p[1], p[2]) + .05);
                yes("a lit tile " + has + ", " + Skin.hex(d) + " over " + l + " in " + s, has >= 2.999 || d == -1);
                if (d != (0xFF000000 | ink)) more++;
            }
        }
        yes("enough of them", more > 5000);
    }

    /** Any colours, any glass, a light card too, and the cover of some music: readable as far as white or black can be, and no jumps. */
    private static void wild(Random r) {
        int light = 0, dark = 0, kept = 0;
        for (int n = 0; n < 4000; n++) {
            int look = 1 + r.nextInt(2), on = r.nextInt(6), which = Skin.LIT + r.nextInt(2), ink = r.nextInt(0x1000000), body = r.nextInt(0x1000000), icon = r.nextInt(0x1000000);
            if (r.nextInt(3) > 0) body &= 0x3F3F3F;
            Skin s = Skin.of(look).with(Skin.SEE, r.nextInt(101)).with(Skin.TINT, r.nextInt(101)).paint(Skin.ICON, icon).paint(which, ink).paint(Skin.BODY, on == Skin.MUSIC ? 0x1B1D1F : body);
            int end = s.plain(on, body), last = 0;
            if (on != Skin.MUSIC) color("white or black", end, s.plain);
            boolean one = true;                                 // the chosen colour over every brightness
            for (int i = 0; i <= 200; i++) {
                float l = i / 200f;
                int is = s.drawn(which, on, body, l);
                String what = Skin.hex(ink) + " as " + which + " on " + on + ", " + Skin.hex(body) + ", over " + l + " in " + s + ": " + Skin.hex(is);
                double has = sees(look, on, body, s.icon, s.get(Skin.SEE), s.get(Skin.TINT), is, l);
                yes("readable, or all there is: " + what + ", " + has, has >= wants(which, on) - .0001 || is == end);
                if (i > 0) yes("no jump: " + what + " after " + Skin.hex(last), far(is, last) <= 40);
                one &= is == (0xFF000000 | ink);
                last = is;
            }
            if (one) kept++;
            else if (end == -1) light++;
            else dark++;
        }
        yes("enough of each: " + kept + ", " + light + ", " + dark, kept > 300 && light > 300 && dark > 300);
        Skin s = Skin.of(1).with(Skin.SEE, 0).paint(Skin.BODY, 0x989898).paint(Skin.ICON, 0);
        color("white writing", s.plain, -1);
        color("a black icon on a pane of it can be read as well and stays", s.drawn(Skin.ICON, Skin.PANE, 1), 0xFF000000);
        yes("not on a card, which is darker", Skin.light(s.drawn(Skin.ICON, Skin.CARD, 1)) > .4);
        // the cover's colour says whether writing on the music card is white or black
        color("light cover", s.plain(Skin.MUSIC, 0xE0C040), 0xFF000000);
        color("dark cover", s.plain(Skin.MUSIC, 0x412D2F), -1);
    }

    private static float weakest(Skin s, int colour) {
        return Math.min(Math.min(s.contrast(colour, Skin.CARD, 1), s.contrast(colour, Skin.CARD, 0)), Math.min(s.contrast(colour, Skin.PANE, 1), s.contrast(colour, Skin.PANE, 0)));
    }

    /** "Manage" and "Clear all" without glass lie on the app itself, a white one or a black one: never the worse of the icons' colour and white, and the icons' own as long as it can be read. */
    private static void foot() {
        for (int dim = 0; dim <= 100; dim += 5) for (int r = 0; r <= 255; r += 17) for (int g = 0; g <= 255; g += 17) for (int b = 0; b <= 255; b += 51) {
            Skin s = Skin.of(Skin.TODAY).with(Skin.DIM, dim).paint(Skin.ICON, r << 16 | g << 8 | b);
            float own = onApp(s, s.icon), white = onApp(s, 0xFFFFFFFF);
            same("foot of " + Skin.hex(s.icon) + " at darkness " + dim + ", over the worse app " + own + ", white " + white, Skin.hex(s.foot), own >= Skin.FEET || own >= white ? Skin.hex(s.icon) : "ffffff");
        }
        Skin s = Skin.of(Skin.TODAY).with(Skin.DIM, 54).paint(new int[] {0, 0, 0, 0xF4F4F4});
        color("black icons on a light card, over a black app", s.foot, 0xFFFFFFFF);
    }

    private static float onApp(Skin s, int colour) { return Math.min(s.contrast(colour, Skin.APP, 1), s.contrast(colour, Skin.APP, 0)); }

    private static int laid(int paint, int behind) {
        int a = paint >>> 24, o = 0;
        for (int k = 16; k >= 0; k -= 8) o = o << 8 | Math.round(((paint >> k & 255) * a + behind * (255 - a)) / 255f);
        return o;
    }

    private static int apart(int a, int b) {
        int most = 0;
        for (int k = 0; k <= 16; k += 8) most = Math.max(most, Math.abs((a >> k & 255) - (b >> k & 255)));
        return most;
    }

    // ---- text

    static Skin any(Random r) {
        Skin s = Skin.of(r.nextInt(3));
        for (int k = 0; k < NUMBERS; k++) s = s.with(k, Skin.MIN[k] + r.nextInt(Skin.MAX[k] - Skin.MIN[k] + 1));
        for (int k = 0; k < 4; k++) s = s.paint(k, r.nextInt(1 << 24));
        return s;
    }

    private static void there(Random r) {
        for (int i = 0; i < 1000; i++) {
            Skin s = any(r), now = any(r);
            Skin.Found f = Skin.read(s.toString(), now);
            same("there and back", f.skin, s);
            same("there and back, name", f.name, null);
            same("there and back, words", f.known + " " + f.colours + " " + f.skipped + " " + f.whole, WORDS + " 4 0 true");
            f = Skin.read("Night drive | " + s, now);
            same("with a name", f.skin, s);
            same("with a name, name", f.name, "Night drive");
            same("with a name, words", f.known + " " + f.skipped, WORDS + " 0");
            yes("only letters and digits of the line itself", s.toString().matches("(today|glass|clear)( \\| ([a-z]+ [0-9a-f]+ ?)+){5}"));
            if (i % 10 > 0) continue;
            // as chat programs and keyboards hand it on
            same("in big letters", Skin.read(s.toString().toUpperCase(Locale.ROOT), now).skin, s);
            same("one word per line", Skin.read(s.toString().replace(' ', '\n'), now).skin, s);
            same("with spaces that do not break", Skin.read(s.toString().replace(' ', '\u00A0'), now).skin, s);
            for (String[] q : new String[][] {{"\u200E\"", "\"\u200B"}, {"`", "`"}, {"```\n", "\n```"}, {"'", "'."}, {"\u201E", "\u201C"}, {"\u201C", "\u201D."}, {"\u00AB", "\u00BB"}, {"*", "*"}, {"(", ")."}, {"", "."}, {"", "\u2026"}}) {
                f = Skin.read(q[0] + s + q[1], now);
                same("between " + q[0] + " and " + q[1], f.skin + " " + f.skipped + " " + f.name, s + " 0 null");
                f = Skin.read(q[0] + "Night drive | " + s + q[1], now);
                if (!q[0].matches("['*(]")) same("with a name, between " + q[0] + " and " + q[1], f.skin + " " + f.name, s + " Night drive");
            }
            f = Skin.read("Here is mine.\nLook, line by line:\r\n" + s + "\nHave fun!", now);
            same("on a line of its own in a chat", f.skin + " " + f.skipped + " " + f.whole + " " + f.name, s + " 2 true null");
            f = Skin.read("Here is mine | the best\r\n\r\n\"Night drive\" | " + s + "\nHave fun!", now);
            same("with a name in a chat", f.skin + " " + f.skipped + " " + f.name, s + " 2 Night drive");
        }
    }

    /** What the page with the first drafts prints, and what an older version of this app did not know yet. */
    private static void pages() {
        Skin now = Skin.of(Skin.TODAY).with(Skin.SIZE, 90).with(Skin.DIM, 70).with(Skin.ROUND, 12).paint(Skin.LINE, 0x123456), glass = Skin.of(Skin.GLASS).with(Skin.SIZE, 90);
        read("the older line", OLD, now, glass, 13, 0);
        read("the present line", NEW, now, glass, 21, 0);
        read("its look without glass", NEW.replace("glass |", "today |").replace("blur 44 dim 55 see 60 rim 75 bend 46 tint 45 glow 16 strip 100", "blur 0 dim 62 see 0 rim 0 bend 0 tint 0 glow 0 strip 0")
                .replace("sweep 100 press 100 melt 100", "sweep 0 press 0 melt 0"), now, Skin.of(Skin.TODAY).with(Skin.SIZE, 90).with(Skin.STRIP, 0), 21, 0);
        read("its clear look, a little lighter than ours", "clear | blur 30 dim 42 see 80 rim 100 bend 64 tint 30 glow 26 strip 100 fade 120 mirror 0 | sweep 100 press 100 melt 100 arrive 50 speed 100 bounce 0"
                + " | line 00f0ff lit fcee0a icon 00f0ff glass 1b1d1f", now, Skin.of(Skin.CLEAR).with(Skin.SIZE, 90).with(Skin.DIM, 42), 21, 0);
        read("custom, with glass", NEW.replace("glass |", "custom |"), now, glass, 21, 0);
        read("custom, without", "custom | blur 0 dim 30 see 0 rim 0 bend 0 tint 0 glow 0 strip 0 fade 120 mirror 0 | sweep 0 press 0 melt 0 arrive 50 speed 100 bounce 0 | line ff0000 lit fcee0a icon 00f0ff glass 1b1d1f",
                now, Skin.of(Skin.TODAY).with(Skin.SIZE, 90).with(Skin.STRIP, 0).with(Skin.DIM, 30).paint(Skin.LINE, 0xFF0000), 21, 0);
        read("custom, only the strip", "custom | strip 70 dim 62", now, Skin.of(Skin.TODAY).with(Skin.SIZE, 90).with(Skin.STRIP, 70), 3, 0);
        yes("custom is never written", !Skin.read(NEW.replace("glass |", "custom |"), now).skin.toString().contains("custom"));
        // a line from before "give" had a word: it comes from the look
        read("before give", CLEAR.substring(0, CLEAR.indexOf(" | give")), now, Skin.of(Skin.CLEAR), 25, 0);
        read("only give", "give 12 edge 40 glitch 2", now, now.with(Skin.GIVE, 12).with(Skin.EDGE, 40).with(Skin.GLITCH, 2), 3, 0);
        // the newest line in an app that does not know its last words
        read("a later version", NEW + " | size 95 round 33 width 30 shape 0 | give 56 edge 0 glitch 0 | halo 56 drift 1 rain 2", now, Skin.of(Skin.GLASS).with(Skin.SIZE, 95), 28, 6);
    }

    /** That page writes "custom" after any slider was moved, and does not say from which look. The others of the six numbers of the glass do. */
    private static void custom() {
        Skin now = Skin.of(Skin.TODAY);
        for (int b = 1; b < 3; b++) for (int k = 0; k < NUMBERS; k++) for (int v = Skin.MIN[k]; v <= Skin.MAX[k]; v += k <= Skin.GLOW ? 1 : 13) {
            Skin s = Skin.of(b).with(k, v);
            same("one slider moved", Skin.read(s.toString().replaceFirst("[a-z]+", "custom"), now).skin, s);
        }
        read("its clear look, made a little darker", "custom | blur 30 dim 60 see 80 rim 100 bend 64 tint 30 glow 26 strip 100 fade 120 mirror 0 | sweep 100 press 100 melt 100 arrive 50 speed 100 bounce 0"
                + " | line 00f0ff lit fcee0a icon 00f0ff glass 1b1d1f", now, Skin.of(Skin.CLEAR).with(Skin.DIM, 60), 21, 0);
        read("two of the six are left", "custom | blur 31 see 70 rim 99 bend 63 tint 30 glow 26", now, Skin.of(Skin.CLEAR).with(Skin.BLUR, 31).with(Skin.SEE, 70).with(Skin.RIM, 99).with(Skin.BEND, 63), 7, 0);
        read("nothing is left", "custom | blur 5", now, Skin.of(Skin.GLASS).with(Skin.BLUR, 5), 2, 0);
    }

    private static void read(String what, String line, Skin now, Skin skin, int known, int skipped) {
        Skin.Found f = Skin.read(line, now);
        if (f == null) {
            same(what, null, skin);
            return;
        }
        same(what, f.skin, skin);
        same(what + ", words understood", f.known, known);
        same(what + ", words left out", f.skipped, skipped);
    }

    private static void broken() {
        Skin now = Skin.of(Skin.TODAY).with(Skin.SIZE, 90).with(Skin.DIM, 70), glass = Skin.of(Skin.GLASS).with(Skin.SIZE, 90), clear = Skin.of(Skin.CLEAR).with(Skin.SIZE, 90), today = Skin.of(Skin.TODAY).with(Skin.SIZE, 90);
        read("only colours", "line ff0000, icon #0f0", now, now.paint(Skin.LINE, 0xFF0000).paint(Skin.ICON, 0x00FF00), 2, 0);
        read("upper case, percent, equals", "GLASS | BLUR=30 DIM: 40% SEE 999 RIM -5", now, glass.with(Skin.BLUR, 30).with(Skin.DIM, 40).with(Skin.SEE, 100).with(Skin.RIM, 0), 5, 0);
        read("value missing", "glass | blur dim 40", now, glass.with(Skin.DIM, 40), 2, 1);
        read("chat around it", "Here is my look today: line f00 lit fff", now, now.paint(Skin.LINE, 0xFF0000).paint(Skin.LIT, 0xFFFFFF), 2, 5);
        read("colour named glass first", "glass 101820 line 00ff00", now, now.paint(Skin.BODY, 0x101820).paint(Skin.LINE, 0x00FF00), 2, 0);
        read("unknown words", "clear | sparkle 7 blur 20 | wobble | line zzz", now, clear.with(Skin.BLUR, 20), 2, 5);
        read("one word", "clear", now, clear, 1, 0);
        read("nothing in it", "hello there", now, null, 0, 0);
        read("empty", "", now, null, 0, 0);
        read("number too long", "blur 99999999999999999999999", now, now.with(Skin.BLUR, 110), 1, 0);
        read("broken into lines", OLD.replace(" see", "\nsee").replace(" lit", "\n  lit"), now, glass, 13, 0);
        read("twice the same", "glass | blur 10 blur 20", now, glass.with(Skin.BLUR, 20), 2, 0);
        read("decimals", "glass | bend 46.6 dim 54.4", now, glass.with(Skin.BEND, 47).with(Skin.DIM, 54), 3, 0);
        read("eight digits", "line ff00ff00", now, now.paint(Skin.LINE, 0x00FF00), 1, 0);
        read("later version", NEW + " | halo 56 drift 1 rain 2 | size 95", now, glass.with(Skin.SIZE, 95), 22, 6);
        read("bar at the end", "today |", now, today, 1, 0);
        read("name and look", "Rain | clear | blur 20", now, clear.with(Skin.BLUR, 20), 2, 0);
        same("name and look, name", Skin.read("Rain | clear | blur 20", now).name, "Rain");
        StringBuilder x = new StringBuilder("glass | ");
        for (int i = 0; i < 5000; i++) x.append("x ");
        read("much too long", x.toString(), now, glass, 1, 996);

        same("null", Skin.read(null, now), null);
        for (String s : new String[] {" ", "|", "||||", " | | ", "\n\n", "blur", "line", "blur |", "| blur 20 dim".substring(0, 6), "blur NaN", "blur 1e9", "blur Infinity", "blur 0x10", "blur -", "blur %", "blur .", "blur .5", "blur \u0665\u0660",
                "line #", "line 12", "line 1234", "line 12345", "line ggg", "line +fff", "line \u0661\u0662\u0663", "glass clear", "customs |", "Red glass", "my look: glass", "Blue: clear | hello", "\uD83D\uDE00", "\uD83D", "\u0000", "#", "%"})
            same("nothing of a look in \"" + s + "\"", Skin.read(s, now), null);
        StringBuilder bars = new StringBuilder(), digits = new StringBuilder("blur "), text = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            bars.append('|');
            text.append("abcdefghij".charAt(i % 10));
            if (i < 1000) digits.append(9);
        }
        same("only bars", Skin.read(bars.toString(), now), null);
        same("5000 characters", Skin.read(text.toString(), now), null);
        read("1000 digits", digits.toString(), now, now.with(Skin.BLUR, 110), 1, 0);
        read("1000 digits below nothing", digits.toString().replace("blur ", "blur -"), now, now.with(Skin.BLUR, 0), 1, 0);
        read("30 digits", "see 100000000000000000000000000000 dim 000000000000000000000000000012", now, now.with(Skin.SEE, 100).with(Skin.DIM, 12), 2, 0);
        read("a colour as the only news", "glass #abc", now, now.paint(Skin.BODY, 0xAABBCC), 1, 0);
        read("a look and a colour of the same name", "glass | glass abcdef", now, glass.paint(Skin.BODY, 0xABCDEF), 2, 0);
        read("a number at the end of a sentence", "blur 5.", now, now.with(Skin.BLUR, 5), 1, 0);
        read("one at a time", "hello | glass", now, glass, 1, 0);
        // the word for the look has a part of its own; among other words it is part of a name, or of a sentence
        read("no look of its own", "Red glass | blur 20", now, now.with(Skin.BLUR, 20), 1, 2);
        yes("so there is no name either", Skin.read("Red glass | blur 20", now).name == null && !Skin.read("Red glass | blur 20", now).whole);
        String[][] own = {{"Red glass", "clear"}, {"My Glass", "today"}, {"Blue: clear", "glass"}, {"today, clear", "glass"}, {"Clear glass", "clear"}, {"custom glass", "today"}, {"blur 20", "clear"}, {"line f00", "glass"}, {"Glitch 2", "today"}};
        for (String[] o : own) {
            Skin.Found f = Skin.read(o[0] + " | " + o[1] + " | dim 33", now);
            same("look called " + o[0], f.skin + " " + f.name + " " + f.known + " " + f.skipped, Skin.of(Arrays.asList("today", "glass", "clear").indexOf(o[1])).with(Skin.SIZE, 90).with(Skin.DIM, 33) + " " + o[0] + " 2 0");
        }
        same("everything in front of it is the name", Skin.read("a | b | glass | blur 3", now).name, "a b");
        same("broken behind the name", Skin.read("a b\n| glass | blur 3", now).name, "a b");
        read("the first one counts", "glass | clear | blur 3", now, glass.with(Skin.BLUR, 3), 2, 1);
        read("on a line of its own", "blur 20\nline f00\nclear | dim 30", now, clear.with(Skin.DIM, 30), 2, 0);
        yes("only named values", !Skin.read("line ff0000", now).whole && Skin.read("clear", now).whole);
        same("colours counted", Skin.read("glass | line f00 lit 0f0 blur 3", now).colours, 2);
        same("a hexadecimal number", Skin.colour("#00f0ff") + " " + Skin.colour("FFF") + " " + Skin.colour("80ff0000") + " " + Skin.colour("") + " " + Skin.colour("##fff") + " " + Skin.colour("-ff"), "61695 16777215 16711680 -1 -1 -1");
        same("hex", Skin.hex(0xFF00F0FF) + Skin.hex(0) + Skin.hex(0xABC), "00f0ff000000000abc");
    }

    /** Several looks in one text are never mixed: it is the first one, and the page is told that there are more. */
    private static void several() {
        Skin now = Skin.of(Skin.TODAY).with(Skin.SIZE, 90), red = Skin.of(Skin.CLEAR).with(Skin.SEE, 71).paint(Skin.LINE, 0xFF0000), small = Skin.of(Skin.GLASS).with(Skin.SIZE, 90);
        String[][] all = {{GLASS + "\n" + CLEAR, null}, {GLASS + "\n" + CLEAR + "\n" + TODAY, null}, {GLASS + "\r\n\r\nNight | " + red, null}, {"Day | " + GLASS + "\nNight | " + red, "Day"},
                {GLASS + " " + CLEAR, null}, {GLASS + " | " + CLEAR, null}, {"Day | " + GLASS + " | Red glass | " + red, "Day"}, {"Mine:\nDay | " + GLASS + "\nand yours:\nNight | " + red, "Day"}, {GLASS + "\nGlitch 2 | " + red, null},
                {(GLASS + "\n" + CLEAR).replace(' ', '\n'), null}, {"> " + GLASS + "\n> " + CLEAR, null}};
        for (String[] a : all) {
            Skin.Found f = Skin.read(a[0], now);
            same("only the first of\n" + a[0], f.skin + " " + f.name + " " + f.known + " " + f.whole, Skin.of(Skin.GLASS) + " " + a[1] + " " + WORDS + " true");
            yes("and there are more in\n" + a[0], f.more);
        }
        // the first one does not know all the words: nothing of the second one gets into it, not even of its name
        for (String second : new String[] {CLEAR, "Glitch 2 | " + CLEAR, "Glitch 2 | clear | size 80", "size 80 round 5 | clear | blur 3", CLEAR.replace("clear |", "neon |") + " | halo 5"}) {
            Skin.Found f = Skin.read(NEW + "\n" + second, now);
            same("an older line with one below it, " + second, f.skin + " " + f.known, small + " 21");
            same("told only if it is known what it is, " + second, f.more, !second.startsWith("neon"));
        }
        same("a word without its number does not take one from the next name", Skin.read(NEW + " size\n85 | " + CLEAR, now).skin, small);
        for (String one : new String[] {GLASS, "Day | " + GLASS + "\nHave fun!", "glass | clear | blur 3", "line f00", "Red glass | blur 20", GLASS + "\nI like it clear", "clear"}) yes("no more in " + one, !Skin.read(one, now).more);
        same("all that have a name", new ArrayList<>(Skin.lines(GLASS + "\nNight | " + red + "\nRain | " + CLEAR, now).keySet()), Arrays.asList("Night", "Rain"));
    }

    /** What people write above and below a look does not change it. */
    private static void talk() {
        Skin now = Skin.of(Skin.CLEAR).with(Skin.SIZE, 90).with(Skin.SEE, 77), mine = Skin.of(Skin.GLASS).with(Skin.DIM, 41).with(Skin.EDGE, 7).with(Skin.SIZE, 90);
        String[] says = {"Looks great, only the size 5 % smaller please", "But dim 30 was too light, edge 100 too much", "dim 30 was too light", "size 110, maybe?", "dim 30", "line ff0000", "Try: blur 10\nsize 75\nline f00",
                "I had size 80, round 3 before\nand glitch 2 | edge 50", "\uD83D\uDE00 size 75", "5 stars, size 100 %"};
        for (String s : says) {
            Skin.Found f = Skin.read(mine + "\n" + s, now);
            same("below it: " + s, f.skin + " " + f.known + " " + f.whole + " " + f.more, mine + " " + WORDS + " true false");
            yes("and counted as left out: " + s, f.skipped > 0);
            f = Skin.read(s + "\n\nNight | " + mine, now);
            same("above it: " + s, f.skin + " " + f.known + " " + f.skipped + " " + f.name, mine + " " + WORDS + " 0 Night");
            if (s.startsWith("dim 30") && s.length() > 6 || s.startsWith("Looks") || s.startsWith("size")) same("below an older line, which names no size and no edge: " + s, Skin.read(NEW + "\n" + s, now).skin, Skin.of(Skin.GLASS).with(Skin.SIZE, 90));
        }
        same("what follows is talk too", Skin.read(NEW + "\nthanks!\nsize 75", now).skin, Skin.of(Skin.GLASS).with(Skin.SIZE, 90));
        // a look that was broken on the way is still one, also with words from a later version in it
        for (int at = 20; at < 100; at++) {
            StringBuilder s = new StringBuilder("Night | " + mine + " | halo 56 drift 1 | rain 2");
            for (int i = s.length() - 1; i > 0; i--) if (s.charAt(i) == ' ' && i % at < 6) s.setCharAt(i, '\n');
            Skin.Found f = Skin.read(s.toString(), now);
            same("broken about every " + at + " letters", f.skin + " " + f.known + " " + f.skipped, mine + " " + WORDS + " 6");
        }
        // a chat writes the day above the messages of the day
        read("a day", "Today\nline ff0000 icon ff0000", now, now.paint(Skin.LINE, 0xFF0000).paint(Skin.ICON, 0xFF0000), 2, 1);
        read("a day, and a look below it", "Today\n" + mine, now, mine, WORDS, 0);
        read("nothing but the word", "\n Today.\n", now, Skin.of(Skin.TODAY).with(Skin.SIZE, 90), 1, 0);
        read("with a bar", "Today\n| dim 30", now, Skin.of(Skin.TODAY).with(Skin.SIZE, 90).with(Skin.DIM, 30), 2, 0);
    }

    /** However much somebody has written in front of a look, it is read whole or not at all, and never half a number. */
    private static void cut(Random r) {
        Skin now = Skin.of(Skin.GLASS), s = Skin.of(Skin.CLEAR);
        for (int k = 0; k < NUMBERS; k++) s = s.with(k, Skin.MAX[k] - (Skin.MAX[k] > 20 ? 1 : 0));
        s = s.paint(0, 0x123456).paint(1, 0x234567).paint(2, 0x345678).paint(3, 0x456789);
        StringBuilder chat = new StringBuilder();
        while (chat.length() < 2100) chat.append("so nice ");
        for (int n = 0; n < 2100; n += n < 1700 ? 25 : 1) {       // a look is some 250 letters long
            Skin.Found f = Skin.read(chat.substring(0, n) + "\n" + s + "\n" + chat, now);
            same(n + " letters in front", f == null ? null : f.skin + " " + f.known + " " + f.whole, s + " " + WORDS + " true");
        }
        for (int n = 1900; n < 2100; n++) {
            Skin.Found f = Skin.read("blur 20 " + chat.substring(0, n) + " dim 55 line 123456", now);
            yes("all of a number or nothing of it, " + n, (f.skin.get(Skin.DIM) == 55 || f.skin.equals(now.with(Skin.BLUR, 20))) && (f.skin.colour(0) == 0x123456 || f.skin.colour(0) == 0x00F0FF));
        }
        // the same where many are read at once
        StringBuilder many = new StringBuilder();
        while (many.length() < 60000) many.append(chat, 0, 90 + r.nextInt(20)).append('\n');
        for (int n = 0; n < 300; n += 7) {
            Map<String, Skin> m = Skin.lines(many.substring(0, 60000 - n) + "\nNight | " + s + "\nRain | " + s, now);
            yes("whole or not at all, " + n, m.isEmpty() || m.equals(java.util.Collections.singletonMap("Night", s)));
        }
    }

    private static void names(Random r) {
        String[][] all = {{"Rain", "Rain"}, {"  Night   drive ", "Night drive"}, {"a|b", "a b"}, {"|", null}, {"", null}, {"   ", null}, {null, null}, {"a\tb\nc\r\nd", "a b c d"}, {"\u00A0x\u2003y\u00A0", "x y"},
                {"glass", null}, {"GLASS", null}, {"Clear", null}, {"today", null}, {"cUSTOM", null}, {"glass,", null}, {"'Glass'", null}, {" | glass | ", null}, {"\u200Bglass", null}, {"Glass.", null}, {"`glass`", null}, {"\u201Cclear\u201D", null},
                {"\u200B", null}, {"\"\"", null}, {"\"Night\"", "Night"}, {"\u201ENight drive\u201C", "Night drive"}, {"`a`", "a"}, {"\"Night", "Night"}, {"``` Night", "Night"}, {"\u200E\"Night\"\u200F", "Night"}, {"\" Night \"", "Night"},
                {"The \"best\"", "The \"best\""}, {"\"Best\" look", "\"Best\" look"}, {"7\"", "7\""}, {"\u200BRain\u200D", "Rain"}, {"'80s", "'80s"}, {"Rock 'n' roll", "Rock 'n' roll"}, {"Glass!", "Glass!"}, {"Blue: clear", "Blue: clear"}, {"***", "***"},
                {"Glass 2", "Glass 2"}, {"Red glass", "Red glass"}, {"Clear glass", "Clear glass"}, {"Blur 20", "Blur 20"}, {",", ","}, {"\u0000", null}, {"a\u0007b", "a b"},
                {"123456789012345678901234567890", "123456789012345678901234"}, {"12345678901234567890123 567890", "12345678901234567890123"}, {"\u0130stanbul", "\u0130stanbul"}, {"\u0644\u064A\u0644", "\u0644\u064A\u0644"},
                {"12345678901234567890123\uD83D\uDE00", "12345678901234567890123"}, {"1234567890123456789012\uD83D\uDE00", "1234567890123456789012\uD83D\uDE00"}, {"\uD83D", null}, {"a\uDE00b", "ab"}};
        for (String[] n : all) same("name \"" + n[0] + "\"", Skin.name(n[0]), n[1]);
        StringBuilder x = new StringBuilder();
        for (int i = 0; i < 200; i++) x.append('w');
        same("200 characters", Skin.name(x.toString()), x.substring(0, 24));
        // whatever somebody calls it, the look behind the name stays what it is
        String[] part = {"glass", "clear", "today", "custom", "Glass", "blur", "20", "glitch", "2", "line", "ff0000", "|", " ", " ", " ", ",", ":", "=", "\"", "`", "'", "\u201C", ".", "!", "*", "(", "#", "%", "\n", "\u00A0", "\u200B", "\uD83D\uDE00", "\uD83D", "\uDE00", "\u0130", "I", "\u0665", "x"};
        for (int i = 0; i < 4000; i++) {
            StringBuilder s = new StringBuilder();
            for (int k = r.nextInt(7); k >= 0; k--) s.append(part[r.nextInt(part.length)]);
            String n = Skin.name(s.toString());
            if (n == null) continue;
            Skin skin = any(r);
            Skin.Found f = Skin.read(n + " | " + skin, Skin.of(r.nextInt(3)));
            same("look called \"" + n + "\"", f.skin, skin);
            same("name \"" + n + "\"", f.name, n);
            same("nothing left out behind \"" + n + "\"", f.known + " " + f.skipped, WORDS + " 0");
            same("cleaned twice", Skin.name(n), n);
            yes("short, on one line, no half characters", n.length() <= 24 && !n.matches("(?s).*[|\n\r\t].*") && whole(n));
        }
    }

    /** Could be written into a file: the phone's settings store a question mark for half a character. */
    private static boolean whole(String s) { return java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(s); }

    private static void own(Random r) {
        Map<String, Skin> m = new LinkedHashMap<>();
        for (int i = 0; i < Skin.MOST; i++) m.put(i == 3 ? "Red glass" : i == 4 ? "\u0644\u064A\u0644 " + i : "Look " + i, any(r));
        String s = Skin.lines(m);
        Skin now = Skin.of(Skin.GLASS);
        same("thirty looks", Skin.lines(s, now), m);
        same("in their order", new ArrayList<>(Skin.lines(s, now).keySet()), new ArrayList<>(m.keySet()));
        same("one line each", s.split("\n").length, Skin.MOST);
        same("from a computer", Skin.lines(s.replace("\n", "\r\n"), now), m);
        List<String> l = new ArrayList<>(Arrays.asList(s.split("\n")));
        l.set(12, "Look 12 | gl#ss | blur 3 ||| \u0000 \uD83D");
        Map<String, Skin> less = new LinkedHashMap<>(m);
        less.remove("Look 12");
        same("a broken line loses only itself", Skin.lines(String.join("\n", l), now), less);
        l.set(12, "");
        same("so does an empty one", Skin.lines(String.join("\n", l), now), less);
        same("no more than thirty", Skin.lines(s + "\nOne more | glass | blur 20", now), m);
        same("but the last of the same name", Skin.lines(s + "\nLook 0 | clear | blur 20", now).get("Look 0"), Skin.of(Skin.CLEAR).with(Skin.BLUR, 20));
        same("without a name", Skin.lines(GLASS + "\n" + CLEAR, now).size(), 0);
        same("nothing", Skin.lines(null, now).size() + Skin.lines("", now).size() + Skin.lines("\n\n\n", now).size() + Skin.lines(new LinkedHashMap<>()).length(), 0);
        Map<String, Skin> odd = new LinkedHashMap<>();
        odd.put(" a|b\nc ", Skin.of(1));
        odd.put("glass", Skin.of(2));
        same("names are cleaned on the way out", Skin.lines(odd), "a b c | " + GLASS);
        char[] big = new char[1 << 20];
        Arrays.fill(big, '\n');
        same("a million empty lines", Skin.lines(new String(big), now).size(), 0);
        Arrays.fill(big, '|');
        same("a million bars", Skin.lines(new String(big), now).size(), 0);
        // from elsewhere: nothing goes without a word
        List<Skin.Found> all = Skin.all(s + "\nLook 0 | " + CLEAR + "\nclear\n" + GLASS + "\nThat is all of them", now);
        same("all of them", all.size(), Skin.MOST + 2);
        same("also one whose name is there already, and one without", all.get(Skin.MOST).name + " " + all.get(Skin.MOST + 1).name, "Look 0 null");
        same("none is broken", all.stream().anyMatch(f -> f.part), false);
        String one = m.get("Look 5").toString();
        for (int i = one.indexOf("| give") - 9; i > 9; i -= 7) yes("cut off: " + one.substring(0, i), Skin.read(one.substring(0, i), now).part);
        same("a line from before the last words is whole", Skin.read(one.substring(0, one.indexOf(" | give")), now).part, false);
        same("nothing at all", Skin.all(null, now).size(), 0);
    }

    /** Whatever comes, there is an answer, every value lies in its range, and what was read can be written and read again. */
    private static void noise(Random r) {
        String[] part = (NEW + " size 100 round 33 give 56 edge glitch custom today clear -5 1.5 30% #fff zz NaN 99999999999 \u0130 \uD83D \u200B \" ( , ; : = | | | | \n").split(" ");
        for (int i = 0; i < 20000; i++) {
            StringBuilder s = new StringBuilder();
            for (int k = r.nextInt(12); k >= 0; k--) s.append(r.nextInt(9) == 0 ? String.valueOf((char) r.nextInt(0x3000)) : part[r.nextInt(part.length)]).append(r.nextInt(8) == 0 ? "" : " ");
            Skin.Found f = Skin.read(s.toString(), Skin.of(1));
            if (f == null) continue;
            for (int k = 0; k < NUMBERS; k++) yes("in its range", f.skin.get(k) >= Skin.MIN[k] && f.skin.get(k) <= Skin.MAX[k]);
            same("read, written and read", Skin.read(f.skin.toString(), Skin.of(0)).skin, f.skin);
            yes("counted", f.known > 0 && f.skipped >= 0 && f.colours <= 4 && f.known <= WORDS);
        }
    }

    private static int[] colours(Skin s) { return new int[] {s.colour(0), s.colour(1), s.colour(2), s.colour(3)}; }
}
