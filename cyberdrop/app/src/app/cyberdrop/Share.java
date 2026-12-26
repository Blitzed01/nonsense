package app.cyberdrop;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The card with which looks leave the phone and come back: as a line in the clipboard, or all of them in a file the owner chooses. */
final class Share implements LookActivity.Part {
    /** Thirty looks are 8 KB. Whatever is longer is no list of looks, and is not read to its end. */
    private static final int MOST = 200000;

    private final LookActivity a;

    Share(LookActivity a, ViewGroup into) {
        this.a = a;
        LinearLayout l = Ui.card(into);
        Ui.title(l, R.string.look_share).setAccessibilityHeading(true);
        l.addView(Ui.text(a, a.getString(R.string.look_share_text), 14, Look.STATUS, false));
        Ui.Flow f = new Ui.Flow(a);
        f.addView(Ui.small(a, a.getString(R.string.look_copy_this), false, () -> {
            a.focus();
            Shelf.copy(a, Looks.line());
        }));
        f.addView(Ui.small(a, a.getString(R.string.look_paste), false, this::paste));
        l.addView(f, Ui.wide(a, 8));
        l.addView(Ui.text(a, a.getString(R.string.look_file_text), 14, Look.STATUS, false), Ui.wide(a, 14));
        Ui.Flow g = new Ui.Flow(a);
        g.addView(Ui.small(a, a.getString(R.string.look_to_file), false, () -> {
            a.focus();
            a.write(a.getString(R.string.look_file_name), this::write);
        }));
        g.addView(Ui.small(a, a.getString(R.string.look_from_file), false, () -> {
            a.focus();
            a.read(this::read);
        }));
        l.addView(g, Ui.wide(a, 8));
    }

    @Override public void show(Skin s) { }
    @Override public void kept() { }

    // ---- the clipboard

    /** Only its text. A picture or a file in it is not opened. */
    private void paste() {
        a.focus();
        String s = null;
        try {
            ClipData d = a.getSystemService(ClipboardManager.class).getPrimaryClip();
            CharSequence t = d == null || d.getItemCount() == 0 ? null : d.getItemAt(0).getText();
            if (t != null) s = t.subSequence(0, Math.min(MOST, t.length())).toString();
        } catch (RuntimeException e) {              // too large for the phone to hand over, or the app that put it there is gone
            Trail.add("clipboard: " + e.getClass().getSimpleName());
        }
        take(s, false);
    }

    /** One look is used, several go to the own ones. file: only a whole look counts. */
    private void take(String s, boolean file) {
        List<Skin.Found> all = Skin.all(s, Looks.chosen());
        Skin.Found f = Skin.read(s, Looks.chosen());            // also puts one together that was broken into lines on the way
        if (all.size() > 1 || file && f != null && f.whole && f.name != null) {
            add(all.size() > 1 ? all : List.of(f));
            return;
        }
        // single values count when they are most of the text, each with its word and its number: "bring size 10 shoes" is no look
        if (f == null || !f.whole && (file || 2 * f.known <= f.skipped)) {
            a.say(file ? R.string.look_file_empty : R.string.look_empty);
            return;
        }
        Looks.use(a, f.skin);
        a.see();
        StringBuilder b = new StringBuilder(f.whole ? a.getString(R.string.look_taken) : a.getResources().getQuantityString(R.plurals.look_values, f.known, f.known));
        if (f.part) b.append(' ').append(a.getString(R.string.look_part, a.getString(Shelf.WORDS[f.skin.base])));
        if (f.skipped > 0) b.append(' ').append(a.getResources().getQuantityString(R.plurals.look_skipped, f.skipped, f.skipped));
        if (f.more) b.append(' ').append(a.getString(R.string.look_more));
        a.say(b, f.whole ? R.string.look_save : 0, () -> a.keepAs(f.name));
    }

    // ---- a file

