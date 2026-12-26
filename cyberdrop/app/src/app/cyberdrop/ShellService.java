package app.cyberdrop;

import android.app.UiModeManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Binder;
import android.os.Parcel;
import android.system.Os;
import android.system.OsConstants;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The helper Shizuku starts in a process of its own, with the rights of the phone's shell. It answers this app only and does five
 * things: run a command, switch the hotspot, choose the SIM card for data, switch dark mode without losing its schedule, and what
 * an extra brings along itself (see Shell.own). The last four have no command. Nothing of the app itself exists in that process.
 */
public final class ShellService extends Binder {
    static final String NAME = "app.cyberdrop.ShellService";
    static final int RUN = FIRST_CALL_TRANSACTION, HOTSPOT = RUN + 1, DATA_SIM = RUN + 2, DARK = RUN + 3, OWN = RUN + 4;
    /** Shizuku's own number for "end now". */
    private static final int DESTROY = 16777115;
    /** What a reply may carry; the phone's limit for one message is 1 MB for all together. */
    private static final int MOST = 200 * 1024;

    private final Context context;
    private final int owner;
    private Context shell;

    public ShellService(Context c) {
        super(NAME);        // Shizuku asks for this name before it ends the helper
        context = c;
        owner = c.getApplicationInfo().uid;
    }

    @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
        int from = getCallingUid();
        if (from != owner && from != 2000 && from != 0) return false;
        if (code == DESTROY) System.exit(0);
        if (code < RUN || code > OWN) return false;
        int result = 0;
        String said = "";
        long id = clearCallingIdentity();
        try {
            if (code == RUN) {
                String script = in.readString();
                Shell.Result r = exec(in.readInt() * 1000L, "sh", "-c", script);
                result = r.code;
                said = r.out;
            } else if (code == HOTSPOT) {
                result = hotspot(in.readInt() == 1);
                if (result != 0) said = "tethering error " + result;
            } else if (code == DATA_SIM) {
                dataSim(in.readInt());
            } else if (code == OWN) {
                Method m = Class.forName(in.readString()).getDeclaredMethod("shell", Context.class, String.class);
                said = String.valueOf(m.invoke(null, shell(), in.readString()));
            } else {
                Object done = UiModeManager.class.getMethod("setNightModeActivated", boolean.class).invoke(shell().getSystemService(UiModeManager.class), in.readInt() == 1);
                result = Boolean.TRUE.equals(done) ? 0 : 1;
            }
        } catch (Throwable e) {         // an error that leaves this method would end the process
            StringWriter w = new StringWriter();
            (e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e).printStackTrace(new PrintWriter(w));
            result = -1;
            said = w.toString();
        } finally {
            restoreCallingIdentity(id);
        }
        out.writeInt(result);
        out.writeString(said);
        return true;
    }

    // ---- commands

    /** Runs a program and collects what it prints. Never hangs: 124 means it took too long, 127 that it did not start. */
    static Shell.Result exec(long ms, String... command) {
        java.lang.Process p;
        try {
            p = new ProcessBuilder(command).redirectErrorStream(true).redirectInput(new java.io.File("/dev/null")).start();
        } catch (IOException | RuntimeException e) {
            return new Shell.Result(127, e.toString());
        }
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        Thread reader = collect(p.getInputStream(), all);
        FutureTask<Integer> end = new FutureTask<>(p::waitFor);
        thread(end);
        int code;
        try {
            code = end.get(ms, TimeUnit.MILLISECONDS);
        } catch (Exception late) {
            code = 124;
            try {       // Android's own "destroy" only asks politely
                Matcher m = Pattern.compile("pid=(\\d+)").matcher(p.toString());
                if (m.find()) Os.kill(Integer.parseInt(m.group(1)), OsConstants.SIGKILL);
            } catch (Exception e) { /* gone already */ }
        }
        try {
            reader.join(400);           // something started in the background may keep the pipe open
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        p.destroy();
        synchronized (all) { return new Shell.Result(code, all.toString()); }
    }

    /** Reads to the end, so the program can never block, but keeps only the first part. */
    static Thread collect(InputStream from, ByteArrayOutputStream to) {
        return thread(() -> {
            byte[] b = new byte[16384];
            try (InputStream s = from) {
                for (int n; (n = s.read(b)) >= 0; ) synchronized (to) { to.write(b, 0, Math.max(0, Math.min(n, MOST - to.size()))); }
            } catch (IOException e) { /* closed */ }
        });
    }

    private static Thread thread(Runnable r) {
        Thread t = new Thread(r, "sh");
        t.setDaemon(true);
        t.start();
        return t;
    }

    // ---- what has no command

    /** A context that really belongs to the shell: the phone compares the name in it with the caller. */
    private Context shell() throws Exception {
        if (shell != null) return shell;
        Class<?> thread = Class.forName("android.app.ActivityThread");
        try {
            thread.getMethod("initializeMainlineModules").invoke(null);
        } catch (ReflectiveOperationException e) { /* already done */ }
        Context p = context.createPackageContext("com.android.shell", 0);
        while (p instanceof ContextWrapper) p = ((ContextWrapper) p).getBaseContext();
        Class<?> impl = Class.forName("android.app.ContextImpl");
        Field info = impl.getDeclaredField("mPackageInfo");
        info.setAccessible(true);
        Method make = impl.getDeclaredMethod("createAppContext", thread, Class.forName("android.app.LoadedApk"));
        make.setAccessible(true);
        return shell = (Context) make.invoke(null, thread.getMethod("currentActivityThread").invoke(null), info.get(p));
    }

    /** 0 when done, otherwise the phone's error number. */
    private int hotspot(boolean on) throws Exception {
        Object m = shell().getSystemService("tethering");
        Class<?> manager = Class.forName("android.net.TetheringManager");
        if (!on) {
            manager.getMethod("stopTethering", int.class).invoke(m, 0);
            return 0;
        }
        Class<?> builder = Class.forName("android.net.TetheringManager$TetheringRequest$Builder"), callback = Class.forName("android.net.TetheringManager$StartTetheringCallback");
        Object request = builder.getMethod("build").invoke(builder.getConstructor(int.class).newInstance(0));
        CountDownLatch done = new CountDownLatch(1);
        int[] error = {0};
        Object answer = Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[] {callback}, (p, method, a) -> {
            switch (method.getName()) {
                case "onTetheringFailed":
                    error[0] = a != null && a.length > 0 ? (int) a[0] : -1;
                    done.countDown();
                    return null;
                case "onTetheringStarted": done.countDown(); return null;
                case "hashCode": return System.identityHashCode(p);
                case "equals": return p == a[0];
                case "toString": return "callback";
                default: return null;
            }
        });
        Executor direct = Runnable::run;
        manager.getMethod("startTethering", request.getClass(), Executor.class, callback).invoke(m, request, direct, answer);
        done.await(12, TimeUnit.SECONDS);
        return error[0];
    }

    /** The phone switches data off on the card that loses it, so the new one needs it switched on; but only if it was on. */
    private synchronized void dataSim(int id) throws Exception {
        TelephonyManager t = shell().getSystemService(TelephonyManager.class);
        int old = SubscriptionManager.getDefaultDataSubscriptionId();
        boolean on = old < 0 || t.createForSubscriptionId(old).isDataEnabled();
        SubscriptionManager.class.getMethod("setDefaultDataSubId", int.class).invoke(shell().getSystemService(SubscriptionManager.class), id);
        if (on) TelephonyManager.class.getMethod("setDataEnabledForReason", int.class, boolean.class).invoke(t.createForSubscriptionId(id), 0, true);
    }
}
