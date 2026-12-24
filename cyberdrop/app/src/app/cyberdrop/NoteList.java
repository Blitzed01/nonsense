package app.cyberdrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.media.session.MediaSession;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The notifications: sections with a cyan outline each, a title row where Android 11 has one, and "Manage" / "Clear all" below.
 * Every row glides from where it is to where it belongs; nothing jumps.
 */
final class NoteList extends ViewGroup {
    interface Host extends NoteCard.Host {
        void dismiss(Note n);
        void clearAll(List<Note> notes);
        void manage();
        /** Something the glass below the list depends on has changed. */
        default void moved() {}
        /** The list became longer or shorter. */
        void resized();
        MediaCard media(MediaSession.Token t);
    }

    // measured: sections stand 4 dp apart; a title row is 40 dp and has a 1 dp line below it
    private static final float GAP = 4, TITLE = 39, DIVIDER = 1, FOOT_GAP = 7.7f, FOOT = 48;
    private static final float LIFT = 12;           // a new row comes from so far above its place

    private static final class Row {
        final View view;
        final Object id;
        Note note;
        int section;
        float y, h, y0, h0, y1, h1, alpha = 1, a0 = 1, a1 = 1;
        boolean fresh = true, leaving, away;
        ValueAnimator slide;

        Row(View v, Object id) {
            view = v;
            this.id = id;
        }

        /** Let go too early to be swiped away, and gliding back: the next swipe goes on from there. */
        boolean canBeCaught() { return slide != null && slide.isRunning() && !away && note.dismissable(); }
    }

    private final Host host;
    private final List<Row> rows = new ArrayList<>(), gone = new ArrayList<>();
    private final Map<Object, Row> byId = new HashMap<>();
    private final java.util.Set<String> openKeys = new java.util.HashSet<>(), openGroups = new java.util.HashSet<>();
    private String gutsKey;
    private List<Note> notes = new ArrayList<>();
    private final Paint line = Look.line(Look.CYAN, U.f(QsCard.LINE)), back = Look.fill(Look.PANEL), between = Look.fill(Look.BETWEEN);
    private final Path clip = new Path();
    private final RectF box = new RectF();
    private final Foot foot;
    private float footY, footY0, footY1, total;
    private ValueAnimator move;
    private boolean animateNext, settled, glass;
    private int swipeSlop;
    // the row being swiped away
    private Row swiped;
    private float downX, downY, startX;
    private boolean swiping, moving, lost;
    private VelocityTracker speed;

    NoteList(Context c, Host host) {
        super(c);
        this.host = host;
        swipeSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
        if (android.os.Build.VERSION.SDK_INT >= 35) setContentSensitivity(CONTENT_SENSITIVITY_SENSITIVE);
        addView(foot = new Foot(c));
    }

    /**
     * foot: a small one below the words at the end of the list, which otherwise lie on the darkened app itself.
     * cover, share: a player's glass has the colour of its cover, as far as the player is there; from, to: only this part of the box is meant.
     */
    interface Box { void at(RectF b, float a, boolean foot, int cover, float share, float from, float to); }

    /** The panel draws the boxes as glass; rows draw only what stands on them. */
    void setGlass(boolean on) {
        glass = on;
        between.setColor(on ? Glass.BETWEEN : Look.BETWEEN);
        for (Row r : rows) clear(r.view);
        invalidate();
    }

    private void clear(View v) {
        if (v instanceof NoteCard) ((NoteCard) v).setGlass(glass);
        else if (v instanceof MediaCard) ((MediaCard) v).setGlass(glass);
        else if (v instanceof Title) ((Title) v).setGlass(glass);
    }

    /** Every box as it stands right now, for the glass, from the top down. */
    void boxes(Box to) {
        asking = to;
        sections(answer);
        foot.boxes(to);
        asking = null;
    }

    /** The boxes of sections that have just lost their last row: they go as their titles do, not at once. To be drawn first, the others glide over them. */
    void leaving(Box to) {
        if (gone.isEmpty()) return;
        asking = to;
        float edge = U.f(QsCard.LINE);
        for (int i = 0, j; i < gone.size(); i = j) {
            int section = gone.get(i).section;
            float t = gone.get(i).y, b = t;
            for (j = i; j < gone.size() && gone.get(j).section == section; j++) {
                t = Math.min(t, gone.get(j).y);
                b = Math.max(b, gone.get(j).y + gone.get(j).h);
            }
            boolean stays = false;
            for (int k = 0; k < rows.size(); k++) stays |= rows.get(k).section == section;
            if (stays) continue;
            box.set(0, t - edge, getWidth(), b + edge);
            tell(gone, box, i, j - 1);
        }
        asking = null;
    }