    /** The own looks, and in front of them the one in use when it is none of them: where there is not room for all, it is not the one that is missing. */
    void write(Uri u) {
        Map<String, Skin> own = Looks.own(a), m = new LinkedHashMap<>();
        if (!own.containsValue(Looks.chosen())) {
            String n = a.getString(R.string.look_file_now);
            for (int i = 2; own.containsKey(n); i++) n = a.getString(R.string.look_file_now) + " " + i;
            m.put(n, Looks.chosen());
        }
        m.putAll(own);
        byte[] out = (Looks.lines(m).trim() + "\n").getBytes(StandardCharsets.UTF_8);
        Context c = a.getApplicationContext();
        String good = a.getResources().getQuantityString(R.plurals.look_written, m.size(), m.size()), bad = a.getString(R.string.look_file_unwritten);
        a.surely(() -> {
            boolean ok = false;
            try (OutputStream o = c.getContentResolver().openOutputStream(u, "wt")) {
                if (o == null) throw new FileNotFoundException();
                o.write(out);
                ok = true;
            } catch (IOException | RuntimeException e) {
                Trail.add("file: " + e.getClass().getSimpleName());
            }
            String said = ok ? good : bad;
            a.runOnUiThread(() -> {
                if (a.isDestroyed()) Toast.makeText(c, said, Toast.LENGTH_LONG).show();         // the file is there already, so nobody may take an empty one for a back-up
                else a.say(said, 0, null);
            });
        });
    }

    void read(Uri u) {
        a.later(() -> {
            String s = null;
            try (InputStream i = a.getContentResolver().openInputStream(u)) {
                if (i == null) throw new FileNotFoundException();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] part = new byte[8192];
                for (int n; b.size() < MOST && (n = i.read(part)) > 0; ) b.write(part, 0, n);
                s = b.toString(StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException e) {
                Trail.add("file: " + e.getClass().getSimpleName());
            }
            String t = s;
            a.now(() -> {
                if (t == null) a.say(R.string.look_file_bad);
                else take(t, true);
            });
        });
    }

    /** To the own ones. Nothing of those is lost: where a name is taken by another look, the new one gets a number behind it. */
    private void add(List<Skin.Found> in) {
        Map<String, Skin> m = Looks.own(a), fresh = new LinkedHashMap<>();
        int had = 0, left = 0, parts = 0;
        for (Skin.Found f : in) {
            String n = free(a, m, f.name, f.skin);
            if (n == null) had++;
            else if (m.size() >= Skin.MOST) left++;
            else {
                m.put(n, f.skin);
                fresh.put(n, f.skin);
                if (f.part) parts++;
            }
        }
        int added = fresh.size();
        if (added > 0) Looks.own(a, m);
        StringBuilder b = new StringBuilder(a.getResources().getQuantityString(R.plurals.look_added, added, added));
        if (parts > 0) b.append(' ').append(a.getResources().getQuantityString(R.plurals.look_parts, parts, parts));
        if (had > 0) b.append(' ').append(a.getResources().getQuantityString(R.plurals.look_had, had, had));
        if (left > 0) b.append(' ').append(a.getResources().getQuantityString(R.plurals.look_left, left, left));
        a.kept(Looks.now());
        a.say(b, added > 0 ? R.string.look_undo : 0, () -> {
            Map<String, Skin> now = Looks.own(a);
            fresh.forEach(now::remove);
            Looks.own(a, now);
            a.kept(Looks.now());
        });
    }

    /** The name it can have: its own, or that with a number, or "My look 3" when it has none. Null: this very look is there under it. */
    static String free(Context c, Map<String, Skin> m, String name, Skin s) {
        if (name == null) {
            if (m.containsValue(s)) return null;
            int i = 1;
            while (m.containsKey(c.getString(R.string.look_mine, i))) i++;
            return c.getString(R.string.look_mine, i);
        }
        String n = name;
        for (int i = 2; m.containsKey(n); i++) {
            if (s.equals(m.get(n))) return null;
            String tail = " " + i, head = name;
            while (head.length() + tail.length() > 24) head = head.substring(0, head.offsetByCodePoints(head.length(), -1));
            n = Skin.name(head + tail);
            if (n == null) return null;
        }
        return n;
    }
}
