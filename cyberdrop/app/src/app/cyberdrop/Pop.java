package app.cyberdrop;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.StatusBarNotification;
import android.view.View;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Our own card for a message that has just come: the real card of the list on a pane at the top, for the apps the owner has chosen. Lives in the dropdown's
 * process. Never more than one: the newest takes the place of the one before it. The phone's own pop-up of these messages is kept away by PopChannels.
 */
final class Pop extends Surface implements NoteCard.Host, PopCard.Moves {
    /** An opened card is being read, ms. */
    private static final int OPEN = 20000;
    /** So long one that came while the finger was on another still counts as new, ms. */
    private static final int WAITS = 10000;
    /** So long after a message its bundle's head says nothing new; so long the head waits for a message, and once more if it has no words itself, ms. */
    private static final int HEAD = 2000, HEAD_WAITS = 150, HEAD_EMPTY = 850;
    /** No higher than this share of the screen: a pane over most of it would take no touches (see Stage). */
    private static final float MOST = .58f;
    /** Milliseconds in which another message appears on the pane that is there. */
    private static final int FADE = 180;

    /** What was last popped up for a message: no words, only a number made of them. */
    private static final class Said {
        int text;
        long at;
    }

    private Pane pane;
    private PopCard holder;
    private NoteCard card;
    /** Shown; the same in a newer version, or another one, that waits until the finger is gone. */
    private Note note, next;
    private boolean nextNew;
    private long nextAt;
    private boolean leaves;
    /** Which way it was swiped, and how far it flies. */
    private float thrown;
    private int tries = -1;
    private String head = "";
    private long headAt = -HEAD;
    /** The newest message that was popped up, see Note.stamp. */
    private long told;
    /** Only in memory: tells the same message from a new one. */
    private final Map<String, Said> said = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Said> e) { return size() > 30; }
    };

    /** In a voice chat or on the phone one still wants to know who writes. While it rings, and over an alarm, nothing comes. */
    @Override int where() { return CALL; }

    @Override void skin(Skin s) {
        Note n = showing(pane) && !leaves ? note : null;
        if (pane != null) hide(pane);
        float w = Math.min(screen().width(), U.px(1570)) - 2 * U.f(24), corner = U.f(s.round);
        pane = new Pane(context(), s, live()).at((screen().width() - w) / 2, U.f(112.5f), w, U.dp(77), corner).from(0, -U.dp(77) - U.f(157.5f), 1);
        RectF r = pane.rest();
        pane.grows(new RectF(r.left, r.top, r.right, r.top + most(r.top)));
        blank();
        if (n != null) later(0, () -> { if (!showing(pane)) come(n, false); });          // unless another one has come meanwhile
        int t = options().getInt(PopOptions.TRY, 0);           // the button on the page counts it up
        if (tries >= 0 && t != tries) later(0, () -> come(sample(), true));
        tries = t;
        PopChannels.soon(context());                            // the owner may have chosen another app
    }

    /** A card with nothing on it. A new one each time: the one before holds words and pictures in many places. */
    private void blank() {
        card = new NoteCard(context(), this);
        card.on(pane);
        card.skin(skin(), true);
        card.bind(new Note());          // the window may be measured once more before it is gone
        holder = new PopCard(context(), pane, card, Math.round(U.f(skin().width)), U.f(skin().round), this);
        pane.inside.removeAllViews();
        pane.inside.addView(holder);
    }

    @Override void turned() { skin(skin()); }

    /** Nothing of what was said is needed any more. */
    @Override void screen(boolean on) {
        if (on) return;
        said.clear();
        head = "";
    }

    @Override String route() {
        int n = PopChannels.count(context(), PopBook.LOWERED, false) + PopChannels.count(context(), PopBook.HAND, false);
        return n == 0 ? null : context().getResources().getQuantityString(R.plurals.pop_route, n, n);
    }

    // ---- a message

    @Override void arrived(StatusBarNotification s, Ranking r, Note n, boolean known) {
        String app = s.getPackageName();
        if (r.getImportance() >= PopChannels.QUIET && !s.isOngoing()) PopChannels.sent(context(), app);
        if (!Extras.apps(context(), PopOptions.APPS).contains(app) || r.getChannel() == null) return;
        PopBook.Kind k = PopChannels.news(context(), s, r.getChannel());
        boolean ours = PopChannels.ours(context(), s, r.getChannel());         // before the kind is given back for a call, whose page PopCall opens
        if (k != null) PopChannels.soon(context(), k);
        boolean mine = note != null && note.key.equals(n.key) && showing(pane) && !leaves;
        if (mine || next != null && next.key.equals(n.key)) n = own(n);
        if (next != null && next.key.equals(n.key)) next = n;
        PopRule m = rule(s, r, n, known);
        m.ours = (ours || k != null && k.state == PopBook.HAND) && (s.getNotification().flags & Notification.FLAG_AUTOGROUP_SUMMARY) == 0;        // HAND: this message was the one that told us
        if (!m.pops()) {
            if (mine && !m.urgent) change(n);
        } else if (n.summary) {
            Note x = n;
            boolean heard = m.heard;
            if (!recent(n.group)) later(HEAD_WAITS, () -> bundle(x, heard, true));       // mostly a message of the bundle comes with it
        } else {
            head = n.group;
            headAt = now();
            comes(n, PopChannels.urgent(s));
        }
    }

    /** The head calls for its bundle, and what it calls for is the newest message in there. Its own words are mostly just "2 new messages", or none. */
    private void bundle(Note h, boolean heard, boolean again) {
        if (recent(h.group)) return;
        Note n = newest(h.group);
        if (n != null) {
            if (n.stamp > told || heard && !said.containsKey(n.key)) comes(n, false);          // else it has been there, and only the head has changed
        } else if (!empty(h)) {
            comes(h, false);
        } else if (again) {
            later(HEAD_EMPTY, () -> bundle(h, heard, false));
        }
    }

    private static Note newest(String group) {
        Note best = null;
        if (NoteService.running != null) for (Note n : NoteService.running.list()) {
            if (!n.group.equals(group)) continue;
            for (Note k : n.children.isEmpty() ? List.of(n) : n.children) if (!k.summary && !empty(k) && (best == null || k.stamp > best.stamp)) best = k;
        }
        return best;
    }

    private static boolean empty(Note n) { return n.title.length() == 0 && n.text.length() == 0 && n.custom == null; }

    private boolean recent(String group) { return head.equals(group) && now() - headAt < HEAD; }

    private PopRule rule(StatusBarNotification s, Ranking r, Note n, boolean known) {
        Notification x = s.getNotification();
        PopRule m = new PopRule();
        m.held = PopCall.held(r, NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK) || r.isBubble();
        m.urgent = NoteReader.urgent(s) || n.media != null || Notification.CATEGORY_TRANSPORT.equals(x.category);
        m.importance = r.getImportance();
        m.alerts = x.getGroupAlertBehavior();
        m.child = x.isGroupChild();
        m.summary = x.isGroupSummary();
        m.known = known;
        m.once = (x.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0;
        m.heard = System.currentTimeMillis() - r.getLastAudiblyAlertedMillis() < 3000;
        m.counts = n.progressMax > 0 || n.progressUnknown;
        Said last = said.get(n.key);
        m.same = last != null && last.text == text(n);
        if (last == null) for (Said a : said.values()) if (a.text == text(n) && now() - a.at < PopRule.AGAIN) {         // taken back and sent again as another one
            m.same = true;
            last = a;
        }
        if (last != null) m.since = now() - last.at;
        m.age = x.when > 0 ? System.currentTimeMillis() - x.when : 0;
        return m;
    }

    private static int text(Note n) { return (n.pkg + n.user + "\n" + n.title + "\n" + n.text).hashCode(); }
    private static long now() { return android.os.SystemClock.elapsedRealtime(); }

    /** must: an alarm or the way, which the phone would have shown over a game too. */
    private void comes(Note n, boolean must) {
        if (empty(n) || !free() || !must && options().getBoolean(PopOptions.FULL, false) && !barSeen() || replying()) return;
        come(own(n), true);
    }

    /** The owner is typing an answer on our own page. */
    private boolean replying() {
        try {
            for (ActivityManager.AppTask t : context().getSystemService(ActivityManager.class).getAppTasks()) {
                ActivityManager.RecentTaskInfo i = t.getTaskInfo();
                if (i.topActivity != null && i.topActivity.getClassName().equals(ReplyActivity.class.getName())) return true;
            }
        } catch (RuntimeException e) { /* a task that has just ended */ }
        return false;
    }

    /** The list draws the same message, and the icon is one object for both: here it gets another colour. */
    private Note own(Note n) {
        n = n.copy();
        Drawable.ConstantState s = n.icon == null ? null : n.icon.getConstantState();
        if (s != null) n.icon = s.newDrawable(context().getResources()).mutate();
        return n;
    }

    @Override void bright(Pane p) { if (p == pane) card.skin(skin(), true); }

    // ---- it comes, changes, goes

    /** anew: its time starts, and it moves a message aside that is there. While that one is held or read it waits. */
    private void come(Note n, boolean anew) {
        boolean there = showing(pane) && !leaves, same = there && note != null && note.key.equals(n.key);
        if (there && !same && (pane.held() || card.open || card.guts) || same && pane.held()) {
            wait(n, anew);
            return;
        }
        if (anew) {
            Said s = new Said();
            s.text = text(n);
            s.at = now();
            said.values().removeIf(a -> s.at - a.at >= PopRule.AGAIN);
            said.remove(n.key);
            said.put(n.key, s);
            told = Math.max(told, n.stamp);
            cancel(forget);
            later(PopRule.AGAIN, forget);
        }
        if (!same) {
            card.open = card.guts = false;
            holder.anew();
        }
        note = n;
        thrown = 0;
        card.bind(n);
        card.rebuild();                 // the same message on a pane made anew, or in another colour
        if (there && !same && !calm()) {
            holder.setAlpha(0);
            each(ms -> {
                holder.setAlpha(Math.min(1, ms / (FADE / skin().pace)));
                return ms < FADE / skin().pace;
            });
        } else {
            holder.setAlpha(1);
        }
        place();
        if (!there || anew) show();
        clock();
    }

    /** So long after the last one everything counts as new again. */
    private final Runnable forget = said::clear;

    /** A newer version of the one that shows. */
    private void change(Note n) {
        if (pane.held()) {
            wait(n, false);
            return;
        }
        note = n;
        card.bind(n);
        if (place()) update();
        clock();
    }

    private void wait(Note n, boolean anew) {
        nextNew = anew || next != null && nextNew && next.key.equals(n.key);
        next = n;
        nextAt = now();
    }

    /** Puts the pane where the card fits in. True: it has another size than before. */
    private boolean place() {
        RectF r = pane.rest();
        int line = Math.round(U.f(skin().width));
        float h = Math.min(holder.wants(Math.round(r.width())), most(r.top));
        if (Math.round(h) == Math.round(r.height())) return false;
        pane.from(0, -h - U.f(157.5f), 1).at(r.left, r.top, r.width(), h, U.f(skin().round));
        return true;
    }

    private float most(float top) { return Math.min(screen().height() * MOST, screen().height() - top - U.f(60)); }

    private long limit() { return Math.max(card.open || card.guts ? OPEN : 0, options().getInt(PopOptions.SECONDS, PopOptions.USUAL) * 1000L); }

    private void show() {
        leaves = false;
        if (!show(pane, limit())) note = null;
    }

    /** The window as large as the pane needs it now, the time as it was. */
    private void update() { if (showing(pane) && !leaves) show(); }

    private final Runnable tick = this::tick;
    private void tick() {
        card.tick();
        clock();
    }

    /** One that counts the seconds goes on as long as it is there. */
    private void clock() {
        cancel(tick);
        if (note != null && note.chronometer && showing(pane)) later(1000, tick);
    }

    @Override void withdrawn(String key) {
        if (next != null && next.key.equals(key)) next = null;
        if (note != null && note.key.equals(key) && showing(pane)) bye();
    }

    @Override int leave(Object what, int why, int most) {
        leaves = true;
        return thrown == 0 ? super.leave(what, why, most) : pane.out(most, thrown, 0);
    }

    @Override void gone(Object what) {
        cancel(tick);
        note = null;
        leaves = false;
        thrown = 0;
        blank();
        later(0, waiting);
    }

    private final Runnable waiting = this::waiting;
    /** The finger has lifted, or the one before it is gone. */
    private void waiting() {
        if (next == null || showing(pane) && pane.held()) return;
        boolean same = note != null && note.key.equals(next.key) && showing(pane);
        if (showing(pane) && !same && (leaves || card.open || card.guts)) return;
        Note n = next;
        next = null;
        if (now() - nextAt > WAITS) return;
        if (same && !nextNew) change(n); else if (nextNew && (same || free())) come(n, true);
    }

    // ---- the finger on it

    @Override public boolean sideways() { return note != null && note.clearable; }
    @Override public boolean opens() { return note != null && !card.open && !card.guts && note.opens(); }
    /** Stays in the list. */
    @Override public void up() { bye(); }

    @Override public void side(int way) {
        Note n = note;
        thrown = way * (pane.rest().width() + U.f(60));
        bye();
        if (n != null && real(n)) drop().dismiss(n);
    }

    @Override public void open() { turn(() -> card.setOpen(true)); }
    /** After the tap, which is told only after this and belongs to the message that was under the finger. */
    @Override public void lifted() { later(20, waiting); }

    private void turn(Runnable r) {
        if (note == null || !showing(pane) || leaves) return;
        r.run();
        if (!card.open && !card.guts) holder.top();
        place();
        show();                 // a larger window, and its time starts anew
    }

    private DropService drop() { return (DropService) service(); }
    /** Not the one from the page's button. */
    private static boolean real(Note n) { return !n.key.isEmpty(); }

    // ---- what is tapped on the card. later(): a tap is handed over outside the guard

    @Override public void open(Note n, View from) {
        later(0, () -> {
            if (leaves || !showing(pane)) return;
            bye();
            if (real(n)) drop().open(n, from);
        });
    }

    /** An answer is written on a page of its own, so the card makes room for it. */
    @Override public void act(Note n, Note.Action a, View from) {
        later(0, () -> {
            if (leaves || !showing(pane)) return;
            bye();
            drop().act(n, a, from);
        });
    }

    @Override public void toggle(NoteCard c) { later(0, () -> turn(() -> c.setOpen(!c.open))); }
    @Override public void hold(NoteCard c) { later(0, () -> { if (note != null && real(note)) turn(() -> c.setGuts(true)); }); }

    @Override public void guts(Note n, int what) {
        later(0, () -> {
            if (what < 0) {
                turn(() -> card.setGuts(false));
                return;
            }
            if (leaves || !showing(pane)) return;
            bye();
            drop().guts(n, what);
        });
    }

    @Override public Context remoteContext() { return drop().remoteContext(); }

    /** For the button on the page. */
    private Note sample() {
        Note n = new Note();
        n.pkg = context().getPackageName();
        n.app = context().getString(R.string.app_name);
        n.title = context().getString(R.string.pop_sample);
        n.text = context().getString(R.string.pop_sample_text);
        n.big = context().getString(R.string.pop_sample_big);
        n.icon = Look.icon(context(), R.drawable.pop_card, 0xFFFFFFFF);
        n.when = System.currentTimeMillis();
        n.showWhen = true;
        n.stamp = -n.when;
        return own(n);
    }
}
