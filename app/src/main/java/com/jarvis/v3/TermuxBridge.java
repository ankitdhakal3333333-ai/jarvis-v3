package com.jarvis.v3;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

public class TermuxBridge {

    public static boolean isInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo("com.termux", 0);
            return true;
        } catch (Throwable t) { return false; }
    }

    /**
     * Send a shell command to Termux background service.
     * @param workdir shell workdir (e.g. "/data/data/com.termux/files/home/jarvis-v3")
     * @param cmd     full command string to run (e.g. "git pull && git status")
     * @param foreground if true, opens Termux UI to show output
     */
    public static boolean runCommand(Context ctx, String workdir, String cmd, boolean foreground) {
        if (!isInstalled(ctx)) return false;
        try {
            Intent i = new Intent();
            i.setClassName("com.termux", "com.termux.app.RunCommandService");
            i.setAction("com.termux.RUN_COMMAND");

            i.putExtra("com.termux.RUN_COMMAND_PATH",
                    "/data/data/com.termux/files/usr/bin/bash");
            i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",
                    new String[]{"-c", cmd});
            if (workdir != null && !workdir.isEmpty()) {
                i.putExtra("com.termux.RUN_COMMAND_WORKDIR", workdir);
            }
            i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", !foreground);
            i.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", foreground ? "1" : "0");

            ctx.startService(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String defaultWorkdir() {
        return "/data/data/com.termux/files/home/jarvis-v3";
    }
}
