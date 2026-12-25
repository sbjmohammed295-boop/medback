package com.tahriyne.medback;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Talks to Termux through its RUN_COMMAND intent. Nothing is emulated: real bash, real Linux tools. */
public class Termux {

    public static final String PKG = "com.termux";
    public static final String PERM = "com.termux.permission.RUN_COMMAND";
    public static final String HOME = "/data/data/com.termux/files/home";
    public static final String BASH = "/data/data/com.termux/files/usr/bin/bash";

    public static final String ACTION_RESULT = "com.tahriyne.medback.CMD_RESULT";
    public static final String EXTRA_EXEC_ID = "exec_id";
    public static final String EXTRA_BUNDLE = "result";

    public static boolean installed(Context c) {
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasPermission(Context c) {
        try {
            return c.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Sends a command to Termux. Returns null when the intent was handed over,
     * or a short error code ("termux_missing", "start_failed: ...").
     */
    public static String start(Context c, String command, int execId) {
        if (!installed(c)) return "termux_missing";

        Intent i = new Intent();
        i.setClassName(PKG, "com.termux.app.RunCommandService");
        i.setAction("com.termux.RUN_COMMAND");
        i.putExtra("com.termux.RUN_COMMAND_PATH", BASH);
        i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"-lc", command});
        i.putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME);
        i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
        i.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "MedBack");
        i.putExtra("com.termux.RUN_COMMAND_COMMAND_DESCRIPTION", "أمر من تطبيق MedBack");

        Intent res = new Intent(ACTION_RESULT);
        res.setPackage(c.getPackageName());
        res.putExtra(EXTRA_EXEC_ID, execId);
        int flags = PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(c, execId, res, flags);
        i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi);

        try {
            c.startService(i);
        } catch (Throwable t) {
            return "start_failed: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return null;
    }
}
