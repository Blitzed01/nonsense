package app.cyberdrop;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Outline;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

/** What stands on the pane: the card of the list within the outline, and the finger on it. Up puts it away, to the side takes the message away, down opens it. */
final class PopCard extends ViewGroup {
    interface Moves {
        boolean sideways();
        boolean opens();
        void up();
        void side(int way);
        void open();
        /** The finger has lifted. */
        void lifted();
    }

    private static final int NONE = 0, SIDE = 1, ALONG = 2, DONE = 3;
    /** A finger that lands so soon after a message came was meant for what was there before: it opens nothing. The phone's own pop-ups wait as long. Milliseconds. */
    static final int EARLY = 700;

    final NoteCard card;
    private final Pane pane;
    private final Moves moves;
    private final int line, slop, fast;
    /** What does not fit is reached by scrolling: so far it is scrolled. */
    private float up, upBefore;
    private float downX, downY;
    /** The finger that counts, and where it is on the screen. */
    private int finger;
    private float atX, atY;
    private boolean early;
    private long since = -EARLY;
    private int way;
    private VelocityTracker speed;

    PopCard(Context c, Pane pane, NoteCard card, int line, float corner, Moves moves) {
        super(c);
        this.pane = pane;
        this.card = card;
        this.line = line;
        this.moves = moves;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        fast = U.idp(500);
        addView(card);
        // a press and a coloured message fill the card to its edges
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(line, line, v.getWidth() - line, v.getHeight() - line, Math.max(0, corner - line)); }
        });
    }

    /** The height of the pane for what the card shows now. */
    int wants(int w) {
        card.measure(MeasureSpec.makeMeasureSpec(w - 2 * line, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return card.getMeasuredHeight() + 2 * line;
    }

    /** From now on it shows another message. */
    void anew() {
        since = SystemClock.uptimeMillis();
        top();
    }

    /** From its beginning again. */
    void top() {
        up = 0;
        place();
    }

    private void place() { card.setTranslationY(-up); }
    /** So much of the card is below the pane when it stands still. */
    private float below() { return Math.max(0, card.getMeasuredHeight() + 2 * line - pane.rest().height()); }

    @Override protected void onMeasure(int w, int h) {
        wants(MeasureSpec.getSize(w));
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        card.layout(line, line, line + card.getMeasuredWidth(), line + card.getMeasuredHeight());
        up = Math.min(up, below());
        place();
        if (changed) invalidateOutline();
    }

    // ---- the finger. Its places on the screen, because the pane moves along with it

    @Override public boolean shouldDelayChildPressedState() { return false; }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            way = NONE;
            finger = e.getPointerId(0);
            downX = atX = e.getRawX();
            downY = atY = e.getRawY();
            early = e.getEventTime() - since < EARLY;
            upBefore = up;
            if (speed != null) speed.recycle();
            speed = VelocityTracker.obtain();
        }
        follow(e);
        if (way == NONE && (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL)) {       // a tap, or nothing
            end();
            return early;               // taken from what lies below the finger, so nothing is pressed
        }
        return way != NONE;
    }

    /** With a second finger on it the first one still counts; when that lifts, the other one goes on from where it is. */
    private void follow(MotionEvent e) {
        int a = e.getActionMasked(), i = e.findPointerIndex(finger);
        if (speed == null || i < 0) return;
        if (a == MotionEvent.ACTION_POINTER_UP && i == e.getActionIndex()) {
            i = i == 0 ? 1 : 0;
            finger = e.getPointerId(i);
            downX += e.getRawX(i) - atX;
            downY += e.getRawY(i) - atY;
            speed.clear();
        }
        atX = e.getRawX(i);
        atY = e.getRawY(i);
        MotionEvent raw = MotionEvent.obtain(e.getDownTime(), e.getEventTime(), a == MotionEvent.ACTION_DOWN ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_MOVE, atX, atY, 0);
        speed.addMovement(raw);
        raw.recycle();
        if (way != NONE || a != MotionEvent.ACTION_MOVE) return;
        float x = Math.abs(atX - downX), y = Math.abs(atY - downY);
        if (Math.max(x, y) > slop) way = x > y ? SIDE : ALONG;
    }

    @SuppressLint("ClickableViewAccessibility") @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) return true;
        follow(e);
        float dx = from(atX - downX), dy = from(atY - downY);
        if (a == MotionEvent.ACTION_MOVE) {
            if (way == SIDE) pane.drag(moves.sideways() ? dx : dx * .15f, 0);
            else if (way == ALONG) along(dy);
        } else if (a == MotionEvent.ACTION_UP) {
            speed.computeCurrentVelocity(1000);
            float vx = speed.getXVelocity(), vy = speed.getYVelocity(), rest = beyond(dy);
            // far enough counts, unless it is thrown back: a finger that lifts trembles
            int side = way != SIDE || !moves.sideways() ? 0 : Math.abs(dx) > getWidth() * .35f && vx * Math.signum(dx) > -fast || Math.abs(vx) > fast && vx * dx > 0 ? (int) Math.signum(dx) : 0;
            boolean away = way == ALONG && rest < 0 && (rest < -U.dp(28) && vy < fast || vy < -fast);
            end();
            if (side != 0) moves.side(side);
            else if (away) moves.up();
            else pane.settle();
        } else if (a == MotionEvent.ACTION_CANCEL) {
            pane.settle();
            end();
        }
        return true;
    }

    private void end() {
        way = NONE;
        if (speed != null) speed.recycle();
        speed = null;
        moves.lifted();
    }

    /** Without the first bit, that only decides which way it goes. */
    private float from(float d) { return Math.signum(d) * Math.max(0, Math.abs(d) - slop); }

    /** What is left of a way up or down after scrolling. */
    private float beyond(float dy) {
        float to = upBefore - dy;
        return to < 0 ? -to : Math.min(0, below() - to);
    }

    private void along(float dy) {
        float rest = beyond(dy);
        up = U.clamp(upBefore - dy, 0, below());
        place();
        if (rest > U.dp(20) && moves.opens()) {
            way = DONE;
            pane.settle();
            moves.open();
            return;
        }
        pane.drag(0, rest <= 0 ? rest : U.dp(24) * (1 - (float) Math.exp(-rest / U.dp(60))));
    }
}
