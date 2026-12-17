/*
 * Copyright (C) 2007 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.simple.inure.terminal;

import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;

import androidx.annotation.NonNull;
import app.simple.inure.BuildConfig;
import app.simple.inure.preferences.DevelopmentPreferences;
import app.simple.inure.preferences.ShellPreferences;
import app.simple.inure.shizuku.ShizukuUtils;
import app.simple.inure.terminal.compat.FileCompat;
import app.simple.inure.terminal.util.TermSettings;
import rikka.shizuku.Shizuku;

/**
 * A terminal session, controlling the process attached to the session (usually
 * a shell). It keeps track of process PID and destroys it's process group
 * upon stopping.
 */
public class ShellTermSession extends GenericTermSession {
    private final Thread watcherThread;
    private final String initialCommand;
    private final Handler msgHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(@NonNull Message msg) {
            if (!isRunning()) {
                return;
            }
            if (msg.what == PROCESS_EXITED) {
                onProcessExit((Integer) msg.obj);
            }
        }
    };
    
    private static final int PROCESS_EXITED = 1;
    private static final int SHIZUKU_PERMISSION_REQUEST = 0x2A1;
    private int processId;
    
    /**
     * Zinure: which shell this window starts in. Decided once, when the window
     * is created, in this order: Shizuku (rish) -> root (su) -> normal shell.
     */
    public enum ShellMode {
        RISH("rish · Shizuku"),
        ROOT("su · root"),
        SHELL("sh");
        
        private final String label;
        
        ShellMode(String label) {
            this.label = label;
        }
        
        public String getLabel() {
            return label;
        }
    }
    
    private ShellMode shellMode = ShellMode.SHELL;
    private String suPath = null;
    private String modeNote = "";
    
    /**
     * Common places of the su binary (Magisk, KernelSU, APatch, SuperSU, AOSP userdebug).
     * PATH entries are checked first.
     */
    private static final String[] SU_PATHS = {
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/debug_ramdisk/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su",
            "/vendor/bin/su",
    };
    
    public ShellTermSession(TermSettings settings, String initialCommand) throws IOException {
        super(ParcelFileDescriptor.open(new File("/dev/ptmx"), ParcelFileDescriptor.MODE_READ_WRITE),
                settings, false);
        
        decideShellMode();
        initializeSession();
        
        setTermOut(new ParcelFileDescriptor.AutoCloseOutputStream(termParcelFileDescriptor));
        setTermIn(new ParcelFileDescriptor.AutoCloseInputStream(termParcelFileDescriptor));
        
        this.initialCommand = initialCommand;
        
        watcherThread = new Thread() {
            @Override
            public void run() {
                Log.i(TermDebug.LOG_TAG, "waiting for: " + processId);
                int result = TermExec.waitFor(processId);
                Log.i(TermDebug.LOG_TAG, "Subprocess exited: " + result);
                msgHandler.sendMessage(msgHandler.obtainMessage(PROCESS_EXITED, result));
            }
        };
        
        watcherThread.setName("Process watcher");
    }
    
    private void initializeSession() throws IOException {
        TermSettings settings = termSettings;
        
        String path = System.getenv("PATH");
        
        if (ShellPreferences.INSTANCE.getAllowPathExtensionsState()) {
            String appendPath = settings.getAppendPath();
            if (appendPath != null && !appendPath.isEmpty()) {
                path = path + ":" + appendPath;
            }
            
            if (ShellPreferences.INSTANCE.getAllowPathPrependState()) {
                String prependPath = settings.getPrependPath();
                if (prependPath != null && !prependPath.isEmpty()) {
                    path = prependPath + ":" + path;
                }
            }
        }
        
        if (ShellPreferences.INSTANCE.getVerifyPathEntriesState()) {
            path = checkPath(path);
        }
        
        String[] env = new String[7];
        env[0] = "TERM=" + ShellPreferences.INSTANCE.getTerminalType();
        env[1] = "PATH=" + path;
        env[2] = "HOME=" + ShellPreferences.INSTANCE.getHomePath();
        // rish asks Shizuku for permission in the name of this package
        env[3] = "RISH_APPLICATION_ID=" + BuildConfig.APPLICATION_ID;
        // Zinure: read by $HOME/zinure-rish for its help text and root fallback
        env[4] = "ZINURE_LANG=" + ("tr".equals(java.util.Locale.getDefault().getLanguage()) ? "tr" : "en");
        env[5] = "ZINURE_SU=" + (suPath != null ? suPath : "");
        // Zinure: its own APK holds the rish loader that asks Zinure, not the Shizuku app
        env[6] = "ZINURE_APK=" + ownApk();
        
        processId = createSubprocess(ShellPreferences.INSTANCE.getCommandLine(), env);
    }
    
    private static String ownApk() {
        try {
            Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            if (app instanceof android.content.Context) {
                return ((android.content.Context) app).getApplicationInfo().sourceDir;
            }
        } catch (Throwable e) {
            Log.w(TermDebug.LOG_TAG, "APK path not found", e);
        }
        return "";
    }
    
    private String checkPath(String path) {
        String[] dirs = path.split(":");
        StringBuilder checkedPath = new StringBuilder(path.length());
        for (String dirname : dirs) {
            File dir = new File(dirname);
            if (dir.isDirectory() && FileCompat.canExecute(dir)) {
                checkedPath.append(dirname);
                checkedPath.append(":");
            }
        }
        return checkedPath.substring(0, checkedPath.length() - 1);
    }
    
    @Override
    public void initializeEmulator(int columns, int rows) {
        super.initializeEmulator(columns, rows);
        watcherThread.start();
        sendInitialCommand(initialCommand);
    }
    
    private void sendInitialCommand(String initialCommand) {
        /*
         * Zinure: start the best available shell inside the plain sh that the
         * pty already runs. Each step falls back to the next one at run time
         * as well, e.g. when rish exits with an error or su is refused.
         */
        String rootStep = suPath != null
                ? suPath + " || echo \"[Zinure] root (su) was refused, staying in the normal shell\""
                : "echo \"[Zinure] no root (su) found, staying in the normal shell\"";
        
        // The note is printed first and the typed command line is cleared, so it
        // is not left in rish's input (it used to show up after rish ended).
        String note = modeNote.isEmpty() ? "" : "echo \"[Zinure] " + modeNote.replace("\"", "'").replace("$", "") + "\" && ";
        
        switch (shellMode) {
            case RISH:
                // zinure-rish explains a failure and falls back to su by itself
                write("clear && cd \"$HOME\" && clear && " + note + "sh zinure-rish" + '\r');
                break;
            case ROOT:
                write("clear && " + note + rootStep + '\r');
                break;
            case SHELL:
            default:
                if (!note.isEmpty()) {
                    write("clear && " + note + "true" + '\r');
                }
                break;
        }
        
        if (DevelopmentPreferences.INSTANCE.get(DevelopmentPreferences.SHOW_GREETING_IN_TERMINAL)) {
            write("echo \"Welcome to Zinure Terminal v_" + BuildConfig.VERSION_NAME + " (" + shellMode.getLabel() + ")\"" + '\r');
        }
        
        if (!initialCommand.isEmpty()) {
            write(initialCommand + '\r');
        }
    }
    
    /**
     * Zinure: pick the shell for this window. Order: Shizuku (rish), root (su),
     * normal shell. When "Use RISH" is off in the shell settings the normal
     * shell is used, as before.
     */
    private void decideShellMode() {
        StringBuilder note = new StringBuilder();
        
        if (!ShellPreferences.INSTANCE.isUsingRISH()) {
            shellMode = ShellMode.SHELL;
            modeNote = "";
            return;
        }
        
        boolean shizukuReady = false;
        
        try {
            // On a cold start (e.g. a terminal shortcut) the Shizuku binder arrives
            // asynchronously; give it up to half a second before calling it "off".
            for (int i = 0; i < 5 && !Shizuku.pingBinder(); i++) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            
            if (Shizuku.pingBinder()) {
                if (Shizuku.isPreV11()) {
                    note.append("Shizuku is too old for rish (version 11 or newer is needed). ");
                } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    shizukuReady = true;
                } else if (Shizuku.shouldShowRequestPermissionRationale()) {
                    note.append("Shizuku permission was denied. Allow Zinure in the Shizuku app, then open a new window. ");
                } else {
                    Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST);
                    note.append("Shizuku permission requested. Tap Allow, then open a new window to use rish. ");
                }
            } else {
                note.append("Shizuku is off or not installed. Start Shizuku to use rish. ");
            }
        } catch (Throwable e) {
            Log.e(TermDebug.LOG_TAG, "Shizuku check failed", e);
            note.append("Shizuku is not available (").append(e.getClass().getSimpleName()).append("). ");
        }
        
        suPath = findSu();
        
        if (shizukuReady && rishFilesPresent()) {
            shellMode = ShellMode.RISH;
        } else {
            if (shizukuReady) {
                note.append("rish files are missing in $HOME, toggle Use RISH in Shell settings to copy them again. ");
            }
            
            if (suPath != null) {
                shellMode = ShellMode.ROOT;
            } else {
                note.append("Root (su) not found. ");
                shellMode = ShellMode.SHELL;
            }
        }
        
        note.append("Mode: ").append(shellMode.getLabel()).append('.');
        modeNote = note.toString().trim();
        Log.i(TermDebug.LOG_TAG, "Shell mode: " + shellMode + " (" + modeNote + ")");
    }
    
    private static boolean rishFilesPresent() {
        String home = ShellPreferences.INSTANCE.getHomePath();
        return home != null
                && new File(home, "rish").isFile()
                && new File(home, "rish_shizuku.dex").isFile()
                && new File(home, "zinure-rish").isFile();
    }
    
    private static String findSu() {
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(":")) {
                if (dir.isEmpty()) {
                    continue;
                }
                File su = new File(dir, "su");
                if (su.isFile()) {
                    return su.getAbsolutePath();
                }
            }
        }
        
        for (String candidate : SU_PATHS) {
            if (new File(candidate).isFile()) {
                return candidate;
            }
        }
        
        return null;
    }
    
    public ShellMode getShellMode() {
        return shellMode;
    }
    
    /**
     * The window title always shows the shell mode, e.g. "Window 1 · rish · Shizuku".
     */
    @Override
    public String getTitle(String defaultTitle) {
        return super.getTitle(defaultTitle) + " · " + shellMode.getLabel();
    }
    
    private int createSubprocess(String shell, String[] env) throws IOException {
        ArrayList <String> argList = parse(shell);
        String arg0;
        String[] args;
        
        try {
            arg0 = argList.get(0);
            File file = new File(arg0);
            if (!file.exists()) {
                Log.e(TermDebug.LOG_TAG, "Shell " + arg0 + " not found!");
                throw new FileNotFoundException(arg0);
            } else if (!FileCompat.canExecute(file)) {
                Log.e(TermDebug.LOG_TAG, "Shell " + arg0 + " not executable!");
                throw new FileNotFoundException(arg0);
            }
            args = argList.toArray(new String[1]);
        } catch (Exception e) {
            argList = parse(termSettings.getFailsafeShell());
            arg0 = argList.get(0);
            args = argList.toArray(new String[1]);
        }
        
        return TermExec.createSubprocess(termParcelFileDescriptor, arg0, args, env);
    }
    
    /**
     * @noinspection unused
     *
     * I simple ran a command in the terminal and it worked. I don't know what this is for.
     */
    private int createShizukuRishSubprocess(String shell, String[] env) throws IOException {
        ArrayList <String> argList = parse(shell);
        String arg0;
        String[] args;
        
        try {
            arg0 = argList.get(0);
            File file = new File(arg0);
            if (!file.exists()) {
                Log.e(TermDebug.LOG_TAG, "Shell " + arg0 + " not found!");
                throw new FileNotFoundException(arg0);
            } else if (!FileCompat.canExecute(file)) {
                Log.e(TermDebug.LOG_TAG, "Shell " + arg0 + " not executable!");
                throw new FileNotFoundException(arg0);
            }
            args = argList.toArray(new String[1]);
        } catch (Exception e) {
            argList = parse(termSettings.getFailsafeShell());
            arg0 = argList.get(0);
            args = argList.toArray(new String[1]);
        }
        
        return TermExec.createSubprocess(termParcelFileDescriptor, arg0, args, env);
    }
    
    private ArrayList <String> parse(String cmd) {
        final int PLAIN = 0;
        final int WHITESPACE = 1;
        final int IN_QUOTE = 2;
        int state = WHITESPACE;
        ArrayList <String> result = new ArrayList <>();
        int cmdLen = cmd.length();
        StringBuilder builder = new StringBuilder();
        
        for (int i = 0; i < cmdLen; i++) {
            char c = cmd.charAt(i);
            if (state == PLAIN) {
                if (Character.isWhitespace(c)) {
                    result.add(builder.toString());
                    builder.delete(0, builder.length());
                    state = WHITESPACE;
                } else if (c == '"') {
                    state = IN_QUOTE;
                } else {
                    builder.append(c);
                }
            } else if (state == WHITESPACE) {
                //noinspection StatementWithEmptyBody
                if (Character.isWhitespace(c)) {
                    // do nothing
                } else if (c == '"') {
                    state = IN_QUOTE;
                } else {
                    state = PLAIN;
                    builder.append(c);
                }
            } else if (state == IN_QUOTE) {
                if (c == '\\') {
                    if (i + 1 < cmdLen) {
                        i += 1;
                        builder.append(cmd.charAt(i));
                    }
                } else if (c == '"') {
                    state = PLAIN;
                } else {
                    builder.append(c);
                }
            }
        }
        
        if (builder.length() > 0) {
            result.add(builder.toString());
        }
        
        return result;
    }
    
    private void onProcessExit(@SuppressWarnings ("unused") int result) {
        onProcessExit();
    }
    
    @Override
    public void finish() {
        hangupProcessGroup();
        super.finish();
    }
    
    /**
     * Send SIGHUP to a process group, SIGHUP notifies a terminal client, that the terminal have been disconnected,
     * and usually results in client's death, unless it's process is a daemon or have been somehow else detached
     * from the terminal (for example, by the "nohup" utility).
     */
    void hangupProcessGroup() {
        TermExec.sendSignal(-processId, 1);
    }
}
