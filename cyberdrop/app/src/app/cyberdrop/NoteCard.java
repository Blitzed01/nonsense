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
import android.graphics.RenderNode;
import android.graphics.Shader;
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
import android.text.style.CharacterStyle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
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
    private float beyond;
    private Skin skin = Looks.now();
    private final Look.Ink ink = new Look.Ink();
    private final Paint back = new Paint(), bar = Look.fill(0), press = Look.fill(0), round = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Drawable arrow;
    private int strong, soft, accent, icons, lit;
    /** What it stands on where it is alone over an app (a pop-up); null: a card of the panel. */
    private Pane pane;
    private final List<Block> blocks = new ArrayList<>();
    private Bitmap roundOf;
    private float textBottom, pictureTop, pictureHeight;
    private Guard remote;
    /** What the foreign layout shows. */
    private RemoteViews shown;
    private boolean remoteBig, remoteFailed;
    private int remoteOn;               // the ground its words were made readable on
    private final List<ActionView> buttons = new ArrayList<>(), kept = new ArrayList<>();
    private float downX, downY;
    private int builtFor = -1;

    private static final class Block {
        StaticLayout layout;
        float x, y;
        /** From this letter on it is in the grey of the text. */
        int quiet = Integer.MAX_VALUE;
        /** While one form goes over into the other: what the other one has in the very same place. So many whole lines, and of the next one as much as reaches to here. */
        int lines;
        float cut;
        boolean whole;
    }

    NoteCard(Context c, Host host) {
        super(c);
        this.host = host;
        setWillNotDraw(false);
        arrow = Look.icon(c, R.drawable.k_expand, 0);
        ink.on(skin, false, Skin.CARD);
        name.setTypeface(Look.regular(c));
        titleP.setTypeface(Look.regular(c));
        textP.setTypeface(Look.regular(c));
        setClickable(true);
        setLongClickable(true);
        setFocusable(true);
        setOnLongClickListener(Feel.held(() -> host.hold(this)));
    }

    void bind(Note n) {
        headKept = null;
        if (note != null && note.stamp == n.stamp && note.key.equals(n.key) && note.children.size() == n.children.size() && !n.isGroup()) {
            boolean other = n.icon != note.icon;
            note = n;
            if (other) colours();           // its icon comes without a colour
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
        icons = pane == null ? ink.icon : pane.drawn(Skin.ICON);
        lit = pane == null ? ink.lit : pane.drawn(Skin.LIT);
        int bg = skin.body, white = skin.title | 0xFFFFFF, under = under();
        if (paints()) {
            bg = n.color | 0xFF000000;
            dark = Contrast.luminance(bg) < .4f;
        }
        back.setColor(bg);
        boolean paints = paints();
        strong = !dark ? 0xDE000000 : paints ? white : skin.title;
        soft = n.colorized ? (dark ? paints ? 0xDDFFFFFF : 0xDD000000 | skin.plain & 0xFFFFFF : 0xC0000000) : skin.soft;
        accent = n.colorized ? strong : n.color == 0 ? icons : Contrast.readable(n.color, under, glass ? 4.5f : 4f, skin.plain);
        if (n.icon != null) {
            n.icon = n.icon.mutate();
            Look.tint(n.icon, n.colorized ? strong : n.color == 0 ? soft : Contrast.readable(n.color, under, 3f, skin.plain));
        }
        Look.tint(arrow, strong);
        name.setColor(soft);
        titleP.setColor(strong);
        textP.setColor(strong);
        press.setColor(paints ? 0x18FFFFFF : skin.pressCard);
        if (was != null) was.sheet.discardDisplayList();
        for (int i = 0; i < buttons.size(); i++) buttons.get(i).color(button(buttons.get(i).own));
    }

    /** The row has a colour its app asked for. One that asked for it and named none lies on the look's own. */
    boolean paints() { return note.colorized && note.color != 0; }

    /** What texts and icons with colours of their own have to be readable on: a card where that is hardest. */
    private int under() { return pane != null ? pane.hardest() : glass ? skin.card(skin.plain == 0xFF000000 ? 0 : 1) : skin.body; }

    private static final int ACCENT = 0, ICONS = 1;          // no app asks for these two: they cannot be seen
    /** The colour of a button that has this one of its own. */
    private int button(int own) {
        float want = glass ? 4.5f : 3.5f;
        return own == ACCENT ? accent : own == ICONS ? icons : paints() ? Contrast.readable(own, back.getColor(), want) : Contrast.readable(own, under(), want, skin.plain);
    }

    /** The grey words within a line. They ask for the colour while they are drawn, so another look needs no new layout. */
    private final class Quiet extends CharacterStyle {
        @Override public void updateDrawState(TextPaint p) { p.setColor(soft); }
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

    /** The next form it gets because somebody opened or closed it may take the place of this one softly. False: whatever is on its way has arrived. */
    void turns(boolean on) {
        turning = on && skin.flows && !Feel.calm(getContext());
        if (!on) arrive();
    }

    void rebuild() {
        builtFor = -1;
        setContentDescription(TextUtils.concat(note.app, ", ", note.title, ", ", note.text));
        requestLayout();
        invalidate();
    }

    int backColor() { return back.getColor(); }

    /** The colour of a coloured message goes so many pixels further than the message itself: up to the edge of the card, if that has no outline or a thin one. Its parent sees to it that it does not get beyond that. */
    void beyond(float px) {
        if (beyond == px) return;
        beyond = px;
        invalidate();
    }

    /** Before skin(): it stands on this one instead of a card of the panel. */
    void on(Pane p) { pane = p; }

    /** on: lies on glass, draws no back of its own; a colour the app asked for becomes a film. */
    void skin(Skin s, boolean on) {
        boolean other = glass != on;
        skin = s;
        glass = on;
        ink.on(s, on, Skin.CARD);
        if (note != null) colours();
        for (int i = 0; i < buttons.size(); i++) buttons.get(i).skin(s);
        if (other) kept();
        invalidate();
    }

    /** The look stays: only now the words of a foreign layout are made readable on it, which means making it anew. */
    void kept() {
        if (remote == null || remoteOn == under()) return;
        removeView(remote);
        remote = null;
        rebuild();
    }

    /** x, y: where this row lies on the screen. */
    void behind(Glass g, float x, float y, float h) {
        if (!ink.behind(g, x, y, x + getWidth(), y + h)) return;
        if (note != null) colours();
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

    private void quiet(CharSequence s, int from) { if (s.length() > 0) blocks.get(blocks.size() - 1).quiet = from; }

    private void build(int width) {
        boolean group = note.isGroup() && groupOpen;
        leaves = turning && builtLast == width && (open != isOpen || guts != isGuts || group != isGroup);
        turning = false;
        if (leaves) leave(group);
        isOpen = open;
        isGuts = guts;
        isGroup = group;
        builtLast = width;
        kept.addAll(buttons);
        buttons.clear();
        fill(width);
        for (ActionView v : kept) {
            removeView(v);
            if (leaves) was.buttons.add(v);
        }
        kept.clear();
        if (was != null) same();
        if (leaves) turn.go();
        leaves = false;
    }

    private void fill(int width) {
        builtFor = width;
        blocks.clear();
        name.setTextSize(U.dp(12));
        headKept = null;
        titleP.setTextSize(U.dp(14));
        textP.setTextSize(U.dp(14));
        pictureHeight = 0;
        float x = U.dp(PAD);
        int wide = Math.round(width - 2 * x);
        if (guts) {
            drop();
            put(oneLine(note.title.length() > 0 ? note.title : note.text), titleP, x, U.dp(TITLE_BASE), wide, 1);
            textBottom = U.dp(TITLE_BASE + 14);
            addButton(getContext().getString(R.string.note_settings), ICONS, v -> host.guts(note, SETTINGS));
            if (note.clearable) addButton(getContext().getString(R.string.note_snooze), ICONS, v -> host.guts(note, SNOOZE));
            addButton(getContext().getString(R.string.done), ICONS, v -> host.guts(note, -1));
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
        } else {
            drop();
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
                s.setSpan(new Quiet(), from, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                base = put(s, titleP, x, base, wide, 1);
                quiet(s, from);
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
                s.setSpan(new Quiet(), n, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                base = put(s, titleP, x, base, i - from < 1 ? beside : wide, 5);
                quiet(s, n);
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
        for (Note.Action a : note.actions) addButton(a.title, a.color, v -> host.act(note, a, this));
    }

    /** own: the colour its app gave it, or one of the two above. */
    private void addButton(CharSequence t, int own, OnClickListener l) {
        // the same button stays the same view: with a progress that comes every second it would vanish from under the finger
        ActionView v = null;
        for (ActionView k : kept) if (v == null && k.is(t, own)) v = k;
        if (v == null) addView(v = new ActionView(getContext(), t, own));
        else kept.remove(v);
        v.skin(skin);
        v.color(button(own));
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
        drop();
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
            remoteOn = under();
            lighten(v, remoteOn, skin.plain, glass ? 4.5f : 3, glass ? 4.5f : 7);
            if (glass && !paints()) icons(v, remoteOn, skin.plain);          // a card in a colour of the app's own is no glass
            f.addView(v);
            remote = f;
            shown = r;
            remoteBig = big;
            addView(f, 0);
        } catch (Exception | LinkageError | OutOfMemoryError e) {      // another app's layout can fail in any way it likes
            remoteFailed = true;
        }
    }

    /**
     * Text without a colour of its own is written for a white card. least: what stands out less than that on this ground is made lighter, on a light one darker, until it stands out so much.
     * On a row that only shows a finger, and on a ground of the app's own, only words that nobody could read (3) are changed, towards what can be read there.
     */
    private static void lighten(View v, int under, int to, float least, float so) {
        if (v.getBackground() != null) {
            int g = shows(v.getBackground()) ? one(v.getBackground(), under) : under;
            if (g == 0) return;                                             // a picture: whoever chose it chose the words for it
            if (g != under) to = plain(g);
            under = g;
            least = 3;
            so = 4.5f;
        }
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            int c = t.getCurrentTextColor();
            if (Contrast.ratio(c | 0xFF000000, under) < least) t.setTextColor(Contrast.readable(c, under, so, to));
        } else if (v instanceof ViewGroup) {
            if (covered((ViewGroup) v)) {
                int g = cover((ViewGroup) v, under);
                if (g == 0 && to != 0xFFFFFFFF) return;                     // white words on the app's own dark picture stay white on a light card too
                if (g != 0 && g != under) {
                    to = plain(under = g);
                    least = 3;
                    so = 4.5f;
                }
            }
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) lighten(((ViewGroup) v).getChildAt(i), under, to, least, so);
        }
    }

    /** The same for icons that an app paints in one colour, on glass, where a grey made for a white card all but vanishes over a white app. A picture in its own colours stays as it is. */
    private static void icons(View v, int under, int to) {
        if (shows(v.getBackground())) return;
        if (v instanceof ViewGroup) {
            if (grounded((ViewGroup) v)) return;
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) icons(((ViewGroup) v).getChildAt(i), under, to);
        } else if (v instanceof ImageView) {
            ImageView i = (ImageView) v;
            ColorFilter f = i.getColorFilter();
            ColorStateList t = i.getImageTintList();
            PorterDuff.Mode m = i.getImageTintMode();
            if (f == null && t != null) f = new PorterDuffColorFilter(t.getColorForState(i.getDrawableState(), t.getDefaultColor()), m == null ? PorterDuff.Mode.SRC_IN : m);
            if (f == null) return;
            int c = painted(0xFF000000, f);
            if (c == painted(0xFFFFFFFF, f) && c >>> 24 > 0x40 && Contrast.ratio(c | 0xFF000000, under) < 3) i.setColorFilter(Contrast.readable(c, under, 3, to));      // fainter than that it is meant to be faint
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

    /** The same for words, only where that ground is as wide as they are: beside a mere icon they stand on the card. */
    private static boolean covered(ViewGroup g) {
        if (!grounded(g)) return false;
        int i = 0;
        while (g.getChildAt(i).getVisibility() != VISIBLE) i++;
        return g.getChildAt(i).getLayoutParams().width == ViewGroup.LayoutParams.MATCH_PARENT;
    }

    /** The colour of that ground on this one, or 0. */
    private static int cover(ViewGroup g, int under) {
        int i = 0;
        while (g.getChildAt(i).getVisibility() != VISIBLE) i++;
        View v = g.getChildAt(i);
        if (v.getBackground() != null && shows(v.getBackground())) under = one(v.getBackground(), under);
        if (under == 0 || !(v instanceof ImageView) || ((ImageView) v).getDrawable() == null) return under;
        ImageView p = (ImageView) v;
        ImageView.ScaleType s = p.getScaleType();
        // a small picture in the middle of it is no ground
        return p.getDrawable().getIntrinsicWidth() > 0 && s != ImageView.ScaleType.FIT_XY && s != ImageView.ScaleType.CENTER_CROP ? 0 : one(p.getDrawable(), p.getColorFilter(), under);
    }

    private static int one(Drawable d, int under) { return one(d, null, under); }

    /** What is to be seen where this lies on such a colour, if that is one colour (a rounded edge does not count); else 0. */
    private static int one(Drawable d, ColorFilter f, int under) {
        Bitmap b = Bitmap.createBitmap(5, 5, Bitmap.Config.ARGB_8888);
        try {
            Drawable.ConstantState s = d.getConstantState();
            if (s == null) return 0;
            Drawable own = s.newDrawable().mutate();                        // the view's own keeps its size
            own.setState(d.getState());
            own.setLevel(d.getLevel());
            own.setBounds(0, 0, 400, 400);
            if (f != null) own.setColorFilter(f);
            Canvas c = new Canvas(b);
            c.drawColor(under | 0xFF000000);
            c.scale(1 / 80f, 1 / 80f);
            own.draw(c);
        } catch (RuntimeException e) {                                      // one that cannot be drawn like this
            return 0;
        }
        int is = b.getPixel(2, 2);
        for (int i = 0; i < 9; i++) if (b.getPixel(1 + i % 3, 1 + i / 3) != is) return 0;
        return is;
    }

    /** White or black, whatever reads better on it. */
    private static int plain(int on) { return Contrast.ratio(on, 0xFFFFFFFF) >= Contrast.ratio(on, 0xFF000000) ? 0xFFFFFFFF : 0xFF000000; }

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
        /** It fades away: no finger may find anything in there any more. */
        boolean leaving;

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
            if (leaving) return false;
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

    // ---- one form takes the place of the other

    // The old writing goes first and only then the new comes in its place, so that no word ever lies on another. Below the shorter of the two there is only one: that
    // one has more time. What both have in the same place, as the title and the beginning of the text, stays as it is.
    private static final int OUT = 90, IN = 140, FREE = 210, TURN = 360;
    private static final Interpolator GOES = new PathInterpolator(0, 0, .8f, 1), COMES = new PathInterpolator(.4f, 0, 1, 1);

    /** What stood on the card before. */
    private static final class Was {
        final List<Block> blocks;
        final List<ActionView> buttons = new ArrayList<>();
        Guard remote;
        boolean open, guts, group, plain;
        float textBottom, pictureTop, pictureHeight, text, all;
        /** Its words on a sheet as high as the card was: a text draws no line that lies wholly below the view it is drawn into, and that one has its new height already. */
        final RenderNode sheet = new RenderNode("was");

        Was(List<Block> b) { blocks = new ArrayList<>(b); }

        void write(Canvas c) {
            if (!c.isHardwareAccelerated()) {
                for (int i = 0; i < blocks.size(); i++) if (!blocks.get(i).whole) NoteCard.write(c, blocks.get(i));
                return;
            }
            if (!sheet.hasDisplayList()) {
                Canvas q = sheet.beginRecording();
                for (int i = 0; i < blocks.size(); i++) if (!blocks.get(i).whole) NoteCard.write(q, blocks.get(i));
                sheet.endRecording();
            }
            c.drawRenderNode(sheet);
        }
    }

    private Was was;
    /** turning: the next form may come softly; leaves: right now the last one is being put aside. The rest: which form has been built, and for which width. */
    private boolean turning, leaves, isOpen, isGuts, isGroup, plain;
    private int builtLast = -1;
    private final Play turn = new Play(this::turn);
    private float turnTime = 1;
    /** How much of each is there: the old and the new where both have something, the old and the new below that; and what each of them began with. */
    private final float[] there = {0, 1, 0, 1}, began = new float[4];
    private float arrowAt, arrowFrom;
    /** How far down the text and the picture reach, and the buttons too; and how high the row is that the list shows of it. */
    private float text, all, tall;

    /** The form as it is now is the old one from here on. */
    private void leave(boolean group) {
        Was w = new Was(blocks);
        w.open = isOpen;
        w.guts = isGuts;
        w.group = isGroup;
        w.plain = plain;
        w.textBottom = textBottom;
        w.pictureTop = pictureTop;
        w.pictureHeight = pictureHeight;
        w.text = text;
        w.all = all;
        w.sheet.setPosition(0, 0, builtLast, (int) Math.ceil(all) + U.idp(8));
        for (ActionView v : buttons) v.from = v.atY + v.getTranslationY();
        boolean back = was != null && there[0] > 0 && was.open == open && was.guts == guts && was.group == group;       // closed again before the old writing was gone
        float up = there[0], low = there[2];
        began[0] = back ? 0 : there[1];
        began[2] = there[3];
        began[1] = back ? up : 0;
        began[3] = back ? low : 0;
        if (was != null && was.remote != null) removeView(was.remote);
        was = w;
        arrowFrom = arrowAt;
        turnTime = Math.max(.01f, Play.time(getContext(), skin, 1000) / 1000);
    }

    /** Another app's layout is not to be shown any more. */
    private void drop() {
        if (remote == null) return;
        if (leaves) {
            was.remote = remote;
            remote.leaving = true;
        } else {
            removeView(remote);
        }
        remote = null;
    }

    private boolean turn(float ms) {
        float t = ms / turnTime, out = OUT * began[0];
        there[0] = out <= 0 ? 0 : began[0] * (1 - GOES.getInterpolation(U.clamp01(t / out)));
        there[1] = U.lerp(began[1], 1, COMES.getInterpolation(U.clamp01((t - out) / IN)));
        there[2] = began[2] * (1 - GOES.getInterpolation(U.clamp01(t / FREE)));
        there[3] = U.lerp(began[3], 1, U.smooth(U.clamp01((t - 40) / FREE)));
        float f = Look.STANDARD.getInterpolation(U.clamp01(t / TURN));
        arrowAt = U.lerp(arrowFrom, isGroup || isOpen ? 1 : 0, f);
        for (int i = 0; i < buttons.size(); i++) if (buttons.get(i).stays()) buttons.get(i).setTranslationY((buttons.get(i).from - buttons.get(i).atY) * (1 - f));
        share();
        invalidate();
        if (t < TURN) return true;
        arrive();
        return false;
    }

    private void arrive() {
        turn.stop();
        if (was == null) return;
        if (was.remote != null) removeView(was.remote);
        was = null;
        there[0] = there[2] = 0;
        there[1] = there[3] = 1;
        arrowAt = isGroup || isOpen ? 1 : 0;
        for (ActionView v : buttons) {
            v.from = Float.NaN;
            v.setTranslationY(0);
        }
        share();
        invalidate();
    }

    /** The parts that are views of their own. */
    private void share() {
        float b = bound();
        for (int i = 0; i < buttons.size(); i++) {
            ActionView v = buttons.get(i);
            v.setAlpha(v.stays() ? 1 : v.atY >= b ? there[3] : there[1]);
        }
        if (remote != null) remote.setAlpha(there[1]);
        if (was != null && was.remote != null) was.remote.setAlpha(there[0]);
    }

    /** Down to here both forms have something. */
    private float bound() { return was == null ? 0 : stay() < 0 ? Math.min(was.all, all) : Math.min(was.text, text); }

    /** The upper edge of the buttons that both forms have: they glide to their new place, and all else ends above them. -1: there are none. */
    private float stay() {
        float y = -1;
        for (int i = 0; i < buttons.size(); i++) {
            ActionView v = buttons.get(i);
            if (v.stays() && (y < 0 || v.atY + v.getTranslationY() < y)) y = v.atY + v.getTranslationY();
        }
        return y;
    }

    /** Which lines, and how much of the first line that differs, stand in the same place in both forms. */
    private void same() {
        was.sheet.discardDisplayList();
        for (Block o : was.blocks) o.whole = false;
        for (Block b : blocks) {
            b.lines = 0;
            b.cut = 0;
            b.whole = false;
            for (Block o : was.blocks) if (Math.abs(o.x - b.x) < .5f && Math.abs(o.y - b.y) < .5f) same(o, b);
        }
    }

    private static void same(Block o, Block b) {
        CharSequence s = o.layout.getText(), t = b.layout.getText();
        int n = Math.min(o.layout.getLineCount(), b.layout.getLineCount());
        for (int i = 0; i < n; i++) {
            int at = b.layout.getLineStart(i), end = b.layout.getLineEnd(i), last = o.layout.getLineEnd(i), k = at;
            if (o.layout.getLineStart(i) != at || Math.abs(o.layout.getLineTop(i) - b.layout.getLineTop(i)) > 1) return;
            while (k < end && k < last && s.charAt(k) == t.charAt(k) && k < o.quiet == k < b.quiet) k++;
            if (k == end && k == last) {
                b.lines++;
                continue;
            }
            while (k > at && t.charAt(k - 1) != ' ') k--;           // only whole words stay
            if (k == at || b.layout.getParagraphDirection(i) < 0) return;
            float x = b.layout.getPrimaryHorizontal(k - 1);         // in front of the space: behind one that ends the line the next line begins
            if (Math.abs(x - o.layout.getPrimaryHorizontal(k - 1)) < 1) b.cut = x;
            return;
        }
        b.whole = o.whole = o.layout.getLineCount() == b.layout.getLineCount();
    }

    /** What the two of them have in common, as a rectangle of the card: the whole lines (0) or the beginning of the next (1). False: nothing. */
    private boolean common(Block b, int which) {
        float up = b.y - U.dp(3), gap = U.dp(2);
        if (which == 0) common.set(b.x - gap, up, b.x + b.layout.getWidth(), b.lines == 0 ? up : b.y + b.layout.getLineBottom(b.lines - 1) - gap);
        else common.set(b.x - gap, b.lines == 0 ? up : b.y + b.layout.getLineTop(b.lines) - gap, b.x + b.cut, b.cut <= 0 ? 0 : b.y + b.layout.getLineBottom(b.lines) - gap);
        return common.bottom > common.top;
    }

    private final android.graphics.RectF common = new android.graphics.RectF();

    /** Half there, a card is drawn on a sheet of its own size first. What stood on it before is higher than that and would be cut off. */
    @Override public boolean hasOverlappingRendering() { return was == null; }

    /** How high the row is that its list shows of it: a message in a colour of its own fills all of that. */
    void tall(float h) {
        if (tall == h) return;
        tall = h;
        if (note != null && paints()) invalidate();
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
        plain = !guts && !note.isGroup() && remote == null;
        text = remote != null ? U.dp(HEAD_ONLY) + remote.getMeasuredHeight() : U.dp(HEAD_ONLY);
        for (int i = 0; i < blocks.size(); i++) text = Math.max(text, blocks.get(i).y + blocks.get(i).layout.getHeight());
        if (plain && note.large != null) text = Math.max(text, U.dp(LARGE_Y + LARGE / 2));
        if (plain && bars()) text = Math.max(text, bar(textBottom, pictureTop, pictureHeight) + U.dp(4));
        if (plain && pictureHeight > 0) text = Math.max(text, pictureTop + pictureHeight);
        all = text;
        for (int i = 0; i < buttons.size(); i++) all = Math.max(all, buttons.get(i).atY + buttons.get(i).getMeasuredHeight());
        if (was != null) share();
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
        float w = getWidth(), pad = U.dp(PAD), cy = U.dp(HEAD_Y), high = skin.flows ? Math.max(getHeight(), tall) : getHeight();         // the row is still higher while it closes
        if (!glass) {
            c.drawRect(-beyond, -beyond, w + beyond, high + beyond, back);
        } else if (paints()) {
            film.setColor(Look.alpha(back.getColor(), dark ? .66f : 1));      // dark writing would drown on dark glass: such a row stays solid
            c.drawRect(-beyond, -beyond, w + beyond, high + beyond, film);
        }
        if (pressed > 0) {
            int full = press.getColor();
            press.setColor(Look.alpha(full, pressed));
            c.drawRect(-beyond, -beyond, w + beyond, high + beyond, press);
            press.setColor(full);
        }
        if (note.icon != null) {
            int s = U.idp(ICON), x = Math.round(pad), y = Math.round(cy - s / 2f);
            note.icon.setBounds(x, y, x + s, y + s);
            note.icon.draw(c);
        }
        float nx = U.dp(NAME_X);
        float room = w - nx - pad - U.dp(ARROW + 8), options = was == null || was.guts == guts ? guts ? 0 : 1 : guts ? there[0] : there[1];      // how much of what the options of a message leave away is there
        CharSequence head = head(options <= 0, room);
        int known = options <= 0 || options >= 1 ? head.length() : Math.min(head.length(), note.app.length());
        c.drawText(head, 0, known, nx, cy - (name.ascent() + name.descent()) / 2, name);
        if (known < head.length()) {
            name.setColor(Look.alpha(soft, options));
            c.drawText(head, known, head.length(), nx + name.measureText(head, 0, known), cy - (name.ascent() + name.descent()) / 2, name);
            name.setColor(soft);
        }
        if (options > 0 && note.opens()) {
            float a = U.dp(ARROW), ax = w - U.dp(ARROW_END) - a;
            arrow.setBounds(Math.round(ax), Math.round(cy - a / 2), Math.round(ax + a), Math.round(cy + a / 2));
            c.save();
            if (was != null && arrowAt > 0 && arrowAt < 1) c.rotate(180 * arrowAt, ax + a / 2, cy);
            else if (was != null ? arrowAt >= 1 : note.isGroup() ? groupOpen : open) c.scale(1, -1, ax + a / 2, cy);
            if (options < 1) arrow.setAlpha(Math.round(255 * options));
            arrow.draw(c);
            if (options < 1) arrow.setAlpha(255);
            c.restore();
        }
        if (was != null && (there[0] > 0 || there[1] < 1 || there[2] > 0 || there[3] < 1)) {
            both(c);
            return;
        }
        for (int i = 0; i < blocks.size(); i++) write(c, blocks.get(i));
        if (guts || note.isGroup() || remote != null) return;
        if (note.large != null) drawLarge(c, w - pad - U.dp(LARGE), U.dp(LARGE_Y - LARGE / 2));
        if (bars()) drawBar(c, bar(textBottom, pictureTop, pictureHeight), open);
        if (pictureHeight > 0) drawPicture(c, pictureTop, pictureHeight);
    }

    private static void write(Canvas c, Block b) {
        c.save();
        c.translate(b.x, b.y);
        b.layout.draw(c);
        c.restore();
    }

    /** The old form going and the new one coming. */
    private void both(Canvas c) {
        for (int i = 0; i < blocks.size(); i++) for (int k = 0; k < 2; k++) {
            Block b = blocks.get(i);
            if (b.whole && k == 1 || !b.whole && !common(b, k)) continue;
            c.save();
            if (!b.whole) c.clipRect(common);
            write(c, b);
            c.restore();
        }
        float mid = bound(), end = Math.max(was.all, all), low = stay();
        if (low >= 0) end = Math.min(end, low);
        boolean large = was.plain && plain && note.large != null, bar = was.plain && plain && bars() && (note.large == null || was.open == open) && was.pictureHeight == 0 && pictureHeight == 0 && was.textBottom == textBottom;
        if (large) drawLarge(c, getWidth() - U.dp(PAD + LARGE), U.dp(LARGE_Y - LARGE / 2));
        if (bar) drawBar(c, bar(textBottom, 0, 0), open);
        for (int i = 0; i < 4; i++) layer(c, i < 2 ? 0 : mid, i < 2 ? Math.min(mid, end) : end, there[i], i % 2 == 0, large, bar);
    }

    /** One of the two between these heights, without what both have in common. */
    private void layer(Canvas c, float from, float to, float a, boolean old, boolean large, boolean bar) {
        if (a <= 0 || to <= from) return;
        int n = a < 1 ? c.saveLayerAlpha(0, from, getWidth(), to, Math.round(255 * a)) : c.save();
        c.clipRect(0, from, getWidth(), to);
        for (int i = 0; i < blocks.size(); i++) for (int k = 0; k < 2; k++) if (!blocks.get(i).whole && common(blocks.get(i), k)) c.clipOutRect(common);
        if (old) was.write(c);
        else for (int i = 0; i < blocks.size(); i++) if (!blocks.get(i).whole) write(c, blocks.get(i));
        if (old ? was.plain : plain) {
            if (note.large != null && !large) drawLarge(c, getWidth() - U.dp(PAD + LARGE), U.dp(LARGE_Y - LARGE / 2));
            if (bars() && !bar) drawBar(c, old ? bar(was.textBottom, was.pictureTop, was.pictureHeight) : bar(textBottom, pictureTop, pictureHeight), old ? was.open : open);
            float high = old ? was.pictureHeight : pictureHeight;
            if (high > 0 && note.picture != null) drawPicture(c, old ? was.pictureTop : pictureTop, high);
        }
        if (old) for (int i = 0; i < was.buttons.size(); i++) was.buttons.get(i).ghost(c);
        c.restoreToCount(n);
    }

    private boolean bars() { return note.progressMax > 0 || note.progressUnknown; }
    private static float bar(float textBottom, float pictureTop, float pictureHeight) { return (pictureHeight > 0 ? pictureTop - U.dp(16) : textBottom - U.dp(TAIL)) - U.dp(1); }

    private void drawBar(Canvas c, float y, boolean open) {
        float w = getWidth(), pad = U.dp(PAD), h = U.dp(4), right = w - pad - (note.large != null && !open ? U.dp(LARGE + 12) : 0);
        bar.setColor(note.colorized ? 0x40FFFFFF : skin.groove(lit));
        c.drawRoundRect(pad, y, right, y + h, h / 2, h / 2, bar);
        bar.setColor(note.colorized ? strong : lit);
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

    private void drawPicture(Canvas c, float pictureTop, float pictureHeight) {
        float w = getWidth(), pad = U.dp(PAD);
        note.picture.setBounds(Math.round(pad), Math.round(pictureTop), Math.round(w - pad), Math.round(pictureTop + pictureHeight));
        c.save();
        c.clipRect(note.picture.getBounds());
        float iw = note.picture.getIntrinsicWidth(), ih = note.picture.getIntrinsicHeight(), k = Math.max((w - 2 * pad) / iw, pictureHeight / ih);
        int pw = Math.round(iw * k), ph = Math.round(ih * k), cx = Math.round(w / 2), my = Math.round(pictureTop + pictureHeight / 2);
        note.picture.setBounds(cx - pw / 2, my - ph / 2, cx + pw / 2, my + ph / 2);
        note.picture.draw(c);
        c.restore();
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

    private CharSequence headKept;
    private Note headOf;
    private long headTime;
    private boolean headBrief;
    private float headRoom;

    /** The first line as it fits. Made anew only when it would read differently: a card that opens or fades draws itself in every frame. */
    private CharSequence head(boolean brief, float room) {
        long past = System.currentTimeMillis() - note.when;
        long time = brief || note.when <= 0 ? 0 : note.chronometer ? Math.max(0, (note.countDown ? -past : past) / 1000) : note.showWhen ? past / 60000 : 0;
        if (headKept != null && headOf == note && headTime == time && headBrief == brief && headRoom == room) return headKept;
        headOf = note;
        headTime = time;
        headBrief = brief;
        headRoom = room;
        return headKept = TextUtils.ellipsize(brief ? note.app : header(), name, room, TextUtils.TruncateAt.END);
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

    /** How much of the light under a finger is there. On glass looks it comes and goes softly. */
    private float pressed, pressedFrom, pressTime;
    private final Play pressing = new Play(ms -> {
        float f = ms >= pressTime ? 1 : ms / pressTime;
        pressed = U.lerp(pressedFrom, isPressed() ? 1 : 0, f);
        invalidate();
        return f < 1;
    });
    private boolean wasPressed;

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
        if (pressing == null || isPressed() == wasPressed) return;          // null: asked by the class above before this one is made
        wasPressed = isPressed();
        pressedFrom = pressed;
        pressTime = skin.flows ? Play.time(getContext(), skin, wasPressed ? 75 : 150) : 0;
        if (pressTime > 0) {
            pressing.go();
        } else {
            pressing.stop();
            pressed = wasPressed ? 1 : 0;
        }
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
        else if (note.isGroup() || note.opens() && downY < U.dp(HEAD_Y * 2) && downX > getWidth() - U.dp(PAD + ARROW + 24)) {
            if (note.isGroup() ? !groupOpen : !open) Feel.tick(this, HapticFeedbackConstants.VIRTUAL_KEY, Feel.MORE);
            host.toggle(this);
        } else host.open(note, this);
        return true;
    }

    /** A word that can be pressed. */
    static final class ActionView extends View {
        int atX, atY;
        /** Where it was in the form before, if that had it too. */
        float from = Float.NaN;
        private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint press = Look.fill(0);
        private final CharSequence text;
        /** What makes it another button than one with the same word; its colour is worked out from that. */
        final int own;
        private Skin skin = Looks.now();

        ActionView(Context c, CharSequence t, int own) {
            super(c);
            this.own = own;
            text = t == null ? "" : t.toString();
            p.setTypeface(Look.medium(c));
            p.setTextSize(U.dp(14));
            setContentDescription(text);
            setClickable(true);
            setFocusable(true);
        }

        boolean stays() { return !Float.isNaN(from); }

        /** For a card that had it and still shows a little of it. */
        void ghost(Canvas c) {
            c.save();
            c.translate(atX, atY);
            words(c);
            c.restore();
        }

        void skin(Skin s) {
            skin = s;
            press.setColor(s.press);
            invalidate();
        }

        void color(int color) {
            if (p.getColor() == color) return;
            p.setColor(color);
            invalidate();
        }

        boolean is(CharSequence t, int own) { return text.toString().contentEquals(t == null ? "" : t) && this.own == own; }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.min(MeasureSpec.getSize(w), Math.max(U.idp(48), (int) Math.ceil(p.measureText(text, 0, text.length()) + U.dp(24)) + 1)), MeasureSpec.getSize(h));
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float k = Look.corner(skin, 8, getHeight() - U.dp(12));
            if (isPressed()) c.drawRoundRect(0, U.dp(6), getWidth(), getHeight() - U.dp(6), k, k, press);
            words(c);
        }

        private void words(Canvas c) {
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
        static int readable(int color, int on, float want) { return readable(color, on, want, Color.luminance(on) < .4f ? 0xFFFFFFFF : 0xFF000000, true); }

        /** On glass the card is not the same everywhere: there it goes where the look's own writing is, and what stands out on the other side of the card's colour does not count. */
        static int readable(int color, int on, float want, int to) { return readable(color, on, want, to, false); }

        private static int readable(int color, int on, float want, int to, boolean either) {
            int c = color | 0xFF000000;
            float ground = Color.luminance(on), end = Color.luminance(to) - ground;
            for (float t = 0; t < 1; t += .08f) {
                int m = Look.mix(c, to, t);
                if (ratio(m, on) >= want && (either || (Color.luminance(m) - ground) * end >= 0)) return m;
            }
            return to;
        }
    }
}