    private Box asking;
    private final Each answer = this::answer;       // made once: this runs in every frame

    private void answer(RectF b, int from, int last) { tell(rows, b, from, last); }

    private void tell(List<Row> of, RectF b, int from, int last) {
        float a = 0;
        for (int i = from; i <= last; i++) a = Math.max(a, of.get(i).alpha);
        if (!(of.get(from).view instanceof MediaCard)) {
            asking.at(b, a, false, 0, 0, b.top, b.bottom);
            return;
        }
        for (int i = from; i <= last; i++) {
            Row r = of.get(i);
            int cover = ((MediaCard) r.view).film();
            asking.at(b, a, false, cover, cover == 0 ? 0 : r.alpha * fadeOf(r), i == from ? b.top : r.y - U.dp(DIVIDER), i == last ? b.bottom : r.y + r.h);
        }
    }

    // ---- content

    void set(List<Note> list, boolean animate) {
        notes = list;
        fill(animate);
    }

    private void fill(boolean animate) {
        List<Row> now = new ArrayList<>();
        int last = -1;
        boolean above = false;
        for (Note n : notes) {
            if (n.section != last) {
                int title = title(n.section, above);
                if (title != 0) now.add(row("title" + n.section, n.section, null, () -> new Title(getContext(), title, n.section == Note.SILENT)));
                last = n.section;
                above = true;
            }
            Row r;
            if (n.media != null && n.section == Note.MEDIA) {
                r = row("media" + n.key + n.media.hashCode(), n.section, n, () -> host.media(n.media));
                ((MediaCard) r.view).bind(n);
            } else {
                r = row(n.key, n.section, n, () -> new NoteCard(getContext(), host));
                NoteCard c = (NoteCard) r.view;
                c.groupOpen = openGroups.contains(n.key);
                c.open = !c.groupOpen && openKeys.contains(n.key);
                c.guts = n.key.equals(gutsKey);
                if (c.note != null && (c.note.isGroup() || n.isGroup())) c.note = null;     // groups change with their children
                c.bind(n);
            }
            now.add(r);
            if (n.isGroup() && openGroups.contains(n.key)) for (Note k : n.children) {
                Row kid = row("in " + k.key, n.section, k, () -> new NoteCard(getContext(), host));
                NoteCard c = (NoteCard) kid.view;
                c.open = openKeys.contains(k.key);
                c.guts = k.key.equals(gutsKey);
                c.bind(k);
                now.add(kid);
            }
        }
        for (Row r : rows) if (!now.contains(r)) {
            r.leaving = true;
            byId.remove(r.id);
            gone.add(r);
            if (swiped != r) continue;
            swiped = null;
            lost = true;
        }
        rows.clear();
        rows.addAll(now);
        foot.set(notes.isEmpty(), clearable());
        animateNext = animate && settled;
        if (!animateNext && move != null) move.cancel();
        requestLayout();
    }

    private Row row(Object id, int section, Note n, java.util.function.Supplier<View> make) {
        Row r = byId.get(id);
        if (r == null) {
            r = new Row(make.get(), id);
            clear(r.view);
            byId.put(id, r);
            addView(r.view, 0);
        }
        r.section = section;
        r.note = n;
        return r;
    }

    private static int title(int section, boolean above) {
        return section == Note.PEOPLE ? R.string.conversations : section == Note.SILENT ? R.string.silent : section == Note.ALERTING && above ? R.string.notifications : 0;
    }

    private boolean clearable() {
        for (Note n : notes) if (n.dismissable()) return true;
        return false;
    }

    boolean isEmpty() { return notes.isEmpty(); }

    void toggle(NoteCard c) {
        java.util.Set<String> set = c.note.isGroup() ? openGroups : openKeys;
        if (!set.remove(c.note.key)) set.add(c.note.key);
        fillCard(c);
    }

    void guts(NoteCard c, boolean on) {
        gutsKey = on ? c.note.key : null;
        fill(true);
        for (Row r : rows) if (r.view instanceof NoteCard) ((NoteCard) r.view).rebuild();
    }

