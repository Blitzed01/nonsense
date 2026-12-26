package app.cyberdrop;

import android.graphics.Color;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;

/** The card with the four colours: ready sets, and a row for each with the picker that opens below it. */
final class Colours extends LookActivity.Card {
    /** The accent colours OxygenOS 11 offered, after the 8T's own. */
    private static final int[] ACCENTS = {0xFFC700, 0x0A7FFB, 0x22BFD7, 0x6542B4, 0x8C6A67, 0x0BD270, 0x3937C7, 0xFF9522, 0xF12868, 0xC052D7, 0xC41442, 0x00CCB5};
    private static final int[] NAMES = {R.string.look_line, R.string.look_lit, R.string.look_icon, R.string.look_body};
    private static final int ACROSS = 7;

    private final Chips.Dots[] sets = new Chips.Dots[Skin.SETS.length];
    private final Row[] rows = new Row[4];
    private final Ui.Toggle pair;
    /** The owner said that the icons go their own way, though they may still be like the outline. It holds as long as the colours are these: from another look or a set it starts anew. */
    private int[] apart;
    private Row open;

    Colours(LookActivity a, ViewGroup into) {
        super(a, into, R.string.look_colours);
        String[] names = a.getResources().getStringArray(R.array.look_sets);
        LinearLayout row = new LinearLayout(a);
        for (int i = 0; i < sets.length; i++) {
            int me = i;
            LinearLayout cell = new LinearLayout(a);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.addView(sets[i] = new Chips.Dots(a, Skin.SETS[i]), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView t = Ui.text(a, names[i], 12, Look.TEXT2, false);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine();
            cell.addView(t, Ui.wide(a, 4));
            cell.setOnClickListener(v -> {
                a.focus();
                a.set(Looks.chosen().paint(Skin.SETS[me]));
                a.see();
            });
            LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) q.leftMargin = Ui.dp(a, 6);
            row.addView(cell, q);
        }
        // side by side as long as the names fit, else to be moved sideways
        in.addView(new Shelf.Sideways(a, row), Ui.wide(a, 4));
        for (int i = 0; i < 4; i++) rows[i] = new Row(i);
        pair = Ui.toggle(in, R.string.look_pair, 0, paired(Looks.chosen()), on -> {
            a.focus();
            Skin s = Looks.chosen();
            apart = on ? null : s.colours();
            if (on) a.set(s.paint(Skin.ICON, s.colour(Skin.LINE)));
        });
    }

    private boolean paired(Skin s) { return s.colour(Skin.ICON) == s.colour(Skin.LINE) && (apart == null || !Arrays.equals(apart, s.colours())); }

    @Override boolean differs(Skin s, Skin start) {
        for (int i = 0; i < 4; i++) if (s.colour(i) != start.colour(i)) return true;
        return false;
    }

    @Override Skin reset(Skin s, Skin start) { return s.paint(start.colours()); }

    @Override public void show(Skin s) {
        super.show(s);
        if (rows[3] == null) return;
        for (Row r : rows) r.show(s);
        for (int i = 0; i < sets.length; i++) {
            boolean same = true;
            for (int k = 0; k < 4; k++) same &= Skin.SETS[i][k] == s.colour(k);
            sets[i].on(same);
        }
    }

    @Override public void kept() {
        super.kept();
        if (pair != null) pair.set(paired(Looks.chosen()));
        for (Row r : rows) if (r != null) r.kept();
        for (Chips.Dots d : sets) ((View) d.getParent()).setSelected(d.on);
    }

    /** A new colour, from wherever. While they are a pair the icons go with the outline, and their own colour ends that. */
    private void pick(int which, int rgb, boolean last) {
        Skin s = Looks.chosen(), t = s.paint(which, rgb);
        if (which == Skin.LINE && pair.on) t = t.paint(Skin.ICON, rgb);
        Skin u = t;
        mine(() -> Looks.set(u));
        if (!last) return;
        Looks.keep(a);
        a.see();
    }

    /** This may change the colours, but it is still the same look: what the owner said about the icons stays. */
    void mine(Runnable change) {
        boolean said = apart != null && Arrays.equals(apart, Looks.chosen().colours());
        change.run();
        if (said) apart = Looks.chosen().colours();
    }

