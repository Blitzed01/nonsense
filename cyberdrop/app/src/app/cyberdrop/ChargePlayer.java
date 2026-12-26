package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import java.io.File;
import java.util.function.Consumer;

/**
 * Plays the original's pictures: one is shown while the next is read into the other on a second thread. What comes too late is left out, nothing
 * ever waits. Main thread, except read().
 */
final class ChargePlayer {
    /** So many a second. */
    static final int RATE = 30;

    private final Context c;
    private final Consumer<Runnable> work, answer;
    private final BitmapFactory.Options o = new BitmapFactory.Options();
    private Bitmap shown = Bitmap.createBitmap(ChargeFilm.W, ChargeFilm.H, Bitmap.Config.ARGB_8888), next = Bitmap.createBitmap(ChargeFilm.W, ChargeFilm.H, Bitmap.Config.ARGB_8888);
    /** What is in the two, -1: nothing yet; which one is being read, -1: none. */
    private int now = -1, ready = -1, reads = -1, missed, played;
    private boolean fast;
    private long took;

    /** work: runs it on the second thread; answer: back on the main one. */
    ChargePlayer(Context c, Consumer<Runnable> work, Consumer<Runnable> answer) {
        this.c = c;
        this.work = work;
        this.answer = answer;
    }

    /** The files are not there or cannot be read: draw it instead. */
    boolean broken() { return missed > 4 && played == 0; }

    /** Before every picture on the screen: number n is due. True: another one is to be shown now. */
    boolean at(int n, boolean fast) {
        if (ready >= 0 && ready <= n) {
            Bitmap b = shown;
            shown = next;
            next = b;
            now = ready;
            ready = -1;
            played++;
            // what was shown until now may still be on its way to the screen: it is written to only from the next time on
            return true;
        }
        if (reads >= 0 || ready >= 0) return false;
        int want = Math.min(ChargeFilm.LAST, Math.max(now + 1, n + (int) (took * RATE / 1000) + (now < 0 ? 0 : 1)));
        if (want <= now) return false;
        reads = want;
        this.fast = fast;
        work.accept(this::read);
        return false;
    }

    Bitmap picture() { return now < 0 ? null : shown; }
    int number() { return now; }

    private void read() {
        long from = SystemClock.uptimeMillis();
        boolean ok = false;
        try {
            File f = ChargeFilm.file(c, reads, fast);
            o.inScaled = false;
            o.inMutable = true;
            o.inBitmap = next;
            ok = BitmapFactory.decodeFile(f.getPath(), o) == next;
        } catch (RuntimeException e) { /* it does not fit, or cannot be read: then the drawn picture comes, and the extra goes on */ }
        boolean good = ok;
        long ms = SystemClock.uptimeMillis() - from;
        answer.accept(() -> {
            took = ms;
            if (good) ready = reads; else missed++;
            reads = -1;
        });
    }
}
