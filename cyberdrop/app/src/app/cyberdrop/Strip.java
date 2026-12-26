package app.cyberdrop;

import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.WindowInsets;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The status bar as glass: an app no longer ends in a hard line below the clock. A strip above the app and below the clock, from the upper edge of the screen to a little
 * below the status bar, and only over apps the owner has chosen. While it stands nothing of this runs.
 *
 * There are three ways to put it there, see StripOptions. The kind the other extras use lies above the clock and would blur that as well.
 */
final class Strip extends Surface {
    /** So long the app has to be in front before it comes; then its way in and out, ms. */
    private static final int SETTLE = 160, IN = 180, OUT = 80;
    /** So long no app at all may be on the screen until that counts: the phone is only changing over. */
    private static final int GAP = 300;
    /** So long a small window at the top may keep back whose it is, until it counts as another app's. */
    private static final int WORD = 300;
    /** Between two looks at the same page. More and more while nothing comes of it: up to the second where only the strength depends on it, up to the third while nothing can be known. */
    private static final int REST = 2000, SELDOM = 10000, RARE = 60000;
    /** When the phone said "not now"; so long an answer may take; so long the phone may take to hang it onto the app; and then to draw it. */
    private static final int AGAIN = 400, ANSWER = 900, HANGS = 300, DRAWS = 500;
    /** The list of windows is looked at so much later at most (see Stage). */
    private static final int LATE = 120;
    /** So long a card may still slide after the list of windows has got or lost it: ours a quarter of a second, the phone's own longer. */
    private static final int FLIES = 600;
    /** Where the phone is known to say nothing about that: two pictures, or the app is asked, which has at most five seconds; so often it is hung on once more by itself if the app did not have it, and so often altogether. */
    private static final int TWO = 17, APP = 5500, TIMES = 3, MOST = 12;
    /** So much of it stays over an app that draws behind the clock itself: a soft veil. */
    private static final float VEIL = .4f;
    /** With the title kept sharp the glass has run out so far below the status bar, pixels of a screen 1440 wide. */
    private static final int SHORT = 40;
    /** Android lets touches through to an app only below a plain window that is no denser than this. */
    private static final float PALE = .8f;
    /** The phone's own hints (toasts) are listed among the windows of apps. */
    private static final String PHONE = "com.android.systemui";

