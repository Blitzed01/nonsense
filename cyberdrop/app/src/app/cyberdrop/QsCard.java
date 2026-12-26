package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;

/**
 * The card with the switches. "full" says how far it is pulled open: at 0 the date, six tiles, the slider and the footer;
 * at 1 the whole grid with names, four to a row and three rows to a page.
 * Heights and places were measured on a real screenshot of the 8T (0) or added up from OnePlus's own values (1).
 */
final class QsCard extends ViewGroup {
    interface Host extends SliderView.Level {
        void tile(Tile t);
        void tileSettings(Tile t);
        void date();
        void carrier();
        void edit();
        void gear();
        void gearHeld();
    }

    /** A tile on glass: where its middle is and how visible the whole is; the rest it says itself. */
    interface Disc { void at(float x, float y, float a, TileView v); }

    static final float LINE = 3;                                                // 8T px: what is kept free for the outline, whatever its width is
    private static final float QUICK_H = 230.4f, QUICK_Y = 83.9f, QUICK_X = 37, DATE_Y = 29.7f;       // dp
    private static final float FULL_REST = 177, FULL_TOP = 42, ROW = 105, GRID_X = 56, DOTS_UP = 114.5f;
    private static final float SLIDER_UP = 77.3f, FOOT_UP = 27.4f, HANDLE_UP = 10.8f, SIDE = 20;
    static final int QUICK = 6;
    /** At a big size the six of the top row come close together. Circles may, as in version 1.0; of the other shapes nothing but one bar would be left, so they keep this gap (dp). */
    private static final float GAP = 4;

    /** From the card's lower edge up to the middle of the slider, in dp. */
    static float sliderUp() { return SLIDER_UP; }

    private final Host host;
    private final Paint back = Look.fill(0), line = Look.line(0, 1), dot = Look.fill(0), handle = Look.fill(0);
    private final Look.Ink above = new Look.Ink(), below = new Look.Ink();         // what stands over the tiles, and what in the lowest line
    private Skin skin;
    final SliderView slider;
    private final Line date, carrier;
    private final Icons status;
    private final Button edit, gear;
    private final List<TileView> tiles = new ArrayList<>();
    private int columns = 4, rows = 3;
    private float full, page;
    private boolean glass;
    private Glass.Glow glow;
    private final Spring turn = new Spring(420, .002f, v -> { page = v; place(); turned(); });
    private final int slop;
    private float downX, downY, startPage;
    private boolean paging;
    private VelocityTracker speed;

    QsCard(Context c, Host host) {
        super(c);
        this.host = host;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
        addView(date = new Line(c, 16, () -> host.date()));
        addView(status = new Icons(c));
        addView(slider = new SliderView(c, host));
        addView(carrier = new Line(c, 13, () -> host.carrier()));
        addView(edit = new Button(c, R.drawable.k_edit, R.string.edit_tiles));
        addView(gear = new Button(c, R.drawable.k_gear, R.string.phone_settings));
        edit.setOnClickListener(v -> host.edit());
        gear.setOnClickListener(v -> host.gear());
        gear.setOnLongClickListener(Feel.held(host::gearHeld));
        skin(Looks.now(), false);
    }

    /** on: the panel draws this card's back, its outline and the discs of its tiles as glass. */
    void skin(Skin s, boolean on) {
        skin = s;
        glass = on;
        setClipChildren(!on);           // a tile that is held gets bigger than its view there
        if (on && glow == null) glow = new Glass.Glow(0, 0, 8, false);
        if (on) glow.of(s.line, .8f * s.share(Skin.GLOW));
        back.setColor(s.body);
        line.setColor(s.line);
        line.setStrokeWidth(U.f(s.width));
        dot.setColor(s.plain);
        carrier.color(s.plain);
        status.color(s.text);
        edit.press.setColor(s.press);
        gear.press.setColor(s.press);
        above.on(s, on, Skin.CARD);
        below.on(s, on, Skin.CARD);
        above();
        below();
        slider.skin(s, on);
        for (TileView v : tiles) {
            v.skin(s, on);
            v.radius(radius());
        }
        invalidate();
    }

