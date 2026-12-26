package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import java.util.Objects;

/**
 * The charging picture: the darkened screen, three windows of glass, their lines and words, the percentage. Everything is drawn here, nothing is a
 * picture file. With the original's own pictures (ChargePlayer) those take the place of lines and words. Places are pixels of the original, 964 x 1562.
 */
final class ChargePicture extends View {
    static final int WIDE = 964, HIGH = 1562;
    /** The three windows, from the back to the front: left, top, width, height. */
    private static final int[][] WINDOWS = {{147, 2, 814, 592}, {2, 488, 814, 1072}, {91, 135, 814, 1181}};
    /** When each of them comes in the original animation, and when it has fallen apart: numbers of its pictures. */
    private static final int[] FIRST = {2, 14, 26};
    private static final int GONE = 166, OVER = 178;
    /** The original's own cyan in this picture is lighter than its outlines elsewhere. */
    private static final int BRIGHT = 0xFF64F7FF;
    /** Between the number and the per cent sign, as a share of the sign's size. */
    private static final float GAP = .24f;
    /** How much of its colour the ground of the yellow line has. */
    private static final float TAG = .57f;
    private static final String[] NUMBERS = {"29339113", "27484822", "75893758", "95838585", "29582399", "20485038"};

    /** One line of writing with the place of its left end and foot. */
    private static final class Word {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        float x, y;

        Word(Typeface f, float size, float space, float x, float y) {
            p.setTypeface(f);
            p.setTextSize(size);
            p.setLetterSpacing(space);
            this.x = x;
            this.y = y;
        }

        void draw(Canvas c, String s, float dy, int colour, float a) {
            if (a <= 0) return;
            p.setColor(Look.alpha(colour, a));
            c.drawText(s, x, y + dy, p);
        }
    }

    private final Pane.Plate[] plates = {new Pane.Plate(), new Pane.Plate(), new Pane.Plate()};
    private final Word rear, front, numbers, link, code, minutes, recording, warp, state, digits, percent;
    private final Path frames = new Path(), thin = new Path(), solid = new Path(), tag = new Path();
    private final Paint frame = Look.line(0, 13), hair = Look.line(0, 3.5f), fill = Look.fill(0), ring = Look.line(0, 8), film = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final String connect, linked, records, dt, warps, charging, charged;
    private final RectF whole = new RectF(0, 0, WIDE, HIGH);

    private Skin skin;
    /** How bright it is behind each window; 1 is the careful value while that is not known: all can be read over a white app too. */
    private final float[] behind = {1, 1, 1};
    /** And what the colours go by, the same for all three because the same writing stands on them: how bright it is on the brightest spot. */
    private float ink = 1;
    private boolean glass;
    private float left, top, k = 1, fine = 1;
    /** Lines; words in the same colour, as they can be read; white; the yellow of words, of the line at the bottom, and of the words on that. */
    private int line, sign, title, lit, full, rim, on;

    /** How much of everything is there, 0..1; how far the windows have come, 0..1. */
    float in, step;
    /** How far the yellow line has come, when it came later than the rest; how far the percentage is on its way to its new place. */
    float tagged = 1, moved = 1;
    /** How far the windows have gone from the careful value to what is known. */
    float known = 1;
    /** One of the original's pictures and its number, instead of the drawn lines; number -1: drawn. */
    Bitmap picture;
    int number = -1;

    private String level = "", power;
    private int watts;
    private boolean done;
    /** Where the per cent sign stands, seen from the middle, and where it came from. */
    private float at, from;

    ChargePicture(Context c) {
        super(c);
        Typeface l = Look.light(c), r = Look.regular(c);
        rear = new Word(l, 24.5f, -.037f, 194.5f, 70.5f);
        front = new Word(r, 24.4f, -.010f, 138.5f, 204.5f);
        numbers = new Word(r, 15.4f, .055f, 139.5f, 275);
        link = new Word(r, 24.5f, -.001f, 138.5f, 1132.5f);
        code = new Word(r, 11.5f, .017f, 637.5f, 1133);
        minutes = new Word(r, 19.3f, -.022f, 362, 1359);
        recording = new Word(r, 42.6f, -.034f, 440.5f, 1454.5f);
        warp = new Word(l, 32.2f, -.056f, 171, 1238);
        state = new Word(r, 34, -.01f, 137.5f, 636);
        digits = new Word(l, 100, -.035f, 0, 0);
        percent = new Word(l, 100, 0, 0, 0);
        connect = c.getString(R.string.charge_connect);
        linked = c.getString(R.string.charge_link);
        records = c.getString(R.string.charge_recording);
        dt = c.getString(R.string.charge_minutes);
        warps = c.getString(R.string.charge_warp);
        charging = c.getString(R.string.charge_charging);
        charged = c.getString(R.string.charge_charged);
        shapes();
    }

