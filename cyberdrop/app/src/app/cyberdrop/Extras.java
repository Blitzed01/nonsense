package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.NotificationListenerService.RankingMap;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;

/**
 * The dropdown's side of the extras: which there are, their switches, what the ExtraService in its own process is told, and how to undo all of it.
 * While none is switched on, nothing of this runs. Main thread only, except where it says so.
 */
final class Extras {
    /** One extra as the switch and the settings page know it. Each has a small class of its own, so that nobody has to touch a common one. */
    abstract static class One {
        /** Also the key of its switch; all its options start with this and "_". */
        final String id;
        /** All its classes start with this; that is how an error finds its extra. */
        final String classes;
        final int name, text;
        /** Lives in the ExtraService's process and not in the dropdown's. */
        final boolean apart;
        /** False: not finished. It is shown nowhere and cannot be switched on. */
        boolean built;

        One(String id, String classes, int name, int text, boolean apart, boolean built) {
            this.id = id;
            this.classes = classes;
            this.name = name;
            this.text = text;
            this.apart = apart;
            this.built = built;
        }

        abstract Surface make();
        /** The sentence below its name. */
        int text(Context c) { return text; }
        /** What it cannot do without on the phone is there. Where that is missing for a minute it counts as switched off, see turned(). */
        boolean can(Context c) { return true; }
        /** Its rows below the switch, while it is on. */
        void options(ExtrasPage page, LinearLayout into) {}
        /**
         * What its Surface has to know besides its options, for example what the glass check has found out: under keys that start like those of its
         * options, and read there like them. Asked whenever the other process is told something, so only what is quick. Not for pop, which can look itself.
         */
        void more(Context c, Map<String, Object> into) {}
        /** At work: what it is still waiting for, one short line, or null. Asked every second while the page is open, so only what is quick. */
        String waits(Context c) { return null; }
        /** Not at work, but something it changed on the phone is not put back yet: what that is waiting for, one short line, or null. Asked as often. */
        String remains(Context c) { return null; }
        /**
         * It begins to work or no longer does: its switch, the app's own switch, two errors, the dropdown's service taken away (only pop needs that) or what can()
         * asks for; also when it happened while this process was not there. The place for what it changes on the phone outside this app. Main thread.
         */
        void turned(Context c, boolean on) {}
        /**
         * The way to the phone's shell is open: Shizuku was started or allowed, or was there when this process began. For what had to wait for it, so also when
         * it is switched off by now; only not if it was never used. Not on the main thread.
         */
        void helper(Context c) {}
        /** Puts back what it changed on the phone outside this app. Not on the main thread, may take a while. What could not be undone goes into left, a sentence each. */
        void undo(Context c, List<String> left) {}
    }

    static final One STRIP = new StripOptions(), CHARGE = new ChargeOptions(), VOLUME = new VolumeOptions(), EDGE = new EdgeOptions(), POP = new PopOptions();
    /** In the order of the page. */
    static final List<One> ALL = List.of(STRIP, CHARGE, VOLUME, EDGE, POP);

    /** Messages to the ExtraService and from it. What they are about stands in them, see Told.what. */
    static final String ORDER = "app.cyberdrop.EXTRA", REPORT = "app.cyberdrop.EXTRA_REPORT";
    static final String STATE = "state", OPEN = "open", LIGHT = "light", URGENT = "urgent", ASK = "ask", LEAVE = "leave", HELLO = "hello", HEALTH = "health", OUT = "out";
    /** Options of this class: the second service was put into the phone's list; the owner took it out there. */
    private static final String IN = "extras_in", LEFT = "extras_out";

    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Set with the first extra; as long as none was ever used, nothing here runs. */
    private static Context app;
    /** Set with the first extra that lives in the other process. */
    private static volatile Handler work;
    private static volatile Stage stage;    // for pop
    private static AccessibilityService host;
    private static boolean open, served, curing;
    /** A message rings or wants the whole screen. */
    static volatile boolean rings;
    private static String told;
    private static IBinder life;
    private static JSONObject health = new JSONObject();
    private static long since, cured = -1;
    /** So long the dropdown's service, or what an extra needs from the phone, may be away, as during an update, until what needs it counts as switched off. */
    private static final int AWAY = 60000;
    private static Runnable page = () -> {};

