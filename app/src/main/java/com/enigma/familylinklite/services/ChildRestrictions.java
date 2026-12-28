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

final class ChildRestrictions {
    private final ChildServerService host;

    ChildRestrictions(ChildServerService host) {
        this.host = host;
    }

    String removeAllLimitations(String by) {
        SharedPreferences prefs = host.getSharedPreferences("rules", 0);
        SharedPreferences.Editor ed = prefs.edit();
        for (String k : prefs.getAll().keySet()) {
            if (k.startsWith("blocked_until_"))
                ed.remove(k);
        }
        ed.remove("lock_until")
            .remove("lock_mode")
            .remove("active_profile")
            .remove("profile_until")
            .remove("last_unlock_request")
            .remove("last_unlock_reason")
            .remove("ask_parent_snooze_until")
            .apply();
        host.childMessages.closeAttentionAndReturnHome(
            "All limitations removed", "Returning to home screen.");
        host.showCommandNotification("Travel mode", "All Parental-Link limitations removed.");
        host.broadcast("All limitations removed by " + by);
        return "All limitations removed";
    }

    String blockedAppsList() {
        Map<String, ?> all = host.getSharedPreferences("rules", 0).getAll();
        StringBuilder sb = new StringBuilder("Blocked apps:\n");
        long now = System.currentTimeMillis();
        int n = 0;
        for (String k : all.keySet()) {
            if (!k.startsWith("blocked_until_"))
                continue;
            long until = 0;
            try {
                until = ((Number) all.get(k)).longValue();
            } catch (Exception ignored) {
            }
            if (until > now) {
                String pkg = k.substring("blocked_until_".length());
                sb.append(appLabel(pkg))
                    .append("|")
                    .append(pkg)
                    .append("|")
                    .append("until ")
                    .append(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
                            .format(new java.util.Date(until)))
                    .append("\n");
                n++;
            }
        }
        if (n == 0)
            sb.append("No blocked apps");
        return sb.toString();
    }

    String blockAppByPackage(String value) {
        String[] parts = value == null ? new String[0] : value.split("\\|", 2);
        String pkg = parts.length > 0 ? parts[0].trim() : "";
        int mins = 1440;
        try {
            if (parts.length > 1)
                mins = Integer.parseInt(parts[1].trim());
        } catch (Exception ignored) {
        }
        if (pkg.length() == 0)
            return "No package provided";
        return blockApp(pkg, Math.max(1, mins));
    }

    String blockApp(String pkg, int mins) {
        host.childUsage.rememberReturnPackage(pkg);
        long until = System.currentTimeMillis() + Math.max(1, mins) * 60000L;
        host.getSharedPreferences("rules", 0).edit().putLong("blocked_until_" + pkg, until).apply();
        host.showCommandNotification(
            "App blocked", appLabel(pkg) + " blocked for " + Math.max(1, mins) + " minutes.");
        return "Blocked app: " + appLabel(pkg) + "|" + pkg;
    }

    String installedAppsList() {
        try {
            PackageManager pm = host.getPackageManager();
            HashSet<String> launchable = new HashSet<>();
            Intent launcher = new Intent(Intent.ACTION_MAIN);
            launcher.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(launcher, 0);
            if (resolved != null) {
                for (ResolveInfo ri : resolved) {
                    if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null)
                        launchable.add(ri.activityInfo.packageName);
                }
            }
            java.util.List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            java.util.Collections.sort(
                apps, (a, b) -> appLabel(a.packageName).compareToIgnoreCase(appLabel(b.packageName)));
            StringBuilder sb = new StringBuilder("Apps:\n");
            int n = 0;
            for (ApplicationInfo ai : apps) {
                if (ai == null || ai.packageName == null)
                    continue;
                if (ai.packageName.equals(host.getPackageName()))
                    continue;
                boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean updatedSystem = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                if (system && !updatedSystem && !launchable.contains(ai.packageName))
                    continue;
                String label = appLabel(ai.packageName);
                if (label.length() == 0)
                    label = ai.packageName;
                sb.append(label.replace("|", " "))
                    .append("|")
                    .append(ai.packageName)
                    .append("|")
                    .append(system ? "system" : "user")
                    .append("\n");
                if (++n >= 240)
                    break;
            }
            return sb.toString();
        } catch (Exception e) {
            return "Error listing apps: " + e.getMessage();
        }
    }

    String appLabel(String pkg) {
        try {
            PackageManager pm = host.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Exception e) {
            return pkg == null ? "" : pkg;
        }
    }

    String applyLauncherConfig(String value) {
        boolean swipe = true, compact = false;
        String raw = value == null ? "" : value;
        for (String part : raw.split("\\|")) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2)
                continue;
            String key = kv[0].trim();
            String val = kv[1].trim();
            boolean on = "1".equals(val) || "true".equalsIgnoreCase(val) || "yes".equalsIgnoreCase(val);
            if ("swipe".equals(key))
                swipe = on;
            else if ("compact".equals(key))
                compact = on;
        }
        host.getSharedPreferences("launcher", 0)
            .edit()
            .putBoolean("drawerSwipe", swipe)
            .putBoolean("compactRows", compact)
            .apply();
        host.showCommandNotification(
            "Launcher updated", swipe ? "Swipe-up app drawer enabled" : "Swipe-up app drawer disabled");
        return "Launcher settings saved";
    }

    String applyProfile(String value) {
        String profile = value == null ? "" : value.trim();
        SharedPreferences.Editor ed = host.getSharedPreferences("rules", 0).edit();
        long now = System.currentTimeMillis();
        if (profile.equals("homework")) {
            ed.putString("active_profile", "homework")
                .putLong("profile_until", now + 2L * 60L * 60L * 1000L)
                .apply();
            host.showCommandNotification("Homework mode",
                "Homework mode active. Entertainment apps can "
                    + "be blocked in the next rules update.");
            return "Homework profile active";
        }
        if (profile.equals("bedtime")) {
            ed.putString("active_profile", "bedtime")
                .putLong("profile_until", now + 8L * 60L * 60L * 1000L)
                .putLong("lock_until", now + 8L * 60L * 60L * 1000L)
                .putString("lock_mode", "bedtime")
                .apply();
            host.showCommandNotification("Bedtime mode", "Bedtime mode active.");
            return "Bedtime profile active";
        }
        if (profile.equals("free_time")) {
            return removeAllLimitations("free time profile");
        }
        return "Unknown profile";
    }

    String lockNow(String reason) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) host.getSystemService(DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(host, AdminReceiver.class);
            if (dpm != null && dpm.isAdminActive(admin)) {
                dpm.lockNow();
                host.broadcast("Screen locked: " + reason);
                return "Screen locked";
            }
            host.showCommandNotification("Device admin needed", "Enable Device Admin for real screen lock.");
            return "Device admin not enabled; cannot lock screen";
        } catch (Exception e) {
            return "Lock failed: " + e.getMessage();
        }
    }
}
