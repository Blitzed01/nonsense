package app.cyberdrop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everything the owner can change about the look, as one value that never changes: another look is another Skin.
 * The numbers stay the whole numbers of the text line, so storing, sharing and reading never drifts. What the views draw with is worked out from them here, once.
 * No Android classes in here, so plain tests can use it (cyberdrop/test). Safe to hand to any thread: every field is final.
 */
final class Skin {
    // ---- the numbers, in the order of the text line. A word never changes its meaning or its unit. A new one goes to the end and starts with a value that changes
    // nothing, in all three looks: a line from before lacks it and gets that value. Lengths "of a 1440 wide screen" are to be scaled where the screen is another.

    static final int BLUR = 0;          // softness of what lies behind (sigma), pixels of a 1440 wide screen. 0: sharp between the cards, and in them as the look started, see sharp
    static final int DIM = 1;           // darkness of the app between, above and below the cards, %. Inside a card it does not count
    static final int SEE = 2;           // how much shows through the cards, %, where it is dark behind them; the brighter it is there, the less. 0: they are solid, the tiles need not be, see see()
    static final int RIM = 3;           // light on the edge of the glass, %
    static final int BEND = 4;          // how far the edge bends the picture, pixels of a 1440 wide screen
    static final int TINT = 5;          // colour on switched-off tiles, %. 0: they are no glass of their own, only a ring on the card
    static final int GLOW = 6;          // neon glow outside the outline, %
    static final int STRIP = 7;         // strength of the glass status bar strip, %
    static final int FADE = 8;          // how far that strip runs out below the bar, pixels of a 1440 wide screen
    static final int MIRROR = 9;        // 1: that strip mirrors what lies below it. Read and kept; nothing draws it yet
    static final int SWEEP = 10;        // light that runs over the card on opening, % of the designed strength
    static final int PRESS = 11;        // a tile that grows and lights up under the finger, % of the designed strength
    static final int MELT = 12;         // pieces that flow together, % of the designed strength
    static final int ARRIVE = 13;       // when the glass is complete while pulling: at 25 + .7 * arrive % of the way
    static final int SPEED = 14;        // of all movements, %; larger is faster
    static final int BOUNCE = 15;       // swing at the end of a movement, %
    static final int SIZE = 16;         // of everything, %
    static final int ROUND = 17;        // corner, pixels of the 8T
    static final int WIDTH = 18;        // outline, tenths of a pixel of the 8T; 0 is none
    static final int SHAPE = 19;        // of the tiles: 0 circle, 1 rounded square, 2 square, 3 squircle, 4 teardrop
    static final int GIVE = 20;         // how far the panel gives when it is pulled beyond its end, pixels of a 1440 wide screen
    static final int EDGE = 21;         // light that runs once round the card after opening, %
    static final int GLITCH = 22;       // 0 off, 1 rarely, 2 always

    private static final String[] NUMBER = {"blur", "dim", "see", "rim", "bend", "tint", "glow", "strip", "fade", "mirror",
            "sweep", "press", "melt", "arrive", "speed", "bounce", "size", "round", "width", "shape", "give", "edge", "glitch"};
    /**
     * How soft the phone's live blur is, measured on the owner's phone: the sigma of a Gaussian that softens as much, and the radius Samsung's call has to be asked for, both in
     * pixels of a screen 1440 wide. Straight lines between them. 250 is the most One UI itself uses, so nothing gets softer than 91. (43.86 is .43 of 102, what version 1.1
     * reckoned with for the look "glass", which stays as it is; and .43 of 77 is that on a screen 1080 wide.)
     */
    private static final float[] SOFTNESS = {0, 4.3f, 7.8f, 10.7f, .43f * 77, .43f * 102, 91}, REACH = {0, 8, 16, 24, 77, 102, 250};

    /** The radius to ask for, so that the live blur gets as soft as this sigma, at most 250. The one place for it: the panel, the strip and all other glass. */
    static int radius(float sigma) { return Math.round(between(SOFTNESS, REACH, sigma)); }

    /** How soft that is then: the sigma a picture needs to look the same. */
    static float softness(float radius) { return between(REACH, SOFTNESS, radius); }

    private static float between(float[] from, float[] to, float v) {
        int i = 1;
        while (i < from.length - 1 && v > from[i]) i++;
        return to[i - 1] + (to[i] - to[i - 1]) * Math.max(0, Math.min(1, (v - from[i - 1]) / (from[i] - from[i - 1])));
    }

    static final int[] MIN = {0, 0, 0, 0, 0, 0, 0, 0, 20, 0, 0, 0, 0, 0, 50, 0, 75, 0, 0, 0, 0, 0, 0};
    static final int[] MAX = {110, 100, 100, 150, 120, 100, 80, 100, 240, 1, 200, 200, 200, 100, 200, 100, 115, 60, 60, 4, 80, 100, 2};

    /**
     * The look the values started from. The word also stands for what the line does not name (curve, colourfulness, polish, gloss),
     * so the numbers behind a word never change in an update: a better "glass" gets a new word, and an old line looks the same for ever.
     */
    static final int TODAY = 0, GLASS = 1, CLEAR = 2;
    private static final String[] WORD = {"today", "glass", "clear"};
    /** What the page of the first drafts wrote after a slider had been moved. Still read, never written, because it does not say where the values started. */
    private static final String CUSTOM = "custom";
    private static final int[][] START = {          // strip is 100 everywhere: whether there is one says its own switch, and 0 would stay when another look is chosen
            {0, 62, 0, 0, 0, 0, 0, 100, 120, 0, 0, 0, 0, 50, 100, 0, 100, 33, 30, 0, 0, 0, 0},
            {44, 55, 60, 75, 46, 45, 16, 100, 120, 0, 100, 100, 100, 50, 100, 0, 100, 33, 30, 0, 56, 0, 0},
            {30, 50, 80, 100, 64, 30, 26, 100, 120, 0, 100, 100, 100, 50, 100, 0, 100, 33, 30, 0, 56, 0, 0}};
    /** Own, curve, colourfulness, polish and gloss of the three looks. They have no slider. */
    private static final float[][] HIDDEN = {{1, 1, 1, 0, 0}, {.62f, 1.25f, 1.35f, .75f, .35f}, {.62f, 1.45f, 1.5f, 1, .5f}};

