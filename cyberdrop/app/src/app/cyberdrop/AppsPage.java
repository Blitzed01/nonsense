package app.cyberdrop;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Choose apps for one option of an extra. Those chosen when the page opens stand at the top. */
public final class AppsPage extends Activity {
    private static final class App {
        String pkg, name;
        Drawable icon;
    }

    private final List<App> apps = new ArrayList<>();
    private Set<String> chosen;
    private String key;
    private TextView wait;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        key = getIntent().getStringExtra("key");
        String[] before = getIntent().getStringArrayExtra("before");
        if (key == null) {
            finish();
            return;
        }
        chosen = new LinkedHashSet<>(Extras.apps(this, key, before == null ? new String[0] : before));
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, getString(getIntent().getIntExtra("name", R.string.extras)), 24, 0xFFFFFFFF, false);
        title.setTypeface(Look.light(this));
        title.setPadding(Ui.dp(this, 4), Ui.dp(this, 16), 0, Ui.dp(this, 8));
        all.addView(title);
        all.addView(wait = Ui.text(this, getString(R.string.apps_loading), 14, Look.STATUS, false));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(rows);
        list.setOnItemClickListener((l, v, i, id) -> {
            App a = apps.get(i);
            if (!chosen.remove(a.pkg)) chosen.add(a.pkg);
            ((Ui.Toggle) v.findViewById(android.R.id.checkbox)).set(chosen.contains(a.pkg));
            Prefs.of(this).edit().putString(key, String.join(",", chosen)).apply();
        });
        all.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.END);
        foot.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10));
        foot.addView(Ui.button(this, getString(R.string.done), true, this::finish));
        all.addView(foot);
        Ui.clearOfBars(this, all, Ui.dp(this, 14));
        setContentView(all);
        Set<String> top = new LinkedHashSet<>(chosen);
        Shell.later(() -> load(top));
    }

    /** Not on the main thread: names and pictures of all apps with an icon on the home screen. */
    private void load(Set<String> top) {
        PackageManager m = getPackageManager();
        List<App> all = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ResolveInfo r : m.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            App a = new App();
            a.pkg = r.activityInfo.packageName;
            if (a.pkg.equals(getPackageName()) || !seen.add(a.pkg)) continue;
            a.name = r.activityInfo.applicationInfo.loadLabel(m).toString();
            a.icon = r.activityInfo.applicationInfo.loadIcon(m);
            all.add(a);
        }
        Collator order = Collator.getInstance();
        all.sort((x, y) -> top.contains(x.pkg) != top.contains(y.pkg) ? top.contains(x.pkg) ? -1 : 1 : order.compare(x.name, y.name));
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            apps.addAll(all);
            wait.setVisibility(View.GONE);
            rows.notifyDataSetChanged();
        });
    }

    private final BaseAdapter rows = new BaseAdapter() {
        @Override public int getCount() { return apps.size(); }
        @Override public Object getItem(int i) { return apps.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View old, ViewGroup into) {
            App a = apps.get(i);
            LinearLayout row = new LinearLayout(AppsPage.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(AppsPage.this, 4), Ui.dp(AppsPage.this, 8), Ui.dp(AppsPage.this, 4), Ui.dp(AppsPage.this, 8));
            ImageView icon = new ImageView(AppsPage.this);
            icon.setImageDrawable(a.icon);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(AppsPage.this, 36), Ui.dp(AppsPage.this, 36)));
            TextView name = Ui.text(AppsPage.this, a.name, 16, 0xFFFFFFFF, false);
            name.setPadding(Ui.dp(AppsPage.this, 14), 0, Ui.dp(AppsPage.this, 10), 0);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Ui.Toggle t = new Ui.Toggle(AppsPage.this, chosen.contains(a.pkg));
            t.setId(android.R.id.checkbox);
            row.addView(t, new LinearLayout.LayoutParams(Ui.dp(AppsPage.this, 48), Ui.dp(AppsPage.this, 28)));
            return row;
        }
    };
}
