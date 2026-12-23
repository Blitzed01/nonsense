package app.cyberdrop;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Choose and order the tiles: hold and drag, or tap to take one in or out. */
public final class EditActivity extends Activity {
    private static final int LEAST = 6;

    private Board board;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        android.graphics.Rect r = getWindowManager().getMaximumWindowMetrics().getBounds();
        if (DropService.running == null) U.fit(r.width(), r.height(), Prefs.size(this));
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, getString(R.string.edit_tiles), 24, 0xFFFFFFFF, false);
        title.setTypeface(Look.light(this));
        title.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), 0, Ui.dp(this, 8));
        all.addView(title);
        ScrollView s = new ScrollView(this);
        s.addView(board = new Board(this, s));
        all.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.END);
        foot.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 10));
        foot.addView(Ui.button(this, getString(R.string.reset), false, () -> {
            Prefs.tiles(this, null);
            board.load();
            tell();
        }));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = Ui.dp(this, 10);
        foot.addView(Ui.button(this, getString(R.string.done), true, this::finish), p);
        all.addView(foot);
        Ui.clearOfBars(this, all, 0);
        setContentView(all);
        board.load();
    }

    private void save() {
        List<String> ids = new ArrayList<>();
        for (Tile t : board.mine) ids.add(t.id);
        Prefs.tiles(this, ids);
        tell();
    }

    private static void tell() { if (DropService.running != null) DropService.running.renew(); }

    /** Two grids, one below the other: what is in the panel, and what else there is. */
    private final class Board extends ViewGroup {
        private static final int COLUMNS = 4, PAGE = 12;
        private static final float ROW = 105, TOP = 22, HEAD = 40, SIDE = 13;          // dp of the 8T

        final List<Tile> mine = new ArrayList<>(), rest = new ArrayList<>();
        private final Map<Tile, TileView> views = new HashMap<>();
        private final ScrollView scroll;
        private final Paint back = Look.fill(Look.PANEL), line = Look.line(Look.CYAN, U.f(QsCard.LINE)), cut = Look.line(Look.TILE_RING, U.dp(1)), badge = Look.fill(Look.CYAN);
        private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable plus, minus;
        private final int slop;
        private Tile held;
        private boolean dragging;
        private float downX, downY, x, y;
        private int over;

        Board(Context c, ScrollView s) {
            super(c);
            scroll = s;
            setWillNotDraw(false);
            words.setTypeface(Look.regular(c));
            words.setTextSize(U.dp(13));
            words.setColor(Look.STATUS);
            plus = Look.icon(c, R.drawable.k_plus, 0xFF000000);
            minus = Look.icon(c, R.drawable.k_minus, 0xFF000000);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        void load() {
            removeCallbacks(lift);          // another finger may hold a tile right now
            held = null;
            dragging = false;
            Map<String, Tile> all = Tiles.all(null);
            mine.clear();
            rest.clear();
            removeAllViews();
            views.clear();
            mine.addAll(Tiles.chosen(getContext(), all));
            for (Tile t : all.values()) {
                if (!mine.contains(t)) rest.add(t);
                TileView v = new TileView(getContext(), t);
                v.setClickable(false);
                v.setLongClickable(false);
                views.put(t, v);
                addView(v);
            }
            requestLayout();
        }

        // ---- places

        private int rows(int n) { return Math.max(1, (n + COLUMNS - 1) / COLUMNS); }
        private float mineTop() { return U.dp(TOP + HEAD); }
        private float mineEnd() { return mineTop() + rows(mine.size()) * U.dp(ROW) + U.dp(8); }
        private float restTop() { return mineEnd() + U.dp(16 + HEAD); }
        private float restEnd() { return restTop() + rows(rest.size()) * U.dp(ROW) + U.dp(8); }
        private float pitch() { return (getWidth() - 2 * U.dp(SIDE)) / COLUMNS; }

        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w), cell = Math.round((width - 2 * U.dp(SIDE)) / COLUMNS);
            for (TileView v : views.values()) v.measure(MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(U.idp(TileView.DISC + 44), MeasureSpec.EXACTLY));
            setMeasuredDimension(width, Math.round(restEnd() + U.dp(12)));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (TileView v : views.values()) v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
            place(false);
        }

        private float slotX(int i) { return U.dp(SIDE) + i % COLUMNS * pitch(); }
        private float slotY(boolean in, int i) { return (in ? mineTop() : restTop()) + i / COLUMNS * U.dp(ROW); }

        private void place(boolean glide) {
            for (int k = 0; k < 2; k++) {
                List<Tile> l = k == 0 ? mine : rest;
                for (int i = 0; i < l.size(); i++) {
                    TileView v = views.get(l.get(i));
                    if (l.get(i) == held && dragging) continue;
                    v.animate().cancel();
                    if (glide) {
                        v.animate().translationX(slotX(i)).translationY(slotY(k == 0, i)).scaleX(1).scaleY(1).setDuration(200).setInterpolator(Look.STANDARD).setUpdateListener(a -> invalidate());
                    } else {
                        v.setTranslationX(slotX(i));
                        v.setTranslationY(slotY(k == 0, i));
                    }
                }
            }
            invalidate();
        }

        // ---- drawing

        @Override protected void dispatchDraw(Canvas c) {
            float o = U.f(QsCard.LINE) / 2, r = U.f(QsCard.RADIUS), m = U.f(24), w = getWidth();
            c.drawRoundRect(m + o, U.dp(4), w - m - o, mineEnd(), r, r, back);
            c.drawRoundRect(m + o, U.dp(4), w - m - o, mineEnd(), r, r, line);
            c.drawRoundRect(m + o, mineEnd() + U.dp(10), w - m - o, restEnd(), r, r, back);
            c.drawText(getString(R.string.drag_move), U.dp(24), U.dp(TOP + 12), words);
            c.drawText(getString(rest.isEmpty() ? R.string.drag_none : R.string.drag_add), U.dp(24), mineEnd() + U.dp(10 + 26), words);
            for (int p = PAGE; p < mine.size(); p += PAGE) {        // here the next page of the panel begins
                float y = slotY(true, p) - U.dp(9);
                c.drawLine(U.dp(24), y, w - U.dp(24), y, cut);
            }
            super.dispatchDraw(c);
            for (Tile t : mine) if (mine.size() > LEAST) mark(c, views.get(t), minus);
            for (Tile t : rest) mark(c, views.get(t), plus);
            if (dragging) drawChild(c, views.get(held), getDrawingTime());
        }

        private void mark(Canvas c, TileView v, Drawable d) {
            if (dragging && v == views.get(held)) return;
            float cx = v.getTranslationX() + v.getWidth() / 2f + U.dp(19), cy = v.getTranslationY() + U.dp(6), s = U.dp(6);
            c.drawCircle(cx, cy, U.dp(8), badge);
            d.setBounds(Math.round(cx - s), Math.round(cy - s), Math.round(cx + s), Math.round(cy + s));
            d.draw(c);
        }

        // ---- the finger

        private Tile at(float px, float py) {
            Rect r = new Rect();
            for (Map.Entry<Tile, TileView> e : views.entrySet()) {
                TileView v = e.getValue();
                r.set(Math.round(v.getTranslationX()), Math.round(v.getTranslationY()), Math.round(v.getTranslationX()) + v.getWidth(), Math.round(v.getTranslationY()) + v.getHeight());
                if (r.contains(Math.round(px), Math.round(py))) return e.getKey();
            }
            return null;
        }

        private final Runnable lift = () -> {
            if (held == null) return;
            dragging = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            getParent().requestDisallowInterceptTouchEvent(true);
            TileView v = views.get(held);
            v.animate().cancel();
            v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).setUpdateListener(a -> invalidate());
        };

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

        @Override public boolean onTouchEvent(MotionEvent e) {
            x = e.getX();
            y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = x;
                    downY = y;
                    held = at(x, y);
                    if (held != null) postDelayed(lift, 220);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging) {
                        if (Math.hypot(x - downX, y - downY) > slop) {
                            removeCallbacks(lift);
                            held = null;
                        }
                        return true;
                    }
                    follow();
                    return true;
                case MotionEvent.ACTION_UP:
                    removeCallbacks(lift);
                    if (dragging) drop();
                    else if (held != null) flip(held);
                    held = null;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(lift);
                    if (dragging) drop();
                    held = null;
            }
            return true;
        }

        /** The held tile follows the finger and the others make room. */
        private void follow() {
            TileView v = views.get(held);
            v.setTranslationX(x - v.getWidth() / 2f);
            v.setTranslationY(y - U.dp(TileView.DISC / 2));
            boolean in = y < mineEnd();
            List<Tile> to = in ? mine : rest, from = mine.contains(held) ? mine : rest;
            if (from == mine && !in && mine.size() <= LEAST) {
                to = mine;          // the first swipe shows six
                in = true;
            }
            int column = Math.max(0, Math.min(COLUMNS - 1, (int) ((x - U.dp(SIDE)) / pitch()))), row = Math.max(0, (int) ((y - (in ? mineTop() : restTop())) / U.dp(ROW)));
            int slot = Math.min(row * COLUMNS + column, to.size() - (from == to ? 1 : 0));
            if (from != to || to.indexOf(held) != slot) {
                from.remove(held);
                to.add(Math.max(0, slot), held);
                if (from != to) requestLayout();
                place(true);
            }
            // near the edges the page moves along
            int top = scroll.getScrollY(), seen = scroll.getHeight();
            if (y - top < U.dp(60)) scroll.scrollBy(0, -U.idp(5));
            else if (y - top > seen - U.dp(60)) scroll.scrollBy(0, U.idp(5));
            invalidate();
        }

        private void drop() {
            dragging = false;
            place(true);
            save();
        }

        private void flip(Tile t) {
            if (rest.remove(t)) {
                mine.add(t);
            } else if (mine.size() > LEAST) {
                mine.remove(t);
                rest.add(0, t);
            } else {
                android.widget.Toast.makeText(getContext(), R.string.least, android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            requestLayout();
            place(true);
            save();
        }
    }
}
