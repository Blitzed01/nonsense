package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.session.MediaSession;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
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
final class PanelView extends ViewGroup implements Looks.Shows {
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

    private static final int IDLE = 0, OPEN = 1, FULL = 2, SCROLL = 3, DEAD = 4, LEAN = 5;         // LEAN: there is nothing more to pull out, it only gives
    private static final float LIST_GAP = 12.5f;       // 8T px between the card and the notifications
    private static final float QUICK = 1.24f, GONE = .05f, BORN = 2.1f, MELT = 150;       // glass is sent away faster, and all of its softness is gone when so much of it is still open; so much stronger is the bent edge at first; over so many pixels of a screen 1440 wide the cards flow into one another

    private final Host host;
    private final HeadView head;
    private final QsCard card;
    private final NoteList list;
    private final SliderView mirror;
    private final LevelView loud;
    private final Paint shade = new Paint(), top = new Paint(), bottom = new Paint();
    private Glass glass;                    // only there once something is to be drawn as glass
    private View frost = this;
    /** The look to draw with, and what is made of it: glass asked for by the glass check has the glass of the look "glass" where the chosen look has none. */
    private Skin look = Looks.now(), skin = look;
    /** What the glass can be made of, for a host that leaves it to the look whether there is any; -1: route alone counts. */
    private int can = -1;
    private boolean own, late;          // own: the softness is the look's and goes along with it; late: another look has come while the panel was away
    boolean even = true;                // drawn pixel for pixel, see Glass.even()
    private int given, route, softness, softNow;        // given: how the host wants the glass made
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
    // how it gives at its ends: only drawn a little off its place, so every finger hits what it would hit without this
    private float lean;                 // pixels, down from the upper end, up (below 0) from the lower end of the list
    private final Spring leaning = new Spring(400, .3f, v -> { lean = v; invalidate(); });
    private float leaves;               // how far open it was when it was sent away, 0: it was not
    private float risen = 1;            // how much of a panel that takes the place of another one is there already
    private float rose;
    private final Play rising = new Play(this::rising);
    private boolean passed;             // pulled far enough to stay open
    private long ticked;
    // once per opening, both 0 in the looks as they come: the light that runs round the card, and the picture that trips
    private Glass.Halo halo;
    private final Paint bits = new Paint();
    private boolean ringed, tripped;    // that is done for this opening
    private long rings, trips;          // when it began, 0: it does not run
    private int bit;
    private static long before;         // when the picture tripped last
    private boolean calm;               // nothing bends, gives or flashes: asked when a movement begins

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
        mirror.follows(card.slider);
        mirror.setVisibility(INVISIBLE);
        mirror.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(loud = new LevelView(c));
        dress();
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

    /** The look in use, and how the glass is made: Glass.FLAT, LIVE, PICTURE or CARDS. pour: the softness runs down from the top with the finger. */
    void wear(Skin s, int route, boolean pour) {
        can = -1;
        take(s, route, pour);
    }

    /** For a panel that is on show somewhere else, like the sample above the settings: glass made like this whenever the look has any, else none. Without a window all of it works too. */
    void glass(int can) {
        this.can = can;
        take(look, look.glassy ? can : Glass.FLAT, false);
    }

    /** The look it draws. */
    Skin skin() { return look; }

    /** Another look, seen from the next frame on: colours and numbers only. A panel that is away takes it over when it is needed. */
    @Override public void skin(Skin s) {
        if (isAttachedToWindow() && getVisibility() != VISIBLE) late = true;
        else change(s);
    }

    /** And what takes longer. */
    @Override public void kept(Skin s) {
        late = false;
        change(s);
        card.kept();
        list.kept();
    }

    private void change(Skin s) {
        if (!s.equals(look)) take(s, can < 0 ? given : s.glassy ? can : Glass.FLAT, pour);
    }

    private void take(Skin s, int route, boolean pour) {
        look = s;
        own = true;
        given = route;
        // where it is made from a picture, the look says from one frame to the next whether that is between the cards too
        if (route == Glass.PICTURE && s.sharp) route = Glass.CARDS;
        made(route, radius(route), pour);
        dim = skin.dark;
        invalidate();
    }

