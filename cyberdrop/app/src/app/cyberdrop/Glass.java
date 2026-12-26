package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.SystemClock;
import java.util.function.LongConsumer;

/**
 * Glass as on the concept page the owner approved: what lies behind shows through, softened and richer in colour; the edge bends and polishes it,
 * light falls on it from the top left, the outline glows a little and a soft shadow lies around it.
 * Where the phone itself softens the screen below the window (LIVE), a pane is a hole in the panel's darkness with a thin film in it, and the phone fills the rest.
 * Everywhere else it is drawn whole, from the picture taken when the finger came down; without that picture it is nearly solid.
 * Everything is drawn in the panel's own pixels, which are the screen's. The panel makes one of these only when glass is wanted.
 */
final class Glass {
    /**
     * One kind of glass in one look: a card first, then what is different with the others.
     * Lengths as on the page: pixels of a screen 1440 wide, see px().
     */
    static final class Kind {
        private final int which;
        /** Its own colour, and how much of it there is. */
        int body;
        float own;
        /** How much shows through, how much less of that the brighter it is behind, and how colourful it gets. */
        float see, curve, colour;
        /** The bent edge: its width (below 1: a share of the radius), how far it reaches for its picture and how sharp that is. Then how much the whole pane enlarges. */
        float band, bend, polish, zoom;
        /** Light along the edge, over the upper half and everywhere; how much of the icons' colour is in the glass. */
        float rim, gloss, lift, tint;
        /** Width of the outline, the light it throws around the pane, and the shadow. */
        float line, neon, shade;
        /** Goes along with the panel: the edge that is strong at first, the light that runs over everything once. */
        boolean lively;

        Kind(int which, Skin s) {
            this.which = which;
            of(s);
        }

        void of(Skin s) {
            int on = which == TILE ? Skin.TILE : Skin.CARD;
            body = s.body;
            own = s.own(on);
            see = s.see(on);
            curve = s.curve(on);
            colour = s.colourful;
            band = 26 / .75f;
            bend = s.get(Skin.BEND);
            polish = s.polish;
            rim = s.share(Skin.RIM);
            line = s.width / .75f;
            neon = s.share(Skin.GLOW);
            shade = .45f;
            lively = which == PANE || which == TILE;
            if (which == TILE) {            // one that is off is a small lens of its own, in place of the card below it
                band = .62f;
                bend *= 1.15f;
                zoom = .16f;
                rim *= .95f;
                gloss = s.gloss;
                lift = s.lift;
                tint = s.tile;
                line = s.ringWidth / .75f;
                neon = 0;
                shade = .32f;
            } else if (which == ON) {       // one that is on: nearly solid, with a little light on it and around it
                body = s.lit;
                own = .955f;
                see = .10f;
                curve = colour = 1;
                band = .5f;
                bend = polish = line = 0;
                rim *= .9f;
                gloss = .9f * s.gloss;
                neon *= .55f;
                shade = .32f;
            } else if (which == HELD) {     // the knob of the brightness under a finger: a drop of clear glass with a yellow edge
                if (s.plain != 0xFF000000) {        // on a light card clear glass would be a dark spot: there it is of the card's own
                    body = s.lit;
                    own = .12f;
                }
                see = .6f;
                band = .7f;
                rim *= 1.2f;
                gloss = s.gloss;
                line = 2 / .75f;
                neon = .4f * Math.min(1, 6 * neon);
                shade = .3f;
            } else if (which != PANE) {     // the slider that stays alone over the screen, where nothing is darkened, and below words that would otherwise lie on the darkened app itself, see words()
                line = neon = 0;
                shade = which == ALONE ? .16f : .32f;
            }
        }
    }

    private static final int PANE = 0, TILE = 1, ON = 2, ALONE = 3, WORDS = 4, HELD = 5;
    /** The kinds, to name them by; each Glass has them in its own look. These here are those of the look "glass". */
    static final Kind CARD = new Kind(PANE, Skin.of(Skin.GLASS)), DISC = new Kind(TILE, Skin.of(Skin.GLASS)), LIT = new Kind(ON, Skin.of(Skin.GLASS)), ROW = new Kind(ALONE, Skin.of(Skin.GLASS)), FOOT = new Kind(WORDS, Skin.of(Skin.GLASS)), KNOB = new Kind(HELD, Skin.of(Skin.GLASS));

    /** CARDS: a picture too, but only inside the cards; between them the darkened screen itself goes on moving. */
    static final int FLAT = 0, LIVE = 1, PICTURE = 2, CARDS = 3;

    /** How the glass can be made right now. pictures: the service may look at the screen. */
    static int route(Context c, boolean pictures) {
        boolean trip = Findings.trip(c);                // the glass check has just sent the owner to look at it
        if (!Prefs.glassy(c) && !trip) return FLAT;     // a look without glass: not even a look at Samsung's classes
        int way = way(c, pictures, trip);
        return way != FLAT && pictures && !trip && Extras.look(c).sharp ? CARDS : way;       // soft only inside the cards: the phone's live blur would soften all of the screen
    }

    private static int way(Context c, boolean pictures, boolean trip) {
        int want = Prefs.glass(c) - 1;
        String off = SemBlur.off(c);
        if (want < 0 && SemBlur.REDUCED.equals(off)) return FLAT;
        if (want == LIVE ? SemBlur.missing() == null : want < 0 && off == null && (Prefs.ground(c) == 2 || trip || !pictures)) return LIVE;
        return !pictures ? FLAT : want == CARDS ? CARDS : PICTURE;
    }

    /**
     * A panel takes over the look in use and the way its glass is made. The one place for that, so the preview on the page shows what the panel of the service does. window: it
     * lies in one over the other apps. In the page it does not; the phone's live blur softens only what is below a window, so there a picture stands in for it.
     */
    static void wear(PanelView p, int route, boolean window) {
        p.even = window;
        // only inside the cards because the look says so: the panel sees to that itself, from one frame to the next while a finger is on the slider
        if (!window && (route == LIVE || route == CARDS && Prefs.glass(p.getContext()) != CARDS + 1)) route = PICTURE;
        p.wear(Looks.now(), route, window && Prefs.pour(p.getContext()));
    }

    /**
     * The phone's live blur can be used for a pane that is there for a few seconds (the extras). One in which moving things stand still is good enough for that.
     * Whatever else speaks against it (see SemBlur.off) does so here too: then such a pane is solid. That the panel may need a window of its own for its blur
     * (Prefs.pane) does not matter here, because the view that blurs draws nothing itself. Any process.
     */
    static boolean brief(Context c) {
        int want = Prefs.glass(c) - 1;
        if (want >= 0) return want == LIVE && SemBlur.missing() == null;
        String off = SemBlur.off(c);
        return off == null || off.equals(SemBlur.FROZE);
    }

    /** The original's ring of a switched-off tile. */
    static final int RING = Skin.of(Skin.GLASS).halo;
    /** Radius of the phone's live blur on a screen 1440 pixels wide, in the look "glass"; it softens like a sigma of 44 pixels, see Skin.radius(). */
    static final int BLUR = 102;
    /** How dark version 1.1 made the screen behind its glass, in percent, as long as the owner did not say otherwise. */
    static final int DIM = 55;

    private static final int APPEAR = 140;          // ms from "picture there" to "fully there"
    private static final int TURN = 700;            // ms in which a newer picture comes up over an older one
    private static final int CALM = 400;            // ms in which the bent edge goes when something moves behind it
    private static final int RUN = 950;             // ms the light takes on its way over the panes
    private static final float LEAST = .35f;        // something moves behind: it counts as at least this bright, or writing could drown in the next moment
    private static final float SOLID = .93f;        // how much a pane covers that has nothing soft to show
    private static final float LATE = 30;           // the cards flow into one another by less than that: their shadows begin to fall on one another
    private static final float AROUND = 72, BELOW = 84, FRAME = 60, BRIGHT = 90;    // how far shadow and light reach around a pane, and how far in from its edge something is to be computed, the last one while the light runs over it

