package app.cyberdrop;

import android.app.AlarmManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.location.LocationManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.nfc.NfcAdapter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.telephony.SignalStrength;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.text.format.DateFormat;
import android.util.Log;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads what the phone is doing, for the clock row and the tiles, and reports changes while the panel is open. */
final class Signals {
    interface Host {
        /** Something changed; may come from any thread and often. */
        void changed();
        void brightness();
    }

    private static final int[] BARS = {R.drawable.k_signal_0, R.drawable.k_signal_1, R.drawable.k_signal_2, R.drawable.k_signal_3, R.drawable.k_signal_4};
    private static final Pattern NAME = Pattern.compile("SSID: \"(.*?)\",? BSSID|connected to \"(.*)\"");
    private static final String[] WATCHED = {Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_BATTERY_CHANGED, Intent.ACTION_CONFIGURATION_CHANGED,
            Intent.ACTION_AIRPLANE_MODE_CHANGED, WifiManager.WIFI_STATE_CHANGED_ACTION, WifiManager.NETWORK_STATE_CHANGED_ACTION, WifiManager.RSSI_CHANGED_ACTION, "android.net.wifi.WIFI_AP_STATE_CHANGED",
            BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED, NfcAdapter.ACTION_ADAPTER_STATE_CHANGED, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
            LocationManager.MODE_CHANGED_ACTION, AudioManager.RINGER_MODE_CHANGED_ACTION, "android.media.INTERNAL_RINGER_MODE_CHANGED_ACTION", AudioManager.ACTION_HEADSET_PLUG,
            "android.app.action.INTERRUPTION_FILTER_CHANGED", ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED, AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
            "android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED", "android.intent.action.SIM_STATE_CHANGED"};

    private final Context c;
    private final Handler main;
    private final Host host;
    private final ConnectivityManager net;
    private final Set<Network> vpns = ConcurrentHashMap.newKeySet();
    /** -1 cannot be used, 0 off, 1 on. */
    volatile int torch = -1;
    volatile String torchId;
    /** The Wi-Fi network leads to the internet. */
    volatile boolean wifiGood = true;
    private volatile Network wifi, namedNet;
    private volatile String name;
    private volatile boolean asking;
    private boolean watching;

    Signals(Context c, Handler main, Host host) {
        this.c = c;
        this.main = main;
        this.host = host;
        net = c.getSystemService(ConnectivityManager.class);
    }

    // ---- what is followed all the time, because it cannot be asked for later