    /** Radius of the blur in this screen's pixels. */
    private int radius(int route) {
        if (route == Glass.LIVE && look.sharp) return 0;            // no pictures: this one could not be kept to the cards
        int side = Math.min(getWidth(), getHeight());
        if (side == 0) side = Math.min(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels);
        return Math.round(dressed(route).radius * side / 1440f);
    }

    private Skin dressed(int route) { return route == Glass.FLAT ? look.flat() : look.glassy ? look : look.on(Skin.GLASS); }

    /** The same with a softness that is not the look's. softness: radius of the live blur in pixels, 0 for none. */
    void setGlass(int route, int softness, boolean pour) {
        can = -1;
        own = false;
        given = route;
        made(route, softness, pour);
    }

    private void made(int route, int softness, boolean pour) {
        boolean on = route != Glass.FLAT, other = this.route != route || (glass == null) == on;
        this.route = route;
        this.softness = softness;
        this.pour = on && pour && SemBlur.hasGradient();
        if (on && glass == null) glass = new Glass(this::again);
        if (on) glass.even(even);
        dress();
        if (on) {
            glass.soft(softness);
            glass.made(route == Glass.PICTURE && softness == 0 ? Glass.CARDS : route);         // nothing soft wanted between the cards
            glass.pours(pour);
            if (other) glass.size(getHeight(), topEdge());
        }
        clips();
        if (route != Glass.LIVE || softness == 0) {
            if (getVisibility() == VISIBLE && softNow > 0) soften(1); else noBlur();       // taken away for good once the panel is gone
        }
        place();
    }

    /** On glass the boxes are drawn here and glide on when the list is already shorter: their words go with them. Where the phone makes none, only as long as they glide. */
    private void clips() { setClipChildren(route == Glass.FLAT && !(look.glassy && list.glides())); }

    /** Hands the look to everything that draws. */
    private void dress() {
        skin = dressed(route);
        boolean on = route != Glass.FLAT;
        if (on) glass.skin(skin);
        head.skin(skin, on);
        card.skin(skin, on);
        list.skin(skin, on);
        mirror.skin(skin, on);
        loud.skin(skin);
        opening.like(skin.pace, 1);
        filling.like(skin.pace, swing());
        mirroring.like(skin.pace, 1);
        uncovering.like(skin.pace, 1);
        leaning.like(skin.pace, swing());
    }