    /** What takes longer than new colours: more room at the bottom when the card may swing beyond its full height. */
    void kept() { if (swings != skin.damping < 1) requestLayout(); }

    private boolean swings;

    private void above() { date.color(above.icon); }

    private void below() {
        handle.setColor(below.icon);
        edit.color(below.icon);
        gear.color(below.icon);
        invalidate();
    }

    /** x, y: where this card lies on the screen. */
    void behind(Glass g, float x, float y) {
        float h = height(), w = getWidth();
        if (above.behind(g, x, y, x + w, y + U.dp(2 * DATE_Y))) above();
        if (below.behind(g, x, y + h - U.dp(2 * FOOT_UP), x + w, y + h)) below();
        slider.behind(g, x + slider.getTranslationX(), y + slider.getTranslationY());
        for (int i = 0; i < tiles.size(); i++) tiles.get(i).behind(g, x + tiles.get(i).getTranslationX(), y + tiles.get(i).getTranslationY());
    }

    /** A tile's look is changing. */
    void moved() { host.moved(); }

    /** How strong the shadows of the tiles may be: a bigger size brings the six of the top row closer together, at 115 % nearly side by side. 1 at 100 %, and for the whole grid. */
    float shade() { return U.lerp(U.clamp01((quickPitch(getWidth()) - 2 * radius()) / U.dp(11.8f)), 1, U.clamp01(full)); }

    /** The tiles as they stand right now, for the glass. x, y: where this card is. */
    void discs(Canvas c, float x, float y, Disc d) {
        c.save();
        c.clipRect(x + U.f(LINE), y + U.f(LINE), x + getWidth() - U.f(LINE), y + height() - U.dp(SLIDER_UP) - U.dp(SliderView.ROW / 2));
        for (int i = 0; i < tiles.size(); i++) {
            TileView v = tiles.get(i);
            if (v.getVisibility() != VISIBLE) continue;
            d.at(x + v.getTranslationX() + v.getWidth() / 2f, y + v.getTranslationY() + U.dp(TileView.DISC / 2), v.getAlpha(), v);
        }
        c.restore();
    }

    /** From the middle of a tile to its edge. */
    float radius() {
        float r = U.dp(TileView.DISC / 2);
        return skin.get(Skin.SHAPE) == 0 || getWidth() == 0 ? r : Math.min(r, (quickPitch(getWidth()) - U.dp(GAP)) / 2);
    }

    // ---- content

    void setTiles(List<Tile> list) {
        boolean same = list.size() == tiles.size();
        for (int i = 0; same && i < list.size(); i++) same = tiles.get(i).tile == list.get(i);
        if (!same) {
            for (TileView v : tiles) removeView(v);
            tiles.clear();
            for (Tile t : list) {
                TileView v = new TileView(getContext(), t);
                v.skin(skin, glass);
                v.setOnClickListener(x -> {
                    Feel.tick(x, HapticFeedbackConstants.VIRTUAL_KEY, Feel.BEFORE);
                    host.tile(t);
                });
                v.setOnLongClickListener(new OnLongClickListener() {
                    @Override public boolean onLongClick(View x) {
                        Feel.tick(x, HapticFeedbackConstants.LONG_PRESS, Feel.BEFORE);
                        host.tileSettings(t);
                        return true;
                    }

                    /** Android would add one more of the same. */
                    @Override public boolean onLongClickUseDefaultHapticFeedback(View x) { return false; }
                });
                tiles.add(v);
                addView(v);
            }
            page = Math.min(page, pages() - 1);
            requestLayout();
        }
        showTiles(false);
    }

    void showTiles(boolean animate) { for (TileView v : tiles) v.show(animate); }

    void show(StatusInfo i) {
        date.setText(i.date);
        carrier.setText(i.carrier);
        status.set(i.icons);
    }

    // ---- places

    private int perPage() { return columns * rows; }
    private int pages() { return Math.max(1, (tiles.size() + perPage() - 1) / perPage()); }
    private int rowsUsed() { return Math.max(2, Math.min(rows, (tiles.size() + columns - 1) / columns)); }

    float quickHeight() { return U.dp(QUICK_H); }
    float fullHeight() { return U.dp(FULL_REST + ROW * rowsUsed()); }
    float height() { return U.lerp(quickHeight(), fullHeight(), full); }
    float full() { return full; }