    /** One of the four: name, code, colour. A tap opens the picker below it, and the one that was open closes. */
    private final class Row {
        final int which;
        final Chips.Code code;
        final LinearLayout head, below;
        private Picker picker;
        private Chips.Pair pair;
        private EditText field;
        private View rule;
        private TextView wrong;
        private Chips.Swatch suits;
        /** This class itself is changing the text of the field. */
        private boolean own;
        /** The owner has typed in it, and which colour it was before. */
        private boolean typing;
        private int was;

        Row(int which) {
            this.which = which;
            head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setMinimumHeight(Ui.dp(a, 48));
            head.addView(Ui.text(a, a.getString(NAMES[which]), 16, 0xFFFFFFFF, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            head.addView(code = new Chips.Code(a));
            head.setOnClickListener(v -> toggle());
            in.addView(head);
            below = new LinearLayout(a);
            below.setOrientation(LinearLayout.VERTICAL);
            below.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 12));
            below.setVisibility(View.GONE);
            in.addView(below);
            show(Looks.chosen());
        }

        private void toggle() {
            a.focus();
            Row was = open;
            if (was != null) was.close();
            if (was != this) open();
        }

        private void close() {
            open = null;
            below.setVisibility(View.GONE);
            below.removeAllViews();
            picker = null;
            suits = null;
            tell();
        }

        /** For a screen reader, which cannot see the colour nor that something has opened below. */
        private void tell() {
            String c = "#" + Skin.hex(Looks.chosen().colour(which)).toUpperCase(java.util.Locale.ROOT);
            head.setStateDescription(open == this ? a.getString(R.string.look_open, c) : c);
        }

        private void open() {
            open = this;
            int now = Looks.chosen().colour(which);
            picker = new Picker(a, (c, last) -> {
                typing = false;                 // the field shows what is picked, not what was left in it
                pick(which, c, last);
            });
            picker.show(now);
            below.addView(picker);
            LinearLayout line = new LinearLayout(a);
            line.setGravity(Gravity.CENTER_VERTICAL);
            pair = new Chips.Pair(a, now);
            pair.setOnClickListener(v -> {
                a.focus();
                pick(which, pair.old(), true);
            });
            line.addView(pair, new LinearLayout.LayoutParams(0, Ui.dp(a, 42), 1));
            LinearLayout typed = new LinearLayout(a);
            typed.setOrientation(LinearLayout.VERTICAL);
            typed.addView(field = field(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            rule = new View(a);
            typed.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 2)));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams((int) Math.ceil(field.getPaint().measureText("#0000000")) + Ui.dp(a, 12), ViewGroup.LayoutParams.WRAP_CONTENT);
            p.leftMargin = Ui.dp(a, 14);
            line.addView(typed, p);
            below.addView(line, Ui.wide(a, 14));
            wrong = Ui.text(a, a.getString(R.string.look_code), 13, 0xFFFF6B8B, false);
            wrong.setVisibility(View.GONE);
            below.addView(wrong, Ui.wide(a, 6));
            swatches();
            text();
            below.setVisibility(View.VISIBLE);
            tell();
            a.opens(head, below);
        }

