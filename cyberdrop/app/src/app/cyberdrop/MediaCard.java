package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

/** What is playing: cover, title, artist, three buttons; opened, also the position in the track. */
final class MediaCard extends ViewGroup {
    interface Host { void open(Note n, View from); }

    private static final float COVER = 156, HEIGHT = 124, SEEK = 40;       // cover in 8T px, the rest in dp

    private final Host host;
    private final MediaController control;
    private Note note;
    private boolean open, playing, canSeek, onTrack, seeking;
    private CharSequence title = "", artist = "";
    private long length, at, atTime;
    private float rate, seekTo;
    private Bitmap cover;
    private int tint = Look.PANEL, film;
    private boolean glass;
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG), big = new TextPaint(Paint.ANTI_ALIAS_FLAG), small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint back = new Paint(), art = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), bar = Look.fill(0);
    private final Drawable arrow, play, pause;
    private final Knob previous, toggle, next;
    private float downX, downY;
    private final int slop;

    private final MediaController.Callback changes = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { state(s); }
        @Override public void onMetadataChanged(MediaMetadata m) { data(m); }
    };

    MediaCard(Context c, MediaController control, Host host) {
        super(c);
        this.control = control;
        this.host = host;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
        arrow = Look.icon(c, R.drawable.k_expand, Look.NOTE_TEXT);
        play = Look.icon(c, R.drawable.k_media_play, 0xFFFFFFFF);
        pause = Look.icon(c, R.drawable.k_media_pause, 0xFFFFFFFF);
        name.setTypeface(Look.regular(c));
        name.setTextSize(U.dp(12));
        name.setColor(Look.NOTE_TEXT);
        big.setTypeface(Look.medium(c));
        big.setTextSize(U.dp(14));
        big.setColor(Look.NOTE_TITLE);
        small.setTypeface(Look.regular(c));
        small.setTextSize(U.dp(13));
        small.setColor(Look.NOTE_TEXT);
        addView(previous = new Knob(c, Look.icon(c, R.drawable.k_media_previous, 0xFFFFFFFF), 24, R.string.previous));
        addView(toggle = new Knob(c, play, 32, R.string.play_pause));
        addView(next = new Knob(c, Look.icon(c, R.drawable.k_media_next, 0xFFFFFFFF), 24, R.string.next));
        previous.setOnClickListener(v -> control.getTransportControls().skipToPrevious());
        next.setOnClickListener(v -> control.getTransportControls().skipToNext());
        toggle.setOnClickListener(v -> {
            if (playing) control.getTransportControls().pause();
            else control.getTransportControls().play();
        });
        setClickable(true);
        setFocusable(true);
    }

    void bind(Note n) {
        note = n;
        if (n.icon != null) {
            n.icon = n.icon.mutate();
            Look.tint(n.icon, n.color == 0 ? name.getColor() : NoteCard.Contrast.readable(n.color, Look.under, 3f));
        }
        data(control.getMetadata());
        state(control.getPlaybackState());
    }

    private void data(MediaMetadata m) {
        CharSequence t = null, a = null;
        Bitmap b = null;
        length = 0;
        if (m != null) {
            t = first(m, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE);
            a = first(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            length = Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION));
            b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        if (note != null) {
            if (TextUtils.isEmpty(t)) t = note.title;
            if (TextUtils.isEmpty(a)) a = note.text;
            if (b == null && note.large instanceof BitmapDrawable) b = ((BitmapDrawable) note.large).getBitmap();
        }
        title = t == null ? "" : t;
        artist = a == null ? "" : a;
        if (b != cover) {
            cover = b;
            tint = b == null ? Look.PANEL : average(b);
            film = tint == Look.PANEL ? 0 : Glass.film(tint);
            if (glass) setGlass(true);
            art.setShader(b == null ? null : new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        }
        setContentDescription(title + ", " + artist);
        invalidate();
    }

    private static CharSequence first(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence s = m.getText(k);
            if (!TextUtils.isEmpty(s)) return s;
        }
        return null;
    }

    /** Lies on glass, which takes the colour of the cover: see film(). */
    void setGlass(boolean on) {
        glass = on;
        name.setColor(on ? Glass.writing(film) : Look.NOTE_TEXT);
        big.setColor(on ? Look.GLASS_TITLE : Look.NOTE_TITLE);
        small.setColor(name.getColor());
        Look.tint(arrow, name.getColor());
        if (note != null && note.icon != null && note.color == 0) Look.tint(note.icon, name.getColor());
        invalidate();
    }

    /** The colour of the cover for the glass below, 0 for none. */
    int film() { return film; }

    /** The cover's mean colour, dark enough to write on. */
    private static int average(Bitmap b) {
        try {
            Bitmap s = Bitmap.createScaledBitmap(b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b, 6, 6, true);
            int[] p = new int[36];
            s.getPixels(p, 0, 6, 0, 0, 6, 6);
            float[] sum = new float[3];
            for (int c : p) {
                sum[0] += c >> 16 & 255;
                sum[1] += c >> 8 & 255;
                sum[2] += c & 255;
            }
            int c = 0xFF000000 | Math.round(sum[0] / 36) << 16 | Math.round(sum[1] / 36) << 8 | Math.round(sum[2] / 36);
            return Look.mix(c, Look.PANEL, .62f);
        } catch (RuntimeException | OutOfMemoryError e) {
            return Look.PANEL;
        }
    }

    private void state(PlaybackState s) {
        long can = s == null ? 0 : s.getActions();
        int st = s == null ? PlaybackState.STATE_NONE : s.getState();
        playing = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING || st == PlaybackState.STATE_CONNECTING;
        at = s == null ? 0 : Math.max(0, s.getPosition());
        atTime = s == null || s.getLastPositionUpdateTime() == 0 ? SystemClock.elapsedRealtime() : s.getLastPositionUpdateTime();
        rate = st == PlaybackState.STATE_PLAYING ? s.getPlaybackSpeed() : 0;
        canSeek = (can & PlaybackState.ACTION_SEEK_TO) != 0;
        toggle.set(playing ? pause : play);
        previous.setEnabled((can & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0);
        next.setEnabled((can & PlaybackState.ACTION_SKIP_TO_NEXT) != 0);
        invalidate();
    }

    void tick() { if (open && playing && !seeking) invalidate(); }

    private float position() {
        if (seeking) return seekTo;
        return length <= 0 ? 0 : U.clamp01((at + (SystemClock.elapsedRealtime() - atTime) * rate) / length);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        control.registerCallback(changes);
        if (note != null) {
            data(control.getMetadata());
            state(control.getPlaybackState());
        }
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        control.unregisterCallback(changes);
    }

    // ---- places

    @Override protected void onMeasure(int w, int h) {
        int s = MeasureSpec.makeMeasureSpec(U.idp(46), MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(s, s);
        setMeasuredDimension(MeasureSpec.getSize(w), U.idp(HEIGHT + (open ? SEEK : 0)));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int s = U.idp(46), y = Math.round(U.dp(47) + U.f(COVER) / 2 - s / 2f), x = r - l - U.idp(6);
        for (Knob k : new Knob[] {next, toggle, previous}) {
            k.layout(x - s, y, x, y + s);
            x -= s;
        }
    }

    // ---- drawing

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), pad = U.dp(NoteCard.PAD), cy = U.dp(NoteCard.HEAD_Y), top = U.dp(47), size = U.f(COVER);
        back.setColor(tint);
        if (!glass) c.drawRect(0, 0, w, getHeight(), back);
        if (note != null && note.icon != null) {
            int s = U.idp(NoteCard.ICON), y = Math.round(cy - s / 2f);
            note.icon.setBounds(Math.round(pad), y, Math.round(pad) + s, y + s);
            note.icon.draw(c);
        }
        CharSequence app = TextUtils.ellipsize(note == null ? "" : note.app, name, w - U.dp(NoteCard.NAME_X + 48), TextUtils.TruncateAt.END);
        c.drawText(app, 0, app.length(), U.dp(NoteCard.NAME_X), cy - (name.ascent() + name.descent()) / 2, name);
        float a = U.dp(NoteCard.ARROW), ax = w - U.dp(NoteCard.ARROW_END) - a;
        if (length > 0) {
            arrow.setBounds(Math.round(ax), Math.round(cy - a / 2), Math.round(ax + a), Math.round(cy + a / 2));
            c.save();
            if (open) c.scale(1, -1, ax + a / 2, cy);
            arrow.draw(c);
            c.restore();
        }
        float tx = pad;
        if (cover != null && !cover.isRecycled()) {
            float k = size / Math.min(cover.getWidth(), cover.getHeight());
            Matrix m = new Matrix();
            m.setScale(k, k);
            m.postTranslate(pad + (size - cover.getWidth() * k) / 2, top + (size - cover.getHeight() * k) / 2);
            art.getShader().setLocalMatrix(m);
            c.drawRoundRect(pad, top, pad + size, top + size, U.dp(6), U.dp(6), art);
            tx += size + U.dp(14);
        }
        float room = previous.getLeft() - tx;
        CharSequence t = TextUtils.ellipsize(title, big, room, TextUtils.TruncateAt.END), s = TextUtils.ellipsize(artist, small, room, TextUtils.TruncateAt.END);
        float mid = top + size / 2;
        c.drawText(t, 0, t.length(), tx, mid - U.dp(5), big);
        c.drawText(s, 0, s.length(), tx, mid + U.dp(15), small);
        if (open) {
            float y = U.dp(HEIGHT + 8), h = U.dp(1.7f), p = position();
            bar.setColor(glass ? Look.GLASS_TRACK : Look.TRACK);
            c.drawRoundRect(pad, y - h, w - pad, y + h, h, h, bar);
            bar.setColor(Look.YELLOW);
            c.drawRoundRect(pad, y - h, U.lerp(pad, w - pad, p), y + h, h, h, bar);
            if (canSeek) c.drawCircle(U.lerp(pad, w - pad, p), y, U.dp(6), bar);
            name.setTextAlign(Paint.Align.LEFT);
            c.drawText(clock((long) (p * length)), pad, y + U.dp(20), name);
            name.setTextAlign(Paint.Align.RIGHT);
            c.drawText(clock(length), w - pad, y + U.dp(20), name);
            name.setTextAlign(Paint.Align.LEFT);
        }
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    // ---- touch

    /** A finger came down on the track. Sideways it moves the knob, up or down it scrolls the list. */
    boolean onTrack() { return onTrack; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            onTrack = open && canSeek && length > 0 && Math.abs(downY - U.dp(HEIGHT + 8)) < U.dp(18);
        }
        if (!onTrack) return super.onTouchEvent(e);
        if (!seeking && (a == MotionEvent.ACTION_UP || Math.abs(e.getX() - downX) > slop)) {
            seeking = true;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        seekTo = U.part(e.getX(), U.dp(NoteCard.PAD), getWidth() - U.dp(NoteCard.PAD));
        if (a == MotionEvent.ACTION_UP) {
            long to = (long) (seekTo * length);
            control.getTransportControls().seekTo(to);
            at = to;
            atTime = SystemClock.elapsedRealtime();
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) onTrack = seeking = false;
        invalidate();
        return true;
    }

    void fold() {
        if (!open) return;
        open = false;
        requestLayout();
        invalidate();
    }

    @Override public boolean performClick() {
        super.performClick();
        if (length > 0 && downY < U.dp(NoteCard.HEAD_Y * 2) && downX > getWidth() - U.dp(NoteCard.PAD + NoteCard.ARROW + 24)) {
            open = !open;
            ((NoteList) getParent()).glide();
            requestLayout();
            invalidate();
        } else if (note != null) {
            host.open(note, this);
        }
        return true;
    }

    /** A round media button. */
    private static final class Knob extends View {
        private Drawable d;
        private final float size;
        private final Paint press = Look.fill(Look.PRESS);

        Knob(Context c, Drawable d, float size, int name) {
            super(c);
            this.d = d;
            this.size = size;
            setContentDescription(c.getString(name));
            setClickable(true);
            setFocusable(true);
        }

        void set(Drawable n) {
            if (d == n) return;
            d = n;
            invalidate();
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, h = U.dp(size / 2) * (isPressed() ? .9f : 1);
            if (isPressed()) c.drawCircle(cx, cy, cx, press);
            d.setAlpha(isEnabled() ? 255 : 80);
            d.setBounds(Math.round(cx - h), Math.round(cy - h), Math.round(cx + h), Math.round(cy + h));
            d.draw(c);
        }
    }
}
