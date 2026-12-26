package app.cyberdrop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;

/**
 * The preview: the panel's own classes, laid out as large as the real screen and only shown smaller. What they draw here is what they draw there.
 * Its switches move nothing but the samples: every call of the panel ends in this class. The glass is made from the picture behind it, because the
 * phone's live blur softens only what lies below a window, and below this page lies nothing.
 */
final class Sample extends ViewGroup implements PanelView.Host, Looks.Shows {
    /** The softened copies, drawn off the screen. Tests have no graphics chip and put their own here. */
    static Shot.Render render = Shot::render;

    private final int w, h;                         // the whole screen, never the size of this view: all lengths hang on it
    private float scale;
    private final Context themed;                   // as in the service
    private final View behind;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor work;
    private final MediaSession music;               // silent and never active, so the phone and other apps do not list it
    private final Runnable changed;
    private List<Tile> tiles;
    private List<Note> notes;
    private PanelView panel;
    private Shot.Pics pics;
    private int turn, size;
    private float level = .47f, downY;
    private boolean auto = true, pulling;
    private VelocityTracker speed;

    /** work: one thread, for pictures. changed: the panel was opened or closed. */
    Sample(Context c, Rect screen, float scale, Executor work, Runnable changed) {
        super(c);
        w = Math.min(screen.width(), screen.height());
        h = Math.max(screen.width(), screen.height());
        this.scale = scale;
        this.work = work;
        this.changed = changed;
        themed = new ContextThemeWrapper(c, android.R.style.Theme_DeviceDefault_NoActionBar);
        addView(behind = new View(c));
        behind.setBackgroundColor(0xFF101216);
        music = new MediaSession(c, "sample");
        music.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, c.getString(R.string.sample_song)).putString(MediaMetadata.METADATA_KEY_ARTIST, c.getString(R.string.sample_artist))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 222000).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, Backdrop.cover(320)).build());
        music.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(true); }
            @Override public void onPause() { play(false); }
        });
        play(false);
        tiles = tiles();
        notes = notes();
        float r = Ui.dp(c, 12);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        setClipToOutline(true);
        setForeground(Ui.box(c, 0, 0x30FFFFFF));
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);             // the panel asks for the focus, but the fields of the page must keep it
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        build();
    }

    // ---- what is in it

    /** The owner's own tiles in their order. They are not the panel's own ones, and how they stand is made up, so that on, off and not available can all be seen. */
    private List<Tile> tiles() {
        List<Tile> l = Tiles.chosen(getContext(), Tiles.all(null));
        for (int i = 0; i < l.size(); i++) l.get(i).state = i == Math.min(5, l.size() - 1) ? Tile.NONE : i < 3 || i % 5 == 4 ? Tile.ON : Tile.OFF;
        return l;
    }

    /** Made up: real messages have no business on a settings page. */
    private List<Note> notes() {
        Context c = getContext();
        long now = System.currentTimeMillis();
        List<Note> l = new ArrayList<>();
        Note song = note("song", Note.MEDIA, R.string.sample_player, R.string.sample_song, R.string.sample_artist, R.drawable.k_media_play, 0);
        song.media = music.getSessionToken();
        song.clearable = false;
        l.add(song);
        Note chat = note("chat", Note.PEOPLE, R.string.sample_chat, R.string.sample_friend, R.string.sample_chat_3, R.drawable.k_ring, 0xFF2F8CFF);
        for (int t : new int[] {R.string.sample_chat_1, R.string.sample_chat_2, R.string.sample_chat_3}) {
            Note.Message m = new Note.Message();
            m.who = chat.title;
            m.text = c.getString(t);
            chat.messages.add(m);
        }
        chat.conversation = chat.largeRound = true;
        chat.large = new BitmapDrawable(getResources(), portrait());
        chat.actions.add(action(R.string.reply));
        chat.actions.add(action(R.string.sample_read));
        l.add(time(chat, now - 4 * 60000));
        Note load = note("load", Note.ALERTING, R.string.sample_loads, R.string.sample_file, R.string.sample_left, R.drawable.k_data_saver, 0);
        load.progress = 64;
        load.progressMax = 100;
        load.clearable = false;
        load.actions.add(action(R.string.undo_no));
        l.add(load);
        Note date = note("date", Note.ALERTING, R.string.sample_calendar, R.string.sample_dinner, R.string.sample_dinner_more, R.drawable.k_st_alarm, 0xFFFF7A45);
        date.big = date.text;
        l.add(time(date, now - 25 * 60000));
        l.add(time(note("rain", Note.SILENT, R.string.sample_weather, R.string.sample_cloudy, R.string.sample_rain, R.drawable.k_night_light, 0), now - 3 * 3600000));
        return l;
    }

    private Note note(String key, int section, int app, int title, int text, int icon, int colour) {
        Context c = getContext();
        Note n = new Note();
        n.key = "sample." + key;
        n.pkg = "sample";
        n.section = section;
        n.app = c.getString(app);
        n.title = c.getString(title);
        n.text = c.getString(text);
        n.icon = c.getDrawable(icon);
        n.color = colour;
        return n;
    }

    private static Note time(Note n, long at) {
        n.when = at;
        n.showWhen = true;
        return n;
    }

    private Note.Action action(int title) {
        Note.Action a = new Note.Action();
        a.title = getContext().getString(title);
        return a;
    }

    private static Bitmap portrait() {
        Bitmap b = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.drawColor(0xFF7E57C2);
        Paint p = Look.fill(0xFFE9DDFF);
        k.drawCircle(80, 62, 27, p);
        k.drawCircle(80, 150, 54, p);
        return b;
    }

    private void play(boolean on) {
        music.setPlaybackState(new PlaybackState.Builder().setState(on ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, 81000, on ? 1 : 0).setActions(PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE).build());
    }

    private StatusInfo status() {
        StatusInfo i = new StatusInfo();
        Signals.time(getContext(), i);
        i.carrier = getContext().getString(R.string.sample_carrier);
        i.battery = 87;
        i.icons = new int[] {R.drawable.k_st_vibrate, R.drawable.k_wifi_4, R.drawable.k_signal_4};
        return i;
    }

    // ---- the panel

    /** Anew when the size is another one: every text size and every place hangs on it from the start. U.k has to be right already. */
    private void build() {
        boolean open = panel == null || panel.isOpen(), whole = panel != null && panel.isWhole();
        stop();
        if (panel != null) {
            panel.still();
            removeView(panel);
        }
        size = Looks.chosen().get(Skin.SIZE);
        addView(panel = new PanelView(themed, this));
        for (int i = 0; i < panel.getChildCount(); i++)                 // nothing real in it: a recording of this page must not go black
            if (panel.getChildAt(i) instanceof NoteList && android.os.Build.VERSION.SDK_INT >= 35) panel.getChildAt(i).setContentSensitivity(CONTENT_SENSITIVITY_NOT_SENSITIVE);
        panel.setInsets(Math.round(h * .0301f), 0, h * .0301f * .63f);  // a bar and a camera hole like this phone's
        glass();
        panel.setTiles(tiles);
        panel.setStatus(status());
        panel.setBrightness(level);
        panel.setNotes(notes);
        if (open) panel.showNow(whole);
        place();
    }

    /** As the service does it with the real one, only that the picture is always there. */
    void glass() {
        int route = route(getContext());
        Glass.wear(panel, route, false);
        Shot.Pics p = route == Glass.FLAT ? null : pics;
        if (panel.picture() != p) panel.setPicture(p);
    }

    /** How the phone would make the glass now. While the service does not run nobody knows whether it may take pictures; then it may. */
    static int route(Context c) { return Glass.route(c, DropService.running == null || DropService.running.pictures()); }

    /** What lies behind the panel; big is as large as the screen, or about. Where making it fails, failed runs on the main thread and everything stays as it is. */
    void behind(Callable<Bitmap> big, Runnable failed) {
        int mine = ++turn;
        work.execute(() -> {
            Bitmap b = null;
            try {
                b = big.call();
                Shot.Pics p = copies(b);
                Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * .62f)), Math.max(1, Math.round(h * .62f)), true);
                if (small != b) b.recycle();
                main.post(() -> {
                    if (mine != turn) return;                           // something else was chosen meanwhile
                    behind.setBackground(new BitmapDrawable(getResources(), small));
                    pics = p;
                    panel.setPicture(null);                             // or it would come up slowly over the one before, as over something that moves
                    glass();
                });
            } catch (Exception | LinkageError | OutOfMemoryError e) {
                Trail.add("preview: " + e);
                main.post(() -> { if (mine == turn) failed.run(); });
            }
        });
    }

    /** The same four soft copies as on the real screen. Without them the cards are nearly solid, and that is no reason to have no preview. */
    private static Shot.Pics copies(Bitmap b) {
        try {
            return Shot.copies(b, render);
        } catch (Exception | LinkageError e) {
            Trail.add("preview: no copies, " + e);
            return null;
        }
    }

    /** The page has another width. */
    void scale(float v) {
        if (v == scale) return;
        scale = v;
        place();
        requestLayout();
    }

    /** The page is back in front: what may have changed meanwhile. */
    void again(boolean fresh) {
        if (fresh) {
            tiles = tiles();
            panel.setTiles(tiles);
        }
        panel.setStatus(status());
        glass();
    }

    /** Lets go of everything. */
    void close() {
        turn++;
        stop();
        panel.still();
        main.removeCallbacksAndMessages(null);
        music.release();
    }

    // ---- the look

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Looks.add(this);
    }

    @Override protected void onDetachedFromWindow() {
        Looks.remove(this);
        super.onDetachedFromWindow();
    }

    /** While the finger is on the size only the scale changes. */
    @Override public void skin(Skin s) { place(); }

    @Override public void kept(Skin s) {
        if (s.get(Skin.SIZE) != size) {
            U.fit(w, h, s.get(Skin.SIZE));
            build();
        } else {
            glass();
        }
    }

    // ---- places

    @Override protected void onMeasure(int ws, int hs) {
        for (View v : new View[] {behind, panel}) v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        setMeasuredDimension(Math.round(w * scale), MeasureSpec.getSize(hs));           // the lower end of the screen is cut off
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (View v : new View[] {behind, panel}) v.layout(0, 0, w, h);
        place();
    }

    private void place() {
        float more = Looks.chosen().get(Skin.SIZE) / (float) size;
        for (View v : new View[] {behind, panel}) {
            float s = v == panel ? scale * more : scale;
            v.setPivotX(0);
            v.setPivotY(0);
            v.setScaleX(s);
            v.setScaleY(s);
            v.setTranslationX((w * scale - w * s) / 2);
        }
    }

    // ---- the finger. An open panel takes it by itself, Android works out its own pixels for it; a closed one can be pulled down from anywhere in here

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return pulling || panel.openness() <= 0 && !panel.isOpen(); }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && !shows) {
            stop();
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            downY = e.getY();
            if (speed != null) speed.recycle();
            speed = VelocityTracker.obtain();
            panel.pullBegin(false);
            pulling = true;
        }
        if (!pulling) return true;
        speed.addMovement(e);
        if (a == MotionEvent.ACTION_POINTER_DOWN) panel.pullBoth();
        if (a == MotionEvent.ACTION_MOVE) panel.pull((e.getY() - downY) / scale);
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            speed.computeCurrentVelocity(1000);
            panel.pullEnd(speed.getYVelocity() / scale);
            speed.recycle();
            speed = null;
            pulling = false;
        }
        return true;
    }

    // ---- shows what a slider is about

    boolean isOpen() { return panel.isOpen(); }

    /** After a change nobody could see on a closed panel. */
    void open() { if (!panel.isOpen() && !pulling) panel.show(false); }

    private boolean shows;
    private long since;
    private float atX, atY;
    private final Runnable begin = () -> panel.show(false), lift = () -> touch(MotionEvent.ACTION_CANCEL);

    /** Closed and opened again, as by the finger. */
    void again() {
        if (pulling) return;
        stop();
        panel.hide(false);
        main.postDelayed(begin, 180);
    }

    /** A finger comes down on a tile that is off, stays a moment and leaves without having switched it. */
    void press() {
        if (pulling || shows) return;
        if (panel.openness() < 1) panel.showNow(panel.isWhole());
        TileView v = off(panel);
        if (v == null) return;
        float[] at = {v.getWidth() / 2f, v.getHeight() / 3f};
        for (View x = v; x != panel; x = (View) x.getParent()) {
            Matrix m = x.getMatrix();
            m.mapPoints(at);
            at[0] += x.getLeft() - ((View) x.getParent()).getScrollX();
            at[1] += x.getTop() - ((View) x.getParent()).getScrollY();
        }
        atX = at[0];
        atY = at[1];
        shows = true;
        since = SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN);
        main.postDelayed(lift, 420);                    // less than a long press
    }

    /** The panel gives at its end, as far as the look says. */
    void stretch() {
        if (pulling || shows) return;
        if (panel.openness() < 1) panel.showNow(panel.isWhole());
        panel.stretch();
    }

    private TileView off(ViewGroup in) {
        for (int i = 0; i < in.getChildCount(); i++) {
            View v = in.getChildAt(i);
            TileView t = v instanceof TileView ? (TileView) v : v instanceof ViewGroup ? off((ViewGroup) v) : null;
            if (t != null && t.getVisibility() == VISIBLE && t.getAlpha() > .5f && t.tile.state == Tile.OFF) return t;
        }
        return null;
    }

    private void touch(int what) {
        MotionEvent e = MotionEvent.obtain(since, SystemClock.uptimeMillis(), what, atX, atY, 0);
        panel.dispatchTouchEvent(e);
        e.recycle();
        if (what != MotionEvent.ACTION_DOWN) shows = false;
    }

    /** Ends what is being shown: a real finger is here, or the panel goes. */
    private void stop() {
        main.removeCallbacks(begin);
        main.removeCallbacks(lift);
        if (shows) touch(MotionEvent.ACTION_CANCEL);
    }

    // ---- what the panel asks for: only the samples change

    @Override public void tile(Tile t) {
        if (t.state != Tile.NONE) t.state = t.state == Tile.ON ? Tile.OFF : Tile.ON;
        panel.showTiles(true);
    }

    @Override public float level() { return level; }
    @Override public boolean auto() { return auto; }
    @Override public void setLevel(float v, boolean last) { level = v; }
    @Override public void setAuto(boolean on) { auto = on; }
    @Override public MediaCard media(MediaSession.Token t) { return new MediaCard(themed, new MediaController(themed, t), this); }
    @Override public Context remoteContext() { return themed; }

    @Override public void dismiss(Note n) {
        notes = new ArrayList<>(notes);
        notes.removeIf(x -> x.key.equals(n.key));
        panel.setNotes(notes);
    }

    @Override public void clearAll(List<Note> all) {
        notes = new ArrayList<>(notes);
        notes.removeIf(Note::clears);
        panel.setNotes(notes);
    }

    /** What was swiped away is back the next time. */
    @Override public void closed() {
        notes = notes();
        if (panel != null) panel.setNotes(notes);
        changed.run();
    }

    @Override public void going(boolean open) { changed.run(); }
    @Override public void tileSettings(Tile t) {}
    @Override public void date() {}
    @Override public void carrier() {}
    @Override public void edit() {}
    @Override public void gear() {}
    @Override public void gearHeld() {}
    @Override public void dragging(boolean on) {}
    @Override public void clock() {}
    @Override public void battery() {}
    @Override public void open(Note n, View from) {}
    @Override public void act(Note n, Note.Action a, View from) {}
    @Override public void guts(Note n, int what) {}
    @Override public void manage() {}
    @Override public void volume(int way) {}
}