    private Extras() {}

    static One of(String id) {
        for (One o : ALL) if (o.id.equals(id)) return o;
        return null;
    }

    /** The look all extras draw in. The extras' process gets it with the state, ready made. */
    static Skin look(Context c) { return App.extra ? Told.here(c).look() : Looks.now(); }

    /** A list of apps the owner has chosen, as the page for that writes it; before he has: these. */
    static Set<String> apps(Context c, String key, String... before) {
        String s = Prefs.of(c).getString(key, null);
        Set<String> all = new LinkedHashSet<>(s == null ? Arrays.asList(before) : Arrays.asList(s.split(",")));
        all.remove("");
        return all;
    }

    // ---- switches

    static boolean any() {
        for (One o : ALL) if (o.built) return true;
        return false;
    }

    /** Its switch is on. */
    static boolean chosen(Context c, One o) { return o.built && Prefs.of(c).getBoolean(o.id, false); }

    /** It shall run. With the app switched off nothing does: then all is as if the app were not there. Any process. */
    static boolean wanted(Context c, One o) { return chosen(c, o) && Prefs.on(c); }

    /** Switched off after two errors, until the owner switches it on again. */
    static boolean broken(Context c, One o) {
        return chosen(c, o) && (o.apart ? Prefs.of(c).getInt(o.id + "_off", -1) == Prefs.of(c).getInt(o.id + "_turn", 0) : Faults.of(c).off(o.id));
    }

    static boolean works(Context c, One o) { return wanted(c, o) && !broken(c, o); }

    /** What turned() said last: whether what it changes on the phone shall be so. Any thread. */
    static boolean runs(Context c, One o) { return Prefs.of(c).getBoolean(o.id + Told.RUNS, false); }

    /** The second service is needed. */
    private static boolean needed(Context c) {
        for (One o : ALL) if (o.apart && works(c, o)) return true;
        return false;
    }

    static void on(Context c, String id, boolean v) {
        One o = of(id);
        if (o == null || v && !o.built) return;
        begin(c);
        SharedPreferences p = Prefs.of(c);
        SharedPreferences.Editor e = p.edit().putBoolean(id, v);
        if (v) e.putInt(id + "_turn", p.getInt(id + "_turn", 0) + 1).remove(id + "_off").remove(id + "_why").remove(LEFT);
        e.apply();
        Trail.add(id + ": switched " + (v ? "on" : "off"));
        turns(false);
        if (o.apart) serve(c);
        tell(c);
        if (o.apart) arrange(c);
        page.run();
    }

    // ---- start

    /** With the dropdown's process. */
    static void start(Context c) {
        boolean used = false, there = Prefs.of(c).getBoolean(IN, false);
        for (One o : ALL) {
            used |= used(c, o);
            there |= o.apart && chosen(c, o);
        }
        if (!used && !there) return;
        begin(c);
        Faults.of(c).left();
        cameOrWent();
        if (!there) return;
        serve(c);
        tell(c);
        arrange(c);
        check(c, BACK);
    }

