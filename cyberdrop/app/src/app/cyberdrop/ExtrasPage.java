package app.cyberdrop;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/** The extras: a card for each with its switch, how it is, and its options while it is on. At the end the way back from all of them. */
public final class ExtrasPage extends Activity {
    private final class Card {
        final Extras.One o;
        final Ui.Toggle on;
        final TextView state;
        final LinearLayout below;
        String drawn = "";

        Card(Extras.One o) {
            this.o = o;
            LinearLayout l = Ui.card(page);
            on = Ui.toggle(l, o.name, o.text(ExtrasPage.this), Extras.chosen(ExtrasPage.this, o), v -> Extras.on(ExtrasPage.this, o.id, v));
            l.addView(state = Ui.text(ExtrasPage.this, "", 13, Look.CYAN, false));
            l.addView(below = new LinearLayout(ExtrasPage.this));
            below.setOrientation(LinearLayout.VERTICAL);
        }

        /** The rows below stay as they are until something else has to be there, so a slider is not taken from under the finger. */
        void check() {
            boolean chosen = Extras.chosen(ExtrasPage.this, o);
            Extras.Now n = Extras.now(ExtrasPage.this, o);
            on.set(chosen && !n.broken);                // so a tap switches it on again
            if (n.hand != null) hand = n.hand;
            state.setVisibility(n.text == null ? TextView.GONE : TextView.VISIBLE);
            if (n.text != null) {
                state.setText(n.text);
                state.setTextColor(n.good ? Look.YELLOW : n.broken ? 0xFFFF6B8B : Look.CYAN);
            }
            String now = chosen + "," + n.broken + "," + anew;
            if (now.equals(drawn)) return;
            drawn = now;
            below.removeAllViews();
            if (n.broken) {
                String why = Extras.why(ExtrasPage.this, o);
                below.addView(Ui.text(ExtrasPage.this, why.substring(0, Math.min(200, why.length())), 11, Look.TEXT2, false));
                below.addView(Ui.button(ExtrasPage.this, getString(R.string.x_again), true, () -> Extras.on(ExtrasPage.this, o.id, true)), Ui.wide(ExtrasPage.this, 10));
            }
            if (!chosen || n.broken) return;
            try {
                o.options(ExtrasPage.this, below);
            } catch (RuntimeException | LinkageError e) {       // the switch above must stay within reach
                Trail.add(o.id + ": no options, " + Faults.text(e));
            }
        }
    }

    private static final int CHOOSE = 1;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final List<Card> cards = new ArrayList<>();
    private LinearLayout page, wait, undo;
    private TextView all;
    /** What the owner has to do in the phone's settings, or null. All that wait for it wait for the same, so it is said once. */
    private String hand, said;
    private Consumer<Intent> answer;
    private int anew;
    /** The look the rows were built with: some say what it holds. */
    private Skin seen;
    private boolean undoing;
    /** What was left on the phone when the last card said how undoing went; null: it says nothing about that. */
    private List<String> left;