    /** Follows the chosen look as long as it stands in a window. */
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Looks.add(this);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Looks.remove(this);
    }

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

    /** What lies behind the phone's own blur by now, for the colours that go by it. False: none of them does. */
    boolean lit(Shot.Pics p) {
        if (glass == null || !glass.asked()) return false;
        glass.also(p);
        invalidate();
        return true;
    }

    Shot.Pics picture() { return glass == null ? null : glass.picture(); }

    /** Fully open and as soft as it gets: only then can be seen whether the phone really draws its blur. */
    boolean settled() { return open >= 1 && !opening.running() && alone == 0 && softNow == softness && poured >= 1 && risen >= 1; }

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
        if (late) kept(Looks.now());
        opening.stop();
        filling.stop();
        pulling = true;
        this.both = both;
        startOpen = open;
        startFull = open > 0 ? full : 0;
        if (open <= 0) {
            calm = Feel.calm(getContext());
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
        lean(Math.max(0, way - first - (both ? (1 - startFull) * rest : 0)));
        place();
    }

    void pullEnd(float speedY) {
        if (!pulling) return;
        pulling = false;
        loose();
        float first = topEdge() + card.quickHeight(), rest = card.fullHeight() - card.quickHeight();
        boolean stay = Math.abs(speedY) > minFling * 2 ? speedY > 0 : open > .4f;
        settle(stay, speedY / first);
        if (stay) grow(both && (speedY > minFling || full > .3f), Math.max(0, speedY) / rest);
    }

    private void settle(boolean show, float v) {
        if (!show && skin.flows) {
            if (opening.running() && opening.goal() == 0 && v == 0) {       // on its way already: a second word must not slow it down
                host.going(false);
                return;
            }
            if (leaves == 0 || open > leaves) leaves = U.clamp(open, 2 * GONE, 1);
        }
        opening.like(show || !skin.flows ? skin.pace : QUICK * skin.pace, show ? swing() : 1);           // a swing would let something of it look in again from above
        opening.go(open, show ? 1 : 0, v, show ? null : this::gone);
        if (show && !filling.running()) grow(isWhole(), 0);         // the panel may have been sent away while a finger had the grid half open
        host.going(show);
    }

    private void grow(boolean whole, float v) {
        int to = whole ? 1 : 0;
        if (full == to && v == 0 && !filling.running()) return;
        filling.like(skin.pace, swing());
        filling.go(full, to, v, null);
    }

    /** Damping of the springs: calm, nothing goes beyond its place, whatever the look says. */
    private float swing() { return calm ? 1 : skin.damping; }

    /** There at once, as if it had never been away. */
    void showNow(boolean whole) {
        if (!isOpen()) pullBegin(false);
        pulling = false;
        loose();
        opening.stop();
        filling.stop();
        open = 1;
        full = whole ? 1 : 0;
        swept = ringed = tripped = true;
        place();
        host.going(true);
    }

    boolean isWhole() { return full > .5f; }

    /** This panel is about to be replaced: nothing of it may move or report any more. */
    void still() {
        rising.stop();
        for (Spring s : new Spring[] {opening, filling, mirroring, uncovering, leaning}) s.stop();
    }

    void show(boolean whole) {
        if (!isOpen()) pullBegin(false);
        pulling = false;
        loose();                    // the phone took the finger away while the panel gave
        settle(true, 0);
        grow(whole, 0);
    }

    void hide(boolean animate) {
        pulling = false;
        mode = DEAD;
        loose();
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
        leaning.stop();
        lean = leaves = 0;
        rings = trips = 0;
        up();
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
        if (changed && own && softness != radius(route)) made(route, radius(route), pour);
        scroll = U.clamp(scroll, 0, maxScroll());
        place();
    }

    private float maxScroll() {
        return list.beyond(getHeight() - topEdge() - card.quickHeight() - U.f(LIST_GAP) - bottomInset - U.dp(8));
    }

    private void place() {
        if (getWidth() == 0) return;
        card.setFull(full);
        if (open >= leaves && !(opening.running() && opening.goal() == 0)) leaves = 0;         // caught, and all of it is there again: a finger that takes it along later takes the glass along too
        float h = card.height(), edge = topEdge(), shift = -(1 - open) * (edge + h), see = 1 - alone;
        float up = shift - scroll * (1 - U.clamp01(full));         // the whole grid is always at the top; folded again, the list is where it was
        head.setTranslationY(Math.min(0, shift));
        head.setAlpha(see);
        card.setTranslationY(edge + up);
        card.setAlpha(see);
        list.setTranslationY(edge + h + U.f(LIST_GAP) + up);
        list.setAlpha(see * U.part(open, .25f, 1));
        mirror.setTranslationY(edge + up + h - U.dp(QsCard.sliderUp()) - mirror.getHeight() / 2f);
        mirror.setAlpha(alone);
        mirror.setVisibility(alone > 0 ? VISIBLE : INVISIBLE);
        if (route == Glass.LIVE && softness > 0 && open > 0) soften(Math.round(softness * SemBlur.curve(open * left(), skin.arrive) * see * risen));
        boolean far = open > .4f;
        if (far != passed && pulling && SystemClock.uptimeMillis() - ticked > 150) {
            ticked = SystemClock.uptimeMillis();
            Feel.tick(this, far ? HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE : HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE, Feel.MORE);
        }
        passed = far;
        if (open < .2f) ringed = tripped = false;
        else if (!pulling && mode != OPEN && opening.goal() >= 1) once();
        if (open < .2f) swept = false;
        else if (open > .62f && !swept) {
            swept = true;
            if (route != Glass.FLAT && !calm) glass.sweep();
        }
        invalidate();
    }

    /** How black the screen behind is made. */
    private float dark() { return Math.max(dim * (route == Glass.FLAT ? Math.min(1, open) : Glass.dusk(open, skin)), cover) * (1 - alone); }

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
        glass.leave(left(), calm);
        lights();
        flow();
        if (route == Glass.PICTURE && softness > 0) glass.backdrop(c, w, h, open * see);
        glass.darken(c, w, h, dark(), U.clamp01(open) * see);
        float x = card.getLeft(), y = card.getTranslationY() + lean;
        paper = c;
        if (see > 0) glass.card(c, Glass.CARD, x, y, x + card.getWidth(), y + card.height(), U.f(skin.round), skin.line, see);
        if (list.getAlpha() > 0) {
            list.leaving(boxes);
            list.boxes(boxes);
        }
        glass.near = card.shade();
        if (see > 0) card.discs(c, x, y, discs);
        float row = mirror.getTranslationY() + lean;
        if (alone > 0) glass.card(c, Glass.ROW, x, row, x + mirror.getWidth(), row + mirror.getHeight(), Look.corner(skin, 8, mirror.getHeight()), 0, alone);
        SliderView s = card.slider;
        if (s.grown() > 0) glass.knob(c, x + s.knob(), row + mirror.getHeight() / 2f, s.radius(), s.lit(), s.grown());          // the row alone lies where the card has it, so one of the two is always there
        paper = null;
    }

    /** Every part learns how bright it is behind it, at the place it has once the panel stands; who has a colour that depends on it changes that. Before the parts are drawn. */
    private void lights() {
        card.slider.lens(glass.lens());
        float y = topEdge() - scroll * (1 - U.clamp01(full)), x = card.getLeft();
        card.behind(glass, x, y);
        list.behind(glass, list.getLeft(), y + card.height() + U.f(LIST_GAP));
        mirror.behind(glass, x, y + card.height() - U.dp(QsCard.sliderUp()) - mirror.getHeight() / 2f);
    }

    /** The glass wants another frame: the very next one, or one so many ms from now. */
    private void again(long ms) {
        if (ms > 0) postInvalidateDelayed(ms);
        else postInvalidateOnAnimation();
    }

    /** While the panel opens its glass is alive: the edges bend strongly at first and settle, and the cards come as one sheet that parts on the last stretch. */
    private void flow() {
        if (open >= 1 || calm) return;
        float melt = MELT * skin.share(Skin.MELT) * (1 - U.smooth(U.part(open, .55f, .98f)));
        pieces = 0;
        if (melt > 1) {
            sheet[pieces++] = card.getTranslationY() + lean;
            sheet[pieces++] = card.getTranslationY() + lean + card.height();
            list.boxes(cards);
        }
        float born = U.lerp(BORN, 1, Look.EASE.getInterpolation(U.clamp01(open))), left = left();
        glass.flow(left < 1 ? 1 + (born - 1) * U.part(left, .6f, 1) : born, melt, sheet, pieces);
    }

    private void piece(RectF b, float a, boolean foot, int cover, float share, float from, float to) {
        float y = list.getTranslationY() + low();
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
        float x = list.getLeft(), y = list.getTranslationY() + low(), far = U.f(60);        // as far as a shadow reaches onto the screen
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
        glass.card(paper, Glass.CARD, x + b.left, y + b.top, x + b.right, y + b.bottom, U.f(skin.round), skin.line, list.getAlpha() * a, cover, share);
        if (part) paper.restore();
    }

    private void disc(float x, float y, float a, TileView t) {
        float r = card.radius() * (1 + t.grows()), see = (1 - alone) * a, held = t.held(), on = t.on(), front = t.front();
        boolean below = on < 1 || held > 0;
        // its ring goes while the lit look comes, and gets brighter under a finger
        if (below) glass.disc(paper, x, y, r, Look.alpha(held > 0 ? Look.mix(skin.halo, held(), Math.min(1, held)) : skin.halo, t.rim()), see * t.there(), on, held, x + t.touchX(), y + t.touchY());
        if (on <= 0) return;
        if (front >= 0) glass.spreads(x + t.frontX(), y + t.frontY(), r * front, t.inside(), t.outside(), on);
        glass.lit(paper, x, y, r, front < 0 ? see * on : see, held, !below, t.lit());
    }

    /** The ring of a tile under a finger: nearly the outline's colour. */
    private int held() { return Look.mix(skin.ring, skin.line, .85f) & 0xF2FFFFFF; }

    /** On glass the cards that are scrolled up melt away below the clock, words and all. */
    @Override protected boolean drawChild(Canvas c, View v, long time) {
        if (v == head && route != Glass.FLAT && open > 0) glass.clear(c, getWidth(), head.getHeight() + head.getTranslationY(), dark(), U.clamp01(open) * (1 - alone), U.clamp01((scroll - Math.min(0, lean)) * (1 - full) / U.f(37.5f)) * (1 - alone));
        float y = v == card || v == mirror ? lean : v == list ? low() : 0;
        boolean more;
        if (y == 0) {
            more = super.drawChild(c, v, time);
        } else {
            c.save();
            c.translate(0, y);
            more = super.drawChild(c, v, time);
            c.restore();
        }
        if (v == card && (rings | trips) != 0) flashes(c);
        return more;
    }

    // ---- on the card's outline, once it is open: never where something is written, and no finger waits for it

    private static final int ROUND = 520, OUT = 200, STEP = 33, RARELY = 600000;

    /** The panel is about to be open, and no finger holds it any more. */
    private void once() {
        if (!ringed && open > .85f) {
            ringed = true;
            if (!calm && look.get(Skin.EDGE) > 0) {
                if (halo == null) halo = new Glass.Halo();
                rings = SystemClock.uptimeMillis();
            }
        }
        if (tripped || open < .97f) return;
        tripped = true;
        long now = SystemClock.elapsedRealtime();
        if (calm || look.get(Skin.GLITCH) == 0 || look.get(Skin.GLITCH) == 1 && can < 0 && before > 0 && now - before < RARELY) return;
        if (can < 0) before = now;              // the sample above the settings always shows it
        trips = SystemClock.uptimeMillis();
        bit = (int) (now % 7);
    }

    private void flashes(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float l = card.getLeft(), t = card.getTranslationY() + lean, r = l + card.getWidth(), b = t + card.height(), a = (1 - alone) * left();
        int round = skin.ms(ROUND), ms = (int) (now - rings);
        if (rings != 0 && ms < round + OUT) {
            halo.draw(c, l, t, r, b, U.f(skin.round), U.f(skin.width), look.line, look.share(Skin.EDGE) * a, Look.STANDARD.getInterpolation(U.clamp01(ms / (float) round)), Math.max(0, ms - round));
            postInvalidateOnAnimation();
        } else rings = 0;
        int step = (int) (now - trips) / STEP;
        if (trips != 0 && step < 5) {
            if (step != 3) trip(c, step, l, t, r, b, a);
            postInvalidateOnAnimation();
        } else trips = 0;
    }

    /** For each step of 33 ms: how many pieces of the outline are off their place, how far at most, how strong. The fourth is clean, the rest only an echo. */
    private static final int[] PIECES = {6, 4, 3, 0, 1}, ASIDE = {24, 15, 0, 0, 8}, TINTED = {90, 56, 40, 0, 32};
    private static final float[] WHERE = {.11f, .74f, .43f, .92f, .27f, .59f, .83f, .05f, .51f, .36f, .68f, .19f, .97f}, HIGH = {54, 20, 96, 34, 120, 26, 72};

    /** Pieces of both long sides and of the upper edge stand beside themselves for a moment, all of them within the empty border around what the card shows. */
    private void trip(Canvas c, int step, float l, float t, float r, float b, float a) {
        float px = U.f(.75f), thin = Math.max(U.f(skin.width), 2 * px), in = U.f(skin.round), most = l - 2 * px;
        for (int i = 0; i < PIECES[step]; i++) {
            int k = bit + 5 * step + i;
            boolean left = (k & 1) == 0;
            float high = HIGH[k % HIGH.length] * px, y = U.lerp(t + in, b - in - high, WHERE[k % WHERE.length]), way = Math.min(ASIDE[step] * px * (1 - .3f * (i % 3)), most), x = left ? l : r, to = left ? -way : way;
            bits.setColor(Look.alpha(step == 1 && i == 0 ? 0xFFF8F008 : skin.line, TINTED[step] / 255f * a));
            c.drawRect(Math.min(x, x + to), y, Math.max(x, x + to), y + high, bits);
            if (way > 0) c.drawRect(x + to - thin / 2, y, x + to + thin / 2, y + high, bits);
            float wide = 3 * high, at = U.lerp(l + in, r - in - wide, WHERE[(k + 6) % WHERE.length]);
            if (i < PIECES[step] / 2) c.drawRect(at, t - Math.min(way, 9 * px), at + wide, t + thin, bits);
        }
    }

    // ---- it goes, and it comes in place of another one

    /** Sent away, the glass goes before the cards do: 1 all of it is there. Caught on the way or pulled down again it comes back just as it went. */
    private float left() { return open >= leaves ? 1 : U.part(open, GONE, leaves); }

    /** The phone was turned: the panel for the new side comes up softly in place of the old one. The phone's own blur knows nothing of that, its strength rises along. from: how much of the old one had come up itself, if it was turned a moment ago. */
    void rise(float from) {
        if (Feel.calm(getContext())) return;
        rose = from < 1 ? from : 0;
        rising.go();
    }

    float risen() { return risen; }

    private boolean rising(float ms) {
        risen = Math.min(1, rose + ms / 200);
        place();
        return risen < 1;
    }

    /** All of it. */
    private void up() {
        if (risen >= 1) return;
        rising.stop();
        risen = 1;
        place();
    }

    @Override public void draw(Canvas c) {
        if (risen >= 1) {
            super.draw(c);
            return;
        }
        int all = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * risen));
        super.draw(c);
        c.restoreToCount(all);
    }

    // ---- both ends give. What is open, how far the list is scrolled and what lies under a finger know nothing of it

    /** The messages go a little further than the card above them; at the end of the list everything goes together. */
    private float low() { return lean > 0 ? 1.6f * lean : lean; }

    /** Most it gives to a finger, in pixels of this screen. */
    private float give() { return calm ? 0 : look.get(Skin.GIVE) * Math.min(getWidth(), getHeight()) / 1440f; }

    /** So many pixels has a finger gone beyond the end, below 0 beyond the lower end of the list. One that is on its way back is taken over where the finger catches up with it. */
    private void lean(float beyond) {
        float most = (beyond < 0 ? 2.5f : 1) * give(), to = most <= 0 ? 0 : beyond < 0 ? most * (float) (Math.exp(.35f * beyond / most) - 1) : most * (float) (1 - Math.exp(-.21f * beyond / most));
        if (leaning.running()) {
            if (to * lean <= 0 || Math.abs(to) < Math.abs(lean)) return;
            leaning.stop();
        }
        lean = to;
    }

    /** The finger is gone. */
    private void loose() { if (lean != 0 && !leaning.running()) leaning.go(lean, 0, 0, null); }

    /** The list runs into one of its ends, v pixels a second fast, below 0 upwards. */
    private void bump(float v) {
        float most = 60 / 56f * give(), w = 20 * (float) Math.E * skin.pace;        // a push of w carries this spring one pixel out
        if (most > 0) leaning.push(lean, 0, Math.signum(v) * w * most * (float) (1 - Math.exp(-Math.abs(v) / w / most)));
    }

    /** Shows how it gives, as if a quick finger had run into its upper end. */
    void stretch() {
        calm = Feel.calm(getContext());
        if (open >= 1) bump(getHeight() * 5);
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
                calm = Feel.calm(getContext());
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
                    if (dy > 0) mode = full >= 1 ? LEAN : scroll > 0 && !(onCard && e.getY() < topEdge()) ? SCROLL : FULL;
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
                if (mode == OPEN) {
                    float way = topEdge() + card.height();
                    open = U.clamp01(startOpen + dy / way);
                    lean(Math.max(0, dy - (1 - startOpen) * way));
                } else if (mode == FULL) {
                    full = U.clamp01(startFull + dy / rest);
                    lean(Math.max(0, dy - (1 - startFull) * rest));
                } else if (mode == LEAN) {
                    lean(Math.max(0, dy));
                } else if (mode == SCROLL) {
                    float to = startScroll - dy, end = maxScroll();
                    scroll = U.clamp(to, 0, end);
                    lean(Math.min(0, end - to));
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
                loose();
                mode = IDLE;
        }
        return true;
    }

    @Override public void computeScroll() {
        float v = scroller.getCurrVelocity(), was = scroll;         // still that of the last frame: at the end there is none left
        if (scroller.computeScrollOffset()) {
            float end = maxScroll();
            scroll = U.clamp(scroller.getCurrY(), 0, end);
            if (scroll != was && (scroll <= 0 || scroll >= Math.min(end, Math.round(end)))) bump(scroll < was ? v : -v);        // a fling ends at a whole pixel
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
            if (down) {
                host.volume(k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1);
                Feel.tick(this, HapticFeedbackConstants.SEGMENT_TICK, Feel.MORE);
            }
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

        @Override public void moved() {
            clips();
            if (route != Glass.FLAT) invalidate();
        }

        @Override public void resized() {
            clips();
            float max = maxScroll();
            if (scroll > max) {
                scroll = max;
                place();
            }
        }
    }

    /** The volume while the keys are pressed: the phone's own display would be hidden behind the panel. */
    private static final class LevelView extends View {
        private final Paint back = Look.fill(0), line = Look.line(0, 1), rest = Look.fill(0), full = Look.fill(0);
        private final Look.Ink ink = new Look.Ink();
        private Skin skin = Looks.now();
        private Drawable icon;
        private float level;
        private final Runnable fade = () -> animate().alpha(0).setDuration(Feel.calm(getContext()) ? 0 : skin.ms(200)).withEndAction(this::hide);

        LevelView(Context c) {
            super(c);
            setVisibility(INVISIBLE);
        }

        /** Always solid, on glass too: it lies on the card's own texts. */
        void skin(Skin s) {
            skin = s;
            ink.on(s, false, Skin.CARD);
            back.setColor(s.body);
            line.setColor(s.line);
            line.setStrokeWidth(U.f(s.width));
            rest.setColor(s.track & 0xFFFFFF | 0x1E000000);       // the one for solid cards
            full.setColor(ink.lit);
            if (icon != null) Look.tint(icon, ink.icon);
            invalidate();
        }

        void show(int res, float v) {
            icon = Look.icon(getContext(), res, ink.icon);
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
            float o = U.f(skin.width) / 2, w = getWidth(), h = getHeight(), r = U.f(skin.round), cy = h / 2, s = U.dp(20), t = U.dp(2), x0 = U.dp(56), x1 = w - U.dp(22);
            c.drawRoundRect(o, o, w - o, h - o, r, r, back);
            if (o > 0) c.drawRoundRect(o, o, w - o, h - o, r, r, line);
            icon.setBounds(Math.round(U.dp(20)), Math.round(cy - s / 2), Math.round(U.dp(20) + s), Math.round(cy + s / 2));
            icon.draw(c);
            c.drawRoundRect(x0, cy - t, x1, cy + t, t, t, rest);
            c.drawRoundRect(x0, cy - t, U.lerp(x0, x1, level), cy + t, t, t, full);
        }
    }
}
