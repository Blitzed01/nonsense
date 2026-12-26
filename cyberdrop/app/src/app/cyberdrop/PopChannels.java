package app.cyberdrop;

import android.app.INotificationManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.AlarmClock;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.NotificationListenerService.RankingMap;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Keeps the phone's own pop-up away where ours is shown. Android has a switch for that only for each kind of message by itself: one of importance 4 pops
 * up, one of 3 does not; sound, vibration and the place in the list stay the same. Only the phone's shell may change it, so it goes through Shizuku.
 *
 * settle() is the only place where something is changed. It compares what is with what should be, for every kind in the book, and is called whenever
 * something may be different. Who came to a stop in the middle, or found no Shizuku, goes on with the next call.
 */
final class PopChannels {
    /** Importance of what pops up, and of the same without. */
    static final int POPS = 4, QUIET = 3;
    /** Bit in NotificationChannel.getUserLockedFields(): somebody has chosen the importance, so the app may no longer change it. */
    private static final int LOCKED = 4;
    /** So long until the phone is looked at again for the page, ms. */
    private static final int LOOK = 3000;
    private static final String SHELL = "com.android.shell", HELPED = "helped";

    /** The way to the helper that Shizuku runs. A test puts itself here. */
    interface Way {
        boolean open();
        /** Runs shell() over there; null when nobody answered. */
        String ask(String text);
    }

    static Way way = new Way() {
        @Override public boolean open() { return Shell.ready(); }
        @Override public String ask(String text) { return Shell.own(PopChannels.class, text); }
    };

    /** How a kind is on the phone now. */
    private static final class Is {
        /** The app is there, and the same as when the entry was made; it still has this kind; it is a part of the phone, see part(); it is left to the phone, see held(). */
        boolean app, there, system, held, locked;
        /** It should have been changed, and the phone has said no. */
        boolean refused;
        int now;

        /** The owner has chosen how loud it is, and not without a pop-up. */
        boolean his() { return now != POPS || locked; }
    }

    /** What the last settle() left, for the main thread. Never changed, only replaced. */
    private static volatile List<PopBook.Kind> known;

    private PopChannels() {}

    // ---- for the pop-ups, main thread

    /** Has this kind given its pop-up to us? */
    static boolean ours(Context c, StatusBarNotification s, NotificationChannel k) {
        if (k.getImportance() != QUIET) return false;
        PopBook.Kind b = PopBook.find(known(c), s.getPackageName(), s.getUid(), k.getId());
        if (b != null) return b.state == PopBook.LOWERED || b.state == PopBook.HAND;
        if (k.getConversationId() == null || k.getParentChannelId() == null || (k.getUserLockedFields() & LOCKED) != 0) return false;
        b = PopBook.find(known(c), s.getPackageName(), s.getUid(), k.getParentChannelId());         // a single chat: some phones lower it together with the kind it belongs to
        return b != null && (b.state == PopBook.LOWERED || b.state == PopBook.HAND);
    }

    /** Its app had deleted this kind while its pop-up was off, and has made it again: the phone brings it back as it was then. */
    static boolean returned(Context c, StatusBarNotification s, NotificationChannel k) {
        PopBook.Kind b = PopBook.find(known(c), s.getPackageName(), s.getUid(), k.getId());
        return b != null && b.gone && b.state == PopBook.LOWERED;
    }

    /** All that is in the book. */
    static List<PopBook.Kind> known(Context c) {
        List<PopBook.Kind> k = known;
        if (k != null) return k;
        try {
            return known = PopBook.read(c);
        } catch (IOException e) {
            Trail.add("pop: the list cannot be read, " + Faults.text(e));      // never what stands in it
            return known = new ArrayList<>();
        }
    }

