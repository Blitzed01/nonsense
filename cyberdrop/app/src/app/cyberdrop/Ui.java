package app.cyberdrop;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Building blocks for this app's own pages, in the panel's look. Sizes here are ordinary dp of this screen. */
final class Ui {
    interface Changed { void to(int v, boolean last); }

    private Ui() {}

    static int dp(Context c, float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics())); }

    static TextView text(Context c, CharSequence s, float size, int color, boolean strong) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(strong ? Look.medium(c) : Look.regular(c));
        t.setLineSpacing(dp(c, 3), 1);
        return t;
    }

    static GradientDrawable box(Context c, int fill, int line) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, 12));
        if (line != 0) d.setStroke(Math.max(1, dp(c, 1.2f)), line);
        return d;
    }

    /** A card in the look in use, for a page that lies over other apps. */
    static GradientDrawable box(Context c, Skin s) {
        GradientDrawable d = box(c, s.body, 0);
        d.setCornerRadius(dp(c, 12 * s.round / 33));
        if (s.width > 0) d.setStroke(Math.max(1, dp(c, 1.2f * s.width / 3)), s.line);
        return d;
    }

    /** A card with the cyan outline of the panel. */
    static LinearLayout card(ViewGroup into) {
        Context c = into.getContext();
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(box(c, Look.PANEL, Look.CYAN));
        l.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, 12);
        into.addView(l, p);
        return l;
    }

    static TextView title(LinearLayout into, int s) {
        TextView t = text(into.getContext(), into.getContext().getString(s), 14, Look.CYAN, false);
        t.setPadding(0, 0, 0, dp(into.getContext(), 6));
        into.addView(t);
        return t;
    }

    static RippleDrawable pressable(Context c, GradientDrawable d) { return new RippleDrawable(android.content.res.ColorStateList.valueOf(Look.PRESS), d, box(c, 0xFFFFFFFF, 0)); }

    /** main: filled yellow; otherwise an outline. */
    static TextView button(Context c, CharSequence s, boolean main, Runnable tap) {
        TextView t = text(c, s, 15, main ? 0xFF000000 : Look.CYAN, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(pressable(c, box(c, main ? Look.YELLOW : 0, main ? 0 : Look.TILE_RING)));
        t.setPadding(dp(c, 16), dp(c, 11), dp(c, 16), dp(c, 11));
        t.setOnClickListener(v -> tap.run());
        return t;
    }

    /** The same in the look in use, on such a card. */
    static TextView button(Context c, Skin s, CharSequence text, boolean main, Runnable tap) {
        int lit = s.solid(Skin.LIT, Skin.CARD);
        TextView t = button(c, text, main, tap);
        t.setTextColor(main ? Skin.onLit(s.face()) | 0xFF000000 : s.solid(Skin.ICON, Skin.CARD));
        GradientDrawable d = box(c, main ? s.face() : 0, main ? s.rim(lit) : s.ring), over = box(c, 0xFFFFFFFF, 0);
        d.setCornerRadius(dp(c, 12 * s.round / 33));
        over.setCornerRadius(dp(c, 12 * s.round / 33));
        t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(s.press), d, over));
        return t;
    }

    static LinearLayout.LayoutParams wide(Context c, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, top);
        return p;
    }

    /** Keeps the content clear of the phone's bars. */
    static void clearOfBars(Activity a, View v, int side) {
        v.setOnApplyWindowInsetsListener((x, i) -> {
            android.graphics.Insets b = i.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
            x.setPadding(b.left + side, b.top, b.right + side, b.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        a.getWindow().setDecorFitsSystemWindows(false);
    }

    /** A line with a name, what it is for, and a switch. */
    static Toggle toggle(LinearLayout into, int name, int more, boolean on, java.util.function.Consumer<Boolean> changed) {
        Context c = into.getContext();
        LinearLayout row = new LinearLayout(c), words = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(c, 8), 0, dp(c, 8));
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(0, 0, dp(c, 12), 0);
        words.addView(text(c, c.getString(name), 16, 0xFFFFFFFF, false));
        if (more != 0) words.addView(text(c, c.getString(more), 13, Look.TEXT2, false));
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Toggle t = new Toggle(c, on);
        row.addView(t, new LinearLayout.LayoutParams(dp(c, 48), dp(c, 28)));
        row.setOnClickListener(v -> {
            t.set(!t.on);
            changed.accept(t.on);
        });
        into.addView(row);
        return t;
    }

    static final class Toggle extends View {
        boolean on;
        private float at;
        private final Paint p = Look.fill(0);

        Toggle(Context c, boolean on) {
            super(c);
            this.on = on;
            at = on ? 1 : 0;
        }

        void set(boolean v) {
            if (on == v) return;
            on = v;
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(at, v ? 1 : 0).setDuration(180);
            a.addUpdateListener(x -> {
                at = (float) x.getAnimatedValue();
                invalidate();
            });
            a.start();
        }

        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth(), r = h / 2;
            p.setColor(Look.mix(0xFF3A3D40, Look.YELLOW, at));
            c.drawRoundRect(0, h * .14f, w, h * .86f, r, r, p);
            p.setColor(Look.mix(0xFFB9BCBE, 0xFF111213, at));
            c.drawCircle(U.lerp(r, w - r, at), r, h * .26f, p);
        }
    }

    /** A small button for a row of several, still as high as a finger needs. */
    static TextView small(Context c, CharSequence s, boolean main, Runnable tap) {
        TextView t = button(c, s, main, tap);
        t.setTextSize(13);
        t.setLineSpacing(0, 1);
        t.setMinHeight(dp(c, 38));
        t.setPadding(dp(c, 11), dp(c, 7), dp(c, 11), dp(c, 7));
        return t;
    }

    /**
     * A track with a knob, like the brightness slider. With start() it has a mark at the value it began with, the knob catches there, and a screen reader can work it.
     * Nothing is made anew while a finger drags it.
     */
    static final class Bar extends View {
        private static final int NONE = Integer.MIN_VALUE;
        private static final float CATCH = .015f;       // so near to the mark, as a share of the way, it is the mark

        private final int from, to, slop;
        private int v, start = NONE;
        private float downX, downY;
        private boolean drag, scrolls, locked;
        private final float side, half, knob, held, tickW, tickH;
        private final Changed changed;
        private final Paint rest = Look.fill(Look.TRACK), full = Look.fill(Look.YELLOW), tick = Look.fill(Look.STATUS);

        Bar(Context c, int from, int to, int v, Changed changed) {
            super(c);
            this.from = from;
            this.to = to;
            this.v = v;
            this.changed = changed;
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
            side = dp(c, 9);
            half = dp(c, 2);
            knob = dp(c, 8);
            held = dp(c, 9);
            tickW = dp(c, 1);
            tickH = dp(c, 5);
        }

        int value() { return v; }
        boolean dragged() { return drag; }

        /** Another value, not by a finger. False while one is on it, or when it is there already. */
        boolean show(int n) {
            if (n == v || drag) return false;
            v = n;
            invalidate();
            return true;
        }

        /** Where the mark is. */
        void start(int n) {
            if (n == start) return;
            start = n;
            invalidate();
        }

        /** Shown, but it does nothing. A finger that is on it has it no longer. */
        void lock(boolean on) {
            locked = on;
            if (on) drag = false;
        }

        /** Back to the mark, as if a finger had moved it there. */
        void back() {
            if (locked || drag || start == NONE || v == start) return;
            go(start);
        }

        private void go(int n) {
            v = Math.max(from, Math.min(to, n));
            invalidate();
            changed.to(v, true);
        }

        private float part(int n) { return (n - from) / (float) (to - from); }

        private int at(float x) {
            float t = U.part(x, side, getWidth() - side);
            return start != NONE && Math.abs(t - part(start)) < CATCH ? start : Math.round(U.lerp(from, to, t));
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), dp(getContext(), 40)); }

        @Override protected void onDraw(Canvas c) {
            float y = getHeight() / 2f, r = getWidth() - side, x = U.lerp(side, r, part(v));
            c.drawRoundRect(side, y - half, r, y + half, half, half, rest);
            c.drawRoundRect(side, y - half, x, y + half, half, half, full);
            if (start != NONE) {
                float m = U.lerp(side, r, part(start));
                c.drawRoundRect(m - tickW, y - tickH, m + tickW, y + tickH, tickW, tickW, tick);
            }
            c.drawCircle(x, y, drag ? held : knob, full);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (locked) return false;
            int a = e.getActionMasked();
            // the finger that holds the knob goes while another stays: that ends it, the knob does not jump to the other one
            boolean lifted = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == 0, last = lifted || a == MotionEvent.ACTION_CANCEL;
            if (a == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                downY = e.getY();
                drag = scrolls = false;
                return true;
            }
            if (scrolls) return true;
            float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
            if (!drag && a == MotionEvent.ACTION_MOVE) {
                // up and down scrolls the page, also from here, and a thumb swipes in a bow: only what is clearly sideways is meant for the knob
                if (dy > slop) scrolls = true;
                else if (dx > slop && dx > 1.5f * dy) {
                    drag = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
            }
            if (!drag && !lifted) return true;
            int n = a == MotionEvent.ACTION_CANCEL ? v : at(e.getX());
            if (last) {
                drag = false;
                scrolls = true;                         // whatever still comes of this touch does nothing
            }
            if (n == v && !last) return true;
            v = n;
            invalidate();
            changed.to(v, last);
            return true;
        }

        // ---- for a screen reader: a slider with its range, in steps of a twentieth

        @Override public CharSequence getAccessibilityClassName() { return android.widget.SeekBar.class.getName(); }

        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setRangeInfo(new android.view.accessibility.AccessibilityNodeInfo.RangeInfo(android.view.accessibility.AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, from, to, v));
            i.setEnabled(!locked);
            if (locked) return;
            if (v < to) i.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if (v > from) i.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            if (start != NONE && v != start) i.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.look_mark, getContext().getString(R.string.look_mark)));
            i.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        }

        @Override public boolean performAccessibilityAction(int what, android.os.Bundle b) {
            if (what == R.id.look_mark) {
                int was = v;
                back();
                return v != was;
            }
            int step = Math.max(1, (to - from) / 20);
            boolean on = what == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, off = what == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
            if (!on && !off && what != android.R.id.accessibilityActionSetProgress) return super.performAccessibilityAction(what, b);
            if (locked || drag || !on && !off && b == null) return false;
            int n = on ? v + step : off ? v - step : Math.round(b.getFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, v));
            if (Math.max(from, Math.min(to, n)) == v) return false;
            go(n);
            return true;
        }
    }

    /** Small things side by side, and in a second line what does not fit into the first. */
    static final class Flow extends ViewGroup {
        private final int gap;

        Flow(Context c) {
            super(c);
            gap = dp(c, 8);
        }

        @Override protected void onMeasure(int w, int h) {
            int wide = MeasureSpec.getSize(w);
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(Math.max(0, wide - getPaddingLeft() - getPaddingRight()), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(wide, place(wide, false));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { place(r - l, true); }

        private int place(int wide, boolean set) {
            int left = getPaddingLeft(), end = wide - getPaddingRight(), x = left, y = getPaddingTop(), line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                if (x > left && x + v.getMeasuredWidth() > end) {
                    x = left;
                    y += line + gap;
                    line = 0;
                }
                if (set) v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
                x += v.getMeasuredWidth() + gap;
                line = Math.max(line, v.getMeasuredHeight());
            }
            return y + line + getPaddingBottom();
        }
    }

    /** A few small things that belong together, side by side with the same wide gap between them. Where that would get narrow they stand one below the other. */
    static final class Apart extends ViewGroup {
        private final int least, most;
        private boolean below;
        private int gap;

        /** below: in any case. */
        Apart(Context c, boolean below) {
            super(c);
            least = below ? Integer.MAX_VALUE : dp(c, 16);
            most = dp(c, 32);
        }

        @Override protected void onMeasure(int w, int h) {
            int wide = MeasureSpec.getSize(w), n = getChildCount(), all = 0, high = 0, any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            for (int i = 0; i < n; i++) {
                getChildAt(i).measure(any, any);
                all += getChildAt(i).getMeasuredWidth();
            }
            gap = Math.min(most, (wide - all) / Math.max(1, n - 1));
            below = gap < least;
            for (int i = 0; i < n; i++) {
                View v = getChildAt(i);
                if (below) v.measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), any);
                high = below ? high + v.getMeasuredHeight() : Math.max(high, v.getMeasuredHeight());
            }
            setMeasuredDimension(wide, high);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0, x = 0, y = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
                if (below) y += v.getMeasuredHeight(); else x += v.getMeasuredWidth() + gap;
            }
        }
    }

    /** A number with its unit at the right end of a line. It is drawn from letters that are there already, so a slider can change it in every frame. */
    static final class Num extends View {
        private final android.text.TextPaint p = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final char[] s;
        private final int before, after;
        private final String all, none;
        private final boolean tenths;
        private final float width;
        private int n = Integer.MIN_VALUE, length;

        /** form: with %s where the number goes. tenths: 30 is shown as 3.0. none: stands there instead of a 0, or null. from, to: for the room it needs. */
        Num(Context c, String form, boolean tenths, String none, int from, int to) {
            super(c);
            this.tenths = tenths;
            this.none = none;
            before = form.indexOf("%s");
            all = form.replace("%s", "").replace("%%", "%");
            after = all.length() - before;
            s = new char[Math.max(all.length() + 12, none == null ? 0 : none.length())];
            p.setTypeface(Look.regular(c));
            p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15, c.getResources().getDisplayMetrics()));
            p.setColor(Look.STATUS);
            float w = 0;
            for (int v : new int[] {from, to, 0}) {
                if (v < from || v > to) continue;
                show(v);
                for (int i = 0; i < length; i++) if (s[i] >= '0' && s[i] <= '9') s[i] = '0';          // 100 is wider than 115
                w = Math.max(w, p.measureText(s, 0, length));
            }
            width = w;
            n = Integer.MIN_VALUE;
        }

        void show(int v) {
            if (v == n) return;
            n = v;
            if (v == 0 && none != null) {
                none.getChars(0, length = none.length(), s, 0);
            } else {
                all.getChars(0, before, s, 0);
                int at = before, a = Math.abs(v), big = tenths ? 10 : 1;
                if (v < 0) s[at++] = '-';
                while (a / big >= 10) big *= 10;
                for (; big > 0; big /= 10) {
                    s[at++] = (char) ('0' + a / big % 10);
                    if (tenths && big == 10) s[at++] = '.';
                }
                all.getChars(before, before + after, s, at);
                length = at + after;
            }
            invalidate();
        }

        /** What stands there, for a screen reader. */
        String text() { return new String(s, 0, length); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension((int) Math.ceil(width) + 1, Math.round(p.descent() - p.ascent())); }
        @Override protected void onDraw(Canvas c) { c.drawText(s, 0, length, getWidth() - p.measureText(s, 0, length), -p.ascent(), p); }
    }
}