    private static void begin(Context c) {
        if (app != null) return;
        app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        Prefs.of(app).registerOnSharedPreferenceChangeListener(changes);
        try {
            Shizuku.addBinderReceivedListenerSticky(Extras::helper);
            Shizuku.addRequestPermissionResultListener((code, result) -> helper());
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "Shizuku", e);
        }
    }

    /** It is switched on, or was once. */
    private static boolean used(Context c, One o) { return o.built && (chosen(c, o) || Prefs.of(c).contains(o.id + "_turn")); }

    /** Shizuku has come or given its answer, or our helper there took longer than anybody waited for it. */
    static void helper() {
        if (app == null || !Shell.ready()) return;
        for (One o : ALL) if (used(app, o)) Shell.later(() -> o.helper(app));
    }

    /** Tells each one that has begun to work or no longer does. What was told last is stored, so nothing is missed. late: what is away now stays away. */
    private static void turns(boolean late) {
        for (One o : ALL) {
            boolean v = works(app, o);
            if (v && (!o.apart && host == null || !o.can(app))) {
                if (!late) continue;
                v = false;
            }
            if (v == runs(app, o)) continue;
            Prefs.of(app).edit().putBoolean(o.id + Told.RUNS, v).apply();
            try {
                o.turned(app, v);
                if (!v && broken(app, o) && !Shell.ready()) said(o);
            } catch (RuntimeException | LinkageError e) {
                Log.w("CyberDrop", o.id, e);
            }
        }
    }

    /** It ended itself, and what it changed on the phone stays so until Shizuku runs. Nobody should find that out by missing messages. */
    private static void said(One o) {
        if (o.remains(app) != null) Toast.makeText(app, app.getString(R.string.x_broken_note, app.getString(o.name)), Toast.LENGTH_LONG).show();
    }

    private static final Runnable alone = () -> turns(true);

    /** The dropdown's service or the ear for the messages has come or gone, or this process has begun. What is away may be back in a moment: only after a minute is it sure. */
    static void cameOrWent() {
        main.removeCallbacks(alone);
        if (app == null) return;
        turns(false);
        main.postDelayed(alone, AWAY);
    }

    private static void serve(Context c) {
        if (work != null) return;
        HandlerThread t = new HandlerThread("extras");
        t.start();
        work = new Handler(t.getLooper());
        app.registerReceiver(reports, new IntentFilter(REPORT), Context.RECEIVER_NOT_EXPORTED);
    }

    /** All that the extras go by is among the options, so whoever changes one there has said it here too. */
    private static final SharedPreferences.OnSharedPreferenceChangeListener changes = (p, k) -> {
        if (k == null || Told.goes(k)) changed();
    };

    private static final Runnable news = () -> {
        turns(false);
        if (needed(app)) serve(app);
        tell(app);
        if (work != null && needed(app) != served) arrange(app);
        page.run();
    };

    /** Something the extras go by is another one: an option, the look; or one was switched off for an error that nobody here has heard of. Any thread. */
    static void changed() {
        if (app == null) return;
        main.removeCallbacks(news);
        main.post(news);
    }

    /** The DropService comes (null: goes). Pop-ups are its windows. */
    static void host(AccessibilityService s) {
        if (stage != null) stage.close();
        stage = null;
        host = s;
        if (s != null) pops(s);
        cameOrWent();
    }

    private static void pops(Context c) {
        if (host == null || !works(c, POP)) {
            if (stage != null) stage.close();
            stage = null;
            return;
        }
        if (stage == null) {
            begin(c);
            stage = new Stage(host, () -> {
                turns(false);
                page.run();
            });
            stage.dropdown(open);
        }
        stage.take();
    }

    // ---- what the other side is told

    /** Whenever a switch, an option or the look has changed: both sides go by it from now on. */
    static void tell(Context c) {
        pops(c);
        if (work == null) return;
        String s = Told.text(c, open);
        if (s.equals(told)) return;
        told = s;
        Context a = c.getApplicationContext();
        post(() -> {
            Told.write(a, s);
            Intent i = Told.message(a, ORDER, STATE).putExtra("state", s);
            Bundle b = new Bundle();
            b.putBinder("life", mine);
            a.sendBroadcast(i.putExtra("life", b));
        });
    }

    /** When this process ends, the other side notices by this and stops waiting for the dropdown to close. */
    private static final Binder mine = new Binder();

    /** On a thread of its own, one after the other: the finger on the dropdown must not wait for it. */
    private static void post(Runnable r) {
        work.post(() -> {
            try {
                r.run();
            } catch (RuntimeException e) {
                Log.w("CyberDrop", "extras", e);
            }
        });
    }

    private static void send(Context c, String what, String key, boolean v) {
        Context a = c.getApplicationContext();
        post(() -> a.sendBroadcast(Told.message(a, ORDER, what).putExtra(key, v)));
    }

    /** Our dropdown starts to show, or is gone. */
    static void dropdown(Context c, boolean v) {
        if (open == v) return;
        open = v;
        if (stage != null) stage.dropdown(v);
        if (work != null && needed(c)) send(c, OPEN, OPEN, v);
    }

    static void event(AccessibilityEvent e) {
        if (stage == null) return;
        try {
            stage.event(e);
        } catch (RuntimeException | LinkageError x) {
            Log.w("CyberDrop", "extras", x);
        }
    }

    // ---- what the other side says

    private static final BroadcastReceiver reports = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String what = Told.what(c, i);
            if (what.equals(OUT)) {
                // it was taken out of the phone's list while the switches here say otherwise: the owner's doing, so it stays out until he switches something on here
                life = null;
                if (curing || !needed(c) || Setup.listed(c, Setup.extra(c))) return;
                Prefs.of(c).edit().putBoolean(LEFT, true).apply();
                Trail.add("extras: switched off in the phone's settings");
                page.run();
                return;
            }
            if (!what.equals(HELLO) && !what.equals(HEALTH)) return;
            Bundle b = i.getBundleExtra("life");
            living(c, b == null ? null : b.getBinder("life"));
            try {
                health = new JSONObject(String.valueOf(i.getStringExtra("health")));
                JSONObject off = health.getJSONObject("off");
                SharedPreferences.Editor e = Prefs.of(c).edit();
                boolean news = false;
                for (One o : ALL) if (o.apart && off.has(o.id) && !broken(c, o)) {
                    news = true;
                    e.putInt(o.id + "_off", off.getJSONObject(o.id).getInt("off")).putString(o.id + "_why", off.getJSONObject(o.id).getString("why"));
                }
                if (news) {
                    e.apply();
                    arrange(c);
                }
            } catch (JSONException e) {
                Trail.add("extras: report not understood, " + e);
            }
            if (what.equals(HELLO)) {
                Trail.add("extras: service on");
                Prefs.of(c).edit().remove(LEFT).apply();            // should the owner have taken it out, he has put it back himself
                told = null;
                tell(c);
                if (!needed(c)) arrange(c);         // it was away when it should have gone
            }
            page.run();
        }
    };

    private static void living(Context c, IBinder b) {
        if (b == null || b == life) return;
        life = b;
        try {
            b.linkToDeath(() -> main.post(() -> {
                if (life != b) return;
                life = null;
                since = SystemClock.elapsedRealtime();
                Trail.add("extras: service gone");
                if (needed(c)) check(c, BACK);
                page.run();
            }), 0);
        } catch (RemoteException e) {
            life = null;
        }
    }

    static boolean alive() { return life != null && life.isBinderAlive(); }

    // ---- the entry in the phone's list of accessibility services

    private static void arrange(Context c) {
        since = SystemClock.elapsedRealtime();
        served = needed(c);
        Context a = c.getApplicationContext();
        work.removeCallbacksAndMessages("arrange");
        work.postAtTime(() -> arrange(a, 0), "arrange", SystemClock.uptimeMillis());
    }

    /** The right to write the phone's settings may have come just now. Of an extra that was switched on before that there is no entry yet. */
    static void allowed(Context c) { if (work != null && !curing && needed(c) && Setup.secure(c) && !Setup.listed(c, Setup.extra(c))) arrange(c); }

    private static void again(Context c, int round, int ms) { work.postAtTime(() -> arrange(c, round), "arrange", SystemClock.uptimeMillis() + ms); }

    /**
     * Worker thread. Puts the service into the phone's list while an extra needs it, and takes it out afterwards.
     * The phone reads anew which services there are a second after one was enabled, ten seconds in the minute after a start. An entry it does not know
     * yet it throws out again and writes all the others back in an order of its own. So the entry comes only when the phone knows the service, and
     * goes before the service does.
     */
    private static void arrange(Context c, int round) {
        ComponentName me = Setup.extra(c);
        PackageManager m = c.getPackageManager();
        boolean there = m.getComponentEnabledSetting(me) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        if (needed(c)) {
            if (Prefs.of(c).getBoolean(LEFT, false)) return;
            if (!there) {
                Prefs.of(c).edit().putBoolean(IN, true).commit();
                m.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
            }
            if (!known(c, me)) {
                if (round < 60) again(c, round + 1, 500); else Trail.add("extras: the phone does not know the service");
            } else if (!Setup.listed(c, me) && Setup.secure(c)) {
                Trail.add("extras: entry " + (Setup.list(c, me, true) ? "in" : "refused"));
                main.post(() -> check(c, 12000));
            }
            return;
        }
        if (Setup.listed(c, me)) {
            boolean out = Setup.list(c, me, false);
            Trail.add("extras: entry " + (out ? "out" : "stays, not allowed to change it"));
            if (!out && round == 0) send(c, LEAVE, LEAVE, true);        // the service itself may always take itself out
            if (out || round == 0) again(c, 1, 2500);
        } else if (there && round == 0) {
            again(c, 1, 2500);                          // the phone has to see the entry go first
        } else if (there) {
            m.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
            Prefs.of(c).edit().remove(IN).commit();
            main.post(() -> rest(c));
        } else {
            main.post(() -> rest(c));
        }
    }

    /** The second service is gone, so what serves it here goes as well. */
    private static void rest(Context c) {
        if (work == null || needed(c) || Prefs.of(c).getBoolean(IN, false)) return;
        app.unregisterReceiver(reports);
        post(() -> {
            Told.forget(app);
            Looper.myLooper().quit();
        });
        work = null;
        told = null;
        curing = false;
    }

    private static boolean known(Context c, ComponentName me) {
        for (AccessibilityServiceInfo i : c.getSystemService(AccessibilityManager.class).getInstalledAccessibilityServiceList()) if (me.equals(i.getComponentName())) return true;
        return false;
    }

    /**
     * So long the phone may take to bring the second service back by itself, ms. After each end soon after the last one it waits four times as long as before: one second,
     * four, sixteen, or with little memory ten, forty, a hundred and sixty. Whoever takes the entry out and puts it in meanwhile has two of them on some phones, and
     * neither works.
     */
    private static final int BACK = 200000;

    /** On the list and still not there: the phone set it aside after errors. It has to see the entry go and come back. Not more than once in ten minutes. */
    private static void check(Context c, int ms) {
        main.removeCallbacksAndMessages("check");       // the time counts from the last end
        main.postDelayed(() -> {
            if (alive() || !needed(c) || !Setup.secure(c) || !Setup.listed(c, Setup.extra(c)) || cured >= 0 && SystemClock.elapsedRealtime() - cured < 600000) return;
            cured = SystemClock.elapsedRealtime();
            Trail.add("extras: not there, entry goes out and in");
            curing = true;              // what the service says meanwhile is not the owner's doing
            post(() -> Setup.list(c, Setup.extra(c), false));
            work.postDelayed(() -> {
                if (needed(c)) Setup.list(c, Setup.extra(c), true);
                main.postDelayed(() -> curing = false, 1000);
            }, 1200);
        }, "check", ms);
    }

    // ---- a message arrives

    /** What counts of a message for the edge light. Nothing of what it says, and no look at the phone: so a table can test the rule. */
    static final class Came {
        String app = "";
        int importance, alerts;
        /** A new version of one that was there; only its first version makes a sound; the phone has just made a sound or buzzed for it; its kind has a sound or buzzes. */
        boolean known, once, heard, sounds;
        boolean ongoing, child, summary, held, rings;
        /** The phone is on silent. */
        boolean mute;
    }

    /** The edges light up for what the phone would call for: once per message, not for what goes on, belongs to a call, is silent or held back. */
    static boolean lights(Came m, Set<String> without) {
        if (without.contains(m.app) || m.importance < 3 || m.held || m.ongoing || m.rings) return false;
        // within a bundle only one of the two calls: its messages or its head
        if (m.child && m.alerts == Notification.GROUP_ALERT_SUMMARY || m.summary && m.alerts == Notification.GROUP_ALERT_CHILDREN) return false;
        return !m.known || m.heard || m.mute && !m.once && m.sounds;
    }

    private static long lit = -60000;

    /** The NoteService's worker thread, for every message. known: it is a new version of one that was there. */
    static void arrived(Context c, StatusBarNotification s, RankingMap map, boolean known, Note note) {
        try {
            boolean edge = work != null && works(c, EDGE), pop = stage != null;
            if (s.getPackageName().equals(c.getPackageName()) || work == null && !pop) return;
            if (edge) {
                Came m = came(c, s, map, known);
                long now = SystemClock.elapsedRealtime();
                if (lights(m, EdgeOptions.without(c)) && now - lit >= EdgeOptions.gap(c)) {
                    lit = now;
                    send(c, LIGHT, "locked", c.getSystemService(KeyguardManager.class).isKeyguardLocked());
                }
            }
            Ranking r = new Ranking();
            if (pop && note != null && map != null && map.getRanking(s.getKey(), r)) {
                Note n = note.copy();
                main.post(() -> { if (stage != null) stage.arrived(s, r, n, known); });
            }
        } catch (RuntimeException | LinkageError e) {       // an extra must not cost the dropdown its messages
            Log.w("CyberDrop", "extras", e);
        }
    }

    /** From the NoteService: a message rings or wants the whole screen, or the last one that did is gone. */
    static void rings(Context c, boolean on) {
        rings = on;
        if (work != null && needed(c)) send(c, URGENT, URGENT, on);
        if (stage != null) stage.urgent(on);
    }

    /** This message is no longer there. Any thread. */
    static void withdrawn(String key) { if (stage != null) main.post(() -> { if (stage != null) stage.withdrawn(key); }); }

    private static Came came(Context c, StatusBarNotification s, RankingMap map, boolean known) {
        Came m = new Came();
        Notification n = s.getNotification();
        Ranking r = new Ranking();
        if (map == null || !map.getRanking(s.getKey(), r)) return m;
        NotificationChannel k = r.getChannel();
        m.app = s.getPackageName();
        m.importance = r.getImportance();
        m.alerts = n.getGroupAlertBehavior();
        m.known = known;
        m.once = (n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0;
        m.heard = System.currentTimeMillis() - r.getLastAudiblyAlertedMillis() < 3000;
        m.sounds = k != null && (k.getSound() != null || k.shouldVibrate());
        m.ongoing = s.isOngoing() || (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0 || Notification.CATEGORY_TRANSPORT.equals(n.category);
        m.summary = n.isGroupSummary();
        m.child = n.isGroupChild();
        m.held = !r.matchesInterruptionFilter() || r.isSuspended();
        m.rings = NoteReader.urgent(s);
        m.mute = c.getSystemService(AudioManager.class).getRingerMode() == AudioManager.RINGER_MODE_SILENT;
        return m;
    }

    // ---- for the settings page

    /** Who wants to know when something here has changed; called on the main thread. */
    static void onChange(Runnable r) { page = r; }

    /** The ExtraService says how it is; the answer comes through onChange. */
    static void ask(Context c) { if (work != null) send(c, ASK, ASK, true); }

    static String why(Context c, One o) { return o.apart ? Prefs.of(c).getString(o.id + "_why", "") : Faults.of(c).why(o.id); }

    /** How it is with one. */
    static final class Now {
        /** Null: it is switched off, and that is all. */
        String text;
        boolean good, broken;
        /** What the owner has to do in the phone's accessibility settings, or null. It is one step for all of them. */
        String hand;
    }

    static Now now(Context c, One o) {
        Now n = new Now();
        String waits = null, rest = null;
        try {
            if (works(c, o)) waits = o.waits(c); else rest = o.remains(c);
        } catch (RuntimeException | LinkageError e) {       // the page and its switches must stay
            Log.w("CyberDrop", o.id, e);
        }
        if (chosen(c, o)) how(c, o, n, waits);
        if (rest != null) n.text = n.text == null ? rest : n.text + "\n" + rest;
        return n;
    }

    /** It is switched on: is it there, and if not, why? */
    private static void how(Context c, One o, Now n, String waits) {
        n.broken = broken(c, o);
        boolean slow = SystemClock.elapsedRealtime() - since > BACK + 15000;           // before that this app has not yet done what it can do itself, see check()
        if (n.broken) n.text = c.getString(R.string.x_broken);
        else if (!Prefs.on(c) || !o.apart && host == null) n.text = c.getString(R.string.x_dropdown);
        else if (waits != null) n.text = waits;
        else if (!o.apart) n.text = c.getString(R.string.x_on);
        else if (alive()) n.text = c.getString(R.string.x_on);
        else if (Prefs.of(c).getBoolean(LEFT, false)) n.hand = c.getString(R.string.x_out);
        else if (!Setup.secure(c) && !Setup.listed(c, Setup.extra(c))) n.hand = c.getString(R.string.x_hand);
        else n.text = c.getString(slow ? R.string.x_late : R.string.x_starting);
        if (n.hand != null) n.text = c.getString(R.string.x_above);
        n.good = n.text.equals(c.getString(R.string.x_on));
        String route = !n.good ? null : o.apart ? health.optJSONObject("routes") == null ? null : health.optJSONObject("routes").optString(o.id, null) : stage == null ? null : stage.routes().get(o.id);
        if (route != null) n.text += ", " + route;
    }

    /** For the report the owner can copy. */
    static String report(Context c) {
        if (app == null) return "extras: none";
        ask(c);             // too late for this one, but the next has it fresh
        StringBuilder s = new StringBuilder("extras:");
        for (One o : ALL) if (chosen(c, o)) s.append(' ').append(o.id).append(broken(c, o) ? " (off: " + why(c, o) + ")" : "");
        s.append(", service ").append(alive() ? "there" : "not there").append(", entry ").append(Setup.listed(c, Setup.extra(c)) ? "in" : "out");
        if (stage != null) s.append("\n").append(stage.now());
        return s.append("\n").append(health.optString("now")).append("\n").append(health.optString("trail")).toString();
    }

    // ---- undoing all of it

    /** Everything the extras changed on the phone goes back. The answer comes on the main thread: what could not be undone, a sentence each. */
    static void undoEverything(Context c, Consumer<List<String>> done) {
        Context a = c.getApplicationContext();
        for (One o : ALL) if (Prefs.of(a).getBoolean(o.id, false)) on(a, o.id, false);
        begin(a);
        serve(a);
        arrange(a);
        Shell.later(() -> {
            List<String> left = new ArrayList<>();
            for (One o : ALL) {
                try {
                    o.undo(a, left);
                } catch (RuntimeException | LinkageError e) {
                    Log.w("CyberDrop", o.id, e);
                    left.add(a.getString(o.name) + ": " + e.getClass().getSimpleName());
                }
            }
            for (int i = 0; i < 10 && Setup.listed(a, Setup.extra(a)) && !Setup.list(a, Setup.extra(a), false); i++) SystemClock.sleep(200);       // arrange() has asked the service to go by itself
            main.post(() -> {
                for (String s : left(a)) if (!left.contains(s)) left.add(s);
                Trail.add("extras: undone" + (left.isEmpty() ? "" : ", not " + left.size() + " things"));
                done.accept(left);
            });
        });
    }

    /** What the extras changed on the phone and nobody has put back yet, a sentence each. Only looks. */
    static List<String> left(Context c) {
        List<String> left = new ArrayList<>();
        PopChannels.left(c, left);
        if (StripRight.lent(c)) left.add(c.getString(R.string.undo_rights));
        if (Setup.listed(c, Setup.extra(c))) left.add(c.getString(R.string.undo_entry));
        return left;
    }

}
