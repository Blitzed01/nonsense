package app.cyberdrop;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * The way to the phone's shell, through Shizuku. Some switches are only open to the shell; without Shizuku everything else goes on
 * working. What runs commands blocks and does not belong on the main thread.
 */
final class Shell {
    static final class Result {
        final int code;
        final String out;

        Result(int code, String out) {
            this.code = code;
            this.out = out;
        }
    }

    /** Not installed, not started, this app not allowed yet, ready. */
    static final int NO_APP = 0, SILENT = 1, CLOSED = 2, READY = 3;
    private static final int PATIENCE = 8;         // seconds

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService line = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "shell");
        t.setDaemon(true);
        return t;
    });
    private static Context app;
    private static volatile Runnable changed = () -> {};
    private static CompletableFuture<IBinder> service;          // guarded by Shell.class
    /** The helper did not start: use the simpler way until then. */
    private static volatile long without;
    private static volatile long fetched = -60000;

    private Shell() {}

    /** Once, when the process starts. */
    static void init(Context c) {
        app = c;
        try {
            Shizuku.addBinderReceivedListenerSticky(() -> {
                Trail.add("shizuku: connected");
                without = 0;
                changed.run();
            });
            Shizuku.addBinderDeadListener(() -> {
                Trail.add("shizuku: gone");
                drop();
                changed.run();
            });
            Shizuku.addRequestPermissionResultListener((code, result) -> {
                without = 0;
                changed.run();
            });
        } catch (RuntimeException e) {
            Log.w("CyberDrop", "Shizuku", e);
        }
        wake();
    }

    /** Who wants to know when Shizuku comes, goes or gives its answer; called on the main thread. */
    static void onChange(Runnable r) { changed = r; }

    // ---- state

    /** The app that owns Shizuku's permission; that finds its offshoots with other names, too. Null when there is none. */
    static String manager() {
        try {
            return app.getPackageManager().getPermissionInfo("moe.shizuku.manager.permission.API_V23", 0).packageName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    static int state() {
        try {
            // first: the other answers are remembered and outlive a server that has stopped
            if (Shizuku.pingBinder()) return Shizuku.isPreV11() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ? CLOSED : READY;
        } catch (RuntimeException e) { /* it stopped just now */ }
        return manager() == null ? NO_APP : SILENT;
    }

    static boolean ready() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Shows Shizuku's question. The answer comes through onChange, or never if the owner walks away. */
    static void ask() {
        later(() -> {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) Shizuku.requestPermission(1);
        });
    }

    /**
     * Looks for a Shizuku that was started in the meantime. On Android 17 it does not report to apps that are already running,
     * so this asks its app, the way Shizuku's own command line tool does. Cheap; call it whenever it might matter.
     */
    static void wake() {
        long now = SystemClock.uptimeMillis();
        if (now - fetched < 10000) return;
        fetched = now;
        later(() -> fetch(0));
    }

    private static void fetch(int attempt) {
        String m = attempt > 4 || Shizuku.pingBinder() ? null : manager();
        if (m == null) return;
        Binder answer = new Binder() {
            @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws android.os.RemoteException {
                if (code != 1) return super.onTransact(code, in, out, flags);
                IBinder b = in.readStrongBinder();          // null: the server is off, or its app was only just woken
                if (b != null) later(() -> Shizuku.onBinderReceived(b, app.getPackageName()));
                else main.postDelayed(() -> later(() -> fetch(attempt + 1)), 1000);
                return true;
            }
        };
        Bundle data = new Bundle();
        data.putBinder("binder", answer);
        app.sendBroadcast(new Intent("rikka.shizuku.intent.action.REQUEST_BINDER").setPackage(m).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES).putExtra("data", data));
    }

    /** Starts the helper ahead of the first tap. */
    static void warm() { later(() -> { if (ready() && SystemClock.elapsedRealtime() >= without) helper(); }); }

    // ---- work

    /** Runs something in the background; an error there is noted and does no harm. */
    static void later(Runnable r) {
        line.execute(() -> {
            try {
                r.run();
            } catch (Throwable e) {
                Log.w("CyberDrop", "shell work", e);
            }
        });
    }

    /** Runs one command; true when the phone reported success. */
    static boolean go(String command) {
        Result r = sh(command, PATIENCE);
        if (r == null) return false;
        if (r.code != 0) Trail.add(command + " -> " + r.code + " " + r.out.trim());
        return r.code == 0;
    }

    /** Runs a script and returns what it printed; null when there is no shell. */
    static Result sh(String script, int seconds) {
        return call(ShellService.RUN, in -> {
            in.writeString(script);
            in.writeInt(seconds);
        }, () -> simple(script, seconds));
    }

    static boolean hotspot(boolean on) { return helped(ShellService.HOTSPOT, on ? 1 : 0); }
    static boolean dataSim(int subscription) { return helped(ShellService.DATA_SIM, subscription); }
    static boolean dark(boolean on) { return helped(ShellService.DARK, on ? 1 : 0); }

    /**
     * For an extra that needs what no command does: runs the static method "String shell(Context, String)" of one of its own classes in the helper's
     * process, with the rights of the phone's shell and its context. Blocks, so not on the main thread. What it returned; null when there is no helper or it failed.
     */
    static String own(Class<?> c, String what) {
        Result r = call(ShellService.OWN, in -> {
            in.writeString(c.getName());
            in.writeString(what);
        }, () -> null);
        if (r != null && r.code != 0) Trail.add("helper " + c.getSimpleName() + " -> " + r.out.trim());
        return r == null || r.code != 0 ? null : r.out;
    }

    private static boolean helped(int what, int value) {
        Result r = call(what, in -> in.writeInt(value), () -> null);
        if (r != null && r.code != 0) Trail.add("helper " + what + " -> " + r.code + " " + r.out.trim());
        return r != null && r.code == 0;
    }

    private interface Fill { void in(Parcel p); }
    private interface Or { Result get() throws Exception; }

    private static Result call(int what, Fill fill, Or or) {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IllegalStateException("not on the main thread");
        for (int i = 0; i < 2 && ready(); i++) {
            Parcel in = Parcel.obtain(), out = Parcel.obtain();
            try {
                if (SystemClock.elapsedRealtime() < without) return or.get();
                IBinder b = helper().get();
                fill.in(in);
                if (!b.transact(what, in, out, 0)) return null;
                return new Result(out.readInt(), out.readString());
            } catch (ExecutionException e) {        // it did not start
                Trail.add("shizuku: no helper, " + e.getCause());
                without = SystemClock.elapsedRealtime() + 60000;
            } catch (Exception e) {                 // it was ended while working: start it again
                Trail.add("shizuku: " + e);
                drop();
            } finally {
                in.recycle();
                out.recycle();
            }
        }
        return null;
    }

    // ---- the helper that Shizuku runs for this app

    private static synchronized CompletableFuture<IBinder> helper() {
        if (service != null && (!service.isDone() || !service.isCompletedExceptionally() && service.join().isBinderAlive())) return service;
        CompletableFuture<IBinder> f = service = new CompletableFuture<>();
        f.orTimeout(PATIENCE, TimeUnit.SECONDS);    // Shizuku does not say when a start failed
        bind(f);
        return f;
    }

    private static synchronized void drop() { if (service != null && service.isDone()) service = null; }

    /** By way of the main thread: after a helper has died, the library first tidies up there. */
    private static void bind(CompletableFuture<IBinder> f) {
        main.post(() -> later(() -> {
            try {
                long installed = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).lastUpdateTime;
                Shizuku.bindUserService(new Shizuku.UserServiceArgs(new ComponentName(app, ShellService.class)).processNameSuffix("shell").tag("shell").daemon(false).version((int) (installed / 1000)), connection);
            } catch (Throwable e) {
                f.completeExceptionally(e);
            }
        }));
    }

    private static final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            boolean late;
            synchronized (Shell.class) {
                late = service == null || service.isDone();
                if (late) service = new CompletableFuture<>();
                service.complete(b);
            }
            without = 0;
            if (late) Extras.helper();          // nobody waits for it any more, so what they wanted is still to be done
        }

        /** The library forgets this connection right after this call, so a start that is under way has to be asked for again. */
        @Override public void onServiceDisconnected(ComponentName n) {
            synchronized (Shell.class) {
                if (service != null && !service.isDone()) bind(service);
                else service = null;
            }
        }
    };

    /** Without the helper: one process per command. */
    private static Result simple(String script, int seconds) throws Exception {
        IRemoteProcess p = IShizukuService.Stub.asInterface(Shizuku.getBinder()).newProcess(new String[] {"sh", "-c", "exec 2>&1 </dev/null; " + script}, null, null);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        Thread reader = ShellService.collect(new ParcelFileDescriptor.AutoCloseInputStream(p.getInputStream()), all);
        int code = p.waitForTimeout(seconds * 1000L, "MILLISECONDS") ? p.exitValue() : 124;
        reader.join(400);
        p.destroy();
        synchronized (all) { return new Result(code, all.toString()); }
    }
}