    /**
     * What something can lie on: a card, a pane that floats over an app (pop-up, volume bar), the glass of a switched-off tile (instead of the card, not on top of it),
     * the music card, the front window of the charging picture and the two behind it, and the app itself between the cards.
     */
    static final int CARD = 0, PANE = 1, TILE = 2, MUSIC = 3, WINDOW = 4, REAR = 5, APP = 6;
    /** How the glass of each differs from a card's: share of its own colour (0: the look's own), and by how much SEE and the curve are multiplied. */
    private static final float[] OWN = {0, .78f, 0, .8f, .5f, .5f}, SEEN = {1, .92f, 1.12f, 1, .92f, .92f * .8f}, CURVED = {1, 1.25f, 1.75f, 1, 1.25f, 1.25f};
    /** The glass of a tile goes so far towards so much of the icons' colour when TINT is 100, and gets so much light on top, without TINT and by a TINT of 100. */
    private static final float DYE = .24f, DEEP = .67f, LIFT = .035f, LIFT_TINT = .03f;
    /** So much shows through a glass tile at least, as SEE, or on a solid card it could not be one. No look the app comes with has less. */
    private static final float CLEAREST = .4f;
    /** The gloss on a tile where its icon has the most of it, at the icon's upper end, for a gloss of 1. And how much of its colour a lit tile has of its own (Glass). */
    private static final float SHINE = .115f, FULL = .955f;
    /** That light in blue, green and red. */
    private static final float[] LIFTED = {1, 1, .85f};

    /** The four colours: outline, switched on, icons, cards. */
    static final int LINE = 0, LIT = 1, ICON = 2, BODY = 3;
    private static final String[] COLOUR = {"line", "lit", "icon", "glass"};
    private static final int[] FIRST = {0x00F0FF, 0xFCEE0A, 0x00F0FF, 0x1B1D1F};
    /**
     * Ready sets of the four: the original, red, green, violet, ice. The page has the names. They are exactly those of the page with the first drafts, which the owner
     * approved. On glass over a white app some of them could not be read: there, and only there, drawn() makes them lighter.
     */
    static final int[][] SETS = {FIRST.clone(), {0xFF3148, 0xFF3148, 0xFF6B78, 0x1F1416}, {0x2BFF88, 0xC6FF3D, 0x2BFF88, 0x141F19}, {0xB25CFF, 0xFCEE0A, 0xCF9BFF, 0x1A1524}, {0xDFE9F2, 0xFFFFFF, 0xDFE9F2, 0x1C2026}};

    /** So many looks of the owner's own are kept. */
    static final int MOST = 30;
    /** Contrast "Manage" and "Clear all" need where they lie on the darkened app: a little less than the original itself has over a white one, 4.40. */
    static final float FEET = 4.35f;
    /** Contrast by WCAG 2 that text of this size needs, and an icon or another shape. */
    static final float WORDS = 4.5f, SIGN = 3;

    final int base;
    private final int[] n, c;

    // ---- worked out once from the above, so that drawing only reads fields. For the original every one of them is the constant of Look it takes the place of

    /** The four colours, opaque, as they were chosen. What is lit and what is in the icons' colour is drawn as drawn() says. */
    final int line, lit, icon, body;
    /** The line between two messages, the ring of a switched-off tile, the icon of a tile that is not available, the icon on the lit disc. */
    final int between, ring, none, onLit;
    /** On glass: the colour a switched-off tile is dyed with, opaque, and its ring, with its opacity. It is .35 of the way from ring to line; a finger on the tile takes it to .85. */
    final int film, halo;
    /** How far a tile is dyed with film, 0..1, and the light it gets on top, times .85, 1, 1 for red, green and blue. Both 0 without glass. */
    final float tile, lift;
    /**
     * White (black on a light card), stronger on glass where it would be hard to read: title and soft in messages, groove (the empty part of a progress bar) and
     * track (that of a slider). text is for the names of tiles; plain has full strength.
     */
    final int title, text, soft, track, groove, press, pressCard, plain;
    /** "Manage" and "Clear all". They lie directly on the darkened app; in a glass look that is softened and there is bare() for them. Only where nothing can be soft they get a small pane of their own: there it is drawn(ICON, CARD, ...). */
    final int foot;
    /** A light card, with black writing on it. */
    final boolean pale;
    /** glassy: a look with glass; without it BLUR, SEE, RIM, BEND, TINT and GLOW are kept but draw nothing. original: the 8T's own four colours. */
    final boolean glassy, original;
    /** The messages, the song and the way out move as they do with glass, not as in version 1.0. Also where the phone can make none just now, see flat(): what is solid then is still the same look. */
    final boolean flows;
    /**
     * The glass of a card, for the formula below: share of its own colour that stays, share of what lies behind that comes through where it is black, how much less
     * that gets the brighter it is, and how much more colourful it gets. For the other surfaces: own(on), see(on), curve(on); colourful is the same for all.
     */
    final float own, see, curve, colourful;
    /** How much a card covers of what lies behind it, and a pane that floats over an app, when nothing is known about what that is: as if it were white. See pane(). */
    final float cover, floating;
    /** Darkness of the screen between the cards, 0..1. Outline, corner and give in pixels of the 8T, for U.f(). */
    final float dark, width, round, give;
    /** Width of a tile's ring: as the outline, on glass a little finer, but never gone, or a switched-off tile would have no shape. */
    final float ringWidth;
    /** Width of the ring rim() gives: the same, and up to two and a half times that the nearer the chosen colour is to the card's own, because then the ring is all that says it is lit. */
    final float rimWidth;
    /** Radius of Samsung's live blur, see radius(), and softness of a picture (sigma), both in pixels of a 1440 wide screen. 0 without glass. sharp: this counts only inside the cards, between them the screen stays as it is. */
    final int radius;
    /** The same for glass that is small or soon gone, a pop-up or the charging picture: three quarters as soft (77 in the look "glass"), as softer than behind the panel would only cost. */
    final int brief;
    final boolean sharp;
    final float sigma;
    /** Where on the way of opening (0..1) the glass is complete; factor for the speed of the springs; their damping, 1 is no swing. */
    final float arrive, pace, damping;
    final float polish, gloss;

