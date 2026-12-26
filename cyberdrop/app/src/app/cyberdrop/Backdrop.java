package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import java.util.Random;

/**
 * What the preview of a look lies on: a home screen, a dark app and a white one. All of it is drawn here, no picture belongs to the app.
 * Everything is measured on a screen 1440 wide and drawn as large as asked for. Any thread.
 */
final class Backdrop {
    static final int HOME = 0, DARK = 1, WHITE = 2;

    private final Context c;
    private final Canvas k;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float h;

    private Backdrop(Context c, Canvas k, float h) {
        this.c = c;
        this.k = k;
        this.h = h;
    }

    static Bitmap draw(Context c, int which, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.scale(w / 1440f, w / 1440f);
        Backdrop d = new Backdrop(c, k, h * 1440f / w);
        if (which == HOME) d.home(); else d.feed(which == DARK);
        return b;
    }

    /** The cover of the song in the preview. */
    static Bitmap cover(int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.scale(size / 100f, size / 100f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 60, 100, 0xFF3A1C71, 0xFFD76D77, Shader.TileMode.CLAMP));
        k.drawRect(0, 0, 100, 100, p);
        p.setShader(new LinearGradient(0, 24, 0, 78, 0xFFFFE29A, 0xFFFF5F8F, Shader.TileMode.CLAMP));
        k.drawCircle(50, 52, 27, p);
        p.setShader(null);
        p.setColor(0xFF2A1454);
        for (int i = 0; i < 4; i++) k.drawRect(0, 58 + 7 * i, 100, 59.5f + 7 * i + i * .9f, p);
        k.drawRect(0, 86, 100, 100, p);
        return b;
    }

    // ---- small tools

    private Paint fill(int colour) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        return p;
    }

    private void down(float from, float to, int... colours) {
        fill(0xFF000000).setShader(new LinearGradient(0, from, 0, to, colours, null, Shader.TileMode.CLAMP));
        k.drawRect(0, from, 1440, to, p);
    }

    private void box(float x, float y, float w, float h, float r, int colour) { k.drawRoundRect(x, y, x + w, y + h, r, r, fill(colour)); }

    private void glow(float x, float y, float r, int colour) {
        fill(0xFF000000).setShader(new RadialGradient(x, y, r, colour, colour & 0xFFFFFF, Shader.TileMode.CLAMP));
        k.drawCircle(x, y, r, p);
    }

    private void text(String s, float x, float y, float size, int colour, boolean strong, boolean middle) {
        fill(colour).setTypeface(strong ? Look.medium(c) : Look.regular(c));
        p.setTextSize(size);
        p.setTextAlign(middle ? Paint.Align.CENTER : Paint.Align.LEFT);
        k.drawText(s, x, y, p);
    }

    private void icon(int id, float x, float y, float size, int colour) {
        Drawable d = Look.icon(c, id, colour);
        d.setBounds(Math.round(x - size / 2), Math.round(y - size / 2), Math.round(x + size / 2), Math.round(y + size / 2));
        d.draw(k);
    }

    private String[] words(int id) { return c.getResources().getStringArray(id); }

    // ---- a home screen: a town by the water at dusk, and icons

    private void home() {
        float shore = h * .60f;
        down(0, shore, 0xFF120B38, 0xFF2A1560, 0xFF5B2078, 0xFFB23A78, 0xFFF08A5C);
        glow(980, shore - 120, 760, 0x66FFC27A);
        Random r = new Random(77);
        for (int i = 0; i < 70; i++) k.drawCircle(r.nextInt(1440), r.nextFloat() * shore * .45f, 1.5f + r.nextFloat() * 2, fill(0x30FFFFFF + (r.nextInt(110) << 24)));
        houses(r, shore, 210, 420, 150, 0xFF4A2468, 90);
        houses(r, shore, 330, 760, 230, 0xFF1B1140, 255);
        k.save();                                           // the water has the same picture upside down, darker
        k.clipRect(0, shore, 1440, h);
        down(shore, h, 0xFF9A4470, 0xFF3A1D55, 0xFF140C30, 0xFF0B0720);
        for (int i = 0; i < 90; i++) {
            float y = shore + (h - shore) * r.nextFloat() * .75f, w = 40 + 190 * r.nextFloat();
            box(r.nextInt(1440) - 60, y, w, 3, 1.5f, new int[] {0x50FFB38A, 0x4000F0FF, 0x40B25CFF, 0x30FFFFFF}[i % 4]);
        }
        k.restore();
        String[] n = words(R.array.sample_apps);
        int[] icons = {R.drawable.k_location, R.drawable.k_media_play, R.drawable.k_sun_high, R.drawable.k_st_alarm, R.drawable.k_edit, R.drawable.k_night_light, R.drawable.k_torch, R.drawable.k_gear, R.drawable.k_st_headset, R.drawable.k_ring, R.drawable.k_cast, R.drawable.k_lock};
        int[] colours = {0xFF2BB673, 0xFFFF3D7F, 0xFFFFA62B, 0xFF27272E, 0xFFF2C230, 0xFF5B4BD6, 0xFF19A7CE, 0xFF6B7280, 0xFF8E44EC, 0xFFFF6B4A, 0xFF1F8EFA, 0xFF22252C};
        for (int i = 0; i < 12; i++) {
            float x = 234 + 324 * (i % 4), y = i < 8 ? h * .50f + 350 * (i / 4) : h - 290;
            box(x - 88, y - 88, 176, 176, 54, colours[i]);
            icon(icons[i], x, y, 92, 0xFFFFFFFF);
            if (i < 8) text(n[i % n.length], x, y + 142, 40, 0xF0FFFFFF, false, true);
        }
    }

    private void houses(Random r, float foot, int least, int most, int step, int colour, int lights) {
        int[] window = {0xFFFFD27A, 0xFFFFE9B8, 0xFFFF8FB4, 0xFF7ADFF5};
        for (float x = -60; x < 1440; ) {
            float w = step * (.7f + .7f * r.nextFloat()), tall = least + (most - least) * r.nextFloat();
            k.drawRect(x, foot - tall, x + w - 8, foot, fill(colour));
            for (float y = foot - tall + 28; y < foot - 24; y += 38) for (float q = x + 20; q < x + w - 36; q += 34)
                if (r.nextInt(100) < 34) k.drawRect(q, y, q + 13, y + 15, fill(window[r.nextInt(4)] & 0xFFFFFF | lights * 3 / 4 << 24));
            if (lights == 255 && r.nextInt(100) < 55) {     // a sign
                int s = new int[] {0xFF00E5FF, 0xFFFF3D8B, 0xFFB25CFF, 0xFFFFE600}[r.nextInt(4)];
                float sx = x + w * .55f, sy = foot - tall * .85f, sh = tall * .42f;
                glow(sx + 20, sy + sh / 2, sh * .8f, s & 0xFFFFFF | 0x55000000);
                box(sx, sy, 40, sh, 6, s);
                for (float y = sy + 30; y < sy + sh - 20; y += 46) k.drawRect(sx + 9, y, sx + 31, y + 12, fill(0x66000000));
            }
            x += w;
        }
    }

    // ---- an app: pictures and words one below the other, on black or on white

    private void feed(boolean dark) {
        int paper = dark ? 0xFF000000 : 0xFFFFFFFF, ink = dark ? 0xFFF2F2F2 : 0xFF17181A, grey = dark ? 0xFF8C9094 : 0xFF777B80;
        k.drawRect(0, 0, 1440, h, fill(paper));
        String[] s = words(R.array.sample_feed);
        text(s[0], 48, 214, 66, ink, true, false);
        icon(R.drawable.k_ring, 1210, 192, 66, ink);
        icon(R.drawable.k_gear, 1346, 192, 66, ink);
        int[] faces = dark ? new int[] {0xFF1F8EFA, 0xFFFF3D7F, 0xFF8E44EC, 0xFFFFA62B, 0xFF2BB673} : new int[] {0xFFC9D6E3, 0xFFE3CFC9, 0xFFD3D0E6, 0xFFE6DFC8, 0xFFCDE2D5};
        if (!dark) {                // messages, all paper: the hardest there is for white writing on glass
            for (int i = 0; 330 + 262 * i < h; i++) {
                float y = 330 + 262 * i;
                String who = s[1 + i % (s.length - 1)];
                k.drawCircle(112, y + 62, 62, fill(faces[i % 5]));
                text(who.substring(0, 1), 112, y + 84, 60, 0xFF5A6068, false, true);
                text(who, 214, y + 48, 50, ink, i % 3 == 0, false);
                box(214, y + 82, 900 - 130 * (i * 7 % 4), 20, 10, 0xFFB4B8BC);
                box(214, y + 124, 1120 - 190 * (i * 5 % 4), 20, 10, 0xFFD3D6D9);
                box(1260, y + 18, 110, 20, 10, 0xFFD3D6D9);
                k.drawRect(214, y + 208, 1440, y + 211, fill(0xFFECEEF0));
            }
            return;
        }
        for (int i = 0; i < 5; i++) {
            float x = 140 + 290 * i;
            p.setShader(null);
            k.drawCircle(x, 400, 108, fill(faces[(i + 2) % 5]));
            k.drawCircle(x, 400, 98, fill(paper));
            face(x, 400, 88, i);
            box(x - 70, 536, 140, 20, 10, 0xFF55585C);
        }
        float y = 640;
        for (int i = 0; y < h; i++, y += 1420) {
            face(98, y + 60, 50, i + 1);
            text(s[1 + i % (s.length - 1)], 180, y + 54, 46, ink, true, false);
            box(180, y + 80, 240, 18, 9, 0xFF55585C);
            scene(y + 150, 960, i);
            icon(R.drawable.k_torch, 80, y + 1186, 64, ink);
            icon(R.drawable.k_edit, 196, y + 1186, 64, ink);
            icon(R.drawable.k_media_play, 312, y + 1186, 64, ink);
            box(48, y + 1262, 1010, 22, 11, 0xFFC9CCD0);
            box(48, y + 1310, 640, 22, 11, grey);
        }
    }

    private void face(float x, float y, float r, int i) {
        int[][] two = {{0xFF264E8C, 0xFFF5A25D}, {0xFF5B2078, 0xFFFF5F8F}, {0xFF0F6B6B, 0xFFB8F2A0}, {0xFF1B1140, 0xFF00C2E0}, {0xFF7A2E1D, 0xFFFFC857}};
        int[] t = two[i % 5];
        fill(0xFF000000).setShader(new LinearGradient(x, y - r, x, y + r, t[0], t[1], Shader.TileMode.CLAMP));
        k.drawCircle(x, y, r, p);
    }

    /** Hills one behind the other, at dawn or at night. */
    private void scene(float y, float tall, int i) {
        k.save();
        k.clipRect(0, y, 1440, y + tall);
        int[] sky = i % 2 == 0 ? new int[] {0xFF1C2F6B, 0xFF6A3FA0, 0xFFF2709C, 0xFFFFC27A} : new int[] {0xFF041C32, 0xFF0B4F6C, 0xFF19A7CE};
        down(y, y + tall * .75f, sky);
        fill(sky[sky.length - 1]);
        k.drawRect(0, y + tall * .75f, 1440, y + tall, p);
        glow(1020, y + tall * .5f, 420, 0x90FFE7B0);
        k.drawCircle(1020, y + tall * .5f, 84, fill(0xFFFFF2D0));
        int[] hill = i % 2 == 0 ? new int[] {0xFFA8557F, 0xFF6B3A78, 0xFF3A2459, 0xFF160F2E} : new int[] {0xFF1C7C9C, 0xFF10566F, 0xFF0A3346, 0xFF041520};
        for (int n = 0; n < 4; n++) {
            Path q = new Path();
            q.moveTo(-10, y + tall);
            for (int x = -10; x <= 1450; x += 20) q.lineTo(x, y + tall * (.56f + .11f * n) + (float) (70 * Math.sin(x / (170f + 60 * n) + 1.7 * n + i) + 26 * Math.sin(x / 61f + n)));
            q.lineTo(1450, y + tall);
            q.close();
            k.drawPath(q, fill(hill[n]));
        }
        k.restore();
    }
}