    /** Which app a window belongs to. */
    private final Map<Integer, String> names = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, String> e) { return size() > 40; }
    };
    /** Since when there are small windows at the top that have not said whose they are. */
    private final Map<Integer, Long> met = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, Long> e) { return size() > 20; }
    };
    /** What was seen of each app the last time; forgotten with this object. */
    private final Map<String, StripSight> seen = new HashMap<>();
    private Set<String> apps = Set.of();

    /** The app it shall stand over and its window; null: none now. empty: there is no app on the screen at all. */
    private String app;
    private int window = -1;
    private boolean empty;
    /** That window lies below a dialog or a menu of its own app, which may darken it: nobody looks at its colour meanwhile. */
    private boolean covered;
    /** A card lies over the strip's place, our own pop-up or the phone's; and when the last one came or went. One that begins to go takes no touches any more, so the list has lost it by then. */
    private boolean card;
    private long flies = -FLIES;

    /** What is there: a StripView in a window of its own or a StripHang; null: nothing. */
    private Object shown;
    private StripView view;
    /** In which way it is there; the window it hangs on or was last seen over. */
    private int way, over = -1, turn;
    private boolean leaves, opening;
    /** Its window was away for a moment: when that comes back it can have a new surface, and the strip still hangs on the old one. */
    private boolean lost;
    /** Such a moment has just begun: a window of its app fills the screen and has not said yet what it is. */
    private boolean waiting;
    /** The window that came to the front last, as the phone said it, and when somebody else's did: up to LATE before the list of windows says so. */
    private int newest = -1;
    private long other = -LATE;
    /** Its coming is on the way; the window for which it has come, or for which nothing was to be done. */
    private boolean waits;
    private int came = -1;
    /** How often in a row the phone would not hang it on. */
    private int refused;
    /** How often in a row the phone let it be made in this way and then drew nothing. */
    private final int[] blanks = new int[StripOptions.PLAIN + 1];
    private final StripHang.Phone hook = StripHang.phone.get();

    /** Which windows of the chosen apps are pages, and not a sheet or a dialog over one: a page is an activity, and the app has said so. */
    private final Map<Integer, Boolean> pages = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, Boolean> e) { return size() > 40; }
    };
    /** Over a sheet that fills the screen there is a strip of its own. The one on the page below it stays meanwhile and is darkened along with that page; so nothing goes and comes, neither when the sheet comes nor when it goes. */
    private StripHang under;
    private StripSight sight;
    private int below = -1, sheet = -1;
    private StripHang.Phone second;
    /** When a page was last looked at, and in which window; how long until the next time; a next look is due; an answer is still to come; how often in a row there was none. */
    private long looked = -REST;
    private int at = -1, rest = REST;
    private boolean due, asks;
    private int blind;
    private String last;

    private final Runnable come = this::come, gap = this::gap, sees = this::look, mute = () -> answer(at, null), arrives = this::arrives, drawn = this::drawn;

    @Override boolean follows() { return true; }
    /** It covers nothing, so a call is no reason to go. */
    @Override int where() { return CALL; }

    /** The look, an option, the blur, or a right has come: made anew, if it is there. */
    @Override void skin(Skin s) {
        apps = Extras.apps(context(), StripOptions.APPS, StripOptions.FIRST);
        anew();
    }

    @Override void start() {
        listen(false, i -> anew(), PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        if (front() != null) names.put(window(), front());          // after an error: the app that is there says nothing new
        plan();
    }

    @Override void stop() {
        hook.end();
        if (second != null) second.end();
    }

    private void anew() {
        came = -1;
        if (shown == null) drop();
        if (shown != null && !leaves) bye(); else later(0, this::plan);
    }

    // ---- over which app

    @Override void event(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        if (e.getWindowId() != -1) {
            names.put(e.getWindowId(), e.getPackageName().toString());
            newest = e.getWindowId();
            if (apps.contains(names.get(newest)) && !Boolean.TRUE.equals(pages.get(newest))) pages.put(newest, page(names.get(newest), e.getClassName()));
            if (newest != window && !names.get(newest).equals(app)) other = now();
            if (newest != over) lost = true;          // somebody else came to the front: that can be over again before the list of windows is looked at
        }
        if (e.getPackageName().toString().equals(app) && (e.getWindowId() == window || e.getWindowId() == -1)) news();          // another page of it perhaps, in another colour
    }

    private boolean page(String app, CharSequence name) {
        if (name == null) return true;
        try {
            context().getPackageManager().getActivityInfo(new ComponentName(app, name.toString()), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    @Override void front(String app, int window) { if (app != null) names.put(window, app); }

    @Override void windows(List<AccessibilityWindowInfo> all) {
        int before = window;
        find(all);
        if (app == null) {
            cancel(come);
            waits = false;
            came = -1;
            if (shown == null && !empty) drop();
            if (shown == null && under == null || leaves) return;
            cancel(gap);
            lost = true;
            if (empty) later(GAP, gap); else bye();
            return;
        }
        cancel(gap);
        if (window != before) {         // another page, and what is known of the last one says nothing about its colour
            blind = 0;
            rest = REST;
            due = false;
            cancel(sees);
        }
        if (under != null && !leaves && window == below) up();
        else if (shown == null && window != sheet) drop();
        if (shown == null && came != window) {
            if (!waits || window != before) {
                waits = true;
                cancel(come);
                later(SETTLE, come);
            }
        } else if (shown == null) {
            news();             // it was not to be then; perhaps now
        } else if (!leaves && way == StripOptions.HUNG && over != window) {
            if (!lies()) bye();              // that one goes with its window, and this one gets its own
        } else if (!leaves) {
            boolean other = over != window;
            over = window;
            if (shown instanceof StripHang k && (lost && !waiting || k.astray && k.asked > TIMES && k.asked < MOST)) again(k);
            lost = waiting;
            news();             // the app may paint its strip in another colour now, or none
            if (!other) return;
            if (!view.glass() && sight() == null) bye(); else fits();          // glass stays as it is, so nothing flashes. Only a colour that is not known has to go
        }
    }

    private void gap() { if ((shown != null || under != null) && !leaves && app == null) bye(); }

    /** A sheet has come over the page, as wide and high as that: the strip there stays, and another one comes over the sheet. */
    private boolean lies() {
        if (under != null || pages.getOrDefault(window, true) || !(shown instanceof StripHang k) || !k.in || k.astray || view.on() < goal()) return false;
        under = k;
        sight = seen.get(app);
        below = over;
        sheet = window;
        forget();
        come();
        return true;
    }

    /** The sheet has gone and its strip with it: that of the page is there. */
    private void up() {
        Object top = shown;
        forget();
        shown = under;
        view = under.view;
        way = StripOptions.HUNG;
        over = came = below;
        under = null;
        if (sight != null) seen.put(app, sight);            // what was found out meanwhile is said of the sheet
        waits = false;
        cancel(come);
        lost = true;
        if (top != null) hide(top);
    }

    /** What is shown is not what counts any more. */
    private void forget() {
        turn++;
        shown = null;
        view = null;
        over = came = -1;
        cancel(arrives);
        cancel(drawn);
    }

    /** The page below the sheet is no longer there either. */
    private void drop() { if (under != null) hide(under); }

    /**
     * The uppermost app that fills the screen. A window of another app above it, over the strip's place, is a reason to go; one of its own, a dialog or a menu, is none,
     * nor is the keyboard.
     */
    private void find(List<AccessibilityWindowInfo> all) {
        app = null;
        window = -1;
        empty = true;
        covered = waiting = false;
        boolean had = card;
        card = card(all);
        if (card != had) flies = now();
        if (had && !card && shown == null) at = -1;         // what was seen through it says nothing
        if (wide() || screen().isEmpty()) {
            empty = false;
            return;
        }
        Rect r = new Rect();
        int deep = height();
        List<AccessibilityWindowInfo> above = new ArrayList<>(), small = new ArrayList<>();
        for (AccessibilityWindowInfo w : all) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || w.isInPictureInPictureMode()) continue;
            empty = false;
            w.getBoundsInScreen(r);
            if (!r.contains(screen())) {
                small.add(w);
                if (r.top < screen().top + deep) above.add(w);
                continue;
            }
            String n = names.get(w.getId()), was = names.get(over);
            if (was != null && shown != null && !leaves && way == StripOptions.HUNG && barSeen() && (n == null ? !foreign(w, was, over) : n.equals(was) && untold(w.getId()))) {
                app = was;          // the list was faster than the word whose window it is, or what kind of one: what is there hangs on its page and can wait for that
                window = over;
                covered = waiting = true;
                return;
            }
            if (n == null || !apps.contains(n) || !barSeen()) return;
            for (AccessibilityWindowInfo i : above) if (foreign(i, n, w.getId())) return;
            app = n;
            window = w.getId();
            return;
        }
        String n = names.get(over);
        if (shown == null || leaves || way != StripOptions.HUNG || n == null || !barSeen() || !only(n, small)) return;
        app = n;
        window = over;
        covered = true;
    }

    /** Of our own pop-up only the glass is listed, and that begins below the status bar; but its shadow lies over the end of it, and it comes and goes over the upper edge. */
    private boolean card(List<AccessibilityWindowInfo> all) {
        Rect r = new Rect();
        for (AccessibilityWindowInfo w : all) {
            w.getBoundsInScreen(r);
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || w.isInPictureInPictureMode()) {
                if ("Cyber Dropdown pop".contentEquals(String.valueOf(w.getTitle()))) return true;
                if (r.top < screen().top + bar() && r.bottom > screen().top + 2 * bar() && r.width() > screen().width() / 2) return true;
            } else if (r.contains(screen())) return false;
        }
        return false;
    }

    /**
     * There are small windows, and all of them belong to the app n. The phone leaves out of its list what lies below a dialog or a menu of the same app: then the page
     * the strip hangs on is still there, and the strip is darkened and covered along with it.
     */
    private boolean only(String n, List<AccessibilityWindowInfo> small) {
        boolean any = false;
        for (AccessibilityWindowInfo w : small) {
            if (w.getId() == over || foreign(w, n, over)) return false;         // the page itself is small now, or another app is there
            any |= !PHONE.equals(names.get(w.getId()));
        }
        return any;
    }

    /** The chosen app has not said yet whether this is a page or a sheet. It does so in a moment, or never. */
    private boolean untold(int id) {
        if (id == over || pages.containsKey(id)) return false;
        Long since = met.get(id);
        if (since == null) {
            met.put(id, now());
            later(WORD, this::plan);
        }
        return since == null || now() - since < WORD;
    }

    /**
     * A small window above the app n belongs to somebody else. Menus and hints never say whose they are, and a dialog may say so a moment after it is there. So the phone is
     * asked what the window hangs on, then the window itself for its name and nothing else; until that is known, what is there stays, and what is not there waits.
     */
    private boolean foreign(AccessibilityWindowInfo w, String n, int below) {
        int id = w.getId();
        String m = names.get(id);
        if (m != null) return !m.equals(n) && !m.equals(PHONE);
        Long since = met.get(id);
        if (since != null) return shown == null || now() - since >= WORD;
        AccessibilityWindowInfo p = w.getParent();
        for (int i = 0; p != null && i < 4; i++, p = p.getParent()) if (p.getId() == below || n.equals(names.get(p.getId()))) {
            names.put(id, n);
            return false;
        }
        met.put(id, now());
        later(WORD, this::plan);
        slow(() -> {
            String a = null;
            try {
                AccessibilityNodeInfo r = w.getRoot(0);
                if (r != null && r.getPackageName() != null) a = r.getPackageName().toString();
            } catch (RuntimeException e) { /* it is gone already, or does not answer */ }
            String name = a;
            if (name != null) later(0, () -> { if (names.putIfAbsent(id, name) == null) plan(); });
        });
        return shown == null;
    }

    /** What is so now, not what was said last. */
    private void plan() { if (free()) windows(service().getWindows()); }

    @Override void screen(boolean on) {
        refused = 0;
        Arrays.fill(blanks, 0);
        came = -1;
        if (on) later(0, this::plan);
    }
    @Override void lock(boolean locked) { if (!locked) later(0, this::plan); }
    @Override void call(int state) { later(0, this::plan); }
    @Override void dropdown(boolean open) { if (!open) later(0, this::plan); }
    @Override void turned() { later(0, this::plan); }

    // ---- there and away

    private float strength() { return skin().share(Skin.STRIP); }
    /** The phone's live blur is there and moves along, for this stands for hours, and it can run out softly to one side; not while the phone saves power. */
    private boolean glass() { return live() && !frozen() && SemBlur.hasGradient() && !SemBlur.saving(context()) && known(StripOptions.WAY, -1) != 0; }
    private boolean frozen() { return SemBlur.FROZE.equals(SemBlur.off(context())); }
    /** Of the whole strip, and not a pixel more: the phone works on all of it in every picture. The blur takes in what lies around it all the same (measured on this phone). */
    private int height() {
        int down = Math.max(skin().get(Skin.FADE), 1);
        return bar() + Math.round((options().getBoolean(StripOptions.TITLE, false) ? Math.min(down, SHORT) : down) * fine());
    }
    private int known(String key, int or) { return options().getInt(key, or); }

    private void come() {
        waits = false;
        if (shown != null || !free()) return;
        find(service().getWindows());
        came = window;
        if (app == null || strength() <= 0 || bar() <= 0) return;
        boolean glass = glass(), fresh = window == at && now() - looked < REST;
        StripSight s = sight();
        if (!fresh) look();                                 // asked before it is there, so it is not in the picture
        if (glass || s != null && s.own) open(glass);       // else with the answer: no colour is better than a wrong one
        if (fresh) news();
    }

    private void open(boolean glass) {
        StripSight s = seen.get(app);
        int h = height(), w = screen().width();
        opening = true;
        for (int i : ways()) {
            StripView v = new StripView(context(), glass, strength(), fine(), bar(), s == null ? 0 : s.color);
            v.setOnApplyWindowInsetsListener((x, in) -> {
                if (!in.isVisible(WindowInsets.Type.statusBars())) later(0, this::plan);            // full screen begins: this is faster than the phone's word about its windows
                return in;
            });
            LayoutParams p = small(0, 0, w, h);
            p.type = LayoutParams.TYPE_APPLICATION_OVERLAY;
            p.flags |= LayoutParams.FLAG_NOT_TOUCHABLE;
            view = v;
            way = i;
            try {
                if (i == StripOptions.HUNG) {
                    if (under != null && under.on(hook) && second == null) second = StripHang.phone.get();
                    StripHang k = new StripHang(under != null && under.on(hook) ? second : hook, v);
                    int to = window;
                    shown = k;
                    if (!show(k, () -> k.open(service(), p, to, code -> later(0, () -> hangs(k, code))), k::close, STAYS)) shown = null;
                } else {
                    if (i == StripOptions.RIGHT) p.setSystemApplicationOverlay(true); else p.alpha = PALE;
                    shown = v;
                    if (!show(v, p, STAYS)) shown = null;
                }
            } catch (RuntimeException | LinkageError e) {
                trail("way " + i + ", " + e.getClass().getSimpleName());
                shown = null;
                view = null;
                continue;
            }
            break;
        }
        opening = false;
        if (shown == null) {
            view = null;
            if (free()) say(options().getBoolean(StripRight.NO[0], false) ? R.string.strip_taken : R.string.strip_cannot, null);
            return;
        }
        over = window;
        leaves = false;
        lost = newest != -1 && newest != window;          // it may be on its way out already
        if (way != StripOptions.HUNG) arrives();
        else later(!StripHang.silent(context()) ? HANGS : asks((StripHang) shown) ? APP : TWO, arrives);
    }

    // ---- a phone that never answers. Nothing of the strip can be seen until the app has hung it on, so it waits for that, and comes softly even if the app is slow

    private boolean asks(StripHang k) { return k.ask(service(), over, said -> later(0, () -> there(k, said))); }

    /**
     * The app has it. Or it did not have that window just now: then it is hung on a few times more, for this may have been the moment between two pages, or before the app was drawn.
     * said null: the phone does not list that window, as below a dialog. That is no word against a strip that stands: it is asked for again when the list is a new one.
     */
    private void there(StripHang k, Boolean said) {
        if (shown != k || leaves) return;
        if (said == null && (covered || k.in && !k.astray)) {
            lost = true;
            if (!covered) later(AGAIN, this::plan);
            return;
        }
        boolean yes = said != null && said;
        if (!yes && k.asked++ < TIMES) later(AGAIN * k.asked, () -> { if (shown == k && !leaves && app != null && over == window) again(k); });
        if (yes && k.astray && k.in) {          // whatever it did up to now nobody has seen
            turn++;
            view.on(0);
            k.in = false;
        }
        k.astray = !yes;
        if (!k.in && (yes || k.asked > 1)) arrives();         // once it may only have been too early; whoever never says it gets the strip all the same
    }

    private void again(StripHang k) {
        k.again(service(), over, code -> later(0, () -> hangs(k, code)));
        if (StripHang.silent(context())) asks(k);
    }

    /** The ways that can be tried now: the one the owner found right first, none he has said no to. */
    private List<Integer> ways() {
        List<Integer> l = new ArrayList<>();
        int best = known(StripOptions.WAY, -1), no = best == 0 ? 0 : known(StripOptions.NOT, 0);           // for a fade it does not matter how a blur looked there
        boolean right = allowed("android:system_application_overlay"), over = right || Settings.canDrawOverlays(context());
        for (int i : new int[] {best, StripOptions.HUNG, StripOptions.RIGHT, StripOptions.PLAIN}) {
            if (i < StripOptions.HUNG || l.contains(i) || (no & 1 << i) != 0 || blanks[i] > 1) continue;
            if (i == StripOptions.HUNG ? refused < 2 : i == StripOptions.RIGHT ? right && over : over) l.add(i);
        }
        return l;
    }

    private boolean allowed(String right) {
        try {
            return context().getSystemService(AppOpsManager.class).unsafeCheckOpRawNoThrow(right, Process.myUid(), context().getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (IllegalArgumentException e) {          // this Android has no such right
            return false;
        }
    }

    /** The phone's answer to hanging it on. Twice no, and it goes on with the next way. */
    private void hangs(StripHang k, int code) {
        k.answered = true;
        StripHang.learn(context(), false);
        if (shown != k || leaves) return;
        if (code == 0) {
            refused = 0;
            if (!k.in) arrives();
        } else {
            refused++;
            trail("not hung on, answer " + code);
            hide(k);
        }
    }

    private void arrives() {
        cancel(arrives);
        if (shown == null || leaves) return;
        if (shown instanceof StripHang) ((StripHang) shown).in = true;
        glide(goal(), IN);
        cancel(drawn);
        later(DRAWS, drawn);
    }

    /** Is anything there at all? The phone can refuse the blur, or say yes to all of it and never draw. Only now the page is told. */
    private void drawn() {
        if (shown == null || leaves) return;
        boolean glass = view.glass();
        if (view.getHeight() == 0 || glass && !view.blurred() && SemBlur.missing() == null) {
            trail("way " + way + ", nothing was drawn");
            blanks[way]++;      // the first time the phone may only have been slow
            hide(shown);
        } else if (glass && !view.blurred()) {
            bye();              // refused: glass() knows it by now, and it comes again as a fade
        } else if (glass) {
            unanswered();
            blanks[way] = 0;
            int how = way == StripOptions.HUNG || way == StripOptions.RIGHT ? R.string.strip_glass : R.string.strip_pale;
            if (known(StripOptions.WAY, -1) == way) say(how, null); else say(R.string.strip_tried, context().getString(how));
        } else {
            unanswered();
            blanks[way] = 0;
            say(!skin().glassy ? R.string.strip_fade_look : known(StripOptions.WAY, -1) == 0 ? R.string.strip_fade_check : frozen() ? R.string.strip_fade_frozen : R.string.strip_fade, null);
        }
    }

    /** It stands, and the phone has said nothing. The first time nobody has looked whether the app had its window ready, so it is hung on once more. */
    private void unanswered() {
        if (!(shown instanceof StripHang k) || k.answered) return;
        boolean knew = StripHang.silent(context());
        StripHang.learn(context(), true);
        if (!knew) again(k);
    }

    /** Less of it where there is no hard edge. */
    private float goal() {
        StripSight s = seen.get(app);          // of another page perhaps: a good guess until the answer comes
        return s != null && !s.own ? VEIL : 1;
    }

    private void glide(float to, int ms) {
        int mine = ++turn;
        StripView v = view;
        float from = v.on();
        int n = Math.round(ms / skin().pace);
        if (calm() || from == to) {
            v.on(to);
            return;
        }
        each(t -> {
            if (mine != turn || v != view) return false;
            float x = U.clamp01(t / (float) n);
            v.on(U.lerp(from, to, x * (2 - x)));
            return x < 1;
        });
    }

    @Override int leave(Object what, int why, int most) {
        if (what == under) {
            under.view.on(0);
            return 20;
        }
        leaves = true;
        cancel(arrives);
        cancel(drawn);
        int n = Math.min(most, Math.round(OUT / skin().pace));
        turn++;
        if (calm()) {
            view.on(0);
            return 20;          // one picture, or the phone cuts the blur off
        }
        glide(0, Math.max(1, Math.round((n - 16) * skin().pace)));
        return n;
    }

    @Override void gone(Object what) {
        if (what == under) under = null;
        if (opening || what != shown) return;
        forget();
        leaves = false;
        later(0, this::plan);           // the next one, or the same app again
    }

    // ---- what the app looks like at the top

    /** What is known of the page that is there now, or null. Another window of the same app is another page and may have another colour. */
    private StripSight sight() {
        StripSight s = seen.get(app);
        return s != null && s.window == window ? s : null;
    }

    /** The app has said something, or something about the windows is new: look again, but not more often than every two seconds. */
    private void news() {
        if (due || asks || app == null || covered || shown == null && (waits || strength() <= 0 || glass())) return;          // nothing would come of it
        again(Math.max(SETTLE, window == at ? looked + rest - now() : 0));
    }

    private void again(long ms) {
        due = true;
        cancel(sees);
        later(ms, sees);
    }

    private static long now() { return SystemClock.uptimeMillis(); }

    /** A fade goes by the line above the end of the status bar, and there is a card now: the app has not changed, so what stands stays. */
    private boolean hidden() { return card && shown != null && !view.glass(); }
    /** So long nobody can look, 0: now. Another extra fills the screen, or a card slides over its upper edge; both are gone without another word about the windows, and what was seen of them would stay. */
    private long blocked() { return filled() ? AGAIN : Math.max(0, flies + FLIES - now()); }

    private void look() {
        due = false;
        cancel(sees);
        if (asks || app == null || covered || leaves || !free()) return;
        if (blocked() > 0) {
            again(blocked());
            return;
        }
        if (hidden()) return;       // when that goes the list of windows is a new one
        // our own strip changes nothing of what counts: a fade begins below these places, and of the blur StripSight knows
        int of = window;
        boolean blurred = shown != null && view.glass();
        if (!look(v -> answer(of, StripSight.of(v, blurred)), StripSight.places(screen(), bar()))) {
            if (blind++ < 3) again(AGAIN); else fits();
            return;
        }
        at = window;
        looked = now();
        asks = true;
        later(ANSWER, mute);
    }

    /** s null: the phone did not say. */
    private void answer(int of, StripSight s) {
        asks = false;
        cancel(mute);
        if (app == null || of != window) {          // another one is there by now
            news();
            return;
        }
        if (s != null && (other > looked - LATE || blocked() > 0 || hidden())) {         // somebody else came to the front meanwhile, and the picture may be of that one
            at = -1;
            news();
            return;
        }
        StripSight was = sight();
        if (s != null && s.known) {
            blind = 0;
            s.window = of;
            seen.put(app, s);
            boolean same = was != null && was.own == s.own && (!s.own || glass());         // a fade goes by the colour as well
            rest = same ? Math.min(2 * rest, SELDOM) : REST;
        } else {
            if (s != null) seen.remove(app);            // it can be protected now, and was not before
            if (++blind < 3) again(REST);               // an app may be black all over while it starts
            else rest = Math.min(2 * rest, RARE);
        }
        fits();
    }

    /** What was found out about this app counts for the strip that is there, or for one that has waited for it. */
    private void fits() {
        if (app == null || leaves || waits) return;
        StripSight s = sight();
        boolean fade = shown != null ? !view.glass() : !glass();
        if (shown == null && s != null && s.own && fade && free() && strength() > 0) {
            open(false);
        } else if (fade && (s == null || !s.own)) {
            if (!asks) say(s == null ? R.string.strip_dark : R.string.strip_under, null);
            if (shown != null) bye();
        } else if (shown != null) {
            if (fade) view.color(s.color);
            if (!(shown instanceof StripHang k) || k.in) glide(goal(), IN);         // on its way in as well, even if nothing can be seen of it yet
        }
    }

    // ---- for the page

    private void say(int text, String more) {
        String s = more == null ? context().getString(text) : context().getString(text, more);
        if (!s.equals(last)) trail(s);
        last = s;
    }

    @Override String route() { return apps.isEmpty() ? context().getString(R.string.strip_none) : last == null ? context().getString(R.string.strip_idle) : last; }
}