    private final Paint fill = Look.fill(0), line = Look.line(0, 1), picture = new Paint(Paint.FILTER_BITMAP_FLAG), black = new Paint(), crown = new Paint(), floor = new Paint(), away = new Paint(), melt = new Paint(), meltCrown = new Paint(), punch = new Paint(), blank = new Paint();
    private final RectF whole = new RectF();
    private final RuntimeShader hole = make(HOLE);
    private final Glow shadow = new Glow(0xFF000000, .22f, 55, true);
    private Veil veil = new Veil(), older;          // older: only where pictures follow one another
    /** False: this phone refuses the shaders, then a pane is a plain film with a flat outline, as on the 8T. */
    private final boolean able = hole != null && veil.edge != null && veil.middle != null && veil.fade != null;
    private final LongConsumer again;
    /** The look, and the kinds as it makes them. */
    private Skin skin = Skin.of(Skin.GLASS);
    private final Kind[] kinds = {new Kind(PANE, skin), new Kind(TILE, skin), new Kind(ON, skin), new Kind(ALONE, skin), new Kind(WORDS, skin), new Kind(HELD, skin)};
    private int shape;                              // of the tiles
    private final Paint tilePunch = new Paint();    // only for the two shapes that are no box with even corners; so is tileHole
    private RuntimeShader tileHole;
    private Path tilePath, circle;                  // circle: the one in which a new colour spreads, for the ring of a lit tile
    private float tileSize;
    // brightness behind: now, before that and since when; asked: a colour of the last frame goes by it
    private Shot.Light light = Shot.Light.NONE, before;
    private long lightened;
    private boolean asked;
    private Shot.Pics pics;
    private long since, turned, moves, ran;         // when the first picture came; when a newer one took its place, 0: long ago; when something was seen to move behind the panel, 0: nothing does; when the light began to run, 0: it does not
    private float there, calm = 1, turn = 1, covered, most = 1;
    private boolean inside, bare, solid, pours;     // the picture only inside the cards; no live blur below; what is drawn next is drawn whole; the softness runs down from the top
    private float left = 1, tube = 1;               // how much of the softness is still there when the panel goes, and of the outline's light
    private float edge;                             // height of the strip with the clock
    private float run = -1, born = 1, join;         // how far the light has run, below 0 for no light; how much stronger the edge is than at the end; how far the cards flow into one another, in pixels
    private float[] sheet;                          // these cards, from the top down: upper and lower edge
    private int pieces;
    // the tile that is drawn next: how much of a finger is on it and where, what that adds to the light around it and in it, and whether it throws a shadow
    private float held, heldX, heldY, neon, lift;
    private boolean shaded = true;
    // while its new colour spreads: the circle, see spreads()
    private boolean spreads;
    private float frontX, frontY, front, inside1, outside1, evenly;
    /** How strong the shadows of the tiles are: less where they stand so close that each would darken the one beside it. */
    float near = 1;
    // what the shaders get, made once: nothing new in a frame
    private final float[] cut = new float[16], lens = new float[56], film = new float[16], fade = new float[12];

    /** again: asks for one more frame, so many ms from now. */
    Glass(LongConsumer again) {
        this.again = again;
        punch.setShader(hole);
        punch.setBlendMode(BlendMode.DST_OUT);
        blank.setBlendMode(BlendMode.DST_OUT);
        tilePunch.setBlendMode(BlendMode.DST_OUT);
        away.setBlendMode(BlendMode.DST_OUT);
        melt.setBlendMode(BlendMode.PLUS);
        meltCrown.setBlendMode(BlendMode.PLUS);
        show(null);
    }

    /** Another look. Nothing is made new, except the shaders of a tile that is a squircle or a drop, once. */
    void skin(Skin s) {
        if (s.equals(skin)) return;
        skin = s;
        for (Kind k : kinds) k.of(s);
        if (shape == s.get(Skin.SHAPE)) return;
        shape = s.get(Skin.SHAPE);
        tileSize = 0;
        tileHole = shape >= 3 ? make(shaped(HOLE, shape)) : null;
        tilePunch.setShader(tileHole);
        veil.shape(shape);
        if (older != null) older.shape(shape);
    }

    private static String shaped(String shader, int shape) { return shader.replace(BOX, shape == 3 ? SQUIRCLE : DROP); }

    private static RuntimeShader make(String text) {
        try {
            return new RuntimeShader(text);
        } catch (RuntimeException | LinkageError e) {
            Trail.add("glass shader refused: " + e.getMessage());
            return null;
        }
    }

    /** Pixels of this screen for pixels of the page. */
    private static float px(float page) { return U.f(.75f * page); }

    /** One picture of what lies behind the panel, and everything that is drawn with it. */
    private static final class Veil {
        final RuntimeShader fade = make(FADE), edge = make(LENS), middle = make(MIDDLE);
        final Paint all = new Paint(), rim = new Paint(), inner = new Paint(), tile = new Paint();
        /** The edge of a tile that has a shape of its own, else null. */
        RuntimeShader tileEdge;
        private final Shader[] copies = {NOTHING, NOTHING, NOTHING, NOTHING};
        private int from = 2;
        private BlendMode one, two;

        Veil() {
            all.setShader(fade);
            rim.setShader(edge);
            inner.setShader(middle);
        }

        void even(boolean on) {
            rim.setAntiAlias(on);
            inner.setAntiAlias(on);
        }

        void shape(int shape) {
            tileEdge = shape >= 3 ? make(shaped(LENS, shape)) : null;
            tile.setShader(tileEdge);
            tile.setBlendMode(one);
            if (tileEdge != null) between(tileEdge);
        }

        void show(Shot.Pics p) {
            if (fade == null || edge == null || middle == null) return;
            copies[0] = over(p == null ? null : p.fine, p);
            copies[1] = over(p == null ? null : p.mid, p);
            copies[2] = over(p == null ? null : p.soft, p);
            copies[3] = over(p == null ? null : p.deep, p);
            fade.setInputShader("fine", copies[0]);
            fade.setInputShader("mid", copies[1]);
            fade.setInputShader("soft", copies[2]);
            fade.setInputShader("deep", copies[3]);
            between();
            if (p != null) return;
            letGo(all);
            letGo(rim);
            letGo(inner);
            letGo(tile);
        }

        /** A paint holds on to what its shader was when it was last drawn, here the picture of the screen, and once the panel is closed nothing draws it again. */
        private static void letGo(Paint p) {
            Shader s = p.getShader();
            p.setShader(null);
            p.setShader(s);
        }

        /** from: the softness lies between this copy and the next. */
        void soft(int from) {
            if (from == this.from) return;
            this.from = from;
            if (edge != null && middle != null) between();
        }

        private void between(RuntimeShader edge) {
            edge.setInputShader("mid", copies[Math.min(1, from)]);
            edge.setInputShader("soft", copies[from]);
            edge.setInputShader("deep", copies[from + 1]);
        }

        private void between() {
            between(edge);
            if (tileEdge != null) between(tileEdge);
            middle.setInputShader("soft", copies[from]);
            middle.setInputShader("deep", copies[from + 1]);
        }

        /** How the edge and the middle of a pane meet what is there already; null: they lie over it. */
        void onto(BlendMode edge, BlendMode middle) {
            if (edge != one) {
                rim.setBlendMode(one = edge);
                tile.setBlendMode(edge);
            }
            if (middle != two) inner.setBlendMode(two = middle);
        }
    }

    /** The picture that lies behind the panel, or null when there is none (any more). A newer one comes up slowly over the older one. */
    void show(Shot.Pics p) {
        before = p == null || pics == null ? null : light;
        light = p == null ? Shot.Light.NONE : p.light;
        lightened = SystemClock.uptimeMillis();
        if (pics == null || p == null || older == null) {
            if (pics == null || p == null) since = SystemClock.uptimeMillis();
            turned = moves = 0;
            if (older != null) older.show(null);
        } else {
            Veil v = older;
            older = veil;
            veil = v;
            turned = SystemClock.uptimeMillis();
        }
        pics = p;
        veil.show(p);
    }

    /** Something moves behind the panel, and the picture is older than that. What is soft may lag behind, a sharp bent edge would show it: that one goes. */
    void moves() { if (moves == 0) moves = SystemClock.uptimeMillis(); }

    /**
     * What a newer picture shows is behind the phone's own blur now. Until the panel is closed the brightest of all that was seen there counts, and the darkest:
     * colours have to be readable over all of it, and must not go to and fro with a film or whatever moves there.
     */
    void also(Shot.Pics p) {
        if (pics == null) return;
        before = light;
        light = light.and(p.light);
        lightened = SystemClock.uptimeMillis();
    }

    /** Something that was drawn in the last frame goes by the brightness behind it: only then it is worth looking again. */
    boolean asked() { return asked; }

    /**
     * How bright it is behind this part of the screen, 0 black to 1 white, softened as in a card: at the brightest place for white writing (bright), at the darkest for black.
     * Where nobody knows it is the worst it can be. It never jumps, and counts in steps of a 64th.
     */
    float light(float l, float t, float r, float b, boolean bright) {
        int worst = bright ? 1 : 0;
        if (pics == null || there <= 0) return worst;
        asked = true;
        float v = light.at(l, t, r, b, bright);
        if (before != null) {
            float f = U.clamp01((SystemClock.uptimeMillis() - lightened) / (float) TURN);
            if (f < 1) {
                again.accept(33);
                v = U.lerp(before.at(l, t, r, b, bright), v, U.smooth(f));
            } else {
                before = null;
            }
        }
        v = 64 * U.lerp(worst, v, there);
        return U.clamp01((bright ? (float) Math.ceil(v - .01f) : (float) Math.floor(v + .01f)) / 64);
    }

