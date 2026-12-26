package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The original's own pictures of the charging animation, taken out of a file the owner chooses. That file is not trusted: it is only read, of its
 * names only the number of a picture is used, and sizes and counts have limits. The dropdown's process reads it, the extras' process plays the result.
 */
final class ChargeFilm {
    /** Set while the pictures are there. */
    static final String IN = "charge_film";
    /** Pictures 0 to 186; for a fast charger 43 to 185 are other ones. */
    static final int LAST = 186, FAST = 43, FAST_LAST = 185, ALL = LAST + 1 + FAST_LAST - FAST + 1;
    /** Stored as large as they are shown on a screen 1440 wide. */
    static final int W = 844, H = 1368;

    /** The most the file may have, unpacked too; what has to be free on the phone; and the most that is stored: pictures that are small in the file may be large here. */
    private static final long FILE = 80 << 20, UNPACKED = 400 << 20, ROOM = 160 << 20, STORED = 120 << 20;
    private static final int PICTURE = 6 << 20, ENTRIES = 20000;
    /** Shades are stored in steps of this: the eye sees no difference, and a picture takes half the room. */
    private static final int STEP = 17;
    private static final Pattern NAME = Pattern.compile("(?:.*/)?cb_(swarp_)?charge_(\\d{3})\\.(?:png|webp)");

    /** What went wrong, as a text of the app; n: how many pictures there were. */
    static final class Problem extends IOException {
        final int text, n;

        Problem(int text, int n) {
            super("problem " + text);
            this.text = text;
            this.n = n;
        }
    }

    private static final Handler main = new Handler(Looper.getMainLooper());
    /** The one the page goes by, or null. */
    private static Reading at;
    static volatile int done;
    /** Why the last one failed, or null. */
    static Problem problem;
    /** The settings page while it is open, else null: told of every picture and of the end. */
    static Runnable page;

    private ChargeFilm() {}

    static boolean in(Context c) { return Prefs.of(c).getInt(IN, 0) > 0; }
    static boolean reads() { return at != null; }
    private static File folder(Context c) { return new File(c.getFilesDir(), "charge_pictures"); }
    /** Folders of readings that are not finished begin so. */
    private static final String HALF = "charge_half";

    /** Where a picture lies. fast: of the yellow series, where there is one. */
    static File file(Context c, int n, boolean fast) { return new File(folder(c), name(fast && n >= FAST && n <= FAST_LAST, n)); }
    private static String name(boolean fast, int n) { return (fast ? "f" : "c") + n; }

    // ---- main thread

    static void read(Context c, Uri from) {
        if (at != null) return;
        done = 0;
        problem = null;
        at = new Reading(c.getApplicationContext(), from);
        at.start();
    }

    /** At once, also when the file is on the net and does not come: the thread may hang on for a while, but nobody waits for it. */
    static void cancel() {
        Reading r = at;
        if (r == null) return;
        at = null;
        r.stop = true;
        new Thread(r::close, "charge cancel").start();
        tell();
    }

    static void forget(Context c) {
        if (in(c)) Prefs.put(c, IN, 0);
        clean(List.of(folder(c)));
    }

    /** Any thread. */
    static void undo(Context c) {
        main.post(() -> {
            cancel();
            forget(c);
        });
    }

    /** What an import has left behind that was cut off with its process. */
    static void tidy(Context c) {
        if (at != null) return;
        File[] all = c.getFilesDir().listFiles((d, n) -> n.startsWith(HALF) || n.equals(folder(c).getName()) && !in(c));
        if (all != null && all.length > 0) clean(List.of(all));
    }

    private static void clean(List<File> folders) { new Thread(() -> folders.forEach(ChargeFilm::wipe), "charge clean").start(); }

    private static void tell() { if (page != null) page.run(); }

    // ---- the second thread

    /** One reading. It has a stop and a folder of its own, so that one that hangs is never in the way of the next. */
    private static final class Reading extends Thread {
        private final Context c;
        private final Uri from;
        volatile boolean stop;
        private volatile InputStream in;
        private File next;

        Reading(Context c, Uri from) {
            super("charge pictures");
            this.c = c;
            this.from = from;
        }

        void close() {
            try {
                if (in != null) in.close();
            } catch (IOException | RuntimeException e) { /* it is read by nobody any more */ }
        }

        @Override public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            Problem p = null;
            try (InputStream i = c.getContentResolver().openInputStream(from)) {
                if (i == null) throw new IOException("no stream");
                in = i;
                take(i);
            } catch (Problem e) {
                p = e;
            } catch (Exception | LinkageError | OutOfMemoryError e) {
                // only what kind of error: the rest of it has the file's name and folder in it
                if (!stop) Trail.add("charge: the file could not be read, " + e.getClass().getSimpleName());
                p = new Problem(R.string.charge_film_bad, 0);
            }
            if ((p != null || stop) && next != null) wipe(next);
            Problem end = p;
            main.post(() -> end(end));
        }