    /** Icons (lit parts) and cards have the colours of one of the SETS. Those were approved as they are; with others drawn() counts the gloss and what else the glass does to them. */
    private final boolean known, knownLit;

    private Skin(int base, int[] n, int[] c) { this(base, n, c, base != TODAY); }

    private Skin(int base, int[] n, int[] c, boolean flows) {
        this.base = base;
        this.flows = flows;
        this.n = n;
        this.c = c;
        glassy = base != TODAY;
        original = Arrays.equals(c, FIRST);
        line = 0xFF000000 | c[LINE];
        lit = 0xFF000000 | c[LIT];
        icon = 0xFF000000 | c[ICON];
        body = 0xFF000000 | c[BODY];
        boolean a = false, b = false;
        for (int[] s : SETS) {
            a |= s[ICON] == c[ICON] && s[BODY] == c[BODY];
            b |= s[LIT] == c[LIT] && s[BODY] == c[BODY];
        }
        known = a;
        knownLit = b;
        dark = n[DIM] / 100f;
        own = HIDDEN[base][0];
        see = glassy ? n[SEE] / 100f : 0;
        curve = HIDDEN[base][1];
        colourful = HIDDEN[base][2];
        polish = HIDDEN[base][3];
        gloss = HIDDEN[base][4];
        tile = glassy ? DYE * n[TINT] / 100 : 0;
        lift = tile > 0 ? LIFT + LIFT_TINT * n[TINT] / 100 : 0;
        cover = 1 - through(1);
        floating = 1 - through(PANE, 1);
        width = n[WIDTH] / 10f;
        ringWidth = Math.max(2, glassy ? .8f * width : width);
        int far = 0;
        for (int s = 0; s <= 16; s += 8) far = Math.max(far, Math.abs((c[LIT] >> s & 255) - (c[BODY] >> s & 255)));
        rimWidth = ringWidth * (1 + 1.5f * Math.max(0, 1 - far / 64f));
        round = n[ROUND];
        give = n[GIVE] * .75f;                                      // the 8T's screen is 1080 wide
        sharp = glassy && n[BLUR] == 0;
        sigma = sharp ? START[base][BLUR] : glassy ? n[BLUR] : 0;
        radius = radius(sigma);
        brief = radius(.755f * sigma);
        arrive = .25f + n[ARRIVE] * .007f;
        pace = n[SPEED] / 100f;
        damping = 1 - n[BOUNCE] * .006f;

        ring = faint(c[BODY], c[LINE], .842f, .467f, .40f);
        none = glassy ? icon & 0x73FFFFFF : faint(c[BODY], c[ICON], .94f, .70f, .258f);     // the opaque one drowns in a card that an app shines through
        film = mix(0xFF000000, icon, DEEP);
        halo = c[LINE] == FIRST[LINE] && c[BODY] == FIRST[BODY] ? 0xF2289AA3 : mix(ring, line, .35f) & 0xF2FFFFFF;       // version 1.1 has rounded one of the three up
        onLit = onLit(lit);
        // whichever of white and black can be read better where it is hardest, as the grey text of messages: for white that is over a white app, for black over a black
        // one, on a card or on what floats. On no card both can be read well, so nothing that is fine in white turns black
        int grey = glassy ? 0xD1000000 : 0xB2000000;
        int ink = weakest(grey | 0xFFFFFF, 1) >= weakest(grey, 0) ? 0xFFFFFF : 0;
        plain = 0xFF000000 | ink;
        pale = ink == 0;
        title = ink | (glassy ? 0xED000000 : 0xDD000000);
        text = ink | 0xD8000000;
        int strong = grey >>> 24;                                   // up to the strength of text, where a very clear glass asks for it: Ice on "clear" does
        while (glassy && strong < 0xD8 && weakest(strong << 24 | ink, ink == 0 ? 0 : 1) < WORDS) strong++;
        soft = ink | strong << 24;
        track = ink | (glassy ? 0x29000000 : 0x1E000000);
        groove = ink | (glassy ? 0x4E000000 : 0x1E000000);
        press = ink | 0x30 << 24;
        pressCard = ink | 0x18 << 24;
        between = glassy ? ink | 0x21 << 24 : mix(body, plain, .10f);
        // the original's cyan stays whatever the darkness is, another colour as long as it can be read over a white and over a black app; else it or white, whichever can be read better
        float bare = Math.min(contrast(icon, APP, 1), contrast(icon, APP, 0));
        foot = glassy || c[ICON] == FIRST[ICON] || bare >= FEET || bare >= contrast(0xFFFFFFFF, APP, 1) ? icon : 0xFFFFFFFF;
    }

    // ---- the colour of a card. THE one place for it: the glass paints by it, colours of other apps are made readable against it, and Guard asks it.
    //
    //      card = own * its colour + through * seen, each of the three parts at most 1
    //      through = see / (1 + curve * light)             light: how bright it is behind, .2126 red + .7152 green + .0722 blue, of the values as they are stored
    //      seen = light + colourful * (behind - light)     at least 0
    //
    // behind is the softened screen as it is, NOT darkened: the panel's darkness lies between the cards and never inside one. Over black a card is own of its colour.

