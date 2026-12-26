package app.cyberdrop;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The card with the looks: the app's three, the owner's own, and what can be done with those. */
final class Shelf implements LookActivity.Part {
    /** A row that can be moved sideways where it is wider than the page. The page does not scroll meanwhile. */
    static final class Sideways extends HorizontalScrollView {
        Sideways(Context c, View row) {
            super(c);
            setHorizontalScrollBarEnabled(false);
            setHorizontalFadingEdgeEnabled(true);
            setFadingEdgeLength(Ui.dp(c, 18));
            setFillViewport(true);
            addView(row);
        }
    }

    static final int[] WORDS = {R.string.look_today, R.string.look_glass, R.string.look_clear};

    /** One place in the row. name: null for one of the app's. */
    private final class Place {
        final int base;
        final String name;
        final Skin skin;
        final Chips.Mini chip;
        final View cell;

        Place(int base, String name, Skin skin) {
            this.base = base;
            this.name = name;
            this.skin = skin;
            chip = new Chips.Mini(a);
            cell = cell(chip, name != null ? name : a.getString(WORDS[base]));
            cell.setOnClickListener(v -> tap(this));
            if (name != null) cell.setOnLongClickListener(v -> {
                a.focus();
                menu(name);
                return true;
            });
        }
    }

    private final LookActivity a;
    private final LinearLayout in, row, below;
    private final Sideways side;
    private final TextView hold;
    private final List<Place> places = new ArrayList<>();
    private Map<String, Skin> shown;
    /** The own look whose buttons are open. */
    private String menu;

    /** A look that was deleted, and which place it had. */
    private static final class Lost {
        final int at;
        final String name;
        final Skin skin;

        Lost(int at, String name, Skin skin) {
            this.at = at;
            this.name = name;
            this.skin = skin;
        }
    }

    /** What "Undo" brings back: all that were deleted since the line below the preview began to say so. */
    private final List<Lost> lost = new ArrayList<>();
    private final Runnable found = this::found;

    Shelf(LookActivity a, ViewGroup into) {
        this.a = a;
        in = Ui.card(into);
        Ui.title(in, R.string.looks).setAccessibilityHeading(true);
        row = new LinearLayout(a);
        in.addView(side = new Sideways(a, row), Ui.wide(a, 2));
        below = new LinearLayout(a);
        below.setOrientation(LinearLayout.VERTICAL);
        in.addView(below);
        in.addView(Ui.text(a, a.getString(R.string.looks_text), 13, Look.TEXT2, false), Ui.wide(a, 10));
        in.addView(hold = Ui.text(a, a.getString(R.string.looks_hold), 13, Look.TEXT2, false), Ui.wide(a, 6));
        in.addView(Ui.text(a, a.getString(R.string.looks_mark), 13, Look.TEXT2, false), Ui.wide(a, 6));
    }

