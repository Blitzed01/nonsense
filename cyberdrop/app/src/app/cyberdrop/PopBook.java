package app.cyberdrop;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The list of the message kinds whose pop-up on the phone was touched for ours, with what each one was before. Without it nobody could put them back, so
 * it is on disk before anything is changed, and whoever cannot read it changes nothing.
 */
final class PopBook {
    /**
     * How it is with a kind: it still pops up the phone's way; we have switched that off; the owner has, by hand, so that ours shows; he has changed it
     * after us, so it is his; calls, alarms and the like come in it, so it is never touched; nobody can switch it off or we leave its app alone, see PopChannels.held().
     */
    static final int SEEN = 0, LOWERED = 1, HAND = 2, LEFT = 3, NEVER = 4, HELD = 5;

    static final class Kind {
        final String app, id;
        /** Holds the user as well: the second one of a doubled app has another. */
        final int uid;
        /** For the page. Empty for a chat, whose kind is named after a person. */
        String name = "";
        int state, was = PopChannels.POPS;
        /** Before us somebody had already chosen how loud it is; then the app may not change it, and that has to stay so. */
        boolean locked;
        /** The phone has said that it is done. */
        boolean sure;
        /** Its app has deleted it. The phone keeps what we changed and brings it back with the kind, so this entry has to stay. */
        boolean gone;
        /** A part of the phone without an icon, or the phone does not let us: only the owner himself can switch its pop-up off. */
        boolean system;
        /** It turned out to be one for calls: put it back, then never touch it again. Of a kind the owner has switched off himself: only he can put it back. */
        boolean never;
        long at;

        Kind(String app, int uid, String id) {
            this.app = app;
            this.uid = uid;
            this.id = id;
        }

        boolean is(String app, int uid, String id) { return this.uid == uid && this.app.equals(app) && this.id.equals(id); }

        private JSONObject text() throws JSONException {
            return new JSONObject().put("app", app).put("uid", uid).put("id", id).put("name", name).put("state", state).put("was", was).put("locked", locked).put("sure", sure).put("gone", gone).put("system", system).put("never", never).put("at", at);
        }

        private static Kind of(JSONObject o) throws JSONException {
            Kind k = new Kind(o.getString("app"), o.getInt("uid"), o.getString("id"));
            k.name = o.optString("name");
            k.state = o.getInt("state");
            k.was = o.getInt("was");
            k.locked = o.getBoolean("locked");
            k.sure = o.getBoolean("sure");
            k.gone = o.optBoolean("gone");
            k.system = o.optBoolean("system");
            k.never = o.optBoolean("never");
            k.at = o.optLong("at");
            return k;
        }
    }

    private PopBook() {}

    private static File file(Context c, String end) { return new File(c.getFilesDir(), "pop_kinds" + end); }

    static Kind find(List<Kind> all, String app, int uid, String id) {
        for (Kind k : all) if (k.is(app, uid, id)) return k;
        return null;
    }

    /** All entries. An error when there is a list and it cannot be read: that is something else than an empty one. */
    static List<Kind> read(Context c) throws IOException {
        File now = file(c, ""), before = file(c, ".old");
        if (!now.exists() && !before.exists()) return new ArrayList<>();
        try {
            return parse(now);
        } catch (IOException e) {               // ended between two steps of write(), or the disk has lost it
            List<Kind> old = parse(before);
            Trail.add("pop: list read from the copy, " + e.getClass().getSimpleName());
            return old;
        }
    }

    private static List<Kind> parse(File f) throws IOException {
        List<Kind> all = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) all.add(Kind.of(a.getJSONObject(i)));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return all;
    }

    /** Under another name first, down to the disk, the list before it kept as a copy, then read back. False: the old one still counts. */
    static boolean write(Context c, List<Kind> all) {
        File now = file(c, ""), next = file(c, ".new"), before = file(c, ".old");
        try {
            JSONArray a = new JSONArray();
            for (Kind k : all) a.put(k.text());
            if (now.exists() && a.toString().equals(new String(Files.readAllBytes(now.toPath()), StandardCharsets.UTF_8))) return true;
            try (FileOutputStream o = new FileOutputStream(next)) {
                o.write(a.toString().getBytes(StandardCharsets.UTF_8));
                o.getFD().sync();
            }
            if (parse(next).size() != all.size()) throw new IOException("read back something else");
            if (whole(now) && !now.renameTo(before)) throw new IOException("no copy");
            if (!next.renameTo(now)) throw new IOException("not renamed");
            return true;
        } catch (IOException | JSONException | RuntimeException e) {
            Trail.add("pop: list not written, " + Faults.text(e));
            return false;
        }
    }

    /** Nothing is owed any more: the copy goes, and the list as well when nothing is in it. The copy first, for the list counts before it. */
    static void tidy(Context c, List<Kind> all) {
        file(c, ".old").delete();
        if (all.isEmpty()) file(c, "").delete();
    }

    /** A broken one must not take the place of the good copy. */
    private static boolean whole(File f) {
        try {
            parse(f);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
