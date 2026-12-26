package app.cyberdrop;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** The charging picture on the settings page. */
final class ChargeOptions extends Extras.One {
    static final String DARK = "charge_dark", STAY = "charge_stay", TRY = "charge_try";

    ChargeOptions() { super("charge", "Charge", R.string.charge_name, R.string.charge_text, true, true); }

    @Override Surface make() { return new Charge(); }
    /** Switched off, there is no "Cancel" on the page any more. */
    @Override void turned(Context c, boolean on) { if (!on) ChargeFilm.cancel(); }
    /** Nothing is left on the phone, as the page says then. */
    @Override void undo(Context c, List<String> left) { ChargeFilm.undo(c); }

    @Override void options(ExtrasPage page, LinearLayout into) {
        ChargeFilm.tidy(page.getApplicationContext());
        page.toggle(into, R.string.charge_dark, R.string.charge_dark_more, DARK, false);
        boolean in = ChargeFilm.in(page);
        if (!in || Surface.calm(page)) page.bar(into, R.string.charge_stay, 1, 8, STAY, 2);          // the original's animation has its own length
        page.button(into, R.string.charge_show, false, () -> Prefs.put(page, TRY, Prefs.of(page).getInt(TRY, 0) + 1));
        film(page, into, in);
    }

    private static void film(ExtrasPage page, LinearLayout into, boolean in) {
        TextView name = Ui.text(page, page.getString(R.string.charge_film), 16, 0xFFFFFFFF, false);
        name.setPadding(0, Ui.dp(page, 16), 0, 0);
        into.addView(name);
        TextView t = Ui.text(page, "", 13, Look.TEXT2, false);
        into.addView(t);
        boolean reads = ChargeFilm.reads();
        say(page, t, in);
        Runnable r = () -> page.safely(() -> { if (ChargeFilm.reads() && reads) say(page, t, in); else page.anew(); });
        ChargeFilm.page = r;
        t.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            /** These rows are gone, or the whole page is: nothing here may keep it in memory. */
            @Override public void onViewDetachedFromWindow(View v) { if (ChargeFilm.page == r) ChargeFilm.page = null; }
        });
        if (reads) page.button(into, R.string.charge_film_stop, false, ChargeFilm::cancel);
        else if (in) page.button(into, R.string.charge_film_forget, false, () -> {
            ChargeFilm.forget(page.getApplicationContext());
            page.anew();
        });
        else page.button(into, R.string.charge_film_pick, false, () -> page.ask(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), i -> {
            Uri u = i == null ? null : i.getData();
            if (u == null) return;
            ChargeFilm.read(page, u);
            page.anew();
        }));
    }

    private static void say(ExtrasPage page, TextView t, boolean in) {
        ChargeFilm.Problem p = ChargeFilm.problem;
        t.setTextColor(p != null && !ChargeFilm.reads() ? 0xFFFF6B8B : Look.TEXT2);
        t.setText(ChargeFilm.reads() ? page.getString(R.string.charge_film_reads, ChargeFilm.done, ChargeFilm.ALL) : in ? page.getString(R.string.charge_film_in)
                : p != null ? page.getString(p.text, p.n, ChargeFilm.ALL) : page.getString(R.string.charge_film_more));
    }
}