    private boolean even = true;

    /**
     * False: the panel is not drawn pixel for pixel, as in the preview. With soft edges the screen would shine through between the parts a pane is put together from. On the real
     * screen they lie on whole pixels, there is nothing to shine through, and the paints stay those of version 1.1.
     */
    void even(boolean on) {
        even = on;
        punch.setAntiAlias(on);
        blank.setAntiAlias(on);
        veil.even(on);
        if (older != null) older.even(on);
    }

    /** What is not on a card lies on a softened screen. Else words() puts a pane of glass below it. */
    boolean softened() { return able && !inside && (!bare || pics != null); }

    /** FLAT, LIVE, PICTURE or CARDS, as route() found. */
    void made(int route) {
        inside = route == CARDS;
        solid = bare = route != LIVE;
        if (!bare || older != null) return;
        older = new Veil();
        older.even(even);
        older.soft(veil.from);
        older.shape(shape);
    }

    /** On: the softness of a picture runs down the screen with the finger. Else it comes everywhere at once, like the phone's own. */
    void pours(boolean on) { pours = on; }

    /** Softness of the background, given as radius of the phone's own blur, as a place between the four copies; a little beyond the softest one where the phone gets softer than that. */
    void soft(int radius) {
        float s = Skin.softness(radius), a = s < 9 ? 2 : s < 27 ? 9 : 27, b = s < 9 ? 9 : s < 27 ? 27 : 80;
        most = Math.max(0, (s < 9 ? 0 : s < 27 ? 1 : 2) + (float) (Math.log(Math.max(1, s) / a) / Math.log(b / a))) / 3;
        int from = Math.min(2, (int) (3 * most));
        veil.soft(from);
        if (older != null) older.soft(from);
    }

    Shot.Pics picture() { return pics; }

