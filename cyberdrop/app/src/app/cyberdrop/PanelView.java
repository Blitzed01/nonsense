package app.cyberdrop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.session.MediaSession;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.OverScroller;
import java.util.List;

/**
 * The whole dropdown: darkened background, black strip, the card with the switches, the notifications, and the way they move.
 * Two numbers describe it: "open" (0 gone, 1 first swipe) and "full" (0 six tiles, 1 the whole grid).
 */
final class PanelView extends ViewGroup {
    interface Host extends QsCard.Host, HeadView.Taps, MediaCard.Host {
        void act(Note n, Note.Action a, View from);
        void guts(Note n, int what);
        Context remoteContext();
        void dismiss(Note n);
        void clearAll(List<Note> notes);
        void manage();
        MediaCard media(MediaSession.Token t);
        /** Decided: the panel goes on opening, or it closes. */
        void going(boolean open);
        /** The panel left the screen. */
        void closed();
        /** A volume key, up 1 or down -1. */
        void volume(int way);
        /** The phone refuses its live blur after all. */
        default void noBlur() {}
        /** A finger comes down on the open panel, or leaves it. */
        default void touched(boolean on) {}
    }

    private static final int IDLE = 0, OPEN = 1, FULL = 2, SCROLL = 3, DEAD = 4;
    private static final float LIST_GAP = 12.5f;       // 8T px between the card and the notifications
    private static final float BORN = 2.1f, MELT = 150;       // so much stronger is the bent edge at first; over so many pixels of a screen 1440 wide the cards flow into one another

    private final Host host;
    private final HeadView head;
    private final QsCard card;
    private final NoteList list;
    private final SliderView mirror;
    private final LevelView loud;
    private final Paint shade = new Paint(), top = new Paint(), bottom = new Paint();
    private Glass glass;                    // only there once something is to be drawn as glass
    private View frost = this;
    private int route, softness = Glass.BLUR, softNow;
    private boolean pour;
    private float poured = 1;
    private final Spring opening = new Spring(340, .0008f, v -> { open = v; place(); });
    private final Spring filling = new Spring(400, .0008f, v -> { full = v; place(); });
    private final Spring mirroring = new Spring(700, .01f, v -> { alone = v; place(); });
    private final Spring uncovering = new Spring(300, .004f, v -> { cover = v; invalidate(); });
    private final OverScroller scroller;
    private final int slop, minFling;
    private float open, full, scroll, alone, cover, dim = .62f;
    private int bottomInset, headInset;
    private float hole;
    private int mode;
    private float downX, downY, startOpen, startFull, startScroll;
    private float lowX, lowY;           // where a finger came down at the bottom edge, lowY 0 for none
    private boolean onCard, onList, tap, moved;
    private VelocityTracker speed;
    // the first swipe, driven by the strip over the status bar
    private boolean pulling, both, swept;       // swept: the light has run over the cards since the panel was last away
    private float shadedAt;

    PanelView(Context c, Host host) {
        super(c);
        this.host = host;
        ViewConfiguration vc = ViewConfiguration.get(c);
        slop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity();
        scroller = new OverScroller(c);
        setWillNotDraw(false);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
        addView(list = new NoteList(c, new ListHost()));
        addView(card = new QsCard(c, new CardHost()));
        addView(head = new HeadView(c, host));
        addView(mirror = new SliderView(c, new CardHost()));
        mirror.setCard(true);
        mirror.setVisibility(INVISIBLE);
        mirror.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(loud = new LevelView(c));
    }

    // ---- what it shows

    void setTiles(List<Tile> t) { card.setTiles(t); }
    void showTiles(boolean animate) { card.showTiles(animate); }
    void setNotes(List<Note> n) { list.set(n, open > .2f); }

    void setStatus(StatusInfo i) {
        head.show(i);
        card.show(i);
    }

    void setBrightness(float v) {
        card.slider.show(v);
        mirror.show(v);
    }