    /** The lines, once for all: they never change, only their colour does. */
    private void shapes() {
        // the two windows behind end where the front one begins
        line(frames, false, 153.5f, 134, 153.5f, 6.5f, 956.5f, 6.5f, 956.5f, 588, 907, 588);
        line(frames, false, 91, 492.5f, 7.5f, 492.5f, 7.5f, 1554.5f, 810, 1554.5f, 810, 1316);
        line(frames, true, 97.5f, 140.5f, 900, 140.5f, 900, 1309.5f, 97.5f, 1309.5f);
        line(thin, true, 139, 685, 854, 685, 854, 1025.5f, 805.5f, 1072, 139, 1072);
        line(thin, true, 362, 1383, 767, 1383, 767, 1450.5f, 725, 1497, 362, 1497);
        line(thin, false, 282.5f, 1377, 282.5f, 1361.5f, 297, 1361.5f);
        line(thin, false, 282.5f, 1506, 282.5f, 1521.5f, 297, 1521.5f);
        line(tag, true, 139, 1187, 472, 1187, 472, 1232.5f, 438, 1265, 139, 1265);
        solid.addRect(303, 1381, 340, 1499, Path.Direction.CW);
        cross(909.5f, 56.5f);
        cross(840, 191.5f);
        line(solid, true, 216, 463.5f, 192.5f, 492, 206.5f, 492.5f, 204, 514.5f, 227.5f, 486.5f, 214, 485.5f);        // the bolt
        // stripes at 45 degrees, cut off by their box
        Path box = new Path(), stripes = new Path();
        box.addRect(486, 309, 854, 365.5f, Path.Direction.CW);
        for (float x = 422.95f; x < 910; x += 34.55f) line(stripes, true, x + 65, 309, x + 80, 309, x + 23.5f, 365.5f, x + 8.5f, 365.5f);
        stripes.op(box, Path.Op.INTERSECT);
        solid.addPath(stripes);
    }

    private static void line(Path p, boolean close, float... xy) {
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        if (close) p.close();
    }

    private void cross(float x, float y) {
        float a = 9.5f, b = 13.5f;       // half its width without and with the ends of its bars
        line(solid, true, x - b, y - a, x - a, y - b, x + b, y + a, x + a, y + b);
        line(solid, true, x + a, y - b, x + b, y - a, x - a, y + b, x - b, y + a);
    }

    /** The look, and the size of the screen. */
    void take(Skin s, boolean live, Rect screen, float fine) {
        skin = s;
        glass = live && s.glassy;
        this.fine = fine;
        k = U.f(632) / WIDE;
        left = (screen.width() - WIDE * k) / 2;
        // a little above the middle, but never over the edge
        top = Math.max(U.f(12), (screen.height() - HIGH * k) / 2 - U.f(67.5f));
        for (int i = 0; i < 3; i++) {
            Pane.Plate p = plates[i];
            p.take(s, glass, i == 2 ? Skin.WINDOW : Skin.REAR);
            p.alone = true;
            p.width = 0;
            p.band = U.f(20);
            p.rim *= .8f;
            p.shade = s.glassy ? .6f : .4f;
        }
        colours();
        // the percentage has a size of its own: the original has none this large
        float px = U.f(.75f) / k;
        digits.p.setTextSize(252 * px);
        percent.p.setTextSize(119 * px);
        digits.y = percent.y = 877 + 96 * px;
        place();
        at = from = goal;
        invalidate();
    }

    /** Where the windows are on the screen. */
    Rect[] windows() {
        Rect[] r = new Rect[3];
        for (int i = 0; i < 3; i++) {
            int[] w = WINDOWS[i];
            r[i] = new Rect(Math.round(left + w[0] * k), Math.round(top + w[1] * k), Math.round(left + (w[0] + w[2]) * k), Math.round(top + (w[1] + w[3]) * k));
        }
        return r;
    }

    /** How bright it is behind each of them, nothing: not known. known then says how far they have got there. */
    void behind(Bright.Seen... v) {
        ink = v.length == 0 ? 1 : 0;
        for (int i = 0; i < 3; i++) {
            behind[i] = v.length == 0 ? 1 : v[i].behind(plates[i].curve);
            if (v.length > 0) ink = Math.max(ink, v[i].ink(plates[i].curve));
        }
        colours();
        invalidate();
    }

