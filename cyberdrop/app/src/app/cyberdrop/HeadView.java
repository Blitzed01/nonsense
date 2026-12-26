package app.cyberdrop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/** The black strip at the very top: clock on the left, battery on the right, the middle free for the camera hole. */
final class HeadView extends View {
    /** Bottom of the strip and centre of its text, in 8T pixels, measured on the real screen. */
    static final float HEIGHT = 134.6f, CENTRE = 69f, SIDE = 63f;

    interface Taps { void clock(); void battery(); }

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = Look.fill(0xFFFFFFFF);
    private final Drawable frame, bolt, boltEdge;
    private final Taps taps;
    private StatusInfo info = new StatusInfo();
    private float downX, centre = U.f(CENTRE);

    HeadView(Context c, Taps taps) {
        super(c);
        this.taps = taps;
        text.setTypeface(Look.medium(c));
        text.setColor(0xFFFFFFFF);
        frame = Look.icon(c, R.drawable.k_battery, 0xFFFFFFFF);
        bolt = Look.icon(c, R.drawable.k_battery_bolt, 0xFFFFFFFF);
        boltEdge = Look.icon(c, R.drawable.k_battery_bolt_edge, 0xFF000000);
        setBackgroundColor(0xFF000000);
        setClickable(true);
    }

    private int lit = Look.YELLOW;

    /** glass: no strip of its own, the panel draws what lies behind the clock. Clock and icons stay white in every look, because it is always dark up here; the colour of a charging battery has to be readable on that. */
    void skin(Skin s, boolean glass) {
        setBackgroundColor(glass ? 0 : 0xFF000000);
        lit = NoteCard.Contrast.readable(s.lit, 0xFF000000, Skin.SIGN);            // without glass too: a battery filled with black would look empty
        invalidate();
    }

    /** Middle of the text, from the top. */
    void setCentre(float y) {
        centre = y;
        invalidate();
    }

    void show(StatusInfo i) {
        info = i;
        setContentDescription(i.clock + ", " + i.battery + "%");
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        text.setTextSize(U.dp(14));
        float cy = centre, side = U.f(SIDE), base = cy - (text.ascent() + text.descent()) / 2;
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(info.clock, side, base, text);
        // battery, drawn in OnePlus's 12 x 20 grid: the outline, and the inside filled from below
        float w = U.dp(8.94f), h = U.dp(14.9f), right = getWidth() - side, top = cy - h / 2, g = w / 12;
        int color = info.saver ? 0xFFFFB61F : info.charging ? lit : 0xFFFFFFFF;
        fill.setColor(color);
        c.drawRect(right - w + g, top + (18.5f - 16 * U.clamp01(info.battery / 100f)) * g, right - g, top + 18.5f * g, fill);
        Drawable[] parts = info.charging ? new Drawable[] {frame, boltEdge, bolt} : new Drawable[] {frame};
        for (Drawable d : parts) {
            d.setBounds(Math.round(right - w), Math.round(top), Math.round(right), Math.round(top + h));
            d.draw(c);
        }
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(info.battery + "%", right - w - U.dp(4), base, text);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) downX = e.getX();
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() {
        super.performClick();
        if (downX < getWidth() * .33f) taps.clock();
        else if (downX > getWidth() * .67f) taps.battery();
        return true;
    }
}