    /** Share of its own colour that stays: 1 without glass. */
    float own(int on) { return on == APP ? 0 : !glassy ? 1 : OWN[on] > 0 ? OWN[on] : own; }
    /** Share of what lies behind that comes through where that is black, and how much less it gets with more light. A tile's can be more than 1. */
    float see(int on) { return on == APP ? 1 - dark : on != TILE ? see * SEEN[on] : tile > 0 ? Math.max(see, CLEAREST) * SEEN[on] : see; }
    float curve(int on) { return on == APP ? 0 : on == TILE && tile == 0 ? curve : curve * CURVED[on]; }

    /** Share of what lies behind that comes through a card where it is this bright, 0..1; and through one of the others. */
    float through(float light) { return through(CARD, light); }
    float through(int on, float light) { return see(on) / (1 + curve(on) * Math.max(0, Math.min(1, light))); }

    /** The colour of a card over an app of this brightness (1 white, 0 black) when the panel is open. */
    int card(float behind) { return shown(CARD, behind, behind, behind); }

    /** The same for a pop-up or the volume bar. */
    int over(float behind) { return shown(PANE, behind, behind, behind); }

    /** And for a switched-off tile: a glass of its own, a little clearer, dyed with the icons' colour and with some light on it. The gloss is not in here: up to .059 x gloss more in the middle of the tile, twice that at the upper end of the icon. */
    int disc(float behind) { return shown(TILE, behind, behind, behind); }

    /** The whole formula, for a coloured screen behind, 0..1 each. */
    int shown(int on, float red, float green, float blue) { return shown(on, body, red, green, blue); }