    /** What a message says about its kind that is not in the book like that yet, or null. Then settle() has to see it. */
    static PopBook.Kind news(Context c, StatusBarNotification s, NotificationChannel k) {
        if (!touchable(s, k)) return null;
        PopBook.Kind b = PopBook.find(known(c), s.getPackageName(), s.getUid(), k.getId());
        int state = b == null ? -1 : b.state, now = k.getImportance();
        boolean urgent = urgent(s);
        if ((b == null || state == PopBook.SEEN || state == PopBook.HELD) && (held(k) || now == POPS && clock(c, s))) {
            if (now != POPS || state == PopBook.HELD) return null;
            PopBook.Kind n = new PopBook.Kind(s.getPackageName(), s.getUid(), k.getId());
            n.state = PopBook.HELD;             // only so that the page can name its app
            return n;
        }
        if (urgent ? state == PopBook.NEVER || b == null && now != POPS : state == PopBook.NEVER || state == PopBook.LEFT) return null;
        PopBook.Kind n = new PopBook.Kind(s.getPackageName(), s.getUid(), k.getId());
        n.locked = (k.getUserLockedFields() & LOCKED) != 0;
        if (k.getConversationId() == null && k.getName() != null) n.name = k.getName().toString();
        if (urgent) {
            n.was = now;
            n.name = "";
            n.state = PopBook.NEVER;
            return n;
        }
        if ((state == PopBook.LOWERED || state == PopBook.HAND) && now == QUIET) return null;
        if (state == PopBook.HAND && (now != POPS || n.locked)) n.state = PopBook.LEFT;             // the owner has changed his mind
        if (state == PopBook.LOWERED || state == PopBook.HAND) return n;
        // the owner has switched its pop-up off himself. For us, if we had it on the page for that or can do nothing ourselves; else he does not want any
        boolean off = now == QUIET && n.locked && (k.getOriginalImportance() >= POPS || k.getOriginalImportance() < 0);
        if (now != POPS && state != PopBook.SEEN && !off) return null;
        boolean system = n.system = b != null ? b.system : part(c, s);
        if (now == POPS) return state == PopBook.SEEN && (system || !way.open()) ? null : n;        // new, or nobody could do anything about it until now
        if (state != PopBook.SEEN && !system && !byHand(c)) return null;
        n.state = now == QUIET ? PopBook.HAND : PopBook.LEFT;
        return n;
    }

    /** The one kind of apps that know no kinds decides whether they may send anything at all; and the phone has some of its own. */
    private static boolean touchable(StatusBarNotification s, NotificationChannel k) {
        return k != null && !k.isDeleted() && !NotificationChannel.DEFAULT_CHANNEL_ID.equals(k.getId()) && !NotificationChannel.SYSTEM_RESERVED_IDS.contains(k.getId()) && s.getPackageName().equals(s.getOpPkg());
    }