    private void colours() {
        Skin s = skin;
        float ink = s.pale ? 0 : this.ink;             // on light cards black behind them is the hardest case, not the brightest spot
        line = s.line == Look.CYAN ? BRIGHT : s.line;
        sign = !s.glassy || s.contrast(line, Skin.WINDOW, ink) >= Skin.SIGN ? line : read(s, Skin.ICON, ink);
        lit = read(s, Skin.LIT, ink);
        boolean light = s.plain != 0xFFFFFFFF;
        title = light ? s.title : 0xFFF0F7FA;
        // on a light card colours made for dark ones cannot be read as writing; the lines keep theirs
        if (light && least(s, sign) < Skin.WORDS) sign = title;
        if (light && least(s, lit) < Skin.WORDS) lit = title;
        full = s.face();
        rim = read(s, Skin.LIT, ink);
        // yellow on its own half yellow can just be read; a darker colour could not
        float a = Color.luminance(full) + .05f, b = Color.luminance(Look.mix(s.body | 0xFF000000, full, TAG)) + .05f;
        on = Math.max(a, b) / Math.min(a, b) >= 2.2f ? lit : title;
        boolean own = s.line != Look.CYAN || s.lit != Look.YELLOW;
        film.setColorFilter(own ? new ColorMatrixColorFilter(colours(line, full)) : null);
    }

    /** Its contrast over whatever app. */
    private float least(Skin s, int c) { return glass ? Math.min(s.contrast(c, Skin.WINDOW, 0), s.contrast(c, Skin.WINDOW, 1)) : Skin.ratio(c, s.body | 0xFF000000); }

    private int read(Skin s, int which, float behind) { return glass ? s.drawn(which, Skin.WINDOW, behind) : s.solid(which, Skin.WINDOW); }