        private void swatches() {
            boolean glass = which == Skin.BODY;
            int[] all = new int[glass ? Skin.SETS.length + 1 : ACCENTS.length + 1];
            if (glass) {
                for (int i = 0; i < Skin.SETS.length; i++) all[i] = Skin.SETS[i][Skin.BODY];
                all[Skin.SETS.length] = suiting(Looks.chosen().colour(Skin.LINE));
            } else {
                all[0] = Skin.SETS[0][which];
                System.arraycopy(ACCENTS, 0, all, 1, ACCENTS.length);
            }
            LinearLayout row = null;
            for (int i = 0; i < (all.length + ACROSS - 1) / ACROSS * ACROSS; i++) {
                if (i % ACROSS == 0) below.addView(row = new LinearLayout(a), Ui.wide(a, i == 0 ? 10 : 0));
                View v = i < all.length ? new Chips.Swatch(a, all[i]) : new View(a);
                if (v instanceof Chips.Swatch) {
                    Chips.Swatch s = (Chips.Swatch) v;
                    v.setOnClickListener(x -> {
                        a.focus();
                        pick(which, s.rgb(), true);
                    });
                    if (glass && i == all.length - 1) suits = s;
                }
                row.addView(v, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1));
            }
            if (glass) below.addView(Ui.text(a, a.getString(R.string.look_suits), 13, Look.TEXT2, false));
        }

        private EditText field() {
            EditText f = new EditText(a);
            f.setTextColor(0xFFFFFFFF);
            f.setTextSize(16);
            f.setTypeface(android.graphics.Typeface.MONOSPACE);
            f.setSingleLine();
            f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            f.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            f.setBackground(null);
            f.setPadding(Ui.dp(a, 4), Ui.dp(a, 6), 0, Ui.dp(a, 6));
            f.setContentDescription(a.getString(NAMES[which]));
            f.setSaveEnabled(false);
            f.setSelectAllOnFocus(true);
            f.setFilters(new InputFilter[] {(s, from, to, d, x, y) -> {
                StringBuilder b = new StringBuilder();
                for (int i = from; i < to; i++) if (s.charAt(i) == '#' || Character.digit(s.charAt(i), 16) >= 0 && s.charAt(i) < 128) b.append(Character.toUpperCase(s.charAt(i)));
                return b.length() == to - from && TextUtils.equals(b, s.subSequence(from, to)) ? null : b;
            }, new InputFilter.LengthFilter(7)});
            f.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) { if (!own) typed(s.toString()); }
            });
            f.setOnEditorActionListener((v, what, e) -> {
                a.focus();
                return true;
            });
            f.setOnFocusChangeListener((v, has) -> {
                if (has) {
                    was = Looks.chosen().colour(which);
                    typing = false;
                    rule(true);
                    return;
                }
                if (open != Row.this) return;
                int c = typing ? read(field.getText().toString()) : 0;
                if (typing) pick(which, c >= 0 ? c : was, false);           // what is no code changes nothing, whatever stood there on the way to it
                typing = false;
                Looks.keep(a);                  // what was typed is one step for undo, not one for every letter
                text();
                rule(c >= 0);
            });
            return f;
        }

        /** While somebody types only six digits are a colour: three are half of one as long as more may come. Without the focus nothing comes any more. */
        private void typed(String s) {
            boolean done = !field.isFocused();
            int digits = s.startsWith("#") ? s.length() - 1 : s.length(), c = done || digits == 6 ? read(s) : -1;
            typing = !done;
            rule(c >= 0 || !done && digits <= 6 && s.indexOf('#', 1) < 0);
            if (c >= 0) pick(which, c, done);
        }

        private void rule(boolean good) {
            rule.setBackgroundColor(!good ? 0xFFFF6B8B : field.isFocused() ? Look.YELLOW : 0x45FFFFFF);
            wrong.setVisibility(good ? View.GONE : View.VISIBLE);
        }

        /** The code as it is, in place of whatever was left in the field. */
        private void text() {
            String s = "#" + Skin.hex(Looks.chosen().colour(which)).toUpperCase(java.util.Locale.ROOT);
            if (TextUtils.equals(s, field.getText())) return;           // what is said about the code before it may stay
            own = true;
            field.setText(s);
            own = false;
            rule(true);
        }

        void show(Skin s) {
            int c = s.colour(which);
            code.show(c);
            if (open != this || picker == null) return;
            picker.show(c);
            pair.show(c);
        }

        void kept() {
            tell();
            if (open != this) return;
            if (!typing) text();
            if (suits != null) suits.show(suiting(Looks.chosen().colour(Skin.LINE)));
        }
    }

    /** Three or six digits, with or without the sign in front; -1 for anything else. */
    static int read(String s) {
        String t = s.startsWith("#") ? s.substring(1) : s;
        if (t.length() != 3 && t.length() != 6 || t.indexOf('#') >= 0) return -1;
        try {
            int v = Integer.parseInt(t, 16);
            return t.length() == 6 ? v : (v >> 8) * 0x110000 | (v >> 4 & 15) * 0x1100 | (v & 15) * 0x11;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** A dark glass with a breath of the outline's colour. */
    static int suiting(int line) {
        float[] v = new float[3];
        Color.colorToHSV(0xFF000000 | line, v);
        v[1] = Math.min(.36f, v[1]);
        v[2] = .125f;
        return Color.HSVToColor(v) & 0xFFFFFF;
    }
}
