package app.simple.inure.zinure.rish;

import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.system.Os;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import dalvik.system.BaseDexClassLoader;

/**
 * Zinure: starts rish (the Shizuku shell) without asking the Shizuku app.
 * <p>
 * Shizuku's own loader (rish_shizuku.dex) sends a broadcast to the Shizuku app
 * and waits 5 seconds for the Shizuku connection (binder). Phones that freeze
 * background apps (Vivo, iQOO, Xiaomi...) block that broadcast, and rish stops
 * with "Request timeout". This loader asks Zinure instead: Zinure is on screen
 * while its terminal is open, already holds the Shizuku connection and answers
 * through {@link ShizukuBinderReceiver}. The rest is the same as Shizuku's
 * loader: the shell code is loaded from the installed Shizuku app.
 * <p>
 * Runs in its own process, started from the terminal:
 * {@code app_process -Djava.class.path=<Zinure APK> /system/bin app.simple.inure.zinure.rish.ZinureRishLoader}
 * Based on rikka.shizuku.shell.ShizukuShellLoader (Shizuku, Apache License 2.0).
 * Only framework classes are used here, through reflection for hidden ones.
 */
public final class ZinureRishLoader {

    /** Action of the request; only Zinure's own (not exported) receiver gets it. */
    public static final String ACTION = "app.zinure.intent.action.REQUEST_SHIZUKU_BINDER";

    /**
     * The shell entry point: Shizuku's own name first, then Shizuku+'s
     * (af.shizuku.plus.api keeps it in af.shizuku.manager.shell; only its
     * newer versions also have the old name).
     */
    static final String[] SHELL_CLASSES = {"moe.shizuku.manager.shell.Shell", "af.shizuku.manager.shell.Shell"};

    /** Exit codes read by $HOME/zinure-rish: these mean "try Shizuku's own rish". */
    public static final int EXIT_REQUEST_FAILED = 90;
    public static final int EXIT_TIMEOUT = 91;
    /** Exit codes for problems Shizuku's own rish could not solve either. */
    public static final int EXIT_SERVER_NOT_RUNNING = 92;
    public static final int EXIT_NO_SHIZUKU_APP = 93;
    public static final int EXIT_SHELL_FAILED = 94;

    private static String[] args;
    private static String packageName;
    private static Handler handler;