    void setFull(float f) {
        if (f == full) return;
        full = f;
        place();
    }

    /** Back to the first page, for the next time the panel opens. */
    void reset() {
        turn.stop();
        page = 0;
        place();
    }

    private int shown;          // the page that is there for the most part

    private void turned() {
        int p = Math.max(0, Math.min(pages() - 1, Math.round(page)));
        if (p != shown) Feel.tick(this, HapticFeedbackConstants.SEGMENT_TICK, Feel.MORE);
        shown = p;
    }

    /** How many columns and rows a page has on a screen of this size. */
    void grid(boolean wide) {
        columns = wide ? 6 : 4;
        rows = wide ? 2 : 3;
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        int cell = Math.round(pitch(width)), tall = U.idp(TileView.DISC + 44);
        for (TileView v : tiles) v.measure(exactly(cell), exactly(tall));
        slider.measure(exactly(width), exactly(U.idp(SliderView.ROW)));
        int row = U.idp(36), third = Math.max(0, Math.round(width - 2 * U.dp(SIDE)) );
        date.measure(MeasureSpec.makeMeasureSpec(Math.round(third * .62f), MeasureSpec.AT_MOST), exactly(row));
        status.measure(MeasureSpec.makeMeasureSpec(Math.max(0, third - date.getMeasuredWidth() - U.idp(8)), MeasureSpec.AT_MOST), exactly(row));
        carrier.measure(MeasureSpec.makeMeasureSpec(Math.max(0, third - U.idp(110)), MeasureSpec.AT_MOST), exactly(row));
        edit.measure(exactly(U.idp(42)), exactly(U.idp(44)));
        gear.measure(exactly(U.idp(42)), exactly(U.idp(44)));
        swings = skin.damping < 1;
        setMeasuredDimension(width, (int) Math.ceil(Math.max(quickHeight(), fullHeight()) + (swings ? .3f * (fullHeight() - quickHeight()) : 0)));
    }

