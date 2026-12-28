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

final class ChildUsage {
    private final ChildServerService host;

    ChildUsage(ChildServerService host) {
        this.host = host;
    }

    String currentApp() {
        String pkg = currentPackage();
        if (pkg.length() == 0 || isExcludedUsagePackage(pkg))
            return "Unavailable";
        try {
            PackageManager pm = host.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            String category = appCategory(ai);
            return pm.getApplicationLabel(ai).toString() + " (" + pkg + ")"
                + (category.length() > 0 ? " [" + category + "]" : "");
        } catch (Exception e) {
            return pkg;
        }
    }

    String appCategory(ApplicationInfo ai) {
        if (ai == null || Build.VERSION.SDK_INT < 26)
            return "";
        switch (ai.category) {
            case ApplicationInfo.CATEGORY_GAME:
                return "Game";
            case ApplicationInfo.CATEGORY_AUDIO:
                return "Audio";
            case ApplicationInfo.CATEGORY_VIDEO:
                return "Video";
            case ApplicationInfo.CATEGORY_IMAGE:
                return "Image";
            case ApplicationInfo.CATEGORY_SOCIAL:
                return "Social";
            case ApplicationInfo.CATEGORY_NEWS:
                return "News";
            case ApplicationInfo.CATEGORY_MAPS:
                return "Maps";
            case ApplicationInfo.CATEGORY_PRODUCTIVITY:
                return "Productivity";
            default:
                return "App";
        }
    }

    void rememberReturnPackage(String candidate) {
        try {
            String pkg = candidate == null || candidate.length() == 0 ? currentPackage() : candidate;
            if (pkg == null || pkg.length() == 0 || isExcludedUsagePackage(pkg))
                return;
            host.getSharedPreferences("rules", 0).edit().putString("return_to_package", pkg).apply();
        } catch (Exception ignored) {
        }
    }

