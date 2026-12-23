package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.SystemClock;
import java.util.function.LongConsumer;

/**
 * Glass for the panel: see-through cards whose edge bends what lies behind and catches the light.
 * The middle of a card is only tint: the blurred screen below it is drawn by the phone, or by backdrop() where the phone draws none.
 * The edge needs pixels to bend; they come from the picture taken when the finger came down. Without it the edge is lit, not bent.
 * Everything is drawn in the panel's own pixels, which are the screen's. The panel makes one of these only when glass is wanted.
 */
final class Glass {
    /** One kind of glass. Lengths in pixels of the 8T, shares 0..1. */
    static final class Kind {
        /** How much of its own colour covers what lies behind. */
        final float tint;
        /** Width of the bent edge, and how far inward it reaches for its picture at the very edge. */
        final float band, shift;
        /** Share of the sharp copy in the edge; its colourfulness; its brightness. */
        final float sharp, colour, gain;
        /** Outline: strength left and right, strength at the top and bottom. */
        final float side, lit;
        /** White line inside the outline: strength, distance from the edge, half width. Then the soft light inside the whole band. */
        final float gleam, gleamAt, gleamWide, glow;
        /** 1: the middle shows the picture too, 0: only the edge, the middle belongs to the live blur. */
        final float middle;
        /** The neon light the outline throws on what lies around the card. */
        final float halo;

        Kind(float tint, float band, float shift, float sharp, float colour, float gain, float side, float lit, float gleam, float gleamAt, float gleamWide, float glow, float middle, float halo) {
            this.tint = tint;
            this.band = band;
            this.shift = shift;
            this.sharp = sharp;
            this.colour = colour;
            this.gain = gain;
            this.side = side;
            this.lit = lit;
            this.gleam = gleam;
            this.gleamAt = gleamAt;
            this.gleamWide = gleamWide;
            this.glow = glow;
            this.middle = middle;
            this.halo = halo;
        }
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

    // The look the owner chose: blur 44, see through 60, edge light 75, bending 46, film on tiles 45, neon 16
    static final Kind CARD = new Kind(.62f, 30, 40, .34f, 1.5f, 1.15f, .70f, 1f, .30f, 4.1f, 1.9f, .07f, 0, .16f);
    static final Kind DISC = new Kind(.16f, 41, 54, .55f, 1.5f, 1.25f, .50f, .65f, .45f, 1.5f, 1.8f, .10f, 1, 0);
    static final Kind ROW = new Kind(.72f, 27, 36, .34f, 1.3f, 1f, 0f, 0f, .35f, 1f, 1.5f, .07f, 1, 0);
    /** Below words that would otherwise lie on the darkened app itself: no outline, no light around it. */
    static final Kind FOOT = new Kind(.62f, 24, 32, .34f, 1.5f, 1.15f, 0f, 0f, .30f, 1f, 1.5f, .07f, 0, 0);
    /** The film and the ring of a switched-off tile: the cyan of the edition's own glass panes. The empty groove of a slider and the line between two rows on glass. */
    static final int FILM = 0xFF6DECFB, RING = 0xFF6DECFB, GROOVE = 0x29FFFFFF, BETWEEN = 0x21FFFFFF;
    /** Radius of the phone's live blur on a screen 1440 pixels wide; it softens like sigma = .43 of that: 44 pixels. */
    static final int BLUR = 102;
    /** How dark the open panel makes the screen, in percent: a little less than the 8T, the blur calms the background too. */
    static final int DIM = 55;

    private static final int APPEAR = 140;          // ms from "picture there" to "edge fully bent"
    private static final int TURN = 700;            // ms in which a newer picture comes up over an older one
    private static final int CALM = 400;            // ms in which the bent edge goes when something moves behind it

