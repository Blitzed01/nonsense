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

    /** A track with a knob, like the brightness slider. */
    static final class Bar extends View {
        private final int from, to, slop;
        private int v;
        private float downX;
        private boolean drag;
        private final Changed changed;
        private final Paint rest = Look.fill(Look.TRACK), full = Look.fill(Look.YELLOW);

        Bar(Context c, int from, int to, int v, Changed changed) {
            super(c);
            this.from = from;
            this.to = to;
            this.v = v;
            this.changed = changed;
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        /** Another value, not by a finger. False while one is on it, or when it is there already. */
        boolean show(int n) {
            if (n == v || drag) return false;
            v = n;
            invalidate();
            return true;
        }

        private float edge() { return dp(getContext(), 9); }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), dp(getContext(), 40)); }

        @Override protected void onDraw(Canvas c) {
            float y = getHeight() / 2f, h = dp(getContext(), 2), l = edge(), r = getWidth() - edge(), x = U.lerp(l, r, (v - from) / (float) (to - from));
            c.drawRoundRect(l, y - h, r, y + h, h, h, rest);
            c.drawRoundRect(l, y - h, x, y + h, h, h, full);
            c.drawCircle(x, y, dp(getContext(), 8), full);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            boolean last = a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL;
            if (a == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                drag = false;
            }
            // up and down scrolls the page, also from here
            if (!drag && (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_MOVE && Math.abs(e.getX() - downX) > slop)) {
                drag = true;
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (!drag) return true;
            int n = Math.round(U.lerp(from, to, U.part(e.getX(), edge(), getWidth() - edge())));
            if (n != v || last) {
                v = n;
                changed.to(v, last);
                invalidate();
            }
            if (last) drag = false;
            return true;
        }
    }
}