    /** The same for glass that has another colour than the cards: MUSIC has the cover's. */
    int shown(int on, int body, float red, float green, float blue) {
        int o = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) o |= (int) Math.round(part(s, on, body, red, green, blue)) << s;
        return o;
    }

    /** One of the three parts of that colour, 0..255 and not rounded. A tile's own colour and what comes through are cut off at 1 only when it is finished, as on the glass. */
    private double part(int shift, int on, int body, float red, float green, float blue) {
        double light = .2126 * red + .7152 * green + .0722 * blue, behind = shift == 16 ? red : shift == 8 ? green : blue;
        double v = own(on) * (body >> shift & 255) / 255 + through(on, (float) light) * Math.max(0, light + colourful * (behind - light));
        if (on == TILE) v += (DEEP * (icon >> shift & 255) / 255 - v) * tile + lift * LIFTED[shift / 8];
        return 255 * Math.max(0, Math.min(1, v));
    }

    /** Contrast (WCAG 2, 1 to 21) of a colour, with its opacity, on this over an app so bright. Not rounded to whole levels on the way, because one of the 255 is up to 2 % of it. */
    float contrast(int colour, int on, float behind) { return contrast(colour, on, body, behind); }

    /** The same on glass that has another colour than the cards. For MUSIC always this one, with the cover's. */
    float contrast(int colour, int on, int body, float behind) {
        float a = (colour >>> 24) / 255f, card = 0, ink = 0;
        for (int s = 0; s <= 16; s += 8) {
            float p = (float) part(s, on, body, behind, behind, behind);
            card += BRIGHT[s / 8] * linear(p);
            ink += BRIGHT[s / 8] * linear(p + ((colour >> s & 255) - p) * a);
        }
        return (Math.max(card, ink) + .05f) / (Math.min(card, ink) + .05f);
    }

    // ---- the colours that have to be read, as they are drawn

    /**
     * The colour (LIT or ICON) to draw with on this glass while it is so bright behind it, 0 black to 1 white, not darkened; 1 where nobody knows. It is the chosen one
     * as long as that can be read there: the icons' colour as WORDS, because the date and the buttons in messages have it too, on a tile and for what is lit as a SIGN. Else it
     * goes towards white, on a light card towards black: as much more (less) of red, green and blue as it takes, so cyan stays cyan and nothing jumps while a video plays
     * behind. Where even white is not enough it is white, and Guard says so. Never for outline and card, and without glass only for what is lit.
     * On a switched-off tile the gloss counts too, and a lit tile is never quite as bright as its colour; not with the colours of the SETS, which were approved as they are.
     * A colour that can be read in the other direction, black icons on a card that is just dark enough for white writing, stays if that holds over a black and over a white app.
     * Makes no object, but works out some powers: a view keeps the result and asks again when the brightness has changed.
     */
    int drawn(int which, int on, float behind) { return drawn(which, on, body, behind); }

    /** The same on glass that has another colour than the cards. For MUSIC always this one, with the cover's. */
    int drawn(int which, int on, int body, float behind) {
        int end = plain(on, body);
        float shine = shine(on);
        return readable(which, on, end, bright(on, body, Math.max(0, Math.min(1, behind)), shine), bright(on, body, end == 0xFF000000 ? 1 : 0, 0), which == LIT && glassy && on == CARD && end != 0xFF000000 && !knownLit ? FULL : 1);
    }

    /** And where the phone cannot make glass or the look has none, so that body lies there in full, on a CARD, a PANE or a TILE. */
    int solid(int which, int on) { return readable(which, on, plain, light(body), light(body), 1); }

    /** card: how bright the glass is; near: how bright it is where it comes nearest to a colour on the other side of it, over whatever app; full: how much of the colour is there. */
    private int readable(int which, int on, int end, float card, float near, float full) {
        int own = which == LINE ? line : which == LIT ? lit : which == ICON ? icon : body;
        if (which != LIT && (which != ICON || !glassy)) return own;
        boolean white = end != 0xFF000000;
        float is = light(own, full), wants = which == LIT || on == TILE ? SIGN : WORDS, need = (white ? (card + .05f) * wants : (card + .05f) / wants) - .05f;
        if (white ? is >= need : is <= need) return own;
        if ((white ? (near + .05f) / (is + .05f) : (is + .05f) / (near + .05f)) >= wants) return own;
        int from = 0, to = 255;
        while (to - from > 1) {
            int half = (from + to) / 2;
            float v = light(more(own, white ? half : -half), full);
            if (white ? v >= need : v <= need) to = half; else from = half;
        }
        return more(own, white ? to : -to);
    }

    /**
     * What is lit keeps the chosen colour: yellow made dark enough for a light card is no yellow any more, and red made light enough for one that a white app shines through is pink.
     * So whatever is large enough to be seen by its edge (a lit tile, the knob of a slider, a button) is filled with the chosen colour and has, where that does not stand out by
     * itself, a thin ring in the one that does around it, inside of its edge. Lines and words have only that one. drawn: what drawn() or solid() says for LIT there.
     */
    int face() { return lit; }

    /** The colour of that ring, 0 for none: the chosen colour stands out by itself. As wide as rimWidth. */
    int rim(int drawn) { return drawn != lit ? drawn : 0; }

    /**
     * The empty part of a progress bar whose full part has this colour. On glass it is strong, and a colour that was only just made light (dark) enough for the card would be lost
     * in it: the more it took, the fainter this is, down to what it is without glass.
     */
    int groove(int drawn) {
        if (!glassy || knownLit || drawn == lit) return groove;
        int by = 0;
        for (int s = 0; s <= 16; s += 8) by = Math.max(by, Math.abs((drawn >> s & 255) - (lit >> s & 255)));
        return groove & 0xFFFFFF | 0x4E - Math.min(48, by) << 24;
    }

    /**
     * "Manage" and "Clear all" of a glass look where nothing but the softened and darkened app lies below them: the icons' colour, towards white as far as that needs it.
     * The original's cyan stays, as it does without glass: a shadow below the words helps it over a white app.
     */
    int bare(float behind) {
        if (!glassy) return foot;
        if (c[ICON] == FIRST[ICON]) return icon;
        float light = Math.max(0, Math.min(1, behind)), wants = Math.min(FEET, contrast(0xFFFFFFFF, APP, light));
        if (contrast(icon, APP, light) >= wants && light(icon) >= linear(255 * light * (1 - dark))) return icon;
        int from = 0, to = 255;
        while (to - from > 1) {
            int half = (from + to) / 2, m = more(icon, half);
            if (contrast(m, APP, light) >= wants && light(m) >= linear(255 * light * (1 - dark))) to = half; else from = half;
        }
        return more(icon, to);
    }

    /** So many levels more of red, green and blue; what is full or empty stays so. 255 more is white. */
    private static int more(int c, int levels) {
        int o = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) o |= Math.max(0, Math.min(255, (c >> s & 255) + levels)) << s;
        return o;
    }

    /** What stands on the lit disc, when that is filled with this colour: black or white, whichever can be read better. For all the ready sets it is black. */
    static int onLit(int lit) { return ratio(0xFF000000, lit) >= ratio(0xFFFFFFFF, lit) ? 0xD8000000 : 0xD8FFFFFF; }

    /** White or black, opaque: which of the two can be read better on glass of another colour, over whatever app. For MUSIC, with the cover's; for the cards it is plain. */
    int plain(int on, int body) {
        if (on != MUSIC) return plain;
        int grey = soft & 0xFF000000;
        return contrast(grey | 0xFFFFFF, on, body, 1) >= contrast(grey, on, body, 0) ? 0xFFFFFFFF : 0xFF000000;
    }

    /** How bright this glass is over an app so bright, as light(). */
    private float bright(int on, int body, float behind, float shine) {
        float v = 0;
        for (int s = 0; s <= 16; s += 8) v += BRIGHT[s / 8] * linear(Math.min(255, (float) part(s, on, body, behind, behind, behind) + 255 * shine));
        return v;
    }

    /** The gloss that lies on a switched-off tile where its icon is hardest to see. Only below white writing: black gets easier to read by it. And not with the approved colours. */
    private float shine(int on) { return on == TILE && tile > 0 && !pale && !known ? SHINE * gloss : 0; }

    /** contrast() for the icon of a switched-off tile, with the gloss that drawn() counts. */
    float sign(int colour, float behind) {
        float a = light(colour), b = bright(TILE, body, behind, shine(TILE));
        return (Math.max(a, b) + .05f) / (Math.min(a, b) + .05f);
    }

    /** That on a card or on what floats, whichever is less. */
    private float weakest(int colour, float behind) { return Math.min(contrast(colour, CARD, behind), contrast(colour, PANE, behind)); }

    /**
     * What to paint, over a screen that is not darkened, where nothing but its brightness is known: its own colour at its own share, and as opacity what does not come
     * through. Over a grey as bright as that it comes out as shown() says. Paint is never lighter than its opacity, though: a light colour with a lot of SEE (a
     * card from 86 on), and any over something dark when hardly any opacity is left there, comes out darker than it should. A shader that adds the two shares itself does not have that limit.
     */
    int pane(int on, float light) { return pane(on, body, light); }

    /** The same for glass that has another colour than the cards. For MUSIC always this one, with the cover's; 1 as light where nothing is known. */
    int pane(int on, int body, float light) {
        double cover = Math.max(0, 1 - through(on, light) * (on == TILE ? 1 - tile : 1));     // more than all of it comes through a very clear tile over something dark
        int o = (int) Math.round(255 * cover) << 24;
        for (int s = 0; s <= 16; s += 8) o |= (int) Math.min(255, Math.round(part(s, on, body, 0, 0, 0) / Math.max(.001, cover))) << s;
        return o;
    }

    /** And where not even that is known: as if it were white, so CARD has cover as its opacity and PANE floating. Solid, where the phone cannot make glass, is body. */
    int pane(int on) { return pane(on, 1); }

    // ---- the numbers themselves

    int get(int which) { return n[which]; }
    /** A percentage as a share: 1 is as designed for SWEEP, PRESS and MELT, and in full for the others. */
    float share(int which) { return n[which] / 100f; }
    /** Without opacity: 0x00F0FF. */
    int colour(int which) { return c[which]; }

    /** Whether one of the numbers from..to is another one than in that look. With SEE among them the kind of look counts too, because the hidden values belong to the glass. */
    boolean differs(Skin than, int from, int to) {
        if (from <= SEE && to >= SEE && base != than.base) return true;
        for (int i = from; i <= to; i++) if (n[i] != than.n[i]) return true;
        return false;
    }

    // ---- another look

    static Skin of(int base) { return new Skin(base, START[base], FIRST); }

    /** How long something takes, given its time at a speed of 100 %. */
    int ms(int time) { return Math.round(time / pace); }

    /** With another number, kept within its range. */
    Skin with(int which, int v) {
        int[] m = n.clone();
        m[which] = Math.max(MIN[which], Math.min(MAX[which], v));
        return new Skin(base, m, c);
    }

    /** The cards have the colour the app comes with. */
    boolean first() { return c[BODY] == FIRST[BODY]; }

    /**
     * The same where the phone can make no glass: solid cards, and every colour as it was chosen as long as it can be read on them. Nobody chose it for that: the glass goes
     * by itself, with battery saving for example, and yellow icons on a white card, which the glass draws darker, would be gone with it. A look without glass keeps its colours.
     */
    Skin flat() { return glassy ? new Skin(TODAY, n, Guard.lift(new Skin(TODAY, n, c), ICON).c, true) : this; }

    /** With another colour. */
    Skin paint(int which, int rgb) {
        int[] m = c.clone();
        m[which] = rgb & 0xFFFFFF;
        return new Skin(base, n, m);
    }

    /** With one of the SETS of colours, or the four of another look. */
    Skin paint(int[] all) {
        int[] m = all.clone();
        for (int k = 0; k < m.length; k++) m[k] &= 0xFFFFFF;
        return new Skin(base, n, m);
    }
    int[] colours() { return c.clone(); }

    /** One of the app's own looks in place of this one: its glass, darkness and movement. Colours, size, corners, outline, shape and the strip stay as they are. */
    Skin on(int base) { return on(base, START[base]); }

    /** The same with glass, darkness and movement of another one, which may be one of the owner's own. */
    Skin on(Skin of) { return on(of.base, of.n); }

    private Skin on(int base, int[] of) {
        int[] m = of.clone();
        System.arraycopy(n, SIZE, m, SIZE, SHAPE - SIZE + 1);
        System.arraycopy(n, STRIP, m, STRIP, MIRROR - STRIP + 1);
        if (m[STRIP] == 0) m[STRIP] = START[base][STRIP];           // the plain look of the first drafts has 0. It would go from look to look, and the strip could not be seen
        return new Skin(base, m, c);
    }

    /** For a reset button: the numbers from..to of that look, with SEE among them also the kind of look. Glass is BLUR..GLOW, the strip STRIP..MIRROR, movement SWEEP..BOUNCE and GIVE..GLITCH. */
    Skin reset(Skin to, int from, int last) {
        int[] m = n.clone();
        System.arraycopy(to.n, from, m, from, last - from + 1);
        return new Skin(from <= SEE && last >= SEE ? to.base : base, m, c);
    }

    @Override public boolean equals(Object o) { return o instanceof Skin && base == ((Skin) o).base && flows == ((Skin) o).flows && Arrays.equals(n, ((Skin) o).n) && Arrays.equals(c, ((Skin) o).c); }
    @Override public int hashCode() { return 31 * (31 * base + Arrays.hashCode(n)) + Arrays.hashCode(c); }

    // ---- as text

    /** glass | blur 44 ... mirror 0 | sweep 100 ... bounce 0 | line 00f0ff ... glass 1b1d1f | size 100 round 33 width 30 shape 0 | give 56 edge 0 glitch 0 */
    @Override public String toString() {
        StringBuilder s = new StringBuilder(WORD[base]);
        for (int i = 0; i < NUMBER.length; i++) {
            if (i == SIZE) for (int k = 0; k < COLOUR.length; k++) s.append(k == 0 ? " | " : " ").append(COLOUR[k]).append(' ').append(hex(c[k]));
            s.append(i == BLUR || i == SWEEP || i == SIZE || i == GIVE ? " | " : " ").append(NUMBER[i]).append(' ').append(n[i]);
        }
        return s.toString();
    }

    /** What read() made of a text. */
    static final class Found {
        Skin skin;
        /** Stood in front of the look, or null. */
        String name;
        /** The text says which look the values start from. If not, only what it names is new. */
        boolean whole;
        /** Another look stands behind this one and was not read. lines() reads all that have a name. */
        boolean more;
        /** A whole look in which something is not named that every version has written: it was cut off on the way, or typed by hand. That is as in the app's own look. */
        boolean part;
        /** What was understood, the word for the look included; the colours among it; the words that were left out. */
        int known, colours, skipped;
    }

    /**
     * Reads what somebody typed, copied or shortened. A line with the word of a look gives the same look on every phone; without that word only what is named changes.
     * Of several looks it is the first one, and what people write above or below a look does not change it.
     * now: the look in use. Null: there is nothing of a look in the text. Never throws.
     */
    static Found read(String s, Skin now) {
        if (s == null) return null;
        Found f = new Found();
        List<Word> w = words(s);
        int at = 0;
        while (at < w.size() && !look(w, at, true)) at++;
        f.whole = at < w.size();
        if (!f.whole) at = -1;
        else if (at > 0 && w.get(at - 1).text.equals("|")) {    // of several lines only the last one in front of it: above that somebody has said something about it
            String before = s.substring(0, w.get(at - 1).from).trim();
            f.name = name(before.substring(Math.max(before.lastIndexOf('\n'), before.lastIndexOf('\r')) + 1));
        }
        int end = f.whole ? next(w, at) : w.size(), line = f.whole ? w.get(at).line : 0, far = (f.whole ? w.get(at).from : 0) + 2000;
        f.more = end < w.size();
        boolean talk = false;
        Integer[] v = new Integer[NUMBER.length], col = new Integer[COLOUR.length];
        for (int i = at + 1; i < end && w.get(i).from < far; i++) {         // what stands in front of the look is not read: one called "Glitch 2" must not switch anything on
            Word x = w.get(i);
            if (f.whole && x.line != line && !talk) talk = !rest(w, i, v, col);
            line = x.line;
            if (x.text.equals("|")) continue;
            String next = talk || i + 1 == end ? "" : w.get(i + 1).text;
            int k = Arrays.asList(COLOUR).indexOf(x.text), rgb = k < 0 ? -1 : colour(next);
            if (rgb >= 0) {
                col[k] = rgb;
                i++;
                continue;
            }
            k = Arrays.asList(NUMBER).indexOf(x.text);
            float q = k < 0 ? Float.NaN : number(next);
            if (Float.isNaN(q)) {
                f.skipped++;
                continue;
            }
            v[k] = Math.round(Math.max(MIN[k], Math.min(MAX[k], q)));
            i++;
        }
        for (Integer x : v) if (x != null) f.known++;
        for (Integer x : col) if (x != null) f.colours++;
        f.known += f.colours;
        if (!f.whole && f.known == 0) return null;
        int base = now.base;
        int[] n = now.n.clone(), c = now.c.clone();
        if (f.whole) {
            f.known++;
            for (int k = 0; k <= SHAPE; k++) f.part |= v[k] == null;
            for (Integer x : col) f.part |= x == null;
            base = Arrays.asList(WORD).indexOf(w.get(at).text);
            if (base < 0) {                     // "custom": say which one it must have been
                base = TODAY;
                int clear = 0;
                for (int k : new int[] {BLUR, SEE, RIM, BEND, TINT, GLOW}) if (v[k] != null) {
                    if (v[k] > 0) base = GLASS;
                    clear += v[k] == START[CLEAR][k] ? 1 : v[k] == START[GLASS][k] ? -1 : 0;
                }
                if (clear > 0) base = CLEAR;    // more of its numbers than of the other's are still there
            }
            n = START[base].clone();
            c = FIRST.clone();
            n[SIZE] = now.n[SIZE];              // how big it is suits a hand, not a look: only a text that names it changes it
        }
        for (int k = 0; k < n.length; k++) if (v[k] != null) n[k] = v[k];
        for (int k = 0; k < c.length; k++) if (col[k] != null) c[k] = col[k];
        f.skin = new Skin(base, n, c);
        return f;
    }

    /**
     * Whether this word says a look: there is a bar behind it, or it ends the text behind a bar, or it is all of the text. A line of its own is not enough: chats
     * write "Today" above the messages of the day. alone: nothing but a bar stands in front of it in its line, because "Red glass" and "Blue: clear" are names
     * somebody may give to a look.
     */
    private static boolean look(List<Word> w, int i, boolean alone) {
        if (!w.get(i).text.equals(CUSTOM) && !Arrays.asList(WORD).contains(w.get(i).text)) return false;
        boolean bar = i > 0 && w.get(i - 1).text.equals("|");
        if (i + 1 == w.size()) return i == 0 || bar;
        return w.get(i + 1).text.equals("|") && (!alone || i == 0 || bar || w.get(i - 1).line < w.get(i).line);
    }

    /**
     * Where the next look begins, or the end of the text: two of them are never mixed. Its name belongs to it if it has a line of its own; a field for a single
     * line makes a blank of the line break. With nothing between them it is none: of "glass | clear | blur 3" the first word counts.
     */
    private static int next(List<Word> w, int at) {
        for (int i = at + 3; i < w.size(); i++) {
            if (!look(w, i, false)) continue;
            int from = i;
            while (from > at && w.get(from - 1).line == w.get(i).line) from--;
            return from > at ? from : i;
        }
        return w.size();
    }

    /**
     * Whether the line that begins here is the rest of a look that was broken on the way. It is not when something is named again in it, or when it has a word that
     * says nothing here and no bar: then somebody tells what he thinks, and "only the size 5 % smaller" must not become the size.
     */
    private static boolean rest(List<Word> w, int i, Integer[] v, Integer[] col) {
        boolean bar = false, strange = false;
        for (int line = w.get(i).line; i < w.size() && w.get(i).line == line; i++) {
            String x = w.get(i).text;
            int n = Arrays.asList(NUMBER).indexOf(x), c = Arrays.asList(COLOUR).indexOf(x);
            if (n >= 0 && v[n] != null || c >= 0 && col[c] != null) return false;
            if (x.equals("|")) bar = true;
            else if (n < 0 && c < 0 && Float.isNaN(number(x)) && colour(x) < 0) strange = true;
        }
        return bar || !strange;
    }

    /**
     * A name as it may stand in front of a look: one line of at most 24 characters without a bar, and nothing that reads as a look itself. Null when nothing is left of it.
     * An emoji is never cut in half: the phone would store a question mark for what is left of it.
     */
    static String name(String s) {
        if (s == null) return null;
        StringBuilder t = new StringBuilder();
        for (int i = 0, x; i < s.length(); i += Character.charCount(x)) {
            x = s.codePointAt(i);
            if (x == '|' || Character.isWhitespace(x) || Character.isSpaceChar(x) || Character.isISOControl(x)) x = ' ';
            if (x == ' ' ? t.length() == 0 || t.charAt(t.length() - 1) == ' ' : Character.getType(x) == Character.SURROGATE) continue;
            if (t.length() + Character.charCount(x) > 24) break;
            t.appendCodePoint(x);
        }
        // blanks and marks nobody sees; then quotes around it, or around the whole line it stands in. Those of: The "best" are part of the name
        String n = bare(bare(t.toString()).replaceFirst("^[" + QUOTE + "]+([^" + QUOTE + "]*)[" + QUOTE + "]*$", "$1"));
        List<Word> w = words(n);
        return n.isEmpty() || !w.isEmpty() && look(w, 0, true) ? null : n;
    }

    private static String bare(String s) {
        int from = 0, to = s.length();
        while (from < to && blank(s.charAt(from))) from++;
        while (to > from && blank(s.charAt(to - 1))) to--;
        return s.substring(from, to);
    }

    private static boolean blank(char x) { return Character.isWhitespace(x) || Character.isSpaceChar(x) || Character.isISOControl(x) || Character.getType(x) == Character.FORMAT; }

    /** Every whole look of a text, one per line and in their order, also what has no name or the name of another one. The word of a look alone in a line is none: somebody writes about it. */
    static List<Found> all(String s, Skin now) {
        List<Found> out = new ArrayList<>();
        if (s == null) return out;
        if (s.length() > LONG) s = s.substring(0, Math.max(0, Math.max(s.lastIndexOf('\n', LONG), s.lastIndexOf('\r', LONG))));       // no half ones
        for (String l : s.split("[\r\n]+")) {
            Found f = read(l, now);
            if (f != null && f.whole && (f.name != null || f.known > 1)) out.add(f);
        }
        return out;
    }

    /** The owner's own looks as they are stored: "name | glass | blur 44 ...", one per line. What has no name or is no look is left out. */
    static Map<String, Skin> lines(String s, Skin now) {
        Map<String, Skin> out = new LinkedHashMap<>();
        for (Found f : all(s, now)) if (f.name != null && (out.size() < MOST || out.containsKey(f.name))) out.put(f.name, f.skin);
        return out;
    }

    static String lines(Map<String, Skin> m) {
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, Skin> e : m.entrySet()) {
            String name = name(e.getKey());
            if (name != null) s.append(s.length() > 0 ? "\n" : "").append(name).append(" | ").append(e.getValue());
        }
        return s.toString();
    }

    /** What chat programs and people put around a text: straight and curved quotes, backticks. Then the rest of what may stand at the ends of a word. */
    private static final String QUOTE = "\"`\u201C\u201D\u201E\u00AB\u00BB", AROUND = QUOTE + "'\u2018\u2019\u201A\u2039\u203A\u00B4()[]{}<>*_\u2026";

    /** So many characters of a text are looked at, at most. Thirty looks are a seventh of it. */
    private static final int LONG = 60000;

    /** One word of a text in small letters, where it begins and in which line. A bar is one too. */
    private static final class Word {
        final String text;
        final int from, line;

        Word(String text, int from, int line) {
            this.text = text;
            this.from = from;
            this.line = line;
        }
    }

    /** Cuts a text at spaces, line breaks, bars and the signs that stand between a word and its value. Never in the middle of a word, however long the text is. */
    private static List<Word> words(String s) {
        List<Word> out = new ArrayList<>();
        int from = 0, line = 0;
        for (int i = 0; i <= s.length() && from < LONG; i++) {
            char x = i < s.length() ? s.charAt(i) : ' ';
            if (!blank(x) && ",;:=|".indexOf(x) < 0) continue;
            int a = from, b = i;
            while (a < b && AROUND.indexOf(s.charAt(a)) >= 0) a++;
            while (b > a && (s.charAt(b - 1) == '.' || AROUND.indexOf(s.charAt(b - 1)) >= 0)) b--;
            if (b > a) out.add(new Word(s.substring(a, b).toLowerCase(Locale.ROOT), a, line));
            if (x == '|') out.add(new Word("|", i, line));
            if (x == '\n' || x == '\r') line++;
            from = i + 1;
        }
        return out;
    }

    /** With or without "#"; three, six or eight digits, of eight the opacity in front is not used. -1: it is no colour. */
    static int colour(String w) {
        if (w.startsWith("#")) w = w.substring(1);
        if (!w.matches("[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8}")) return -1;
        if (w.length() == 3) w = w.replaceAll("(.)", "$1$1");
        return Integer.parseInt(w.substring(w.length() - 6), 16);
    }

    /** Six small digits without "#", in every language of the phone. */
    static String hex(int rgb) { return String.format(Locale.ROOT, "%06x", rgb & 0xFFFFFF); }

    private static float number(String w) {
        if (w.endsWith("%")) w = w.substring(0, w.length() - 1);
        return w.matches("-?[0-9]+(\\.[0-9]+)?") ? Float.parseFloat(w) : Float.NaN;
    }

    // ---- arithmetic: the same as Look.mix and Color.luminance

    /** Opaque, t of the way from a to b. */
    static int mix(int a, int b, float t) {
        int o = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) o |= Math.round((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * t) << s;
        return o;
    }

    /** The original's dim cyans: the strong colour, taken back towards a grey as bright as itself, thinly over the card's colour. */
    private static int faint(int body, int strong, float grey, float colour, float share) {
        float g = grey * Math.max(strong >> 16 & 255, Math.max(strong >> 8 & 255, strong & 255));
        int o = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) {
            float p = body >> s & 255;
            o |= Math.round(Math.max(0, Math.min(255, p + (g + ((strong >> s & 255) - g) * colour - p) * share))) << s;
        }
        return o;
    }

    /** What blue, green and red give to the brightness of a colour. */
    private static final float[] BRIGHT = {.0722f, .7152f, .2126f};
    /** How bright a colour is, 0..1, without its opacity. */
    static float light(int c) { return light(c, 1); }
    private static float light(int c, float share) { return BRIGHT[2] * linear(share * (c >> 16 & 255)) + BRIGHT[1] * linear(share * (c >> 8 & 255)) + BRIGHT[0] * linear(share * (c & 255)); }
    private static float linear(float v) { return v <= .04045f * 255 ? v / 255 / 12.92f : (float) Math.pow((v / 255 + .055f) / 1.055f, 2.4f); }

    /** Contrast of two colours without opacity, 1 to 21 (WCAG 2). */
    static float ratio(int a, int b) {
        float x = light(a), y = light(b);
        return (Math.max(x, y) + .05f) / (Math.min(x, y) + .05f);
    }
}
