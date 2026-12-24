package app.cyberdrop;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** One notification. Draws its text itself; only the app's own layouts and the buttons are real child views. */
class NoteCard extends ViewGroup {
    interface Host {
        void open(Note n, View from);
        void act(Note n, Note.Action a, View from);
        void toggle(NoteCard c);
        void hold(NoteCard c);
        void guts(Note n, int what);
        /** Gives another app's layout a context that draws for a dark card. */
        Context remoteContext();
    }

    static final int SETTINGS = 0, SNOOZE = 1, SILENCE = 2;

    // places in dp, measured from the card's own top and left
    static final float PAD = 16.5f, HEAD_Y = 23.8f, ICON = 16, NAME_X = 40.5f, TITLE_BASE = 64.6f, STEP = 20, FIRST = 19, TAIL = 29.6f, LARGE = 40, LARGE_Y = 68.5f, ARROW = 17, ARROW_END = 14.6f;
    static final float HEAD_ONLY = 47, ACTIONS = 48;

    final Host host;
    Note note;
    boolean open, groupOpen, guts;
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG), titleP = new TextPaint(Paint.ANTI_ALIAS_FLAG), textP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private boolean glass, dark = true;
    private final Paint film = new Paint();
    private final Paint back = new Paint(), bar = Look.fill(0), press = Look.fill(0x18FFFFFF), round = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Drawable arrow;
    private int strong, soft, accent;
    private final List<Block> blocks = new ArrayList<>();
    private Bitmap roundOf;
    private float textBottom, pictureTop, pictureHeight;
    private Guard remote;
    /** What the foreign layout shows. */
    private RemoteViews shown;
    private boolean remoteBig, remoteFailed;
    private final List<ActionView> buttons = new ArrayList<>(), kept = new ArrayList<>();
    private float downX, downY;
    private int builtFor = -1;

    private static final class Block {
        StaticLayout layout;
        float x, y;
    }

    NoteCard(Context c, Host host) {
        super(c);
        this.host = host;
        setWillNotDraw(false);
        arrow = Look.icon(c, R.drawable.k_expand, Look.NOTE_TITLE);
        name.setTypeface(Look.regular(c));
        titleP.setTypeface(Look.regular(c));
        textP.setTypeface(Look.regular(c));
        setClickable(true);
        setLongClickable(true);
        setFocusable(true);
        setOnLongClickListener(v -> { host.hold(this); return true; });
    }

    void bind(Note n) {
        if (note != null && note.stamp == n.stamp && note.key.equals(n.key) && note.children.size() == n.children.size() && !n.isGroup()) {
            note = n;
            return;
        }
        note = n;
        colours();
        remoteFailed = false;
        rebuild();
    }

    /** What the note's own colour and the ground it lies on make of every word and icon. */
    private void colours() {
        Note n = note;
        dark = true;
        int bg = Look.PANEL;
        if (n.colorized && n.color != 0) {
            bg = n.color | 0xFF000000;
            dark = Contrast.luminance(bg) < .4f;
        }
        back.setColor(bg);
        strong = !dark ? 0xDE000000 : glass ? Look.GLASS_TITLE : Look.NOTE_TITLE;
        soft = n.colorized ? (dark ? 0xDDFFFFFF : 0xC0000000) : glass ? Look.GLASS_TEXT : Look.NOTE_TEXT;
        accent = n.colorized ? strong : n.color == 0 ? Look.CYAN : Contrast.readable(n.color, Look.under, glass ? 4.5f : 4f);
        if (n.icon != null) {
            n.icon = n.icon.mutate();
            Look.tint(n.icon, n.colorized ? strong : n.color == 0 ? soft : Contrast.readable(n.color, Look.under, 3f));
        }
        Look.tint(arrow, strong);
    }

    void setOpen(boolean v) {
        if (open == v) return;
        open = v;
        rebuild();
    }

    void setGuts(boolean v) {
        if (guts == v) return;
        guts = v;
        rebuild();
    }

    void rebuild() {
        builtFor = -1;
        setContentDescription(TextUtils.concat(note.app, ", ", note.title, ", ", note.text));
        requestLayout();
        invalidate();
    }

    int backColor() { return back.getColor(); }

    /** Lies on glass: draws no back of its own; a colour the app asked for becomes a film. */
    void setGlass(boolean on) {
        boolean other = glass != on && note != null;
        glass = on;
        if (other) {
            if (remote != null) removeView(remote);
            remote = null;              // its words are made readable anew
            colours();
            rebuild();
        }
        invalidate();
    }

    // ---- building

    private StaticLayout layout(CharSequence t, TextPaint p, int width, int maxLines) {
        float natural = p.getFontMetrics().descent - p.getFontMetrics().ascent;
        return StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(1, width)).setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
                .setIncludePad(false).setLineSpacing(U.dp(STEP) - natural, 1f).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).build();
    }

    /** Puts a text so that its first line stands on this baseline; returns the baseline the next line would have. */
    private float put(CharSequence t, TextPaint p, float x, float base, int width, int maxLines) {
        if (t == null || t.length() == 0) return base;
        Block b = new Block();
        b.layout = layout(t, p, width, maxLines);
        b.x = x;
        b.y = base - b.layout.getLineBaseline(0);
        blocks.add(b);
        return base + b.layout.getLineCount() * U.dp(STEP);
    }

    private void build(int width) {
        kept.addAll(buttons);
        buttons.clear();
        fill(width);
        for (ActionView v : kept) removeView(v);
        kept.clear();
    }

    private void fill(int width) {
        builtFor = width;
        blocks.clear();
        name.setTextSize(U.dp(12));
        titleP.setTextSize(U.dp(14));
        textP.setTextSize(U.dp(14));
        name.setColor(soft);
        titleP.setColor(strong);
        textP.setColor(note.colorized ? strong : strong);
        pictureHeight = 0;
        float x = U.dp(PAD);
        int wide = Math.round(width - 2 * x);
        if (guts) {
            if (remote != null) removeView(remote);
            remote = null;
            put(oneLine(note.title.length() > 0 ? note.title : note.text), titleP, x, U.dp(TITLE_BASE), wide, 1);
            textBottom = U.dp(TITLE_BASE + 14);
            addButton(getContext().getString(R.string.note_settings), Look.CYAN, v -> host.guts(note, SETTINGS));
            if (note.clearable) addButton(getContext().getString(R.string.note_snooze), Look.CYAN, v -> host.guts(note, SNOOZE));
            addButton(getContext().getString(R.string.done), Look.CYAN, v -> host.guts(note, -1));
            return;
        }
        if (note.isGroup() && groupOpen) {
            textBottom = U.dp(HEAD_ONLY);
            return;
        }
        boolean customNow = wantsRemote();
        if (customNow) {
            showRemote(open && note.customBig != null);
            if (remote != null) {
                textBottom = 0;
                if (open) addActions();
                return;
            }
        } else if (remote != null) {
            removeView(remote);
            remote = null;
        }
        float base = U.dp(TITLE_BASE);
        if (note.isGroup()) {
            int max = open ? 7 : 3, i = 0;
            for (Note n : note.children) {
                if (n.title.length() == 0 && n.text.length() == 0) continue;       // has only a layout of its own
                if (i++ == max) break;
                SpannableStringBuilder s = new SpannableStringBuilder(n.title);
                int from = s.length();
                if (n.text.length() > 0) s.append(from > 0 ? "  " : "").append(oneLine(n.text));
                s.setSpan(new ForegroundColorSpan(soft), from, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                base = put(s, titleP, x, base, wide, 1);
            }
            textBottom = base - U.dp(STEP) + U.dp(TAIL);
            return;
        }
        boolean large = note.large != null;
        int beside = large ? Math.round(wide - U.dp(LARGE + 12)) : wide;
        CharSequence title = note.title, text = note.text;
        if (title.length() == 0) {
            title = text;
            text = "";
        }
        base = put(title, titleP, x, base, beside, open ? 2 : 1) - U.dp(STEP - FIRST);
        if (!open) {
            base = put(oneLine(text), textP, x, base, beside, 1);
        } else if (note.messages.size() > 1) {
            CharSequence last = title;          // a chat with one person: the name is there already
            int from = Math.max(0, note.messages.size() - 7);
            for (int i = from; i < note.messages.size(); i++) {
                Note.Message m = note.messages.get(i);
                SpannableStringBuilder s = new SpannableStringBuilder();
                if (m.who.length() > 0 && !TextUtils.equals(m.who, last)) s.append(m.who).append("  ");
                int n = s.length();
                last = m.who;
                s.append(m.text);
                s.setSpan(new ForegroundColorSpan(soft), n, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                base = put(s, titleP, x, base, i - from < 1 ? beside : wide, 5);
            }
        } else if (!note.lines.isEmpty()) {
            int i = 0;
            for (CharSequence l : note.lines) if (i++ < 8) base = put(oneLine(l), textP, x, base, i < 2 ? beside : wide, 1);
        } else {
            base = put(note.big != null ? note.big : text, textP, x, base, beside, 14);
        }
        float last = Math.max(base - U.dp(STEP), U.dp(TITLE_BASE + FIRST));
        if (note.progressMax > 0 || note.progressUnknown) last += U.dp(16);
        textBottom = last + U.dp(TAIL);
        if (open && note.picture != null) {
            int pw = Math.max(1, note.picture.getIntrinsicWidth()), ph = Math.max(1, note.picture.getIntrinsicHeight());
            pictureTop = last + U.dp(16);
            pictureHeight = Math.min(U.dp(284), wide * (float) ph / pw);
            textBottom = pictureTop + pictureHeight + U.dp(16);
        }
        if (open || note.call) addActions();
    }

    private static CharSequence oneLine(CharSequence t) {
        for (int i = 0; i < t.length(); i++) if (t.charAt(i) == '\n') {
            SpannableStringBuilder s = new SpannableStringBuilder(t);
            for (int j = i; j < s.length(); j++) if (s.charAt(j) == '\n') s.replace(j, j + 1, " ");
            return s;
        }
        return t;
    }

    private void addActions() {
        for (Note.Action a : note.actions) addButton(a.title, a.color != 0 ? Contrast.readable(a.color, back.getColor() == Look.PANEL ? Look.under : back.getColor(), glass ? 4.5f : 3.5f) : accent, v -> host.act(note, a, this));
    }

    private void addButton(CharSequence t, int color, OnClickListener l) {
        // the same button stays the same view: with a progress that comes every second it would vanish from under the finger
        ActionView v = null;
        for (ActionView k : kept) if (v == null && k.is(t, color)) v = k;
        if (v == null) addView(v = new ActionView(getContext(), t, color));
        else kept.remove(v);
        v.setOnClickListener(l);
        buttons.add(v);
    }

    private boolean wantsRemote() {
        if (remoteFailed) return false;
        boolean bare = note.title.length() == 0 && note.text.length() == 0;
        return open && note.customBig != null || bare && note.custom != null;
    }

    private void showRemote(boolean big) {
        RemoteViews r = big ? note.customBig : note.custom;
        // Its buttons must not vanish from under a finger, so new contents wait until that lifts. They never go onto the old
        // views: apps count on a fresh layout for every update, and what they add to it would pile up.
        if (remote != null && remoteBig == big && (shown == r || remote.held)) return;
        if (remote != null) removeView(remote);
        remote = null;
        Guard f = new Guard(getContext(), () -> {
            remoteFailed = true;
            rebuild();
        }, () -> {
            if (remote == null || shown == (remoteBig ? note.customBig : note.custom)) return;      // nothing newer has come
            if (getParent() instanceof NoteList) ((NoteList) getParent()).glide();
            rebuild();
        });
        try {
            View v = r.apply(host.remoteContext(), f);
            lighten(v, glass ? 4.5f : 3, glass ? 4.5f : 7);
            if (glass && back.getColor() == Look.PANEL) icons(v);          // a card in a colour of the app's own is no glass
            f.addView(v);
            remote = f;
            shown = r;
            remoteBig = big;
            addView(f, 0);
        } catch (Exception | LinkageError | OutOfMemoryError e) {      // another app's layout can fail in any way it likes
            remoteFailed = true;
        }
    }

    /** Text without a colour of its own is written for a white card. least: what stands out less than that is made lighter until it stands out so much. */
    private static void lighten(View v, float least, float so) {
        if (v.getBackground() != null) return;
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            int c = t.getCurrentTextColor();
            if (Contrast.ratio(c | 0xFF000000, Look.under) < least) t.setTextColor(Contrast.readable(c, Look.under, so));
        } else if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) lighten(((ViewGroup) v).getChildAt(i), least, so);
        }
    }

    /** The same for icons that an app paints in one colour, on glass, where a grey made for a white card all but vanishes over a white app. A picture in its own colours stays as it is. */
    private static void icons(View v) {
        if (shows(v.getBackground())) return;
        if (v instanceof ViewGroup) {
            if (grounded((ViewGroup) v)) return;
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) icons(((ViewGroup) v).getChildAt(i));
        } else if (v instanceof ImageView) {
            ImageView i = (ImageView) v;
            ColorFilter f = i.getColorFilter();
            ColorStateList t = i.getImageTintList();
            PorterDuff.Mode m = i.getImageTintMode();
            if (f == null && t != null) f = new PorterDuffColorFilter(t.getColorForState(i.getDrawableState(), t.getDefaultColor()), m == null ? PorterDuff.Mode.SRC_IN : m);
            if (f == null) return;
            int c = painted(0xFF000000, f);
            if (c == painted(0xFFFFFFFF, f) && c >>> 24 > 0x40 && Contrast.ratio(c | 0xFF000000, Look.under) < 3) i.setColorFilter(Contrast.readable(c, Look.under, 3));      // fainter than that it is meant to be faint
        }
    }

    /** Whether a background is to be seen while nobody touches it: the ripple of a button is not. */
    private static boolean shows(Drawable d) {
        if (d == null) return false;
        if (d.getCurrent() != d) return shows(d.getCurrent());          // one of several, for the state it is in
        if (d instanceof ColorDrawable) return d.getAlpha() > 0;
        if (d instanceof DrawableWrapper) return shows(((DrawableWrapper) d).getDrawable());
        if (!(d instanceof LayerDrawable)) return true;
        LayerDrawable l = (LayerDrawable) d;
        for (int i = 0; i < l.getNumberOfLayers(); i++) if (l.getId(i) != android.R.id.mask && shows(l.getDrawable(i))) return true;
        return false;
    }

    /** Whether the first one in it is the ground for the others: what lies on that stands out from it, as from a background, and not from the glass. */
    private static boolean grounded(ViewGroup g) {
        boolean ground = false;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != VISIBLE) continue;
            if (ground) return true;
            ground = (shows(v.getBackground()) || v instanceof ImageView && ((ImageView) v).getDrawable() != null)
                    && (g instanceof FrameLayout || g instanceof RelativeLayout && v.getLayoutParams().width == ViewGroup.LayoutParams.MATCH_PARENT);
            if (!ground) return false;
        }
        return false;
    }

    /** What the filter makes of a colour. The same of black and of white: then its own is all there is to see. */
    private static int painted(int c, ColorFilter f) {
        Paint p = Look.fill(c);
        p.setColorFilter(f);
        Bitmap b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        new Canvas(b).drawPaint(p);
        return b.getPixel(0, 0);
    }

    /** Holds another app's layout. Whatever goes wrong in there ends here. */
    private static final class Guard extends FrameLayout {
        private final Runnable broken, lifted;
        private boolean dead;
        /** A finger is on something in there. */
        boolean held;

        Guard(Context c, Runnable broken, Runnable lifted) {
            super(c);
            this.broken = broken;
            this.lifted = lifted;
        }

        private void fail(RuntimeException e) {
            if (dead) return;
            dead = true;
            Trail.add("note: a foreign layout failed, " + e.getClass().getSimpleName());
            post(broken);
        }

        @Override protected void onMeasure(int w, int h) {
            try {
                super.onMeasure(w, h);
            } catch (RuntimeException e) {
                setMeasuredDimension(MeasureSpec.getSize(w), 0);
                fail(e);
            }
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            try {
                super.onLayout(changed, l, t, r, b);
            } catch (RuntimeException e) {
                fail(e);
            }
        }

        @Override protected void dispatchDraw(Canvas c) {
            if (dead) return;
            int n = c.save();
            try {
                super.dispatchDraw(c);
            } catch (RuntimeException e) {
                fail(e);
            }
            c.restoreToCount(n);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            try {
                int a = e.getActionMasked();
                boolean used = !dead && super.dispatchTouchEvent(e);
                if (a == MotionEvent.ACTION_DOWN) held = used;
                else if (held && (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)) post(() -> {       // after the click, which is posted as well
                    held = false;
                    lifted.run();
                });
                return used;
            } catch (RuntimeException x) {
                fail(x);
                return false;
            }
        }
    }

    // ---- places

    /** Height of the card as it is set now. */
    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        if (builtFor != w) build(w);
        float h = textBottom;
        if (remote != null && !guts && !(note.isGroup() && groupOpen)) {
            remote.measure(MeasureSpec.makeMeasureSpec(Math.round(w - 2 * U.dp(PAD)), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(U.idp(remoteBig ? 294 : 106), MeasureSpec.AT_MOST));
            h = U.dp(HEAD_ONLY) + remote.getMeasuredHeight() + U.dp(14);
        }
        if (!buttons.isEmpty()) {
            // buttons share the line; long ones wrap to a second line
            int left = w - 2 * U.idp(4), x = 0, line = 0, tall = U.idp(ACTIONS);
            h -= U.dp(guts ? 0 : 10);
            for (ActionView v : buttons) {
                v.measure(MeasureSpec.makeMeasureSpec(left, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(tall, MeasureSpec.EXACTLY));
                if (x > 0 && x + v.getMeasuredWidth() > left) {
                    x = 0;
                    line++;
                }
                v.atX = U.idp(4) + x;
                v.atY = Math.round(h) + line * tall;
                x += v.getMeasuredWidth();
            }
            h += (line + 1) * tall + U.dp(6);
        }
        setMeasuredDimension(w, Math.round(h));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (remote != null) {
            int x = U.idp(PAD), y = U.idp(HEAD_ONLY);
            remote.layout(x, y, x + remote.getMeasuredWidth(), y + remote.getMeasuredHeight());
        }
        for (ActionView v : buttons) v.layout(v.atX, v.atY, v.atX + v.getMeasuredWidth(), v.atY + v.getMeasuredHeight());
    }

    // ---- drawing

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), pad = U.dp(PAD), cy = U.dp(HEAD_Y);
        if (!glass) {
            c.drawRect(0, 0, w, getHeight(), back);
        } else if (note.colorized && note.color != 0) {
            film.setColor(Look.alpha(back.getColor(), dark ? .66f : 1));      // dark writing would drown on dark glass: such a row stays solid
            c.drawRect(0, 0, w, getHeight(), film);
        }
        if (isPressed()) c.drawRect(0, 0, w, getHeight(), press);
        if (note.icon != null) {
            int s = U.idp(ICON), x = Math.round(pad), y = Math.round(cy - s / 2f);
            note.icon.setBounds(x, y, x + s, y + s);
            note.icon.draw(c);
        }
        float nx = U.dp(NAME_X);
        CharSequence head = TextUtils.ellipsize(guts ? note.app : header(), name, w - nx - pad - U.dp(ARROW + 8), TextUtils.TruncateAt.END);
        c.drawText(head, 0, head.length(), nx, cy - (name.ascent() + name.descent()) / 2, name);
        if (!guts && note.opens()) {
            float a = U.dp(ARROW), ax = w - U.dp(ARROW_END) - a;
            arrow.setBounds(Math.round(ax), Math.round(cy - a / 2), Math.round(ax + a), Math.round(cy + a / 2));
            c.save();
            if (note.isGroup() ? groupOpen : open) c.scale(1, -1, ax + a / 2, cy);
            arrow.draw(c);
            c.restore();
        }
        for (Block b : blocks) {
            c.save();
            c.translate(b.x, b.y);
            b.layout.draw(c);
            c.restore();
        }
        if (guts || note.isGroup() || remote != null) return;
        if (note.large != null) drawLarge(c, w - pad - U.dp(LARGE), U.dp(LARGE_Y - LARGE / 2));
        if (note.progressMax > 0 || note.progressUnknown) {
            float h = U.dp(4), y = (pictureHeight > 0 ? pictureTop - U.dp(16) : textBottom - U.dp(TAIL)) - U.dp(1), right = w - pad - (note.large != null && !open ? U.dp(LARGE + 12) : 0);
            bar.setColor(note.colorized ? 0x40FFFFFF : glass ? Look.GLASS_TRACK : Look.TRACK);
            c.drawRoundRect(pad, y, right, y + h, h / 2, h / 2, bar);
            bar.setColor(note.colorized ? strong : Look.YELLOW);
            if (note.progressUnknown) {
                float t = SystemClock.uptimeMillis() % 1500 / 1500f, len = (right - pad) * .3f, x = U.lerp(pad - len, right, t);
                c.save();
                c.clipRect(pad, y, right, y + h);
                c.drawRoundRect(x, y, x + len, y + h, h / 2, h / 2, bar);
                c.restore();
                if (isShown()) postInvalidateOnAnimation();
            } else {
                c.drawRoundRect(pad, y, U.lerp(pad, right, U.clamp01(note.progress / (float) note.progressMax)), y + h, h / 2, h / 2, bar);
            }
        }
        if (pictureHeight > 0) {
            note.picture.setBounds(Math.round(pad), Math.round(pictureTop), Math.round(w - pad), Math.round(pictureTop + pictureHeight));
            c.save();
            c.clipRect(note.picture.getBounds());
            float iw = note.picture.getIntrinsicWidth(), ih = note.picture.getIntrinsicHeight(), k = Math.max((w - 2 * pad) / iw, pictureHeight / ih);
            int pw = Math.round(iw * k), ph = Math.round(ih * k), cx = Math.round(w / 2), my = Math.round(pictureTop + pictureHeight / 2);
            note.picture.setBounds(cx - pw / 2, my - ph / 2, cx + pw / 2, my + ph / 2);
            note.picture.draw(c);
            c.restore();
        }
    }

    private void drawLarge(Canvas c, float x, float y) {
        float s = U.dp(LARGE);
        Drawable d = note.large;
        Bitmap b = d instanceof android.graphics.drawable.BitmapDrawable ? ((android.graphics.drawable.BitmapDrawable) d).getBitmap() : null;
        if (b == null || b.getWidth() == 0 || b.getHeight() == 0) {
            d.setBounds(Math.round(x), Math.round(y), Math.round(x + s), Math.round(y + s));
            d.draw(c);
            return;
        }
        if (roundOf != b) {
            roundOf = b;
            round.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        }
        float k = s / Math.min(b.getWidth(), b.getHeight());
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate(x + (s - b.getWidth() * k) / 2, y + (s - b.getHeight() * k) / 2);
        round.getShader().setLocalMatrix(m);
        float r = note.largeRound ? s / 2 : U.dp(6);
        c.drawRoundRect(x, y, x + s, y + s, r, r, round);
    }

    private CharSequence header() {
        SpannableStringBuilder s = new SpannableStringBuilder(note.app);
        if (note.isGroup()) s.append(" \u2022 ").append(String.valueOf(note.children.size()));
        else if (note.sub.length() > 0) s.append(" \u2022 ").append(note.sub);
        String t = time();
        if (t.length() > 0) s.append(" \u2022 ").append(t);
        return s;
    }

    private String time() {
        if (note.when <= 0) return "";
        long now = System.currentTimeMillis();
        if (note.chronometer) {
            long s = Math.max(0, (note.countDown ? note.when - now : now - note.when) / 1000);
            return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%02d:%02d", s / 60, s % 60);
        }
        if (!note.showWhen) return "";
        long m = Math.abs(now - note.when) / 60000;
        String t = m < 60 ? m + "m" : m < 1440 ? m / 60 + "h" : m / 1440 + "d";
        return m < 1 ? getContext().getString(R.string.now) : now >= note.when ? t : getContext().getString(R.string.in_time, t);
    }

    /** Called every second while the panel is open. */
    void tick() { if (note.chronometer || note.showWhen) invalidate(); }

    // ---- touch

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
        }
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() {
        super.performClick();
        if (guts) host.guts(note, -1);
        else if (note.isGroup() || note.opens() && downY < U.dp(HEAD_Y * 2) && downX > getWidth() - U.dp(PAD + ARROW + 24)) host.toggle(this);
        else host.open(note, this);
        return true;
    }

    /** A word that can be pressed. */
    static final class ActionView extends View {
        int atX, atY;
        private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint press = Look.fill(Look.PRESS);
        private final CharSequence text;

        ActionView(Context c, CharSequence t, int color) {
            super(c);
            text = t == null ? "" : t.toString();
            p.setTypeface(Look.medium(c));
            p.setTextSize(U.dp(14));
            p.setColor(color);
            setContentDescription(text);
            setClickable(true);
            setFocusable(true);
        }

        boolean is(CharSequence t, int color) { return text.toString().contentEquals(t == null ? "" : t) && p.getColor() == color; }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.min(MeasureSpec.getSize(w), Math.max(U.idp(48), (int) Math.ceil(p.measureText(text, 0, text.length()) + U.dp(24)) + 1)), MeasureSpec.getSize(h));
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            if (isPressed()) c.drawRoundRect(0, U.dp(6), getWidth(), getHeight() - U.dp(6), U.dp(8), U.dp(8), press);
            CharSequence t = TextUtils.ellipsize(text, p, getWidth() - U.dp(24), TextUtils.TruncateAt.END);
            c.drawText(t, 0, t.length(), U.dp(12), getHeight() / 2f - (p.ascent() + p.descent()) / 2, p);
        }
    }

    /** Keeps app colours readable. */
    static final class Contrast {
        static float luminance(int c) { return Color.luminance(c); }

        static float ratio(int a, int b) {
            float x = Color.luminance(a), y = Color.luminance(b);
            return (Math.max(x, y) + .05f) / (Math.min(x, y) + .05f);
        }

        /** The same hue, moved towards white or black until it stands out enough. */
        static int readable(int color, int on, float want) {
            int c = color | 0xFF000000, to = Color.luminance(on) < .4f ? 0xFFFFFFFF : 0xFF000000;
            for (float t = 0; t < 1; t += .08f) {
                int m = Look.mix(c, to, t);
                if (ratio(m, on) >= want) return m;
            }
            return to;
        }
    }
}