    /** Stands for a picture that is not there. */
    private static final Shader NOTHING = new BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);

    /** Without the filter mode the small copies would show up as blocks: a shader inside a shader does not ask the paint. */
    private static Shader over(Bitmap b, Shot.Pics p) {
        if (b == null) return NOTHING;
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        Matrix m = new Matrix();
        m.setScale(p.w / (float) b.getWidth(), p.h / (float) b.getHeight());
        s.setLocalMatrix(m);
        return s;
    }

    /** How much of what lies behind shows through where that is so bright, 0..1. */
    private static float through(Kind k, float light) { return k.see / (1 + k.curve * light); }

    /** The colour of a cover as the glass of its player takes it: darker if white writing would not stand out from it over a white app; for black writing, on light cards, the other way round. */
    static int film(Skin s, int cover) {
        int c = cover;
        for (float k = 1; k > .1f && !stands(s, s.title >>> 24, c); k -= .04f) c = Look.mix(s.plain ^ 0xFFFFFF, cover, k);
        return c;
    }

    /** White or black for the small writing on that: stronger than on other cards as far as it has to be. */
    static int writing(Skin s, int film) {
        int a = s.soft >>> 24, most = s.title >>> 24;
        while (a < most && !stands(s, a, film)) a += 2;
        return a << 24 | s.plain & 0xFFFFFF;
    }

    private static boolean stands(Skin s, int strength, int film) {
        float own = s.own(Skin.MUSIC), v = s.plain == 0xFF000000 ? 0 : 255 * s.through(1);
        int under = Color.rgb(Math.min(255, Math.round(own * Color.red(film) + v)), Math.min(255, Math.round(own * Color.green(film) + v)), Math.min(255, Math.round(own * Color.blue(film) + v)));
        return NoteCard.Contrast.ratio(Look.mix(under, s.plain, strength / 255f), under) >= 4.5f;
    }

    /** 0 until there is a picture, then up to 1 within APPEAR, so that nothing jumps when it comes late. */
    private float arrived() {
        if (pics == null) return 0;
        float t = U.clamp01((SystemClock.uptimeMillis() - since) / (float) APPEAR);
        if (t < 1) again.accept(0);
        return t;
    }

    /** 1 as long as nothing moves behind the panel, then down to 0 within CALM. */
    private float calm() {
        if (moves == 0) return 1;
        float t = U.clamp01((SystemClock.uptimeMillis() - moves) / (float) CALM);
        if (t < 1) again.accept(0);
        return 1 - t;
    }

    /** How far the newest picture has come up over the one before. Thirty steps a second are plenty for something this soft. */
    private float turned() {
        if (turned == 0) return 1;
        float t = U.clamp01((SystemClock.uptimeMillis() - turned) / (float) TURN);
        if (t < 1) {
            again.accept(33);
            return t * t * (3 - 2 * t);
        }
        turned = 0;
        older.show(null);
        return 1;
    }

    /** From now on the light runs once over all panes, from the top left of each to its bottom right. */
    void sweep() { if (skin.get(Skin.SWEEP) > 0) ran = SystemClock.uptimeMillis(); }

    private float run() {
        if (ran == 0) return -1;
        float t = (SystemClock.uptimeMillis() - ran) / (float) skin.ms(RUN);
        if (t < 1) {
            again.accept(0);
            return t;
        }
        ran = 0;
        return -1;
    }

    /** Once per frame, first of all. covered: 1 when nothing may show through. */
    void begin(float covered) {
        this.covered = covered;
        solid = bare;
        asked = false;
        there = arrived();
        calm = calm();
        turn = turned();
        run = run();
        born = 1;
        join = 0;
    }

    /**
     * After begin(), as long as the panel is on its way. born: so much wider and stronger than at the end the bent edge is now.
     * join: the cards flow into one another over so many of the page's pixels, up to 1 they are separate; at: upper and lower edge of the first n/2 cards, from the top down.
     */
    void flow(float born, float join, float[] at, int n) {
        this.born = born;
        this.join = join > 1 ? px(join) : 0;
        sheet = at;
        pieces = n;
    }

    /** For a pane that is not the panel's, as in the glass check. The panel's darkness no longer lies below a pane, so where that would be does not matter. */
    void begin(float dark, float top0, float top1, float bottom0, float bottom1, float strength, float swell) { begin(0); }

    /** How much of the panel's darkness is there: none at first, nearly all of it at three quarters of the way, as in the Android of the 8T. So the screen gets soft first, then dark. */
    static float dusk(float open) { return dusk(open, Skin.of(Skin.GLASS)); }

    /** The same where the glass is complete sooner or later on the way: the darkness keeps its place behind the softness, and always ends with the way. */
    static float dusk(float open, Skin s) {
        if (s.get(Skin.ARRIVE) != 50 && open > 0 && open < 1) open = (float) Math.pow(open, Math.log(.6) / Math.log(s.arrive));
        float f = 1.2f * open - .2f;
        return f <= 0 ? 0 : open >= 1 ? 1 : (float) Math.pow(1 - .5 * (1 - Math.cos(Math.PI * (1 - f) * (1 - f))), .8);
    }

    /** How far down the softness has poured, as a share of the screen: where it ends, and up to where it is full. */
    static float ends(float open) { return Math.min(1, open * 1.35f); }
    static float fullTo(float open) { return U.clamp01(open * 1.35f - .35f); }

    // ---- behind the cards

    /** Sizes of the panel. strip: height of the strip with the clock. */
    void size(int h, float strip) {
        edge = strip;
        float up = 1.5f * strip, from = strip - U.f(47.25f), to = strip + U.f(18);
        crown.setShader(run(0, up, y -> .5f * (1 - U.smooth(y / up))));
        floor.setShader(run(h - U.dp(96), h, y -> .33f * U.smooth(U.part(y, h - U.dp(96), h))));
        away.setShader(run(from, to, y -> 1 - U.smooth(U.part(y, from, to))));
        melt.setShader(run(from, to, y -> 1 - U.smooth(U.part(y, from, to))));
        meltCrown.setShader(run(0, to, y -> .5f * (1 - U.smooth(U.clamp01(y / up))) * (1 - U.smooth(U.part(y, from, to)))));
    }

    private interface Dark { float at(float y); }

    /** Black from one height to another, as strong as d says. */
    private static LinearGradient run(float from, float to, Dark d) {
        int n = 17;
        int[] c = new int[n];
        for (int i = 0; i < n; i++) c[i] = Math.round(255 * U.clamp01(d.at(U.lerp(from, to, i / (n - 1f))))) << 24;
        return new LinearGradient(0, from, 0, to, c, null, Shader.TileMode.CLAMP);
    }

    /** The picture itself over the live screen, softer the further the panel is open. Only where the phone draws no blur of its own. */
    void backdrop(Canvas c, int w, int h, float open) {
        if (there <= 0 || open <= 0) return;
        if (able && c.isHardwareAccelerated()) {
            // the least softened copy looks like the screen itself: it may come fast
            float a = Math.min(1, 4 * there) * (pours ? 1 : U.part(open, 0, .08f)), front = open * 1.35f * h;
            place(open, a);
            fade[0] = front - .35f * h;
            fade[1] = front;
            fade[3] = pours ? .35f : 0;
            veils(c, w, pours ? Math.min(h, front) : h);
            return;
        }
        whole.set(0, 0, w, h);
        for (int i = 0; i < 3; i++) {
            float a = U.part(open, STEPS[i], STEPS[i + 1]);
            if (a <= 0) break;
            if (i < 2 && open >= STEPS[i + 2]) continue;        // hidden below the next one
            picture.setAlpha(Math.round(255 * a * there));
            c.drawBitmap(i == 0 ? pics.mid : i == 1 ? pics.soft : pics.deep, null, whole, picture);
        }
    }

    /** Without the shader: how far open the panel is when one copy after the other is fully there. */
    private static final float[] STEPS = {0, .10f, .35f, 1};

    private void place(float open, float a) {
        float s = SemBlur.curve(open * left, skin.arrive);
        fade[2] = 3 * most * s;
        fade[3] = fade[6] = fade[7] = fade[9] = 0;
        fade[4] = U.lerp(1, skin.colourful, s);
        fade[5] = a;
    }

    /** The newest picture, and below it the one before as long as that is still to be seen. */
    private void veils(Canvas c, float w, float h) {
        float a = fade[5];
        if (turn < 1) {
            older.fade.setFloatUniform("v", fade);
            c.drawRect(0, 0, w, h, older.all);
            fade[5] = a * turn;
        }
        veil.fade.setFloatUniform("v", fade);
        c.drawRect(0, 0, w, h, veil.all);
    }

    /** The panel's darkness, 0..1: over everything, a little more behind the clock and at the lower edge. It lies between the cards, never below them. */
    void darken(Canvas c, int w, int h, float dark, float open) {
        black.setColor(Math.round(255 * dark) << 24);
        c.drawRect(0, 0, w, h, black);
        crown.setAlpha(Math.round(255 * open));
        c.drawRect(0, 0, w, 1.5f * edge, crown);
        floor.setAlpha(Math.round(255 * open));
        c.drawRect(0, h - U.dp(96), w, h, floor);
        // here the phone's own clock would stand sharp behind ours
        if (inside) strip(c, w, dark, open, U.smooth(U.part(open, .5f, 1)));
    }

    /**
     * What has been scrolled up melts into the softened screen before it reaches the clock, its words too. To be called when all of that is drawn.
     * bar: how far down the strip with the clock reaches right now; a: 0 nothing is scrolled, 1 all of it goes.
     */
    void clear(Canvas c, int w, float bar, float dark, float open, float a) {
        if (solid) {
            strip(c, w, dark, open, a);
            black.setColor(Math.round(255 * (1 - there) * open) << 24);         // nothing soft to melt into: the black strip of the 8T
            if (there < 1) c.drawRect(0, 0, w, bar, black);
            return;
        }
        if (a <= 0) return;
        float to = edge + U.f(18);
        away.setAlpha(Math.round(255 * a));
        c.drawRect(0, 0, w, to, away);
        melt.setAlpha(Math.round(255 * dark * a));
        c.drawRect(0, 0, w, to, melt);
        meltCrown.setAlpha(Math.round(255 * (1 - dark) * open * a));
        c.drawRect(0, 0, w, to, meltCrown);
    }

    /** The softened and darkened picture once more, over the strip with the clock. */
    private void strip(Canvas c, int w, float dark, float open, float a) {
        if (a * there <= 0) return;
        if (!able || !c.isHardwareAccelerated()) {
            away.setBlendMode(null);
            away.setAlpha(Math.round(255 * a));
            c.drawRect(0, 0, w, edge + U.f(18), away);
            away.setBlendMode(BlendMode.DST_OUT);
            return;
        }
        place(open, a * there);
        fade[6] = dark;
        fade[7] = .5f * open;
        fade[8] = edge - U.f(47.25f);
        fade[9] = edge + U.f(18);
        fade[10] = 1.5f * edge;
        veils(c, w, fade[9]);
    }

    /** The soft copy itself, for the test page: what is drawn on it next is drawn whole. */
    void pane(Canvas c, android.graphics.Rect r) {
        if (pics == null) return;
        solid = true;
        c.save();
        c.clipRect(r);
        whole.set(0, 0, pics.w, pics.h);
        picture.setAlpha(255);
        c.drawBitmap(pics.soft, null, whole, picture);
        c.restore();
    }

    // ---- the panes

    /** A card. radius: of its outer edge. a: 0 invisible, 1 fully there. */
    void card(Canvas c, Kind k, float l, float t, float r, float b, float radius, int outline, float a) { card(c, k, l, t, r, b, radius, outline, a, 0, 0); }

    /** A tile that is off. radius: half its width, whatever its shape is. In a look that wants no glass for it, it is only a ring on the card, as without glass, and gets paler under a finger. */
    void disc(Canvas c, float x, float y, float radius, int outline, float a) {
        float k = Look.tile(shape, radius);
        if (skin.tile > 0) card(c, DISC, x - radius, y - radius, x + radius, y + radius, k, outline, a, 0, 0);
        else plain(c, kinds[TILE], x - radius, y - radius, x + radius, y + radius, k, Look.alpha(skin.line, .7f * Color.alpha(outline) / 255), a, Look.alpha(skin.press, held * a));
    }

    /** The same under a finger that came down at fx, fy. held: how much of it is there; on: how much of a lit tile lies above, then only the light around is to be seen. */
    void disc(Canvas c, float x, float y, float radius, int outline, float a, float on, float held, float fx, float fy) {
        neon = Math.min(1, .5f * held);
        this.held = held * (1 - on);
        heldX = fx;
        heldY = fy;
        disc(c, x, y, radius, outline, a);
        neon = this.held = 0;
    }

    /** A tile that is on. alone: no disc() lies below it, so it throws the shadow itself. */
    void lit(Canvas c, float x, float y, float radius, float a, float held, boolean alone) { lit(c, x, y, radius, a, held, alone, skin.lit); }

    /** colour: what is lit as it can be seen where it lies. Where that is not the chosen colour it is only the ring, see Skin.face(). */
    void lit(Canvas c, float x, float y, float radius, float a, float held, boolean alone, int colour) {
        lift = .05f * held;
        shaded = alone;
        int rim = skin.rim(colour), face = skin.face();
        kinds[ON].body = face;
        boolean flat = flat(c, true);
        if (spreads && flat) a *= evenly;
        card(c, LIT, x - radius, y - radius, x + radius, y + radius, Look.tile(shape, radius), face & 0xFFFFFF, a, 0, 0);
        if (rim != 0 && spreads && !flat) {             // as far as the colour has come; the ring is so thin that nobody sees whether it ends softly
            if (circle == null) circle = new Path();
            circle.rewind();
            circle.addCircle(frontX, frontY, front * (1 + SHARP) / 2, Path.Direction.CW);
            c.save();
            c.clipPath(circle);
            ring(c, x, y, radius, rim, a * inside1);
            c.restore();
            c.save();
            c.clipOutPath(circle);
            ring(c, x, y, radius, rim, a * outside1);
            c.restore();
        } else if (rim != 0) {
            ring(c, x, y, radius, rim, a);
        }
        lift = 0;
        shaded = true;
        spreads = false;
    }

    /** Below words that stand between the cards. Where the screen is soft there, a shadow that nobody notices makes them stand out from a white app too; where it is sharp they need a pane. */
    void words(Canvas c, float l, float t, float r, float b, float a) {
        float soft = !able || !c.isHardwareAccelerated() || inside ? 0 : solid ? there : 1, in = Math.min(U.dp(11), (b - t) / 3);
        shadow.draw(c, l + in, t + in, r - in, b - in, a * soft);
        card(c, FOOT, l, t, r, b, Look.corner(skin, 8, b - t), 0, a * (1 - soft));
    }

    /** cover: a colour from film() that takes the place of the glass's own, share: as far as it is there. */
    void card(Canvas c, Kind k, float l, float t, float r, float b, float radius, int outline, float a, int cover, float share) {
        if (a <= 0 || r <= l || b <= t) return;
        k = kinds[k.which];
        boolean tile = k.which == TILE || k.which == ON, on = k.which == ON;
        float half = Math.min(r - l, b - t) / 2, R = Math.min(radius, half), COVER = skin.own(Skin.MUSIC), own = U.lerp(k.own, COVER, share);
        float red = U.lerp(k.own * Color.red(k.body), COVER * Color.red(cover), share) / 255, green = U.lerp(k.own * Color.green(k.body), COVER * Color.green(cover), share) / 255, blue = U.lerp(k.own * Color.blue(k.body), COVER * Color.blue(cover), share) / 255;
        boolean live = !solid && k.which != ALONE && k.which != HELD && !on;
        if (flat(c, tile)) {
            float thick = on ? 1 : live ? 1 - through(k, 1) * (1 - covered) : k.see <= 0 ? 1 : SOLID, f = 255 / (live ? thick : k.see <= 0 ? 1 : own);
            plain(c, k, l, t, r, b, R, outline, a, Look.alpha(Color.rgb(Math.min(255, Math.round(red * f)), Math.min(255, Math.round(green * f)), Math.min(255, Math.round(blue * f))), thick * a));
            return;
        }
        // Whole pixels, so that the parts meet without a seam. A card is computed in full only along its edge; its middle is nothing but colour
        float shade = !shaded ? 0 : tile ? near * k.shade : k.shade, swell = k.lively ? born : 1, bright = k.lively ? run : -1;
        int out = k.shade > 0 ? (int) Math.ceil(px(AROUND)) : 1, low = k.shade > 0 ? (int) Math.ceil(px(BELOW)) : 1, x0 = (int) Math.floor(l) - out, y0 = (int) Math.floor(t) - out, x1 = (int) Math.ceil(r) + out, y1 = (int) Math.ceil(b) + low;
        int d = (int) Math.ceil(px(Math.max(FRAME * swell, bright < 0 ? 0 : BRIGHT))), l1 = (int) Math.floor(l) + d, t1 = (int) Math.floor(t) + d, r1 = (int) Math.ceil(r) - d, b1 = (int) Math.ceil(b) - d;
        boolean one = tile || l1 >= r1 || t1 >= b1, there = live && !one && a >= 1;       // there: its middle simply takes the place of what is below, the hole is needed only around that
        int top = y0, bottom = y1, i = join > 0 && k.which == PANE ? find(t) : -1;
        lens[44] = lens[45] = lens[46] = lens[47] = 0;
        if (i > 0) {                                    // it flows over into the card above and ends halfway to it, there that one goes on
            box(lens, 44, sheet[i - 2], sheet[i - 1]);
            top = Math.min(t1, Math.round((sheet[i - 1] + t) / 2));
        }
        if (i >= 0 && i + 2 < pieces) {
            box(lens, 46, sheet[i + 2], sheet[i + 3]);
            bottom = Math.max(b1, Math.round((b + sheet[i + 2]) / 2));
        }
        if (top >= bottom) return;
        // their shadows on one another come at the very end: with a jump they would be seen to come
        float flow = i < 0 ? 0 : join, late = flow > 0 && (top > y0 || bottom < y1) ? a * U.smooth(1 - U.part(flow, px(1), px(LATE))) : 0;
        if (live) {
            box(cut, l, t, r, b);
            cut[4] = R;
            cut[5] = shade;
            cut[6] = px(34);
            cut[7] = px(10);
            cut[8] = a;
            cut[9] = flow;
            System.arraycopy(lens, 44, cut, 12, 4);
            (tile && tileHole != null ? tileHole : hole).setFloatUniform("v", cut);
            if (one) c.drawRect(x0, top, x1, bottom, tile && tileHole != null ? tilePunch : punch);
            else frame(c, punch, x0, top, x1, bottom, l1, t1, r1, b1);
            if (!one && !there) {                       // the middle of a card that is only half there needs no shader for this
                blank.setColor(Color.pack(0, 0, 0, a));
                c.drawRect(l1, t1, r1, b1, blank);
            }
            if (late > 0) {
                cut[8] = late;
                cut[9] = 0;
                hole.setFloatUniform("v", cut);
                if (top > y0) c.drawRect(x0, y0, x1, top, punch);
                if (bottom < y1) c.drawRect(x0, bottom, x1, y1, punch);
            }
        }
        // without a picture it is solid, and where nothing is to show through it is as it will be with one
        float see = k.see * (1 - covered), least = LEAST * (1 - calm), at = U.lerp(3 * most - veil.from, 1, 1 - calm), rest = on || k.see <= 0 ? 1 : SOLID, full = k.see <= 0 ? 1 : rest / own;
        if (on && spreads) {
            lens[44] = SHARP * front;
            lens[45] = Math.max(1, front);
            lens[46] = inside1;
            lens[47] = outside1;
        }
        box(lens, l, t, r, b);
        lens[4] = R;
        lens[5] = swell * (k.band < 1 ? k.band * (shape == 0 ? R : half) : px(k.band));
        lens[6] = swell * px(k.bend) * (left < 1 ? U.part(left, .6f, 1) : 1);
        lens[7] = a;
        lens[8] = film[4] = see;
        lens[9] = film[5] = k.curve;
        lens[10] = film[6] = k.colour;
        lens[11] = film[7] = at;
        lens[12] = k.polish;
        lens[13] = film[8] = this.there;
        lens[14] = calm;
        lens[15] = film[10] = live ? 1 : skin.first() || on || k.which == ALONE ? 0 : .25f;
        lens[16] = film[0] = red;
        lens[17] = film[1] = green;
        lens[18] = film[2] = blue;
        lens[19] = film[9] = least;
        lens[20] = Color.red(skin.icon) * .67f / 255;
        lens[21] = Color.green(skin.icon) * .67f / 255;
        lens[22] = Color.blue(skin.icon) * .67f / 255;
        lens[23] = k.tint;
        lens[24] = k.lift + lift;
        lens[25] = k.gloss;
        lens[26] = k.rim;
        lens[27] = k.zoom;
        lens[28] = Color.red(outline) / 255f;
        lens[29] = Color.green(outline) / 255f;
        lens[30] = Color.blue(outline) / 255f;
        lens[31] = tube * (outline >>> 24) / 255f;
        lens[32] = px(k.line);
        lens[33] = tube * k.neon + neon;
        lens[34] = px(on ? 12 : 15);
        lens[35] = on ? 1 : 0;
        lens[36] = shade;
        lens[37] = px(34);
        lens[38] = px(10);
        lens[39] = px(1);
        // without a picture: solid for good, and a lit tile as over a grey app
        lens[40] = film[12] = on ? red + .026f : full * red;
        lens[41] = film[13] = on ? green + .026f : full * green;
        lens[42] = film[14] = on ? blue + .026f : full * blue;
        lens[43] = film[15] = rest;
        lens[48] = flow;
        lens[49] = U.lerp(-px(350), .83f * (r - l) + .55f * (b - t) + px(350), bright);
        lens[50] = bright < 0 ? 0 : px(170);
        lens[51] = on ? 0 : held;
        lens[52] = on ? frontX : heldX;
        lens[53] = on ? frontY : heldY;
        lens[55] = on && spreads ? 1 : 0;
        lens[54] = skin.share(Skin.SWEEP);
        film[3] = a;
        boolean over = turn < 1 && !live;
        Veil v = over ? older : veil;
        v.onto(live ? BlendMode.PLUS : null, there ? BlendMode.SRC : live ? BlendMode.PLUS : null);
        pane(c, v, tile, one, x0, top, x1, bottom, l1, t1, r1, b1);
        if (late > 0) {
            lens[7] = late;
            lens[48] = 0;
            v.edge.setFloatUniform("v", lens);
            if (top > y0) c.drawRect(x0, y0, x1, top, v.rim);
            if (bottom < y1) c.drawRect(x0, bottom, x1, y1, v.rim);
            lens[48] = flow;
        }
        if (!over) return;
        lens[7] = film[3] = a * turn;                   // over the older picture, whose shadow is there already
        lens[33] = lens[36] = 0;
        veil.onto(null, null);
        pane(c, veil, tile, one, x0, top, x1, bottom, l1, t1, r1, b1);
    }

    /** Shaders like these exist only on the graphics chip. */
    private boolean flat(Canvas c, boolean tile) { return !able || !c.isHardwareAccelerated() || tile && shape >= 3 && (tileHole == null || veil.tileEdge == null); }

    /** Which of the cards that are one sheet begins at this height, or -1. */
    private int find(float t) {
        for (int i = 0; i < pieces; i += 2) if (sheet[i] == t) return i;
        return -1;
    }

    /** The heights of a neighbour: where it begins and how high it is. */
    private static void box(float[] to, int at, float t, float b) {
        to[at] = t;
        to[at + 1] = Math.max(0, b - t);
    }

    private static void box(float[] to, float l, float t, float r, float b) {
        to[0] = l;
        to[1] = t;
        to[2] = r - l;
        to[3] = b - t;
    }

    private void pane(Canvas c, Veil v, boolean tile, boolean one, int x0, int y0, int x1, int y1, int l, int t, int r, int b) {
        tile &= v.tileEdge != null;
        (tile ? v.tileEdge : v.edge).setFloatUniform("v", lens);
        if (one) {
            c.drawRect(x0, y0, x1, y1, tile ? v.tile : v.rim);
            return;
        }
        frame(c, v.rim, x0, y0, x1, y1, l, t, r, b);
        v.middle.setFloatUniform("v", film);
        c.drawRect(l, t, r, b, v.inner);
    }

    /** All of the outer rectangle but the inner one. */
    private static void frame(Canvas c, Paint p, int x0, int y0, int x1, int y1, int l, int t, int r, int b) {
        c.drawRect(x0, y0, x1, t, p);
        c.drawRect(x0, b, x1, y1, p);
        c.drawRect(x0, t, l, b, p);
        c.drawRect(r, t, x1, b, p);
    }

    /** Without the shaders: dark enough to read on whatever lies behind it, and a flat outline. */
    private void plain(Canvas c, Kind k, float l, float t, float r, float b, float R, int outline, float a, int colour) {
        fill.setColor(colour);
        a *= tube;                                      // nothing but the outline comes after this
        if (shape >= 3 && (k.which == TILE || k.which == ON)) {
            float half = (r - l) / 2, o = px(k.line) / 2;
            c.save();
            c.translate(l + half, t + half);
            path(half);
            c.drawPath(tilePath, fill);
            if (o > 0) {
                path(half - o);
                line.setStrokeWidth(2 * o);
                line.setColor(Look.alpha(outline, a));
                c.drawPath(tilePath, line);
            }
            c.restore();
            return;
        }
        c.drawRoundRect(l, t, r, b, R, R, fill);
        if (k.line <= 0) return;
        float o = px(k.line) / 2;
        line.setStrokeWidth(2 * o);
        line.setColor(Look.alpha(outline, a));
        c.drawRoundRect(l + o, t + o, r - o, b - o, R - o, R - o, line);
    }

    /** The thin ring of a lit tile, in full all around, where the outline of a pane gets weaker on the side away from the light. */
    private void ring(Canvas c, float x, float y, float radius, int colour, float a) {
        float w = px(skin.rimWidth / .75f), r = radius - w / 2, k = Math.max(0, Look.tile(shape, radius) - w / 2);
        if (a <= 0) return;
        line.setStrokeWidth(w);
        line.setColor(Look.alpha(colour, a));
        if (shape < 3) {
            c.drawRoundRect(x - r, y - r, x + r, y + r, k, k, line);
            return;
        }
        c.save();
        c.translate(x, y);
        path(r);
        c.drawPath(tilePath, line);
        c.restore();
    }

    private void path(float half) {
        if (tilePath == null) tilePath = new Path();
        if (half != tileSize) Look.shape(tilePath, shape, tileSize = half);
    }

    /** The soft light that a yellow or cyan bar throws around itself, or a soft shadow; for whatever lies on glass. */
    static final class Glow {
        private final RuntimeShader shader = make(GLOW);
        private final Paint paint = new Paint();
        private final float[] v = new float[12];
        private int colour;
        private float strength;
        private final float soft;
        private final boolean round;

        /** strength: right at the bar; soft: it is a third of that so many of the page's pixels away; round: it falls off gently at first, like a shadow. */
        Glow(int colour, float strength, float soft, boolean round) {
            this.colour = colour;
            this.strength = strength;
            this.soft = soft;
            this.round = round;
            paint.setShader(shader);
        }

        void of(int colour, float strength) {
            this.colour = colour;
            this.strength = strength;
        }

        void draw(Canvas c, float l, float t, float r, float b, float a) {
            if (shader == null || a <= 0 || strength <= 0 || !c.isHardwareAccelerated()) return;
            float m = (float) Math.ceil(px((round ? 2.5f : 5) * soft));
            box(v, l, t, r, b);
            v[4] = (b - t) / 2;
            v[5] = px(soft);
            v[6] = strength * a;
            v[7] = round ? 1 : 0;
            v[8] = Color.red(colour) / 255f;
            v[9] = Color.green(colour) / 255f;
            v[10] = Color.blue(colour) / 255f;
            shader.setFloatUniform("v", v);
            c.drawRect(l - m, t - m, r + m, b + m, paint);
        }
    }

    /** The light that runs once round the card: from the middle of its upper edge down both sides, until it is gone at the handle. It keeps to the outline and to the empty border on both sides of it. */
    static final class Halo {
        /** How bright a neon tube is while it goes out, every 33 ms: as in the light of the original's always-on display. The right side is one step behind the left. */
        private static final float[] FLICKER = {1, .61f, .18f, .41f, .53f, .03f, 0, 0};
        private static final int COLD = 0xFF000000 | Skin.SETS[0][0], NEON = 0xFF4CF2FF;
        private final RuntimeShader shader = make(HALO);
        private final Paint paint = new Paint();
        private final float[] v = new float[16];

        Halo() { paint.setShader(shader); }

        /** round, width: corner and outline, in pixels; way: how far the light has come, 0..1; out: for so many ms it has been all the way round. */
        void draw(Canvas c, float l, float t, float r, float b, float round, float width, int colour, float a, float way, int out) {
            if (shader == null || a <= 0 || !c.isHardwareAccelerated()) return;
            colour = (colour | 0xFF000000) == COLD ? NEON : Look.mix(colour, 0xFFFFFFFF, .25f);
            float m = (float) Math.ceil(px(REACH));
            int step = Math.min(FLICKER.length - 2, out / 33);
            box(v, l, t, r, b);
            v[4] = round;
            v[5] = width / 2;
            v[6] = px(1);
            v[7] = a;
            v[8] = way;
            v[9] = 1 - U.clamp01(out / 200f);
            v[10] = out > 0 ? FLICKER[step] : 0;
            v[11] = out > 0 && step > 0 ? FLICKER[step - 1] : 0;
            v[12] = Color.red(colour) / 255f;
            v[13] = Color.green(colour) / 255f;
            v[14] = Color.blue(colour) / 255f;
            shader.setFloatUniform("v", v);
            frame(c, paint, (int) Math.floor(l - m), (int) Math.floor(t - m), (int) Math.ceil(r + m), (int) Math.ceil(b + m), (int) Math.ceil(l + m), (int) Math.ceil(t + Math.max(m, round)), (int) Math.floor(r - m), (int) Math.floor(b - Math.max(m, round)));
        }
    }

    /** So far does that light reach from the outline to either side, in the page's pixels. */
    private static final float REACH = 34;

    /**
     * After begin(), when the panel is sent away. left: how much of the glass is still there. The bent edge goes first, then the softness, and the outlines
     * lose their light in two steps, as tubes do that are switched off; not where nothing may flash.
     */
    void leave(float left, boolean calm) {
        this.left = left;
        tube = left >= 1 || calm ? 1 : .25f + .35f * U.smooth(U.part(left, .28f, .34f)) + .4f * U.smooth(U.part(left, .62f, .68f));
    }

    // ---- tiles and the brightness

    /** For the lit() that comes next: its colour spreads as a circle of this radius (all of it, the soft edge comes on top), with so much of it there inside and outside. evenly: as much as that is where there are no shaders. */
    void spreads(float x, float y, float radius, float inside, float outside, float evenly) {
        spreads = true;
        frontX = x;
        frontY = y;
        front = radius / SHARP;
        inside1 = inside;
        outside1 = outside;
        this.evenly = evenly;
    }

    private static final float SHARP = TileView.SHARP;

    /** How far a small lens can be made right now: it needs a softened picture. */
    float lens() { return able && pics != null ? there : 0; }

    /** The knob of the brightness under a finger. radius: half its height; colour: of its edge, a hint of the chosen one is in the glass. */
    void knob(Canvas c, float x, float y, float radius, int colour, float a) {
        a *= lens();
        if (a <= 0 || flat(c, false)) return;
        card(c, KNOB, x - WIDE * radius, y - radius, x + WIDE * radius, y + radius, radius, Look.alpha(colour, .9f * a), a, 0, 0);
    }

    /** Half the width of that knob, for a radius of 1. */
    static final float WIDE = 1.35f;

    // ---- the shaders. Every one takes its numbers as one block "v": that costs a fraction of a dozen single ones

    /** Four copies of one picture, mixed to the wanted softness; richer in colour; and for the strip behind the clock already darkened and running out at its lower edge. */
    static final String FADE = """
            uniform shader fine;
            uniform shader mid;
            uniform shader soft;
            uniform shader deep;
            uniform vec4 v[3];
            float grain(vec2 p) {
                return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715)))) - 0.5;
            }
            vec4 main(vec2 p) {
                float t = v[0].w > 0.0 ? smoothstep(0.0, 1.0, clamp((p.y - v[0].y) / (v[0].x - v[0].y), 0.0, 1.0)) : 1.0;
                float b = t * v[0].z;
                vec3 c = b < 1.0 ? mix(fine.eval(p).rgb, mid.eval(p).rgb, b) : b < 2.0 ? mix(mid.eval(p).rgb, soft.eval(p).rgb, b - 1.0) : mix(soft.eval(p).rgb, deep.eval(p).rgb, b - 2.0);
                float a = v[1].y * (v[0].w > 0.0 ? smoothstep(0.0, v[0].w, t) : 1.0);
                c = max(vec3(0.0), mix(vec3(dot(c, vec3(0.2126, 0.7152, 0.0722))), c, mix(1.0, v[1].x, t)));
                if (v[2].y > 0.0) {
                    a *= 1.0 - smoothstep(v[2].x, v[2].y, p.y);
                    c *= (1.0 - v[1].z) * (1.0 - v[1].w * (1.0 - smoothstep(0.0, v[2].z, p.y)));
                }
                return vec4(clamp(c + vec3(grain(p) / 255.0), 0.0, 1.0) * a, a);
            }
            """;

    /**
     * Distance to the edge of a rounded box, and the direction straight out of it.
     * Distance, direction, the curve of the lens and the light along the edge after AndroidLiquidGlass, Copyright 2025 Kyant, Apache License 2.0;
     * changed: one radius, light with a bright and a weaker side, outline, inner line, gloss, neon light and shadow, panes that flow together, a light that runs over them, the film for a live blur.
     * The licence: licences/AndroidLiquidGlass.txt.
     */
    private static final String BOX = """
            vec3 field(vec2 p, vec4 r, float k) {
                vec2 b = r.zw * 0.5;
                vec2 c = p - r.xy - b;
                vec2 s = vec2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0);
                vec2 q = abs(c) - b + vec2(k);
                if (q.x > 0.0 && q.y > 0.0) {
                    float l = length(q);
                    return vec3(l - k, s * q / max(l, 0.001));
                }
                return q.x > q.y ? vec3(q.x - k, s.x, 0.0) : vec3(q.y - k, 0.0, s.y);
            }
            """;

    /** The same for a tile with OxygenOS' squircle, whose curve is as good as |x|^3.1 + |y|^3.1 = 1; the distance is that of a straight edge there. k is not used. */
    private static final String SQUIRCLE = """
            vec3 field(vec2 p, vec4 r, float k) {
                vec2 b = r.zw * 0.5;
                vec2 c = p - r.xy - b;
                vec2 a = max(abs(c), vec2(0.01)) / b;
                vec2 q = pow(a, vec2(2.106));
                float s = dot(q, a);
                vec2 g = q * pow(s, -0.678) / b;
                float m = length(g);
                return vec3((pow(s, 0.322) - 1.0) / m, vec2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0) * g / m);
            }
            """;

    /** And for its teardrop: a circle with a small corner at the lower right. */
    private static final String DROP = """
            vec3 field(vec2 p, vec4 r, float k) {
                vec2 b = r.zw * 0.5;
                vec2 c = p - r.xy - b;
                vec2 s = vec2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0);
                float e = c.x > 0.0 && c.y > 0.0 ? 0.24 * b.x : b.x;
                vec2 q = abs(c) - b + vec2(e);
                if (q.x > 0.0 && q.y > 0.0) {
                    float l = length(q);
                    return vec3(l - e, s * q / max(l, 0.001));
                }
                return q.x > q.y ? vec3(q.x - e, s.x, 0.0) : vec3(q.y - e, 0.0, s.y);
            }
            """;

    private static final String SHAPE = BOX + """
            float shadow(vec2 p, vec4 r, float k, float soft, float down) {
                float d = max(field(p - vec2(0.0, down), r, k).x, 0.0) / soft;
                return exp(-d * d);
            }
            """;

    /** The pane r and its neighbours, z: where the one above begins and how high it is, then the same for the one below, height 0: none. Over k pixels they flow into one another like drops, straight along the sides. */
    private static final String SHEET = """
            vec3 melt(vec3 a, vec3 b, float k) {
                float h = max(k - abs(a.x - b.x), 0.0) / k;
                return vec3(min(a.x, b.x) - h * h * k * 0.25, a.x < b.x ? mix(a.yz, b.yz, h * 0.5) : mix(b.yz, a.yz, h * 0.5));
            }
            vec3 sheet(vec2 p, vec4 r, float corner, vec4 z, float k) {
                vec3 d = field(p, r, corner);
                if (k > 0.0) {
                    if (z.y > 0.0) d = melt(d, field(p, vec4(r.x, z.x, r.z, z.y), corner), k);
                    if (z.w > 0.0) d = melt(d, field(p, vec4(r.x, z.z, r.z, z.w), corner), k);
                    float x = p.x - r.x - r.z * 0.5;
                    float side = abs(x) - r.z * 0.5;
                    d = side > d.x ? vec3(side, x < 0.0 ? -1.0 : 1.0, 0.0) : vec3(d.x, d.yz / max(length(d.yz), 0.0001));
                }
                return d;
            }
            """;

    private static final String COLOURS = """
            float grain(vec2 p) {
                return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715)))) - 0.5;
            }
            float lum(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }
            vec3 rich(vec3 c, float k) {
                return max(vec3(0.0), mix(vec3(lum(c)), c, k));
            }
            """;

    /** Takes away what lies below a pane, the panel's darkness above all, and as much around it as the shadow covers. */
    private static final String HOLE = """
            uniform vec4 v[4];
            """ + SHAPE + SHEET + """
            vec4 main(vec2 p) {
                float cov = clamp(0.5 - sheet(p, v[0], v[1].x, v[3], v[2].y).x, 0.0, 1.0);
                float a = cov < 1.0 ? 1.0 - (1.0 - v[1].y * shadow(p, v[0], v[1].x, v[1].z, v[1].w)) * (1.0 - cov) : 1.0;
                return vec4(0.0, 0.0, 0.0, a * v[2].x);
            }
            """;

    /**
     * A pane with its edge, the light on it and what lies around it. v: 0 box; 1 radius, width of the edge, bending, strength; 2 how much shows through, less where bright, colourfulness, softness;
     * 3 polish, picture there, nothing moves, live; 4 own colour, least brightness; 5 tint; 6 light everywhere, gloss, light along the edge, enlarging; 7 outline;
     * 8 its width, neon light, how far that reaches, the same on all sides; 9 shadow, how far it reaches, how far down, one pixel of the page; 10 without a picture;
     * 11 the cards above and below; 12 how far they flow together, where the light is on its way over the pane and how wide it is (0: none), a finger; 13 where that came down, how strong that light is, and
     * 1 for a tile whose new colour spreads: then the finger's place is the middle of that circle, and 11 says up to where all of the colour is there, where it ends, and how much of the tile is there inside and outside.
     * live is 1 with the live blur below, .25 where a picture stands for it: over a blur nothing can be bright without hiding some of it, so a light card is a little less clear, and
     * the picture is taken back by the same amount. Never in version 1.1's own colour, whose cards are too dark for that.
     * With the live blur below, only the bent edge is drawn from the picture; further in the film adds what the blur lacks in colour.
     */
    static final String LENS = """
            uniform shader soft;
            uniform shader deep;
            uniform shader mid;
            uniform vec4 v[14];
            """ + SHAPE + SHEET + COLOURS + """
            vec4 main(vec2 p) {
                vec3 f = sheet(p, v[0], v[1].x, v[11], v[12].x);
                vec2 n = f.yz;
                float cov = clamp(0.5 - f.x, 0.0, 1.0);
                float lit = dot(n, vec2(-0.5145, -0.8575));
                float two = pow(abs(lit), 2.6) * (lit > 0.0 ? 1.0 : 0.62);
                vec4 o = vec4(0.0);
                if (cov < 1.0) {
                    float g = v[8].y * exp(-max(f.x, 0.0) / v[8].z) * mix(0.35 + two, 1.0, v[8].w);
                    float s = v[9].x * shadow(p, v[0], v[1].x, v[9].y, v[9].z);
                    o = vec4(v[7].rgb * g, 1.0 - (1.0 - s) * (1.0 - g * v[8].w)) * (1.0 - cov);
                }
                if (cov > 0.0) {
                    float depth = max(-f.x, 0.0);
                    float t = clamp(depth / v[1].y, 0.0, 1.0);
                    float k = 1.0 - t;
                    vec2 w = -n * (1.0 - sqrt(max(0.0, 1.0 - k * k))) * v[1].z + (v[0].xy + v[0].zw * 0.5 - p) * v[6].w * (1.0 - k * k);
                    float e = (1.0 - smoothstep(0.0, 1.0, t)) * v[3].x;
                    float sharp = e * v[3].z;
                    vec3 b = mix(soft.eval(p + w).rgb, deep.eval(p + w).rgb, v[2].w);
                    vec3 r = rich(b, v[2].z);
                    vec3 g = r;
                    float l = lum(b);
                    float m = l;
                    if (sharp > 0.0) {
                        vec3 y = mix(b, mid.eval(p + w).rgb, sharp);
                        g = vec3(rich(mix(b, mid.eval(p + w * 0.9).rgb, sharp), v[2].z).r, rich(y, v[2].z).g, rich(mix(b, mid.eval(p + w * 1.1).rgb, sharp), v[2].z).b);
                        m = lum(y);
                    }
                    float see = v[2].x * (1.0 + 1.1 * e);
                    float curve = v[2].y * (1.0 + 1.5 * e);
                    float far = see / (1.0 + curve * mix(1.0, max(l, v[4].w), v[3].y));
                    vec4 rest = v[3].w > 0.5 ? vec4(v[4].rgb + v[3].y * far * (r - b), 1.0 - far) : v[10];
                    float q = v[3].y * (v[3].w > 0.5 ? v[3].z * (1.0 - smoothstep(0.2, 1.0, t)) : 1.0);
                    vec4 c = mix(rest, vec4(v[4].rgb + see / (1.0 + curve * max(m, v[4].w)) * g, 1.0), q);
                    c = mix(c, vec4(v[5].rgb, 1.0), v[5].w);
                    float in2 = depth - v[8].x;
                    float hair = (in2 / v[9].w - 1.6) / 1.5;
                    vec3 light = v[6].x * vec3(0.85, 1.0, 1.0) + vec3(v[6].y * 0.16 * smoothstep(0.15, 1.0, 1.0 - (p.y - v[0].y) / v[0].w) * smoothstep(0.0, 0.5, t));
                    if (in2 >= 0.0) light += v[6].z * two * (0.20 * exp(-in2 / (v[1].y * 0.34)) + 0.34 * exp(-hair * hair)) * vec3(0.93, 1.0, 1.0);
                    float ln = v[8].x > 0.0 ? clamp(0.5 + v[8].x * 0.5 - abs(depth - v[8].x * 0.5), 0.0, 1.0) : 0.0;
                    float run = 0.0;
                    if (v[12].z > 0.0) {
                        float way = (dot(p - v[0].xy, vec2(0.83, 0.55)) - v[12].y) / v[12].z;
                        run = v[13].z * exp(-way * way);
                        light += run * (ln * 1.1 + 0.18 * exp(-in2 / (18.0 * v[9].w))) * v[7].rgb;
                    }
                    if (v[12].w > 0.0) {
                        vec2 q = (p - v[13].xy) / v[9].w;
                        light += v[12].w * (0.16 * exp(-dot(q, q) / 42000.0) + 0.10 * (1.0 - smoothstep(0.0, 1.0, t))) * vec3(0.55, 1.0, 1.0);
                    }
                    c = vec4(c.rgb + light, c.a);
                    if (v[3].w > 0.1 && v[3].w < 0.5) {
                        vec3 y = mix(v[4].rgb + far * (r - b), v[5].rgb, v[5].w) + light;
                        c.rgb -= v[3].y * smoothstep(0.2, 1.0, t) * max(0.0, max(y.r, max(y.g, y.b)) - 1.0 + far * (1.0 - v[5].w)) * b;
                    }
                    c = mix(c, vec4(v[7].rgb * (1.0 + 0.4 * run) + vec3(two * v[6].z * 0.22), 1.0), ln * clamp(v[7].w * mix(1.0, 0.42 + two * 0.95, v[6].z), 0.0, 1.0));
                    o += vec4(clamp(c.rgb + vec3(grain(p) / 255.0), 0.0, 1.0 / v[1].w), c.a) * cov;
                }
                if (v[13].w > 0.0) o *= mix(v[11].z, v[11].w, clamp((length(p - v[13].xy) - v[11].x) / (v[11].y - v[11].x), 0.0, 1.0));
                return vec4(o.rgb, max(o.a, max(o.r, max(o.g, o.b)))) * v[1].w;
            }
            """;

    /** The middle of a card: the same without edge and light. v: 0 own colour, strength; 1 how much shows through, less where bright, colourfulness, softness; 2 picture there, least brightness, live; 3 without a picture. */
    private static final String MIDDLE = """
            uniform shader soft;
            uniform shader deep;
            uniform vec4 v[4];
            """ + COLOURS + """
            vec4 main(vec2 p) {
                vec3 b = mix(soft.eval(p).rgb, deep.eval(p).rgb, v[1].w);
                vec3 r = rich(b, v[1].z);
                float far = v[1].x / (1.0 + v[1].y * mix(1.0, max(lum(b), v[2].y), v[2].x));
                vec4 c = v[2].z > 0.5 ? vec4(v[0].rgb + v[2].x * far * (r - b), 1.0 - far) : mix(v[3], vec4(v[0].rgb + far * r, 1.0), v[2].x);
                if (v[2].z > 0.1 && v[2].z < 0.5) {
                    vec3 y = v[0].rgb + far * (r - b);
                    c.rgb -= v[2].x * max(0.0, max(y.r, max(y.g, y.b)) - 1.0 + far) * b;
                }
                vec3 o = clamp(c.rgb + vec3(grain(p) / 255.0), 0.0, 1.0);
                return vec4(o, max(c.a, max(o.r, max(o.g, o.b)))) * v[0].w;
            }
            """;

    /**
     * v: 0 box; 1 radius, half the outline, one pixel of the page, strength; 2 how far the light has come, how much of its tail is left, what glows on after it on the left and on the right; 3 colour.
     * The way along the outline is counted from the middle of the upper edge, the same to both sides. The fall of the light away from the tube is that of the original's.
     */
    private static final String HALO = """
            uniform vec4 v[4];
            """ + BOX + """
            vec4 main(vec2 p) {
                float d = abs(field(p, v[0], v[1].x).x + v[1].y) / v[1].z;
                if (d >= 34.0) return vec4(0.0);
                vec2 c = p - v[0].xy - v[0].zw * 0.5;
                vec2 b = v[0].zw * 0.5 - vec2(v[1].x);
                float x = abs(c.x);
                float bow = 1.5708 * v[1].x;
                float all = 2.0 * (b.x + bow + b.y);
                float s;
                if (x > b.x && abs(c.y) > b.y) {
                    float a = atan(x - b.x, abs(c.y) - b.y) * v[1].x;
                    s = c.y < 0.0 ? b.x + a : all - b.x - a;
                } else if (x - b.x > abs(c.y) - b.y) {
                    s = b.x + bow + b.y + c.y;
                } else {
                    s = c.y < 0.0 ? x : all - x;
                }
                float gone = (v[2].x * all - s) / v[1].z;
                float t = clamp(1.0 - gone / 650.0, 0.0, 1.0);
                float run = gone < 0.0 ? exp(gone / 9.0) : t * t;
                run = max(run * v[2].y, 0.4 * (c.x < 0.0 ? v[2].z : v[2].w));
                float core = 1.0 - smoothstep(1.2, 3.4, d);
                float g = 0.62 * exp(-d / 11.0) * (1.0 - smoothstep(14.0, 34.0, d));
                float a = v[1].w * run * mix(g, 1.0, core);
                return vec4(mix(v[3].rgb, vec3(0.99, 0.996, 1.0), core * run) * a, a);
            }
            """;

    /** v: 0 box; 1 radius, how far, how strong, round; 2 colour. */
    private static final String GLOW = """
            uniform vec4 v[3];
            """ + SHAPE + """
            vec4 main(vec2 p) {
                float d = max(field(p, v[0], v[1].x).x, 0.0) / v[1].y;
                float a = v[1].z * exp(v[1].w > 0.5 ? -d * d : -d);
                return vec4(v[2].rgb * a, a);
            }
            """;
}
