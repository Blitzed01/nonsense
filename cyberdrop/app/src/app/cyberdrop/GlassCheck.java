package app.cyberdrop;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The guided glass check, made for somebody who is no developer: six steps, one thing at a time. Behind the words moves a colourful picture, and the service puts
 * windows over it (Trial). What can be measured is measured without a hand; what only an eye can tell is asked. The app goes by it at once, and all of it ends in one report to copy.
 * Leaving the page takes every window away; the answers stay (Findings).
 */
public final class GlassCheck extends Activity implements Trial.Page {
    private static final int START = 1, MEASURE = 2, BOXES = 3, STRIP = 4, HOME = 5, RESULT = 6;
    private static final int LONGEST = 45000;           // ms for all the measuring; what is not done by then is left out
    private static final int GONE = 100;                // ms until windows that were just taken away are out of every picture

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout sheet, answers;
    private TextView count, skip, words, more;
    private Stage stage;
    private int bar, low, step, part;
    /** Goes up with every change: whatever still arrives for an older one is thrown away. */
    private volatile int turn;
    private boolean here;
    private DropService service;
    private Trial trial;
    private final boolean[] ticked = new boolean[Trial.COUNT];
    private String drawn = "";

    // ---- the page

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setDecorFitsSystemWindows(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xFF000000);
        page.addView(stage = new Stage(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(count = Ui.text(this, "", 15, Look.CYAN, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(skip = Ui.text(this, getString(R.string.check_skip), 17, Look.STATUS, true));
        skip.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), 0, Ui.dp(this, 12));
        skip.setOnClickListener(v -> skip());
        sheet.addView(head);
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(words = Ui.text(this, "", 22, 0xFFFFFFFF, false));
        text.addView(more = Ui.text(this, "", 16, Look.STATUS, false));
        more.setPadding(0, Ui.dp(this, 8), 0, 0);
        ScrollView s = new ScrollView(this);
        s.addView(text);
        sheet.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        sheet.addView(answers = new LinearLayout(this));
        page.addView(sheet, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.setOnApplyWindowInsetsListener((v, i) -> {
            bar = i.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
            low = i.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
            stage.below(bar);
            fit();
            return WindowInsets.CONSUMED;
        });
        setContentView(page);
        step = Math.max(START, Findings.step(this));
        String p = Findings.get(this, "part");
        part = p == null || step != HOME ? 0 : Integer.parseInt(p);
        giveBack(getApplicationContext());              // should the last check have ended before it could
    }

    /** The words below the picture, always equally high so that nothing moves, and higher with larger letters; or a page of their own. */
    private void fit() {
        boolean picture = stage.getVisibility() == View.VISIBLE;
        sheet.setPadding(Ui.dp(this, 20), Ui.dp(this, 6) + (picture ? 0 : bar), Ui.dp(this, 20), Ui.dp(this, 16) + low);
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) sheet.getLayoutParams();
        p.height = picture ? Ui.dp(this, Math.round(236 * Math.max(1, getResources().getConfiguration().fontScale))) + low : ViewGroup.LayoutParams.MATCH_PARENT;
        sheet.setLayoutParams(p);
    }

    @Override protected void onResume() {
        super.onResume();
        here = true;
        if (step == HOME && Findings.trip(this)) back();
        show();
        main.postDelayed(look, 1000);
    }

    @Override protected void onPause() {
        super.onPause();
        here = false;
        stop();
        main.removeCallbacksAndMessages(null);
        giveBack(getApplicationContext());
        told();
    }

    /** The extras hear what was found out, and the strip gets the right it needs now, or gives back what it no longer needs. */
    private void told() {
        Context c = getApplicationContext();
        Extras.changed();
        Shell.later(() -> StripRight.fit(c));
    }

    @Override public void onBackPressed() {
        stop();
        Findings.leave(this);
        finish();
    }

    /** Every second: the phone's own pages do not say when something was changed there. */
    private final Runnable look = new Runnable() {
        @Override public void run() {
            if (step < RESULT && !drawn.equals(state())) show();
            main.postDelayed(this, 1000);
        }
    };

    private String state() {
        DropService d = DropService.running;
        return (d == null ? "-" : System.identityHashCode(d)) + "," + lack() + (step == START ? "," + SemBlur.theme(this) : "");
    }

    /** Ends what is going on in this step and takes all windows away. Without them nothing moves any more, and the screen may go off. */
    private void stop() {
        turn++;
        jobs.clear();
        stage.taps = null;
        stage.moves = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (trial == null) return;
        trial = null;
        if (DropService.running == service) service.checked();
    }

    private void go(int to) {
        if (step == STRIP && to != STRIP) {
            stop();
            giveBack(getApplicationContext());
        }
        if (to == STRIP && !blurs()) to = HOME;                 // there would be nothing to be seen of any strip
        step = to;
        part = 0;
        Findings.step(this, to);
        show();
    }

    /** The phone draws its live blur right now, or nobody knows that it does not; whether it stands still does not matter for a strip. */
    private boolean blurs() {
        String off = SemBlur.off(this);
        return off == null || SemBlur.FROZE.equals(off) || SemBlur.UNSEEN.equals(off);
    }

    private void start() {
        Findings.begin(this);
        App.again(this);                        // an old error must not end the check
        // set like that the phone draws no blur at all, and the owner wants no soft picture either: there is nothing to find out
        go(SemBlur.REDUCED.equals(SemBlur.off(this)) ? RESULT : MEASURE);
    }

    private void skip() {
        if (step == START) start();
        else if (step == HOME && part == 1) ask(2);
        else {
            if (step == HOME) Findings.trip(this, false);
            go(Math.min(RESULT, step + 1));
        }
    }

    /** Shows the step as if it had just been reached. */
    private void show() {
        stop();
        if (!here) return;
        drawn = state();
        boolean picture = step == MEASURE || step == BOXES || step == STRIP;
        stage.setVisibility(picture ? View.VISIBLE : View.GONE);
        stage.boxes = step == MEASURE || step == BOXES;
        fit();
        count.setText(getString(R.string.check_step, step));
        skip.setVisibility(step == RESULT || step == START && lack() == 0 ? View.INVISIBLE : View.VISIBLE);
        if (step < RESULT && lacks()) return;
        // the stage has its place only after the next layout
        int mine = turn;
        if (picture) stage.post(() -> { if (mine == turn && here) begin(); });
        else begin();
    }

    private void begin() {
        if (step == MEASURE || step == BOXES || step == STRIP) {
            service = DropService.running;
            trial = service == null ? null : service.check(this);
            if (trial == null) return;          // gone this very moment: look() sees it
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);      // these three steps end by themselves, so not for ever
            stage.moves = true;
            stage.invalidate();
        }
        switch (step) {
            case START:
                say(R.string.check_start, SemBlur.theme(this).isEmpty() ? null : getString(R.string.check_theme));
                answer(R.string.check_go, true, this::start);
                break;
            case MEASURE:
                measure();
                break;
            case BOXES:
                tap();
                break;
            case STRIP:
                strip();
                break;
            case HOME:
                ask(part);
                break;
            default:
                result();
        }
    }

