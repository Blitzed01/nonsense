package app.cyberdrop;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Receives the phone's notifications and keeps the list the panel shows. */
public final class NoteService extends NotificationListenerService {
    interface Reader {
        void notes(List<Note> list);
        /** Something rings or wants the whole screen. */
        void urgent();
        void filter();
    }

    /** Main thread only. */
    static NoteService running;
    /** Who shows the list; main thread only. */
    static Reader reader;

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler work;
    private NoteReader parser;
    // worker thread only
    private final Map<String, Note> all = new LinkedHashMap<>();
    private final Map<String, StatusBarNotification> raw = new LinkedHashMap<>();
    private RankingMap order;
    /** Removed here, but the system keeps them for its own dropdown: chats answered in its pop-up. */
    private final Set<String> away = new HashSet<>();
    /** What rings already; main thread only. */
    private final Set<String> loud = new HashSet<>();
    /** What was handed over last; main thread only. */
    private List<Note> last = Collections.emptyList();
    private boolean connected;

    @Override public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("notes");
        thread.start();
        work = new Handler(thread.getLooper());
        parser = new NoteReader(this);
    }

    @Override public void onDestroy() {
        if (running == this) running = null;
        thread.quit();
        super.onDestroy();
    }

    @Override public void onListenerConnected() {
        connected = true;
        running = this;
        loud.clear();
        Setup.heal(this);
        work.post(() -> {
            away.clear();
            all.clear();
            raw.clear();
            try {
                order = getCurrentRanking();
                take(getActiveNotifications());
            } catch (RuntimeException e) {
                Log.w("CyberDrop", "no list yet", e);
            }
            build.run();
        });
        if (reader != null) reader.filter();
    }

    @Override public void onListenerDisconnected() {
        connected = false;
        if (running == this) running = null;
    }

    @Override public void onNotificationPosted(StatusBarNotification s, RankingMap m) {
        if (s == null || !connected) return;
        if (!NoteReader.urgent(s)) loud.remove(s.getKey());
        else if (loud.add(s.getKey()) && reader != null) reader.urgent();
        work.post(() -> {
            order = m;
            away.remove(s.getKey());
            read(s);
            soon();
        });
    }

    @Override public void onNotificationRemoved(StatusBarNotification s, RankingMap m, int reason) {
        if (s == null) return;
        loud.remove(s.getKey());
        work.post(() -> {
            order = m;
            away.remove(s.getKey());
            all.remove(s.getKey());
            raw.remove(s.getKey());
            soon();
        });
    }

    @Override public void onNotificationRankingUpdate(RankingMap m) {
        work.post(() -> {
            order = m;
            soon();
        });
    }

    @Override public void onInterruptionFilterChanged(int filter) { if (reader != null) reader.filter(); }

    // ---- worker thread

    private void take(StatusBarNotification[] list) { if (list != null) for (StatusBarNotification s : list) read(s); }

    private void read(StatusBarNotification s) {
        try {
            Ranking r = new Ranking();
            boolean known = order != null && order.getRanking(s.getKey(), r);
            all.put(s.getKey(), parser.read(s, known ? r : null));
            raw.put(s.getKey(), s);
        } catch (RuntimeException | OutOfMemoryError e) {       // one broken notification must not cost the others
            Log.w("CyberDrop", "skipped one of " + s.getPackageName(), e);
        }
    }

    private void soon() {
        work.removeCallbacks(build);
        work.postDelayed(build, 40);
    }

    private final Runnable build = () -> {
        List<Note> list = build();
        main.post(() -> {
            last = list;
            if (reader != null) reader.notes(list);
        });
    };

    private List<Note> build() {
        Map<String, List<Note>> groups = new LinkedHashMap<>();
        Map<String, Note> heads = new LinkedHashMap<>();
        Set<String> filtered = new HashSet<>();
        for (Note n : all.values()) {
            Ranking r = new Ranking();
            if (away.contains(n.key) || order == null || !order.getRanking(n.key, r)) continue;
            Note o = n.copy();
            // the system regroups after posting; the ranking has the last word
            String g = r.getOverrideGroupKey();
            if (g != null) o.group = g;
            else if (raw.get(n.key) != null && raw.get(n.key).getGroupKey() != null) o.group = raw.get(n.key).getGroupKey();
            if (NoteReader.hidden(raw.get(n.key), r)) {
                if (!o.summary) filtered.add(o.group);
                continue;
            }
            o.section = NoteReader.section(o, r);
            o.rank = r.getRank();
            if (o.summary) heads.put(o.group, o);
            else groups.computeIfAbsent(o.group, k -> new ArrayList<>()).add(o);
        }
        List<Note> out = new ArrayList<>();
        for (Map.Entry<String, List<Note>> e : groups.entrySet()) {
            Note head = heads.remove(e.getKey());
            List<Note> kids = e.getValue();
            if (kids.size() == 1 && head != null && head.clearable && !filtered.contains(e.getKey())) kids.get(0).head = head;
            kids.sort(Comparator.comparingInt(n -> n.rank));
            // players stand alone, and one child alone needs no head
            List<Note> bundled = new ArrayList<>();
            for (Note k : kids) (k.media != null || head == null || kids.size() < 2 ? out : bundled).add(k);
            if (bundled.size() == 1) out.addAll(bundled);
            else if (!bundled.isEmpty()) out.add(NoteReader.group(head, bundled));
        }
        for (Map.Entry<String, Note> e : heads.entrySet()) if (!filtered.contains(e.getKey()) && (e.getValue().title.length() > 0 || e.getValue().text.length() > 0 || e.getValue().custom != null)) out.add(e.getValue());
        out.sort(Comparator.comparingInt((Note n) -> n.section).thenComparingInt(n -> n.rank));
        return out;
    }

    // ---- for the panel, main thread

    List<Note> list() { return last; }

    /** Compares with the system once more: an update can get lost while a reply keeps a notification alive. */
    void refresh() {
        if (!connected) return;
        work.post(() -> {
            try {
                order = getCurrentRanking();
                Set<String> now = new HashSet<>(java.util.Arrays.asList(order.getOrderedKeys())), missing = new HashSet<>(now);
                boolean gone = all.keySet().retainAll(now);
                raw.keySet().retainAll(now);
                missing.removeAll(all.keySet());
                if (!missing.isEmpty()) take(getActiveNotifications(missing.toArray(new String[0])));
                if (gone || !missing.isEmpty()) soon();
            } catch (RuntimeException e) {
                Log.w("CyberDrop", "refresh failed", e);
            }
        });
    }

    void dismiss(Collection<Note> notes) {
        Set<String> keys = new HashSet<>();
        for (Note n : notes) {
            boolean whole = n.isGroup() || n.clearable;
            for (Note k : n.children) {
                if (k.clearable) keys.add(k.key);
                else whole = false;             // removing the head would take this one along
            }
            if (whole) keys.add(n.key);
            if (whole && n.head != null) keys.add(n.head.key);
        }
        try {
            cancelNotifications(keys.toArray(new String[0]));
            work.post(() -> {
                away.addAll(keys);
                soon();
            });
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "dismiss failed", e);
        }
    }

    void snooze(Note n, long ms) {
        try {
            snoozeNotification(n.key, ms);
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "snooze failed", e);
        }
    }
}
