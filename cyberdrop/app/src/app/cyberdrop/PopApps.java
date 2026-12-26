package app.cyberdrop;

import android.content.pm.PackageManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.LinkedHashSet;
import java.util.Set;

/** On the settings page: the apps that have sent a message lately, each with a switch. The list of all apps is a page of its own. */
final class PopApps extends LinearLayout {
    private static final int MOST = 6;

    PopApps(ExtrasPage page) {
        super(page);
        setOrientation(VERTICAL);
        setPadding(0, Ui.dp(page, 10), 0, 0);
        Set<String> all = new LinkedHashSet<>();
        if (NoteService.running != null) for (Note n : NoteService.running.list()) if (n.section == Note.PEOPLE || n.section == Note.ALERTING) all.add(n.pkg);         // what is in the list right now
        all.addAll(PopChannels.senders(page));
        Set<String> chosen = Extras.apps(page, PopOptions.APPS);
        int n = 0;
        for (String app : all) {
            if (app.equals(page.getPackageName()) || n >= MOST || !there(page, app)) continue;
            if (n++ == 0) addView(Ui.text(page, page.getString(R.string.pop_lately), 14, Look.CYAN, false));
            row(page, app, chosen.contains(app));
        }
    }

    private static boolean there(ExtrasPage page, String app) {
        try {
            return page.getPackageManager().getApplicationInfo(app, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void row(ExtrasPage page, String app, boolean on) {
        LinearLayout row = new LinearLayout(page);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(page, 7), 0, Ui.dp(page, 7));
        TextView name = Ui.text(page, PopChannels.label(page, app), 16, 0xFFFFFFFF, false);
        name.setPadding(0, 0, Ui.dp(page, 12), 0);              // as in Ui.toggle: a long name keeps clear of the switch
        row.addView(name, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        Ui.Toggle t = new Ui.Toggle(page, on);
        row.addView(t, new LayoutParams(Ui.dp(page, 48), Ui.dp(page, 28)));
        row.setOnClickListener(v -> page.safely(() -> {
            Set<String> all = new LinkedHashSet<>(Extras.apps(page, PopOptions.APPS));
            if (!all.remove(app)) all.add(app);
            t.set(all.contains(app));
            Prefs.of(page).edit().putString(PopOptions.APPS, String.join(",", all)).apply();
            page.getWindow().getDecorView().postDelayed(() -> { if (!page.isDestroyed()) page.safely(page::anew); }, 250);       // the line below names them all
        }));
        addView(row);
    }
}
