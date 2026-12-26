package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;

/** The small pictures on the page of the look. What they show is only worked out when it changes, never while drawing. */
final class Chips {
    private Chips() {}

    /** All of them: a picture on the page's ground, with a yellow outline while it is the one in use. */
    abstract static class Chip extends View {
        private final Paint chosen = Look.line(Look.YELLOW, 0), idle = Look.line(0x38FFFFFF, 0);
        private final int w, h;
        final float corner;
        boolean on;

        Chip(Context c, float w, float h) {
            super(c);
            this.w = Ui.dp(c, w);
            this.h = Ui.dp(c, h);
            corner = Ui.dp(c, 10);
            chosen.setStrokeWidth(Ui.dp(c, 2.4f));
            idle.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
        }

        void on(boolean v) {
            if (on == v) return;
            on = v;
            invalidate();
        }

        @Override protected void onMeasure(int ws, int hs) { setMeasuredDimension(resolveSize(w, ws), h); }

        /** Around it, after everything else. */
        void frame(Canvas c) {
            Paint p = on ? chosen : idle;
            float o = p.getStrokeWidth() / 2;
            c.drawRoundRect(o, o, getWidth() - o, getHeight() - o, corner - o, corner - o, p);
        }
    }

    /** A small card in a look, over a screen that is bright at the left and dark at the right. */
    static final class Mini extends Chip {
        private static final int STEPS = 9;

        private final Paint ground = new Paint(Paint.ANTI_ALIAS_FLAG), card = new Paint(Paint.ANTI_ALIAS_FLAG), line = Look.line(0, 0), glow = Look.line(0, 0), lit = Look.fill(0), rim = Look.line(0, 0), disc = Look.fill(0), ring = Look.line(0, 0), icon = Look.fill(0), word = Look.fill(0), dot = Look.fill(Look.YELLOW), under = Look.fill(Look.PANEL);
        private final Path clip = new Path();
        private final Path[] tiles = new Path[3];
        private Skin s;
        private boolean changed;

        Mini(Context c) { super(c, 96, 62); }

        /** changed: values are different from what this look began with. */
        void show(Skin s, boolean changed) {
            if (this.changed != changed) invalidate();
            this.changed = changed;
            if (s.equals(this.s)) return;
            this.s = s;
            paint();
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            clip.reset();
            clip.addRoundRect(0, 0, w, h, corner, corner, Path.Direction.CW);
            paint();
        }

        private void paint() {
            if (s == null || getWidth() == 0) return;
            int[] out = new int[STEPS], in = new int[STEPS];
            for (int i = 0; i < STEPS; i++) {
                float v = .96f - .92f * i / (STEPS - 1);
                int g = Math.round(255 * v);
                out[i] = Look.mix(0xFF000000 | g * 0x10101, 0xFF000000, s.dark * .8f);
                in[i] = s.card(v);
            }
            ground.setShader(new LinearGradient(0, 0, getWidth(), getHeight(), out, null, Shader.TileMode.CLAMP));
            card.setShader(new LinearGradient(0, 0, getWidth(), getHeight(), in, null, Shader.TileMode.CLAMP));
            float unit = Ui.dp(getContext(), 1);
            line.setColor(s.line);
            line.setStrokeWidth(Math.max(1, unit * .5f * s.width));
            glow.setColor(Look.alpha(s.line, s.glassy ? s.share(Skin.GLOW) : 0));
            glow.setStrokeWidth(5 * unit);
            int drawn = s.drawn(Skin.LIT, Skin.CARD, .8f);
            lit.setColor(s.face());
            rim.setColor(s.rim(drawn));
            rim.setStrokeWidth(unit * s.rimWidth / s.ringWidth);
            disc.setColor(s.glassy ? s.disc(.45f) : 0);
            ring.setColor(s.glassy ? s.halo : s.ring);
            ring.setStrokeWidth(unit);
            icon.setColor(s.drawn(Skin.ICON, Skin.TILE, .45f));
            word.setColor(s.soft);
            for (int i = 0; i < tiles.length; i++) tiles[i] = path(s.get(Skin.SHAPE), getWidth() * (.28f + .22f * i), getHeight() * .46f, getHeight() * .125f);
        }