    /** Turns the original's cyan into this colour and its yellow into that one; white stays white, and all between goes along. */
    static ColorMatrix colours(int cyan, int yellow) {
        double[][] is = {{100, 247, 255}, {255, 243, 11}, {255, 255, 255}}, to = {rgb(cyan), rgb(yellow), {255, 255, 255}};
        double a = is[0][0], b = is[1][0], c = is[2][0], d = is[0][1], e = is[1][1], f = is[2][1], g = is[0][2], h = is[1][2], i = is[2][2];
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        double[][] back = {{(e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det}, {(f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det}, {(d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det}};
        float[] m = new float[20];
        for (int y = 0; y < 3; y++) for (int x = 0; x < 3; x++) {
            double v = 0;
            for (int n = 0; n < 3; n++) v += to[n][y] * back[n][x];
            m[y * 5 + x] = (float) v;
        }
        m[18] = 1;
        return new ColorMatrix(m);
    }

    private static double[] rgb(int c) { return new double[] {Color.red(c), Color.green(c), Color.blue(c)}; }

    /** The black over the rest of the screen: so much as on the concept where the phone softens it, else as much as the original has. */
    private float dark() { return glass ? .45f : .7f; }

    private float goal, wide;

    /** Where the per cent sign belongs so that both together stand in the middle. */
    private void place() {
        wide = digits.p.measureText(level);
        float gap = percent.p.getTextSize() * GAP;
        goal = level.isEmpty() ? 0 : (wide + gap + percent.p.measureText("%")) / 2 - percent.p.measureText("%");
    }

    /**
     * What is to be read: the charge (-1: not known), and the watts of a fast charger, 0: it is a slow one, -1: nobody says how many. False: nothing new. When the
     * percentage has to move to a new place, moved is 0 afterwards.
     */
    boolean say(int percent, int watts) {
        String s = percent < 0 ? "" : Integer.toString(percent), p = watts > 0 ? warps + " " + watts : watts < 0 ? warps : null;
        if (s.equals(level) && Objects.equals(p, power)) return false;
        done = percent >= 100;
        power = p;
        this.watts = watts;
        invalidate();
        if (s.equals(level)) return true;
        boolean had = !level.isEmpty();
        float now = had ? U.lerp(from, at, moved) : 0;
        level = s;
        place();
        from = had ? now : goal;
        at = goal;
        moved = had && from != at ? 0 : 1;
        return true;
    }

    /** The original's pictures for a fast charger have the yellow line in them, and it says 65. So they are only right where ours would say that too. */
    boolean printed() { return watts == 65 && !done; }

    @Override protected void onDraw(Canvas c) {
        if (in <= 0) return;
        c.drawColor(Color.argb(Math.round(255 * dark() * in), 0, 0, 0));
        boolean original = number >= 0;
        for (int i = 0; i < 3; i++) {
            // one after the other, each with a short flicker and from the side
            float on = original ? 1 : U.clamp01(step * 3 - i), a = in, x = 0;
            if (original) a *= U.part(number, FIRST[i], FIRST[i] + 3) * (1 - U.part(number, GONE, OVER));
            else if (on <= 0) continue;
            else if (on < 1) {
                a *= on * 7 % 1 > .5f ? 1 : .35f;
                x = (1 - on) * (i == 1 ? -60 : 60) * fine;
            }
            plates[i].behind = U.lerp(1, behind[i], known);
            int[] w = WINDOWS[i];
            float l = left + w[0] * k + x, t = top + w[1] * k;
            plates[i].draw(c, l, t, l + w[2] * k, t + w[3] * k, U.f(2), a);
        }
        c.save();
        c.translate(left, top);
        c.scale(k, k);
        if (original) {
            if (picture != null) {
                film.setAlpha(Math.round(255 * in));
                c.drawBitmap(picture, null, whole, film);
            }
            float a = in * (1 - U.part(number, 150, GONE));
            words(c, a * U.part(number, 40, 48), a * U.part(number, 50, 56));
            if (!printed()) tag(c, a * U.part(number, 50, 56));
        } else {
            // the original's two pictures: the first fades in, then the second with all the words over it
            float two = U.clamp01(step * 3 - 2), one = U.clamp01(step * 2.2f - .6f) * (1 - two);
            lines(c, in * one, in * two, in * (1 - (1 - one) * (1 - two)));
            words(c, in * U.clamp01(step * 1.6f - .6f), in * two);
        }
        c.restore();
    }

    /** one: what only the first of the two pictures has; two: only the second; both. */
    private void lines(Canvas c, float one, float two, float both) {
        if (both <= 0) return;
        frame.setColor(Look.alpha(line, both));
        c.drawPath(frames, frame);
        hair.setColor(Look.alpha(line, both));
        c.drawPath(thin, hair);
        c.drawCircle(112, 1440, 56.8f, hair);
        fill.setColor(Look.alpha(line, both));
        c.drawPath(solid, fill);
        fill.setColor(Look.alpha(line, both / 3));
        c.drawCircle(112, 1440, 32, fill);
        ring.setStrokeWidth(6.5f);
        ring.setColor(Look.alpha(line, both / 3));
        c.drawCircle(210, 489, 55.3f, ring);
        rings(c, one, 40.3f, 70);
        rings(c, two, 70.3f, 40.6f);
        rear.draw(c, connect, 0, sign, both);
        front.draw(c, connect, 0, sign, both);
        for (int i = 0; i < NUMBERS.length; i++) numbers.draw(c, NUMBERS[i], i * 17.85f, sign, both);
        minutes.draw(c, "34.42", 0, sign, both);
        c.translate(111, 0);
        minutes.draw(c, dt, 0, sign, both);
        c.translate(-111, 0);
        recording.draw(c, records, 0, sign, both);
        link.draw(c, linked, 0, sign, two);
        code.draw(c, "28478473858.3858.38582959", 0, sign, two);
        tag(c, two);
    }

    /** The yellow line. */
    private void tag(Canvas c, float a) {
        a *= tagged * (tagged >= 1 || tagged * 4 % 1 > .5f ? 1 : .35f);
        if (power == null || done || a <= 0) return;
        fill.setColor(Look.alpha(full, a * TAG));
        c.drawPath(tag, fill);
        hair.setColor(Look.alpha(rim, a));
        c.drawPath(tag, hair);
        warp.draw(c, power, 0, on, a);
    }

    private void rings(Canvas c, float a, float strong, float weak) {
        if (a <= 0) return;
        ring.setStrokeWidth(8);
        ring.setColor(Look.alpha(line, a));
        c.drawCircle(210, 489, strong, ring);
        ring.setStrokeWidth(6.5f);
        ring.setColor(Look.alpha(line, a / 3));
        c.drawCircle(210, 489, weak, ring);
    }

    private void words(Canvas c, float a, float b) {
        state.draw(c, done ? charged : charging, 0, done ? lit : sign, b);
        if (level.isEmpty() || a <= 0) return;
        float x = 498 + U.lerp(from, at, moved);
        percent.x = x;
        percent.draw(c, "%", 0, title, a);
        digits.x = x - percent.p.getTextSize() * GAP - wide;           // so the per cent sign stands still when only the last digit changes
        digits.draw(c, level, 0, title, a);
    }
}
