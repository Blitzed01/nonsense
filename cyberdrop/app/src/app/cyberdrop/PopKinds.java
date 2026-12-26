package app.cyberdrop;

import android.content.Intent;
import android.provider.Settings;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * On the settings page: kinds of messages of the chosen apps that still pop up the phone's way, because Shizuku is not there, the phone does not let us, or it is a part of the phone;
 * and those that are to be switched on again. A tap opens the place in the phone's settings where the owner can do that himself. Below them the apps that keep the phone's own
 * pop-up whatever he does. Looks again while the page can be seen: he comes back from there.
 */
final class PopKinds extends LinearLayout {
    private static final int MOST = 5;

    private final ExtrasPage page;
    private String drawn = "";
    /** Whose settings he has opened from here. */
    private final Set<PopBook.Kind> opened = new HashSet<>();
    private final Runnable look = this::look;

    PopKinds(ExtrasPage page) {
        super(page);
        this.page = page;
        setOrientation(VERTICAL);
        fill();
    }

    @Override protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(v);
        removeCallbacks(look);
        if (v == VISIBLE) post(look);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(look);
    }

    private void look() {
        page.safely(this::fill);
        postDelayed(look, 1000);
    }

    private void fill() {
        boolean shell = PopChannels.way.open();
        List<PopBook.Kind> known = PopChannels.known(page), off = new ArrayList<>(), on = PopChannels.owed(page, known);
        for (PopBook.Kind k : known) if (k.state == PopBook.SEEN && (k.system || !shell) && off.size() < MOST) off.add(k);
        if (!off.isEmpty() || !on.isEmpty()) PopChannels.look(page);
        String keep = PopChannels.keep(page, known), now = names(off) + "\n\n" + names(on) + "\n\n" + keep;
        if (now.equals(drawn)) return;
        drawn = now;
        removeAllViews();
        rows(R.string.pop_hand, off);
        rows(R.string.pop_hand_on, on);
        if (!keep.isEmpty()) addView(Ui.text(page, page.getString(R.string.pop_keep, keep), 13, Look.TEXT2, false), Ui.wide(page, 8));
    }

    private String names(List<PopBook.Kind> all) {
        StringBuilder s = new StringBuilder();
        for (PopBook.Kind k : all) s.append(k.app).append(k.uid).append(k.id).append(opened(k)).append('\n');
        return s.toString();
    }

    private void rows(int what, List<PopBook.Kind> all) {
        if (all.isEmpty()) return;
        addView(Ui.text(page, page.getString(what), 13, Look.TEXT2, false), Ui.wide(page, 8));
        for (PopBook.Kind k : all) {
            addView(Ui.button(page, PopChannels.name(page, k), false, () -> page.safely(() -> open(k))), Ui.wide(page, 8));
            if (opened(k)) addView(Ui.text(page, page.getString(R.string.pop_hand_done), 13, Look.CYAN, false), Ui.wide(page, 4));
        }
    }

    private boolean opened(PopBook.Kind k) {
        for (PopBook.Kind o : opened) if (o.is(k.app, k.uid, k.id)) return true;
        return false;
    }

    /** The second one of a doubled app has settings of its own, which cannot be opened from here; the app's page is the nearest. */
    private void open(PopBook.Kind k) {
        if (!opened(k)) opened.add(k);
        page.go(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, k.app).putExtra(Settings.EXTRA_CHANNEL_ID, k.id));
    }
}