        /** Main thread. Everything or nothing: only here the finished folder gets its name. */
        private void end(Problem p) {
            if (at != this) {           // cancelled in the last moment
                if (next != null) clean(List.of(next));
                return;
            }
            at = null;
            if (p == null) {
                File now = folder(c), old = new File(c.getFilesDir(), HALF + "_old" + System.nanoTime());          // what was there stays until this moment
                now.renameTo(old);
                if (!next.renameTo(now)) {
                    old.renameTo(now);
                    clean(List.of(next));
                    p = new Problem(R.string.charge_film_bad, 0);
                }
                clean(List.of(old));
            }
            problem = p;
            if (p == null) Prefs.put(c, IN, 1);
            tell();
        }

        private void take(InputStream from) throws IOException {
            if (c.getFilesDir().getUsableSpace() < ROOM) throw new Problem(R.string.charge_film_room, 0);
            next = Files.createTempDirectory(c.getFilesDir().toPath(), HALF).toFile();
            boolean[] have = new boolean[2 * LAST + 2];
            int n = 0;
            long all = 0, stored = 0;
            byte[] part = new byte[1 << 16];
            Shrink s = new Shrink();
            try (ZipInputStream z = new ZipInputStream(new Short(from))) {
                ZipEntry e;
                for (int i = 0; n < ALL && (e = z.getNextEntry()) != null; i++) {
                    if (i > ENTRIES) throw new Problem(R.string.charge_film_large, n);
                    int me = number(e.getName());
                    boolean mine = me >= 0 && !have[me];
                    s.raw.reset();
                    for (int r; (r = z.read(part)) > 0;) {
                        if (stop) throw new IOException("stopped");
                        if ((all += r) > UNPACKED || mine && s.raw.size() + r > PICTURE) throw new Problem(R.string.charge_film_large, n);
                        if (mine) s.raw.write(part, 0, r);
                    }
                    if (!mine) continue;
                    File to = new File(next, name(me > LAST, me % (LAST + 1)));
                    s.store(to);
                    if ((stored += to.length()) > STORED) throw new Problem(R.string.charge_film_much, n);
                    have[me] = true;
                    n++;
                    if (stop) throw new IOException("stopped");
                    done = n;
                    main.post(ChargeFilm::tell);
                }
            }
            if (n < ALL) throw new Problem(n == 0 ? R.string.charge_film_wrong : R.string.charge_film_part, n);
        }
    }

    /** Which picture a name in the file stands for, or -1. The yellow ones count on after the others. Nothing else of the name is used. */
    static int number(String name) {
        Matcher m = NAME.matcher(name);
        if (!m.matches()) return -1;
        int n = Integer.parseInt(m.group(2));
        if (m.group(1) == null) return n <= LAST ? n : -1;
        return n >= FAST && n <= FAST_LAST ? LAST + 1 + n : -1;
    }

    /** Not more than an APK of this kind can have. */
    private static final class Short extends FilterInputStream {
        private long n;

        Short(InputStream i) { super(i); }

        private int count(int r) throws IOException {
            if (r > 0 && (n += r) > FILE) throw new Problem(R.string.charge_film_large, 0);
            return r;
        }

        @Override public int read() throws IOException {
            int b = super.read();
            count(b < 0 ? 0 : 1);
            return b;
        }

        @Override public int read(byte[] b, int at, int most) throws IOException { return count(super.read(b, at, most)); }
    }

    /** Makes one picture after the other as large as it is shown; always in the same two pictures. */
    private static final class Shrink {
        final Raw raw = new Raw();
        private final Bitmap small = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        private final Canvas canvas = new Canvas(small);
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final int[] dots = new int[W * H];
        private Bitmap large;

        Shrink() { paint.setBlendMode(BlendMode.SRC); }

        void store(File to) throws IOException {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw.bytes(), 0, raw.size(), o);
            // looked at before anything is unpacked: a picture says itself how much memory it wants
            if (o.outWidth != ChargePicture.WIDE || o.outHeight != ChargePicture.HIGH || !"image/png".equals(o.outMimeType) && !"image/webp".equals(o.outMimeType)) throw new Problem(R.string.charge_film_wrong, 0);
            o.inJustDecodeBounds = false;
            o.inScaled = false;
            o.inMutable = true;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inBitmap = large;
            large = BitmapFactory.decodeByteArray(raw.bytes(), 0, raw.size(), o);
            if (large == null) throw new IOException("broken picture");
            canvas.drawBitmap(large, null, new RectF(0, 0, W, H), paint);
            small.getPixels(dots, 0, W, 0, 0, W, H);
            for (int i = 0; i < dots.length; i++) if (dots[i] != 0) dots[i] = coarse(dots[i]);
            small.setPixels(dots, 0, W, 0, 0, W, H);
            try (FileOutputStream f = new FileOutputStream(to)) {
                if (!small.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 30, f)) throw new IOException("not stored");
            }
        }

        private static int coarse(int c) {
            int a = step(c >>> 24);
            return a == 0 ? 0 : a << 24 | step(c >> 16 & 255) << 16 | step(c >> 8 & 255) << 8 | step(c & 255);
        }

        private static int step(int v) { return (v + STEP / 2) / STEP * STEP; }
    }

    /** Gives its bytes without a copy. */
    private static final class Raw extends ByteArrayOutputStream {
        byte[] bytes() { return buf; }
    }

    private static void wipe(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) x.delete();
        f.delete();
    }
}