        @Override protected void onDraw(Canvas c) {
            if (s == null) return;
            float w = getWidth(), h = getHeight(), x = w * .11f, y = h * .19f, r = Math.min(s.round * .22f * w / 96, h * .3f) * 1.4f, d = h * .125f, m = h * .46f;
            c.save();
            c.clipPath(clip);
            c.drawPaint(ground);
            if (s.glassy && s.get(Skin.GLOW) > 0) c.drawRoundRect(x, y, w - x, h - y, r, r, glow);
            c.drawRoundRect(x, y, w - x, h - y, r, r, card);
            if (s.width > 0) c.drawRoundRect(x, y, w - x, h - y, r, r, line);
            c.drawPath(tiles[0], lit);
            if (rim.getColor() != 0) c.drawPath(tiles[0], rim);
            for (int i = 1; i < tiles.length; i++) {
                c.drawPath(tiles[i], disc);
                c.drawPath(tiles[i], ring);
                c.drawCircle(w * (.28f + .22f * i), m, d * .42f, icon);
            }
            float t = h * .02f;
            c.drawRoundRect(w * .22f, h * .69f - t, w * .62f, h * .69f + t, t, t, word);
            c.restore();
            frame(c);
            if (changed) {
                float q = Ui.dp(getContext(), 4.5f), cx = w - q * 1.9f, cy = q * 1.9f;
                c.drawCircle(cx, cy, q * 1.45f, under);
                c.drawCircle(cx, cy, q, dot);
            }
        }
    }

    /** The place at the end of that row where the look in use can be stored. */
    static final class Plus extends Chip {
        private final Paint p = Look.line(Look.CYAN, 0);

        Plus(Context c) {
            super(c, 96, 62);
            p.setStrokeWidth(Ui.dp(c, 2));
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, r = Ui.dp(getContext(), 9);
            c.drawLine(x - r, y, x + r, y, p);
            c.drawLine(x, y - r, x, y + r, p);
            frame(c);
        }
    }

    /** Four colours: outline, switched on, icons, glass. */
    static final class Dots extends Chip {
        private final Paint[] p = new Paint[4];
        private final Paint edge = Look.line(0x55FFFFFF, 0);

        Dots(Context c, int[] colours) {
            super(c, 58, 40);
            for (int i = 0; i < 4; i++) p[i] = Look.fill(0xFF000000 | colours[i]);
            edge.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
        }

        @Override protected void onDraw(Canvas c) {
            float y = getHeight() / 2f, r = Math.min(getHeight() * .19f, getWidth() * .095f), step = r * 2.35f, x = getWidth() / 2f - 1.5f * step;
            for (int i = 0; i < 4; i++, x += step) {
                c.drawCircle(x, y, r, p[i]);
                if (i == 3) c.drawCircle(x, y, r, edge);
            }
            frame(c);
        }
    }

    /** The shape of a tile. */
    static final class Form extends Chip {
        private final int shape;
        private final Paint in = Look.fill(0), ring = Look.line(Look.CYAN, 0);
        private Path p;

        Form(Context c, int shape) {
            super(c, 60, 60);
            this.shape = shape;
            ring.setStrokeWidth(Ui.dp(c, 1.6f));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { p = path(shape, w / 2f, h / 2f, Ui.dp(getContext(), 17)); }

        @Override protected void onDraw(Canvas c) {
            in.setColor(on ? Look.YELLOW : 0);
            c.drawPath(p, in);
            if (!on) c.drawPath(p, ring);
            frame(c);
        }
    }

    /** The shape of a tile as the tiles themselves have it, around a middle, r from there to the edge. */
    static Path path(int shape, float x, float y, float r) {
        Path p = new Path();
        float k = Look.tile(shape, r);
        if (!Look.shape(p, shape, r)) p.addRoundRect(-r, -r, r, r, k, k, Path.Direction.CW);
        p.offset(x, y);
        return p;
    }