    /** How the glass is made: Glass.FLAT, LIVE, PICTURE or CARDS; softness: radius of the live blur in pixels, 0 for none. */
    void setGlass(int route, int softness, boolean pour) {
        boolean on = route != Glass.FLAT;
        this.route = route;
        this.softness = softness;
        this.pour = on && pour && SemBlur.hasGradient();
        if (on && glass == null) glass = new Glass(this::again);
        if (on) {
            glass.soft(softness);
            glass.made(route == Glass.PICTURE && softness == 0 ? Glass.CARDS : route);         // nothing soft wanted between the cards
            glass.pours(pour);
            glass.size(getHeight(), topEdge());
        }
        setClipChildren(!on);           // the boxes are drawn here and glide on when the list is already shorter: their words go with them
        head.setGlass(on);
        card.setGlass(on);
        list.setGlass(on);
        mirror.setGlass(on);
        if (route != Glass.LIVE || softness == 0) {
            if (getVisibility() == VISIBLE && softNow > 0) soften(1); else noBlur();       // taken away for good once the panel is gone
        }
        place();
    }

    /** The colour a card has at its lightest; coloured texts and icons are chosen to be readable on it. */
    int lightest() { return route == Glass.FLAT ? Look.PANEL : Glass.lightest(); }

    /** Where the live blur lives: in this view's window, or in one of its own below it. */
    void setPane(View v) { frost = v; }

    /** What lies behind the panel, or null. */
    void setPicture(Shot.Pics p) {
        if (glass == null) return;
        glass.show(p);
        invalidate();
    }

    /** What lies behind the panel moves. */
    void restless() {
        if (glass == null) return;
        glass.moves();
        invalidate();
    }

    Shot.Pics picture() { return glass == null ? null : glass.picture(); }

    /** Fully open and as soft as it gets: only then can be seen whether the phone really draws its blur. */
    boolean settled() { return open >= 1 && alone == 0 && softNow == softness && poured >= 1; }

    /** The phone's live blur lies below this view, which never moves or fades itself. Set only when it changes, and never 0 while something of the panel can be seen. */
    private void soften(int r) {
        if (r != softness) r = Math.max(1, r / 4 * 4);
        float to = pour ? Glass.fullTo(open) : 1;
        if (r == softNow && to == poured) return;
        softNow = r;
        poured = to;
        if (!(to >= 1 ? SemBlur.put(frost, r) : SemBlur.put(frost, r, Glass.ends(open), to, 180, false))) host.noBlur();
    }

    private void noBlur() {
        if (softNow == 0) return;
        softNow = 0;
        SemBlur.none(frost);
    }

    void setDim(float d) {
        dim = d;
        invalidate();
    }

    /** How dark the open panel makes the screen beside the cards, 0..1. On glass their shadow takes about a fifth more of the light there. */
    float dim() { return route == Glass.FLAT ? dim : 1 - .8f * (1 - dim); }

    /** Heights of the phone's own bars, and the middle of the camera hole from the top, 0 for none. In pixels. */
    void setInsets(int statusBar, int navigation, float hole) {
        if (statusBar == headInset && navigation == bottomInset && hole == this.hole) return;
        headInset = statusBar;
        bottomInset = navigation;
        this.hole = hole;
        head.setCentre(centre());
        requestLayout();
    }

    /** Nothing behind the panel shows through, at once; off lets it fade back. */
    void cover(boolean on) {
        uncovering.stop();
        if (on) cover = 1;
        else if (cover > 0) uncovering.go(cover, 0, 0, null);
        invalidate();
    }

    void showLevel(int icon, float level) { loud.show(icon, level); }

    void tick() { list.tick(); }

    // ---- opening and closing

    boolean isOpen() { return open > 0 || opening.running(); }
    float openness() { return open; }
    /** Under a finger that came from the top, and not sent away since. */
    boolean pulled() { return pulling && open > 0; }

    /** The finger starts pulling at the top. fingers: two open the whole grid. */
    void pullBegin(boolean both) {
        opening.stop();
        filling.stop();
        pulling = true;
        this.both = both;
        startOpen = open;
        startFull = open > 0 ? full : 0;
        if (open <= 0) {
            full = 0;
            scroll = 0;
            card.reset();
            list.reset();
        }
    }

    void pullBoth() { both = true; }

