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
     * One kind of glass. What is written here is a card in the look the owner chose; the others say below what is different with them.
     * Lengths as on the page: pixels of a screen 1440 wide, see px().
     */
    static final class Kind {
        /** Its own colour, and how much of it there is. */
        int body = Look.PANEL;
        float own = .62f;
        /** How much shows through, how much less of that the brighter it is behind, and how colourful it gets. */
        float see = .60f, curve = 1.25f, colour = 1.35f;
        /** The bent edge: its width (below 1: a share of the radius), how far it reaches for its picture and how sharp that is. Then how much the whole pane enlarges. */
        float band = 26 / .75f, bend = 46, polish = .75f, zoom;
        /** Light along the edge, over the upper half and everywhere; how much of the icons' colour is in the glass. */
        float rim = .75f, gloss, lift, tint;
        /** Width of the outline, the light it throws around the pane, and the shadow. */
        float line = 4, neon = .16f, shade = .45f;
        /** Goes along with the panel: the edge that is strong at first, the light that runs over everything once. */
        boolean lively = true;
    }

    static final Kind CARD = new Kind(), DISC = new Kind(), LIT = new Kind(), ROW = new Kind(), FOOT = new Kind();

    static {
        // a tile that is off is a small lens of its own, in place of the card below it
        DISC.see *= 1.12f;
        DISC.curve *= 1.75f;
        DISC.band = .62f;
        DISC.bend *= 1.15f;
        DISC.zoom = .16f;
        DISC.rim *= .95f;
        DISC.gloss = .35f;
        DISC.lift = .0485f;
        DISC.tint = .108f;
        DISC.line = 2.4f / .75f;
        DISC.neon = 0;
        DISC.shade = .32f;
        // one that is on: nearly solid, with a little light on it and around it
        LIT.body = Look.YELLOW;
        LIT.own = .955f;
        LIT.see = .10f;
        LIT.curve = LIT.colour = 1;
        LIT.band = .5f;
        LIT.bend = LIT.polish = LIT.line = 0;
        LIT.rim *= .9f;
        LIT.gloss = .315f;
        LIT.neon = .088f;
        LIT.shade = .32f;
        LIT.lively = false;
        // the slider that stays alone over the screen, and below words that would otherwise lie on the darkened app itself, see words()
        ROW.line = ROW.neon = 0;
        ROW.shade = .16f;                               // nothing is darkened around it
        FOOT.line = FOOT.neon = 0;
        FOOT.shade = .32f;
        ROW.lively = FOOT.lively = false;
    }

    /** CARDS: a picture too, but only inside the cards; between them the darkened screen itself goes on moving. */
    static final int FLAT = 0, LIVE = 1, PICTURE = 2, CARDS = 3;

    /** How the glass can be made right now. pictures: the service may look at the screen. */
    static int route(Context c, boolean pictures) {
        int want = Prefs.glass(c) - 1;
        if (want == FLAT) {                             // switched off: not even a look at Samsung's classes
            if (!Findings.trip(c)) return FLAT;
            want = -1;                                  // but the glass check has just sent the owner to look at it
        }
        String off = SemBlur.off(c);
        if (want < 0 && SemBlur.REDUCED.equals(off)) return FLAT;
        if (want == LIVE ? SemBlur.missing() == null : want < 0 && off == null) return LIVE;
        return !pictures ? FLAT : want == CARDS ? CARDS : PICTURE;
    }

    /** The ring of a switched-off tile, also under a finger; the empty groove of a slider and the line between two rows on glass. How much of its cover's colour is in a player's glass. */
    static final int RING = 0xF2289AA3, HELD = 0xF209DCEA, GROOVE = 0x29FFFFFF, BETWEEN = 0x21FFFFFF;
    private static final float COVER = .8f;
    /** Radius of the phone's live blur on a screen 1440 pixels wide; it softens like sigma = .43 of that: 44 pixels. */
    static final int BLUR = 102;
    /** How dark the open panel makes the screen, in percent: a little less than the 8T, the blur calms the background too. */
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
    private Shot.Pics pics;
    private long since, turned, moves, ran;         // when the first picture came; when a newer one took its place, 0: long ago; when something was seen to move behind the panel, 0: nothing does; when the light began to run, 0: it does not
    private float there, calm = 1, turn = 1, covered, most = 1;
    private boolean inside, bare, solid, pours;     // the picture only inside the cards; no live blur below; what is drawn next is drawn whole; the softness runs down from the top
    private float edge;                             // height of the strip with the clock
    private float run = -1, born = 1, join;         // how far the light has run, below 0 for no light; how much stronger the edge is than at the end; how far the cards flow into one another, in pixels
    private float[] sheet;                          // these cards, from the top down: upper and lower edge
    private int pieces;
    // the tile that is drawn next: how much of a finger is on it and where, what that adds to the light around it and in it, and whether it throws a shadow
    private float held, heldX, heldY, neon, lift;
    private boolean shaded = true;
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
        away.setBlendMode(BlendMode.DST_OUT);
        melt.setBlendMode(BlendMode.PLUS);
        meltCrown.setBlendMode(BlendMode.PLUS);
        show(null);
    }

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
        final Paint all = new Paint(), rim = new Paint(), inner = new Paint();
        private final Shader[] copies = {NOTHING, NOTHING, NOTHING, NOTHING};
        private int from = 2;
        private BlendMode one, two;

        Veil() {
            all.setShader(fade);
            rim.setShader(edge);
            inner.setShader(middle);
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

        private void between() {
            edge.setInputShader("mid", copies[Math.min(1, from)]);
            edge.setInputShader("soft", copies[from]);
            edge.setInputShader("deep", copies[from + 1]);
            middle.setInputShader("soft", copies[from]);
            middle.setInputShader("deep", copies[from + 1]);
        }

        /** How the edge and the middle of a pane meet what is there already; null: they lie over it. */
        void onto(BlendMode edge, BlendMode middle) {
            if (edge != one) rim.setBlendMode(one = edge);
            if (middle != two) inner.setBlendMode(two = middle);
        }
    }

    /** The picture that lies behind the panel, or null when there is none (any more). A newer one comes up slowly over the older one. */
    void show(Shot.Pics p) {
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

    /** FLAT, LIVE, PICTURE or CARDS, as route() found. */
    void made(int route) {
        inside = route == CARDS;
        solid = bare = route != LIVE;
        if (!bare || older != null) return;
        older = new Veil();
        older.soft(veil.from);
    }

    /** On: the softness of a picture runs down the screen with the finger. Else it comes everywhere at once, like the phone's own. */
    void pours(boolean on) { pours = on; }

    /** Softness of the background, given as radius of the phone's own blur (its sigma is about .43 of that), as a place between the four copies. */
    void soft(int radius) {
        float s = .43f * radius, a = s < 9 ? 2 : s < 27 ? 9 : 27, b = s < 9 ? 9 : s < 27 ? 27 : 80;
        most = U.clamp01(((s < 9 ? 0 : s < 27 ? 1 : 2) + (float) (Math.log(Math.max(1, s) / a) / Math.log(b / a))) / 3);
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

    /** A pane of a card's glass over a white app: the lightest it can get. */
    private static int lightest(int body, float own) {
        float v = 255 * through(CARD, 1);
        return Color.rgb(Math.min(255, Math.round(own * Color.red(body) + v)), Math.min(255, Math.round(own * Color.green(body) + v)), Math.min(255, Math.round(own * Color.blue(body) + v)));
    }

    static int lightest() { return lightest(CARD.body, CARD.own); }

    /** The colour of a cover as the glass of its player takes it: darker if writing would not stand out from it over a white app. */
    static int film(int cover) {
        int c = cover;
        for (float k = 1; k > .1f && !stands(Look.GLASS_TITLE, c); k -= .04f) c = Look.mix(0xFF000000, cover, k);
        return c;
    }

    /** White for the small writing on that: stronger than on other cards as far as it has to be. */
    static int writing(int film) {
        int a = Look.GLASS_TEXT >>> 24;
        while (a < Look.GLASS_TITLE >>> 24 && !stands(a << 24, film)) a += 2;
        return a << 24 | 0xFFFFFF;
    }

    private static boolean stands(int strength, int film) {
        int under = lightest(film, COVER);
        return NoteCard.Contrast.ratio(Look.mix(under, 0xFFFFFFFF, (strength >>> 24) / 255f), under) >= 4.5f;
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
    void sweep() { ran = SystemClock.uptimeMillis(); }

    private float run() {
        if (ran == 0) return -1;
        float t = (SystemClock.uptimeMillis() - ran) / (float) RUN;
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
    static float dusk(float open) {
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
        float s = SemBlur.curve(open);
        fade[2] = 3 * most * s;
        fade[3] = fade[6] = fade[7] = fade[9] = 0;
        fade[4] = U.lerp(1, CARD.colour, s);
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

    /** A tile that is off. */
    void disc(Canvas c, float x, float y, float radius, int outline, float a) { card(c, DISC, x - radius, y - radius, x + radius, y + radius, radius, outline, a, 0, 0); }

    /** The same under a finger that came down at fx, fy. held: how much of it is there; on: how much of a lit tile lies above, then only the light around is to be seen. */
    void disc(Canvas c, float x, float y, float radius, int outline, float a, float on, float held, float fx, float fy) {
        neon = .5f * held;
        this.held = held * (1 - on);
        heldX = fx;
        heldY = fy;
        disc(c, x, y, radius, outline, a);
        neon = this.held = 0;
    }

    /** A tile that is on. alone: no disc() lies below it, so it throws the shadow itself. */
    void lit(Canvas c, float x, float y, float radius, float a, float held, boolean alone) {
        lift = .05f * held;
        shaded = alone;
        card(c, LIT, x - radius, y - radius, x + radius, y + radius, radius, Look.YELLOW & 0xFFFFFF, a, 0, 0);
        lift = 0;
        shaded = true;
    }

    /** Below words that stand between the cards. Where the screen is soft there, a shadow that nobody notices makes them stand out from a white app too; where it is sharp they need a pane. */
    void words(Canvas c, float l, float t, float r, float b, float a) {
        float soft = !able || !c.isHardwareAccelerated() || inside ? 0 : solid ? there : 1, in = Math.min(U.dp(11), (b - t) / 3);
        shadow.draw(c, l + in, t + in, r - in, b - in, a * soft);
        card(c, FOOT, l, t, r, b, U.dp(8), 0, a * (1 - soft));
    }

    /** cover: a colour from film() that takes the place of the glass's own, share: as far as it is there. */
    void card(Canvas c, Kind k, float l, float t, float r, float b, float radius, int outline, float a, int cover, float share) {
        if (a <= 0 || r <= l || b <= t) return;
        float R = Math.min(radius, Math.min(r - l, b - t) / 2), own = U.lerp(k.own, COVER, share);
        float red = U.lerp(k.own * Color.red(k.body), COVER * Color.red(cover), share) / 255, green = U.lerp(k.own * Color.green(k.body), COVER * Color.green(cover), share) / 255, blue = U.lerp(k.own * Color.blue(k.body), COVER * Color.blue(cover), share) / 255;
        boolean live = !solid && k != ROW && k != LIT;
        if (!able || !c.isHardwareAccelerated()) {      // shaders like these exist only on the graphics chip
            float thick = k == LIT ? 1 : live ? 1 - through(k, 1) * (1 - covered) : SOLID, f = 255 / (live ? thick : own);
            plain(c, k, l, t, r, b, R, outline, a, Look.alpha(Color.rgb(Math.min(255, Math.round(red * f)), Math.min(255, Math.round(green * f)), Math.min(255, Math.round(blue * f))), thick * a));
            return;
        }
        // Whole pixels, so that the parts meet without a seam. A card is computed in full only along its edge; its middle is nothing but colour
        float shade = !shaded ? 0 : k == DISC || k == LIT ? near * k.shade : k.shade, swell = k.lively ? born : 1, bright = k.lively ? run : -1;
        int out = k.shade > 0 ? (int) Math.ceil(px(AROUND)) : 1, low = k.shade > 0 ? (int) Math.ceil(px(BELOW)) : 1, x0 = (int) Math.floor(l) - out, y0 = (int) Math.floor(t) - out, x1 = (int) Math.ceil(r) + out, y1 = (int) Math.ceil(b) + low;
        int d = (int) Math.ceil(px(Math.max(FRAME * swell, bright < 0 ? 0 : BRIGHT))), l1 = (int) Math.floor(l) + d, t1 = (int) Math.floor(t) + d, r1 = (int) Math.ceil(r) - d, b1 = (int) Math.ceil(b) - d;
        boolean one = k == DISC || k == LIT || l1 >= r1 || t1 >= b1, there = live && !one && a >= 1;       // there: its middle simply takes the place of what is below, the hole is needed only around that
        int top = y0, bottom = y1, i = join > 0 && k == CARD ? find(t) : -1;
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
            hole.setFloatUniform("v", cut);
            if (one) c.drawRect(x0, top, x1, bottom, punch);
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
        float see = k.see * (1 - covered), least = LEAST * (1 - calm), at = U.lerp(3 * most - veil.from, 1, 1 - calm), rest = k == LIT ? 1 : SOLID;
        box(lens, l, t, r, b);
        lens[4] = R;
        lens[5] = swell * (k.band < 1 ? k.band * R : px(k.band));
        lens[6] = swell * px(k.bend);
        lens[7] = a;
        lens[8] = film[4] = see;
        lens[9] = film[5] = k.curve;
        lens[10] = film[6] = k.colour;
        lens[11] = film[7] = at;
        lens[12] = k.polish;
        lens[13] = film[8] = this.there;
        lens[14] = calm;
        lens[15] = film[10] = live ? 1 : 0;
        lens[16] = film[0] = red;
        lens[17] = film[1] = green;
        lens[18] = film[2] = blue;
        lens[19] = film[9] = least;
        lens[20] = Color.red(Look.CYAN) * .67f / 255;
        lens[21] = Color.green(Look.CYAN) * .67f / 255;
        lens[22] = Color.blue(Look.CYAN) * .67f / 255;
        lens[23] = k.tint;
        lens[24] = k.lift + lift;
        lens[25] = k.gloss;
        lens[26] = k.rim;
        lens[27] = k.zoom;
        lens[28] = Color.red(outline) / 255f;
        lens[29] = Color.green(outline) / 255f;
        lens[30] = Color.blue(outline) / 255f;
        lens[31] = (outline >>> 24) / 255f;
        lens[32] = px(k.line);
        lens[33] = k.neon + neon;
        lens[34] = px(k == LIT ? 12 : 15);
        lens[35] = k == LIT ? 1 : 0;
        lens[36] = shade;
        lens[37] = px(34);
        lens[38] = px(10);
        lens[39] = px(1);
        // without a picture: solid for good, and a lit tile as over a grey app
        lens[40] = film[12] = k == LIT ? red + .026f : rest * red / own;
        lens[41] = film[13] = k == LIT ? green + .026f : rest * green / own;
        lens[42] = film[14] = k == LIT ? blue + .026f : rest * blue / own;
        lens[43] = film[15] = rest;
        lens[48] = flow;
        lens[49] = U.lerp(-px(350), .83f * (r - l) + .55f * (b - t) + px(350), bright);
        lens[50] = bright < 0 ? 0 : px(170);
        lens[51] = k == LIT ? 0 : held;
        lens[52] = heldX;
        lens[53] = heldY;
        film[3] = a;
        boolean over = turn < 1 && !live;
        Veil v = over ? older : veil;
        v.onto(live ? BlendMode.PLUS : null, there ? BlendMode.SRC : live ? BlendMode.PLUS : null);
        pane(c, v, one, x0, top, x1, bottom, l1, t1, r1, b1);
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
        pane(c, veil, one, x0, top, x1, bottom, l1, t1, r1, b1);
    }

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

    private void pane(Canvas c, Veil v, boolean one, int x0, int y0, int x1, int y1, int l, int t, int r, int b) {
        v.edge.setFloatUniform("v", lens);
        if (one) {
            c.drawRect(x0, y0, x1, y1, v.rim);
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
        c.drawRoundRect(l, t, r, b, R, R, fill);
        if (k.line <= 0) return;
        float o = px(k.line) / 2;
        line.setStrokeWidth(2 * o);
        line.setColor(Look.alpha(outline, a));
        c.drawRoundRect(l + o, t + o, r - o, b - o, R - o, R - o, line);
    }

    /** The soft light that a yellow or cyan bar throws around itself, or a soft shadow; for whatever lies on glass. */
    static final class Glow {
        private final RuntimeShader shader = make(GLOW);
        private final Paint paint = new Paint();
        private final float[] v = new float[12];
        private final int colour;
        private final float strength, soft;
        private final boolean round;

        /** strength: right at the bar; soft: it is a third of that so many of the page's pixels away; round: it falls off gently at first, like a shadow. */
        Glow(int colour, float strength, float soft, boolean round) {
            this.colour = colour;
            this.strength = strength;
            this.soft = soft;
            this.round = round;
            paint.setShader(shader);
        }

        void draw(Canvas c, float l, float t, float r, float b, float a) {
            if (shader == null || a <= 0 || !c.isHardwareAccelerated()) return;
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
    private static final String SHAPE = """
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
     * 11 the cards above and below; 12 how far they flow together, where the light is on its way over the pane and how wide it is (0: none), a finger; 13 where that came down.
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
                        run = exp(-way * way);
                        light += run * (ln * 1.1 + 0.18 * exp(-in2 / (18.0 * v[9].w))) * v[7].rgb;
                    }
                    if (v[12].w > 0.0) {
                        vec2 q = (p - v[13].xy) / v[9].w;
                        light += v[12].w * (0.16 * exp(-dot(q, q) / 42000.0) + 0.10 * (1.0 - smoothstep(0.0, 1.0, t))) * vec3(0.55, 1.0, 1.0);
                    }
                    c = vec4(c.rgb + light, c.a);
                    c = mix(c, vec4(v[7].rgb * (1.0 + 0.4 * run) + vec3(two * v[6].z * 0.22), 1.0), ln * clamp(v[7].w * mix(1.0, 0.42 + two * 0.95, v[6].z), 0.0, 1.0));
                    o += vec4(clamp(c.rgb + vec3(grain(p) / 255.0), 0.0, 1.0 / v[1].w), c.a) * cov;
                }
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
                vec3 o = clamp(c.rgb + vec3(grain(p) / 255.0), 0.0, 1.0);
                return vec4(o, max(c.a, max(o.r, max(o.g, o.b)))) * v[0].w;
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
