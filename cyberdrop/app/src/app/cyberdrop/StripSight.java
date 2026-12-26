package app.cyberdrop;

import android.graphics.Rect;

/** What can be seen of an app at the upper edge of the screen: whether it paints a strip of its own behind the clock, and in which colour. Numbers only, see Bright. */
final class StripSight {
    /** So far apart may two places be, 0..1 in each colour, and still count as one; more where our own blur already stands and brings some of the app's colours up. */
    private static final float SAME = .05f, BLURRED = .14f;
    /** Places in the first line, in the second one, where some lie below clock and icons, and in the app itself. */
    private static final int TOP = 4, LOW = 12, APP = 8;

    /** False: a protected app, black all over in a picture. */
    final boolean known;
    /** One colour behind the clock: the app's own strip, with a hard edge below as soon as something else lies there. False: the app draws up to the upper edge itself. */
    final boolean own;
    final int color;
    /** The window of the app it was seen in; whoever keeps it writes it down. */
    int window = -1;

    private StripSight(boolean known, boolean own, int color) {
        this.known = known;
        this.own = own;
        this.color = color;
    }

    /**
     * Where to look: a line right at the upper edge, above clock and icons; one right above the end of the status bar, below them; and the app itself, only
     * to tell a black app from a protected one. A picture is looked at in squares of 16 pixels, so the lines keep well inside one row of these.
     */
    static Rect[] places(Rect screen, int bar) {
        Rect[] r = new Rect[TOP + LOW + APP];
        int w = screen.width(), y = Math.max(0, bar / 16 - 1) * 16, down = screen.height() * 9 / 10;        // not to the end: the phone's own line for going home is there
        for (int i = 0; i < TOP; i++) r[i] = new Rect(w * i / TOP, 2, w * (i + 1) / TOP, 13);
        for (int i = 0; i < LOW; i++) r[TOP + i] = new Rect(w * i / LOW, y + 3, w * (i + 1) / LOW, y + 13);
        for (int i = 0; i < APP; i++) {
            int x = i % 4, top = i < 4 ? bar + 16 : (bar + down) / 2;
            r[TOP + LOW + i] = new Rect(w * x / 4, top, w * (x + 1) / 4, i < 4 ? (bar + down) / 2 : down);
        }
        return r;
    }

    /** blurred: our own live blur stands there already. */
    static StripSight of(Bright.Seen[] v, boolean blurred) {
        boolean known = false;
        for (int i = 0; i < v.length; i++) if (i < TOP || i >= TOP + LOW) known |= v[i].known;           // in the second line the phone's own icons may be
        float[] mean = new float[3], least = {1, 1, 1}, most = new float[3];
        for (int i = 0; i < TOP; i++) for (int k = 0; k < 3; k++) {
            float x = part(v[i], k);
            mean[k] += x / TOP;
            least[k] = Math.min(least[k], x);
            most[k] = Math.max(most[k], x);
        }
        boolean own = true;
        for (int k = 0; k < 3; k++) own &= most[k] - least[k] <= (blurred ? BLURRED : SAME);
        int same = 0;
        for (int i = TOP; i < TOP + LOW; i++) {
            boolean s = true;
            for (int k = 0; k < 3; k++) s &= Math.abs(part(v[i], k) - mean[k]) <= SAME;
            if (s) same++;
        }
        return new StripSight(known, own && (blurred || same >= LOW / 3), android.graphics.Color.rgb(mean[0], mean[1], mean[2]));
    }

    private static float part(Bright.Seen s, int k) { return k == 0 ? s.r : k == 1 ? s.g : s.b; }
}
