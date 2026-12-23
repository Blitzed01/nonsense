package app.cyberdrop;

import android.accessibilityservice.AccessibilityService;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.view.Display;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every tile: how to read it, and the ways to switch it, best first. Ways that need the shell go through Shizuku.
 * Some settings must never be written directly (mobile_data, airplane_mode_on, ui_night_mode): the phone would then believe
 * something that is not true. And a tile never trusts its own order: it shows what the phone reports afterwards.
 */
final class Tiles {
    static final boolean SAMSUNG = "samsung".equalsIgnoreCase(Build.MANUFACTURER);
    private static final int[] WIFI = {R.drawable.k_wifi_0, R.drawable.k_wifi_1, R.drawable.k_wifi_2, R.drawable.k_wifi_3, R.drawable.k_wifi_4};
    private static final int[] WIFI_LIMITED = {R.drawable.k_wifi_0_limited, R.drawable.k_wifi_1_limited, R.drawable.k_wifi_2_limited, R.drawable.k_wifi_3_limited, R.drawable.k_wifi_4_limited};

    private Tiles() {}

    /** All of them; the order is the standard one, twelve to a page. The first six are the ones on the 8T's own first swipe. */
    static Map<String, Tile> all(Signals s) {
        Map<String, Tile> m = new LinkedHashMap<>();
        for (Tile t : new Tile[] {new Wifi(s), new Data(), new Bluetooth(), new Torch(s), new Rotate(), new Saver(), new Airplane(), new Night(s), new Location(), new Sound(),
                new Dnd(), new Nfc(), new Dark(), new Hotspot(), new DataSaver(), new Invert(), new Cast(), new Record(), new Vpn(s),
                new Do("power", R.string.t_power, R.drawable.k_power, AccessibilityService.GLOBAL_ACTION_POWER_DIALOG),
                new Do("shot", R.string.t_shot, R.drawable.k_screenshot, AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT),
                new Do("lock", R.string.t_lock, R.drawable.k_lock, AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN), new Theirs(), new DataSim()}) m.put(t.id, t);
        return m;
    }

    /** The tiles to show: the owner's choice, or all that make sense on this phone. */
    static List<Tile> chosen(Context c, Map<String, Tile> all) {
        List<String> ids = Prefs.tiles(c);
        List<Tile> out = new ArrayList<>();
        if (ids == null) {
            for (Tile t : all.values()) if (!t.id.equals("sim") || sims(c).size() > 1) out.add(t);
        } else {
            for (String id : ids) if (all.get(id) != null && !out.contains(all.get(id))) out.add(all.get(id));
        }
        return out;
    }

    private static int bool(boolean b) { return b ? 1 : 0; }
    private static String word(int goal, String on, String off) { return goal > 0 ? on : off; }

    private static void both(Tile.Now n, boolean on) {
        n.value = bool(on);
        n.state = on ? Tile.ON : Tile.OFF;
    }

    /** One of the public settings an app with the right to change settings may write. */
    private static boolean system(Context c, String key, int v) { return Settings.System.putInt(c.getContentResolver(), key, v); }

    @SuppressWarnings("deprecation")
    static int wifiIcon(int rssi, boolean good) { return (good ? WIFI : WIFI_LIMITED)[Math.max(0, Math.min(4, WifiManager.calculateSignalLevel(rssi, 5)))]; }

    // ---- connections

    private static final class Wifi extends Tile {
        private final Signals s;

        Wifi(Signals s) {
            super("wifi", R.string.t_wifi, R.drawable.k_wifi_4);
            this.s = s;
        }

        @SuppressWarnings("deprecation")
        @Override void read(Context c, Now n) {
            WifiManager w = c.getSystemService(WifiManager.class);
            both(n, w.isWifiEnabled());
            n.icon = R.drawable.k_wifi_off;
            if (n.value == 0) return;
            WifiInfo i = w.getConnectionInfo();
            if (i == null || i.getNetworkId() == -1 && i.getSupplicantState() != android.net.wifi.SupplicantState.COMPLETED) {
                n.icon = R.drawable.k_wifi_none;
                return;
            }
            n.icon = wifiIcon(i.getRssi(), s.wifiGood);
            n.label = s.wifiName();
        }