    private static final Binder receiverBinder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == 1) {
                IBinder binder = data.readStrongBinder();
                String sourceDirs = data.readString();
                handler.post(() -> onBinderReceived(binder, sourceDirs));
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    private ZinureRishLoader() {
    }

    public static void main(String[] args) {
        ZinureRishLoader.args = args;
        packageName = System.getenv("RISH_APPLICATION_ID");
        if (packageName == null || packageName.isEmpty()) {
            abort("[Zinure] RISH_APPLICATION_ID is not set", EXIT_REQUEST_FAILED);
        }

        if (Looper.getMainLooper() == null) {
            Looper.prepareMainLooper();
        }
        handler = new Handler(Looper.getMainLooper());

        try {
            requestBinder();
        } catch (Throwable tr) {
            Throwable cause = tr instanceof InvocationTargetException && tr.getCause() != null ? tr.getCause() : tr;
            abort("[Zinure] could not ask Zinure for the Shizuku connection: " + cause, EXIT_REQUEST_FAILED);
        }

        handler.postDelayed(() -> abort("[Zinure] Zinure did not answer in 5 seconds", EXIT_TIMEOUT), 5000);
        Looper.loop();
        System.exit(0);
    }

    private static void requestBinder() throws Exception {
        Bundle data = new Bundle();
        data.putBinder("binder", receiverBinder);
        Intent intent = new Intent(ACTION)
                .setPackage(packageName)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra("data", data);

        IBinder amBinder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "activity");
        Object am = Class.forName(Build.VERSION.SDK_INT >= 26 ? "android.app.IActivityManager$Stub" : "android.app.ActivityManagerNative")
                .getMethod("asInterface", IBinder.class).invoke(null, amBinder);

        Method broadcast = findBroadcastIntent(am.getClass());
        if (broadcast == null) {
            throw new NoSuchMethodException("IActivityManager.broadcastIntent");
        }
        broadcast.invoke(am, broadcastArgs(broadcast.getParameterTypes(), intent, Os.getuid() / 100000));
    }

    /**
     * The 13-argument broadcastIntent that Shizuku's loader uses (present from
     * Android 6 to 16): (caller, intent, resolvedType, resultTo, resultCode,
     * resultData, map, requiredPermissions, appOp, options, serialized, sticky, userId).
     */
    static Method findBroadcastIntent(Class<?> cls) {
        for (Method m : cls.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getName().equals("broadcastIntent") && p.length == 13 && p[1] == Intent.class) {
                return m;
            }
        }
        return null;
    }

    /** Arguments for {@link #findBroadcastIntent}, the same values as Shizuku's loader except the user. */
    static Object[] broadcastArgs(Class<?>[] types, Intent intent, int userId) {
        Object[] a = new Object[types.length];
        a[1] = intent;
        a[4] = 0;      // resultCode
        a[8] = -1;     // appOp: none
        a[10] = true;  // serialized
        a[11] = false; // sticky
        a[12] = userId;
        return a;
    }

    private static void onBinderReceived(IBinder binder, String sourceDirs) {
        if (binder == null) {
            abort("Server is not running", EXIT_SERVER_NOT_RUNNING);
        }
        if (sourceDirs == null || sourceDirs.isEmpty()) {
            abort("[Zinure] the Shizuku app was not found", EXIT_NO_SHIZUKU_APP);
        }

        String systemLibs = System.getProperty("java.library.path");
        String isa = instructionSet();
        Throwable last = null;
        // Several candidates (Shizuku, Shizuku+, a fork): use the first that has the shell.
        for (String sourceDir : sourceDirs.split(":")) {
            if (sourceDir.isEmpty() || !new File(sourceDir).canRead()) {
                continue;
            }
            String base = sourceDir.substring(0, sourceDir.lastIndexOf('/'));
            String libs = base + "/lib/" + isa + (systemLibs != null && !systemLibs.isEmpty() ? File.pathSeparator + systemLibs : "");
            Class<?> shell = null;
            ClassLoader loader = new BaseDexClassLoader(sourceDir, null, libs, isolatedParent());
            for (String name : SHELL_CLASSES) {
                try {
                    shell = loader.loadClass(name);
                    break;
                } catch (Throwable tr) {
                    last = tr;
                }
            }
            if (shell == null) {
                continue;
            }
            try {
                shell.getDeclaredMethod("main", String[].class, String.class, IBinder.class, Handler.class)
                        .invoke(null, args, packageName, binder, handler);
                return;
            } catch (Throwable tr) {
                Throwable cause = tr instanceof InvocationTargetException && tr.getCause() != null ? tr.getCause() : tr;
                cause.printStackTrace(System.err);
                abort("[Zinure] the Shizuku shell could not start", EXIT_SHELL_FAILED);
            }
        }
        if (last != null) {
            System.err.println(last);
        }
        abort("Class not found\nMake sure you have Shizuku v12.0.0 or above installed", EXIT_NO_SHIZUKU_APP);
    }

    /**
     * Parent for the Shizuku app's class loader: Android's own classes only.
     *
     * Shizuku's loader runs with a tiny dex as its class path, so the system
     * class loader holds nothing but the loader. Ours runs with Zinure's APK,
     * which carries its own copies of the Shizuku API, Material, AndroidX…;
     * with the system class loader as parent those copies win over the Shizuku
     * app's (parent first), and Shizuku+, whose libraries are shrunk and
     * renamed, fails with "VerifyError: … CarouselLayoutManager not instance of …".
     */
    static ClassLoader isolatedParent() {
        ClassLoader boot = ClassLoader.getSystemClassLoader().getParent();
        if (boot == null) {
            boot = Object.class.getClassLoader();   // BootClassLoader on Android
        }
        return boot != null ? boot : ClassLoader.getSystemClassLoader();
    }

    private static String instructionSet() {
        try {
            Object runtime = Class.forName("dalvik.system.VMRuntime").getMethod("getRuntime").invoke(null);
            return (String) runtime.getClass().getMethod("vmInstructionSet").invoke(runtime);
        } catch (Throwable ignored) {
            String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "arm64-v8a";
            if (abi.startsWith("arm64")) return "arm64";
            if (abi.startsWith("armeabi")) return "arm";
            return abi.replace('-', '_');
        }
    }

    private static void abort(String message, int code) {
        System.err.println(message);
        System.err.flush();
        System.exit(code);
    }
}