    private static int exactly(int v) { return MeasureSpec.makeMeasureSpec(Math.max(0, v), MeasureSpec.EXACTLY); }
    private float pitch(int width) { return (width - 2 * U.dp(GRID_X)) / (columns - 1); }
    private static float quickPitch(int width) { return (width - 2 * U.dp(QUICK_X)) / (QUICK - 1); }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        }
        place();
    }

    private static void centre(View v, float x, float y) {
        v.setTranslationX(x - v.getWidth() / 2f);
        v.setTranslationY(y - v.getHeight() / 2f);
    }

    private static void fade(View v, float a) {
        v.setAlpha(a);
        int vis = a <= 0 ? INVISIBLE : VISIBLE;
        if (v.getVisibility() != vis) v.setVisibility(vis);
    }

    private void place() {
        int w = getWidth();
        if (w == 0) return;
        float h = height(), side = U.f(LINE) + U.dp(SIDE);
        float early = 1 - U.part(full, 0, .4f), late = U.part(full, .4f, 1);
        date.setTranslationX(side);
        date.setTranslationY(U.dp(DATE_Y) - date.getHeight() / 2f - U.dp(10) * full);
        fade(date, early);
        status.setTranslationX(w - side - status.getWidth());
        status.setTranslationY(U.dp(DATE_Y) - status.getHeight() / 2f - U.dp(10) * full);
        fade(status, early);
        centre(slider, w / 2f, h - U.dp(SLIDER_UP));
        carrier.setTranslationX(side);
        carrier.setTranslationY(h - U.dp(FOOT_UP) - carrier.getHeight() / 2f);
        // the gear's picture ends 20 dp from the edge and OnePlus adds 8 px behind it
        float gearX = w - side - U.f(8) - U.dp(SliderView.ICON / 2);
        centre(gear, gearX, h - U.dp(FOOT_UP));
        centre(edit, gearX - U.dp(42), h - U.dp(FOOT_UP));
        fade(edit, late);

        float quickPitch = quickPitch(w), pitch = pitch(w), half = U.dp(TileView.DISC / 2), radius = radius();
        int per = perPage();
        for (int i = 0; i < tiles.size(); i++) {
            TileView v = tiles.get(i);
            v.radius(radius);
            int p = i / per, n = i % per;
            float gx = U.dp(GRID_X) + n % columns * pitch + (p - page) * w, gy = U.dp(FULL_TOP + TileView.CELL / 2) + n / columns * U.dp(ROW);
            float x = gx, y = gy;
            boolean quick = i < QUICK;
            if (quick) {
                float m = Look.STANDARD.getInterpolation(U.clamp01(full));
                x = U.lerp(U.dp(QUICK_X) + i * quickPitch, gx, m);
                y = U.lerp(U.dp(QUICK_Y), gy, m);
                v.setLabelAlpha(late);
            }
            v.setTranslationX(x - v.getWidth() / 2f);
            v.setTranslationY(y - half);
            boolean near = Math.abs(p - page) < 1 || quick && full < 1;
            fade(v, !near ? 0 : quick ? 1 : late);
            v.reach = (full > .5f ? pitch : quickPitch) / 2;
        }
        host.moved();
        invalidate();
    }

    // ---- drawing

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = height(), o = U.f(skin.width) / 2, r = U.f(skin.round);
        if (!glass) {
            c.drawRoundRect(o, o, w - o, h - o, r, r, back);
            if (o > 0) c.drawRoundRect(o, o, w - o, h - o, r, r, line);
        }
        float a = 1 - U.part(full, 0, .8f);
        if (a > 0) {
            handle.setAlpha(Math.round(255 * a));
            float hw = U.dp(33) / 2, hh = U.dp(4) / 2, y = h - U.dp(HANDLE_UP);
            c.drawRoundRect(w / 2 - hw, y - hh, w / 2 + hw, y + hh, hh, hh, handle);
            if (glass) glow.draw(c, w / 2 - hw, y - hh, w / 2 + hw, y + hh, a);
        }
        int pages = pages();
        float late = U.part(full, .5f, 1);
        if (late > 0 && pages > 1) {
            float step = U.dp(16), rad = U.dp(3.5f), y = h - U.dp(DOTS_UP), x0 = w / 2 - step * (pages - 1) / 2;
            for (int i = 0; i < pages; i++) {
                float near = U.clamp01(1 - Math.abs(page - i));
                dot.setAlpha(Math.round(255 * late * U.lerp(.42f * .85f, .85f, near)));
                // the dot stretches while the page moves
                float s = 1 - Math.abs(2 * near - 1), wide = near > 0 && near < 1 ? U.dp(3) * s : 0;
                c.drawRoundRect(x0 + i * step - rad - wide, y - rad, x0 + i * step + rad + wide, y + rad, rad, rad, dot);
            }
        }
    }

    @Override protected boolean drawChild(Canvas c, View v, long time) {
        if (!(v instanceof TileView)) return super.drawChild(c, v, time);
        c.save();
        c.clipRect(U.f(LINE), U.f(LINE), getWidth() - U.f(LINE), height() - U.dp(SLIDER_UP) - U.dp(SliderView.ROW / 2));
        boolean more = super.drawChild(c, v, time);
        c.restore();
        return more;
    }

    // ---- turning pages

    /** On glass a tile answers the finger at once; if that turns out to swipe, the tile lets go again. */
    @Override public boolean shouldDelayChildPressedState() { return !glass; }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                paging = false;
                downX = e.getX();
                downY = e.getRawY();        // on the screen: the card itself may still be sliding in
                // a page on its way can be caught; it looks finished long before it is, so then taps count already
                if (turn.running() && Math.abs(turn.goal() - page) > .03f && e.getY() < height()) {
                    begin(e);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                float dx = Math.abs(e.getX() - downX);
                if (!slider.touched() && full > .5f && pages() > 1 && dx > slop && dx > Math.abs(e.getRawY() - downY)) {
                    begin(e);
                    return true;
                }
        }
        return false;
    }

    private void begin(MotionEvent e) {
        turn.stop();
        paging = true;
        startPage = page;
        shown = Math.round(page);
        downX = e.getX();
        getParent().requestDisallowInterceptTouchEvent(true);
        if (speed != null) speed.recycle();
        speed = VelocityTracker.obtain();
        speed.addMovement(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return e.getY() < height();
        if (!paging) {
            // nothing under the finger wanted the touch, but it can still turn a page
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) onInterceptTouchEvent(e);
            return true;
        }
        speed.addMovement(e);
        float w = getWidth(), moved = (downX - e.getX()) / w;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                float p = startPage + moved, last = pages() - 1;
                page = p < 0 ? p / 3 : p > last ? last + (p - last) / 3 : p;
                place();
                turned();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                speed.computeCurrentVelocity(1000);
                float v = -speed.getXVelocity() / w, from = Math.abs(startPage - Math.round(startPage)) < .1f ? Math.round(startPage) : startPage;
                int to = Math.abs(v) > .4f ? (int) (v > 0 ? Math.floor(from + 1) : Math.ceil(from - 1)) : Math.round(page);
                turn.like(skin.pace, Feel.calm(getContext()) ? 1 : skin.damping);
                turn.go(page, U.clamp(to, 0, pages() - 1), v, null);
                speed.recycle();
                speed = null;
                paging = false;
        }
        return true;
    }

    // ---- small parts

    /** One line of text that can be tapped. */
    private static final class Line extends View {
        private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private CharSequence text = "";

        Line(Context c, float size, Runnable tap) {
            super(c);
            p.setTypeface(Look.regular(c));
            p.setTextSize(U.dp(size));
            setOnClickListener(v -> tap.run());
        }

        void color(int color) {
            p.setColor(color);
            invalidate();
        }

        void setText(CharSequence t) {
            if (TextUtils.equals(t, text)) return;
            text = t == null ? "" : t;
            setContentDescription(text);
            requestLayout();
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.min(MeasureSpec.getSize(w), (int) Math.ceil(p.measureText(text, 0, text.length())) + 1), MeasureSpec.getSize(h));
        }

        @Override protected void onDraw(Canvas c) {
            CharSequence t = TextUtils.ellipsize(text, p, getWidth(), TextUtils.TruncateAt.END);
            c.drawText(t, 0, t.length(), 0, getHeight() / 2f - (p.ascent() + p.descent()) / 2, p);
        }
    }

    /** The status icons right of the date. */
    private static final class Icons extends View {
        private static final float SIZE = 17, GAP = 3;
        private int[] ids = {};
        private Drawable[] icons = {};
        private int color;

        Icons(Context c) { super(c); }

        void color(int c) {
            color = c;
            for (Drawable d : icons) Look.tint(d, c);
            invalidate();
        }

        void set(int[] now) {
            if (java.util.Arrays.equals(now, ids)) return;
            ids = now.clone();
            icons = new Drawable[ids.length];
            for (int i = 0; i < ids.length; i++) icons[i] = Look.icon(getContext(), ids[i], color);
            requestLayout();
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.min(MeasureSpec.getSize(w), ids.length == 0 ? 0 : U.idp(ids.length * (SIZE + GAP) - GAP)), MeasureSpec.getSize(h));
        }

        @Override protected void onDraw(Canvas c) {
            float s = U.dp(SIZE), x = getWidth() - s, y = (getHeight() - s) / 2;
            for (int i = icons.length - 1; i >= 0 && x > -1; i--, x -= s + U.dp(GAP)) {
                icons[i].setBounds(Math.round(x), Math.round(y), Math.round(x + s), Math.round(y + s));
                icons[i].draw(c);
            }
        }
    }

    /** Pencil and gear. */
    private static final class Button extends View {
        private final Drawable d;
        private final Paint press = Look.fill(0);

        Button(Context c, int icon, int name) {
            super(c);
            d = Look.icon(c, icon, 0);
            setContentDescription(c.getString(name));
            setClickable(true);
            setFocusable(true);
        }

        void color(int color) {
            Look.tint(d, color);
            invalidate();
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, h = U.dp(SliderView.ICON / 2);
            if (isPressed()) c.drawCircle(cx, cy, Math.min(cx, cy), press);
            d.setBounds(Math.round(cx - h), Math.round(cy - h), Math.round(cx + h), Math.round(cy + h));
            d.draw(c);
        }
    }
}