        @Override void guess(int goal, Now n) {
            super.guess(goal, n);
            n.icon = goal > 0 ? R.drawable.k_wifi_none : R.drawable.k_wifi_off;
        }

        @SuppressWarnings("deprecation")
        @Override boolean set(Context c, int goal, int way) {
            // still open to apps written for Android 9, except in aeroplane mode
            if (way == 0) return c.getSystemService(WifiManager.class).setWifiEnabled(goal > 0) || true;
            return way == 1 && Shell.go("cmd wifi set-wifi-enabled " + word(goal, "enabled", "disabled"));
        }

        @Override String[] pages() { return new String[] {Settings.ACTION_WIFI_SETTINGS}; }
    }

    private static final class Data extends Tile {
        Data() { super("data", R.string.t_data, R.drawable.k_data); }

        @Override void read(Context c, Now n) {
            TelephonyManager t = c.getSystemService(TelephonyManager.class);
            int sub = SubscriptionManager.getDefaultDataSubscriptionId();
            if (sub == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                n.state = NONE;
                n.icon = R.drawable.k_no_sim;
                return;
            }
            both(n, t.createForSubscriptionId(sub).isDataEnabled());
        }

        @Override boolean set(Context c, int goal, int way) {
            return way == 0 && Shell.go("cmd phone data " + word(goal, "enable", "disable")) || way == 1 && Shell.go("svc data " + word(goal, "enable", "disable"));
        }

        @Override String[] pages() { return new String[] {Settings.ACTION_NETWORK_OPERATOR_SETTINGS, Settings.ACTION_DATA_USAGE_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS}; }
    }

    private static final class Bluetooth extends Tile {
        Bluetooth() { super("bluetooth", R.string.t_bluetooth, R.drawable.k_bluetooth); }

        private static BluetoothAdapter adapter(Context c) {
            BluetoothManager m = c.getSystemService(BluetoothManager.class);
            return m == null ? null : m.getAdapter();
        }

        @Override void read(Context c, Now n) {
            BluetoothAdapter a = adapter(c);
            if (a == null) {
                n.state = NONE;
                return;
            }
            int s = a.getState();
            both(n, s == BluetoothAdapter.STATE_ON);
            if (s == BluetoothAdapter.STATE_TURNING_ON) n.icon = R.drawable.k_bluetooth_connecting;
            if (n.value == 0 || connection(a) != BluetoothAdapter.STATE_CONNECTED) return;
            n.icon = R.drawable.k_bluetooth_connected;
            n.label = connected(a);
        }

        @Override boolean set(Context c, int goal, int way) throws Exception {
            if (way == 0) {
                BluetoothAdapter a = adapter(c);
                // open to apps written for Android 12 or older
                BluetoothAdapter.class.getMethod(goal > 0 ? "enable" : "disable").invoke(a);
                return true;
            }
            return way == 1 && Shell.go("cmd bluetooth_manager " + word(goal, "enable", "disable"));
        }

        @Override int patience() { return 5000; }
        @Override String[] pages() { return new String[] {Settings.ACTION_BLUETOOTH_SETTINGS}; }
    }

    static int connection(BluetoothAdapter a) {
        try {
            return (int) BluetoothAdapter.class.getMethod("getConnectionState").invoke(a);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return BluetoothAdapter.STATE_DISCONNECTED;
        }
    }

    /** Name of a connected device, or null. */
    private static CharSequence connected(BluetoothAdapter a) {
        try {
            for (BluetoothDevice d : a.getBondedDevices()) {
                if ((boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d)) return d.getAlias() != null ? d.getAlias() : d.getName();
            }
        } catch (ReflectiveOperationException | RuntimeException e) { /* the plain name will do */ }
        return null;
    }

    private static final class Airplane extends Tile {
        Airplane() { super("airplane", R.string.t_airplane, R.drawable.k_airplane); }

        @Override void read(Context c, Now n) { both(n, Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0); }
        @Override boolean set(Context c, int goal, int way) { return way == 0 && Shell.go("cmd connectivity airplane-mode " + word(goal, "enable", "disable")); }
        @Override int patience() { return 5000; }
        @Override String[] pages() { return new String[] {Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS}; }
    }