    void closeGuts() {
        if (gutsKey == null) return;
        gutsKey = null;
        fill(true);
        for (Row r : rows) if (r.view instanceof NoteCard) ((NoteCard) r.view).rebuild();
    }

    private void fillCard(NoteCard c) {
        fill(true);
        c.rebuild();
    }

    /** Everything folded again, for the next time the panel opens. */
    void reset() {
        for (Row r : rows) if (r.view instanceof MediaCard) ((MediaCard) r.view).fold();
        if (openKeys.isEmpty() && openGroups.isEmpty() && gutsKey == null) return;
        openKeys.clear();
        openGroups.clear();
        gutsKey = null;
        fill(false);
        for (Row r : rows) if (r.view instanceof NoteCard) ((NoteCard) r.view).rebuild();
    }

    /** A card changes its height by itself. */
    void glide() { animateNext = settled; }

    void tick() {
        for (Row r : rows) {
            if (r.view instanceof NoteCard) ((NoteCard) r.view).tick();
            else if (r.view instanceof MediaCard) ((MediaCard) r.view).tick();
        }
    }

    float total() { return total; }

    /** How much of the list does not fit into this height; while the rows glide, it changes along with them. */
    float beyond(float room) {
        room -= foot.getMeasuredHeight();
        return U.lerp(Math.max(0, footY0 - room), Math.max(0, footY1 - room), part);
    }

    private float part = 1;

