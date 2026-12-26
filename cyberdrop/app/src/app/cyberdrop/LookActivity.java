package app.cyberdrop;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * The page on which the look is changed: a preview that stays in place, below it a hint when something can hardly be read, and the cards with everything there is to choose.
 * The page itself always has the original's colours, so whatever is chosen, the way back can be seen. All of it goes through Looks; this class stores nothing of a look.
 */
public final class LookActivity extends Activity implements Looks.Shows {
    /** Key of the settings: what lies behind the preview. */
    static final String BEHIND = "look_behind";
    /** Whoever opens the page because of the strip says so with this. */
    static final String STRIP = "strip";
    private static final int PICTURE = 3, PICK = 1, WRITE = 2, READ = 3;
    private static final float SHARE = .46f, LOW = 560, SCALE = .62f, COLUMN = 126;
    private static final long SAID = 9000, SEEN = 2500;

    private final Handler h = new Handler(Looper.getMainLooper());
    /** files: what the owner wants to have done, so it does not wait for a picture and is not dropped when the page closes. */
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> new Thread(r, "look")), files = Executors.newSingleThreadExecutor(r -> new Thread(r, "look files"));
    private final List<Part> parts = new ArrayList<>();
    private FrameLayout all;
    private Page page;
    private LinearLayout top, hint, cards, aside, sure, strip;
    private Ui.Flow slim;
    private Steady list;
    /** Whoever opened the page wants to see the strip's card. */
    private boolean toStrip;
    private TextView closed, forget;
    private final List<TextView> grounds = new ArrayList<>(), undos = new ArrayList<>();
    private Sample sample;
    private Shelf shelf;
    private Colours colours;
    private Share share;
    private Rect screen;
    private int behind;
    /** large: with the phone's largest letters words side by side do not fit. */
    private boolean large, fresh = true;

    // ---- coming and going

    @Override protected void onCreate(Bundle b) {
        App.countEnds(this);                        // first: when drawing the preview has ended the app, the look is put aside before it is drawn again
        super.onCreate(b);
        screen = getWindowManager().getMaximumWindowMetrics().getBounds();
        large = getResources().getConfiguration().fontScale > 1.3f;
        behind = Prefs.of(this).getInt(BEHIND, Backdrop.HOME);
        if (behind == PICTURE && !file().exists()) behind = Backdrop.HOME;
        fit();
        all = new FrameLayout(this);
        page = new Page(this);
        all.addView(page);
        Ui.clearOfBars(this, page, Ui.dp(this, 14));
        setContentView(all);
        Looks.add(this);
        behind(behind);
        toStrip = b == null && getIntent().getBooleanExtra(STRIP, false);
    }

    /** Every length of the panel hangs on this one number, and the service has another one while the phone lies on its side. */
    private void fit() { U.fit(Math.min(screen.width(), screen.height()), Math.max(screen.width(), screen.height()), Looks.chosen().get(Skin.SIZE)); }

    /** The page was open already, below the one that leads to the strip. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        toStrip = i.getBooleanExtra(STRIP, false);
    }

    @Override protected void onResume() {
        super.onResume();
        fit();
        sample.again(!fresh);
        fresh = false;
        for (Part p : parts) p.kept();
        aside();
        back();
        judge();                                    // the glass may have come or gone meanwhile, and a pop-up may have to be readable too
        hint();
        if (toStrip) toStrip();
    }

    private void toStrip() {
        toStrip = false;
        placed(() -> { if (strip.getVisibility() == View.VISIBLE) list.scrollTo(0, strip.getTop()); });
    }

    /** Once, as soon as everything has its new place, and before anybody sees it there. */
    private void placed(Runnable r) {
        list.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                r.run();
                return true;
            }
        });
        list.invalidate();
    }

    /** Something opens below this head: the head stays under the finger, then the list moves until all of it can be seen, or as much as there is room for. */
    void opens(View head, View below) {
        int was = place(head) - list.getScrollY();
        placed(() -> {
            int y = place(head) - was, end = place(below) + below.getHeight() - list.getHeight(), to = Math.min(place(head), Math.max(y, end));
            list.scrollTo(0, y);                        // another one may have closed above it
            if (Feel.calm(this)) list.scrollTo(0, to); else list.smoothScrollTo(0, to);
        });
    }

    private int place(View v) {
        Rect r = new Rect();
        list.offsetDescendantRectToMyCoords(v, r);
        return r.top;
    }

    /** A finger that is still on a slider, or a code half typed: what stands there counts, whole. */
    @Override protected void onPause() {
        super.onPause();
        Looks.keep(this);
    }

    @Override protected void onStop() {
        super.onStop();
        if (DropService.running != null) DropService.running.fit();
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        Looks.remove(this);
        sample.close();
        work.shutdownNow();
        files.shutdown();                           // what was begun or waits comes to its end
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        page.requestLayout();
    }

    /** On the one thread for pictures and long sums. Whatever waits there when the page closes is dropped. */
    void later(Runnable r) { on(work, r); }

    /** On the one thread for files, and to its end: the page may be gone by then. */
    void surely(Runnable r) { on(files, r); }

    /** An error there must not end the app: nothing on them is worth that. */
    private static void on(ExecutorService which, Runnable r) {
        try {
            which.execute(() -> {
                try {
                    r.run();
                } catch (RuntimeException | LinkageError | OutOfMemoryError e) {
                    Trail.add("look page: " + e);
                }
            });
        } catch (RejectedExecutionException e) { /* the page is gone */ }
    }

    /** Back on the main thread, unless the page is gone. */
    void now(Runnable r) { h.post(() -> { if (!isDestroyed()) r.run(); }); }

    // ---- the look has changed

    /** In every frame while a finger drags: nothing here may make objects or lay out text. */
    @Override public void skin(Skin s) {
        for (Part p : parts) p.show(Looks.chosen());
        undoable();
    }

    @Override public void kept(Skin s) {
        for (Part p : parts) p.kept();
        undoable();
        if (stale) quiet();
        judge();
    }

    private void undoable() {
        boolean can = Looks.canUndo();
        for (TextView t : undos) {
            t.setEnabled(can);
            t.setAlpha(can ? 1 : .4f);
        }
    }

    private void undo() {
        focus();
        colours.mine(() -> Looks.undo(this));
    }

    /** Whoever types is done with it: the field gives its text away before something else changes the look. */
    void focus() {
        View v = all.findFocus();
        if (v == null) return;
        v.clearFocus();
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    // ---- the frame: what stays in place, and the list below it

    /** The preview gets its share of the height; in a window that is too low for it there are only its buttons. */
    private final class Page extends LinearLayout {
        Page(Context c) {
            super(c);
            setOrientation(VERTICAL);
            build(this);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight(), full = MeasureSpec.getSize(hs), high = full - getPaddingTop() - getPaddingBottom();
            float side = Math.min(screen.width(), screen.height()), scale = Math.min(SCALE, (w - Ui.dp(getContext(), 12 + COLUMN)) / side);
            // the window's own height, not what a keyboard leaves of it: somebody who types a colour wants to see it
            boolean low = full < Ui.dp(getContext(), LOW) || scale < .3f;
            top.setVisibility(low ? GONE : VISIBLE);
            slim.setVisibility(low ? VISIBLE : GONE);
            if (!low) {
                sample.scale(scale);
                top.getLayoutParams().height = Math.round(high * SHARE);
            }
            super.onMeasure(ws, hs);
        }
    }

    private void build(LinearLayout into) {
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.text(this, getString(R.string.customize), 22, 0xFFFFFFFF, false);
        name.setTypeface(Look.light(this));
        name.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 8));
        name.setAccessibilityHeading(true);
        top.addView(name);
        LinearLayout row = new LinearLayout(this);
        FrameLayout frame = new FrameLayout(this);
        sample = new Sample(this, screen, SCALE, this::later, this::moved);
        frame.addView(sample, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        closed = Ui.text(this, getString(R.string.look_pull), 14, 0xFFFFFFFF, true);
        closed.setBackground(Ui.box(this, 0xB0000000, 0));
        closed.setPadding(Ui.dp(this, 14), Ui.dp(this, 7), Ui.dp(this, 14), Ui.dp(this, 7));
        closed.setVisibility(View.GONE);
        frame.addView(closed, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        row.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout column = new LinearLayout(this), choices = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        choices.setOrientation(LinearLayout.VERTICAL);
        int[] words = {R.string.look_home, R.string.look_dark, R.string.look_white, R.string.look_own};
        for (int i = 0; i < words.length; i++) {
            int me = i;
            TextView t = Ui.small(this, getString(words[i]), false, () -> choose(me));
            grounds.add(t);
            narrow(t);
            choices.addView(t, Ui.wide(this, i == 0 ? 0 : 6));
        }
        forget = Ui.small(this, getString(R.string.look_forget), false, this::forget);
        forget.setBackground(null);
        narrow(forget);
        choices.addView(forget, Ui.wide(this, 0));
        ScrollView s = new ScrollView(this);
        s.setVerticalFadingEdgeEnabled(true);
        s.setVerticalScrollBarEnabled(false);
        s.addView(choices);
        column.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        TextView real = Ui.small(this, getString(R.string.look_real), false, this::real), undo = undoButton();
        narrow(real);
        narrow(undo);
        column.addView(real, Ui.wide(this, 8));
        column.addView(undo, Ui.wide(this, 6));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        p.leftMargin = Ui.dp(this, 12);
        row.addView(column, p);
        top.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        into.addView(top);

        slim = new Ui.Flow(this);
        slim.setPadding(0, Ui.dp(this, 6), 0, 0);
        slim.addView(Ui.small(this, getString(R.string.look_real), false, this::real));
        slim.addView(undoButton());
        slim.setVisibility(View.GONE);
        into.addView(slim);

        hint = new LinearLayout(this);
        hint.setGravity(Gravity.CENTER_VERTICAL);
        hint.setOrientation(large ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        hint.setBackground(Ui.box(this, Look.PANEL, Look.YELLOW));
        hint.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        hint.setVisibility(View.GONE);
        into.addView(hint, Ui.wide(this, 10));

        list = new Steady(this);
        list.setVerticalFadingEdgeEnabled(true);
        list.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            h.removeCallbacks(rests);
            if (hint.getVisibility() == View.INVISIBLE) h.postDelayed(rests, REST);
        });
        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        cards.setPadding(0, 0, 0, Ui.dp(this, 28));
        list.addView(cards);
        into.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        aside = Ui.card(cards);
        aside.setVisibility(View.GONE);
        parts.add(shelf = new Shelf(this, cards));
        parts.add(colours = new Colours(this, cards));
        glass();
        movement();
        shape();
        strip();
        extras();
        parts.add(share = new Share(this, cards));
        everything();
    }

    /** Beside the preview the letters grow only so far, or half of the buttons would be out of sight. */
    private void narrow(TextView t) { if (large) t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13 * 1.3f); }

    private TextView undoButton() {
        TextView t = Ui.small(this, getString(R.string.look_undo), false, this::undo);
        undos.add(t);
        return t;
    }

    // ---- a card with a title and, once something in it differs from where the look began, "Reset"

    /** A part of the page that shows something of the look. */
    interface Part {
        /** Comes in every frame while a finger drags. */
        void show(Skin s);
        /** The finger is up: what takes longer. */
        void kept();
    }

    static class Card implements Part {
        final LookActivity a;
        final LinearLayout in;
        final List<Part> rows = new ArrayList<>();
        private final TextView reset;
        private Skin start;

        Card(LookActivity a, ViewGroup into, int title) {
            this.a = a;
            in = Ui.card(into);
            in.setPadding(in.getPaddingLeft(), 0, in.getPaddingRight(), in.getPaddingBottom());
            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setMinimumHeight(Ui.dp(a, 44));
            TextView t = Ui.text(a, a.getString(title), 14, Look.CYAN, false);
            t.setAccessibilityHeading(true);
            head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            reset = Ui.text(a, a.getString(R.string.look_reset), 13, Look.YELLOW, true);
            reset.setGravity(Gravity.CENTER_VERTICAL);
            reset.setMinHeight(Ui.dp(a, 44));
            reset.setPadding(Ui.dp(a, 28), 0, Ui.dp(a, 4), 0);
            reset.setOnClickListener(v -> {
                a.focus();
                a.set(reset(Looks.chosen(), Looks.start(a)));
                a.sample.open();
            });
            reset.setVisibility(View.INVISIBLE);
            head.addView(reset);
            in.addView(head);
        }

        /** Whether something in here is another value than in that look, and the look with these values as they are there. */
        boolean differs(Skin s, Skin start) { return false; }
        Skin reset(Skin s, Skin start) { return s; }

        @Override public void show(Skin s) {
            for (int i = 0; i < rows.size(); i++) rows.get(i).show(s);
            if (start == null) start = Looks.start(a);
            int v = differs(s, start) ? View.VISIBLE : View.INVISIBLE;     // its place stays free, or the title would jump under the finger
            if (reset.getVisibility() != v) reset.setVisibility(v);
        }

        @Override public void kept() {
            start = Looks.start(a);
            for (Part p : rows) p.kept();
            show(Looks.chosen());
        }
    }

    /** One with numbers from..to of the look, and more..last too if that is not -1. */
    private Card numbers(int title, int from, int to, int more, int last) {
        Card c = new Card(this, cards, title) {
            @Override boolean differs(Skin s, Skin start) { return s.differs(start, from, to) || more >= 0 && s.differs(start, more, last); }

            @Override Skin reset(Skin s, Skin start) {
                Skin t = s.reset(start, from, to);
                return more < 0 ? t : t.reset(start, more, last);
            }
        };
        parts.add(c);
        return c;
    }

    /** A new look that counts at once: one step for undo. */
    void set(Skin s) {
        Looks.set(s);
        Looks.keep(this);
    }

    /** "Save" behind a look that has just been pasted. */
    void keepAs(String name) {
        list.scrollTo(0, 0);
        shelf.save(name);
    }

    /** The preview opens if it was closed, so that the change is seen. */
    void see() { sample.open(); }

    // ---- a slider

    private final class Slide implements Part {
        final int which;
        final Ui.Num num;
        final Ui.Bar bar;
        final LinearLayout box = new LinearLayout(LookActivity.this);
        /** What it takes to show the change in the preview, once the finger is up. */
        private final Runnable then;
        /** The softness ends sooner than what may be stored: from 90 on no phone makes the glass any softer, and the rest of the way would do nothing. */
        private final int most;

        /** form: with %s for the number. none: a word for 0, or 0. */
        Slide(Card into, int which, int name, int form, int none, Runnable then) {
            this.which = which;
            this.then = then;
            most = which == Skin.BLUR ? 90 : Skin.MAX[which];
            box.setOrientation(LinearLayout.VERTICAL);
            LinearLayout head = new LinearLayout(LookActivity.this);
            head.setPadding(0, Ui.dp(LookActivity.this, 8), 0, 0);
            TextView t = Ui.text(LookActivity.this, getString(name), 16, 0xFFFFFFFF, false);
            head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            head.addView(num = new Ui.Num(LookActivity.this, getString(form), which == Skin.WIDTH, none == 0 ? null : getString(none), shown(Skin.MIN[which]), shown(most)));
            box.addView(head);
            bar = new Ui.Bar(LookActivity.this, Skin.MIN[which], most, of(Looks.chosen()), this::move);
            bar.setContentDescription(getString(name));
            box.addView(bar);
            into.in.addView(box);
            into.rows.add(this);
            GestureDetector twice = new GestureDetector(LookActivity.this, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }

                @Override public boolean onDoubleTap(MotionEvent e) {
                    bar.back();
                    return true;
                }
            });
            head.setOnTouchListener((v, e) -> twice.onTouchEvent(e));
            num.show(shown(bar.value()));
        }

        /** "When the glass is complete" is shown as the part of the way it stands for. */
        private int shown(int v) { return which == Skin.ARRIVE ? Math.round(25 + .7f * v) : v; }

        private int of(Skin s) { return Math.min(s.get(which), most); }

        private void move(int v, boolean last) {
            num.show(shown(v));
            Looks.set(Looks.chosen().with(which, v));
            if (!last) return;
            Looks.keep(LookActivity.this);
            then.run();
        }

        @Override public void show(Skin s) {
            if (bar.show(of(s))) num.show(shown(of(s)));
        }

        @Override public void kept() {
            bar.start(of(Looks.start(LookActivity.this)));
            bar.setStateDescription(num.text());
        }

        /** Grey, and no finger moves it. */
        void lock(boolean on) {
            box.setAlpha(on ? .35f : 1);
            boolean held = on && bar.dragged();
            bar.lock(on);
            if (!held) return;                          // else another finger took the glass away meanwhile, and nobody will say when this one is lifted
            show(Looks.now());
            sample.post(() -> Looks.keep(LookActivity.this));
        }
    }

    // ---- a few words side by side, one of them chosen

    static final class Choice {
        private final Activity a;
        private final LinearLayout row;
        private final java.util.function.IntConsumer tap;
        private final int[] words;
        private int now = -1;
        private boolean locked;

        Choice(Activity a, LinearLayout into, boolean large, java.util.function.IntConsumer tap, int... words) {
            this.a = a;
            this.tap = tap;
            this.words = words;
            row = new LinearLayout(a);
            row.setOrientation(large ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            into.addView(row, Ui.wide(a, 6));
        }

        void show(int v) {
            if (v == now) return;
            now = v;
            row.removeAllViews();
            boolean down = row.getOrientation() == LinearLayout.VERTICAL;
            for (int i = 0; i < words.length; i++) {
                int me = i;
                LinearLayout.LayoutParams p = down ? Ui.wide(a, i == 0 ? 0 : 6) : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
                if (!down && i > 0) p.leftMargin = Ui.dp(a, 6);
                TextView t = Ui.small(a, a.getString(words[i]), i == now, () -> { if (!locked && me != now) tap.accept(me); });
                t.setSelected(i == now);
                t.setPadding(Ui.dp(a, 6), t.getPaddingTop(), Ui.dp(a, 6), t.getPaddingBottom());
                row.addView(t, p);
            }
        }

        void lock(boolean on) {
            locked = on;
            row.setAlpha(on ? .35f : 1);
        }
    }

    private void name(LinearLayout into, int s) {
        TextView t = Ui.text(this, getString(s), 16, 0xFFFFFFFF, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        into.addView(t);
    }

    private TextView more(LinearLayout into, int s) {
        TextView t = Ui.text(this, getString(s), 13, Look.TEXT2, false);
        t.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        into.addView(t);
        return t;
    }

    /** What belongs to the phone and not to a look: stored at once, no step for undo. */
    private void own(Card into, int name, String key, int or, int... words) {
        name(into.in, name);
        Choice[] c = new Choice[1];
        c[0] = new Choice(this, into.in, large, v -> {
            Prefs.put(this, key, v);
            c[0].show(v);
        }, words);
        c[0].show(Prefs.of(this).getInt(key, or));
    }

    // ---- the cards with numbers

    private void glass() {
        Card c = numbers(R.string.glass, Skin.BLUR, Skin.GLOW, -1, -1);
        LinearLayout without = new LinearLayout(this);
        without.setOrientation(LinearLayout.VERTICAL);
        without.addView(Ui.text(this, getString(R.string.look_none), 14, Look.STATUS, false));
        without.addView(Ui.button(this, getString(R.string.look_use_glass), true, () -> {
            focus();
            Looks.switched(this, true);
            see();
        }), Ui.wide(this, 8));
        c.in.addView(without);
        Where where = new Where(c.in);
        c.rows.add(where);
        List<Slide> l = List.of(new Slide(c, Skin.BLUR, R.string.look_blur, R.string.look_number, R.string.look_blur_none, this::see), new Slide(c, Skin.DIM, R.string.look_dim, R.string.look_percent, 0, this::see),
                new Slide(c, Skin.SEE, R.string.look_see, R.string.look_percent, R.string.look_see_none, this::see), new Slide(c, Skin.RIM, R.string.look_rim, R.string.look_percent, 0, this::see),
                new Slide(c, Skin.BEND, R.string.look_bend, R.string.look_number, 0, this::see), new Slide(c, Skin.TINT, R.string.look_tint, R.string.look_percent, R.string.look_tint_none, this::see),
                new Slide(c, Skin.GLOW, R.string.look_glow, R.string.look_percent, 0, this::see));
        LinearLayout ground = new LinearLayout(this);
        ground.setOrientation(LinearLayout.VERTICAL);
        name(ground, R.string.look_ground);
        int[] costs = {R.string.look_ground_still_more, R.string.look_ground_slow_more, R.string.look_ground_live_more};
        TextView[] cost = new TextView[1];
        Choice[] way = new Choice[1];
        // the phone softens all of the screen or nothing. Where only the cards are soft, that is made from pictures, however live it was wished for
        Runnable costing = () -> cost[0].setText(costs[Looks.chosen().sharp ? Math.min(1, Prefs.ground(this)) : Prefs.ground(this)]);
        way[0] = new Choice(this, ground, large, v -> {
            Prefs.ground(this, v);              // the dropdown decides anew at once how its glass is made
            way[0].show(v);
            costing.run();
        }, R.string.look_ground_still, R.string.look_ground_slow, R.string.look_ground_live);
        cost[0] = more(ground, costs[0]);
        way[0].show(Prefs.ground(this));
        c.in.addView(ground);
        c.rows.add(new Part() {
            private int glassy = -1;

            @Override public void show(Skin s) {
                if (glassy == (s.glassy ? 1 : 0)) return;
                glassy = s.glassy ? 1 : 0;
                without.setVisibility(s.glassy ? View.GONE : View.VISIBLE);
                for (Slide x : l) if (x.which != Skin.DIM) x.lock(!s.glassy);           // the darkness is there without glass too
                way[0].lock(!s.glassy);
                where.lock(!s.glassy);
            }

            @Override public void kept() { costing.run(); }
        });
    }

    /**
     * Which parts are glass at all. No values of their own: each stands for the number that makes its part glass, so the slider for that goes along, and a slider at its lower end
     * switches off here too.
     */
    private final class Where implements Part {
        private final int[] which = {Skin.BLUR, Skin.SEE, Skin.TINT}, before = new int[3];
        private final Ui.Toggle[] on = new Ui.Toggle[which.length];
        private final Ui.Apart row = new Ui.Apart(LookActivity.this, large);
        private Skin start;
        private boolean locked;

        Where(LinearLayout into) {
            LookActivity a = LookActivity.this;
            name(into, R.string.look_where);
            int[] words = {R.string.look_where_behind, R.string.look_where_cards, R.string.look_where_tiles};
            for (int i = 0; i < on.length; i++) {
                int me = i;
                LinearLayout cell = new LinearLayout(a) {
                    @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo n) {
                        super.onInitializeAccessibilityNodeInfo(n);
                        n.setClassName(android.widget.Switch.class.getName());
                        n.setCheckable(true);
                        n.setChecked(on[me].on);
                    }
                };
                cell.setGravity(Gravity.CENTER_VERTICAL);
                cell.setMinimumHeight(Ui.dp(a, 48));
                cell.setContentDescription(getString(words[i]));
                on[i] = new Ui.Toggle(a, Looks.chosen().get(which[i]) > 0);
                cell.addView(on[i], new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 21)));
                TextView t = Ui.text(a, getString(words[i]), 14, 0xFFFFFFFF, false);
                t.setPadding(Ui.dp(a, 7), 0, 0, 0);
                cell.addView(t);
                cell.setOnClickListener(v -> tap(me));
                row.addView(cell);
            }
            into.addView(row, Ui.wide(a, 2));
        }

        private void tap(int i) {
            if (locked) return;
            focus();
            set(Looks.chosen().with(which[i], on[i].on ? 0 : before[i]));
            see();
        }

        @Override public void show(Skin s) { for (int i = 0; i < on.length; i++) on[i].set(s.get(which[i]) > 0); }

        /** What an area had when it was glass the last time; in another look what that one has. */
        @Override public void kept() {
            Skin s = Looks.chosen(), from = Looks.start(LookActivity.this);
            for (int i = 0; i < on.length; i++) {
                if (s.get(which[i]) > 0) before[i] = s.get(which[i]);
                else if (!from.equals(start) || before[i] == 0) before[i] = from.get(which[i]) > 0 ? from.get(which[i]) : Skin.of(s.glassy ? s.base : Skin.GLASS).get(which[i]);
            }
            start = from;
        }

        void lock(boolean v) {
            locked = v;
            row.setAlpha(v ? .35f : 1);
        }
    }

    private void movement() {
        Card c = numbers(R.string.look_movement, Skin.SWEEP, Skin.BOUNCE, Skin.GIVE, Skin.GLITCH);
        Runnable again = () -> sample.again();
        Slide sweep = new Slide(c, Skin.SWEEP, R.string.look_sweep, R.string.look_percent, 0, again);
        new Slide(c, Skin.PRESS, R.string.look_press, R.string.look_percent, 0, () -> sample.press());
        List<Slide> l = List.of(sweep, new Slide(c, Skin.MELT, R.string.look_melt, R.string.look_percent, 0, again), new Slide(c, Skin.ARRIVE, R.string.look_arrive, R.string.look_after_part, 0, again));
        new Slide(c, Skin.SPEED, R.string.look_speed, R.string.look_percent, 0, again);
        new Slide(c, Skin.BOUNCE, R.string.look_bounce, R.string.look_percent, 0, again);
        new Slide(c, Skin.GIVE, R.string.look_give, R.string.look_number, 0, () -> sample.stretch());
        new Slide(c, Skin.EDGE, R.string.look_edge, R.string.look_percent, 0, again);
        c.rows.add(new Part() {
            @Override public void show(Skin s) { for (Slide x : l) x.lock(!s.glassy); }          // movements of the glass: without it they would change nothing
            @Override public void kept() { }
        });
        name(c.in, R.string.look_glitch);
        Choice g = new Choice(this, c.in, large, v -> {
            focus();
            set(Looks.chosen().with(Skin.GLITCH, v));
            sample.again();
        }, R.string.look_off, R.string.look_sometimes, R.string.look_always);
        c.rows.add(new Part() {
            @Override public void show(Skin s) { g.show(s.get(Skin.GLITCH)); }
            @Override public void kept() { }
        });
        TextView t = Ui.text(this, getString(R.string.look_every), 13, Look.CYAN, false);
        t.setPadding(0, Ui.dp(this, 16), 0, 0);
        c.in.addView(t);
        own(c, R.string.look_calm, Feel.CALM, 0, R.string.look_calm_phone, R.string.look_always, R.string.look_calm_less);
        own(c, R.string.look_buzz, Feel.BUZZ, Feel.BEFORE, R.string.look_off, R.string.look_buzz_before, R.string.look_buzz_more);
    }

    private void shape() {
        Card c = numbers(R.string.look_shape, Skin.SIZE, Skin.SHAPE, -1, -1);
        new Slide(c, Skin.SIZE, R.string.look_size, R.string.look_percent, 0, this::see);
        new Slide(c, Skin.ROUND, R.string.look_round, R.string.look_number, 0, this::see);
        new Slide(c, Skin.WIDTH, R.string.look_width, R.string.look_number, R.string.look_no_width, this::see);
        name(c.in, R.string.look_tiles);
        LinearLayout row = new LinearLayout(this);
        String[] names = getResources().getStringArray(R.array.look_shapes);
        Chips.Form[] forms = new Chips.Form[names.length];
        for (int i = 0; i < forms.length; i++) {
            int me = i;
            Chips.Form f = forms[i] = new Chips.Form(this, i);
            f.setContentDescription(names[i]);
            f.setOnClickListener(v -> {
                focus();
                set(Looks.chosen().with(Skin.SHAPE, me));
                see();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.leftMargin = Ui.dp(this, 6);
            row.addView(f, p);
        }
        c.in.addView(row, Ui.wide(this, 8));
        c.rows.add(new Part() {
            @Override public void show(Skin s) { for (int i = 0; i < forms.length; i++) forms[i].on(i == s.get(Skin.SHAPE)); }
            @Override public void kept() { for (Chips.Form f : forms) f.setSelected(f.on); }
        });
    }

    /** Only while there is a strip. */
    private void strip() {
        Card c = numbers(R.string.look_strip, Skin.STRIP, Skin.MIRROR, -1, -1);
        strip = c.in;
        more(c.in, R.string.look_strip_text);
        new Slide(c, Skin.STRIP, R.string.look_strength, R.string.look_percent, 0, () -> { });
        new Slide(c, Skin.FADE, R.string.look_length, R.string.look_pixels, 0, () -> { });
        c.in.addView(Ui.button(this, getString(R.string.look_strip_apps), false, this::openExtras), Ui.wide(this, 8));
        c.rows.add(new Part() {
            @Override public void show(Skin s) { }
            @Override public void kept() { c.in.setVisibility(Extras.chosen(LookActivity.this, Extras.STRIP) ? View.VISIBLE : View.GONE); }
        });
    }

    private void extras() {
        LinearLayout l = Ui.card(cards);
        if (Extras.any()) {
            Ui.title(l, R.string.extras).setAccessibilityHeading(true);
            l.addView(Ui.text(this, getString(R.string.look_extras), 14, Look.STATUS, false));
            l.addView(Ui.button(this, getString(R.string.look_extras_open), false, this::openExtras), Ui.wide(this, 12));
        }
        TextView t = Ui.text(this, getString(R.string.look_safe), 14, Look.YELLOW, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        l.addView(t);
    }

    private void openExtras() { startActivity(new Intent(this, ExtrasPage.class)); }

    // ---- all of it as in version 1.0

    private void everything() {
        sure = new LinearLayout(this);
        sure.setOrientation(LinearLayout.VERTICAL);
        cards.addView(sure, Ui.wide(this, 16));
        everything(false);
    }

    private void everything(boolean ask) {
        sure.removeAllViews();
        if (!ask) {
            sure.addView(Ui.button(this, getString(R.string.look_all), false, () -> {
                focus();
                everything(true);
                list.post(() -> list.fullScroll(View.FOCUS_DOWN));
            }), Ui.wide(this, 0));
            return;
        }
        TextView t = Ui.text(this, getString(R.string.look_all_sure), 16, 0xFFFFFFFF, false);
        t.setGravity(Gravity.CENTER);
        sure.addView(t, Ui.wide(this, 0));
        LinearLayout row = new LinearLayout(this);
        TextView[] b = {Ui.button(this, getString(R.string.look_yes), true, () -> {
            Looks.use(this, Skin.of(Skin.GLASS));            // what a phone starts with
            everything(false);
            see();
        }), Ui.button(this, getString(R.string.look_no), false, () -> everything(false))};
        for (int i = 0; i < b.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.leftMargin = Ui.dp(this, 10);
            row.addView(b[i], p);
        }
        sure.addView(row, Ui.wide(this, 10));
    }

    // ---- a look that was put aside after two errors

    private void aside() {
        boolean there = Looks.aside(this) != null;
        aside.setVisibility(there ? View.VISIBLE : View.GONE);
        aside.removeAllViews();
        if (!there) return;
        aside.addView(Ui.text(this, getString(R.string.look_aside), 15, 0xFFFF6B8B, false));
        Ui.Flow f = new Ui.Flow(this);
        f.addView(Ui.small(this, getString(R.string.look_try), true, () -> {
            focus();
            Looks.again(this);
            aside();
            see();
            hint();
        }));
        f.addView(Ui.small(this, getString(R.string.look_delete), false, () -> {
            String line = Looks.aside(this);
            Looks.forget(this);
            aside();
            say(getString(R.string.look_deleted_aside), R.string.look_undo, () -> {
                Looks.aside(this, line);
                aside();
            });
        }));
        aside.addView(f, Ui.wide(this, 10));
    }

    // ---- the line below the preview

    private CharSequence said;
    private int button;
    private Runnable act;
    /** What Guard found in the look in use: null when all is well. */
    private String weak;
    private Skin better;
    /** The look that was judged last, whether the phone made no glass then, and whether what floats counted too. */
    private volatile Skin judged;
    private boolean flat, floats;
    /** It has stood there long enough, and only waits until something else happens. */
    private boolean stale;
    private final Runnable quiet = () -> {
        if (list.held) h.postDelayed(this.quiet, REST);          // it would move the list under the finger
        else if (button == R.string.look_undo) stale = true; else quiet();
    };

    /** Something the page has to say, for a while; with "Undo" behind it as long as nothing else is changed. button: 0 for none. */
    void say(CharSequence s, int button, Runnable act) {
        said = s;
        this.button = button;
        this.act = act;
        stale = false;
        h.removeCallbacks(quiet);
        h.postDelayed(quiet, SAID);
        hint();
    }

    void say(int s) { say(getString(s), 0, null); }

    /** That is what stands there, with this behind its button. */
    boolean says(Runnable act) { return said != null && this.act == act; }

    private void quiet() {
        h.removeCallbacks(quiet);
        stale = false;
        said = null;
        act = null;
        hint();
    }

    /**
     * Whether everything can be read, worked out beside the main thread: the way to a better look may lead over some thousand others. Where the phone makes no glass right now,
     * the page only says why: that passes, colours take a shade that can be read by themselves, and a better look for solid cards would be one without glass for ever.
     */
    private void judge() {
        Skin c = Looks.chosen();
        boolean none = c.glassy && Sample.route(this) == Glass.FLAT, floats = Extras.chosen(this, Extras.VOLUME) || Extras.chosen(this, Extras.POP);
        if (c.equals(judged) && none == flat && floats == this.floats) return;
        judged = c;
        flat = none;
        this.floats = floats;
        if (none) {
            weak = null;
            better = null;
            hint();
            return;
        }
        later(() -> {
            if (c != judged) return;                    // while this waited its turn another one came
            List<Guard.Weak> l = Guard.check(c, false), in = floats ? Guard.check(c, true) : List.of();
            boolean pane = l.isEmpty() || !in.isEmpty() && in.get(0).has / in.get(0).wants < l.get(0).has / l.get(0).wants;
            List<Guard.Weak> worst = pane ? in : l;
            Skin b = worst.isEmpty() ? null : Guard.better(c, floats);
            String t = worst.isEmpty() ? null : words(c, worst, pane, b == null);
            now(() -> {
                if (c != judged || flat || floats != this.floats) return;          // another one meanwhile, which is judged too
                if (!c.equals(Looks.chosen())) {                // a finger is on a slider: nothing may move under it. It is asked again when that is lifted
                    judged = null;
                    return;
                }
                weak = t;
                better = b;
                hint();
            });
        });
    }

    private String words(Skin s, List<Guard.Weak> l, boolean floats, boolean stuck) {
        int what = l.get(0).what;
        int[] names = {R.string.look_weak_titles, R.string.look_weak_texts, R.string.look_weak_icons, R.string.look_weak_lit, R.string.look_weak_foot, R.string.look_weak_clock, R.string.look_weak_tiles};
        int where = !s.glassy && what != Guard.FOOT ? R.string.look_on_cards : Guard.white(s, what, floats) ? R.string.look_over_white : R.string.look_over_black;
        String t = getString(where, getString(names[what]));
        if (!stuck) return t;
        if (s.glassy) return t + " " + getString(R.string.look_less);
        for (Guard.Weak w : l) {                        // without glass the way out is another colour for them; what is switched on needs none, see Skin.face()
            if (w.what == Guard.ICONS) return t + " " + getString(s.plain == 0xFF000000 ? R.string.look_darker_icons : R.string.look_lighter_icons);
        }
        return t;
    }

    /** Why there is no glass although the look has some, or null. */
    private String solid() {
        if (!Looks.chosen().glassy || Sample.route(this) != Glass.FLAT) return null;
        return getString(SemBlur.REDUCED.equals(SemBlur.off(this)) ? R.string.glass_reduced : R.string.glass_blind);
    }

    /** What the page has to say goes first, then why the preview is solid, then what can hardly be read. */
    private void hint() {
        String solid = said == null ? solid() : null;
        CharSequence s = said != null ? said : solid != null ? solid : weak;
        int b = said != null ? button : solid != null || better == null ? 0 : R.string.look_better;
        Runnable r = said != null ? act : () -> {
            Skin to = better;
            if (to == null) return;
            focus();
            set(to);
            see();
        };
        hint.removeAllViews();
        hint.setMinimumHeight(0);
        if (s != null) hint.setVisibility(View.VISIBLE);
        else if (hint.getVisibility() != View.GONE) empty();
        if (s != null) {
            TextView t = Ui.text(this, s, 14, 0xFFFFFFFF, false);
            hint.addView(t, new LinearLayout.LayoutParams(large ? ViewGroup.LayoutParams.MATCH_PARENT : 0, ViewGroup.LayoutParams.WRAP_CONTENT, large ? 0 : 1));
            t.setMinHeight(Ui.dp(this, 24));
            if (b != 0) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (large) p.topMargin = Ui.dp(this, 6); else p.leftMargin = Ui.dp(this, 10);
                hint.addView(Ui.small(this, getString(b), true, () -> {
                    if (said != null) quiet();
                    if (r != null) r.run();
                }), p);
            }
        }
    }

    /** So long the list has to rest before the empty line above it goes, ms. */
    private static final int REST = 300;
    private final Runnable rests = () -> {
        if (hint.getVisibility() != View.INVISIBLE) return;
        if (list.held) h.postDelayed(this.rests, REST);
        else empty();
    };

    /** The line has nothing to say any more. Where the list could not make up for its going, being at its top, it stays there empty until that has been moved. */
    private void empty() {
        boolean stays = hint.getHeight() > 0 && list.getScrollY() < hint.getHeight() + Ui.dp(this, 10);
        hint.setMinimumHeight(stays ? hint.getHeight() : 0);
        hint.setVisibility(stays ? View.INVISIBLE : View.GONE);
    }

    /** What is in it keeps its place on the screen when the line above it comes, goes or grows: nobody must hit another slider because of it. Only then: when a keyboard goes, it moves along with the preview. */
    private final class Steady extends ScrollView {
        private int line;
        /** A finger is on it. */
        boolean held;

        Steady(Context c) { super(c); }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            held = a != MotionEvent.ACTION_UP && a != MotionEvent.ACTION_CANCEL;
            return super.dispatchTouchEvent(e);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int now = hint.getVisibility() == View.GONE ? 0 : hint.getHeight() + Ui.dp(LookActivity.this, 10);          // it has its new place already
            int y = getScrollY(), by = isLaidOut() ? now - line : 0;            // first: at its end the list moves by itself when it gets more room
            super.onLayout(changed, l, t, r, b);
            line = now;
            if (by != 0) scrollTo(0, y + by);
        }
    }

    // ---- what lies behind the preview

    private File file() { return new File(getFilesDir(), "behind"); }

    private void choose(int which) {
        focus();
        if (which == PICTURE && (behind == PICTURE || !file().exists())) {
            ask(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK);
            return;
        }
        behind(which);
        see();
    }

    private void behind(int which) {
        behind = which;
        Prefs.put(this, BEHIND, which);
        for (int i = 0; i < grounds.size(); i++) {
            TextView t = grounds.get(i);
            boolean on = i == which;
            t.setSelected(on);
            t.setTextColor(on ? 0xFF000000 : Look.CYAN);
            t.setBackground(Ui.pressable(this, Ui.box(this, on ? Look.YELLOW : 0, on ? 0 : Look.TILE_RING)));
        }
        forget.setVisibility(which == PICTURE ? View.VISIBLE : View.GONE);
        sample.behind(picture(which), () -> {
            if (which != PICTURE) return;
            forget();
            say(R.string.look_no_picture);
        });
    }

    /** As large as the screen. For the worker thread. */
    private Callable<Bitmap> picture(int which) {
        Context c = getApplicationContext();
        int w = Math.min(screen.width(), screen.height()), t = Math.max(screen.width(), screen.height());
        File f = file();
        return () -> which == PICTURE ? cut(ImageDecoder.createSource(f), w, t) : Backdrop.draw(c, which, w, t);
    }

    /** So large that it fills the screen, and what sticks out is cut off. Never larger in memory than that. */
    private static Bitmap cut(ImageDecoder.Source s, int w, int t) throws IOException {
        return ImageDecoder.decodeBitmap(s, (d, info, x) -> {
            int iw = info.getSize().getWidth(), ih = info.getSize().getHeight();
            float k = Math.max(w / (float) iw, t / (float) ih);
            int sw = Math.max(w, Math.round(iw * k)), sh = Math.max(t, Math.round(ih * k));
            if ((long) sw * sh > 40000000L) throw new IllegalArgumentException("a picture of " + iw + " x " + ih);      // a strip of paper: it would take hundreds of MB
            d.setTargetSize(sw, sh);
            int l = (sw - w) / 2, o = (sh - t) / 2;
            d.setCrop(new Rect(l, o, l + w, o + t));
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            d.setMutableRequired(false);
        });
    }

    /** The chosen picture becomes a file of this app: the right to read the other one ends with this page. */
    private void take(Uri u) {
        int w = Math.min(screen.width(), screen.height()), t = Math.max(screen.width(), screen.height());
        File to = file(), half = new File(getFilesDir(), "behind.new");
        Context c = getApplicationContext();
        surely(() -> {
            boolean ok = false;
            try (FileOutputStream out = new FileOutputStream(half)) {
                Bitmap b = cut(ImageDecoder.createSource(c.getContentResolver(), u), w, t);
                ok = b.compress(Bitmap.CompressFormat.JPEG, 92, out);
                b.recycle();
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Trail.add("preview: no picture, " + e.getClass().getSimpleName());
            }
            boolean done = ok && half.renameTo(to);
            if (!done) half.delete();
            else Prefs.put(c, BEHIND, PICTURE);         // also when the page is gone meanwhile: then it is there the next time
            now(() -> {
                if (done) behind(PICTURE);
                else say(R.string.look_no_picture);
                see();
            });
        });
    }

    private void forget() {
        file().delete();
        behind(Backdrop.HOME);
    }

    /** The preview was opened or closed. */
    private void moved() { if (closed != null) closed.setVisibility(sample.isOpen() ? View.GONE : View.VISIBLE); }

    // ---- the real panel, over nothing but the picture

    private View full;
    /** The panel has taken the keys, so it is there. */
    private boolean came;
    private final Runnable gone = this::back, never = () -> {
        if (full == null || came) return;
        back();
        say(R.string.look_real_not);
    };

    private void real() {
        focus();
        if (!Prefs.on(this) || DropService.running == null) {
            say(!Prefs.on(this) ? R.string.state_off : R.string.look_real_setup);
            return;
        }
        if (full != null) return;
        Looks.keep(this);
        View v = full = new View(this);
        v.setBackgroundColor(0xFF000000);
        v.setOnClickListener(x -> back());
        v.setAlpha(0);                                  // the page stays to be seen until the picture is there
        all.addView(v);
        Callable<Bitmap> c = picture(behind);
        later(() -> {
            Bitmap b = null;
            try {
                b = c.call();
            } catch (Exception e) {
                Trail.add("on the real screen: " + e);
            }
            Bitmap p = b;
            now(() -> {
                if (full != v) return;
                if (p != null) v.setBackground(new BitmapDrawable(getResources(), p));
                v.setAlpha(1);
                came = false;
                h.postDelayed(() -> { if (full == v && DropService.running != null) DropService.running.open(false); }, 120);     // it looks at the screen, and there the picture has to be first
                h.postDelayed(never, SEEN);
            });
        });
    }

    private void back() {
        h.removeCallbacks(gone);
        h.removeCallbacks(never);
        if (full == null) return;
        all.removeView(full);
        full = null;
    }

    /** The panel has the keys while it is open. When they come back it is closing, and its last steps are to be seen over the picture. */
    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) {                                      // battery saving, for example, is switched in a dropdown that lies over this page
            sample.glass();
            judge();
        }
        if (full == null) return;
        if (!has) came = true;
        else if (came) h.postDelayed(gone, 450);
        if (!has) h.removeCallbacks(gone);
    }

    @Override public void onBackPressed() {
        if (full != null) back();
        else super.onBackPressed();
    }

    // ---- other apps: the phone's photo picker and its file dialog

    private Consumer<Uri> answer;

    void write(String name, Consumer<Uri> then) {
        answer = then;
        ask(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE, name), WRITE);
    }

    /** Some apps do not say that a text file is one. */
    void read(Consumer<Uri> then) {
        answer = then;
        ask(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/*", "application/octet-stream"}), READ);
    }

    private void ask(Intent i, int code) {
        try {
            startActivityForResult(i, code);
        } catch (ActivityNotFoundException | SecurityException e) {
            answer = null;
            say(R.string.look_no_app);
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent i) {
        Consumer<Uri> a = answer;
        answer = null;
        Uri u = result == RESULT_OK && i != null ? i.getData() : null;
        if (u == null) return;
        if (code == PICK) take(u);
        else if (code == WRITE) (a != null ? a : (Consumer<Uri>) share::write).accept(u);         // the page may have been made anew while the dialog was open
        else if (code == READ) (a != null ? a : (Consumer<Uri>) share::read).accept(u);
    }
}