    /** The row on the app's first page; none while no extra is finished. */
    static void row(Activity a, ViewGroup into) {
        if (!Extras.any()) return;
        LinearLayout l = Ui.card(into);
        Ui.title(l, R.string.extras);
        l.addView(Ui.text(a, a.getString(R.string.extras_more), 14, Look.STATUS, false));
        l.addView(Ui.button(a, a.getString(R.string.extras_open), false, () -> a.startActivity(new Intent(a, ExtrasPage.class))), Ui.wide(a, 12));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 28));
        s.addView(page);
        Ui.clearOfBars(this, s, Ui.dp(this, 14));
        setContentView(s);
        TextView name = Ui.text(this, getString(R.string.extras), 30, 0xFFFFFFFF, false);
        name.setTypeface(Look.light(this));
        page.addView(name);
        page.addView(all = Ui.button(this, getString(R.string.x_all), true, this::all), Ui.wide(this, 12));
        wait = Ui.card(page);
        wait.setVisibility(ViewGroup.GONE);
        for (Extras.One o : Extras.ALL) if (o.built) cards.add(new Card(o));
        undo = Ui.card(page);
        undo(false, null);
        look.run();
    }

    @Override protected void onResume() {
        super.onResume();
        Extras.onChange(this::check);
        Shell.onChange(this::check);
        Shell.wake();
        Extras.allowed(this);
        Extras.ask(this);
        h.removeCallbacks(look);
        look.run();
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(look);
        Extras.onChange(() -> {});
        Shell.onChange(() -> {});
    }

    @Override protected void onDestroy() {
        h.removeCallbacks(look);
        super.onDestroy();
    }

    /** The phone's own pages do not say when something was changed there. */
    private final Runnable look = new Runnable() {
        @Override public void run() {
            check();
            h.postDelayed(this, 1000);
        }
    };

    private void check() {
        hand = null;
        Skin s = Extras.look(this);
        if (seen != null && !s.equals(seen)) anew++;            // the owner was on the page of the look meanwhile
        seen = s;
        boolean rest = false;
        for (Card c : cards) {
            c.check();
            rest |= !c.on.on;
        }
        all.setVisibility(rest ? View.VISIBLE : View.GONE);
        if (left != null) outcome();
        if (Objects.equals(hand, said)) return;
        said = hand;
        wait.removeAllViews();
        wait.setVisibility(hand == null ? ViewGroup.GONE : ViewGroup.VISIBLE);
        if (hand == null) return;
        wait.addView(Ui.text(this, hand, 14, 0xFFFF6B8B, false));
        wait.addView(Ui.button(this, getString(R.string.x_settings), true, () -> go(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))), Ui.wide(this, 10));
    }

    /** Each one that is off. What they need from the owner is asked for once: Shizuku's question here, and the entry in the phone's settings in the card above them. */
    private void all() {
        for (Card c : cards) if (!c.on.on) Extras.on(this, c.o.id, true);
        if (Shell.state() == Shell.CLOSED) Shell.ask();
    }

    // ---- the way back

    /** What could not be undone at once may be by now. And with an extra switched on again it is no longer the last word. */
    private void outcome() {
        List<String> now = Extras.left(this);
        for (Extras.One o : Extras.ALL) if (Extras.chosen(this, o)) now = null;
        if (Objects.equals(now, left)) return;
        undo(false, now);
        left = now;
    }

    private void undo(boolean sure, List<String> left) {
        this.left = null;
        undo.removeAllViews();
        Ui.title(undo, R.string.undo);
        undo.addView(Ui.text(this, getString(sure ? R.string.undo_sure : R.string.undo_more), 14, Look.STATUS, false));
        if (left != null) {
            StringBuilder s = new StringBuilder(getString(left.isEmpty() ? R.string.undo_done : R.string.undo_part));
            for (String x : left) s.append("\n\u2022 ").append(x);
            undo.addView(Ui.text(this, s, 14, left.isEmpty() ? Look.YELLOW : 0xFFFF6B8B, false), Ui.wide(this, 10));
        }
        LinearLayout row = new LinearLayout(this);
        TextView[] b = undoing ? new TextView[] {Ui.button(this, getString(R.string.working), false, () -> {})}
                : !sure ? new TextView[] {Ui.button(this, getString(R.string.undo), false, () -> undo(true, null))}
                : new TextView[] {Ui.button(this, getString(R.string.undo), true, this::undoAll), Ui.button(this, getString(R.string.undo_no), false, () -> undo(false, null))};
        for (int i = 0; i < b.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.leftMargin = Ui.dp(this, 10);
            row.addView(b[i], p);
        }
        undo.addView(row, Ui.wide(this, 12));
    }

    private void undoAll() {
        if (undoing) return;
        undoing = true;
        undo(false, null);
        Extras.undoEverything(this, left -> {
            undoing = false;
            undo(false, left);
            this.left = Extras.left(this);
            check();
        });
        check();
    }

    // ---- rows for the options of an extra. What is chosen is stored at once and counts at once

    /** Whatever an extra does on this page. An error there is counted for it, like one of its windows, and does not end the dropdown, whose process this is. */
    void safely(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException | LinkageError e) {
            Faults f = Faults.of(this);
            String id = f.named(e);
            if (id == null) throw e;                // ours
            Log.w("CyberDrop", id, e);
            f.add(id, Faults.text(e));
            Extras.changed();
        }
    }

    /** A button of its own. main: the one that stands out. */
    void button(LinearLayout into, int name, boolean main, Runnable tap) { into.addView(Ui.button(this, getString(name), main, () -> safely(tap)), Ui.wide(this, 10)); }

    /** Builds the rows of all extras anew, when one option decides which others there are. */
    void anew() {
        anew++;
        check();
    }

    void toggle(LinearLayout into, int name, int more, String key, boolean or) { Ui.toggle(into, name, more, Prefs.of(this).getBoolean(key, or), v -> Prefs.put(this, key, v)); }

    /** Extras whose small print is open; it stays so when the rows are built anew. */
    private final Set<String> open = new HashSet<>();

    /** What is good to know and asks for nothing: one line, and a tap opens it. What the owner has to do, and what an extra changes on the phone, does not belong in here. */
    void know(LinearLayout into, String id, int... texts) {
        LinearLayout head = new LinearLayout(this), all = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(Ui.dp(this, 44));
        head.addView(Ui.text(this, getString(R.string.know), 14, Look.CYAN, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageView arrow = new ImageView(this);
        arrow.setImageDrawable(Look.icon(this, R.drawable.k_expand, Look.CYAN));
        head.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
        all.setOrientation(LinearLayout.VERTICAL);
        for (int t : texts) all.addView(Ui.text(this, getString(t), 13, Look.TEXT2, false), Ui.wide(this, all.getChildCount() == 0 ? 0 : 8));
        Runnable show = () -> {
            all.setVisibility(open.contains(id) ? View.VISIBLE : View.GONE);
            arrow.setRotation(open.contains(id) ? 180 : 0);
        };
        head.setOnClickListener(v -> {
            if (!open.remove(id)) open.add(id);
            show.run();
        });
        show.run();
        into.addView(head, Ui.wide(this, 6));
        into.addView(all);
    }

    /** A slider. name: a text with one number in it. */
    void bar(LinearLayout into, int name, int from, int to, String key, int or) {
        int v = Math.max(from, Math.min(to, Prefs.of(this).getInt(key, or)));
        TextView t = Ui.text(this, getString(name, v), 16, 0xFFFFFFFF, false);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        into.addView(t);
        into.addView(new Ui.Bar(this, from, to, v, (x, last) -> {
            t.setText(getString(name, x));
            if (last) Prefs.put(this, key, x);
        }));
    }

    /** A few words side by side, one of them chosen; stored is its number, from 0. */
    void choice(LinearLayout into, int name, String key, int or, int... words) {
        TextView t = Ui.text(this, getString(name), 16, 0xFFFFFFFF, false);
        t.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 6));
        into.addView(t);
        LinearLayout row = new LinearLayout(this);
        choice(row, key, Prefs.of(this).getInt(key, or), words);
        into.addView(row);
    }

    private void choice(LinearLayout row, String key, int now, int... words) {
        row.removeAllViews();
        for (int i = 0; i < words.length; i++) {
            int me = i;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.leftMargin = Ui.dp(this, 10);
            row.addView(Ui.button(this, getString(words[i]), i == now, () -> {
                Prefs.put(this, key, me);
                choice(row, key, me, words);
            }), p);
        }
    }

    /** Apps the owner chooses, on a page of their own; read with Extras.apps(context, key, before). before: what counts until he has chosen. */
    void apps(LinearLayout into, int name, int more, String key, String... before) {
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        words.addView(Ui.text(this, getString(name), 16, 0xFFFFFFFF, false));
        if (more != 0) words.addView(Ui.text(this, getString(more), 13, Look.TEXT2, false));
        words.addView(Ui.text(this, names(Extras.apps(this, key, before)), 14, Look.CYAN, false));
        words.setGravity(Gravity.CENTER_VERTICAL);
        words.setOnClickListener(v -> ask(new Intent(this, AppsPage.class).putExtra("key", key).putExtra("name", name).putExtra("before", before), i -> anew()));           // other rows may show the same apps
        into.addView(words);
    }

    private String names(Set<String> apps) {
        List<String> all = new ArrayList<>();
        for (String s : apps) {
            try {
                all.add(getPackageManager().getApplicationInfo(s, 0).loadLabel(getPackageManager()).toString());
            } catch (PackageManager.NameNotFoundException e) { /* not on this phone (any more) */ }
        }
        return all.isEmpty() ? getString(R.string.apps_none) : String.join(", ", all);
    }

    /** Opens another page and waits for what it brings back; null when it was left without an answer. */
    void ask(Intent i, Consumer<Intent> then) {
        answer = then;
        try {
            startActivityForResult(i, CHOOSE);
        } catch (ActivityNotFoundException | SecurityException e) {
            answer = null;
            say(e.getClass().getSimpleName());
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent i) {
        Consumer<Intent> a = answer;
        answer = null;
        if (code == CHOOSE && a != null) safely(() -> a.accept(result == RESULT_OK ? i : null));
    }

    void go(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            say(e.getClass().getSimpleName());
        }
    }

    void say(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