    private static final class Nfc extends Tile {
        Nfc() { super("nfc", R.string.t_nfc, R.drawable.k_nfc); }

        @Override void read(Context c, Now n) {
            NfcAdapter a = NfcAdapter.getDefaultAdapter(c);
            if (a == null) n.state = NONE;
            else both(n, nfcOn(a));
        }

        @Override boolean set(Context c, int goal, int way) throws Exception {
            if (way != 0) return false;
            // needs the right to write secure settings, nothing more
            NfcAdapter.class.getMethod(goal > 0 ? "enable" : "disable").invoke(NfcAdapter.getDefaultAdapter(c));
            return true;
        }

        @Override int patience() { return 4000; }
        @Override String[] pages() { return new String[] {Settings.ACTION_NFC_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS}; }
    }

    /** Switched on, whatever it is used for; from Android 17 on the public question means something narrower. */
    static boolean nfcOn(NfcAdapter a) {
        try {
            return (int) NfcAdapter.class.getMethod("getAdapterState").invoke(a) == NfcAdapter.STATE_ON;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return a.isEnabled();
        }
    }

    private static final class Hotspot extends Tile {
        Hotspot() { super("hotspot", R.string.t_hotspot, R.drawable.k_hotspot); }

        @Override void read(Context c, Now n) { both(n, on(c)); }

        static boolean on(Context c) {
            try {
                return (int) WifiManager.class.getMethod("getWifiApState").invoke(c.getSystemService(WifiManager.class)) == 13;
            } catch (ReflectiveOperationException | RuntimeException e) {
                return false;
            }
        }

