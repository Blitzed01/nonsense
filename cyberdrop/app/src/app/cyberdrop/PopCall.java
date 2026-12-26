package app.cyberdrop;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.NotificationListenerService.RankingMap;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Calls and alarms in a kind of message whose pop-up is switched off for ours. The phone shows neither a card nor a page for such a kind, on the lock screen neither.
 * So the page is opened here, as the phone does it on the lock screen. It goes by the book alone: a kind can be without its pop-up long after ours was switched off,
 * for only Shizuku can put it back. Belongs to the NoteService, on its worker thread.
 */
final class PopCall {
    /** What came longer ago than this no longer rings, ms. */
    private static final long RINGS = 60000;

    private final Context c;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Whose page we have opened, as long as it rings. */
    private final Set<String> opened = new HashSet<>();

    PopCall(Context c) { this.c = c; }

    /** Every message. True: its page is opened, and there is nothing else to show of it. */
    boolean came(StatusBarNotification s, RankingMap m) {
        try {
            String key = s.getKey();
            Ranking r = new Ranking();
            boolean ranked = m != null && m.getRanking(key, r) && r.getChannel() != null;
            if (ranked && PopChannels.returned(c, s, r.getChannel())) PopChannels.soon(c);          // also with the pop-ups switched off: nobody else looks then
            if (!rings(s)) {
                opened.remove(key);
                return false;
            }
            if (opened.contains(key)) return true;
            if (DropService.running == null || !ranked) return false;
            if (!PopChannels.ours(c, s, r.getChannel()) || held(r, NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT)) return false;
            opened.add(key);
            PopBook.Kind k = PopChannels.news(c, s, r.getChannel());
            if (k != null) PopChannels.soon(c, k);          // the kind gets its pop-up back
            main.post(() -> open(s.getNotification()));
            return true;
        } catch (RuntimeException | LinkageError e) {       // an extra must not cost the dropdown its messages
            Log.w("CyberDrop", "pop", e);
            return false;
        }
    }

    /** The NoteService has just come, or the dropdown's service, without which no page can be opened. What is there may have begun to ring while nobody was here. */
    void there(Collection<StatusBarNotification> all, RankingMap m) { for (StatusBarNotification s : all) if (System.currentTimeMillis() - s.getPostTime() < RINGS) came(s, m); }

    void gone(String key) { opened.remove(key); }
    void clear() { opened.clear(); }

    private boolean rings(StatusBarNotification s) {
        return NoteReader.urgent(s) || Notification.CATEGORY_CALL.equals(s.getNotification().category) && Stage.state(c.getSystemService(AudioManager.class).getMode()) == Surface.RINGS;
    }

    /** Held back by Do not disturb, all of it or this way of showing it. */
    static boolean held(Ranking r, int effect) { return !r.matchesInterruptionFilter() || r.isSuspended() || (r.getSuppressedVisualEffects() & effect) != 0; }

    private static void open(Notification n) {
        Note x = new Note();
        x.open = n.fullScreenIntent != null ? n.fullScreenIntent : n.contentIntent;
        Trail.add("pop: something rings in a kind without a pop-up, " + (x.open == null ? "it has no page" : "its page is opened"));
        if (DropService.running != null) DropService.running.open(x, null);
    }
}
