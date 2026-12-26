package app.cyberdrop;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the extras' process has to know, as one text: the same in its file and in the messages to it. Over there it takes the place of the file
 * "options" (see Prefs.of), so Prefs, the look and the glass work in both processes alike. The file "options" itself stays with the dropdown's
 * process: a second one that opens it while the first is writing would put the old version back.
 */
final class Told implements SharedPreferences {
    private static final String KEY = "extras_key";
    /** Behind an extra's name: it was told last that it works (see Extras.turns). Nobody else goes by that. */
    static final String RUNS = "_runs";
    private static Told here;

    private volatile Map<String, Object> all = Map.of();
    private volatile Skin look = Skin.of(Skin.GLASS);
    private volatile String key;
    private volatile boolean open, rings;

    private Told() {}

    // ---- the dropdown's side

    /** Only what the extras need: their switches and options, what the look depends on, and what is known about the live blur. */
    static boolean goes(String k) {
        for (Extras.One o : Extras.ALL) if (k.equals(o.id) || k.startsWith(o.id + "_")) return !k.equals(o.id + RUNS);
        return k.equals(Prefs.ON) || k.equals(Prefs.SIZE) || k.equals(Prefs.DIM) || k.equals(Prefs.GLASS) || k.equals(Prefs.BLIND) || k.equals(Feel.CALM) || k.equals("look") || k.startsWith("blur: ");
    }

    /** Everything as it is now. open: our dropdown is on the screen. */
    static String text(Context c, boolean open) {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, ?> e : new TreeMap<>(Prefs.of(c).getAll()).entrySet()) if (goes(e.getKey())) o.put(e.getKey(), e.getValue() instanceof Set ? new JSONArray((Set<?>) e.getValue()) : e.getValue());
            for (Extras.One x : Extras.ALL) if (x.apart && Extras.chosen(c, x)) more(c, x, o);
            return new JSONObject().put("key", secret(c)).put("open", open).put("rings", Extras.rings).put("look", Extras.look(c).toString()).put("all", o).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void more(Context c, Extras.One x, JSONObject into) throws JSONException {
        Map<String, Object> m = new TreeMap<>();
        try {
            x.more(c, m);
        } catch (RuntimeException | LinkageError e) {       // the others are told all the same
            Trail.add(x.id + ": " + Faults.text(e));
        }
        for (Map.Entry<String, Object> e : m.entrySet()) if (e.getKey().startsWith(x.id + "_")) into.put(e.getKey(), e.getValue());
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "extras.json"); }

    static void forget(Context c) { file(c).delete(); }

    /** Whole or not at all: whoever reads meanwhile finds the old one or the new one. */
    static void write(Context c, String s) {
        File f = file(c), next = new File(f.getPath() + ".new");
        try (FileOutputStream o = new FileOutputStream(next)) {
            o.write(s.getBytes(StandardCharsets.UTF_8));
            o.getFD().sync();
        } catch (IOException e) {
            Trail.add("extras: options not written, " + e);
            return;
        }
        if (!next.renameTo(f)) Trail.add("extras: options not written");
    }

    // ---- the extras' side

    static synchronized Told here(Context c) {
        if (here == null) (here = new Told()).load(c);
        return here;
    }

    private void load(Context c) {
        File f = file(c);
        try {
            if (f.exists()) take(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) {
            Trail.add("extras: options not read, " + e);
        }
    }

    /** Null or not readable: it stays as it was. */
    void take(String s) {
        if (s == null) return;
        try {
            JSONObject t = new JSONObject(s), o = t.getJSONObject("all");
            Map<String, Object> m = new HashMap<>();
            for (Iterator<String> i = o.keys(); i.hasNext(); ) {
                String k = i.next();
                Object v = o.get(k);
                if (v instanceof JSONArray) {
                    Set<String> l = new HashSet<>();
                    for (int n = 0; n < ((JSONArray) v).length(); n++) l.add(((JSONArray) v).getString(n));
                    v = l;
                }
                m.put(k, v);
            }
            Skin.Found f = Skin.read(t.getString("look"), look);
            all = m;
            if (f != null) look = f.skin;
            open = t.getBoolean("open");
            rings = t.optBoolean("rings");
            key = t.getString("key");
        } catch (JSONException e) {
            Trail.add("extras: options not understood, " + e.getClass().getSimpleName());           // its text would be all that stands there, and Trail goes into the report
        }
    }

    /** Our dropdown is on the screen. True only in a message: in the file it may be of yesterday. */
    boolean open() { return open; }
    /** A message rings. True only in a message, too. */
    boolean rings() { return rings; }
    Skin look() { return look; }

    // ---- messages between the two

    /**
     * Known to both processes and to nobody else. The receivers are closed to other apps anyway; only the system itself could still send
     * something, for example on behalf of another app, and without this word nothing happens then either.
     */
    private static synchronized String secret(Context c) {
        if (App.extra) {
            Told t = here(c);
            if (t.key == null) t.load(c);           // started before there was a file
            return t.key;
        }
        String s = Prefs.of(c).getString(KEY, null);
        if (s != null) return s;
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder x = new StringBuilder();
        for (byte v : b) x.append(String.format("%02x", v));
        Prefs.of(c).edit().putString(KEY, x.toString()).apply();
        return x.toString();
    }

    static Intent message(Context c, String action, String what) {
        return new Intent(action).setPackage(c.getPackageName()).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND).putExtra("key", secret(c)).putExtra("what", what);
    }

    /** What a message is about; "" when it does not come from this app. */
    static String what(Context c, Intent i) {
        try {
            String s = secret(c), w = i.getStringExtra("what");
            return s != null && s.equals(i.getStringExtra("key")) && w != null ? w : "";
        } catch (RuntimeException e) {              // somebody else's idea of extras
            return "";
        }
    }

    // ---- as preferences; what is missing or of another kind counts as not chosen

    @Override public Map<String, ?> getAll() { return new HashMap<>(all); }
    @Override public boolean contains(String k) { return all.containsKey(k); }
    @Override public String getString(String k, String or) { return all.get(k) instanceof String v ? v : or; }
    @Override public boolean getBoolean(String k, boolean or) { return all.get(k) instanceof Boolean v ? v : or; }
    @Override public int getInt(String k, int or) { return all.get(k) instanceof Number v ? v.intValue() : or; }
    @Override public long getLong(String k, long or) { return all.get(k) instanceof Number v ? v.longValue() : or; }
    @Override public float getFloat(String k, float or) { return all.get(k) instanceof Number v ? v.floatValue() : or; }
    @SuppressWarnings("unchecked") @Override public Set<String> getStringSet(String k, Set<String> or) { return all.get(k) instanceof Set<?> v ? new HashSet<>((Set<String>) v) : or; }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

    /** The owner's options are written by the dropdown's process alone. */
    @Override public Editor edit() { return new Deaf(); }

    private static final class Deaf implements Editor {
        @Override public Editor putString(String k, String v) { return this; }
        @Override public Editor putStringSet(String k, Set<String> v) { return this; }
        @Override public Editor putInt(String k, int v) { return this; }
        @Override public Editor putLong(String k, long v) { return this; }
        @Override public Editor putFloat(String k, float v) { return this; }
        @Override public Editor putBoolean(String k, boolean v) { return this; }
        @Override public Editor remove(String k) { return this; }
        @Override public Editor clear() { return this; }
        @Override public boolean commit() { return false; }
        @Override public void apply() { Trail.add("options are not written from the extras' process"); }
    }
}