    /** How far the finger has moved down since pullBegin. */
    void pull(float dy) {
        if (!pulling) return;
        float first = topEdge() + card.quickHeight(), rest = card.fullHeight() - card.quickHeight();
        float way = startOpen * first + dy;
        open = U.clamp01(way / first);
        full = both ? U.clamp01(startFull + Math.max(0, way - first) / rest) : startFull;
        place();
    }

    void pullEnd(float speedY) {
        if (!pulling) return;
        pulling = false;
        float first = topEdge() + card.quickHeight(), rest = card.fullHeight() - card.quickHeight();
        boolean stay = Math.abs(speedY) > minFling * 2 ? speedY > 0 : open > .4f;
        settle(stay, speedY / first);
        if (stay) grow(both && (speedY > minFling || full > .3f), Math.max(0, speedY) / rest);
    }

    private void settle(boolean show, float v) {
        opening.go(open, show ? 1 : 0, v, show ? null : this::gone);
        if (show && !filling.running()) grow(isWhole(), 0);         // the panel may have been sent away while a finger had the grid half open
        host.going(show);
    }

    private void grow(boolean whole, float v) {
        int to = whole ? 1 : 0;
        if (full == to && v == 0 && !filling.running()) return;
        filling.go(full, to, v, null);
    }

    /** There at once, as if it had never been away. */
    void showNow(boolean whole) {
        if (!isOpen()) pullBegin(false);
        pulling = false;
        opening.stop();
        filling.stop();
        open = 1;
        full = whole ? 1 : 0;
        swept = true;
        place();
        host.going(true);
    }

    boolean isWhole() { return full > .5f; }

    /** This panel is about to be replaced: nothing of it may move or report any more. */
    void still() { for (Spring s : new Spring[] {opening, filling, mirroring, uncovering}) s.stop(); }

    void show(boolean whole) {
        if (!isOpen()) pullBegin(false);
        pulling = false;
        settle(true, 0);
        grow(whole, 0);
    }

    void hide(boolean animate) {
        pulling = false;
        mode = DEAD;
        scroller.abortAnimation();
        if (animate && open > 0) {
            settle(false, 0);
        } else {
            opening.stop();
            filling.stop();
            open = 0;
            place();
            gone();
        }
    }

    private void gone() {
        if (softNow > 1) soften(1);                 // shut at once: nothing strong may stay behind
        if (glass != null) glass.show(null);
        full = 0;
        scroll = 0;
        alone = 0;
        cover = 0;
        mirroring.stop();
        filling.stop();
        uncovering.stop();
        loud.hide();
        card.reset();
        list.reset();
        place();
        host.closed();
        post(() -> { if (getVisibility() != VISIBLE) noBlur(); });      // once the window is really gone
    }

    // ---- places

    /** The clock stands beside the camera hole. On the 8T that is 69 of its pixels down; this screen's hole may sit a little elsewhere. */
    private float centre() { return hole > 0 ? hole : U.f(HeadView.CENTRE); }
    private float topEdge() { return Math.max(headInset, centre() + U.f(HeadView.HEIGHT - HeadView.CENTRE)); }
    private int column() { return getWidth() > getHeight() ? Math.min(getWidth(), U.px(1570)) : getWidth(); }