    private void say(int text, CharSequence small) { say(getString(text), small); }

    private void say(CharSequence text, CharSequence small) {
        words.setText(text);
        more.setText(small);
        more.setVisibility(small == null ? View.GONE : View.VISIBLE);
        asked = SystemClock.uptimeMillis();
        clear(true);
    }

    /** across: side by side, else one below the other. */
    private void clear(boolean across) {
        answers.removeAllViews();
        answers.setOrientation(across ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
    }

    /** When the question came up. The next one has its buttons in the same place: a second, hasty tap must not answer that too. */
    private long asked;

    private TextView answer(int text, boolean strong, Runnable tap) {
        TextView t = Ui.button(this, getString(text), strong, () -> { if (SystemClock.uptimeMillis() - asked > 350) tap.run(); });
        t.setTextSize(18);
        t.setMinHeight(Ui.dp(this, 54));
        boolean across = answers.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(across ? 0 : ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, across ? 1 : 0);
        if (across && answers.getChildCount() > 0) p.leftMargin = Ui.dp(this, 12);
        p.topMargin = Ui.dp(this, 10);
        answers.addView(t, p);
        return t;
    }

    // ---- something is missing

    /** The text that says what the owner has to do first, 0 for nothing. */
    private int lack() {
        DropService d = DropService.running;
        if (!Prefs.on(this)) return R.string.check_off;
        if (d == null) return Setup.away(this) ? R.string.check_wait : R.string.check_service;
        if (step != START) return 0;
        if (SemBlur.REDUCED.equals(SemBlur.off(this))) return R.string.check_reduced;
        if (!d.pictures()) return Setup.secure(this) && !repaired ? R.string.check_blind : R.string.check_blind_hand;
        return SemBlur.saving(this) ? R.string.check_saver : 0;
    }

    private boolean repaired;               // that did not help: then by hand

    private boolean lacks() {
        int s = lack();
        if (s == 0) return false;
        say(s, null);
        if (s == R.string.check_off) answer(R.string.check_on, true, this::switchOn);
        else if (s == R.string.check_blind) answer(R.string.check_do_it, true, () -> {
            repaired = true;
            Setup.again(getApplicationContext(), true);
        });
        else if (s != R.string.check_wait) answer(R.string.check_open, true, () -> {
            try {
                startActivity(new Intent(s == R.string.check_saver ? Settings.ACTION_BATTERY_SAVER_SETTINGS : Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (ActivityNotFoundException e) { /* no such page: then there is nothing to be done here */ }
        });
        return true;
    }

    private void switchOn() {
        Prefs.put(this, Prefs.ON, true);
        Setup.want(this, true);
        if (Setup.secure(this)) Setup.list(this, true);
        if (DropService.running != null) DropService.running.rearranged();
        show();
    }

    /** The windows went without this page's doing. */
    @Override public void gone(boolean late) {
        if (!here) return;
        stop();
        say(late ? R.string.check_late : R.string.check_broken, null);
        answer(late ? R.string.check_show : R.string.check_on_with, true, this::show);
    }

    // ---- one job after the other; each says itself when the next one may start

    private final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
    private int most;
    private long begun;

    private void next() {
        Runnable r = jobs.poll();
        if (step == MEASURE && most > 0) more.setText(getString(R.string.check_part, Math.min(100, 100 * (most - jobs.size() - 1) / most)));
        if (r != null) r.run();
    }

    private void pause(int ms) {
        int mine = turn;
        main.postDelayed(() -> { if (mine == turn) next(); }, ms);
    }

    private void until(BooleanSupplier done, int ms) {
        int mine = turn;
        if (done.getAsBoolean() || ms <= 0) next();
        else main.postDelayed(() -> { if (mine == turn) until(done, ms - 50); }, 50);
    }

    private final List<Integer> times = Collections.synchronizedList(new ArrayList<>());
    private volatile int refused;

    /** A picture of the whole screen. read runs on the worker thread, not at all when there is no picture. */
    private void picture(Consumer<Bitmap> read) {
        int mine = turn;
        Shot shot = trial.shot;
        shot.look(b -> {
            if (mine != turn) return;
            if (b == null) refused++;
            else {
                times.add(shot.took);
                try {
                    read.accept(b);
                } catch (RuntimeException e) {          // a picture of another size than expected; that must cost no more than this number
                    Trail.add("glass check: " + e);
                }
            }
            main.post(() -> { if (mine == turn) next(); });
        });
    }

    private void note(String key, String v) { Findings.put(this, key, v); }

    // ---- step 2: measuring

    private static Rect quarter(Rect r) { return new Rect(r.left / 4 + 1, r.top / 4 + 1, r.right / 4 - 1, r.bottom / 4 - 1); }
    private static int percent(float a, float b) { return Math.round(100 * a / Math.max(1, b)); }

    private void measure() {
        say(R.string.check_measure, "");
        times.clear();
        refused = 0;
        begun = SystemClock.uptimeMillis();
        int mine = turn;
        main.postDelayed(() -> {
            if (mine != turn) return;           // whatever hangs: the owner must not wait for ever
            note("note", "stopped after " + (SystemClock.uptimeMillis() - begun) / 1000 + " s");
            go(BOXES);
        }, LONGEST);
        int n = Trial.COUNT;
        float q = stage.scale();
        float[] bare = new float[n], light = new float[n], left = new float[n], bright = new float[n];
        Rect[] still = new Rect[n], move = new Rect[n];
        for (int i = 0; i < n; i++) {
            still[i] = quarter(stage.stripes(i));
            move[i] = quarter(stage.moving(i));
        }
        Bitmap[] was = {null};
        float[] page = {0}, along = new float[n];
        boolean[] any = {false};                // one of the boxes with the live blur is soft
        if (!service.pictures()) {
            unseen("the service may not take pictures", q);
            return;
        }
        // the page without anything over it; its picture is also the still background of boxes 6 and 7
        jobs.add(() -> pause(GONE));
        jobs.add(() -> {
            trial.shot.take(null);
            until(trial::hasPicture, 1600);
        });
        jobs.add(() -> picture(b -> was[0] = b));
        jobs.add(() -> pause(500));
        jobs.add(() -> picture(b -> {
            for (int i = 0; i < n; i++) {
                bare[i] = Proof.detail(b, still[i]);
                light[i] = Proof.mean(b, still[i]);
                if (was[0] != null) page[0] += Findings.moved(was[0], b, move[i]) / n;
            }
        }));
        // all boxes at full strength, twice, half a second apart
        jobs.add(() -> {
            was[0] = null;
            trial.boxes(stage.places(), q);
            pause(800);
        });
        jobs.add(() -> picture(b -> {
            was[0] = b;
            for (int i = 0; i < n; i++) {
                left[i] = Proof.detail(b, still[i]) / Math.max(1, bare[i]);
                bright[i] = Proof.mean(b, still[i]) / Math.max(1, light[i]);
            }
        }));
        jobs.add(() -> pause(500));
        jobs.add(() -> picture(b -> { for (int i = 0; was[0] != null && i < n; i++) along[i] = Findings.moved(was[0], b, move[i]); }));
        jobs.add(() -> {
            if (was[0] == null || bare[0] < 5) {
                unseen(refused > 0 ? "the phone gave no picture" : "the page was not in the picture", q);
                return;
            }
            was[0] = null;
            int[] found = new int[n];
            boolean[] black = new boolean[n];
            boolean still6 = trial.hasPicture(), stands = page[0] > 10;
            for (int i = 0; i < n; i++) {
                // no stripes to be seen there either, but that is no glass. A card shines a little by itself, so it is compared with the one that has the still picture behind it
                black[i] = bright[i] < (i != 2 && i != 6 ? Trial.CLEAR[i] * .4f : still6 ? bright[5] * .65f : .4f);
                found[i] = black[i] ? Proof.SHARP : i == 5 && !still6 ? Proof.UNKNOWN : left[i] < Trial.CLEAR[i] * .35f ? Proof.SOFT : left[i] > Trial.CLEAR[i] * .65f ? Proof.SHARP : Proof.UNKNOWN;
                if (i == 3 || i == 4 || i == 5 || found[i] != Proof.SOFT) continue;
                any[0] = true;
                stands &= along[i] < 1;         // the page moves by dozens, the softest moving blur still by five
            }
            stands &= any[0];
            note("bare", String.valueOf(Math.round(page[0])));
            note("frozen", stands ? "yes" : "no");
            for (int i = 0; i < n; i++) note("box" + (i + 1), Math.round(100 * left[i]) + "/" + Math.round(100 * bright[i]) + "/" + Math.round(along[i])
                    + (black[i] ? " BLACK" : found[i] == Proof.SOFT ? stands && i != 3 && i != 4 && i != 5 ? " FROZEN" : " soft" : found[i] == Proof.SHARP ? " SHARP" : " unsure"));
            if (still6 && found[5] != Proof.SOFT) {             // that one is soft on every phone: these pictures say nothing about our windows
                Prefs.put(this, Prefs.BLIND, true);
                unseen("the boxes are not in the service's pictures", q);
                return;
            }
            int seen = Findings.blur(found, null);
            Findings.measured(this, seen, found[1] == Proof.SOFT);
            // the owner has seen a blur before that no picture showed: then only he can say that it is gone
            if (seen != Findings.NONE || !Prefs.blind(this)) Findings.use(this, seen);
            next();
        });
        // up and down: does the phone's radius soften as much as Android's own does?
        float[] weak = new float[3];
        for (int i = 0; i < 3; i++) {
            int k = i;
            jobs.add(() -> {
                trial.radius(Math.round((8 + 8 * k) * q));
                pause(250);
            });
            jobs.add(() -> picture(b -> weak[k] = Proof.detail(b, still[0]) / Math.max(1, bare[0])));
        }
        float[] faded = {-1};
        jobs.add(() -> {
            StringBuilder s = new StringBuilder("box 1");
            for (int i = 0; i < 3; i++) s.append(i == 0 ? ": " : ", ").append("radius ").append(8 + 8 * i).append(" leaves ").append(Math.round(100 * weak[i])).append(" % = sigma ").append(Math.round(10 * Findings.sigma(weak[i], stage.pitch()) / q) / 10f);
            note("strength", s.toString());
            trial.full();
            trial.fade(.5f);
            pause(300);
        });
        jobs.add(() -> picture(b -> faded[0] = Proof.detail(b, still[1]) / Math.max(1, bare[1])));
        jobs.add(() -> {
            if (faded[0] >= 0) note("fade", "box 2 leaves " + Math.round(100 * faded[0]) + " % (0: the blur does not fade along, 50: it does)");
            trial.fade(1);
            pause(200);
        });
        // three ways of taking the blur away; 300 ms later nothing may be left of it, and nothing may be black
        for (char way : new char[] {'A', 'B', 'C'}) {
            float[] worst = {-1, -1, 0};
            jobs.add(() -> {
                trial.hide(way);
                pause(300);
            });
            jobs.add(() -> picture(b -> {
                for (int i = 0; i < n; i++) {
                    float l = Proof.detail(b, still[i]) / Math.max(1, bare[i]);
                    if (worst[0] >= 0 && l >= worst[0]) continue;
                    worst[0] = l;
                    worst[1] = Proof.mean(b, still[i]) / Math.max(1, light[i]);
                    worst[2] = i + 1;
                }
            }));
            jobs.add(() -> {
                if (worst[0] >= 0) note("hide" + way, (worst[0] > .8f ? any[0] ? "clean" : "no blur, so nothing to see" : worst[1] < .5f ? "BLACK at box " + Math.round(worst[2]) : "LEFT OVER at box " + Math.round(worst[2])) + ", detail " + Math.round(100 * worst[0]) + " %, light " + Math.round(100 * worst[1]) + " %");
                trial.full();
                pause(450);
            });
        }
        // is a window of ours left out of a picture when it asks for it?
        jobs.add(() -> {
            Shot.Pics[] got = {null};
            jobs.addFirst(() -> {
                if (got[0] != null) {
                    float l = Proof.detail(Shot.readable(got[0].fine), still[5]) / Math.max(1, bare[5]);
                    Prefs.put(this, Prefs.SKIPS, l > .6f);
                    note("skips", (l > .6f ? "yes" : "NO") + ", " + Math.round(100 * l) + " %");
                }
                next();
            });
            trial.newest();
            trial.without(5);
            until(() -> got[0] != null || (got[0] = trial.newest()) != null, 1600);
        });
        jobs.add(() -> {
            if (!times.isEmpty()) {
                List<Integer> t = new ArrayList<>(times);
                Collections.sort(t);
                note("shots", t.get(0) + "/" + t.get(t.size() / 2) + "/" + t.get(t.size() - 1) + " of " + t.size() + (refused > 0 ? ", refused " + refused : ""));
            }
            next();
        });
        jobs.add(this::frames);
        jobs.add(() -> go(BOXES));
        most = jobs.size();
        next();
    }

    /** Nothing can be measured in pictures: then only the frames are counted, and the owner's eyes decide. */
    private void unseen(String why, float q) {
        note("note", why);
        jobs.clear();
        if (!trial.boxes()) trial.boxes(stage.places(), q);
        jobs.add(this::frames);
        jobs.add(() -> go(BOXES));
        next();
    }

    private String reset() { return "dumpsys gfxinfo " + getPackageName() + " reset; dumpsys SurfaceFlinger --timestats -clear -enable"; }

    private String count() {
        return "dumpsys gfxinfo " + getPackageName() + " | grep -E 'Total frames|Janky frames:|50th|90th|95th|99th'; dumpsys SurfaceFlinger --timestats -dump -maxlayers 0"
                + " | grep -E 'totalFrames|missedFrames|clientCompositionFrames|averageFrameDuration|averageRenderEngineTiming'; " + STOP;
    }

    /** How long the app's own pictures take while all boxes grow and shrink, and how long the phone needs to put everything together: that is where its blur is made. The phone counts itself, Shizuku reads it. */
    private void frames() {
        if (!Shell.ready()) {
            note("frames", "no Shizuku");
            next();
            return;
        }
        int mine = turn;
        Context c = getApplicationContext();
        Shell.later(() -> {
            Findings.counts(c, true);
            Shell.Result keeps = Shell.sh(reset() + "; getprop ro.surface_flinger.enable_layer_caching", 5);
            main.post(() -> { if (mine == turn && trial != null) trial.pull(); });
            SystemClock.sleep(4500);
            Shell.Result r = Shell.sh(count(), 6);
            Findings.counts(c, r == null);          // that command ended it
            main.post(() -> {
                if (mine != turn) return;
                note("frames", r == null ? "Shizuku did not answer" : Findings.frames(r.out));
                if (keeps != null) note("caching", keeps.out.contains("true") ? "yes" : keeps.out.contains("false") ? "no" : "not set");
                next();
            });
        });
    }

    // ---- step 3: what the owner sees

    private void tap() {
        java.util.Arrays.fill(ticked, false);
        for (String k : new String[] {"tapped", "two", "three"}) note(k, null);
        say(R.string.check_tap, null);
        jobs.add(() -> pause(GONE));
        if (service.pictures()) jobs.add(() -> {
            trial.shot.take(null);
            until(trial::hasPicture, 1600);
        });
        jobs.add(() -> {
            trial.boxes(stage.places(), stage.scale());
            if (!trial.boxes()) {
                gone(false);
                return;
            }
            stage.taps = i -> {
                ticked[i] = !ticked[i];
                trial.tick(i, ticked[i]);
            };
            answer(R.string.done, true, this::tapped);          // not before there is something to look at
        });
        next();
    }

    private void tapped() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < ticked.length; i++) if (ticked[i]) s.append(s.length() == 0 ? "" : " ").append(i + 1);
        if (s.length() > 0) {
            decide(s.toString());
            return;
        }
        say(R.string.check_none, null);
        answer(R.string.check_none_yes, false, () -> decide(""));
        answer(R.string.check_none_no, true, () -> {
            say(R.string.check_tap, null);
            answer(R.string.done, true, this::tapped);
        });
    }

    private void decide(String s) {
        note("tapped", s);
        weigh();
    }

    /** The dropdown is made as his eyes and the pictures both say. Where only one of the two sees a blur, he is asked about just that box. */
    private void weigh() {
        int w = Findings.weigh(this);
        if (w != Findings.ASK_2 && w != Findings.ASK_3) {
            Findings.use(this, w);
            go(STRIP);
            return;
        }
        String key = w == Findings.ASK_2 ? "two" : "three";
        stage.taps = null;
        say(getString(R.string.check_box, w == Findings.ASK_2 ? 2 : 3), null);
        for (String s : new String[] {"yes", "no"}) answer(s.equals("yes") ? R.string.check_yes : R.string.check_no, false, () -> {
            note(key, s);
            weigh();
        });
    }

    // ---- step 4: the strip over the status bar, one way after the other

    private final float[] before = new float[2], after = new float[2];

    private void strip() {
        say(R.string.check_line, getString(R.string.check_top, 1));
        jobs.add(() -> pause(GONE));
        jobs.add(() -> { if (service.pictures()) picture(b -> edges(b, before)); else next(); });
        jobs.add(() -> way(Findings.HUNG));
        next();
    }

    /** Detail across the line at the end of the status bar, and in the corners where clock and battery are. */
    private void edges(Bitmap b, float[] to) {
        int y = bar / 4, near = Math.max(2, Math.round(3 * stage.scale())), w = b.getWidth(), side = w * 3 / 10;
        to[0] = Proof.detail(b, new Rect(0, Math.max(0, y - near), w, y + near));
        to[1] = Proof.detail(b, new Rect(4, 2, side, Math.max(4, y - near))) + Proof.detail(b, new Rect(w - side, 2, w - 4, Math.max(4, y - near)));
    }

    private void way(int i) {
        if (i > Findings.PLAIN) {
            go(HOME);
            return;
        }
        if (i > Findings.HUNG && !allowed(i)) return;
        String wrong = trial.strip(this, service, i, bar, stage.scale());
        if (wrong != null) {
            failed(i, wrong);
            return;
        }
        jobs.clear();
        if (i == Findings.HUNG) jobs.add(() -> until(() -> trial.answer() >= 0, 800));          // the phone says a moment later whether it really hangs there
        jobs.add(() -> judge(i));
        next();
    }

    private void failed(int i, String why) {
        note("strip" + i, "failed, " + why);
        way(i + 1);
    }

    private void judge(int i) {
        if (i == Findings.HUNG && trial.answer() > 0) {
            failed(i, "the phone refused it, answer " + trial.answer());
            return;
        }
        String shown = "shown, " + (i == Findings.HUNG ? trial.answer() < 0 ? Findings.SILENT : "the phone's answer " + trial.answer() : "the right: " + right[i]);
        say(R.string.check_line, getString(R.string.check_top, i));
        answer(R.string.check_yes, false, () -> line(i, "yes"));
        answer(R.string.check_no, false, () -> line(i, "no"));
        note("strip" + i, shown);
        after[0] = -1;
        jobs.add(() -> pause(800));
        jobs.add(() -> { if (service.pictures()) picture(b -> edges(b, after)); else next(); });
        jobs.add(() -> { if (before[0] > 1 && after[0] >= 0) note("strip" + i, shown + ", of the line " + percent(after[0], before[0]) + " % left, of the clock " + percent(after[1], before[1]) + " %"); });
        next();
    }

    private void line(int i, String yes) {
        note("line" + i, yes);
        say(R.string.check_clock, getString(R.string.check_top, i));
        answer(R.string.check_yes, false, () -> clock(i, "yes"));
        answer(R.string.check_no, false, () -> clock(i, "no"));
    }

    private void clock(int i, String yes) {
        note("clock" + i, yes);
        turn++;                                 // a picture still on its way belongs to the last strip
        way(i + 1);
    }

    /** What the phone says about the right each strip needs; for the report. */
    private final String[] right = {"", "", "no answer", "no answer"};

    /** The right for a window over other apps. Shizuku lends it for these two ways; without Shizuku they are left out, nobody has to go looking for a setting. False: not now. */
    private boolean allowed(int i) {
        if (Findings.lent(this) && !giving) return true;
        if (!Shell.ready()) {
            if (i == Findings.PLAIN && Settings.canDrawOverlays(this)) {
                right[i] = "the owner's own";
                return true;
            }
            note("strip" + i, NO_SHIZUKU);
            way(i + 1);
            return false;
        }
        int mine = turn;
        String p = getPackageName();
        say(R.string.check_wait, null);
        Findings.lent(this, true);
        giving = false;
        boolean[] went = {false};
        Runnable on = () -> {
            if (mine != turn || went[0]) return;
            went[0] = true;
            way(i);
        };
        Shell.later(() -> {
            synchronized (Findings.class) {         // never at the same time as giveBack(), which may still be waiting for Shizuku too
                String ask = "cmd appops get " + p + " SYSTEM_APPLICATION_OVERLAY; " + "cmd appops get " + p + " SYSTEM_ALERT_WINDOW";
                Shell.Result r = !giving && Findings.lent(this) ? Shell.sh(ask, 5) : null;
                if (r != null) {
                    // what is there already is the owner's own or the strip's: that is neither taken nor given back
                    if ("".equals(Findings.had(this))) Findings.had(this, word(r.out, OLD) + "," + word(r.out, NEW));
                    String line = set(this, false);
                    if (!line.isEmpty()) r = Shell.sh(line, 5);
                    if (r != null && r.code != 0) Trail.add("glass check: the new right, " + r.out.trim());
                    r = Shell.sh(ask, 5);
                    if (r != null) {
                        right[Findings.RIGHT] = Findings.right(r.out, "SYSTEM_APPLICATION_OVERLAY");
                        right[Findings.PLAIN] = Findings.right(r.out, "SYSTEM_ALERT_WINDOW");
                    }
                }
            }
            main.post(on);
        });
        main.postDelayed(on, 6000);             // should Shizuku hang
        return false;
    }

    private static final String NO_SHIZUKU = "not looked at, no Shizuku for the right", STOP = "dumpsys SurfaceFlinger --timestats -disable -clear";
    private static volatile boolean giving;
    private static final String OLD = "SYSTEM_ALERT_WINDOW", NEW = "SYSTEM_APPLICATION_OVERLAY";

    private static String word(String out, String name) {
        String w = Findings.right(out, name);
        return w.matches("allow|ignore|deny|foreground") ? w : "default";
    }

    /** The shell line that takes both rights as far as they were not there, or makes them again what they were. The new right goes by the app as a whole. */
    private static String set(Context c, boolean back) {
        String had = Findings.had(c), p = c.getPackageName();
        if (had != null && had.isEmpty()) return "";
        String[] w = had == null ? new String[] {"default", "default"} : had.split(",");
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 2; i++) if (!w[i].equals("allow")) s.append(s.length() == 0 ? "" : "; ").append("cmd appops set ").append(i == 0 ? "" : "--uid ").append(p).append(' ').append(i == 0 ? OLD : NEW).append(' ').append(back ? w[i] : "allow");
        return s.toString();
    }

    /** Takes the lent right away again, and ends the phone's counting when nobody waits for the numbers any more. Should this process end or Shizuku be gone meanwhile, it is done as soon as the app is open and Shizuku there. */
    static void giveBack(Context c) {
        boolean lent = Findings.lent(c), counts = Findings.counts(c) && !Findings.trip(c);
        if (!lent && !counts || giving || !Shell.ready()) return;
        giving = true;
        Shell.later(() -> {
            synchronized (Findings.class) {
                if (!giving) return;                // needed again already
                String line = lent ? set(c, true) : "";
                if (counts) line += (line.isEmpty() ? "" : "; ") + STOP;
                if ((line.isEmpty() || Shell.sh(line, 5) != null) && giving) {
                    if (lent) Findings.lent(c, false);
                    if (counts) Findings.counts(c, false);
                }
                giving = false;
            }
            if (lent) StripRight.fit(c);            // the strip may have found it there and not taken it for itself
        });
    }

    // ---- step 5: the real dropdown over the home screen

    private final boolean[] seen = new boolean[3];

    private void ask(int which) {
        part = which;
        if (which > 0) note("part", String.valueOf(which));
        if (which == 0) {
            say(R.string.check_home, getString("0".equals(Findings.get(this, "pulls")) ? R.string.check_home_none : R.string.check_home_back));
            answer(R.string.check_home_go, true, this::leaveForHome);
        } else if (which == 1) {
            say(R.string.check_behind, null);
            clear(false);
            int[] text = {R.string.check_behind_moves, R.string.check_behind_still, R.string.check_behind_no_glass, R.string.check_behind_none};
            String[] key = {"moves along", "stands still", "not blurred", "never moves"};
            for (int i = 0; i < text.length; i++) {
                String k = key[i];
                answer(text[i], false, () -> behind(k));
            }
        } else {
            java.util.Arrays.fill(seen, false);
            say(R.string.check_after, getString(R.string.check_after_more));
            clear(false);
            int[] text = {R.string.check_flashed, R.string.check_jumped, R.string.check_stayed};
            answer(R.string.check_nothing, false, () -> after("nothing"));
            TextView[] done = {null};
            for (int i = 0; i < text.length; i++) choice(i, text[i], done);
            done[0] = answer(R.string.done, true, () -> after(null));
            done[0].setVisibility(View.INVISIBLE);          // not before something is chosen
        }
    }

    private void choice(int i, int text, TextView[] done) {
        TextView[] t = {null};
        t[0] = answer(text, false, () -> {
            seen[i] = !seen[i];
            t[0].setText((seen[i] ? "\u2713  " : "") + getString(text));
            t[0].setTextColor(seen[i] ? Look.YELLOW : Look.CYAN);
            done[0].setVisibility(seen[0] || seen[1] || seen[2] ? View.VISIBLE : View.INVISIBLE);
        });
    }

    private void behind(String s) {
        note("background", s);
        if (String.valueOf(Glass.LIVE).equals(Findings.get(this, "tripWay"))) {
            // the owner sees no blur although the phone says it draws one: from now on a picture takes its place
            if (s.startsWith("not")) Findings.use(this, Findings.NONE);
            // in the pictures it stood still, but he has seen it move. That it stands still counts only when it did so in the pictures too: the background itself may have paused
            if (s.startsWith("moves") && Findings.frozen(this)) {
                note("frozen", "no");
                Proof.note(this, Proof.SOFT);
            }
        }
        ask(2);
    }

    /** s: "nothing", or null for what was chosen. */
    private void after(String s) {
        if (s == null) {
            String[] key = {"flashed", "jumped", "stayed behind"};
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < key.length; i++) if (seen[i]) b.append(b.length() == 0 ? "" : ", ").append(key[i]);
            if (b.length() == 0) return;
            s = b.toString();
        }
        note("seen", s);
        go(RESULT);
    }

