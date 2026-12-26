package app.cyberdrop;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.session.MediaSession;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Turns one notification, as the system hands it to a listener, into a Note. Everything in it was written by some other app,
 * so every access may fail and none may take this app down. Not for the main thread: icons are loaded here.
 */
final class NoteReader {
    // flags without a public name at every level this app runs on
    private static final int JOB = 1 << 15, NO_DISMISS = 1 << 13, CAN_COLORIZE = 1 << 11, BUBBLE = 1 << 12;
    private static final int TEXT_MAX = 4000;
    /** Samsung's own fields for live notifications; only needed when the usual ones are empty. */
    private static final String LIVE = "android.ongoingActivityNoti.";
    private static long stamps;

    private final Context c;

    NoteReader(Context c) { this.c = c; }

    // ---- the pieces, each on its own

    private static String text(Bundle x, String key) {
        try {
            CharSequence s = x.getCharSequence(key);
            return s == null ? "" : clean(s);
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** Plain text: links, colours and pictures inside a text belong to the other app's design. */
    private static String clean(CharSequence s) {
        String t = s.length() > TEXT_MAX ? s.subSequence(0, TEXT_MAX).toString() : s.toString();
        return t.replace('\uFFFC', ' ').trim();
    }

    private static <T> T get(Bundle x, String key, Class<T> type) {
        try {
            return x.getParcelable(key, type);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean yes(Bundle x, String key) {
        try {
            return x.getBoolean(key);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static int number(Bundle x, String key) {
        try {
            return x.getInt(key);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static String first(String... all) {
        for (String s : all) if (s != null && !s.isEmpty()) return s;
        return "";
    }

    private static String style(Bundle x) {
        String t = text(x, Notification.EXTRA_TEMPLATE);
        return t.substring(t.lastIndexOf('$') + 1);
    }

    private static MediaSession.Token media(Notification n) {
        String t = style(n.extras);
        return t.equals("MediaStyle") || t.equals("DecoratedMediaCustomViewStyle") ? get(n.extras, Notification.EXTRA_MEDIA_SESSION, MediaSession.Token.class) : null;
    }

    // ---- what the phone's own dropdown would not show either

    static boolean hidden(StatusBarNotification s, Ranking r) {
        Notification n = s.getNotification();
        if (r.isSuspended()) return true;
        // One UI's system interface posts some for its own use, for example for the media chip; they have no content
        if ("com.android.systemui".equals(s.getPackageName())) {
            String t = text(n.extras, Notification.EXTRA_TITLE);
            if (t.equals("MediaOngoingActivity") || "MediaOngoingActivity".equals(n.getChannelId())) return true;
            if (t.isEmpty() && text(n.extras, Notification.EXTRA_TEXT).isEmpty() && n.contentView == null && n.bigContentView == null) return true;
        }
        Notification.BubbleMetadata b = n.getBubbleMetadata();
        if (b != null && b.isNotificationSuppressed()) return true;
        if ((r.getSuppressedVisualEffects() & NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST) == 0) return false;
        boolean loud = n.category != null && Set.of("call", "msg", "alarm", "event", "reminder").contains(n.category);
        return loud || (n.flags & (Notification.FLAG_FOREGROUND_SERVICE | JOB)) == 0 && media(n) == null;
    }

    /** Rings or wants the whole screen: the panel has to make way for it. */
    static boolean urgent(StatusBarNotification s) {
        Notification n = s.getNotification();
        return n.fullScreenIntent != null || style(n.extras).equals("CallStyle") && number(n.extras, Notification.EXTRA_CALL_TYPE) == 1;
    }

    /** For the extras. RINGS: a call or an alarm, which goes on until somebody does something about it. PAGE: something else that would like the whole screen. 0: neither, also a call that has been answered, which often keeps its page. */
    static final int PAGE = 1, RINGS = 2;

    static int loud(StatusBarNotification s) {
        Notification n = s.getNotification();
        boolean call = style(n.extras).equals("CallStyle");
        if (!urgent(s) || call && number(n.extras, Notification.EXTRA_CALL_TYPE) == 2) return 0;
        return call || Notification.CATEGORY_CALL.equals(n.category) || Notification.CATEGORY_ALARM.equals(n.category) ? RINGS : PAGE;
    }

    static int section(Note n, Ranking r) {
        if (n.media != null) return Note.MEDIA;
        if (n.call || n.colorized && r.getImportance() > NotificationManager.IMPORTANCE_MIN) return Note.ONGOING;
        if (r.isConversation()) return Note.PEOPLE;
        return r.getImportance() >= NotificationManager.IMPORTANCE_DEFAULT ? Note.ALERTING : Note.SILENT;
    }

    // ---- one notification

    Note read(StatusBarNotification s, Ranking r) {
        Notification n = s.getNotification();
        Bundle x = n.extras == null ? Bundle.EMPTY : n.extras;
        Note o = new Note();
        o.key = s.getKey();
        o.pkg = s.getPackageName();
        o.group = s.getGroupKey() == null ? o.key : s.getGroupKey();
        o.channel = n.getChannelId() == null ? "" : n.getChannelId();
        o.user = s.getUser().hashCode();
        o.stamp = ++stamps;
        o.summary = s.isGroup() && (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        o.app = app(s, x);
        String kind = style(x);

        o.title = text(x, Notification.EXTRA_TITLE);
        o.text = first(text(x, Notification.EXTRA_TEXT), text(x, Notification.EXTRA_BIG_TEXT));
        o.sub = first(text(x, Notification.EXTRA_SUB_TEXT), text(x, "android.shortCriticalText"), text(x, Notification.EXTRA_SUMMARY_TEXT));
        if (o.title.length() == 0 && o.text.length() == 0 && number(x, LIVE + "style") == 1) {
            o.title = text(x, LIVE + "primaryInfo");
            o.text = text(x, LIVE + "secondaryInfo");
        }
        String big = first(text(x, Notification.EXTRA_BIG_TEXT), o.text.toString());
        // a text that will not fit one line can be opened even if the app did not prepare for that
        if (!big.contentEquals(o.text) || big.length() > 44 || big.indexOf('\n') >= 0) o.big = big;
        try {
            CharSequence[] l = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (l != null) for (CharSequence t : l) if (!TextUtils.isEmpty(t) && o.lines.size() < 10) o.lines.add(clean(t));
        } catch (RuntimeException e) { /* no lines then */ }

        Icon face = null;
        if (kind.equals("MessagingStyle")) face = messages(o, x, r);
        o.conversation = r != null && r.isConversation();
        o.call = kind.equals("CallStyle");

        o.color = n.color == Notification.COLOR_DEFAULT ? 0 : n.color | 0xFF000000;
        o.colorized = o.color != 0 && yes(x, Notification.EXTRA_COLORIZED) && (n.flags & (CAN_COLORIZE | Notification.FLAG_FOREGROUND_SERVICE | JOB)) != 0;
        o.when = n.when != 0 ? n.when : s.getPostTime();
        o.showWhen = yes(x, Notification.EXTRA_SHOW_WHEN);
        o.chronometer = yes(x, Notification.EXTRA_SHOW_CHRONOMETER);
        o.countDown = yes(x, Notification.EXTRA_CHRONOMETER_COUNT_DOWN);
        progress(o, x, kind);
        if (kind.equals("MetricStyle")) metrics(o, x);

        o.media = media(n);
        o.custom = n.contentView;
        o.customBig = n.bigContentView;
        // Android 11 kept these two kinds in place, and a listener cannot remove the first anyway
        o.clearable = (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR | NO_DISMISS)) == 0;
        o.autoCancel = (n.flags & Notification.FLAG_AUTO_CANCEL) != 0 && (n.flags & (Notification.FLAG_FOREGROUND_SERVICE | BUBBLE | JOB)) == 0;
        o.open = n.contentIntent != null ? n.contentIntent : n.fullScreenIntent;
        actions(o, n, x);

        Context theirs = context(s);
        o.icon = load(theirs, n.getSmallIcon(), 0);
        if (o.media == null) {
            Icon large = face != null ? face : n.getLargeIcon();
            o.large = load(theirs, large, 256);
            o.largeRound = face != null || o.conversation || o.call;
            Icon p = get(x, Notification.EXTRA_PICTURE_ICON, Icon.class);
            Bitmap b = p != null ? null : get(x, Notification.EXTRA_PICTURE, Bitmap.class);
            o.picture = p != null ? load(theirs, p, 1440) : b != null ? small(new BitmapDrawable(c.getResources(), b), 1440) : null;
        }
        return o;
    }

    private String app(StatusBarNotification s, Bundle x) {
        PackageManager pm = c.getPackageManager();
        String name = text(x, "android.substName");
        if (!name.isEmpty()) return name;
        try {
            // travels with the notification, so it also names apps of another profile
            ApplicationInfo i = get(x, "android.appInfo", ApplicationInfo.class);
            return clean(pm.getApplicationLabel(i != null ? i : pm.getApplicationInfo(s.getPackageName(), 0)));
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return s.getPackageName();
        }
    }

    /** Fills in a chat; returns the picture of the person who wrote last. */
    private Icon messages(Note o, Bundle x, Ranking r) {
        Person self = get(x, Notification.EXTRA_MESSAGING_PERSON, Person.class);
        String me = first(self == null || self.getName() == null ? "" : clean(self.getName()), text(x, Notification.EXTRA_SELF_DISPLAY_NAME), c.getString(R.string.you));
        Icon face = get(x, Notification.EXTRA_CONVERSATION_ICON, Icon.class);
        boolean group = yes(x, Notification.EXTRA_IS_GROUP_CONVERSATION);
        try {
            Parcelable[] p = x.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable.class);
            if (p != null) for (Notification.MessagingStyle.Message m : Notification.MessagingStyle.Message.getMessagesFromBundleArray(p)) {
                Note.Message t = new Note.Message();
                Person who = m.getSenderPerson();
                t.who = who == null ? me : who.getName() == null ? "" : clean(who.getName());
                t.text = m.getText() == null ? "" : clean(m.getText());
                if (t.text.length() == 0) continue;
                o.messages.add(t);
                if (!group && who != null && who.getIcon() != null) face = who.getIcon();
            }
        } catch (RuntimeException e) { /* what was read so far stays */ }
        while (o.messages.size() > 12) o.messages.remove(0);
        String name = "";
        try {
            ShortcutInfo i = r == null ? null : r.getConversationShortcutInfo();
            if (i != null && i.getShortLabel() != null) name = clean(i.getShortLabel());
        } catch (RuntimeException e) { /* the title is enough */ }
        o.title = first(text(x, Notification.EXTRA_CONVERSATION_TITLE), group ? name : "", o.title.toString(), name);
        if (!o.messages.isEmpty()) {
            Note.Message last = o.messages.get(o.messages.size() - 1);
            o.text = group && last.who.length() > 0 ? last.who + ": " + last.text : last.text.toString();
            o.big = null;
            if (o.messages.size() == 1 && o.text.length() > 44) o.big = o.text;
        }
        return face;
    }

    private static void progress(Note o, Bundle x, String kind) {
        o.progress = number(x, Notification.EXTRA_PROGRESS);
        o.progressMax = number(x, Notification.EXTRA_PROGRESS_MAX);
        o.progressUnknown = yes(x, Notification.EXTRA_PROGRESS_INDETERMINATE);
        if (!kind.equals("ProgressStyle")) return;
        long sum = 0;
        try {
            List<Bundle> parts = x.getParcelableArrayList("android.progressSegments", Bundle.class);
            if (parts != null) for (Bundle b : parts) sum += Math.max(0, b.getInt("length"));
        } catch (RuntimeException e) { /* then it counts to 100 */ }
        o.progressMax = sum > 0 && sum < Integer.MAX_VALUE ? (int) sum : 100;
    }

    private static void actions(Note o, Notification n, Bundle x) {
        if (n.actions == null) return;
        for (Notification.Action a : n.actions) {
            // text hidden by the system arrives as an empty title
            if (a == null || a.actionIntent == null || a.isContextual() || TextUtils.isEmpty(a.title) || o.actions.size() >= 3) continue;
            Note.Action b = new Note.Action();
            b.title = clean(a.title);
            b.intent = a.actionIntent;
            b.inputs = a.getRemoteInputs();
            b.input = typed(b.intent, b.inputs);
            o.actions.add(b);
        }
        if (o.call && number(x, Notification.EXTRA_CALL_TYPE) == 1 && o.actions.size() > 1) {
            o.actions.get(0).color = Look.RED;
            o.actions.get(o.actions.size() - 1).color = 0xFF1DB954;
        }
    }

    /** The field that takes free text. With a fixed intent the text would be lost silently, so then there is none. */
    private static RemoteInput typed(PendingIntent p, RemoteInput[] all) {
        if (all == null || p.isImmutable()) return null;
        for (RemoteInput r : all) if (r.getAllowFreeFormInput()) return r;
        return null;
    }

    // ---- pictures

    private Context context(StatusBarNotification s) {
        try {
            return c.createPackageContext(s.getPackageName(), Context.CONTEXT_RESTRICTED);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return c;
        }
    }

    private Drawable load(Context theirs, Icon i, int limit) {
        if (i == null) return null;
        try {
            Drawable d = i.loadDrawable(theirs);
            return d == null || limit == 0 ? d : small(d, limit);
        } catch (Exception | OutOfMemoryError e) {      // a foreign address or resource can fail in any way
            return null;
        }
    }

    /** Android 17's timers, stopwatches and measurements: a list of labels and values. */
    private static void metrics(Note o, Bundle x) {
        try {
            List<Bundle> all = x.getParcelableArrayList("android.metrics", Bundle.class);
            if (all == null) return;
            StringBuilder s = new StringBuilder();
            for (Bundle m : all) {
                Bundle v = m.getBundle("value");
                if (v == null) continue;
                String t = "", unit = v.getString("unit", "");
                switch (v.getInt("_type")) {
                    case 1:
                        if (v.containsKey("pausedDuration")) {
                            t = android.text.format.DateUtils.formatElapsedTime(v.getLong("pausedDuration") / 1000);
                        } else if (!o.chronometer) {        // the first one that runs goes into the head line
                            o.chronometer = true;
                            o.countDown = v.getBoolean("countDown");
                            o.when = v.containsKey("zeroTime") ? v.getLong("zeroTime") : System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime() + v.getLong("zeroElapsedRealtime");
                        }
                        break;
                    case 2: t = java.time.LocalDate.ofEpochDay(v.getLong("value")).toString(); break;
                    case 3: t = java.time.LocalTime.ofSecondOfDay(v.getLong("value")).toString(); break;
                    case 5:
                        java.text.NumberFormat f = java.text.NumberFormat.getInstance();
                        f.setMaximumFractionDigits(v.getInt("maxDigits", 2));
                        t = f.format(v.getFloat("value"));
                        break;
                    default: t = String.valueOf(v.get("value"));
                }
                if (t.isEmpty()) continue;
                if (s.length() > 0) s.append(" \u00b7 ");
                String label = m.getString("label", "");
                s.append(label).append(label.isEmpty() ? "" : " ").append(t).append(unit.isEmpty() ? "" : " ").append(unit);
            }
            if (s.length() == 0) return;
            o.text = s;
            if (s.length() > 44) o.big = s;
        } catch (RuntimeException e) { /* then without */ }
    }

    /** Keeps big pictures from filling the memory. */
    private Drawable small(Drawable d, int limit) {
        if (!(d instanceof BitmapDrawable)) return d;
        Bitmap b = ((BitmapDrawable) d).getBitmap();
        if (b == null || b.isRecycled() || b.getWidth() <= 0 || b.getHeight() <= 0) return null;
        int most = Math.max(b.getWidth(), b.getHeight());
        if (most <= limit) return d;
        float k = limit / (float) most;
        try {
            return new BitmapDrawable(c.getResources(), Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true));
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    // ---- the list

    /** One row for several notifications of an app. The summary the app (or the system) made for them gives the head. */
    static Note group(Note head, List<Note> kids) {
        Note g = head.copy(), top = kids.get(0);
        g.children = new ArrayList<>(kids);
        if (g.icon == null) g.icon = top.icon;
        if (g.color == 0) g.color = top.color;
        g.actions = new ArrayList<>();
        g.messages = new ArrayList<>();
        g.lines = new ArrayList<>();
        g.big = null;
        g.picture = g.large = null;
        g.custom = g.customBig = null;
        g.progressMax = 0;
        g.progressUnknown = g.colorized = g.chronometer = false;
        g.stamp = head.stamp;
        for (Note k : kids) {
            g.stamp = g.stamp * 31 + k.stamp;
            g.section = Math.min(g.section, k.section);
            g.rank = Math.min(g.rank, k.rank);
            if (k.when > g.when) g.when = k.when;
            g.showWhen |= k.showWhen;
        }
        return g;
    }
}
