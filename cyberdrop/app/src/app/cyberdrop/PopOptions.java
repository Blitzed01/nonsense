package app.cyberdrop;

import android.content.Context;
import android.widget.LinearLayout;
import java.util.List;

/** The pop-ups on the settings page, and when the phone's own ones are switched off and on again (see PopChannels). */
final class PopOptions extends Extras.One {
    /** The chosen apps; seconds; not over what fills the screen; the button on the page counts it up. */
    static final String APPS = "pop_apps", SECONDS = "pop_seconds", FULL = "pop_full", TRY = "pop_try";
    static final int USUAL = 5;

    PopOptions() { super("pop", "Pop", R.string.pop_name, R.string.pop_text, false, true); }

    @Override Surface make() { return new Pop(); }
    /** Without the messages nothing of ours comes, so the phone's own pop-ups have to. */
    @Override boolean can(Context c) { return Setup.listens(c); }

    @Override void options(ExtrasPage page, LinearLayout into) {
        into.addView(Ui.text(page, page.getString(R.string.pop_what), 14, Look.STATUS, false), Ui.wide(page, 6));
        PopApps recent = new PopApps(page);
        into.addView(recent);
        page.apps(into, R.string.pop_apps, R.string.pop_apps_more, APPS);
        PopKinds kinds = new PopKinds(page);
        into.addView(kinds);
        page.bar(into, R.string.pop_seconds, 3, 10, SECONDS, USUAL);
        page.toggle(into, R.string.pop_full, 0, FULL, false);
        page.button(into, R.string.pop_show, false, () -> {
            if (DropService.running != null) Prefs.put(page, TRY, (Prefs.of(page).getInt(TRY, 0) + 1) % 1000); else page.say(page.getString(R.string.x_dropdown));
        });
        page.know(into, id, R.string.pop_stay, R.string.pop_first, R.string.pop_calls, R.string.pop_quiet, R.string.pop_two);
    }

    @Override String waits(Context c) {
        if (!can(c)) return c.getString(R.string.pop_deaf);
        if (Extras.apps(c, APPS).isEmpty()) return c.getString(R.string.pop_none);
        int back = PopChannels.count(c, PopBook.LOWERED, true);
        if (back > 0) PopChannels.look(c);
        if (back > 0 && !Shell.ready()) return back(c, back);
        int n = 0;
        for (PopBook.Kind k : PopChannels.known(c)) if (k.state == PopBook.SEEN && !k.system) n++;
        return n == 0 || Shell.ready() ? null : c.getResources().getQuantityString(R.plurals.pop_waits, n, n);
    }

    @Override String remains(Context c) {
        int n = PopChannels.count(c, PopBook.LOWERED, true);
        String s = n == 0 ? null : Shell.ready() ? c.getString(R.string.pop_back_soon) : back(c, n);
        List<PopBook.Kind> hand = PopChannels.owed(c, PopChannels.known(c));
        if (n > 0 || !hand.isEmpty()) PopChannels.look(c);          // perhaps the phone answers this time, or he has just done it
        if (hand.isEmpty()) return s;
        String t = c.getString(R.string.pop_back_hand, PopChannels.names(c, hand));
        return s == null ? t : s + "\n" + t;
    }

    private static String back(Context c, int n) { return c.getResources().getQuantityString(R.plurals.pop_back, n, n); }

    @Override void turned(Context c, boolean on) { PopChannels.soon(c); }
    @Override void helper(Context c) { PopChannels.settle(c); }
    @Override void undo(Context c, List<String> left) { PopChannels.undo(c, left); }
}