    private View cell(View chip, String name) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(chip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = Ui.text(a, name, 12, Look.STATUS, false);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(t, Ui.wide(a, 4));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(a, 86 * Math.min(1.5f, Math.max(1, a.getResources().getConfiguration().fontScale))), ViewGroup.LayoutParams.WRAP_CONTENT);
        if (row.getChildCount() > 0) p.leftMargin = Ui.dp(a, 8);
        row.addView(l, p);
        return l;
    }

    /** The chips stand for what is stored, and the dot can wait until the finger is up. */
    @Override public void show(Skin s) { }

    @Override public void kept() {
        Map<String, Skin> own = Looks.own(a);
        if (!own.equals(shown) || !new ArrayList<>(own.keySet()).equals(new ArrayList<>(shown.keySet()))) fill(own);
        String name = Looks.name(a);
        Skin s = Looks.chosen();
        boolean changed = Looks.changed(a);
        for (Place p : places) {
            boolean on = p.name != null ? p.name.equals(name) : name == null && p.base == s.base;
            boolean moved = on != p.chip.on;
            p.chip.on(on);
            p.chip.show(p.skin != null ? p.skin : s.on(p.base), on && changed);
            p.cell.setSelected(on);
            String n = p.name != null ? p.name : a.getString(WORDS[p.base]);
            p.cell.setContentDescription(!on ? n : a.getString(changed ? R.string.look_changed : R.string.look_in_use, n));
            if (on && moved) side.post(() -> {
                int l = p.cell.getLeft(), r = p.cell.getRight(), x = side.getScrollX(), w = side.getWidth();
                if (l < x || r > x + w) side.smoothScrollTo(l < x ? l - Ui.dp(a, 30) : r - w + Ui.dp(a, 30), 0);
            });
        }
        hold.setVisibility(own.isEmpty() ? View.GONE : View.VISIBLE);
        if (menu != null && !own.containsKey(menu)) close();
    }

    private void fill(Map<String, Skin> own) {
        shown = own;
        row.removeAllViews();
        places.clear();
        for (int i = 0; i < WORDS.length; i++) places.add(new Place(i, null, null));
        for (Map.Entry<String, Skin> e : own.entrySet()) places.add(new Place(0, e.getKey(), e.getValue()));
        cell(new Chips.Plus(a), a.getString(R.string.look_save_this)).setOnClickListener(v -> save(null));
    }

    private void tap(Place p) {
        a.focus();
        boolean again = p.name != null && p.name.equals(Looks.name(a)) && !Looks.changed(a);       // nothing would happen: then what else can be done with it
        if (again && !p.name.equals(menu)) {
            menu(p.name);
            return;
        }
        close();
        if (p.name != null) Looks.use(a, p.name);
        else Looks.use(a, p.base);
        a.see();
    }

    private void close() {
        menu = null;
        below.removeAllViews();
    }

    // ---- what can be done with an own one

    private void menu(String name) {
        close();
        menu = name;
        TextView t = Ui.text(a, name, 16, 0xFFFFFFFF, false);
        below.addView(t, Ui.wide(a, 10));
        Ui.Flow f = new Ui.Flow(a);
        f.addView(Ui.small(a, a.getString(R.string.look_over), false, () -> over(name)));
        f.addView(Ui.small(a, a.getString(R.string.look_rename), false, () -> form(name, name)));
        f.addView(Ui.small(a, a.getString(R.string.look_copy), false, () -> {
            close();
            Skin s = Looks.own(a).get(name);
            if (s == null) return;
            Map<String, Skin> one = new LinkedHashMap<>();
            one.put(name, s);
            copy(a, Looks.lines(one));
        }));
        f.addView(Ui.small(a, a.getString(R.string.look_delete), false, () -> delete(name)));
        below.addView(f, Ui.wide(a, 8));
    }

    static void copy(LookActivity a, String s) {
        a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("look", s.trim()));
        a.say(R.string.look_copied);
    }

    private void over(String name) {
        close();
        Skin was = Looks.own(a).get(name);
        if (!Looks.save(a, name)) return;
        all();
        a.say(a.getString(R.string.look_saved_over, name), R.string.look_undo, () -> back(name, was));
    }

    private void delete(String name) {
        close();
        Map<String, Skin> m = Looks.own(a);
        if (!a.says(found)) lost.clear();
        lost.add(new Lost(new ArrayList<>(m.keySet()).indexOf(name), name, m.remove(name)));
        Looks.own(a, m);
        all();
        a.say(lost.size() == 1 ? a.getString(R.string.look_deleted, name) : a.getString(R.string.look_deleted_more, lost.size()), R.string.look_undo, found);
    }

    /** Only those: what has been done with the other looks since stays. */
    private void found() {
        Map<String, Skin> m = Looks.own(a);
        int left = 0;
        for (int i = lost.size() - 1; i >= 0; i--) {
            Lost l = lost.get(i);
            String n = Share.free(a, m, l.name, l.skin);
            if (n == null) continue;
            if (m.size() >= Skin.MOST) {
                left++;
                continue;
            }
            List<Map.Entry<String, Skin>> e = new ArrayList<>(m.entrySet());
            m = new LinkedHashMap<>();
            for (int k = 0; k <= e.size(); k++) {
                if (k == Math.min(l.at, e.size())) m.put(n, l.skin);
                if (k < e.size()) m.put(e.get(k).getKey(), e.get(k).getValue());
            }
        }
        lost.clear();
        Looks.own(a, m);
        all();
        if (left > 0) a.say(a.getResources().getQuantityString(R.plurals.look_left, left, left), 0, null);
    }

    /** The look that was saved over is what it was. */
    private void back(String name, Skin was) {
        Map<String, Skin> m = Looks.own(a);
        m.put(name, was);
        if (!Looks.own(a, m)) a.say(R.string.look_full);
        all();
    }

    /** The own looks are others: marks and "Reset" of the whole page hang on them. */
    void all() { a.kept(Looks.now()); }

    // ---- a name for it

    /** as: a name to begin with, or null. */
    void save(String as) {
        a.focus();
        Map<String, Skin> own = Looks.own(a);
        if (own.size() >= Skin.MOST) {
            close();
            a.say(R.string.look_full);
            return;
        }
        String s = as == null ? Looks.name(a) : as;
        for (int i = 1; s == null; i++) {
            String t = a.getString(R.string.look_mine, i);
            if (!own.containsKey(t)) s = t;
        }
        form(null, s);
        // it may be asked for from further down the page
        in.requestRectangleOnScreen(new android.graphics.Rect(0, 0, in.getWidth(), in.getHeight()));
    }

    /** old: the look that gets another name, or null for one that is stored now. */
    private void form(String old, String name) {
        close();
        menu = old;
        EditText f = new EditText(a);
        f.setTextColor(0xFFFFFFFF);
        f.setHintTextColor(Look.TEXT2);
        f.setTextSize(16);
        f.setTypeface(Look.regular(a));
        f.setHint(R.string.look_name);
        f.setSingleLine();
        f.setSaveEnabled(false);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        f.setFilters(new InputFilter[] {new InputFilter.LengthFilter(24)});
        f.setBackground(Ui.box(a, 0x18FFFFFF, Look.TILE_RING));
        f.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
        f.setText(name);
        TextView say = Ui.text(a, "", 13, 0xFFFF6B8B, false);
        say.setVisibility(View.GONE);
        Ui.Flow b = new Ui.Flow(a);
        boolean[] sure = new boolean[1];
        TextView[] ok = new TextView[1];
        // button: not the keyboard's "Done", which must not answer a question nobody may have seen yet
        Consumer<Boolean> done = button -> {
            String n = Skin.name(f.getText().toString());
            boolean taken = n != null && Looks.own(a).containsKey(n) && !n.equals(old);
            if (n == null || taken && (old != null || !sure[0] || !button)) {
                sure[0] = taken && old == null;
                say.setText(n == null ? R.string.look_name_bad : R.string.look_name_taken);
                say.setVisibility(View.VISIBLE);
                ok[0].setText(sure[0] ? R.string.look_replace : R.string.look_save);
                b.post(() -> below.requestRectangleOnScreen(new android.graphics.Rect(0, say.getTop(), below.getWidth(), b.getBottom())));         // the keyboard may cover both
                return;
            }
            a.focus();
            close();
            Skin was = Looks.own(a).get(n);
            if (old != null ? !Looks.rename(a, old, n) : !Looks.save(a, n)) {
                a.say(R.string.look_name_bad);
                return;
            }
            all();
            if (old != null) return;
            if (taken) a.say(a.getString(R.string.look_saved_over, n), R.string.look_undo, () -> back(n, was));
            else a.say(a.getString(R.string.look_saved, n), 0, null);
        };
        f.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

            @Override public void afterTextChanged(android.text.Editable s) {
                if (say.getVisibility() == View.GONE) return;
                say.setVisibility(View.GONE);
                sure[0] = false;
                ok[0].setText(R.string.look_save);
            }
        });
        f.setOnEditorActionListener((v, what, e) -> {
            done.accept(false);
            return true;
        });
        b.addView(ok[0] = Ui.small(a, a.getString(R.string.look_save), true, () -> done.accept(true)));
        b.addView(Ui.small(a, a.getString(R.string.look_cancel), false, () -> {
            a.focus();
            close();
        }));
        below.addView(f, Ui.wide(a, 12));
        below.addView(say, Ui.wide(a, 6));
        below.addView(b, Ui.wide(a, 8));
        f.requestFocus();
        f.selectAll();
        f.post(() -> a.getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(f, 0));
    }
}
