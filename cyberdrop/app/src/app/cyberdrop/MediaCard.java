package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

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
    private int mean, tint, film, white, groove;       // mean: of the cover, 0 for none; tint: that on a card, film: on glass; white: the writing, black on a light one
    private Skin skin = Looks.now();
    private final Look.Ink ink = new Look.Ink();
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
        arrow = Look.icon(c, R.drawable.k_expand, 0);
        play = Look.icon(c, R.drawable.k_media_play, 0xFFFFFFFF);
        pause = Look.icon(c, R.drawable.k_media_pause, 0xFFFFFFFF);
        name.setTypeface(Look.regular(c));
        name.setTextSize(U.dp(12));
        big.setTypeface(Look.medium(c));
        big.setTextSize(U.dp(14));
        small.setTypeface(Look.regular(c));
        small.setTextSize(U.dp(13));
        addView(previous = new Knob(c, Look.icon(c, R.drawable.k_media_previous, 0xFFFFFFFF), 24, R.string.previous));
        addView(toggle = new Knob(c, play, 32, R.string.play_pause));
        addView(next = new Knob(c, Look.icon(c, R.drawable.k_media_next, 0xFFFFFFFF), 24, R.string.next));
        previous.setOnClickListener(v -> {
            clicked(v);
            control.getTransportControls().skipToPrevious();
        });
        next.setOnClickListener(v -> {
            clicked(v);
            control.getTransportControls().skipToNext();
        });
        toggle.setOnClickListener(v -> {
            clicked(v);
            if (playing) control.getTransportControls().pause();
            else control.getTransportControls().play();
        });
        setClickable(true);
        setFocusable(true);
        colours();
    }

    void bind(Note n) {
        note = n;
        if (n.icon != null) {
            n.icon = n.icon.mutate();
            icon();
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
        if (t == null) t = "";
        if (a == null) a = "";
        boolean other = !TextUtils.equals(t, title) || !TextUtils.equals(a, artist), soft = known && lively();
        if (soft && (other || (b == null) != (cover == null))) leaveWords();
        title = t;
        artist = a;
        if (b != cover) {
            int now = b == null ? 0 : average(b);
            soft &= other || now != mean;               // the phone hands over a new copy of the same picture every time
            if (soft) leaveCover();
            cover = b;
            mean = now;
            colours();
            art.setShader(b == null ? null : new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            if (soft) begin(covering);
        }
        known = true;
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

    /** on: lies on glass, which takes the colour of the cover: see film(). */
    void skin(Skin s, boolean on) {
        skin = s;
        glass = on;
        colours();
    }

    /** The cover's colour on this look's cards, and what can be read on it. */
    private void colours() {
        tint = mean == 0 ? skin.body : Look.mix(mean, skin.body, .62f);
        film = tint == skin.body ? 0 : Glass.film(skin, tint);
        white = glass || film == 0 ? skin.plain : NoteCard.Contrast.luminance(tint) < .4f ? 0xFFFFFFFF : 0xFF000000;
        int rgb = white & 0xFFFFFF;
        name.setColor(glass && film != 0 ? Glass.writing(skin, film) : skin.soft & 0xFF000000 | rgb);
        big.setColor(skin.title & 0xFF000000 | rgb);
        small.setColor(name.getColor());
        groove = skin.groove & 0xFF000000 | rgb;
        Look.tint(arrow, name.getColor());
        if (film == 0) ink.on(skin, glass, Skin.CARD);
        else ink.on(skin, glass, Skin.MUSIC, glass ? film : tint);
        for (int i = 0; i < 3; i++) (i == 0 ? previous : i == 1 ? toggle : next).skin(white, skin.press & 0xFF000000 | rgb);
        Look.tint(play, white);
        Look.tint(pause, white);
        icon();
        if (glow == null || glowOf != Look.alpha(white, .15f * skin.share(Skin.PRESS))) {
            glowOf = Look.alpha(white, .15f * skin.share(Skin.PRESS));
            glow = new RadialGradient(0, 0, 1, new int[] {glowOf, glowOf, glowOf & 0xFFFFFF}, new float[] {0, .2f, 1}, Shader.TileMode.CLAMP);
            light.setShader(glow);
        }
        invalidate();
    }

    private void icon() {
        if (note == null || note.icon == null) return;
        int under = glass ? skin.card(skin.plain == 0xFF000000 ? 0 : 1) : film == 0 || white == 0xFFFFFFFF ? skin.body : tint;
        Look.tint(note.icon, note.color == 0 ? name.getColor() : NoteCard.Contrast.readable(note.color, under, 3f, white));
    }

    /** x, y: where this row lies on the screen. */
    void behind(Glass g, float x, float y, float h) { if (ink.behind(g, x, y, x + getWidth(), y + h)) invalidate(); }

    /** The colour of the cover for the glass below, 0 for none. */
    int film() { return blend >= 1 || filmOld == 0 ? film : film == 0 ? filmOld : Look.mix(filmOld, film, blend) | 0xFF000000; }
    /** As far as that is there: a cover comes and goes softly. */
    float filmed() { return blend >= 1 || filmOld != 0 && film != 0 ? 1 : filmOld == 0 ? blend : 1 - blend; }

    /** The cover's mean colour. */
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
            return 0xFF000000 | Math.round(sum[0] / 36) << 16 | Math.round(sum[1] / 36) << 8 | Math.round(sum[2] / 36);
        } catch (RuntimeException | OutOfMemoryError e) {
            return 0;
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
        toggle.set(playing ? pause : play, stated && lively());
        stated = true;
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
        known = stated = false;                     // whatever plays by the time the panel is there again is not a change to be shown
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

    // ---- what comes and goes softly. The numbers are those of the 8T's own player

    private static final int HUE = 370, PICTURE = 333, GONE = 90, HERE = 140, SWAP = 150, FOLD = 360;
    private static final int LIGHT = 800, BRIGHT = 133, DIES = 200;
    private static final float HELD = 30.5f, FAR = 135;          // of the light, dp
    private static final Interpolator OUT = new PathInterpolator(0, 0, .2f, 1), GOES = new PathInterpolator(0, 0, .8f, 1), COMES = new PathInterpolator(.4f, 0, 1, 1);

    /** The word for everything under a finger is in the look, and the phone or the owner may want it calm. To be asked when something begins. */
    private boolean lively() { return skin.get(Skin.PRESS) > 0 && !Feel.calm(getContext()); }
    /** What a millisecond of these numbers lasts, asked when something begins. */
    private float unit = 1;
    private float time(int ms) { return Math.max(1, unit * ms); }

    private void begin(Play p) {
        unit = Play.time(getContext(), skin, 1000) / 1000;
        p.go();
    }

    /** There was a title before this one; it was known before whether it plays. */
    private boolean known, stated;

    // another cover: it comes up over the last one, and the colour goes along
    private Bitmap coverOld;
    private Paint artOld = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private int tintOld, filmOld;
    private float blend = 1, fresh = 1;
    private final Play covering = new Play(this::cover);

    private void leaveCover() {
        tintOld = blend >= 1 ? tint : Look.mix(tintOld, tint, blend);
        filmOld = film();
        coverOld = cover;
        artOld.setShader(art.getShader());
    }

    private boolean cover(float ms) {
        blend = U.smooth(U.clamp01(ms / time(HUE)));
        fresh = U.smooth(U.clamp01(ms / time(PICTURE)));
        boolean on = ms < time(HUE);
        if (!on) {
            coverOld = null;
            artOld.setShader(null);
            blend = fresh = 1;
        }
        shows();
        return on;
    }

    /** The glass below has this card's colour. */
    private void shows() {
        invalidate();
        if (getParent() instanceof NoteList) ((NoteList) getParent()).shows();
    }

    // other words: the old ones go before the new ones come
    private CharSequence titleOld = "", artistOld = "";
    private boolean besideOld;
    private float wordsOld, words = 1, wordsFrom, titleFrom, artistFrom;          // From: how much of it was there when something else came
    private final Play saying = new Play(this::say);

    private void leaveWords() {
        float t = shows(title, titleOld, titleFrom), a = shows(artist, artistOld, artistFrom);
        if (wordsOld <= 0) {
            titleOld = title;
            artistOld = artist;
            besideOld = cover != null;
        }
        titleFrom = t;
        artistFrom = a;
        wordsFrom = wordsOld = Math.max(t, a);
        words = 0;
        begin(saying);
    }

    /** How much of a line is there. What reads the same in both stays, at the same place; and the next song can come while this one still does. */
    private float shows(CharSequence line, CharSequence old, float from) {
        if (besideOld == (cover != null) && TextUtils.equals(line, old)) return U.lerp(from, 1, words);
        return wordsOld > 0 ? from * wordsOld / wordsFrom : words;
    }

    private boolean say(float ms) {
        float t = ms / time(1000) * 1000, out = GONE * wordsFrom;
        wordsOld = out <= 0 ? 0 : wordsFrom * (1 - GOES.getInterpolation(U.clamp01(t / out)));
        words = COMES.getInterpolation(U.clamp01((t - out) / HERE));
        invalidate();
        return t < out + HERE;
    }

    // opened: the arrow turns, the track comes
    private float opened, openedFrom;
    private final Play unfolding = new Play(ms -> {
        float f = U.clamp01(ms / time(FOLD));
        opened = U.lerp(openedFrom, open ? 1 : 0, Look.STANDARD.getInterpolation(f));
        invalidate();
        return f < 1;
    });

    // the light under a finger: small as long as that is down, then it runs out over the card
    private RadialGradient glow;
    private int glowOf;
    private final Paint light = new Paint();
    private final Matrix place = new Matrix();
    private float lightX, lightY, lightSize, lightThere, lightFrom;
    private boolean lightHeld, lightRuns;
    private final Play lighting = new Play(ms -> {
        if (lightHeld) {
            float f = U.clamp01(ms / time(75));
            lightThere = Math.max(lightFrom, f);
            lightSize = HELD;
            invalidate();
            return f < 1;
        }
        float t = ms / time(1000) * 1000;
        lightSize = lightRuns ? U.lerp(HELD, FAR, OUT.getInterpolation(U.clamp01(t / LIGHT))) : lightSize;
        lightThere = lightRuns ? 1 - U.part(t, BRIGHT, LIGHT) : lightFrom * (1 - U.clamp01(t / DIES));
        invalidate();
        return t < (lightRuns ? LIGHT : DIES);
    });

    /** A finger is on the card or one of its buttons, at this place of the card, or no longer. */
    private void light(boolean on, float x, float y) {
        if (on == lightHeld || on && !lively()) return;
        if (!on && lightRuns) {
            lightHeld = false;
            return;
        }
        lightFrom = on ? 0 : lightThere;
        lightHeld = on;
        lightRuns = false;
        if (on) {
            lightX = x;
            lightY = y;
        }
        begin(lighting);
    }

    /** It was a tap: the light runs. */
    private void run() {
        if (!lively()) return;
        lightHeld = false;
        lightRuns = true;
        begin(lighting);
    }

    private void clicked(View v) {
        Feel.tick(v, HapticFeedbackConstants.VIRTUAL_KEY, Feel.MORE);
        run();
    }

    private boolean wasPressed;

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (lighting == null || isPressed() == wasPressed) return;          // null: asked by the class above before this one is made
        wasPressed = isPressed();
        light(wasPressed, downX, downY);
    }

    // the knob on the track grows a little under the finger
    private float gripped, grippedFrom;
    private final Play gripping = new Play(ms -> {
        float f = U.clamp01(ms / time(onTrack ? 75 : 150));
        gripped = U.lerp(grippedFrom, onTrack ? 1 : 0, f);
        invalidate();
        return f < 1;
    });

    private void grip() {
        grippedFrom = gripped;
        if (lively() || gripped > 0) begin(gripping);
    }

    // ---- drawing

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), pad = U.dp(NoteCard.PAD), cy = U.dp(NoteCard.HEAD_Y), top = U.dp(47), size = U.f(COVER);
        back.setColor(blend < 1 ? Look.mix(tintOld, tint, blend) : tint);
        if (!glass) c.drawRect(0, 0, w, Math.max(getHeight(), U.idp(HEIGHT + (opened > 0 ? SEEK : 0))), back);
        if (lightThere > 0) {
            float r = U.dp(lightSize);
            place.setScale(r, r);
            place.postTranslate(lightX, lightY);
            glow.setLocalMatrix(place);
            light.setAlpha(Math.round(255 * lightThere));
            c.drawRect(0, 0, w, getHeight(), light);
        }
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
            if (opened > 0 && opened < 1) c.rotate(180 * opened, ax + a / 2, cy);
            else if (opened >= 1) c.scale(1, -1, ax + a / 2, cy);
            arrow.draw(c);
            c.restore();
        }
        if (coverOld != null) picture(c, coverOld, artOld, pad, top, size, cover == null ? 1 - fresh : 1);
        picture(c, cover, art, pad, top, size, coverOld == null && blend >= 1 ? 1 : fresh);
        float beside = size + U.dp(14);
        float titled = shows(title, titleOld, titleFrom), named = shows(artist, artistOld, artistFrom);
        if (wordsOld > 0) say(c, titleOld, artistOld, besideOld ? pad + beside : pad, top + size / 2, titled, named);
        else say(c, title, artist, cover != null && !cover.isRecycled() ? pad + beside : pad, top + size / 2, titled, named);
        if (opened > 0) {
            float there = opened >= 1 ? 1 : open ? U.smooth(U.part(opened, .15f, .75f)) : 1 - U.smooth(U.part(1 - opened, 0, .5f));
            int layer = there < 1 ? c.saveLayerAlpha(0, U.dp(HEIGHT), w, U.dp(HEIGHT + SEEK), Math.round(255 * there)) : c.save();
            float y = U.dp(HEIGHT + 8), h = U.dp(1.7f), p = position();
            bar.setColor(skin.groove(ink.lit) & 0xFF000000 | groove & 0xFFFFFF);
            c.drawRoundRect(pad, y - h, w - pad, y + h, h, h, bar);
            bar.setColor(ink.lit);
            c.drawRoundRect(pad, y - h, U.lerp(pad, w - pad, p), y + h, h, h, bar);
            if (canSeek) Look.knob(c, U.lerp(pad, w - pad, p), y, U.dp(6) * (1 + .2f * gripped * skin.share(Skin.PRESS)), skin, bar);
            name.setTextAlign(Paint.Align.LEFT);
            c.drawText(passed = clock(passed, passedAt, passedAt = (long) (p * length) / 1000), pad, y + U.dp(20), name);
            name.setTextAlign(Paint.Align.RIGHT);
            c.drawText(whole = clock(whole, wholeAt, wholeAt = length / 1000), w - pad, y + U.dp(20), name);
            name.setTextAlign(Paint.Align.LEFT);
            c.restoreToCount(layer);
        }
    }

    private void picture(Canvas c, Bitmap b, Paint p, float x, float y, float size, float a) {
        if (b == null || b.isRecycled() || a <= 0) return;
        float k = size / Math.min(b.getWidth(), b.getHeight());
        place.setScale(k, k);
        place.postTranslate(x + (size - b.getWidth() * k) / 2, y + (size - b.getHeight() * k) / 2);
        p.getShader().setLocalMatrix(place);
        p.setAlpha(Math.round(255 * a));
        c.drawRoundRect(x, y, x + size, y + size, U.dp(6), U.dp(6), p);
    }

    private CharSequence titleOf, artistOf, titleCut, artistCut;
    private float roomFor;

    private void say(Canvas c, CharSequence title, CharSequence artist, float x, float mid, float titled, float named) {
        float room = previous.getLeft() - x;
        int one = big.getColor(), two = small.getColor();
        big.setColor(Look.alpha(one, titled));
        small.setColor(Look.alpha(two, named));
        if (title != titleOf || artist != artistOf || room != roomFor) {         // a long title is cut only once, not in every frame
            titleCut = TextUtils.ellipsize(titleOf = title, big, roomFor = room, TextUtils.TruncateAt.END);
            artistCut = TextUtils.ellipsize(artistOf = artist, small, room, TextUtils.TruncateAt.END);
        }
        c.drawText(titleCut, 0, titleCut.length(), x, mid - U.dp(5), big);
        c.drawText(artistCut, 0, artistCut.length(), x, mid + U.dp(15), small);
        big.setColor(one);
        small.setColor(two);
    }

    private String passed, whole;
    private long passedAt, wholeAt;

    /** A time in seconds: said, when that is still the time it says. The player draws itself in every frame while it opens and while the knob is held. */
    private static String clock(String said, long was, long s) {
        if (said != null && was == s) return said;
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
            if (onTrack) grip();
        }
        if (!onTrack) return super.onTouchEvent(e);
        if (!seeking && (a == MotionEvent.ACTION_UP || Math.abs(e.getX() - downX) > slop)) {
            seeking = true;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        int before = Math.round(10 * position());
        seekTo = U.part(e.getX(), U.dp(NoteCard.PAD), getWidth() - U.dp(NoteCard.PAD));
        if (seeking && a == MotionEvent.ACTION_MOVE && Math.round(10 * seekTo) != before) Feel.tick(this, HapticFeedbackConstants.SEGMENT_FREQUENT_TICK, Feel.MORE);
        if (a == MotionEvent.ACTION_UP) {
            long to = (long) (seekTo * length);
            control.getTransportControls().seekTo(to);
            at = to;
            atTime = SystemClock.elapsedRealtime();
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            onTrack = seeking = false;
            grip();
        }
        invalidate();
        return true;
    }

    void fold() {
        if (!open) return;
        open = false;
        unfolding.stop();
        opened = 0;
        requestLayout();
        invalidate();
    }

    @Override public boolean performClick() {
        super.performClick();
        if (length > 0 && downY < U.dp(NoteCard.HEAD_Y * 2) && downX > getWidth() - U.dp(NoteCard.PAD + NoteCard.ARROW + 24)) {
            open = !open;
            if (open) Feel.tick(this, HapticFeedbackConstants.VIRTUAL_KEY, Feel.MORE);
            openedFrom = opened;
            if (skin.flows && !Feel.calm(getContext())) {
                begin(unfolding);
            } else {
                unfolding.stop();
                opened = open ? 1 : 0;
            }
            ((NoteList) getParent()).glide();
            requestLayout();
            invalidate();
        } else if (note != null) {
            run();
            host.open(note, this);
        }
        return true;
    }

    /** A round media button. */
    private final class Knob extends View {
        private Drawable d, old;
        private final float size;
        private final Paint press = Look.fill(0);

        void skin(int color, int press) {
            Look.tint(d, color);
            this.press.setColor(press);
            invalidate();
        }

        Knob(Context c, Drawable d, float size, int name) {
            super(c);
            this.d = d;
            this.size = size;
            setContentDescription(c.getString(name));
            setClickable(true);
            setFocusable(true);
        }

        /** How far the last picture has turned into this one; how much of a finger is on it. */
        private float turned = 1, down, downFrom;
        private boolean was;
        private final Play turning = new Play(ms -> {
            turned = U.clamp01(ms / time(SWAP));
            if (turned >= 1) old = null;
            invalidate();
            return turned < 1;
        });
        private final Play pressing = new Play(ms -> {
            float f = U.clamp01(ms / time(isPressed() ? 50 : 250));
            down = U.lerp(downFrom, isPressed() ? 1 : 0, f);
            invalidate();
            return f < 1;
        });

        void set(Drawable n, boolean soft) {
            if (d == n) return;
            old = soft ? d : null;
            d = n;
            if (soft) {
                begin(turning);
            } else {
                turning.stop();
                turned = 1;
            }
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = getLeft() + e.getX();
                downY = getTop() + e.getY();
            }
            return super.onTouchEvent(e);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
            if (pressing == null || isPressed() == was) return;
            was = isPressed();
            light(was, downX, downY);
            downFrom = down;
            if (lively()) {
                begin(pressing);
            } else {
                pressing.stop();
                down = was ? 1 : 0;
            }
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, h = U.dp(size / 2) * (1 - .1f * down);
            if (down > 0) {
                int full = press.getColor();
                press.setColor(Look.alpha(full, down));
                c.drawCircle(cx, cy, cx, press);
                press.setColor(full);
            }
            float t = U.smooth(turned);
            if (old != null) show(c, old, cx, cy, h, 1 - U.part(t, 0, .6f), 90 * t);
            show(c, d, cx, cy, h, U.part(t, .4f, 1), 90 * (t - 1));
        }

        private void show(Canvas c, Drawable d, float cx, float cy, float h, float a, float turn) {
            d.setAlpha(Math.round((isEnabled() ? 255 : 80) * a));
            d.setBounds(Math.round(cx - h), Math.round(cy - h), Math.round(cx + h), Math.round(cy + h));
            if (turn != 0) {
                c.save();
                c.rotate(turn, cx, cy);
            }
            d.draw(c);
            if (turn != 0) c.restore();
        }
    }
}
