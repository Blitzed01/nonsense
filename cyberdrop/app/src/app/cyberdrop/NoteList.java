package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.session.MediaSession;
import android.text.TextPaint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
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
        float y, h, y0, h0, y1, h1, alpha = 1, a0 = 1;
        boolean fresh = true, leaving, away;
        /** It has gone and was the first or the last of its box, whose edge therefore must not jump. */
        boolean first, last;
        /** Opens where the others make room for it, instead of coming down from a little above; ms by which it sets off later than the first; where that takes it, as long as it is on its way. */
        boolean opens;
        float late, toY, toH;
        /** The "Clear all" that takes it away, null: none. */
        Object cleared;
        /** It leans along with a neighbour that is being pulled, so far now; and that at the last change of who pulls. */
        float lean, lean0;
        /** Pulled loose, until it is back at its place. */
        boolean free;
        /** Going away or back in a time of its own; or back like something that hangs on a spring. */
        Play slide;
        Spring back;

        Row(View v, Object id) {
            view = v;
            this.id = id;
        }

        /** Let go too early to be swiped away, and gliding back: the next swipe goes on from there. */
        boolean canBeCaught() { return slides() && !away && note.dismissable(); }

        boolean slides() { return slide != null && slide.running() || back != null && back.running(); }

        void hold() {
            if (slide != null) slide.stop();
            if (back != null) back.stop();
            cleared = null;
        }
    }

    private final Host host;
    private final List<Row> rows = new ArrayList<>(), gone = new ArrayList<>();
    private final Map<Object, Row> byId = new HashMap<>();
    private final java.util.Set<String> openKeys = new java.util.HashSet<>(), openGroups = new java.util.HashSet<>();
    private String gutsKey;
    private List<Note> notes = new ArrayList<>();
    private final Paint line = Look.line(0, 1), back = Look.fill(0), between = Look.fill(0);
    private Skin skin;
    private final Path clip = new Path();
    private final RectF box = new RectF();
    private final Foot foot;
    private float footY, footY0, footY1, footLate, total;
    private final Play move = new Play(this::move);
    private float moveTime;
    /** wave: the next move is because messages have come or gone, then the rows set off one after the other. */
    private boolean animateNext, settled, glass, wave;
    private int swipeSlop;
    // the row being swiped away
    private Row swiped;
    private float downX, downY, startX;
    private boolean swiping, moving, lost;
    // the magnet: how strong it is, where the finger alone would have pulled the row to, whether that has come loose, and what is left of the way from where it was to where it belongs now
    private float magnet, way, rest;
    private boolean loose, leans;
    private final Spring holding = new Spring(800, .3f, v -> { rest = v; pull(); });
    private float leaning;
    private final Spring settling = new Spring(550, .004f, v -> { leaning = v; leaned(); });
    private VelocityTracker speed;

    NoteList(Context c, Host host) {
        super(c);
        this.host = host;
        swipeSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
        if (android.os.Build.VERSION.SDK_INT >= 35) setContentSensitivity(CONTENT_SENSITIVITY_SENSITIVE);
        addView(foot = new Foot(c));
        skin(Looks.now(), false);
    }

    /**
     * foot: a small one below the words at the end of the list, which otherwise lie on the darkened app itself.
     * cover, share: a player's glass has the colour of its cover, as far as the player is there; from, to: only this part of the box is meant.
     */
    interface Box { void at(RectF b, float a, boolean foot, int cover, float share, float from, float to); }

    /** on: the panel draws the boxes as glass; rows draw only what stands on them. */
    void skin(Skin s, boolean on) {
        skin = s;
        glass = on;
        between.setColor(s.between);
        line.setColor(s.line);
        line.setStrokeWidth(U.f(s.width));
        back.setColor(s.body);
        setClipChildren(s.width >= QsCard.LINE && !s.flows);       // every row is clipped where it is drawn; what a message shows while it is being closed is higher than its view already
        for (int i = 0; i < rows.size(); i++) dress(rows.get(i).view);
        for (int i = 0; i < gone.size(); i++) dress(gone.get(i).view);
        foot.skin();
        invalidate();
    }

    private void dress(View v) {
        if (v instanceof NoteCard) {
            ((NoteCard) v).beyond(beyond());
            ((NoteCard) v).skin(skin, glass);
        } else if (v instanceof MediaCard) ((MediaCard) v).skin(skin, glass);
        else if (v instanceof Title) ((Title) v).skin();
    }

    /** What is kept free for the outline beside and above the rows, in a look whose outline does not fill it. */
    private float beyond() { return skin.width < QsCard.LINE ? U.px(QsCard.LINE) : 0; }

    /** The look stays now: layouts of other apps are made readable on it. */
    void kept() { for (int i = 0; i < rows.size(); i++) if (rows.get(i).view instanceof NoteCard) ((NoteCard) rows.get(i).view).kept(); }

    /** x, y: where this list lies on the screen. */
    void behind(Glass g, float x, float y) {
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.view instanceof NoteCard) ((NoteCard) r.view).behind(g, x, y + r.y, r.h);
            else if (r.view instanceof MediaCard) ((MediaCard) r.view).behind(g, x, y + r.y, r.h);
        }
        foot.behind(g, x, y + footY);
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
            asking.at(b, a, false, cover, cover == 0 ? 0 : r.alpha * fadeOf(r) * ((MediaCard) r.view).filmed(), i == from ? b.top : r.y - U.dp(DIVIDER), i == last ? b.bottom : r.y + r.h);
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
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (now.contains(r)) continue;
            r.leaving = r.first = r.last = true;
            for (int k = 0; k < rows.size(); k++) if (rows.get(k).section == r.section && now.contains(rows.get(k))) {
                r.first &= k > i;
                r.last &= k < i;
            }
            byId.remove(r.id);
            gone.add(r);
            wave = true;
            if (swiped != r) continue;
            swiped = null;
            lost = true;
        }
        rows.clear();
        rows.addAll(now);
        for (Row r : rows) wave |= r.fresh;
        animateNext = animate && settled;
        foot.set(notes.isEmpty(), clearable(), animateNext);
        if (!animateNext) move.stop();
        wave &= animateNext;
        if (leans) lean();                          // the neighbours of the row under the finger may be others now
        requestLayout();
    }

    private Row row(Object id, int section, Note n, java.util.function.Supplier<View> make) {
        Row r = byId.get(id);
        if (r == null) {
            r = new Row(make.get(), id);
            dress(r.view);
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
        turn();
    }

    void closeGuts() {
        if (gutsKey == null) return;
        gutsKey = null;
        turn();
    }

    private void turn() {
        fill(true);
        wave = false;
        for (Row r : rows) if (r.view instanceof NoteCard) {
            ((NoteCard) r.view).turns(settled);
            ((NoteCard) r.view).rebuild();
        }
    }

    private void fillCard(NoteCard c) {
        fill(true);
        wave = false;
        c.turns(settled);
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
        for (Row r : rows) if (r.view instanceof NoteCard) {
            ((NoteCard) r.view).turns(false);
            ((NoteCard) r.view).rebuild();
        }
    }

    /** The glass has to be drawn anew, for a card has another colour now. */
    void shows() { host.moved(); }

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

    /** Its rows are on their way to other places. */
    boolean glides() { return part < 1; }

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
        if (move.running() && (!animateNext || !wave && soft() && same())) {        // on their way already; a card that only renews itself does not cut that short
            animateNext = false;
            return;
        }
        wave &= !(move.running() && went > 2 * STEP);           // to a second beginning no row waits in the middle of its way
        move.stop();
        if (!animateNext) {
            for (Row row : rows) {
                row.y = row.y1;
                row.h = row.h1;
                row.alpha = 1;
                row.fresh = row.opens = false;
                if (row.view instanceof NoteCard) ((NoteCard) row.view).tall(0);
            }
            footY = footY1;
            part = 1;
            drop();
            settled = true;
            place();
            return;
        }
        animateNext = false;
        moveTime = Play.time(getContext(), skin, 360);
        boolean soft = soft();
        Row before = null;
        for (Row row : rows) {
            row.late = 0;
            if (row.fresh && soft) {
                boolean first = before == null || before.section != row.section;
                row.y = before == null ? row.y1 : before.y + before.h + (first ? 2 * U.f(QsCard.LINE) + U.dp(GAP) : U.dp(DIVIDER));
                row.h = row.alpha = 0;
                row.fresh = false;
                row.opens = true;
            } else if (row.fresh) { // a new row grows in at its place
                row.y = row.y1 - U.dp(LIFT);
                row.h = row.h1;
                row.alpha = 0;
                row.fresh = false;
            }
            row.y0 = row.y;
            row.h0 = row.h;
            row.a0 = row.alpha;
            row.toY = row.y1;
            row.toH = row.h1;
            before = row;
        }
        for (Row row : gone) row.a0 = row.alpha;
        footY0 = footY;
        footLate = part = most = 0;
        if (wave && soft) wave();
        wave = false;
        move.go();
    }

    /** Never in the plain look, and not where nothing is to move. To be asked when something begins. */
    private boolean soft() { return skin.flows && !Feel.calm(getContext()); }

    /** Everything still belongs to where it is on its way to, as when an app tells its progress. */
    private boolean same() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).y1 != rows.get(i).toY || rows.get(i).h1 != rows.get(i).toH) return false;
        return true;
    }

    private boolean move(float ms) {
        went = ms;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            float f = along(ms - r.late);
            r.y = U.lerp(r.y0, r.y1, f);
            r.h = U.lerp(r.h0, r.h1, f);
            r.alpha = U.lerp(r.a0, 1, f);
            if (r.view instanceof NoteCard) ((NoteCard) r.view).tall(r.h);
        }
        boolean anew = skin.flows && animateNext;          // the layout is about to begin the next movement: what has only just gone fades with that one, not at once with the rest of this one
        for (int i = 0; !anew && i < gone.size(); i++) gone.get(i).alpha = U.lerp(gone.get(i).a0, 0, Math.min(1, along(ms) * 1.6f));
        float f = along(ms - footLate);
        footY = U.lerp(footY0, footY1, f);
        boolean there = ms >= moveTime + most;
        if (there) {
            if (!anew) drop();
            for (int i = 0; i < rows.size(); i++) rows.get(i).opens = false;
        }
        place();
        part = there ? 1 : Math.min(f, .9999f);
        host.resized();
        return !there;
    }

    private float along(float ms) { return ms >= moveTime ? 1 : ms <= 0 ? 0 : Look.STANDARD.getInterpolation(ms / moveTime); }

    private static final int STEP = 32, STEPS = 2;
    private float most, went;

    /**
     * A gap closes from above: the row next to it goes first, the others follow. Room for a new message is made from below: the furthest row goes first. So
     * none ever runs into the next one, and what has to wait for a neighbour waits.
     */
    private void wave() {
        float step = Play.time(getContext(), skin, STEP), above = Float.NEGATIVE_INFINITY;
        int n = rows.size(), since = -1;            // so many rows between this one and the gap above it; -1: there is none
        for (int i = 0; i < n; i++) {
            Row r = rows.get(i);
            if (since >= 0) since++;
            for (int k = 0; k < gone.size(); k++) if (gone.get(k).y > above && gone.get(k).y <= r.y0) since = 0;
            above = Math.max(above, r.y0);
            if (r.y1 < r.y0) r.late = step * Math.max(0, Math.min(since, STEPS));
        }
        if (footY1 < footY0 && since >= 0) footLate = step * Math.min(since + 1, STEPS);
        for (int i = n - 1; i >= 0; i--) {          // from the new one to the next one below it that is not new
            Row r = rows.get(i);
            if (!r.opens) continue;
            r.late = STEPS * step;
            for (int k = i + 1; k < n && k <= i + STEPS && !rows.get(k).opens; k++) if (rows.get(k).y1 > rows.get(k).y0) rows.get(k).late = Math.max(rows.get(k).late, (STEPS + 1 - k + i) * step);
        }
        for (int i = 1; i < n; i++) {
            Row a = rows.get(i - 1), b = rows.get(i);
            if (b.y1 < b.y0 && a.y1 + a.h1 < a.y0 + a.h0) b.late = Math.max(b.late, a.late);
        }
        if (n > 0 && footY1 < footY0) footLate = Math.max(footLate, rows.get(n - 1).late);
        for (int i = n - 1; i > 0; i--) {
            Row a = rows.get(i - 1), b = rows.get(i);
            if (b.y1 > b.y0 && a.y1 + a.h1 > a.y0 + a.h0) a.late = Math.max(a.late, b.late);
        }
        most = footLate;
        for (int i = 0; i < n; i++) most = Math.max(most, rows.get(i).late);
    }

    private void drop() {
        if (gone.isEmpty()) return;
        List<Row> old = new ArrayList<>(gone);
        gone.clear();
        for (Row r : old) removeView(r.view);
    }

    private void place() {
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            r.view.setTranslationY(r.y);
            r.view.setAlpha(r.alpha * fadeOf(r));
            if (r.free && !(loose && r == swiped) && Math.abs(r.view.getTranslationX()) < U.f(STUCK)) r.free = false;
        }
        for (int i = 0; i < gone.size(); i++) {
            Row r = gone.get(i);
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

    /** Where the place of a row begins. A new one that does not open comes from a little above it, and on glass nothing would hide that over what lies there. */
    private float top(Row r) { return skin.flows && !r.opens ? r.y + U.dp(LIFT) * (1 - r.alpha) : r.y; }

    private void sections(Each e) {
        float edge = U.f(QsCard.LINE);
        for (int i = 0; i < rows.size(); ) {
            int j = i;
            while (j + 1 < rows.size() && rows.get(j + 1).section == rows.get(i).section) j++;
            Row a = rows.get(i), b = rows.get(j);
            float top = top(a), end = b.y + b.h, room = j + 1 < rows.size() ? top(rows.get(j + 1)) - 2 * edge - U.dp(GAP) : footY - edge - U.dp(FOOT_GAP);
            // where its first or last row has gone the edge stays until the others have come that far
            for (int k = 0; skin.flows && k < gone.size(); k++) {
                Row g = gone.get(k);
                if (g.section != a.section) continue;
                if (g.first && a.note != null && a.y1 <= g.y) top = Math.min(top, g.y);
                if (g.last) end = Math.max(end, Math.min(room, g.y + g.h));
            }
            box.set(0, top - edge, getWidth(), end + edge);
            e.box(box, i, j);
            i = j + 1;
        }
    }

    private Canvas paper;
    private final Each section = this::section;

    private void section(RectF b, int from, int to) {
        Canvas c = paper;
        float o = U.f(skin.width) / 2, rad = U.f(skin.round), more = beyond(), edge = U.f(QsCard.LINE);
        long time = getDrawingTime();
        float a = 0;
        for (int i = from; i <= to; i++) a = Math.max(a, rows.get(i).alpha);
        back.setAlpha(Math.round(255 * a));
        line.setAlpha(Math.round(255 * a));
        b.inset(o, o);
        if (!glass) c.drawRoundRect(b, rad, rad, back);
        else b.inset(o, o);                     // coloured rows leave the outline free, which lies below them now
        float round = glass ? Math.max(0, rad - 2 * o) : rad;
        clip.rewind();
        clip.addRoundRect(b, round, round, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        // on glass a later box hides nothing, and where the phone makes none the look moves in the same way: while they glide, what lies below it is left out
        for (int k = to + 1, j; skin.flows && part < 1 && k < rows.size(); k = j) {
            float top = top(rows.get(k)) - edge, end = top;
            for (j = k; j < rows.size() && rows.get(j).section == rows.get(k).section; j++) end = rows.get(j).y + rows.get(j).h + edge;
            if (end > top) c.clipOutRect(0, top, getWidth(), end);
        }
        for (int i = from; i <= to; i++) {
            Row r = rows.get(i);
            float top = top(r), above = top - U.dp(DIVIDER), end = r.y + r.h, low = top;
            // on glass the rows have no back, so a later one hides nothing: while they glide, this one is left out where that one is. It may still be above this one
            for (int k = i + 1; skin.flows && part < 1 && k <= to; k++) {
                Row q = rows.get(k);
                if (top(q) > top) end = Math.min(end, top(q) - U.dp(DIVIDER));
                else low = Math.max(low, q.y + q.h + U.dp(DIVIDER));
            }
            if (i > from && above < end) c.drawRect(0, above, getWidth(), top, between);
            c.save();
            // what the last one fills beyond its end is given up only as fast as a new one below it comes
            float below = i == to ? more : rows.get(i + 1).opens ? more * (1 - rows.get(i + 1).alpha) : 0;
            c.clipRect(0, i == from && low == top ? top - more : low, getWidth(), Math.max(low, end + below));
            if (r.free) loose(c, r);
            else if (r.lean != 0) c.translate(r.lean, 0);
            drawChild(c, r.view, time);
            if (r.free) rim(c, r);
            c.restore();
        }
        c.restore();
        if (!glass && o > 0) c.drawRoundRect(b, rad, rad, line);
    }

    @Override protected void dispatchDraw(Canvas c) {
        long time = getDrawingTime();
        paper = c;
        sections(section);
        paper = null;
        for (int i = 0; i < gone.size(); i++) {
            Row r = gone.get(i);
            float top = r.y, end = skin.flows ? Math.min(r.y + r.h, footY) : r.y + r.h;
            // and one that goes is to be seen only where the others, or the words at the end, have not yet moved to
            for (int k = 0; skin.flows && k < rows.size(); k++) {
                Row q = rows.get(k);
                if (q.a0 < 1 && !q.opens) continue;         // comes just now, perhaps in its place
                if (q.y0 < r.y || q.opens && q.y0 <= r.y) top = Math.max(top, q.y + q.h);
                else end = Math.min(end, q.y - U.dp(DIVIDER));
            }
            for (int k = i + 1; skin.flows && k < gone.size(); k++) {            // or where one is that began to go after it had moved here
                Row q = gone.get(k);
                if (q.y <= r.y) top = Math.max(top, q.y + q.h);
                else end = Math.min(end, q.y - U.dp(DIVIDER));
            }
            c.save();
            c.clipRect(0, top, getWidth(), Math.max(top, end));
            if (r.lean != 0) c.translate(r.lean, 0);
            drawChild(c, r.view, time);
            c.restore();
        }
        drawChild(c, foot, time);
    }

    private final Path corners = new Path();
    private final RectF pane = new RectF();
    private final Paint rim = Look.line(0, 1);

    /** How much a row that has come loose is a piece of its own, 0..1. */
    private float own(Row r) { return Math.min(1, magnet) * U.part(Math.abs(r.view.getTranslationX()), U.f(STUCK), U.f(LOOSE)); }

    /** Its corners are round then: to be seen where its app has given it a colour. */
    private void loose(Canvas c, Row r) {
        float x = r.view.getLeft() + r.view.getTranslationX(), k = own(r);
        pane.set(x, r.y, x + r.view.getWidth(), r.y + r.h);
        if (k <= 0 || !(r.view instanceof NoteCard) || !((NoteCard) r.view).paints()) return;
        corners.rewind();
        corners.addRoundRect(pane, k * U.dp(CORNER), k * U.dp(CORNER), Path.Direction.CW);
        c.clipPath(corners);
    }

    /** And the outline's light lies thinly around it. */
    private void rim(Canvas c, Row r) {
        float k = own(r), o = U.f(skin.width) * .25f;
        if (k <= 0 || o <= 0) return;
        rim.setStrokeWidth(2 * o);
        rim.setColor(Look.alpha(skin.line, .6f * k * r.view.getAlpha()));
        pane.inset(o, o);
        c.drawRoundRect(pane, k * U.dp(CORNER), k * U.dp(CORNER), rim);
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
        swiped.hold();
        startX = way = swiped.view.getTranslationX();
        magnet = Feel.calm(getContext()) ? 0 : skin.share(Skin.PRESS);
        holding.like(skin.pace, 1);
        settling.like(skin.pace, 1);
        rest = 0;
        loose = magnet > 0 && Math.abs(startX) > U.f(STICKS);          // caught on its way back
        swiped.free |= loose;
        rest = startX - pulled();
        if (rest != 0) holding.go(rest, 0, 0, null);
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
        way = startX + (can ? dx : (float) Math.tanh(dx / w * 2) * w * .16f);
        if (magnet > 0) magnet(can);
        r.view.setTranslationX(pulled());
        if (leans) leaned(); else place();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getActionIndex() == 0) downX += e.getX(1) - e.getX(0);        // the other finger goes on
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                speed.computeCurrentVelocity(1000);
                float v = speed.getXVelocity(), x = way;            // what counts is the finger, not how far the row has come after it
                boolean fast = Math.abs(v) > U.dp(500) && Math.signum(v) == Math.signum(dx) && Math.abs(dx) > U.dp(16);
                boolean away = can && e.getActionMasked() == MotionEvent.ACTION_UP && (fast || Math.abs(x) > w * .5f);
                slide(r, r.view.getTranslationX(), away ? Math.signum(fast ? v : x) * w * 1.05f : 0, away, v);
                finish();
        }
        return true;
    }

    private void finish() {
        swiping = false;
        swiped = null;
        if (speed != null) speed.recycle();
        speed = null;
        holding.stop();
        loose = false;
        if (leans) lean();
    }

    // The row under the finger sticks at first: it comes only part of the way, and its neighbours lean along. Then it comes loose and is where the finger is, as ever.
    // Only what is drawn: what happens when the finger lifts goes by the finger's own way.
    private static final float LOOSE = 115, STICKS = 82, STUCK = 40;          // the finger's way in pixels of the 8T, and up to where a row that comes back has no edge of its own any more
    private static final float NEXT = .12f, SECOND = .04f, CORNER = 12;

    private void magnet(boolean can) {
        float far = Math.abs(way);
        if (can && far > U.f(LOOSE) != loose && (!loose || far < U.f(STICKS))) {
            float was = pulled();
            loose = !loose;
            swiped.free |= loose;
            rest = 0;
            holding.go(was - pulled(), 0, 0, null);
            rest = was - pulled();
            lean();
            Feel.tick(this, loose ? HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE : HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE, Feel.MORE);
        } else if (!leans && !loose) {
            lean();
        }
    }

    /** Where the row under the finger is drawn. */
    private float pulled() { return (loose || magnet <= 0 || !swiped.note.dismissable() ? way : way / (1 + magnet)) + rest; }

    private void pull() {
        if (swiped == null || !swiping) return;
        swiped.view.setTranslationX(pulled());
        place();
    }

    /** Somebody else pulls now, or nobody: from where they are the rows glide to where they belong. */
    private void lean() {
        leans = true;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            r.lean0 = 0;
            r.lean0 = r.lean - leansTo(i);
        }
        leaning = 1;
        settling.go(1, 0, 0, () -> {
            if (swiped == null || loose || !swiping) leans = false;
        });
    }

    private void leaned() {
        for (int i = 0; i < rows.size(); i++) rows.get(i).lean = leansTo(i) + rows.get(i).lean0 * leaning;
        place();
    }

    private float leansTo(int i) {
        if (!swiping || loose || swiped == null || rows.get(i).note == null || rows.get(i).section != swiped.section) return 0;
        int far = Math.abs(i - rows.indexOf(swiped));
        return far == 1 ? NEXT * magnet * way : far == 2 ? SECOND * magnet * way : 0;
    }

    /** What the phone kept, for example the lasting ones of a group, slides in again. */
    private final Runnable comeBack = this::comeBack;

    private void comeBack() {
        for (Row r : rows) if (!(swiping && r == swiped) && r.view.getTranslationX() != 0 && !r.slides()) slide(r, r.view.getTranslationX(), 0, false, 0);
    }

    private void waitForPhone(int ms) {
        removeCallbacks(comeBack);
        postDelayed(comeBack, ms);
    }

    /** v: speed of the finger. */
    private void slide(Row r, float from, float to, boolean away, float v) {
        r.hold();
        r.away = away;
        boolean lively = skin.get(Skin.PRESS) > 0 && !Feel.calm(getContext());
        if (lively && !away) {
            if (r.back == null) r.back = new Spring(550, .3f, x -> { r.view.setTranslationX(x); place(); });
            r.back.like(skin.pace, skin.damping);
            r.back.go(from, to, v, null);
            return;
        }
        // away as fast as the finger was, so that it does not seem to stop when that lifts
        float time = Play.time(getContext(), skin, !away ? 260 : !lively || v * to <= 0 || Math.abs(v) < U.dp(500) ? 200 : Math.round(U.clamp(1000 * (to - from) / v, 120, 400)));
        r.slide = new Play(ms -> {
            float f = ms >= time ? 1 : ms / time;
            r.view.setTranslationX(U.lerp(from, to, away ? f : Look.STANDARD.getInterpolation(f)));
            place();
            if (f < 1) return true;
            if (away && !r.leaving) {
                host.dismiss(r.note);
                waitForPhone(900);
            }
            return false;
        });
        r.slide.go();
    }

    /** Clear all: the rows leave one after the other, then the phone is told. */
    private void clearAll() {
        List<Note> out = new ArrayList<>();
        for (Note n : notes) if (n.dismissable()) out.add(n);
        clear(out);
    }

    /** When each of them sets off, from the lowest one upwards; all further ones go with the last. */
    private static final int[] LEAVE = {0, 90, 170, 240, 300, 350, 390, 420, 440};
    private static final int LEAVING = 240, TOLD = 200, LATEST = 640;
    private static final Interpolator OFF = new PathInterpolator(.4f, 0, 1, 1);

    private void clear(List<Note> out) {
        List<Row> going = new ArrayList<>();
        boolean soft = skin.flows && !Feel.calm(getContext());
        float top = -getTranslationY(), bottom = top + (getParent() instanceof View ? ((View) getParent()).getHeight() : getHeight());
        int i = 0;
        for (Row r : rows) {
            if (r.note == null || !r.note.clears() || (soft ? r.y > bottom || r.y + r.h < top : r.y > getHeight())) continue;
            boolean mine = false;
            for (Note n : out) mine |= n == r.note || n.children.contains(r.note);
            if (!mine) continue;
            i++;
            if (!soft) going.add(r);
            else if (r.view.getTranslationX() == 0) going.add(0, r);        // one that is on its way out already must not turn back for a second tap
        }
        int wait = i == 0 ? 0 : skin.ms(Math.min(i, 9) * 40 + 200);
        if (soft && i > 0) {
            float all = LEAVE[Math.min(i, LEAVE.length) - 1] + TOLD, k = Math.min(Play.time(getContext(), skin, 1000) / 1000, LATEST / all);
            wait = Math.round(all * k);
            if (!going.isEmpty()) leave(going, k);
        } else {
            float k = Math.min(1, LATEST / (float) Math.max(1, wait));          // however slow the owner wants it
            wait = Math.round(wait * k);
            if (Feel.calm(getContext())) k = 0;
            for (i = 0; i < going.size(); i++) going.get(i).view.animate().translationX(getWidth() * 1.05f).setStartDelay(Math.round(skin.ms(Math.min(i, 8) * 40) * k)).setDuration(Math.round(skin.ms(220) * k)).setInterpolator(Look.STANDARD);
        }
        postDelayed(() -> host.clearAll(still(out)), wait);
        waitForPhone(wait + 900);
    }

    private void leave(List<Row> going, float k) {
        int[] ticks = {0};
        for (Row r : going) {
            r.hold();
            r.away = true;
            r.cleared = ticks;
        }
        new Play(ms -> {
            float f = 0;
            for (int i = 0; i < going.size(); i++) {
                Row r = going.get(i);
                f = U.clamp01((ms / k - LEAVE[Math.min(i, LEAVE.length - 1)]) / LEAVING);
                if (f > 0 && i == ticks[0] && i < 6) {
                    ticks[0]++;
                    Feel.tick(this, HapticFeedbackConstants.SEGMENT_FREQUENT_TICK, Feel.MORE);
                }
                if (r.cleared == ticks) r.view.setTranslationX(getWidth() * 1.05f * OFF.getInterpolation(f));         // not one that a finger holds by now, or a later tap has taken
            }
            place();
            return f < 1;
        }).go();
    }

    /** What of it is still as it was at the tap: a message with something new in it has not been read yet, and one that came to a group meanwhile must not go with that. */
    private List<Note> still(List<Note> out) {
        List<Note> to = new ArrayList<>();
        for (Note n : out) {
            Note now = null;
            for (Note k : notes) if (k.key.equals(n.key)) now = k;
            boolean all = now == null || says(now, n);
            if (now != null) for (Note k : now.children) all &= in(n.children, k);
            if (all) to.add(n);
            else for (Note k : n.children) if (k.clearable && in(now.children, k)) to.add(k);
        }
        return to;
    }

    private static boolean in(List<Note> all, Note n) {
        for (Note k : all) if (k.key.equals(n.key) && says(k, n)) return true;
        return false;
    }

    /** The two say the same. */
    private static boolean says(Note a, Note b) {
        return a.stamp == b.stamp || a.messages.size() == b.messages.size() && a.isGroup() == b.isGroup() && android.text.TextUtils.equals(a.title, b.title) && android.text.TextUtils.equals(a.text, b.text) && android.text.TextUtils.equals(a.big, b.big);
    }

    // ---- small parts

    /** "Notifications", "Conversations", "Other notifications". */
    private final class Title extends View {
        private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final String text;
        private final boolean cross;
        private final Paint x = Look.line(0, U.dp(1.4f));

        Title(Context c, int name, boolean cross) {
            super(c);
            text = c.getString(name);
            this.cross = cross;
            p.setTypeface(Look.regular(c));
            p.setTextSize(U.dp(12));
            setContentDescription(text);
        }

        void skin() {
            p.setColor(skin.title);
            x.setColor(skin.soft);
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
            for (int i = 0; i < notes.size(); i++) if (notes.get(i).section == Note.SILENT && notes.get(i).dismissable()) return true;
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
            addView(manage = new NoteCard.ActionView(c, c.getString(R.string.manage), 0));
            addView(clear = new NoteCard.ActionView(c, c.getString(R.string.clear_all), 0));
            manage.setOnClickListener(v -> host.manage());
            clear.setOnClickListener(v -> clearAll());
            p.setTypeface(Look.regular(c));
            p.setTextSize(U.dp(14));
            p.setTextAlign(Paint.Align.CENTER);
            nothing = c.getString(R.string.no_notifications);
            wide = p.measureText(nothing);
        }

        private final Look.Ink ink = new Look.Ink();
        private boolean soft = true;
        private float light = 1;

        void skin() {
            manage.skin(skin);
            clear.skin(skin);
            ink.on(skin, glass, Skin.CARD);
            ink();
        }

        /** The words lie on the darkened app itself. Only where glass is wanted and nothing is soft there they have a pane of glass below them, see Glass.words(). */
        private void ink() {
            boolean pane = glass && !soft;
            int word = pane ? ink.icon : skin.bare(glass ? light : 1);
            manage.color(word);
            clear.color(word);
            p.setColor(pane ? skin.plain : 0xFFFFFFFF);
            invalidate();
        }

        void behind(Glass g, float x, float y) {
            boolean now = g.softened(), other = now != soft;
            soft = now;
            other |= ink.behind(g, x, y, x + getWidth(), y + getHeight());
            if (soft && !skin.original) {
                float v = g.light(x, y, x + getWidth(), y + getHeight(), true);
                other |= v != light;
                light = v;
            }
            if (other) ink();
        }

        /** On glass: a pane below each word, as large as the light under a finger. */
        void boxes(Box to) {
            if (nothingThere > 0) pane(to, nothingThere, (getWidth() - wide) / 2 - U.dp(16), (getWidth() + wide) / 2 + U.dp(16), getHeight() / 2f - U.dp(18), getHeight() / 2f + U.dp(18));
            if (manage.getVisibility() == VISIBLE) pane(to, manage.getAlpha(), manage.getLeft(), manage.getRight(), U.dp(6), manage.getBottom() - U.dp(6));
            if (clear.getVisibility() == VISIBLE) pane(to, clear.getAlpha(), clear.getLeft(), clear.getRight(), U.dp(6), clear.getBottom() - U.dp(6));
        }

        private void pane(Box to, float a, float l, float r, float t, float b) {
            box.set(l, footY + t, r, footY + b);
            to.at(box, a, true, 0, 0, box.top, box.bottom);
        }

        private boolean all = true;
        private float manageFrom, clearFrom, nothingFrom, nothingThere, fadeTime;
        private final Play fading = new Play(this::fade);

        /** On glass a word that is not needed any more goes softly, as the messages did; without it at once, as in 1.0. */
        void set(boolean empty, boolean canClear, boolean soft) {
            boolean other = empty != this.empty || canClear != all;
            this.empty = empty;
            all = canClear;
            if (other) {
                manageFrom = manage.getAlpha();
                clearFrom = clear.getAlpha();
                nothingFrom = nothingThere;
                fadeTime = skin.flows && soft ? Play.time(getContext(), skin, 150) : 0;
                if (fadeTime > 0) fading.go();
            }
            if (other ? fadeTime <= 0 : !soft) {
                fading.stop();
                fadeTime = 0;
                fade(0);
            }
            manage.setClickable(!empty);            // what goes takes no finger any more
            clear.setClickable(!empty && all);
            requestLayout();
            invalidate();
        }

        private boolean fade(float ms) {
            float f = fadeTime <= 0 ? 1 : U.clamp01(ms / fadeTime);
            show(manage, manageFrom, !empty, f);
            show(clear, clearFrom, !empty && all, f);
            nothingThere = f < 1 ? U.lerp(nothingFrom, empty ? 1 : 0, f) : empty ? 1 : 0;
            invalidate();
            if (glass && fadeTime > 0) host.moved();
            return f < 1;
        }

        private void show(View v, float from, boolean there, float f) {
            float a = f < 1 ? U.lerp(from, there ? 1 : 0, f) : there ? 1 : 0;
            v.setAlpha(a);
            v.setVisibility(there || a > 0 ? VISIBLE : GONE);
        }

        @Override protected void onMeasure(int w, int h) {
            int half = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) / 2, MeasureSpec.AT_MOST);
            manage.measure(half, h);
            clear.measure(half, h);
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int x = U.px(QsCard.LINE) + U.idp(4), high = Math.min(b - t, U.idp(FOOT));          // when nothing is left the foot is higher: they do not move for that while they go
            manage.layout(x, 0, x + manage.getMeasuredWidth(), high);
            clear.layout(r - l - x - clear.getMeasuredWidth(), 0, r - l - x, high);
        }

        @Override protected void onDraw(Canvas c) {
            if (nothingThere <= 0) return;
            int full = p.getColor();
            p.setColor(Look.alpha(full, nothingThere));
            c.drawText(nothing, getWidth() / 2f, getHeight() / 2f - (p.ascent() + p.descent()) / 2, p);
            p.setColor(full);
        }
    }
}
