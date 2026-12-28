package com.enigma.familylinklite.services;

import static com.enigma.familylinklite.services.ChildServerService.*;

import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.app.usage.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.media.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import com.enigma.familylinklite.AdminReceiver;
import com.enigma.familylinklite.ChildServerWatchdogReceiver;
import com.enigma.familylinklite.MainActivity;
import com.enigma.familylinklite.R;
import com.enigma.familylinklite.chat.ChatIcons;
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.security.CryptoUtils;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

final class ChildStatus {
    private final ChildServerService host;

    ChildStatus(ChildServerService host) {
        this.host = host;
    }

    String childRemovalStatusLines() {
        String icon =
            "CHILD_ICON: " + host.getSharedPreferences("p", 0).getString("childIcon", "\uD83D\uDCFA") + "\n";
        String lock = icon + lockStatusLines();
        String p2Fp = host.getSharedPreferences("p", 0).getString("lastSecondParentFingerprint", "");
        String p2Extra = p2Fp.length() > 0
            ? ("SECOND_PARENT_FINGERPRINT: " + p2Fp + "\nSECOND_PARENT_NAME: "
                  + host.getSharedPreferences("p", 0).getString("lastSecondParentName", "2nd Parent")
                  + "\nSECOND_PARENT_SEEN: "
                  + host.getSharedPreferences("p", 0).getLong("lastSecondParentSeen", 0) + "\n")
            : "";
        android.content.SharedPreferences p = host.getSharedPreferences("p", 0);
        if (!p.getBoolean("childRemovalRequested", false))
            return lock + p2Extra;
        return lock + p2Extra + "CHILD_REMOVAL_REQUESTED: true\nCHILD_REMOVAL_METHOD: "
            + p.getString("childRemovalMethod", "child request") + "\n";
    }

    String lockStatusLines() {
        SharedPreferences p = host.getSharedPreferences("rules", 0);
        long until = p.getLong("lock_until", 0);
        long now = System.currentTimeMillis();
        boolean active = until > now;
        String mode = active ? p.getString("lock_mode", "") : "";
        if (!active && until > 0)
            p.edit().remove("lock_until").remove("lock_mode").remove("lock_reason").apply();
        return "LOCK_ACTIVE: " + active + "\nLOCK_MODE: " + (mode == null ? "" : mode)
            + "\nLOCK_UNTIL: " + (active ? until : 0) + "\n";
    }

    String unlockRequestStatusLines() {
        android.content.SharedPreferences p = host.getSharedPreferences("rules", 0);
        long at = p.getLong("last_unlock_request", 0);
        long snooze = p.getLong("ask_parent_snooze_until", 0);
        StringBuilder sb = new StringBuilder();
        if (at > 0) {
            sb.append("ASK_PARENT_REQUESTED: true\nASK_PARENT_REASON: ")
                .append(p.getString("last_unlock_reason", "limitation"))
                .append("\nASK_PARENT_AT: ")
                .append(at)
                .append("\n");
        }
        if (snooze > System.currentTimeMillis())
            sb.append("ASK_PARENT_SNOOZE_UNTIL: ").append(snooze).append("\n");
        return sb.toString();
    }

    int batteryPercent() {
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent i = host.registerReceiver(null, f);
            if (i == null)
                return -1;
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level < 0 || scale <= 0)
                return -1;
            return Math.round(level * 100f / scale);
        } catch (Exception e) {
            return -1;
        }
    }

    boolean isCharging() {
        try {
            Intent i = host.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i == null)
                return false;
            int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            return st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
        } catch (Exception e) {
            return false;
        }
    }

    int wifiBars() {
        try {
            WifiManager wm = (WifiManager) host.getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm == null || wm.getConnectionInfo() == null)
                return -1;
            int rssi = wm.getConnectionInfo().getRssi();
            int level = WifiManager.calculateSignalLevel(rssi, 4);
            return Math.max(0, Math.min(3, level));
        } catch (Exception e) {
            return -1;
        }
    }

    boolean hasOverlayPermission() {
        try {
            if (Build.VERSION.SDK_INT < 23)
                return true;
            if (android.provider.Settings.canDrawOverlays(host))
                return true;
            AppOpsManager a = (AppOpsManager) host.getSystemService(APP_OPS_SERVICE);
            if (a != null) {
                int mode = a.checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                    android.os.Process.myUid(), host.getPackageName());
                return mode == AppOpsManager.MODE_ALLOWED;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    boolean hasNotificationPermission() {
        try {
            return Build.VERSION.SDK_INT < 33
                || host.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        } catch (Exception ignored) {
            return false;
        }
    }

    boolean hasCameraPermission() {
        try {
            return Build.VERSION.SDK_INT < 23
                || host.checkSelfPermission(android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        } catch (Exception ignored) {
            return false;
        }
    }

    boolean hasMicrophonePermission() {
        try {
            return Build.VERSION.SDK_INT < 23
                || host.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        } catch (Exception ignored) {
            return false;
        }
    }

    boolean hasBatteryUnrestricted() {
        try {
            PowerManager pm = (PowerManager) host.getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(host.getPackageName());
        } catch (Exception ignored) {
            return false;
        }
    }

    String permissionStatus() {
        boolean admin = false, usage = false, access = false, notif = false, camera = false,
                microphone = false, overlay = false, dndPolicy = false, battery = false;
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) host.getSystemService(DEVICE_POLICY_SERVICE);
            admin = dpm != null && dpm.isAdminActive(new ComponentName(host, AdminReceiver.class));
        } catch (Exception ignored) {
        }
        try {
            AppOpsManager a = (AppOpsManager) host.getSystemService(APP_OPS_SERVICE);
            usage = a.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(),
                        host.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
        } catch (Exception ignored) {
        }
        try {
            String enabled = android.provider.Settings.Secure.getString(
                host.getContentResolver(), android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            access = enabled != null
                && enabled.toLowerCase(java.util.Locale.US)
                       .contains(host.getPackageName().toLowerCase(java.util.Locale.US));
        } catch (Exception ignored) {
        }
        notif = hasNotificationPermission();
        camera = hasCameraPermission();
        microphone = hasMicrophonePermission();
        overlay = hasOverlayPermission();
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            dndPolicy = nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Exception ignored) {
        }
        battery = hasBatteryUnrestricted();
        return "admin=" + admin + ",usage=" + usage + ",accessibility=" + access + ",notifications=" + notif
            + ",camera=" + camera + ",microphone=" + microphone + ",overlay=" + overlay
            + ",dndPolicy=" + dndPolicy + ",battery=" + battery;
    }
}