    /** One colour to tap. */
    static final class Swatch extends View {
        private final Paint p = Look.fill(0), edge = Look.line(0x45FFFFFF, 0);

        Swatch(Context c, int rgb) {
            super(c);
            edge.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
            show(rgb);
        }

        int rgb() { return p.getColor() & 0xFFFFFF; }

        void show(int rgb) {
            p.setColor(0xFF000000 | rgb);
            setContentDescription("#" + Skin.hex(rgb));
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float r = Ui.dp(getContext(), 16), x = getWidth() / 2f, y = getHeight() / 2f;
            c.drawCircle(x, y, r, p);
            c.drawCircle(x, y, r, edge);
        }
    }

    /** The colour there was and the one there is now, side by side. A tap on the old one brings it back. */
    static final class Pair extends View {
        private final Paint p = Look.fill(0), edge = Look.line(0x45FFFFFF, 0);
        private final Path clip = new Path();
        private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final String before, after;
        private int old, now;

        Pair(Context c, int old) {
            super(c);
            this.old = now = old;
            before = c.getString(R.string.look_before);
            after = c.getString(R.string.look_after);
            words.setTypeface(Look.medium(c));
            words.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12, c.getResources().getDisplayMetrics()));
            words.setTextAlign(Paint.Align.CENTER);
            edge.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
            setContentDescription(c.getString(R.string.look_back));
        }

        int old() { return old; }

        void show(int rgb) {
            if (now == rgb) return;
            now = rgb;
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            clip.reset();
            clip.addRoundRect(0, 0, w, h, Ui.dp(getContext(), 8), Ui.dp(getContext(), 8), Path.Direction.CW);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), y = (h - words.ascent() - words.descent()) / 2;
            c.save();
            c.clipPath(clip);
            p.setColor(0xFF000000 | old);
            c.drawRect(0, 0, w / 2, h, p);
            p.setColor(0xFF000000 | now);
            c.drawRect(w / 2, 0, w, h, p);
            words.setColor(Skin.onLit(old));
            c.drawText(before, w / 4, y, words);
            words.setColor(Skin.onLit(now));
            c.drawText(after, w * 3 / 4, y, words);
            c.restore();
            c.drawPath(clip, edge);
        }
    }

    /** The right end of a colour's row: its code and the colour. Drawn from letters that are there already, because it follows the finger on the picker. */
    static final class Code extends View {
        private static final char[] HEX = "0123456789ABCDEF".toCharArray();
        private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p = Look.fill(0), edge = Look.line(0x45FFFFFF, 0);
        private final char[] s = "#000000".toCharArray();
        private final float wide, gap, box, corner;
        private int rgb = -1;

        Code(Context c) {
            super(c);
            words.setTypeface(Typeface.MONOSPACE);
            words.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14, c.getResources().getDisplayMetrics()));
            words.setColor(Look.STATUS);
            wide = words.measureText(s, 0, 7);
            gap = Ui.dp(c, 12);
            box = Ui.dp(c, 46);
            corner = Ui.dp(c, 7);
            edge.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
        }

        void show(int c) {
            if (c == rgb) return;
            rgb = c;
            for (int i = 0; i < 6; i++) s[1 + i] = HEX[c >> 20 - 4 * i & 15];
            p.setColor(0xFF000000 | c);
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension((int) Math.ceil(wide + gap + box), Math.max(Ui.dp(getContext(), 28), Math.round(words.descent() - words.ascent()))); }

        @Override protected void onDraw(Canvas c) {
            float o = edge.getStrokeWidth() / 2, h = Ui.dp(getContext(), 28), y = (getHeight() - h) / 2, x = getWidth() - box;
            c.drawText(s, 0, 7, 0, (getHeight() - words.ascent() - words.descent()) / 2, words);
            c.drawRoundRect(x + o, y + o, getWidth() - o, y + h - o, corner, corner, p);
            c.drawRoundRect(x + o, y + o, getWidth() - o, y + h - o, corner, corner, edge);
        }
    }
}