    // ---- places

    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws), inner = w - 2 * U.px(QsCard.LINE);
        for (Row r : rows) r.view.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        foot.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(U.idp(notes.isEmpty() ? 64 : FOOT), MeasureSpec.EXACTLY));
        float y = 0;
        int last = -1;
        float edge = U.f(QsCard.LINE);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.section != last) {
                if (last >= 0) y += edge + U.dp(GAP);
                y += edge;
                last = r.section;
            } else {
                y += U.dp(DIVIDER);
            }
            r.y1 = y;
            r.h1 = r.view.getMeasuredHeight();
            r.a1 = 1;
            y += r.h1;
        }
        if (last >= 0) y += edge + U.dp(FOOT_GAP);
        footY1 = y;
        float before = total;
        total = y + foot.getMeasuredHeight();
        setMeasuredDimension(w, Math.max(1, (int) Math.ceil(total)));
        if (before != total) post(host::resized);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int x = U.px(QsCard.LINE);
        for (Row row : rows) row.view.layout(x, 0, x + row.view.getMeasuredWidth(), row.view.getMeasuredHeight());
        foot.layout(0, 0, foot.getMeasuredWidth(), foot.getMeasuredHeight());
        if (!animateNext && move != null && move.isRunning()) return;       // on their way already; a card that only renews itself does not cut that short
        if (move != null) move.cancel();
        if (!animateNext) {
            for (Row row : rows) {
                row.y = row.y1;
                row.h = row.h1;
                row.alpha = 1;
                row.fresh = false;
            }
            footY = footY1;
            part = 1;
            drop();
            settled = true;
            place();
            return;
        }
        animateNext = false;
        for (Row row : rows) {
            if (row.fresh) {        // a new row grows in at its place
                row.y = row.y1 - U.dp(LIFT);
                row.h = row.h1;
                row.alpha = 0;
                row.fresh = false;
            }
            row.y0 = row.y;
            row.h0 = row.h;
            row.a0 = row.alpha;
        }
        for (Row row : gone) {
            row.a0 = row.alpha;
            row.a1 = 0;
        }
        footY0 = footY;
        part = 0;
        move = ValueAnimator.ofFloat(0, 1).setDuration(360);
        move.setInterpolator(Look.STANDARD);
        move.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            for (Row row : rows) {
                row.y = U.lerp(row.y0, row.y1, f);
                row.h = U.lerp(row.h0, row.h1, f);
                row.alpha = U.lerp(row.a0, 1, f);
            }
            for (Row row : gone) row.alpha = U.lerp(row.a0, 0, Math.min(1, f * 1.6f));
            footY = U.lerp(footY0, footY1, f);
            if (f >= 1) drop();
            place();
            part = f;
            host.resized();
        });
        place();
        move.start();
    }

    private void drop() {
        if (gone.isEmpty()) return;
        List<Row> old = new ArrayList<>(gone);
        gone.clear();
        for (Row r : old) removeView(r.view);
    }

    private void place() {
        for (Row r : rows) {
            r.view.setTranslationY(r.y);
            r.view.setAlpha(r.alpha * fadeOf(r));
        }
        for (Row r : gone) {
            r.view.setTranslationY(r.y);
            r.view.setAlpha(r.alpha * fadeOf(r));
        }
        foot.setTranslationY(footY);
        host.moved();
        invalidate();
    }

    private float fadeOf(Row r) {
        float x = Math.abs(r.view.getTranslationX());
        return x == 0 ? 1 : 1 - U.part(x, 0, getWidth() * .9f);
    }

    // ---- drawing: a rounded box per section, its rows inside, the outline on top

    /** Calls back with the box of every section as it stands right now. */
    private interface Each { void box(RectF b, int from, int to); }

    /** Where the place of a row begins. A new one comes from a little above it, and on glass nothing would hide that over what lies there. */
    private float top(Row r) { return glass ? r.y + U.dp(LIFT) * (1 - r.alpha) : r.y; }

    private void sections(Each e) {
        float edge = U.f(QsCard.LINE);
        for (int i = 0; i < rows.size(); ) {
            int j = i;
            while (j + 1 < rows.size() && rows.get(j + 1).section == rows.get(i).section) j++;
            Row a = rows.get(i), b = rows.get(j);
            box.set(0, top(a) - edge, getWidth(), b.y + b.h + edge);
            e.box(box, i, j);
            i = j + 1;
        }
    }

    @Override protected void dispatchDraw(Canvas c) {
        float o = U.f(QsCard.LINE) / 2, rad = U.f(QsCard.RADIUS);
        long time = getDrawingTime();
        sections((b, from, to) -> {
            float a = 0;
            for (int i = from; i <= to; i++) a = Math.max(a, rows.get(i).alpha);
            back.setAlpha(Math.round(255 * a));
            line.setAlpha(Math.round(255 * a));
            b.inset(o, o);
            if (!glass) c.drawRoundRect(b, rad, rad, back);
            else b.inset(o, o);                     // coloured rows leave the outline free, which lies below them now
            float round = glass ? rad - 2 * o : rad;
            clip.rewind();
            clip.addRoundRect(b, round, round, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            // on glass a later box hides nothing: while they glide, what lies below it is left out
            for (int k = to + 1, j; glass && part < 1 && k < rows.size(); k = j) {
                float top = top(rows.get(k)) - 2 * o, end = top;
                for (j = k; j < rows.size() && rows.get(j).section == rows.get(k).section; j++) end = rows.get(j).y + rows.get(j).h + 2 * o;
                if (end > top) c.clipOutRect(0, top, getWidth(), end);
            }
            for (int i = from; i <= to; i++) {
                Row r = rows.get(i);
                float top = top(r), above = top - U.dp(DIVIDER), end = r.y + r.h;
                // on glass the rows have no back, so a later one hides nothing: while they glide, what comes in ends where that one still is
                for (int k = i + 1; glass && part < 1 && k <= to; k++) end = Math.min(end, top(rows.get(k)) - U.dp(DIVIDER));
                if (i > from && above < end) c.drawRect(0, above, getWidth(), top, between);
                c.save();
                c.clipRect(0, top, getWidth(), Math.max(top, end));
                drawChild(c, r.view, time);
                c.restore();
            }
            c.restore();
            if (!glass) c.drawRoundRect(b, rad, rad, line);
        });
        for (Row r : gone) {
            float top = r.y, end = r.y + r.h;
            // and one that goes is to be seen only where the others have not yet moved to
            for (int k = 0; glass && k < rows.size(); k++) {
                Row q = rows.get(k);
                if (q.a0 < 1) continue;         // comes just now, perhaps in its place
                if (q.y0 < r.y) top = Math.max(top, q.y + q.h);
                else end = Math.min(end, q.y - U.dp(DIVIDER));
            }
            c.save();
            c.clipRect(0, top, getWidth(), Math.max(top, end));
            drawChild(c, r.view, time);
            c.restore();
        }
        drawChild(c, foot, time);
    }

    // ---- swiping a notification away

    private Row at(float y) {
        for (Row r : rows) if (y >= r.y && y < r.y + r.h) return r;
        return null;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        // rows are clipped while they grow, so only what can be seen may be touched
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            Row r = at(e.getY());
            moving = r != null && r.view.getTranslationX() != 0;            // a finger on it means another swipe, never "open"
            swiped = r == null || r.note == null || moving && !r.canBeCaught() ? null : r;
            downX = e.getX();
            downY = e.getY();
            swiping = lost = false;
        } else if (!swiping && e.getActionMasked() == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == 0) {
            swiped = null;          // the finger that came for this card has lifted; the one that stays swipes nothing
        }
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return moving;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !swiping && !onTrack()) {
            float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
            // clearly sideways, or so far that the panel, which is asked first, would have it if it went more up or down
            if (dx > swipeSlop && (dx > dy * 1.2f || dx > swipeSlop * 2)) {
                if (swiped == null) return lost;            // the phone took it away under the finger: nothing left to swipe, but no tap on it either
                begin(e);
            }
        }
        return swiping;
    }

    /** The finger came down on the track of a player. */
    boolean onTrack() { return swiped != null && swiped.view instanceof MediaCard && ((MediaCard) swiped.view).onTrack(); }

    private void begin(MotionEvent e) {
        swiping = true;
        downX += Math.signum(e.getX() - downX) * swipeSlop;
        if (swiped.slide != null) swiped.slide.cancel();
        startX = swiped.view.getTranslationX();
        getParent().requestDisallowInterceptTouchEvent(true);
        speed = VelocityTracker.obtain();
        speed.addMovement(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return swiped != null;
        if (!swiping) {
            onInterceptTouchEvent(e);
            return true;
        }
        Row r = swiped;
        if (r == null) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) finish();
            return true;
        }
        speed.addMovement(e);
        float dx = e.getX() - downX, w = getWidth();
        boolean can = r.note.dismissable();
        r.view.setTranslationX(startX + (can ? dx : (float) Math.tanh(dx / w * 2) * w * .16f));
        place();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getActionIndex() == 0) downX += e.getX(1) - e.getX(0);        // the other finger goes on
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                speed.computeCurrentVelocity(1000);
                float v = speed.getXVelocity(), x = r.view.getTranslationX();
                boolean fast = Math.abs(v) > U.dp(500) && Math.signum(v) == Math.signum(dx) && Math.abs(dx) > U.dp(16);
                boolean away = can && e.getActionMasked() == MotionEvent.ACTION_UP && (fast || Math.abs(x) > w * .5f);
                slide(r, x, away ? Math.signum(fast ? v : x) * w * 1.05f : 0, away);
                finish();
        }
        return true;
    }

    private void finish() {
        swiping = false;
        swiped = null;
        if (speed != null) speed.recycle();
        speed = null;
    }

    /** What the phone kept, for example the lasting ones of a group, slides in again. */
    private final Runnable comeBack = this::comeBack;

    private void comeBack() {
        for (Row r : rows) if (r != swiped && r.view.getTranslationX() != 0 && (r.slide == null || !r.slide.isRunning())) slide(r, r.view.getTranslationX(), 0, false);
    }

    private void waitForPhone(int ms) {
        removeCallbacks(comeBack);
        postDelayed(comeBack, ms);
    }

    private void slide(Row r, float from, float to, boolean away) {
        r.away = away;
        ValueAnimator a = r.slide = ValueAnimator.ofFloat(from, to).setDuration(away ? 200 : 260);
        a.setInterpolator(away ? null : Look.STANDARD);
        a.addUpdateListener(x -> {
            r.view.setTranslationX((float) x.getAnimatedValue());
            place();
            if (x.getAnimatedFraction() < 1 || !away || r.leaving) return;
            host.dismiss(r.note);
            waitForPhone(900);
        });
        a.start();
    }

    /** Clear all: the rows leave one after the other, then the phone is told. */
    private void clearAll() {
        List<Note> out = new ArrayList<>();
        for (Note n : notes) if (n.dismissable()) out.add(n);
        clear(out);
    }

    private void clear(List<Note> out) {
        int i = 0;
        for (Row r : rows) {
            if (r.note == null || !r.note.clears() || r.y > getHeight()) continue;
            boolean mine = false;
            for (Note n : out) mine |= n == r.note || n.children.contains(r.note);
            if (mine) r.view.animate().translationX(getWidth() * 1.05f).setStartDelay(Math.min(i++, 8) * 40L).setDuration(220).setInterpolator(Look.STANDARD);
        }
        int wait = i == 0 ? 0 : Math.min(i, 9) * 40 + 200;
        postDelayed(() -> host.clearAll(out), wait);
        waitForPhone(wait + 900);
    }

    // ---- small parts

    /** "Notifications", "Conversations", "Other notifications". */
    private final class Title extends View {
        private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final String text;
        private final boolean cross;
        private final Paint x = Look.line(Look.NOTE_TEXT, U.dp(1.4f));

        Title(Context c, int name, boolean cross) {
            super(c);
            text = c.getString(name);
            this.cross = cross;
            p.setTypeface(Look.regular(c));
            p.setTextSize(U.dp(12));
            p.setColor(Look.NOTE_TITLE);
            setContentDescription(text);
        }

        void setGlass(boolean on) {
            p.setColor(on ? Look.GLASS_TITLE : Look.NOTE_TITLE);
            x.setColor(on ? Look.GLASS_TEXT : Look.NOTE_TEXT);
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), U.idp(TITLE)); }

        @Override protected void onDraw(Canvas c) {
            float cy = getHeight() / 2f + U.f(1.5f), pad = U.dp(NoteCard.PAD);
            c.drawText(text, pad + U.dp(1), cy - (p.ascent() + p.descent()) / 2, p);
            if (cross && any()) {
                float s = U.dp(4.5f), cx = getWidth() - pad - U.dp(7);
                c.drawLine(cx - s, cy - s, cx + s, cy + s, x);
                c.drawLine(cx - s, cy + s, cx + s, cy - s, x);
            }
        }

        private boolean any() {
            for (Note n : notes) if (n.section == Note.SILENT && n.dismissable()) return true;
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!cross || !any() || e.getX() < getWidth() - U.dp(48)) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            List<Note> out = new ArrayList<>();
            for (Note n : notes) if (n.section == Note.SILENT && n.dismissable()) out.add(n);
            clear(out);
            return true;
        }
    }

    /** "Manage" on the left, "Clear all" on the right; or the line that says there is nothing. */
    private final class Foot extends ViewGroup {
        private final NoteCard.ActionView manage, clear;
        private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final String nothing;
        private final float wide;
        private boolean empty;

        Foot(Context c) {
            super(c);
            setWillNotDraw(false);
            addView(manage = new NoteCard.ActionView(c, c.getString(R.string.manage), Look.CYAN));
            addView(clear = new NoteCard.ActionView(c, c.getString(R.string.clear_all), Look.CYAN));
            manage.setOnClickListener(v -> host.manage());
            clear.setOnClickListener(v -> clearAll());
            p.setTypeface(Look.regular(c));
            p.setTextSize(U.dp(14));
            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            nothing = c.getString(R.string.no_notifications);
            wide = p.measureText(nothing);
        }

        /** On glass: a pane below each word, as large as the light under a finger. */
        void boxes(Box to) {
            if (empty) {
                pane(to, (getWidth() - wide) / 2 - U.dp(16), (getWidth() + wide) / 2 + U.dp(16), getHeight() / 2f - U.dp(18), getHeight() / 2f + U.dp(18));
                return;
            }
            pane(to, manage.getLeft(), manage.getRight(), U.dp(6), getHeight() - U.dp(6));
            if (clear.getVisibility() == VISIBLE) pane(to, clear.getLeft(), clear.getRight(), U.dp(6), getHeight() - U.dp(6));
        }

        private void pane(Box to, float l, float r, float t, float b) {
            box.set(l, footY + t, r, footY + b);
            to.at(box, 1, true, 0, 0, box.top, box.bottom);
        }

        void set(boolean empty, boolean canClear) {
            this.empty = empty;
            manage.setVisibility(empty ? GONE : VISIBLE);
            clear.setVisibility(empty || !canClear ? GONE : VISIBLE);
            requestLayout();
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            int half = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) / 2, MeasureSpec.AT_MOST);
            manage.measure(half, h);
            clear.measure(half, h);
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int x = U.px(QsCard.LINE) + U.idp(4);
            manage.layout(x, 0, x + manage.getMeasuredWidth(), b - t);
            clear.layout(r - l - x - clear.getMeasuredWidth(), 0, r - l - x, b - t);
        }

        @Override protected void onDraw(Canvas c) {
            if (empty) c.drawText(nothing, getWidth() / 2f, getHeight() / 2f - (p.ascent() + p.descent()) / 2, p);
        }
    }
}