        @Override boolean set(Context c, int goal, int way) { return way == 0 && Shell.hotspot(goal > 0); }
        @Override int patience() { return 9000; }
        @Override String[] pages() { return new String[] {"com.android.settings.WIFI_TETHER_SETTINGS", "android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS}; }
    }

    static boolean hotspotOn(Context c) { return Hotspot.on(c); }

    private static final class DataSaver extends Tile {
        DataSaver() { super("data_saver", R.string.t_data_saver, R.drawable.k_data_saver); }

        @Override void read(Context c, Now n) { both(n, c.getSystemService(ConnectivityManager.class).getRestrictBackgroundStatus() != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED); }
        @Override boolean set(Context c, int goal, int way) { return way == 0 && Shell.go("cmd netpolicy set restrict-background " + word(goal, "true", "false")); }
        @Override String[] pages() { return new String[] {"android.settings.DATA_SAVER_SETTINGS", Settings.ACTION_DATA_USAGE_SETTINGS}; }
    }

    private static final class Vpn extends Tile {
        private final Signals s;

        Vpn(Signals s) {
            super("vpn", R.string.t_vpn, R.drawable.k_vpn);
            this.s = s;
        }

        @Override void read(Context c, Now n) { both(n, s.vpn()); }
        @Override boolean press(DropService d) { return d.go(pages()); }
        @Override String[] pages() { return new String[] {Settings.ACTION_VPN_SETTINGS}; }
    }

    /** The active SIM cards; empty without the right to read them. */
    static List<SubscriptionInfo> sims(Context c) {
        if (c.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return List.of();
        try {
            List<SubscriptionInfo> l = c.getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
            return l == null ? List.of() : l;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** Which SIM carries the data. */
    private static final class DataSim extends Tile {
        DataSim() { super("sim", R.string.t_sim, R.drawable.k_sim_1); }

        @Override void read(Context c, Now n) {
            List<SubscriptionInfo> l = sims(c);
            n.state = l.size() > 1 ? ON : NONE;
            if (l.size() < 2) return;
            for (int i = 0; i < l.size(); i++) if (l.get(i).getSubscriptionId() == SubscriptionManager.getDefaultDataSubscriptionId()) n.value = i;
            n.icon = n.value == 1 ? R.drawable.k_sim_2 : R.drawable.k_sim_1;
            if (n.value >= 0) n.label = l.get(n.value).getDisplayName();
        }

        @Override int next() { return value == 0 ? 1 : 0; }

        @Override void guess(int goal, Now n) {
            n.state = ON;
            n.icon = goal == 1 ? R.drawable.k_sim_2 : R.drawable.k_sim_1;
        }

        @Override boolean set(Context c, int goal, int way) {
            List<SubscriptionInfo> l = sims(c);
            return way == 0 && goal < l.size() && Shell.dataSim(l.get(goal).getSubscriptionId());
        }

        @Override int patience() { return 6000; }
        @Override String[] pages() { return new String[] {"android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS", Settings.ACTION_NETWORK_OPERATOR_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS}; }
    }

    // ---- screen, light, sound

    private static final class Torch extends Tile {
        private final Signals s;

        Torch(Signals s) {
            super("torch", R.string.t_torch, R.drawable.k_torch);
            this.s = s;
        }

        @Override void read(Context c, Now n) {
            if (s.torch < 0) n.state = NONE;
            else both(n, s.torch > 0);
        }

        @Override boolean set(Context c, int goal, int way) throws Exception {
            if (way != 0 || s.torchId == null) return false;
            c.getSystemService(CameraManager.class).setTorchMode(s.torchId, goal > 0);
            return true;
        }
    }

    private static final class Rotate extends Tile {
        Rotate() { super("rotate", R.string.t_rotate, R.drawable.k_rotate); }

        @Override void read(Context c, Now n) { both(n, Settings.System.getInt(c.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) != 0); }

        @Override boolean set(Context c, int goal, int way) {
            if (way == 0) {
                // locks in the position the screen has now
                if (goal == 0) system(c, Settings.System.USER_ROTATION, c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRotation());
                return system(c, Settings.System.ACCELEROMETER_ROTATION, goal);
            }
            return way == 1 && Shell.go("settings put system accelerometer_rotation " + goal);
        }

        @Override String[] pages() { return new String[] {"android.settings.AUTO_ROTATE_SETTINGS", Settings.ACTION_DISPLAY_SETTINGS}; }
    }

    private static final class Saver extends Tile {
        Saver() { super("saver", R.string.t_saver, R.drawable.k_saver); }

        @Override void read(Context c, Now n) { both(n, c.getSystemService(PowerManager.class).isPowerSaveMode()); }

        @Override boolean set(Context c, int goal, int way) {
            if (way == 0) return Shell.go("cmd power set-mode " + goal);
            if (way == 1) return Settings.Global.putInt(c.getContentResolver(), "low_power", goal);     // the phone watches this one
            Settings.Global.putInt(c.getContentResolver(), "low_power", 1 - goal);      // refused, for example while charging: nothing false may stay behind
            return false;
        }

        @Override String[] pages() { return new String[] {Settings.ACTION_BATTERY_SAVER_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY}; }
    }

    /** OnePlus's name for it. On a Samsung this is the eye comfort shield, whose setting only the shell may write. */
    private static final class Night extends Tile {
        private static final String THEIRS = "blue_light_filter", STOCK = "night_display_activated";

        private final Signals s;
        /** What the shell said last, and whether it is being asked. */
        private volatile boolean on, asking;

        Night(Signals s) {
            super("night", R.string.t_night, R.drawable.k_night_light);
            this.s = s;
        }

        @Override void read(Context c, Now n) {
            if (!SAMSUNG) {
                both(n, Settings.Secure.getInt(c.getContentResolver(), STOCK, 0) != 0);
                return;
            }
            try {
                both(n, Settings.System.getInt(c.getContentResolver(), THEIRS, 0) != 0);
            } catch (SecurityException e) {
                both(n, on);
                ask();
            }
        }

        /** Where an app may not read the setting, the shell can. It may take seconds to start, and nothing should wait for that. */
        private void ask() {
            if (asking || !Shell.ready()) return;
            asking = true;
            Shell.later(() -> {
                Shell.Result r = Shell.sh("settings get system " + THEIRS, 3);
                asking = false;
                if (r == null || r.out.trim().equals("1") == on) return;
                on = !on;
                s.changed();
            });
        }

        @Override boolean set(Context c, int goal, int way) {
            if (way != 0) return false;
            return SAMSUNG ? Shell.go("settings put system " + THEIRS + " " + goal) : Settings.Secure.putInt(c.getContentResolver(), STOCK, goal);
        }

        @Override String[] pages() { return SAMSUNG ? new String[] {Settings.ACTION_DISPLAY_SETTINGS} : new String[] {Settings.ACTION_NIGHT_DISPLAY_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS}; }
    }

    private static final class Dark extends Tile {
        /** The helper took the last request, so the phone knows what is wanted. */
        private volatile boolean taken;

        Dark() { super("dark", R.string.t_dark, R.drawable.k_dark); }

        /** From the system's own configuration: this app's views may be set to dark for good. */
        @Override void read(Context c, Now n) { both(n, (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES); }

        @Override boolean set(Context c, int goal, int way) {
            if (way == 0) return taken = Shell.dark(goal > 0);
            // battery saver can hold the screen dark whatever is asked; the other ways would only delete the schedule then
            if (taken && c.getSystemService(PowerManager.class).isPowerSaveMode()) return false;
            if (way == 1) return Shell.go("cmd uimode night " + word(goal, "yes", "no"));
            if (darkLocked()) return false;
            c.getSystemService(UiModeManager.class).setNightMode(goal > 0 ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_NO);
            return true;
        }

        @Override String[] pages() { return new String[] {"android.settings.DARK_THEME_SETTINGS", Settings.ACTION_DISPLAY_SETTINGS}; }
    }

    /** Most phones only let the shell switch dark mode, and say nothing when an app tries. */
    static boolean darkLocked() {
        int id = Resources.getSystem().getIdentifier("config_lockDayNightMode", "bool", "android");
        return id != 0 && Resources.getSystem().getBoolean(id);
    }

    private static final class Invert extends Tile {
        Invert() { super("invert", R.string.t_invert, R.drawable.k_invert); }

        @Override void read(Context c, Now n) { both(n, Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_DISPLAY_INVERSION_ENABLED, 0) != 0); }

        @Override boolean set(Context c, int goal, int way) {
            if (way == 0) return Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_DISPLAY_INVERSION_ENABLED, goal);
            return way == 1 && Shell.go("settings put secure " + Settings.Secure.ACCESSIBILITY_DISPLAY_INVERSION_ENABLED + " " + goal);
        }

        @Override String[] pages() { return new String[] {"android.settings.COLOR_INVERSION_SETTINGS", Settings.ACTION_ACCESSIBILITY_SETTINGS}; }
    }

    private static final class Sound extends Tile {
        private static final int[] ICON = {R.drawable.k_silence, R.drawable.k_vibrate, R.drawable.k_ring}, NAME = {R.string.t_silence, R.string.t_vibrate, R.string.t_ring};

        Sound() { super("sound", R.string.t_ring, R.drawable.k_ring); }

        @Override void read(Context c, Now n) {
            n.value = ringer(c);
            guess(n.value, n);
            n.label = c.getString(NAME[n.value]);
        }

        /** Silent needs the shell; without it the tile goes to and fro between ring and vibrate. */
        @Override int next() { return value <= 0 || value == 1 && !Shell.ready() ? 2 : value - 1; }

        @Override void guess(int goal, Now n) {
            n.state = goal > 0 ? ON : OFF;
            n.icon = ICON[goal];
        }

        @Override boolean set(Context c, int goal, int way) {
            if (way == 0) return Shell.go("cmd audio set-ringer-mode " + new String[] {"SILENT", "VIBRATE", "NORMAL"}[goal]);
            // this way silence would switch "do not disturb" on, and the other two would switch it off
            if (way != 1 || goal == 0 || quiet(c)) return false;
            c.getSystemService(AudioManager.class).setRingerMode(goal);
            return true;
        }

        @Override String[] pages() { return new String[] {Settings.ACTION_SOUND_SETTINGS}; }
    }

    /** 0 silent, 1 vibrate, 2 ring, also while "do not disturb" hides it. */
    static int ringer(Context c) {
        AudioManager a = c.getSystemService(AudioManager.class);
        int v;
        try {
            v = (int) AudioManager.class.getMethod("getRingerModeInternal").invoke(a);
        } catch (ReflectiveOperationException | RuntimeException e) {
            v = a.getRingerMode();
        }
        return Math.max(0, Math.min(2, v));
    }

    private static final class Dnd extends Tile {
        Dnd() { super("dnd", R.string.t_dnd, R.drawable.k_dnd); }

        @Override void read(Context c, Now n) { both(n, quiet(c)); }

        @Override boolean set(Context c, int goal, int way) {
            if (way == 0) {
                NoteService s = NoteService.running;
                if (s != null) s.requestInterruptionFilter(goal > 0 ? NotificationListenerService.INTERRUPTION_FILTER_PRIORITY : NotificationListenerService.INTERRUPTION_FILTER_ALL);
                else c.getSystemService(NotificationManager.class).setInterruptionFilter(goal > 0 ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL);
                return true;
            }
            return way == 1 && Shell.go("cmd notification set_dnd " + word(goal, "priority", "off"));
        }

        @Override String[] pages() { return new String[] {"android.settings.ZEN_MODE_SETTINGS", Settings.ACTION_SOUND_SETTINGS}; }
    }

    static boolean quiet(Context c) { return c.getSystemService(NotificationManager.class).getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL; }

    private static final class Location extends Tile {
        Location() { super("location", R.string.t_location, R.drawable.k_location); }

        @Override void read(Context c, Now n) { both(n, c.getSystemService(LocationManager.class).isLocationEnabled()); }

        @Override boolean set(Context c, int goal, int way) throws Exception {
            if (way == 0) {
                LocationManager.class.getMethod("setLocationEnabledForUser", boolean.class, UserHandle.class).invoke(c.getSystemService(LocationManager.class), goal > 0, Process.myUserHandle());
                return true;
            }
            return way == 1 && Shell.go("cmd location set-location-enabled " + word(goal, "true", "false"));
        }

        @Override String[] pages() { return new String[] {Settings.ACTION_LOCATION_SOURCE_SETTINGS}; }
    }

    // ---- tiles that start something

    private static final class Cast extends Tile {
        Cast() { super("cast", R.string.t_cast, R.drawable.k_cast); }

        @Override void read(Context c, Now n) { n.state = OFF; }

        @Override boolean press(DropService s) {
            return SAMSUNG && s.go(new Intent().setClassName("com.samsung.android.smartmirroring", "com.samsung.android.smartmirroring.CastingActivity")) || s.go(pages());
        }

        @Override String[] pages() { return new String[] {Settings.ACTION_CAST_SETTINGS, "android.settings.WIFI_DISPLAY_SETTINGS"}; }
    }

    private static final class Record extends Tile {
        Record() { super("record", R.string.t_record, R.drawable.k_record); }

        @Override void read(Context c, Now n) { n.state = OFF; }

        /** No app may start another maker's recorder directly, so the shell does it; without it the phone's own panel has the button. */
        @Override boolean press(DropService s) {
            String tile = SAMSUNG ? "com.samsung.android.app.smartcapture/com.samsung.android.app.screenrecorder.ScreenRecorderStarterActivity" : null;
            if (tile != null && Shell.ready()) {
                s.hide();
                Shell.later(() -> {
                    Shell.Result r = Shell.sh("am start -a com.samsung.android.app.screenrecorder.ACTION_START -n " + tile, 5);
                    if (r == null || r.code != 0 || r.out.contains("Error") || r.out.contains("Exception")) s.main(() -> s.theirs(true));
                });
            } else {
                s.theirs(true);
            }
            return true;
        }
    }

    /** The phone's own quick panel, for whatever is only there. */
    private static final class Theirs extends Tile {
        Theirs() { super("theirs", SAMSUNG ? R.string.t_theirs_samsung : R.string.t_theirs, R.drawable.t_panel); }

        @Override void read(Context c, Now n) { n.state = OFF; }

        @Override boolean press(DropService s) {
            s.theirs(true);
            return true;
        }
    }

    /** Power menu, screenshot, screen lock. */
    private static final class Do extends Tile {
        private final int action;

        Do(String id, int name, int icon, int action) {
            super(id, name, icon);
            this.action = action;
        }

        @Override void read(Context c, Now n) { n.state = OFF; }

        @Override boolean press(DropService s) {
            s.after(action);
            return true;
        }
    }
}