    /** Has to come with importance 4 or it would not come at all: a call, an alarm, whatever wants the whole screen. And what is no message: the way, music. */
    static boolean urgent(StatusBarNotification s) {
        Notification n = s.getNotification();
        return NoteReader.urgent(s) || n.category != null && Set.of(Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_TRANSPORT).contains(n.category)
                || n.extras != null && (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) || String.valueOf(n.extras.getCharSequence(Notification.EXTRA_TEMPLATE)).endsWith("$CallStyle"));
    }

    /**
     * A part of the phone and no app one uses: it runs as the phone itself, or it came with it and has no icon on the home screen. We leave these alone, the owner may
     * do it himself. All others are alike, Messages as well as what he has installed. The one place for this rule: the app asks here and the helper too.
     */
    private static boolean part(Context c, String app, int uid) throws PackageManager.NameNotFoundException {
        if (UserHandle.getAppId(uid) < android.os.Process.FIRST_APPLICATION_UID) return true;
        if ((c.getPackageManager().getApplicationInfoAsUser(app, 0, UserHandle.getUserId(uid)).flags & ApplicationInfo.FLAG_SYSTEM) == 0) return false;
        return !has(c, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), app, uid);
    }

    private static boolean part(Context c, StatusBarNotification s) {
        try {
            return part(c, s.getPackageName(), s.getUid());
        } catch (PackageManager.NameNotFoundException | RuntimeException | LinkageError e) {
            return false;               // the second one of a doubled app, for whose user we may not ask: the helper looks once more
        }
    }

    /**
     * An app one sets alarms in. Its kinds stay as they are: a word about a missed alarm may come in the one the alarm itself needs, and after a restart it rings before the
     * phone is unlocked, when nobody of ours is there to open its page.
     */
    private static boolean clock(Context c, String app, int uid) { return has(c, new Intent(AlarmClock.ACTION_SET_ALARM), app, uid); }

    private static boolean clock(Context c, StatusBarNotification s) {
        try {
            return clock(c, s.getPackageName(), s.getUid());
        } catch (RuntimeException | LinkageError e) {
            return false;               // as above
        }
    }

    /** This app has a page for it, in its own user. */
    private static boolean has(Context c, Intent i, String app, int uid) {
        // both: right after a restart the phone would else name only what works before it is unlocked
        int all = PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
        return !c.getPackageManager().queryIntentActivitiesAsUser(i.setPackage(app), all, UserHandle.getUserId(uid)).isEmpty();
    }

    /** The phone keeps this one as it is, and its switch in the settings is grey: those of the phone app, of the one for emergencies, and of what may never be silenced. */
    private static boolean held(NotificationChannel k) {
        try {
            return k.isImportanceLockedByCriticalDeviceFunction() && !k.isBlockable();
        } catch (LinkageError e) {      // only the helper may call this; but the kind says it of itself
            String s = k.toString();
            return s.contains("mImportanceLockedDefaultApp=true") && !s.contains("mBlockableSystem=true");
        }
    }

    // ---- small things that are kept: which apps have sent something lately, and whether Shizuku has ever helped

    private static SharedPreferences small(Context c) { return c.getSharedPreferences("pop", Context.MODE_PRIVATE); }

    /** Shizuku has never done anything for the pop-ups and is not there: the owner does it himself in the phone's settings. */
    static boolean byHand(Context c) { return !small(c).getBoolean(HELPED, false) && !way.open(); }

    /** For the page: this app has just sent a message. Only that and when, and not more often than every ten minutes. */
    static void sent(Context c, String app) {
        SharedPreferences p = small(c);
        long now = System.currentTimeMillis();
        if (Math.abs(now - p.getLong("sent " + app, 0)) < 600000) return;
        SharedPreferences.Editor e = p.edit().putLong("sent " + app, now);
        List<String> all = senders(c);
        if (all.size() >= 20 && !all.contains(app)) e.remove("sent " + all.get(all.size() - 1));
        e.apply();
    }

    /** The newest first. */
    static List<String> senders(Context c) {
        SharedPreferences p = small(c);
        List<String> all = new ArrayList<>();
        for (String k : p.getAll().keySet()) if (k.startsWith("sent ")) all.add(k.substring(5));
        all.sort((a, b) -> Long.compare(p.getLong("sent " + b, 0), p.getLong("sent " + a, 0)));
        return all;
    }

    // ---- what is compared with what should be. Never on the main thread

    static void soon(Context c, PopBook.Kind... news) { soon(c, false, news); }

    private static void soon(Context c, boolean look, PopBook.Kind... news) {
        Context a = c.getApplicationContext() == null ? c : c.getApplicationContext();
        Shell.later(() -> settle(a, look, news));
    }

    private static long looked = -LOOK;

    /** For the page, which asks as often as it likes: the owner may have switched something in the phone's settings, and nobody says so; or nobody has answered the last time. */
    static void look(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (now - looked < LOOK) return;
        looked = now;
        soon(c, true);
    }

    static void settle(Context c, PopBook.Kind... news) { settle(c, false, news); }

    /** The one place where the phone is changed. news: what messages have said about kinds, see news(); look: the phone is also asked about the kinds only the owner can change. */
    static synchronized void settle(Context c, boolean look, PopBook.Kind... news) {
        List<PopBook.Kind> all;
        try {
            all = PopBook.read(c);
        } catch (IOException e) {               // whatever stood there: without it nothing may be changed
            Trail.add("pop: the list cannot be read, nothing changed, " + Faults.text(e));
            return;
        }
        try {
            boolean runs = Extras.runs(c, Extras.POP);
            Set<String> apps = Extras.apps(c, PopOptions.APPS);
            if (!runs) apps.clear();
            for (PopBook.Kind n : news) if (apps.contains(n.app) || owes(all, n)) heard(all, n);
            for (PopBook.Kind n : there(c, apps, all)) heard(all, n);
            for (PopBook.Kind k : new ArrayList<>(all)) settle(c, all, k, apps.contains(k.app), look);
        } finally {
            boolean owes = false, written = PopBook.write(c, all);
            for (PopBook.Kind k : all) owes |= k.state == PopBook.LOWERED || k.state == PopBook.HAND;
            known = all;
            if (written && !owes && !Extras.runs(c, Extras.POP)) tidy(c, all);
            Setup.off(c, false);
        }
    }

    /** Switched off, and all is as it was before: nothing stays that says which apps were used, but for the kinds that may never be touched. */
    private static void tidy(Context c, List<PopBook.Kind> all) {
        PopBook.tidy(c, all);
        SharedPreferences.Editor e = small(c).edit();
        for (String app : senders(c)) e.remove("sent " + app);
        e.apply();
    }

    /** The owner has switched it off himself, and it is to be on again. */
    private static boolean owes(List<PopBook.Kind> all, PopBook.Kind n) {
        PopBook.Kind b = PopBook.find(all, n.app, n.uid, n.id);
        return b != null && b.state == PopBook.HAND;
    }

    /** The messages that are there already say it as well as new ones. So the first new one of their kinds is ours. */
    private static List<PopBook.Kind> there(Context c, Set<String> apps, List<PopBook.Kind> all) {
        List<PopBook.Kind> l = new ArrayList<>();
        NoteService s = NoteService.running;
        boolean owed = false;
        for (PopBook.Kind k : all) owed |= k.state == PopBook.HAND;
        if (s == null || apps.isEmpty() && !owed) return l;
        try {
            RankingMap m = s.getCurrentRanking();
            StatusBarNotification[] a = s.getActiveNotifications();
            if (a != null && m != null) for (StatusBarNotification n : a) {
                Ranking r = new Ranking();
                PopBook.Kind k = !apps.contains(n.getPackageName()) && !owed || !m.getRanking(n.getKey(), r) ? null : news(c, n, r.getChannel());
                if (k != null && (apps.contains(k.app) || owes(all, k))) l.add(k);
            }
        } catch (RuntimeException e) {          // not connected at the moment
            Log.w("CyberDrop", "pop: " + Faults.text(e));
        }
        return l;
    }

    private static void heard(List<PopBook.Kind> all, PopBook.Kind n) {
        PopBook.Kind b = PopBook.find(all, n.app, n.uid, n.id);
        if (b == null) {
            all.add(n);
        } else if (n.state == PopBook.NEVER) {
            if (b.state == PopBook.LOWERED || b.state == PopBook.HAND && n.was == QUIET) b.never = true; else never(b);
        } else if (b.state == PopBook.SEEN || b.state == PopBook.HAND || b.state == PopBook.HELD) {
            if (b.never) never(b); else b.state = n.state;                  // what we have changed ourselves the phone is asked about
        }
    }

    private static void never(PopBook.Kind k) {
        k.state = PopBook.NEVER;
        k.name = "";
    }

    private static void settle(Context c, List<PopBook.Kind> all, PopBook.Kind k, boolean want, boolean look) {
        if (k.state == PopBook.NEVER) return;
        if (k.state != PopBook.LOWERED) {
            if (k.state == PopBook.HAND ? look || !want : look && k.state == PopBook.SEEN && k.system) byHim(c, all, k);
            if (k.state == PopBook.NEVER) return;
            if (!want && k.state != PopBook.HAND) all.remove(k); else if (k.state == PopBook.SEEN && !k.system && way.open()) lower(c, all, k);
            return;
        }
        Is s = way.open() ? ask(c, k, 0, 0, false) : null;
        if (s == null) return;                                      // nobody there: next time
        k.gone = s.app && !s.there;
        if (!s.app) {
            all.remove(k);                                          // removed from the phone, and what was changed with it
        } else if (k.gone) {
            return;
        } else if (k.never || !want) {
            if (s.now == QUIET || s.now == k.was && s.locked && !k.locked) s = ask(c, k, s.now, k.was, !k.locked);
            if (s == null || s.now == QUIET) return;
            if (k.never) never(k); else all.remove(k);
        } else if (s.now == QUIET) {
            k.sure = true;
        } else if (s.now == k.was && (!k.sure || !s.locked)) {      // we never got that far, or the app has made it anew
            k.sure = false;
            change(c, k);
        } else {
            k.state = PopBook.LEFT;
        }
    }

    /** Only the owner can change this one: has he? */
    private static void byHim(Context c, List<PopBook.Kind> all, PopBook.Kind k) {
        Is s = way.open() ? ask(c, k, 0, 0, false) : null;
        if (s == null) return;
        k.gone = s.app && !s.there;
        if (!s.app) all.remove(k);
        else if (k.gone) return;
        else if (k.state == PopBook.SEEN && s.held) k.state = PopBook.HELD;
        else if (k.state == PopBook.HAND && s.now != QUIET) {
            if (k.never) never(k); else k.state = s.his() ? PopBook.LEFT : PopBook.SEEN;
        } else if (k.state == PopBook.SEEN && s.now != POPS) {
            k.state = s.now == QUIET ? PopBook.HAND : PopBook.LEFT;
        }
    }

    /** First the book, then the phone. */
    private static void lower(Context c, List<PopBook.Kind> all, PopBook.Kind k) {
        Is s = ask(c, k, 0, 0, false);
        if (s == null) return;
        k.system |= s.system;
        if (!s.app || !s.there) {
            all.remove(k);
        } else if (s.held) {
            k.state = PopBook.HELD;
        } else if (k.system) {
            return;
        } else if (s.now != POPS) {                                 // seen with a pop-up, now without: the owner has just done it himself
            k.state = s.now == QUIET ? PopBook.HAND : PopBook.LEFT;
        } else {
            k.was = s.now;
            k.locked = s.locked;
            k.at = System.currentTimeMillis();
            k.sure = false;
            k.state = PopBook.LOWERED;
            if (PopBook.write(c, all)) change(c, k); else k.state = PopBook.SEEN;
        }
    }

    private static void change(Context c, PopBook.Kind k) {
        Is s = ask(c, k, k.was, QUIET, false);
        if (s == null) return;
        if (s.there && s.now == k.was) {                // nothing has happened: the phone holds it, or else the owner can do it himself and the page offers it
            k.state = s.held ? PopBook.HELD : PopBook.SEEN;
            k.system = !s.held;
            if (s.locked && !k.locked) ask(c, k, k.was, k.was, true);          // it notes all the same that somebody has chosen
            Trail.add("pop: the phone does not let the app switch its pop-ups off" + (s.held ? ", it holds them" : s.refused ? "" : " and says nothing"));
        } else if (s.app && s.there && s.now != QUIET) k.state = PopBook.LEFT;         // the owner was faster
        else k.sure = s.there;
    }

    // ---- over there

    /** How this kind is; to != 0: after changing it from one importance to another, if it still has the first. unlock: the app may change it again afterwards. */
    private static Is ask(Context c, PopBook.Kind k, int from, int to, boolean unlock) {
        try {
            String a = way.ask(new JSONObject().put("app", k.app).put("uid", k.uid).put("id", k.id).put("from", from).put("to", to).put("unlock", unlock).toString());
            if (a == null) return null;
            JSONObject o = new JSONObject(a);
            Is s = new Is();
            s.app = o.getBoolean("app");
            s.there = o.getBoolean("there");
            s.system = o.getBoolean("system");
            s.held = o.getBoolean("held");
            s.locked = o.getBoolean("locked");
            s.refused = o.getBoolean("refused");
            s.now = o.getInt("now");
            if (!small(c).getBoolean(HELPED, false)) small(c).edit().putBoolean(HELPED, true).apply();
            return s;
        } catch (JSONException e) {
            Trail.add("pop: answer not understood, " + Faults.text(e));
            return null;
        }
    }

    static Supplier<INotificationManager> phone = () -> INotificationManager.Stub.asInterface(ServiceManager.getService(Context.NOTIFICATION_SERVICE));

    /**
     * In the helper, with the rights of the phone's shell (see Shell.own). These three calls are the ones the phone's own command "set_bubbles_channel" uses, or
     * stand next to them; the list of all kinds of an app is not for the shell. The kind is read anew right before it is written, because it is written whole.
     */
    static String shell(Context c, String text) throws Exception {
        JSONObject q = new JSONObject(text), a = new JSONObject();
        String app = q.getString("app"), id = q.getString("id");
        int uid = q.getInt("uid"), user = UserHandle.getUserId(uid), to = q.getInt("to");
        ApplicationInfo i = null;
        try {
            i = c.getPackageManager().getApplicationInfoAsUser(app, 0, user);
        } catch (PackageManager.NameNotFoundException e) { /* it is not there any more */ }
        a.put("app", i != null && i.uid == uid).put("system", i != null && part(c, app, uid));
        INotificationManager m = phone.get();
        boolean refused = false;
        NotificationChannel k = a.getBoolean("app") ? m.getNotificationChannel(SHELL, user, app, id) : null;
        if (to != 0 && is(k, id) && k.getImportance() == q.getInt("from")) {
            try {
                if (k.getImportance() != to) {
                    k.setImportance(to);
                    m.updateNotificationChannelForPackage(app, uid, k);
                }
                if (q.getBoolean("unlock")) m.unlockNotificationChannel(app, uid, id);
            } catch (Exception | LinkageError e) {      // the phone has changed its rules: how it is now is read all the same
                refused = true;
                Log.w("CyberDrop", "pop: " + e.getClass().getSimpleName());
            }
            k = m.getNotificationChannel(SHELL, user, app, id);
        }
        boolean there = is(k, id);
        return a.put("there", there).put("refused", refused).put("held", there && (held(k) || clock(c, app, uid))).put("now", there ? k.getImportance() : 0).put("locked", there && (k.getUserLockedFields() & LOCKED) != 0).toString();
    }

    private static boolean is(NotificationChannel k, String id) { return k != null && id.equals(k.getId()) && !k.isDeleted(); }

    // ---- for the page

    /** So many kinds are in this state; of those we have changed only the ones that are still to be put back, or only the others. */
    static int count(Context c, int state, boolean back) {
        boolean runs = Extras.runs(c, Extras.POP);
        Set<String> apps = Extras.apps(c, PopOptions.APPS);
        int n = 0;
        for (PopBook.Kind k : known(c)) if (k.state == state && !k.gone && back(k, runs, apps) == back) n++;
        return n;
    }

    /** All that are without the phone's pop-up because of us. */
    static int lowered(Context c) { return count(c, PopBook.LOWERED, true) + count(c, PopBook.LOWERED, false); }

    /** To be put back: it is not ours any more, or something has rung in it. */
    private static boolean back(PopBook.Kind k, boolean runs, Set<String> apps) { return k.never || !runs || !apps.contains(k.app); }

    /** The kinds the owner has switched off himself and that are to be switched on again. */
    static List<PopBook.Kind> owed(Context c, List<PopBook.Kind> all) {
        boolean runs = Extras.runs(c, Extras.POP);
        Set<String> apps = Extras.apps(c, PopOptions.APPS);
        List<PopBook.Kind> l = new ArrayList<>();
        for (PopBook.Kind k : all) if (k.state == PopBook.HAND && !k.gone && back(k, runs, apps)) l.add(k);
        return l;
    }

    static String names(Context c, List<PopBook.Kind> all) {
        Set<String> names = new LinkedHashSet<>();
        for (PopBook.Kind k : all) names.add(name(c, k));
        return String.join(", ", names);
    }

    /** The chosen apps that keep the phone's own pop-up, whatever anybody does. */
    static String keep(Context c, List<PopBook.Kind> all) {
        Set<String> names = new LinkedHashSet<>();
        for (PopBook.Kind k : all) if (k.state == PopBook.HELD) names.add(label(c, k.app));
        return String.join(", ", names);
    }

    /** Everything back. What could not be done goes into left. */
    static void undo(Context c, List<String> left) {
        settle(c, true);
        left(c, left);
    }

    /** What is not put back yet, a sentence each. Only looks. */
    static void left(Context c, List<String> left) {
        int n = 0, gone = 0;
        String hand = "";
        try {
            List<PopBook.Kind> all = PopBook.read(c);
            for (PopBook.Kind k : all) if (k.state == PopBook.LOWERED) { if (k.gone) gone++; else n++; }
            hand = names(c, owed(c, all));
        } catch (IOException e) {
            left.add(c.getString(R.string.pop_undo_lost));
        }
        if (n > 0) left.add(c.getResources().getQuantityString(way.open() ? R.plurals.pop_undo_refused : R.plurals.pop_undo_shizuku, n, n));
        if (gone > 0) left.add(c.getResources().getQuantityString(R.plurals.pop_undo_gone, gone, gone));
        if (!hand.isEmpty()) left.add(c.getString(R.string.pop_undo_hand, hand));
    }

    /** "Messages: Chats", as the phone's settings call them. */
    static String name(Context c, PopBook.Kind k) {
        String app = label(c, k.app);
        return k.name.isEmpty() ? app : app + ": " + k.name;
    }

    static String label(Context c, String app) {
        try {
            return c.getPackageManager().getApplicationInfo(app, 0).loadLabel(c.getPackageManager()).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return app;
        }
    }
}