    @Override protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs), col = w > h ? Math.min(w, U.px(1570)) : w, inner = Math.max(1, col - 2 * U.px(24));
        card.grid(w > h);
        int un = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), in = MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY);
        head.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.round(topEdge()), MeasureSpec.EXACTLY));
        loud.measure(in, MeasureSpec.makeMeasureSpec(U.idp(44), MeasureSpec.EXACTLY));
        card.measure(in, un);
        list.measure(in, un);
        mirror.measure(in, MeasureSpec.makeMeasureSpec(U.idp(SliderView.ROW), MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int x = (r - l - card.getMeasuredWidth()) / 2;
        head.layout(0, 0, head.getMeasuredWidth(), head.getMeasuredHeight());
        for (View v : new View[] {card, list, mirror}) v.layout(x, 0, x + v.getMeasuredWidth(), v.getMeasuredHeight());
        float edge = topEdge();
        loud.layout(x, Math.round(edge), x + loud.getMeasuredWidth(), Math.round(edge) + loud.getMeasuredHeight());
        if (changed || edge != shadedAt) {
            shadedAt = edge;
            top.setShader(new LinearGradient(0, 0, 0, U.dp(126), 0xFF000000, 0, Shader.TileMode.CLAMP));
            bottom.setShader(new LinearGradient(0, b - t - U.dp(96), 0, b - t, 0, 0x55000000, Shader.TileMode.CLAMP));
            if (glass != null) glass.size(b - t, edge);
        }
        scroll = U.clamp(scroll, 0, maxScroll());
        place();
    }

    private float maxScroll() {
        return list.beyond(getHeight() - topEdge() - card.quickHeight() - U.f(LIST_GAP) - bottomInset - U.dp(8));
    }

    private void place() {
        if (getWidth() == 0) return;
        card.setFull(full);
        float h = card.height(), edge = topEdge(), shift = -(1 - open) * (edge + h), see = 1 - alone;
        float up = shift - scroll * (1 - full);         // the whole grid is always at the top; folded again, the list is where it was
        head.setTranslationY(shift);
        head.setAlpha(see);
        card.setTranslationY(edge + up);
        card.setAlpha(see);
        list.setTranslationY(edge + h + U.f(LIST_GAP) + up);
        list.setAlpha(see * U.part(open, .25f, 1));
        mirror.setTranslationY(edge + up + h - U.dp(QsCard.sliderUp()) - mirror.getHeight() / 2f);
        mirror.setAlpha(alone);
        mirror.setVisibility(alone > 0 ? VISIBLE : INVISIBLE);
        if (route == Glass.LIVE && softness > 0 && open > 0) soften(Math.round(softness * SemBlur.curve(open) * see));
        if (open < .2f) swept = false;
        else if (open > .62f && !swept) {
            swept = true;
            if (route != Glass.FLAT && ValueAnimator.areAnimatorsEnabled()) glass.sweep();
        }
        invalidate();
    }

    /** How black the screen behind is made. */
    private float dark() { return Math.max(dim * (route == Glass.FLAT ? open : Glass.dusk(open)), cover) * (1 - alone); }

    @Override protected void onDraw(Canvas c) {
        float see = 1 - alone;
        int w = getWidth(), h = getHeight();
        if (route != Glass.FLAT) {
            if (open > 0) panes(c, w, h, see);
            return;
        }
        shade.setColor(Math.round(255 * dark()) << 24);
        c.drawRect(0, 0, w, h, shade);
        // the shadow below the black strip moves along with it
        top.setAlpha(Math.round(255 * see));
        c.save();
        c.translate(0, head.getHeight() + head.getTranslationY());
        c.drawRect(0, 0, w, U.dp(126), top);
        c.restore();
        bottom.setAlpha(Math.round(255 * U.clamp01(open) * see));
        c.drawRect(0, h - U.dp(96), w, h, bottom);
    }

    /** On glass the panel draws all panes, from the top down so that each throws its shadow on the one above; the cards themselves draw only what stands on them. */
    private void panes(Canvas c, int w, int h, float see) {
        glass.begin(cover);
        flow();
        if (route == Glass.PICTURE && softness > 0) glass.backdrop(c, w, h, open * see);
        glass.darken(c, w, h, dark(), U.clamp01(open) * see);
        float x = card.getLeft(), y = card.getTranslationY();
        paper = c;
        if (see > 0) glass.card(c, Glass.CARD, x, y, x + card.getWidth(), y + card.height(), U.f(QsCard.RADIUS), Look.CYAN, see);
        if (list.getAlpha() > 0) {
            list.leaving(boxes);
            list.boxes(boxes);
        }
        glass.near = card.shade();
        if (see > 0) card.discs(c, x, y, discs);
        if (alone > 0) glass.card(c, Glass.ROW, x, mirror.getTranslationY(), x + mirror.getWidth(), mirror.getTranslationY() + mirror.getHeight(), U.dp(8), 0, alone);
        paper = null;
    }

    /** The glass wants another frame: the very next one, or one so many ms from now. */
    private void again(long ms) {
        if (ms > 0) postInvalidateDelayed(ms);
        else postInvalidateOnAnimation();
    }

    /** While the panel opens its glass is alive: the edges bend strongly at first and settle, and the cards come as one sheet that parts on the last stretch. */
    private void flow() {
        if (open >= 1 || !ValueAnimator.areAnimatorsEnabled()) return;
        float melt = MELT * (1 - U.smooth(U.part(open, .55f, .98f)));
        pieces = 0;
        if (melt > 1) {
            sheet[pieces++] = card.getTranslationY();
            sheet[pieces++] = card.getTranslationY() + card.height();
            list.boxes(cards);
        }
        glass.flow(U.lerp(BORN, 1, Look.EASE.getInterpolation(U.clamp01(open))), melt, sheet, pieces);
    }

    private void piece(RectF b, float a, boolean foot, int cover, float share, float from, float to) {
        float y = list.getTranslationY();
        if (foot || pieces == sheet.length || sheet[pieces - 2] == y + b.top) return;           // several players lie in one card
        sheet[pieces++] = y + b.top;
        sheet[pieces++] = y + b.bottom;
    }

    // onDraw makes nothing new: what it hands to the list and the card is made once
    private Canvas paper;
    private final NoteList.Box boxes = this::box, cards = this::piece;
    private final QsCard.Disc discs = this::disc;
    private final float[] sheet = new float[40];        // upper and lower edge of every card, from the top down
    private int pieces;

    private void box(RectF b, float a, boolean foot, int cover, float share, float from, float to) {
        float x = list.getLeft(), y = list.getTranslationY(), far = U.f(60);        // as far as a shadow reaches onto the screen
        if (y + Math.max(b.top, from) > getHeight() + far || y + Math.min(b.bottom, to) < -far) return;
        if (foot) {
            glass.words(paper, x + b.left, y + b.top, x + b.right, y + b.bottom, list.getAlpha() * a);
            return;
        }
        boolean part = from > b.top || to < b.bottom;           // one player among others: only its own part of the pane
        if (part) {
            paper.save();
            paper.clipRect(0, from > b.top ? y + from : -far, getWidth(), to < b.bottom ? y + to : getHeight());
        }
        glass.card(paper, Glass.CARD, x + b.left, y + b.top, x + b.right, y + b.bottom, U.f(QsCard.RADIUS), Look.CYAN, list.getAlpha() * a, cover, share);
        if (part) paper.restore();
    }

    private void disc(float x, float y, float there, float on, float a, float held, float touchX, float touchY) {
        float r = U.dp(TileView.DISC / 2) * (1 + TileView.GROWS * held), see = (1 - alone) * a;
        boolean below = on < 1 || held > 0;
        // its ring goes while the lit look comes, and gets brighter under a finger
        if (below) glass.disc(paper, x, y, r, Look.alpha(held > 0 ? Look.mix(Glass.RING, Glass.HELD, held) : Glass.RING, 1 - on), see * there, on, held, touchX, touchY);
        if (on > 0) glass.lit(paper, x, y, r, see * on, held, !below);
    }

    /** On glass the cards that are scrolled up melt away below the clock, words and all. */
    @Override protected boolean drawChild(Canvas c, View v, long time) {
        if (v == head && route != Glass.FLAT && open > 0) glass.clear(c, getWidth(), head.getHeight() + head.getTranslationY(), dark(), U.clamp01(open) * (1 - alone), U.clamp01(scroll * (1 - full) / U.f(37.5f)) * (1 - alone));
        return super.drawChild(c, v, time);
    }

    // ---- touch

    /** On glass everything answers the finger at once, except the messages: their list scrolls and says so itself. */
    @Override public boolean shouldDelayChildPressedState() { return route == Glass.FLAT; }

    private void anchor(MotionEvent e) {
        downX = e.getX();
        downY = e.getY();
        startOpen = open;
        startFull = full;
        startScroll = scroll;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (speed != null) speed.recycle();
            speed = VelocityTracker.obtain();
            moved = false;
            lowX = e.getX();
            lowY = e.getY() > getHeight() - U.dp(56) ? e.getY() : 0;
        }
        if (speed != null) speed.addMovement(e);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) host.touched(true);
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) host.touched(false);
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) moved = true;
        if (e.getActionMasked() == MotionEvent.ACTION_UP && !moved) {
            // a flick can be so short that nothing was reported between its two ends
            MotionEvent m = MotionEvent.obtain(e);
            m.setAction(MotionEvent.ACTION_MOVE);
            super.dispatchTouchEvent(m);
            m.recycle();
        }
        super.dispatchTouchEvent(e);
        // the phone took a finger that moved up from the bottom edge: its gesture for "home", which closes its own dropdown too
        if (open > 0 && e.getActionMasked() == MotionEvent.ACTION_CANCEL && lowY - e.getY() > Math.abs(e.getX() - lowX)) hide(true);
        return true;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = IDLE;
                tap = true;
                anchor(e);
                float bottomOfCard = card.getTranslationY() + card.height();
                boolean inside = e.getX() >= card.getLeft() && e.getX() < card.getRight();
                onCard = e.getY() < bottomOfCard && inside || e.getY() < topEdge();
                onList = !onCard && inside && e.getY() < list.getTranslationY() + list.total();
                if (!scroller.isFinished()) {
                    scroller.abortAnimation();
                    mode = SCROLL;
                    return true;
                }
                if (pulling || opening.running() && opening.goal() < 1) {
                    opening.stop();
                    mode = OPEN;
                    return true;
                }
                return false;           // still opening or unfolding: it looks finished long before it is, so taps count already
            case MotionEvent.ACTION_MOVE:
                if (mode != IDLE) return true;
                float dx = e.getX() - downX, dy = e.getY() - downY;
                // up to 45 degrees is sideways; on a bar up to 60, because a thumb turns around its joint and begins that steep
                if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx) * (card.slider.touched() || list.onTrack() ? 1.7f : 1)) {
                    if (dy > 0) mode = full >= 1 ? DEAD : scroll > 0 && !(onCard && e.getY() < topEdge()) ? SCROLL : FULL;
                    else mode = full > (filling.goal() > 0 ? 0 : .1f) ? FULL : onList && scroll < maxScroll() - 1 ? SCROLL : OPEN;      // all but folded is folded
                    if (mode == OPEN) opening.stop();
                    if (mode == FULL) filling.stop();
                    tap = false;
                    anchor(e);
                    return true;
                }
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (mode == IDLE && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            if (Math.abs(e.getX() - downX) > slop) tap = false;
            onInterceptTouchEvent(e);
        }
        float dy = e.getY() - downY, rest = Math.max(1, card.fullHeight() - card.quickHeight());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_POINTER_UP:
                // keep following the finger that stays
                if (e.getActionIndex() == 0 && e.getPointerCount() > 1) downY += e.getY(1) - e.getY(0);
                break;
            case MotionEvent.ACTION_MOVE:
                if (mode == OPEN) open = U.clamp01(startOpen + dy / (topEdge() + card.height()));
                else if (mode == FULL) full = U.clamp01(startFull + dy / rest);
                else if (mode == SCROLL) {
                    float to = startScroll - dy;
                    scroll = U.clamp(to, 0, maxScroll());
                    if (to < -slop && full < 1) {       // pulled past the top: the grid opens under the same finger
                        filling.stop();
                        anchor(e);
                        mode = FULL;
                    }
                }
                if (mode != IDLE) place();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                float v = 0;
                if (speed != null) {
                    speed.computeCurrentVelocity(1000);
                    v = speed.getYVelocity();
                }
                boolean fling = Math.abs(v) > minFling * 2;
                if (mode == OPEN) {
                    boolean stay = fling ? v > 0 : open > .5f;
                    settle(stay || !up, v / (topEdge() + card.height()));
                } else if (mode == FULL) {
                    grow(up && fling ? v > 0 : full > .5f, v / rest);
                } else if (mode == SCROLL) {
                    if (fling && up) {
                        scroller.fling(0, Math.round(scroll), 0, Math.round(-v), 0, 0, 0, Math.round(maxScroll()));
                        postInvalidateOnAnimation();
                    }
                } else if (mode == IDLE && up && tap && !onCard && !onList) {
                    hide(true);
                }
                mode = IDLE;
        }
        return true;
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scroll = U.clamp(scroller.getCurrY(), 0, maxScroll());
            place();
            postInvalidateOnAnimation();
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (!down && !e.isCanceled()) back();
            return true;
        }
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (down) host.volume(k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** Back folds the grid first and closes the panel second. */
    void back() {
        if (filling.running() ? filling.goal() > 0 : full > 0) grow(false, 0);
        else hide(true);
    }

    // ---- the parts talk to the owner, except where the panel itself has to act

    private class CardHost implements QsCard.Host {
        @Override public void tile(Tile t) { host.tile(t); }
        @Override public void tileSettings(Tile t) { host.tileSettings(t); }
        @Override public void date() { host.date(); }
        @Override public void carrier() { host.carrier(); }
        @Override public void edit() { host.edit(); }
        @Override public void gear() { host.gear(); }
        @Override public void gearHeld() { host.gearHeld(); }
        @Override public float level() { return host.level(); }
        @Override public boolean auto() { return host.auto(); }

        @Override public void setLevel(float v, boolean last) {
            mirror.show(v);
            host.setLevel(v, last);
        }

        @Override public void setAuto(boolean on) { host.setAuto(on); }
        @Override public void moved() { if (route != Glass.FLAT) invalidate(); }

        /** Only the slider stays while the brightness changes, so the screen behind can be judged. */
        @Override public void dragging(boolean on) {
            mirroring.go(alone, on ? 1 : 0, 0, null);
            host.dragging(on);
        }
    }

    private final class ListHost implements NoteList.Host {
        @Override public void open(Note n, View from) { host.open(n, from); }
        @Override public void act(Note n, Note.Action a, View from) { host.act(n, a, from); }
        @Override public void toggle(NoteCard c) { list.toggle(c); }
        @Override public void hold(NoteCard c) { list.guts(c, true); }

        @Override public void guts(Note n, int what) {
            list.closeGuts();
            if (what >= 0) host.guts(n, what);
        }

        @Override public Context remoteContext() { return host.remoteContext(); }
        @Override public void dismiss(Note n) { host.dismiss(n); }
        @Override public void clearAll(List<Note> notes) { host.clearAll(notes); }
        @Override public void manage() { host.manage(); }
        @Override public MediaCard media(MediaSession.Token t) { return host.media(t); }

        @Override public void moved() { if (route != Glass.FLAT) invalidate(); }

        @Override public void resized() {
            float max = maxScroll();
            if (scroll > max) {
                scroll = max;
                place();
            }
        }
    }

    /** The volume while the keys are pressed: the phone's own display would be hidden behind the panel. */
    private static final class LevelView extends View {
        private final Paint back = Look.fill(Look.PANEL), line = Look.line(Look.CYAN, U.f(QsCard.LINE)), rest = Look.fill(Look.TRACK), full = Look.fill(Look.YELLOW);
        private Drawable icon;
        private float level;
        private final Runnable fade = () -> animate().alpha(0).setDuration(200).withEndAction(this::hide);

        LevelView(Context c) {
            super(c);
            setVisibility(INVISIBLE);
        }

        void show(int res, float v) {
            icon = Look.icon(getContext(), res, Look.CYAN);
            level = U.clamp01(v);
            animate().cancel();
            setAlpha(1);
            setVisibility(VISIBLE);
            invalidate();
            removeCallbacks(fade);
            postDelayed(fade, 1300);
        }

        void hide() {
            removeCallbacks(fade);
            setVisibility(INVISIBLE);
        }

        @Override protected void onDraw(Canvas c) {
            float o = U.f(QsCard.LINE) / 2, w = getWidth(), h = getHeight(), r = U.f(QsCard.RADIUS), cy = h / 2, s = U.dp(20), t = U.dp(2), x0 = U.dp(56), x1 = w - U.dp(22);
            c.drawRoundRect(o, o, w - o, h - o, r, r, back);           // solid, on glass too: it lies on the card's own texts
            c.drawRoundRect(o, o, w - o, h - o, r, r, line);
            icon.setBounds(Math.round(U.dp(20)), Math.round(cy - s / 2), Math.round(U.dp(20) + s), Math.round(cy + s / 2));
            icon.draw(c);
            c.drawRoundRect(x0, cy - t, x1, cy + t, t, t, rest);
            c.drawRoundRect(x0, cy - t, U.lerp(x0, x1, level), cy + t, t, t, full);
        }
    }
}