    private final Paint fill = Look.fill(0), film = Look.fill(0), edge = new Paint(), line = Look.line(0, U.f(QsCard.LINE)), picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF whole = new RectF();
    private final RuntimeShader bend;               // null: refused by this phone, then the outline is flat as on the 8T
    private Veil veil = new Veil(), older = new Veil();
    private final LongConsumer again;
    private Shot.Pics pics;
    private long since, turned, moves;              // when the first picture came; when a newer one took its place, 0: long ago; when something was seen to move behind the panel, 0: nothing does
    private float light, there, calm = 1, strength, swell, behind = 255, most = 1;
    private boolean inside, bare;                   // the picture only inside the cards; no live blur below, so only the picture softens anything
    private final float[] dusk = {-2, -1, 1e6f, 2e6f};
    private static final float WIDE = 170;          // half the width of the light that runs over the cards, in screen pixels
    private static final float FALL = 11.25f, REACH = 30;   // how fast the neon light fades around a card, and where it ends, in 8T pixels
    private float way, run, touchX, touchY, reach = 200, touch;

    /** again: asks for one more frame, so many ms from now. */
    Glass(LongConsumer again) {
        this.again = again;
        edge.setShader(bend = make(LENS));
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

    /** One picture over the whole screen. */
    private static final class Veil {
        final RuntimeShader shader = make(FADE);    // null: refused by this phone, then the picture only fades in
        final Paint paint = new Paint();

        Veil() { paint.setShader(shader); }

        void show(Shot.Pics p) {
            if (shader == null) return;
            shader.setInputShader("fine", over(p == null ? null : p.fine, p));
            shader.setInputShader("mid", over(p == null ? null : p.mid, p));
            shader.setInputShader("soft", over(p == null ? null : p.soft, p));
            shader.setInputShader("deep", over(p == null ? null : p.deep, p));
        }

        /** front: how far down it has poured. soft: 0 the sharpest copy at the top, 1 the softest. */
        void draw(Canvas c, int w, int h, float front, float soft, float a) {
            shader.setFloatUniform("zone", front - .35f * h, front, soft, .35f);
            shader.setFloatUniform("tone", 1, 1.25f, 0, a);
            shader.setFloatUniform("tint", 0, 0, 0, 0);
            c.drawRect(0, 0, w, Math.min(h, front), paint);
        }
    }

    /** The picture that lies behind the panel, or null when there is none (any more). A newer one comes up slowly over the older one. */
    void show(Shot.Pics p) {
        if (pics == null || p == null) {
            since = SystemClock.uptimeMillis();
            turned = moves = 0;
            older.show(null);
        } else {
            Veil v = older;
            older = veil;
            veil = v;
            turned = SystemClock.uptimeMillis();
        }
        pics = p;
        veil.show(p);
        lens();
    }

    /** Something moves behind the panel, and the picture is older than that. What is soft may lag behind, a sharp bent edge would show it: that one goes. */
    void moves() { if (moves == 0) moves = SystemClock.uptimeMillis(); }

    /** The edge changes at once: at most a sixth of its light comes from the picture. */
    private void lens() {
        if (bend == null) return;
        // a card that shows the picture all over: over something that moves its middle must be very soft, or shapes break off at its edge
        bend.setInputShader("fine", over(pics == null ? null : inside ? pics.mid : pics.fine, pics));
        bend.setInputShader("soft", over(pics == null ? null : inside ? pics.deep : pics.soft, pics));
    }

    /** FLAT, LIVE, PICTURE or CARDS, as route() found. */
    void made(int route) {
        inside = route == CARDS;
        bare = route != LIVE;
        lens();
    }

    /** Softness of the background, given as radius of the phone's own blur (its sigma is about .43 of that), as a place between the four copies. */
    void soft(int radius) {
        float s = .43f * radius, a = s < 9 ? 2 : s < 27 ? 9 : 27, b = s < 9 ? 9 : s < 27 ? 27 : 80;
        most = U.clamp01(((s < 9 ? 0 : s < 27 ? 1 : 2) + (float) (Math.log(s / a) / Math.log(b / a))) / 3);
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

    /** dim: how dark the open panel makes the screen. Over a white app a card gets the lighter the less it covers. */
    void dim(float dim) { behind = 255 * (1 - dim); }

    /** The colour of a card over a white app. */
    int lightest() {
        int v = Math.round((1 - CARD.tint) * behind);
        return Color.rgb(Math.min(255, Color.red(Look.PANEL) + v), Math.min(255, Color.green(Look.PANEL) + v), Math.min(255, Color.blue(Look.PANEL) + v));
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

    /**
     * Once per frame. dark: how black the panel makes the screen, 0..1; then where the two black gradients begin and end, and how strong they are.
     * swell: how strongly the edge bends, 1 when the panel is open.
     */
    void begin(float dark, float top0, float top1, float bottom0, float bottom1, float strength, float swell) {
        light = 1 - dark;
        dusk[0] = top0;
        dusk[1] = top1;
        dusk[2] = bottom0;
        dusk[3] = bottom1;
        this.strength = strength;
        this.swell = swell;
        there = arrived();
        calm = calm();
    }

    /** A light that runs over every card, from its top left to its bottom right. way: 0 not there yet, 1 past it; strength 0: none. Stays until the next call. */
    void sweep(float way, float strength) {
        this.way = way;
        run = strength;
    }

    /** The light under a finger, for what is drawn next: x, y and reach in screen pixels; strength 0: none. */
    void touch(float x, float y, float reach, float strength) {
        touchX = x;
        touchY = y;
        this.reach = reach;
        touch = strength;
    }

    /** How much of the panel's darkness is there: none at first, nearly all of it at three quarters of the way, as in the Android of the 8T. So the screen gets soft first, then dark. */
    static float dusk(float open) {
        float f = 1.2f * open - .2f;
        return f <= 0 ? 0 : open >= 1 ? 1 : (float) Math.pow(1 - .5 * (1 - Math.cos(Math.PI * (1 - f) * (1 - f))), .8);
    }

    /** How far down the softness has poured, as a share of the screen: where it ends, and up to where it is full. */
    static float ends(float open) { return Math.min(1, open * 1.35f); }
    static float fullTo(float open) { return U.clamp01(open * 1.35f - .35f); }

    /** The picture itself over the live screen, pouring down from the top and softer the further the panel is open. Only where the phone draws no blur of its own. */
    void backdrop(Canvas c, int w, int h, float open) {
        float t = arrived();
        if (t <= 0 || open <= 0) return;
        if (veil.shader != null && c.isHardwareAccelerated()) {
            float front = open * 1.35f * h, soft = SemBlur.curve(open) * t * most, a = Math.min(1, 4 * t), x = turned();        // the least softened copy looks like the screen itself: it may come fast
            if (x < 1) older.draw(c, w, h, front, soft, a);
            veil.draw(c, w, h, front, soft, a * x);
            return;
        }
        whole.set(0, 0, w, h);
        for (int i = 0; i < 3; i++) {
            float a = U.part(open, STEPS[i], STEPS[i + 1]);
            if (a <= 0) break;
            if (i < 2 && open >= STEPS[i + 2]) continue;        // hidden below the next one
            picture.setAlpha(Math.round(255 * a * t));
            c.drawBitmap(i == 0 ? pics.mid : i == 1 ? pics.soft : pics.deep, null, whole, picture);
        }
    }

    /** Without the shader: how far open the panel is when one copy after the other is fully there. */
    private static final float[] STEPS = {0, .10f, .35f, 1};

    /** The soft copy itself, for the test page. */
    void pane(Canvas c, android.graphics.Rect r) {
        if (pics == null) return;
        c.save();
        c.clipRect(r);
        whole.set(0, 0, pics.w, pics.h);
        picture.setAlpha(255);
        c.drawBitmap(pics.soft, null, whole, picture);
        c.restore();
    }

    /** A card. radius: of its outer edge. a: 0 invisible, 1 fully there. Over black it has exactly the colour of the 8T's, whatever its tint. */
    void card(Canvas c, Kind k, float l, float t, float r, float b, float radius, int outline, float a) {
        if (a <= 0 || r <= l || b <= t) return;
        // without a picture and without the live blur it would be a plain pane with the app's text showing through: then it is nearly solid
        float tint = k.middle > 0 || bare ? U.lerp(.93f, k.tint, there) : k.tint, f = 255 / Math.max(.2f, tint);
        fill.setColor(Look.alpha(Color.rgb(Math.min(255, Math.round(own(16, 0) * f)), Math.min(255, Math.round(own(8, 0) * f)), Math.min(255, Math.round(own(0, 0) * f))), tint * a));
        c.drawRoundRect(l, t, r, b, radius, radius, fill);
        edge(c, k, l, t, r, b, radius, 0, tint, outline, a);
    }

    /** The glass of a switched-off tile. It lies on a card, so the card's colour is in it too. */
    void disc(Canvas c, float x, float y, float radius, int outline, float a) {
        if (a <= 0) return;
        film.setColor(Look.alpha(FILM, DISC.tint * a));
        c.drawCircle(x, y, radius, film);
        edge(c, DISC, x - radius, y - radius, x + radius, y + radius, radius, DISC.tint, DISC.tint + CARD.tint * (1 - DISC.tint), outline, a);
    }

    /** One part of the glass' own colour, 0..1, already multiplied by what it covers. film: share of FILM over the card. */
    private static float own(int shift, float film) { return U.lerp(Look.PANEL >> shift & 255, FILM >> shift & 255, film) / 255; }

    /** cover: how much of what lies behind is covered in all. */
    private void edge(Canvas c, Kind k, float l, float t, float r, float b, float radius, float film, float cover, int outline, float a) {
        if (bend == null || !c.isHardwareAccelerated()) {       // a shader like this exists only on the graphics chip
            if (k.lit <= 0) return;
            float o = line.getStrokeWidth() / 2;
            line.setColor(Look.alpha(outline, a * k.lit));
            c.drawRoundRect(l + o, t + o, r - o, b - o, radius - o, radius - o, line);
            return;
        }
        float w = (r - l) / 2, h = (b - t) / 2, band = Math.min(U.f(k.band), Math.min(w, h) * .9f), R = Math.min(radius, Math.min(w, h)), middle = inside ? 1 : k.middle;
        bend.setFloatUniform("box", l + w, t + h, w, h);
        bend.setFloatUniform("form", R, Math.min(R * 1.5f, Math.min(w, h)), 0, 1);
        // a row of the list needs its picture: it hides what lies below it. So do cards that are all the glass there is
        bend.setFloatUniform("lens", band, band * k.shift / k.band * swell, k.sharp * calm, inside || k == ROW ? there : there * calm);
        bend.setFloatUniform("tone", light * k.gain, k.colour, k.glow, a);
        bend.setFloatUniform("tint", own(16, film), own(8, film), own(0, film), cover);
        bend.setFloatUniform("line", Color.red(outline) / 255f, Color.green(outline) / 255f, Color.blue(outline) / 255f, middle);
        bend.setFloatUniform("lineForm", U.f(QsCard.LINE), k.side, k.lit, 2);
        bend.setFloatUniform("gleam", 1, 1, 1, k.gleam);
        bend.setFloatUniform("gleamForm", U.f(k.gleamAt), U.f(k.gleamWide), 4, strength);
        bend.setFloatUniform("dusk", dusk);
        bend.setFloatUniform("sweep", l * .83f + t * .55f - 2 * WIDE + way * ((r - l) * .83f + (b - t) * .55f + 4 * WIDE), WIDE, k.middle > 0 ? 0 : run, .22f);
        bend.setFloatUniform("touch", touchX, touchY, reach, touch);
        bend.setFloatUniform("halo", k.halo, U.f(FALL), U.f(REACH), 0);
        // a card needs only its frame: in the middle there is nothing to compute. Whole pixels, so the four strips meet without a seam
        int out = k.halo > 0 ? (int) Math.ceil(U.f(REACH)) : 1, x0 = (int) Math.floor(l) - out, y0 = (int) Math.floor(t) - out, x1 = (int) Math.ceil(r) + out, y1 = (int) Math.ceil(b) + out;
        int d = (int) Math.ceil(Math.max(band, R - Math.max(0, R - band) * .7071f)) + 1 + out;
        if (middle > 0 || touch > 0 || x1 - x0 <= 2 * d || y1 - y0 <= 2 * d) {
            c.drawRect(x0, y0, x1, y1, edge);
            return;
        }
        c.drawRect(x0, y0, x1, y0 + d, edge);
        c.drawRect(x0, y1 - d, x1, y1, edge);
        c.drawRect(x0, y0 + d, x0 + d, y1 - d, edge);
        c.drawRect(x1 - d, y0 + d, x1, y1 - d, edge);
    }

    /** Four copies of one picture, mixed so that it gets softer towards the top; a little noise hides the steps between dark tones. */
    static final String FADE = """
            uniform shader fine;
            uniform shader mid;
            uniform shader soft;
            uniform shader deep;
            uniform vec4 zone;
            uniform vec4 tone;
            uniform vec4 tint;
            vec3 fineAt(vec2 p) { return fine.eval(p).rgb; }
            vec3 midAt(vec2 p) { return mid.eval(p).rgb; }
            vec3 softAt(vec2 p) { return soft.eval(p).rgb; }
            vec3 deepAt(vec2 p) { return deep.eval(p).rgb; }
            float grain(vec2 p) {
                return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715)))) - 0.5;
            }
            vec3 toned(vec3 c) {
                float y = dot(c, vec3(0.2126, 0.7152, 0.0722));
                return clamp(mix(vec3(y), c, tone.y) * tone.x, 0.0, 1.0);
            }
            vec4 fade(vec2 p) {
                float t = smoothstep(0.0, 1.0, clamp((p.y - zone.y) / (zone.x - zone.y), 0.0, 1.0));
                float b = t * zone.z * 3.0;
                vec3 c = b < 1.0 ? mix(fineAt(p), midAt(p), b) : b < 2.0 ? mix(midAt(p), softAt(p), b - 1.0) : mix(softAt(p), deepAt(p), b - 2.0);
                float a = smoothstep(0.0, zone.w, t) * tone.w;
                c = toned(c) * (1.0 - tint.a * t) + tint.rgb * t + vec3(grain(p) / 255.0);
                return vec4(clamp(c, 0.0, 1.0) * a, a);
            }
            vec4 main(vec2 p) { return fade(p); }
            """;

    /**
     * The edge. Distance to the box, direction of the edge, the curve of the lens and the light along the edge after AndroidLiquidGlass,
     * Copyright 2025 Kyant, Apache License 2.0; changed: one radius, outline and inner line, a second light for the finger and one that runs,
     * darkening of the panel, neon light around the card. The licence: licences/AndroidLiquidGlass.txt.
     */
    static final String LENS = """
            uniform shader fine;
            uniform shader soft;
            uniform vec4 box;
            uniform vec4 form;
            uniform vec4 lens;
            uniform vec4 tone;
            uniform vec4 tint;
            uniform vec4 line;
            uniform vec4 lineForm;
            uniform vec4 gleam;
            uniform vec4 gleamForm;
            uniform vec4 dusk;
            uniform vec4 sweep;
            uniform vec4 touch;
            uniform vec4 halo;
            vec3 fineAt(vec2 p) { return fine.eval(p).rgb; }
            vec3 softAt(vec2 p) { return soft.eval(p).rgb; }
            float sdBox(vec2 p, vec2 b, float r) {
                vec2 q = abs(p) - b + vec2(r);
                return length(max(q, vec2(0.0))) - r + min(max(q.x, q.y), 0.0);
            }
            vec2 boxNormal(vec2 p, vec2 b, float r) {
                vec2 s = vec2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
                vec2 q = abs(p) - b + vec2(r);
                if (q.x > 0.0 && q.y > 0.0) return s * q / max(length(q), 0.001);
                return q.x > q.y ? vec2(s.x, 0.0) : vec2(0.0, s.y);
            }
            vec3 toned(vec3 c) {
                float y = dot(c, vec3(0.2126, 0.7152, 0.0722));
                return clamp(mix(vec3(y), c, tone.y) * tone.x, 0.0, 1.0);
            }
            float shade(float y) {
                float a = clamp((y - dusk.x) / (dusk.y - dusk.x), 0.0, 1.0);
                float b = clamp((y - dusk.z) / (dusk.w - dusk.z), 0.0, 1.0);
                return mix(1.0, a * (1.0 - 0.333 * b), gleamForm.w);
            }
            vec4 glass(vec2 p) {
                vec2 c = p - box.xy;
                float d = sdBox(c, box.zw, form.x);
                float inside = clamp(0.5 - d, 0.0, 1.0);
                vec2 n = boxNormal(c, box.zw, form.y);
                float facing = abs(dot(n, form.zw));
                float far = max(d, 0.0);
                float neon = halo.x * (0.35 + facing * facing * facing) * exp(-far / max(halo.y, 1.0)) * (1.0 - smoothstep(0.4 * halo.z, max(halo.z, 1.0), far));
                vec4 around = vec4(line.rgb * neon, neon);
                if (inside <= 0.0) return around * tone.w;
                float depth = max(-d, 0.0);
                vec4 o = vec4(0.0);
                float u = clamp(depth / max(lens.x, 1.0), 0.0, 1.0);
                float k = 1.0 - u;
                float cover = lens.w * mix(1.0 - smoothstep(0.2, 1.0, u), 1.0, line.w);
                if (cover > 0.0) {
                    vec2 at = p - n * (1.0 - sqrt(max(1.0 - k * k, 0.0))) * lens.y;
                    vec3 seen = toned(mix(softAt(at), fineAt(at), lens.z * min(1.0, 2.0 * k))) * shade(at.y);
                    o = vec4((tint.rgb + (1.0 - tint.a) * seen) * cover, cover);
                }
                float glow = tone.z * facing * facing * k * k;
                o = vec4(glow) + o * (1.0 - glow);
                float g = gleam.a * pow(facing, gleamForm.z) * (1.0 - smoothstep(0.0, 1.0, abs(depth - gleamForm.x) / max(gleamForm.y, 0.5)));
                o = vec4(gleam.rgb * g, g) + o * (1.0 - g);
                float rim = 1.0 - smoothstep(lineForm.x - 0.5, lineForm.x + 0.5, depth);
                float l = rim * mix(lineForm.y, lineForm.z, pow(facing, lineForm.w));
                o = vec4(line.rgb * l, l) + o * (1.0 - l);
                float s = dot(p, vec2(0.83, 0.55)) - sweep.x;
                float run = clamp(sweep.z * exp(-s * s / max(sweep.y * sweep.y, 1.0)) * max(rim, sweep.w * k * k), 0.0, 1.0);
                o = vec4(mix(line.rgb, vec3(1.0), 0.35) * run, run) + o * (1.0 - run);
                vec2 q = p - touch.xy;
                float t = clamp(touch.w * (0.16 * exp(-dot(q, q) / max(touch.z * touch.z, 1.0)) + 0.10 * k * k), 0.0, 1.0);
                o = vec4(mix(line.rgb, vec3(1.0), 0.5) * t, t) + o * (1.0 - t);
                return (o * inside + around * (1.0 - inside)) * tone.w;
            }
            vec4 main(vec2 p) { return glass(p); }
            """;
}