    /** Worker thread: finding the torch takes a moment. */
    void start() {
        CameraManager m = c.getSystemService(CameraManager.class);
        try {
            for (String id : m.getCameraIdList()) {
                CameraCharacteristics x = m.getCameraCharacteristics(id);
                Integer side = x.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(x.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)) && side != null && side == CameraCharacteristics.LENS_FACING_BACK) {
                    torchId = id;
                    break;
                }
            }
            if (torchId != null) m.registerTorchCallback(light, main);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w("CyberDrop", "no torch", e);
        }
        try {
            net.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_VPN).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).setIncludeOtherUidNetworks(true).build(), tunnel);
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "VPN state unknown", e);
        }
    }

    void stop() {
        watch(false);
        try {
            c.getSystemService(CameraManager.class).unregisterTorchCallback(light);
        } catch (RuntimeException e) { /* was not registered */ }
        try {
            net.unregisterNetworkCallback(tunnel);
        } catch (RuntimeException e) { /* was not registered */ }
    }

    private final CameraManager.TorchCallback light = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean on) { set(id, on ? 1 : 0); }
        @Override public void onTorchModeUnavailable(String id) { set(id, -1); }

        private void set(String id, int v) {
            if (!id.equals(torchId)) return;
            torch = v;
            host.changed();
        }
    };

    private final ConnectivityManager.NetworkCallback tunnel = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { if (vpns.add(n)) host.changed(); }
        @Override public void onLost(Network n) { if (vpns.remove(n)) host.changed(); }
    };

    boolean vpn() { return !vpns.isEmpty(); }

    // ---- what is only followed while the panel is open. Main thread.

    private static final class Phone extends TelephonyCallback implements TelephonyCallback.SignalStrengthsListener {
        private final Host host;

        Phone(Host host) { this.host = host; }
        @Override public void onSignalStrengthsChanged(SignalStrength s) { host.changed(); }
    }

    private Phone phone;

    private final BroadcastReceiver news = new BroadcastReceiver() {
        @Override public void onReceive(Context x, Intent i) { host.changed(); }
    };
    private ContentObserver settings;
    private final ConnectivityManager.NetworkCallback nets = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities x) { host.changed(); }
        @Override public void onLost(Network n) { host.changed(); }
    };
    private final DisplayManager.DisplayListener screen = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) { if (id == 0) host.brightness(); }
    };

    void watch(boolean on) {
        if (on == watching) return;
        watching = on;
        DisplayManager displays = c.getSystemService(DisplayManager.class);
        TelephonyManager tel = c.getSystemService(TelephonyManager.class);
        if (settings == null) settings = new ContentObserver(main) {
            @Override public void onChange(boolean self) {
                host.changed();
                host.brightness();
            }
        };
        if (!on) {
            for (Runnable r : new Runnable[] {() -> c.unregisterReceiver(news), () -> c.getContentResolver().unregisterContentObserver(settings), () -> net.unregisterNetworkCallback(nets),
                    () -> displays.unregisterDisplayListener(screen), () -> { if (phone != null) tel.unregisterTelephonyCallback(phone); }}) quietly(r);
            phone = null;
            return;
        }
        IntentFilter f = new IntentFilter();
        for (String a : WATCHED) f.addAction(a);
        // these come from the system only, and some are sent by its other parts, so the receiver has to be open
        quietly(() -> c.registerReceiver(news, f, Context.RECEIVER_EXPORTED));
        for (android.net.Uri u : new android.net.Uri[] {Settings.System.CONTENT_URI, Settings.Secure.CONTENT_URI, Settings.Global.CONTENT_URI}) quietly(() -> c.getContentResolver().registerContentObserver(u, true, settings));
        quietly(() -> net.registerNetworkCallback(new NetworkRequest.Builder().build(), nets));
        quietly(() -> {
            try {       // brightness has an event of its own, which plain listeners do not get
                DisplayManager.class.getMethod("registerDisplayListener", java.util.concurrent.Executor.class, long.class, DisplayManager.DisplayListener.class).invoke(displays, c.getMainExecutor(), 32L, screen);
            } catch (ReflectiveOperationException e) {
                displays.registerDisplayListener(screen, main);
            }
        });
        phone = new Phone(host);
        quietly(() -> tel.registerTelephonyCallback(c.getMainExecutor(), phone));
    }

    private static void quietly(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "one source of news is missing", e);
        }
    }

    // ---- reading, worker thread

    /** Clock and date alone; quick enough for the main thread. */
    static void time(Context c, StatusInfo s) {
        Date now = new Date();
        Locale l = c.getResources().getConfiguration().getLocales().get(0);
        s.clock = DateFormat.format(DateFormat.is24HourFormat(c) ? "HH:mm" : "h:mm", now).toString();
        s.date = new java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(l, "EEEMMMd"), l).format(now);
    }

    StatusInfo read() {
        StatusInfo s = new StatusInfo();
        time(c, s);
        quietly(() -> battery(s));
        List<Integer> icons = new ArrayList<>();
        quietly(() -> { if (NfcAdapter.getDefaultAdapter(c) != null && Tiles.nfcOn(NfcAdapter.getDefaultAdapter(c))) icons.add(R.drawable.k_st_nfc); });
        quietly(() -> {
            BluetoothManager b = c.getSystemService(BluetoothManager.class);
            if (b != null && b.getAdapter() != null && b.getAdapter().isEnabled() && Tiles.connection(b.getAdapter()) == BluetoothAdapter.STATE_CONNECTED) icons.add(R.drawable.k_st_bluetooth);
        });
        quietly(() -> { if (c.getSystemService(AlarmManager.class).getNextAlarmClock() != null) icons.add(R.drawable.k_st_alarm); });
        quietly(() -> { if (Tiles.quiet(c)) icons.add(R.drawable.k_st_dnd); });
        quietly(() -> {
            int r = Tiles.ringer(c);
            if (r < 2) icons.add(r == 1 ? R.drawable.k_st_vibrate : R.drawable.k_st_silent);
        });
        quietly(() -> { if (headset()) icons.add(R.drawable.k_st_headset); });
        if (vpn()) icons.add(R.drawable.k_st_vpn);
        quietly(() -> { if (net.getRestrictBackgroundStatus() != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED) icons.add(R.drawable.k_st_data_saver); });
        quietly(() -> { if (Tiles.hotspotOn(c)) icons.add(R.drawable.k_st_hotspot); });
        quietly(() -> networks(icons));
        quietly(() -> phone(s, icons));
        s.icons = new int[icons.size()];
        for (int i = 0; i < s.icons.length; i++) s.icons[i] = icons.get(i);
        return s;
    }

    private void battery(StatusInfo s) {
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            s.battery = Math.round(100f * b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)));
            s.charging = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        }
        s.saver = c.getSystemService(PowerManager.class).isPowerSaveMode();
    }

    private boolean headset() {
        for (AudioDeviceInfo d : c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_USB_HEADSET) return true;
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private void networks(List<Integer> icons) {
        Network w = null;
        boolean good = false;
        for (Network n : net.getAllNetworks()) {
            NetworkCapabilities x = net.getNetworkCapabilities(n);
            if (x == null || !x.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || x.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            w = n;
            good = x.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }
        wifi = w;
        wifiGood = good;
        if (w == null) return;
        WifiInfo i = c.getSystemService(WifiManager.class).getConnectionInfo();
        if (i != null) icons.add(Tiles.wifiIcon(i.getRssi(), good));
        askName(w);
    }

    /** An app without the location right does not learn the network's name; the shell does. Asked once per connection. */
    private void askName(Network w) {
        if (w.equals(namedNet) || asking || !Shell.ready()) return;
        asking = true;
        Shell.later(() -> {
            Shell.Result r = Shell.sh("cmd wifi status", 4);
            asking = false;
            if (r == null) return;
            Matcher m = NAME.matcher(r.out);
            name = m.find() ? m.group(1) != null ? m.group(1) : m.group(2) : null;
            namedNet = w;
            host.changed();
        });
    }

    /** Something was learned that a tile shows. */
    void changed() { host.changed(); }

    CharSequence wifiName() { return wifi != null && wifi.equals(namedNet) ? name : null; }

    private void phone(StatusInfo s, List<Integer> icons) {
        TelephonyManager t = c.getSystemService(TelephonyManager.class);
        boolean flying = Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        int sub = SubscriptionManager.getDefaultDataSubscriptionId();
        if (sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) t = t.createForSubscriptionId(sub);
        if (flying) {
            icons.add(R.drawable.k_st_airplane);
        } else if (t.getSimState() == TelephonyManager.SIM_STATE_ABSENT) {
            icons.add(R.drawable.k_st_no_sim);
        } else {
            List<SubscriptionInfo> all = Tiles.sims(c);
            if (all.size() < 2) icons.add(bars(t));
            else for (SubscriptionInfo i : all) icons.add(bars(t.createForSubscriptionId(i.getSubscriptionId())));
        }
        String n = t.getNetworkOperatorName();
        s.carrier = n != null && !n.isEmpty() ? n : flying ? c.getString(R.string.t_airplane) : c.getString(R.string.no_service);
    }

    private static int bars(TelephonyManager t) {
        SignalStrength g = t.getSignalStrength();
        return BARS[g == null ? 0 : Math.max(0, Math.min(4, g.getLevel()))];
    }
}