    private void leaveForHome() {
        DropService d = DropService.running;
        if (d == null) return;
        note("opened", d.hashCode() + " " + d.opened);
        Findings.trip(this, true);
        d.renew();                              // glass even if it is switched off, and made as the check has found it to be right
        if (Shell.ready()) {
            String r = reset();
            Context c = getApplicationContext();
            Shell.later(() -> {
                synchronized (Findings.class) {
                    if (!Findings.trip(c)) return;          // back already
                    Findings.counts(c, true);
                    Shell.sh(r, 5);
                }
            });
            new Handler(Looper.getMainLooper()).postDelayed(() -> giveBack(c), 11 * 60000L);       // should nobody come back
        }
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) { /* then the owner finds the way */ }
    }

    /** Back from the home screen, perhaps in another process than before. */
    private void back() {
        DropService d = DropService.running;
        Findings.trip(this, false);
        String at = Findings.get(this, "opened"), n = "?";
        if (d != null) {
            note("tripWay", String.valueOf(d.route()));
            if (at != null && at.startsWith(d.hashCode() + " ")) n = String.valueOf(d.opened - Integer.parseInt(at.substring(at.indexOf(' ') + 1)));
            else if (d.opened > 0) n = d.opened + "+";
        }
        note("pulls", n);
        part = "0".equals(n) ? 0 : 1;
        if (!Shell.ready()) return;
        String s = count();
        Context c = getApplicationContext();
        Shell.later(() -> {
            synchronized (Findings.class) {
                Shell.Result r = Shell.sh(s, 6);
                if (r == null) return;
                Findings.counts(c, false);
                Findings.put(c, "tripFrames", Findings.frames(r.out));
            }
        });
    }

    // ---- step 6

    private void result() {
        DropService d = DropService.running;
        if (d != null) d.renew();
        told();
        say(getString(R.string.check_result, way(d), strip(Findings.strip(this))), getString(R.string.check_paste));
        clear(false);
        answer(R.string.check_copy, true, this::copy);
        answer(R.string.check_close, false, this::onBackPressed);
        answer(R.string.check_again, false, () -> {
            Findings.begin(this);
            go(START);
        });
    }

    private String way(DropService d) {
        if (d == null) return getString(R.string.check_way_none);
        if (!Prefs.glassy(this)) return getString(R.string.check_way_off);
        int r = d.route(), w = d.way();
        return getString(r == Glass.LIVE ? Proof.known(this) == Proof.UNKNOWN ? R.string.check_way_guess : R.string.check_way_live : r == Glass.FLAT ? w == R.string.glass_reduced ? R.string.check_way_reduced : R.string.check_way_flat
                : w == R.string.glass_saver ? R.string.check_way_saver : w == R.string.glass_themed ? R.string.check_way_themed : w == R.string.glass_unseen ? R.string.check_way_unseen : w == R.string.glass_frozen ? R.string.check_way_frozen : R.string.check_way_picture);
    }

    private String strip(int best) {
        if (best > 0) return getString(SemBlur.FROZE.equals(SemBlur.off(this)) ? R.string.check_strip_frozen : R.string.check_strip_yes);
        if (best == 0) return getString(R.string.check_strip_no);
        return getString(!blurs() ? R.string.check_strip_blur : NO_SHIZUKU.equals(Findings.get(this, "strip" + Findings.RIGHT)) ? R.string.check_strip_shizuku : R.string.check_strip_open);
    }

    private void copy() {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("report", report()));
        Toast.makeText(this, R.string.copied, Toast.LENGTH_LONG).show();
    }

    /** No texts of the screen, no names of other apps, nothing about the owner. */
    String report() {
        DropService d = DropService.running;
        String v = "";
        try {
            v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { /* never */ }
        String off = SemBlur.off(this), error = App.lastError(this);
        String facts = "version " + v + ", took " + Findings.seconds(this) + " s; screen " + getWindow().getDecorView().getWidth() + "x" + getWindow().getDecorView().getHeight() + " at " + Math.round(getWindowManager().getDefaultDisplay().getRefreshRate()) + " Hz, bar " + bar + ", " + getResources().getConfiguration().densityDpi + " dpi, letters " + getResources().getConfiguration().fontScale
                + "\nOne UI " + oneUi() + ", service " + (d != null ? "on" : "OFF") + ", pictures " + (d != null && d.pictures() ? "allowed" : "NOT allowed") + ", Shizuku " + new String[] {"not installed", "not running", "not allowed", "ready"}[Shell.state()] + ", own settings right " + (Setup.secure(this) ? "yes" : "no")
                + "\nbattery saver " + (SemBlur.saving(this) ? "ON" : "off") + ", theme " + SemBlur.themed(this) + ", less transparency " + (SemBlur.REDUCED.equals(off) ? "ON" : SemBlur.reduceKey().isEmpty() ? "setting not known" : "off")
                + "\nblur calls " + (SemBlur.missing() == null ? "found" : SemBlur.missing()) + ": " + SemBlur.calls() + "\nright now " + (off == null ? "nothing speaks against live blur" : off) + (error == null ? "" : "\nlast error: " + Findings.fault(error));
        String way = (d == null ? "no service" : Findings.ROUTE[d.route()]) + (Prefs.pane(this) ? ", in a window of its own" : ", in the panel's window") + "; glass " + (Prefs.glassy(this) ? "on" : "switched OFF") + ", radius " + Looks.now().radius + ", darkness " + Looks.now().get(Skin.DIM) + ", ground " + Prefs.ground(this)
                + "\n" + way(d) + " " + strip(Findings.strip(this));
        return Findings.report(this, facts, way, Trail.text());
    }

    /** As the phone counts it: 80500 is 8.5. */
    private static String oneUi() {
        try {
            return android.os.SystemProperties.get("ro.build.version.oneui", "?");
        } catch (RuntimeException | LinkageError e) {
            return "?";
        }
    }

    // ---- what lies behind the boxes

    interface Taps { void on(int box); }

    /**
     * Black up to the end of the status bar, and there at once a colourful picture that moves, like an app that stops at that line. Discs and text drift
     * behind the boxes; the stripes in the lower part of each box stand still, they are for measuring.
     */
    static final class Stage extends View {
        private static final int TOP = 190, SIDE = 32;          // these and all other sizes in pixels of a screen 1440 wide
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] at = new int[2], colors = new int[24];
        private final Rect[] box = new Rect[Trial.COUNT];
        private int bar;
        boolean boxes;
        /** Only while there is something to be seen through. */
        boolean moves;
        Taps taps;
        private int down = -1;

        Stage(Context c) {
            super(c);
            for (int i = 0; i < colors.length; i++) colors[i] = Color.HSVToColor(new float[] {i * 47 % 360, .85f, 1});
            for (int i = 0; i < box.length; i++) box[i] = new Rect();
        }

        float scale() { return Math.max(1, getWidth()) / 1440f; }
        /** From one stripe to the next, in pixels. Even at a quarter of the size every stripe is still a clear one. */
        int pitch() { return Math.max(8, Math.round(8 * scale()) * 4); }

        /** The picture begins below the phone's status bar. */
        void below(int bar) {
            this.bar = bar;
            place();
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { place(); }

        private void place() {
            float q = scale();
            int side = Math.round(SIDE * q), top = bar + Math.round(TOP * q), w = (getWidth() - 3 * side) / 2, h = (getHeight() - top) / 4;
            for (int i = 0; i < box.length; i++) {
                int x = side + i % 2 * (w + side), y = top + i / 2 * h;
                box[i].set(x, y, x + w, y + h - side);
            }
        }

        private Rect onScreen(int l, int t, int r, int b) {
            getLocationOnScreen(at);
            return new Rect(l + at[0], t + at[1], r + at[0], b + at[1]);
        }

        /** Places of the boxes on the screen. */
        Rect[] places() {
            Rect[] r = new Rect[box.length];
            for (int i = 0; i < r.length; i++) r[i] = onScreen(box[i].left, box[i].top, box[i].right, box[i].bottom);
            return r;
        }

        private int band(Rect r) { return r.bottom - r.height() * 2 / 5; }

        /** On the screen: the stripes well inside this box. */
        Rect stripes(int i) {
            Rect r = box[i];
            int in = Math.min(Math.round(60 * scale()), r.height() / 7);       // large letters leave little room for the picture
            return onScreen(r.left + in, band(r) + in * 2 / 3, r.right - in, r.bottom - in);
        }

        /** On the screen: where things move behind this box. */
        Rect moving(int i) {
            Rect r = box[i];
            int in = Math.round(40 * scale());
            return onScreen(r.left + in, r.top + in, r.right - in, band(r) - in);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) down = hit(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP && down >= 0 && down == hit(e) && taps != null) taps.on(down);
            return true;
        }

        private int hit(MotionEvent e) {
            for (int i = 0; i < box.length; i++) if (box[i].contains((int) e.getX(), (int) e.getY())) return i;
            return -1;
        }

        @Override protected void onDraw(Canvas c) {
            float q = scale(), w = getWidth() / q, t = SystemClock.uptimeMillis() % 100000 / 1000f;
            c.drawColor(0xFFF2F2F2);
            c.save();
            c.scale(q, q);
            // right below the status bar, like the first picture in an app: this is where the strip has to hide the line
            float line = bar / q;
            for (int k = 0; k < 8; k++) disc(c, (k * 260 + t * 110) % (w + 260) - 130, line + 60, 100, k);
            float high = (getHeight() / q - line - TOP) / 4;
            for (int i = 0; i < 4; i++) {
                float top = line + TOP + i * high;
                for (int k = 0; k < 9; k++) disc(c, (k * 230 + t * 160) % (w + 260) - 130, top + high * (.10f + .15f * (k % 3)), 70, k + 2 * i);
                p.setColor(0xFF101010);
                p.setTextSize(46);
                c.drawText("moving text to judge the softness, moving text to judge the softness", -((t * 90) % 700), top + high * .45f, p);
            }
            c.restore();
            int step = pitch();
            if (boxes) for (int i = 0; i < box.length; i += 2) for (int x = 0; x < getWidth(); x += step) c.drawRect(x, band(box[i]), x + step / 2, box[i].bottom, p);
            p.setColor(0xFF000000);
            c.drawRect(0, 0, getWidth(), bar, p);
            if (moves) postInvalidateOnAnimation();
        }

        private void disc(Canvas c, float x, float y, float radius, int color) {
            p.setColor(colors[color % colors.length]);
            c.drawCircle(x, y, radius, p);
        }
    }
}
