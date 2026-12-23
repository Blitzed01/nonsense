package app.cyberdrop;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.function.IntConsumer;

/** Setup and options. */
public final class MainActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout page, setup;
    private TextView state;
    private Ui.Toggle on, clear;
    private boolean working;
    private String drawn = "";
    private TextView made;
    private IntConsumer dark;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 28));
        s.addView(page);
        Ui.clearOfBars(this, s, Ui.dp(this, 14));
        setContentView(s);
        fill();
        backToCheck();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        backToCheck();
    }

    /** The glass check sent the owner to the home screen, and from there the app's icon leads here: on with the check. */
    private void backToCheck() { if (Findings.trip(this) && Findings.step(this) > 0) startActivity(new Intent(this, GlassCheck.class)); }

    @Override protected void onResume() {
        super.onResume();
        Shell.onChange(this::check);
        Shell.wake();
        look.run();
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(look);
        Shell.onChange(() -> {});
    }

    /** The phone's own pages do not say when something was changed there. */
    private final Runnable look = new Runnable() {
        @Override public void run() {
            check();
            h.postDelayed(this, 1000);
        }
    };

    private void fill() {
        page.removeAllViews();
        TextView name = Ui.text(this, getString(R.string.app_name), 30, 0xFFFFFFFF, false);
        name.setTypeface(Look.light(this));
        page.addView(name);
        page.addView(state = Ui.text(this, "", 14, Look.CYAN, false));

        LinearLayout a = Ui.card(page);
        on = Ui.toggle(a, R.string.use, R.string.use_more, Prefs.on(this), this::use);
        LinearLayout row = new LinearLayout(this);
        TextView[] b = {Ui.button(this, getString(R.string.try_it), true, this::tryIt), Ui.button(this, getString(R.string.edit_tiles), false, () -> startActivity(new Intent(this, EditActivity.class)))};
        for (int i = 0; i < b.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) p.leftMargin = Ui.dp(this, 10);
            row.addView(b[i], p);
        }
        a.addView(row, Ui.wide(this, 8));

        setup = Ui.card(page);

        LinearLayout g = Ui.card(page);
        Ui.title(g, R.string.glass);
        clear = Ui.toggle(g, R.string.glass_use, 0, Prefs.glassy(this), this::glass);
        g.addView(made = Ui.text(this, "", 13, Look.TEXT2, false));
        g.addView(Ui.button(this, getString(R.string.check), false, () -> startActivity(new Intent(this, GlassCheck.class))), Ui.wide(this, 12));

        LinearLayout l = Ui.card(page);
        Ui.title(l, R.string.look);
        bar(l, R.string.size, Prefs.SIZE_MIN, Prefs.SIZE_MAX, Prefs.size(this), Prefs.SIZE);
        dark = bar(l, R.string.dim, 0, 100, Prefs.dim(this, seeThrough()), Prefs.DIM);
        Ui.toggle(l, R.string.whole, R.string.whole_more, Prefs.whole(this), v -> Prefs.put(this, Prefs.WHOLE, v));
        Ui.toggle(l, R.string.replace, R.string.replace_more, Prefs.replace(this), v -> Prefs.put(this, Prefs.REPLACE, v));

        LinearLayout n = Ui.card(page);
        Ui.title(n, R.string.know);
        n.addView(Ui.text(this, getString(R.string.know_text), 14, Look.STATUS, false));
        String e = App.lastError(this);
        if (e != null) {
            n.addView(Ui.text(this, getString(R.string.last_error), 14, 0xFFFF6B8B, false), Ui.wide(this, 12));
            n.addView(Ui.text(this, e.substring(0, Math.min(400, e.length())), 11, Look.TEXT2, false));
        }
        n.addView(Ui.button(this, getString(R.string.report), false, this::report), Ui.wide(this, 14));
    }

    /** Gives back what shows another value without a finger on it. */
    private IntConsumer bar(LinearLayout into, int name, int from, int to, int v, String key) {
        TextView t = Ui.text(this, getString(name, v), 16, 0xFFFFFFFF, false);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        into.addView(t);
        Ui.Bar b = new Ui.Bar(this, from, to, v, (x, last) -> {
            t.setText(getString(name, x));
            if (!last) return;
            Prefs.put(this, key, x);
            if (key.equals(Prefs.DIM)) Prefs.put(this, Prefs.DIMMED, true);         // from now on exactly this, with glass and without
            if (DropService.running != null) DropService.running.renew();
        });
        into.addView(b);
        return x -> { if (b.show(x)) t.setText(getString(name, x)); };
    }

    // ---- glass

    /** Off is version 1.0 again: solid cards, and nothing of the glass runs. */
    private void glass(boolean v) {
        Prefs.put(this, Prefs.GLASS, v ? 0 : Glass.FLAT + 1);
        Prefs.put(this, Prefs.BROKE, false);
        App.again(this);
        if (DropService.running != null) DropService.running.renew();
        check();
    }

    /** The panel is made of glass right now, or will be once the service runs. */
    private boolean seeThrough() { return DropService.running == null ? Prefs.glassy(this) : DropService.running.route() != Glass.FLAT; }

    // ---- setup

    private void check() {
        GlassCheck.giveBack(getApplicationContext());           // should a check have ended before it could; here also as soon as Shizuku answers
        boolean drop = DropService.running != null, notes = Setup.listens(this), writes = Setup.writes(this);
        int shell = Shell.state();
        state.setText(!Prefs.on(this) ? R.string.state_off : !drop || !notes || !writes ? R.string.state_missing : R.string.state_on);
        clear.set(Prefs.glassy(this));          // after an error the app itself switches it off
        made.setText(Prefs.broke(this) ? R.string.glass_broke : !Prefs.glassy(this) ? R.string.glass_off : drop ? DropService.running.way() : R.string.glass_waits);
        dark.accept(Prefs.dim(this, seeThrough()));
        String now = drop + "," + notes + "," + writes + "," + Setup.secure(this) + "," + Setup.awake(this) + "," + Setup.codes(this) + "," + shell + "," + working;
        if (now.equals(drawn)) return;
        drawn = now;
        setup.removeAllViews();
        Ui.title(setup, R.string.setup);
        boolean all = drop && notes && writes && Setup.secure(this) && Setup.awake(this) && Setup.codes(this);
        if (!all || shell != Shell.READY) {
            int say = shell == Shell.READY ? R.string.sz_ready : shell == Shell.CLOSED ? R.string.sz_closed : shell == Shell.SILENT ? R.string.sz_silent : R.string.sz_none;
            setup.addView(Ui.text(this, getString(say), 14, Look.STATUS, false));
            if (shell == Shell.READY) setup.addView(Ui.button(this, getString(working ? R.string.working : R.string.set_up), true, this::all), Ui.wide(this, 10));
            else if (shell == Shell.CLOSED) setup.addView(Ui.button(this, getString(R.string.sz_allow), true, Shell::ask), Ui.wide(this, 10));
            else if (shell == Shell.SILENT) setup.addView(Ui.button(this, getString(R.string.sz_open), true, this::openShizuku), Ui.wide(this, 10));
        }
        String pkg = getPackageName();
        line(R.string.r_service, R.string.r_service_more, drop, () -> go(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        line(R.string.r_notes, R.string.r_notes_more, notes, () -> {
            if (!go(new Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS").putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", Setup.notes(this).flattenToString()))) go(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
        });
        line(R.string.r_write, R.string.r_write_more, writes, () -> go(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + pkg))));
        line(R.string.r_awake, R.string.r_awake_more, Setup.awake(this), () -> go(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + pkg))));
        line(R.string.r_secure, R.string.r_secure_more, Setup.secure(this), () -> say(R.string.only_shizuku));
        line(R.string.r_codes, R.string.r_codes_more, Setup.codes(this), () -> say(R.string.only_shizuku));
        if (!drop || !notes) setup.addView(Ui.button(this, getString(R.string.restricted), false, () -> go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)))), Ui.wide(this, 10));
        if (Tiles.SAMSUNG) setup.addView(Ui.button(this, getString(R.string.never_sleep), false, this::neverSleep), Ui.wide(this, 10));
    }

    private void line(int name, int more, boolean done, Runnable tap) {
        LinearLayout row = new LinearLayout(this), words = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 10), 0, 0);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(Ui.text(this, getString(name), 16, 0xFFFFFFFF, false));
        if (!done) words.addView(Ui.text(this, getString(more), 13, Look.TEXT2, false));
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView mark = Ui.text(this, getString(done ? R.string.ok : R.string.missing), 14, done ? Look.YELLOW : 0xFFFF6B8B, true);
        mark.setPadding(Ui.dp(this, 10), 0, 0, 0);
        row.addView(mark);
        row.setOnClickListener(v -> tap.run());
        setup.addView(row);
    }

    private void all() {
        if (working) return;
        working = true;
        check();
        Context c = getApplicationContext();
        Shell.later(() -> {
            String wrong;
            try {
                wrong = Setup.all(c);
            } catch (RuntimeException e) {
                wrong = e.toString();
            }
            String w = wrong;
            h.post(() -> {
                working = false;
                if (w != null) {
                    Trail.add("setup: " + w);
                    Toast.makeText(c, getString(R.string.setup_part, w.substring(0, Math.min(160, w.length()))), Toast.LENGTH_LONG).show();
                }
                Prefs.put(c, Prefs.ON, true);
                on.set(true);
                if (DropService.running != null) DropService.running.renew();
                check();
            });
        });
    }

    /** Off means really off: the service leaves the phone's list, so an app that objects to such services sees none. */
    private void use(boolean v) {
        Prefs.put(this, Prefs.ON, v);
        Setup.want(this, v);
        if (DropService.running != null) DropService.running.rearranged();
        if (Setup.secure(this)) Setup.list(this, v);
        check();
    }

    private void tryIt() {
        if (!Prefs.on(this)) say(R.string.state_off);
        else if (DropService.running == null) say(R.string.state_missing);
        else DropService.running.open(false);
    }

    private void openShizuku() {
        String m = Shell.manager();
        Intent i = m == null ? null : getPackageManager().getLaunchIntentForPackage(m);
        if (i != null) go(i);
    }

    /** Samsung's list of apps that are never put to sleep; it can only be changed by hand. */
    private void neverSleep() {
        if (!go(new Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").setPackage("com.samsung.android.lool").putExtra("activity_type", 2))) go(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY));
    }

    private boolean go(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private void say(int s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    /** What is needed to find a fault from afar. No notification texts, no names, no numbers. */
    private void report() {
        String v = "";
        try {
            v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { /* never */ }
        String s = "Cyber Dropdown " + v + "\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", " + Build.DISPLAY
                + "\nsetup " + drawn + "\nsignals " + (DropService.running == null ? "-" : DropService.running.signals()) + "\n\n" + Trail.text() + "\n\n" + (App.lastError(this) == null ? "no error" : App.lastError(this));
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("report", s));
        say(R.string.copied);
        App.forgetError(this);
    }
}
