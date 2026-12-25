package com.tahriyne.medback;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** Receives the stdout / stderr / exit code that Termux sends back for a command. */
public class CmdResultReceiver extends BroadcastReceiver {

    public interface Listener {
        void onCommandResult(int execId, String stdout, String stderr, int exitCode, String errmsg);
    }

    private static Listener listener;

    public static void setListener(Listener l) {
        listener = l;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        int execId = intent.getIntExtra(Termux.EXTRA_EXEC_ID, -1);

        String stdout = "";
        String stderr = "";
        String errmsg = "";
        int exitCode = -1;

        Bundle b = null;
        try {
            b = intent.getBundleExtra(Termux.EXTRA_BUNDLE);
        } catch (Throwable ignored) {
        }
        if (b == null) {
            try {
                b = intent.getBundleExtra("com.termux.RUN_COMMAND_PLUGIN_RESULT_BUNDLE");
            } catch (Throwable ignored) {
            }
        }
        if (b != null) {
            stdout = safe(b.getString("stdout"));
            stderr = safe(b.getString("stderr"));
            errmsg = safe(b.getString("errmsg"));
            exitCode = b.getInt("exitCode", -1);
        } else {
            errmsg = "Termux ما رجّعش نتيجة. تحقق أن allow-external-apps مفعّل.";
        }

        Listener l = listener;
        if (l != null) l.onCommandResult(execId, stdout, stderr, exitCode, errmsg);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
