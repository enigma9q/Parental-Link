package com.enigma.familylinklite;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.core.AppConfig;
import com.google.zxing.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

import static com.enigma.familylinklite.MainActivity.*;

final class CrashReports {
    private final MainActivity host;

    CrashReports(MainActivity host) {
        this.host = host;
    }

    void installCrashLogger() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                writeCrashLog(throwable);
            } catch (Exception ignored) {
            }
            if (previous != null)
                previous.uncaughtException(thread, throwable);
            else
                System.exit(2);
        });
    }

    void writeCrashLog(Throwable throwable) {
        try {
            StringWriter sw = new StringWriter();
            throwable.printStackTrace(new PrintWriter(sw));
            SharedPreferences p = host.getSharedPreferences("p", 0);
            StringBuilder b = new StringBuilder();
            b.append("Parental-Link crash log\n");
            b.append("Time: ")
                    .append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                                    .format(new java.util.Date()))
                    .append("\n");
            b.append("Version: ").append(AppConfig.APP_VERSION).append("\n");
            b.append("Android: ")
                    .append(Build.VERSION.SDK_INT)
                    .append(" / ")
                    .append(Build.VERSION.RELEASE)
                    .append("\n");
            b.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
            b.append("Thread: ").append(threadNameSafe()).append("\n");
            b.append("Last screen: ").append(host.currentScreen).append("\n");
            b.append("Role: ").append(p.getString("role", "")).append("\n");
            b.append("Child IP: ").append(p.getString("childIp", "")).append("\n");
            b.append("Has parent key: ").append(p.getString("parentKey", "").length() > 0).append("\n");
            b.append("Pairing mismatch: ").append(p.getBoolean("pairingMismatch", false)).append("\n");
            b.append("Last status ms: ").append(p.getLong("lastStatusMs", 0)).append("\n\n");
            b.append(sw.toString());
            File f = new File(host.getFilesDir(), "parental-link-crash-log.txt");
            try (FileOutputStream out = new FileOutputStream(f, false)) {
                out.write(b.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    String threadNameSafe() {
        try {
            return Thread.currentThread().getName();
        } catch (Exception e) {
            return "unknown";
        }
    }

    String readCrashLogText() {
        try {
            File f = new File(host.getFilesDir(), "parental-link-crash-log.txt");
            if (!f.exists())
                return "No crash log found.";
            byte[] data = new byte[(int) Math.min(f.length(), 200000)];
            try (FileInputStream in = new FileInputStream(f)) {
                int n = in.read(data);
                return new String(data, 0, Math.max(0, n), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return "Could not read crash log: " + e.getMessage();
        }
    }

    void clearCrashLog() {
        try {
            new File(host.getFilesDir(), "parental-link-crash-log.txt").delete();
            host.toast("Crash log cleared");
        } catch (Exception e) {
            host.toast("Could not clear crash log");
        }
    }

    void showCrashLogScreen() {
        host.activityViews.base("Crash log");
        host.currentScreen = "crash_log";
        TextView body = host.activityViews.tv(readCrashLogText(), 12);
        body.setTextIsSelectable(true);
        Button copy = host.activityViews.btn("Copy crash log");
        Button clear = host.activityViews.btn("Clear crash log");
        Button back = host.activityViews.btn("Back");
        host.root.addView(host.activityViews.tv("Copy this text and send it here if the app crashes.", 14));
        host.root.addView(copy);
        host.root.addView(clear);
        host.root.addView(back);
        host.root.addView(body);
        copy.setOnClickListener(v -> {
            try {
                ((android.content.ClipboardManager) host.getSystemService(CLIPBOARD_SERVICE))
                        .setPrimaryClip(android.content.ClipData.newPlainText(
                                "Parental-Link crash log", readCrashLogText()));
                host.toast("Crash log copied");
            } catch (Exception e) {
                host.toast("Copy failed");
            }
        });
        clear.setOnClickListener(v -> {
            clearCrashLog();
            showCrashLogScreen();
        });
        back.setOnClickListener(v -> host.showStartOrSaved());
    }
}