    boolean deviceActivelyUsable() {
        try {
            long lockUntil = host.getSharedPreferences("rules", 0).getLong("lock_until", 0);
            if (lockUntil > System.currentTimeMillis())
                return false;
            PowerManager pm = (PowerManager) host.getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isInteractive())
                return false;
            KeyguardManager km = (KeyguardManager) host.getSystemService(KEYGUARD_SERVICE);
            if (km != null && km.isDeviceLocked())
                return false;
            return true;
        } catch (Exception e) {
            return true;
        }
    }

    boolean isScreenOffEvent(int type) {
        return type == UsageEvents.Event.SCREEN_NON_INTERACTIVE || type == UsageEvents.Event.KEYGUARD_SHOWN;
    }

    boolean isScreenOnEvent(int type) {
        return type == UsageEvents.Event.SCREEN_INTERACTIVE || type == UsageEvents.Event.KEYGUARD_HIDDEN;
    }

    boolean isForegroundEvent(int type) {
        return type == UsageEvents.Event.MOVE_TO_FOREGROUND || type == UsageEvents.Event.ACTIVITY_RESUMED;
    }

    boolean isBackgroundEvent(int type) {
        return type == UsageEvents.Event.MOVE_TO_BACKGROUND || type == UsageEvents.Event.ACTIVITY_PAUSED
            || type == UsageEvents.Event.ACTIVITY_STOPPED;
    }

    void addUsageInterval(Map<String, Long> totals, String pkg, long start, long end) {
        if (pkg == null || pkg.length() == 0 || isExcludedUsagePackage(pkg) || end <= start)
            return;
        long old = totals.containsKey(pkg) ? totals.get(pkg) : 0;
        totals.put(pkg, old + (end - start));
    }

    String currentPackage() {
        try {
            if (!deviceActivelyUsable())
                return "";
            UsageStatsManager us = (UsageStatsManager) host.getSystemService(USAGE_STATS_SERVICE);
            long end = System.currentTimeMillis();
            long start = end - 30L * 60L * 1000L;
            UsageEvents events = us.queryEvents(start, end);
            UsageEvents.Event ev = new UsageEvents.Event();
            String last = "";
            long lastTime = 0;
            while (events.hasNextEvent()) {
                events.getNextEvent(ev);
                int type = ev.getEventType();
                if (isForegroundEvent(type)) {
                    String pkg = ev.getPackageName();
                    if (pkg != null && pkg.length() > 0 && ev.getTimeStamp() > lastTime) {
                        lastTime = ev.getTimeStamp();
                        last = pkg;
                    }
                } else if (isScreenOffEvent(type)) {
                    last = "";
                    lastTime = ev.getTimeStamp();
                }
            }
            if (last != null && last.length() > 0)
                return last;
            List<UsageStats> stats = us.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end);
            if (stats != null) {
                for (UsageStats st : stats) {
                    if (st == null || st.getPackageName() == null)
                        continue;
                    if (st.getLastTimeUsed() > lastTime) {
                        lastTime = st.getLastTimeUsed();
                        last = st.getPackageName();
                    }
                }
            }
            return last == null ? "" : last;
        } catch (Exception e) {
            return "";
        }
    }

    String usageToday() {
        try {
            UsageStatsManager us = (UsageStatsManager) host.getSystemService(USAGE_STATS_SERVICE);
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, 0);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            long startDay = c.getTimeInMillis();
            long now = System.currentTimeMillis();
            UsageEvents events = us.queryEvents(startDay, now);
            UsageEvents.Event ev = new UsageEvents.Event();
            Map<String, Long> totals = new HashMap<>();
            String current = "";
            long currentStart = 0;
            boolean usable = true;
            while (events.hasNextEvent()) {
                events.getNextEvent(ev);
                int type = ev.getEventType();
                long t = ev.getTimeStamp();
                if (isScreenOffEvent(type)) {
                    if (current.length() > 0 && usable)
                        addUsageInterval(totals, current, currentStart, t);
                    current = "";
                    currentStart = 0;
                    usable = false;
                    continue;
                }
                if (isScreenOnEvent(type)) {
                    usable = true;
                    current = "";
                    currentStart = 0;
                    continue;
                }
                if (isForegroundEvent(type)) {
                    if (current.length() > 0 && usable)
                        addUsageInterval(totals, current, currentStart, t);
                    current = ev.getPackageName() == null ? "" : ev.getPackageName();
                    currentStart = t;
                    continue;
                }
                if (isBackgroundEvent(type) && current.length() > 0 && current.equals(ev.getPackageName())) {
                    if (usable)
                        addUsageInterval(totals, current, currentStart, t);
                    current = "";
                    currentStart = 0;
                }
            }
            if (current.length() > 0 && usable && deviceActivelyUsable())
                addUsageInterval(totals, current, currentStart, now);
            PackageManager pm = host.getPackageManager();
            List<Map.Entry<String, Long>> entries = new ArrayList<>(totals.entrySet());
            entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            StringBuilder rows = new StringBuilder();
            long total = 0;
            int n = 0;
            for (Map.Entry<String, Long> entry : entries) {
                long mins = entry.getValue() / 60000;
                if (mins < 1)
                    continue;
                total += mins;
                String name = entry.getKey();
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(entry.getKey(), 0);
                    name = pm.getApplicationLabel(ai).toString();
                } catch (Exception ignored) {
                }
                rows.append(name.replace("|", " ")).append(": ").append(mins).append(" min\n");
                if (++n >= 20)
                    break;
            }
            StringBuilder sb = new StringBuilder("VERSION: " + APP_VERSION + "\nPROTOCOL: " + PROTOCOL_VERSION
                + "\nCAPABILITIES: " + CAPABILITIES + "\nPERMISSIONS: " + host.childStatus.permissionStatus()
                + "\nDND: " + host.childSound.dndStatus() + "\nBATTERY: " + host.childStatus.batteryPercent()
                + "\nCHARGING: " + host.childStatus.isCharging() + "\nWIFI_BARS: "
                + host.childStatus.wifiBars() + "\nACTIVE_USAGE: " + deviceActivelyUsable() + "\n"
                + host.childStatus.childRemovalStatusLines() + host.childStatus.unlockRequestStatusLines()
                + "CURRENT_APP: " + currentApp() + "\nUSAGE_TOTAL_MINUTES: " + total + "\nUsage today:\n");
            if (n == 0)
                sb.append("No active app usage found. Enable Usage Access on the "
                    + "tablet if this looks wrong.\n");
            else
                sb.append(rows);
            return sb.toString();
        } catch (Exception e) {
            return "Usage access not granted or unavailable: " + e.getMessage();
        }
    }

    boolean isExcludedUsagePackage(String pkg) {
        if (pkg == null || pkg.length() == 0)
            return true;
        if (pkg.equals(host.getPackageName()))
            return true;
        return launcherPackages().contains(pkg);
    }

    Set<String> launcherPackages() {
        Set<String> out = new HashSet<>();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> infos = host.getPackageManager().queryIntentActivities(home, 0);
            if (infos != null) {
                for (ResolveInfo ri : infos) {
                    if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null)
                        out.add(ri.activityInfo.packageName);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
