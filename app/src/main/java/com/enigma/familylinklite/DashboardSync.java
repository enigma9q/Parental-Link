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
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.storage.SavedConnection;
import com.google.zxing.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

import static com.enigma.familylinklite.MainActivity.*;

final class DashboardSync {
    private final MainActivity host;

    DashboardSync(MainActivity host) {
        this.host = host;
    }

    void startDashboardConnectionLoop(boolean immediate) {
        loadLatestSavedChild();
        host.dashboardConnectionActive = true;
        host.dashboardHeartbeatMode = false;
        host.handler.removeCallbacks(host.dashboardConnectionLoop);
        if (immediate)
            prototypeRefresh(true);
        host.handler.postDelayed(host.dashboardConnectionLoop, 12000);
    }

    void loadLatestSavedChild() {
        SavedConnection c = new SavedConnection(host);
        if (c.hasParentConnection()) {
            host.childIp = c.childIp();
            host.key = c.parentKeyBytesOrNull();
        }
    }

    void prototypeRefresh() {
        prototypeRefresh(true);
    }

    void prototypeRefresh(boolean redraw) {
        loadLatestSavedChild();
        if (host.childIp == null || host.childIp.length() == 0) {
            host.childDiscovery.searchForChildOnNetwork("No saved child IP", redraw);
            return;
        }
        host.parentCommands.cmdWithCallback("usage", "today",
                resp
                -> {
                    host.childDiscovery.clearConnectionSearch();
                    TextView dummy = host.activityViews.tv("", 1);
                    host.appRestrictions.updateUsageViews(resp, dummy, null);
                    rememberUsageRows(resp);
                    refreshRemoteLockState(resp);
                    host.parentChat.refreshQuickMessageStatusQuiet();
                    if (redraw && "dashboard".equals(host.currentScreen))
                        host.parentDashboard.showJavaDashboardPrototype();
                },
                err -> {
                    host.childDiscovery.searchForChildOnNetwork("Saved IP did not answer", redraw);
                    host.out(err);
                    if (redraw && "dashboard".equals(host.currentScreen))
                        host.parentDashboard.showJavaDashboardPrototype();
                });
    }

    long heartbeatDelayMs() {
        if (quickChatDeliveryActive())
            return 3000L;
        if (host.getSharedPreferences("p", 0).getBoolean("childUnlockRequestPending", false))
            return 5000L;
        if (host.heartbeatFailCount <= 2)
            return 60000L;
        if (host.heartbeatFailCount == 3)
            return 5L * 60000L;
        if (host.heartbeatFailCount == 4)
            return 15L * 60000L;
        return 30L * 60000L;
    }

    boolean quickChatDeliveryActive() {
        long until = host.getSharedPreferences("p", 0).getLong("quickChatFastPollUntil", 0);
        return until > System.currentTimeMillis();
    }

    void prototypeHeartbeat() {
        loadLatestSavedChild();
        if (host.childIp == null || host.childIp.length() == 0) {
            host.childDiscovery.searchForChildOnNetwork("No saved child IP", false);
            return;
        }
        host.parentCommands.cmdWithCallback("hello", "",
                resp
                -> {
                    host.childDiscovery.clearConnectionSearch();
                    host.heartbeatFailCount = 0;
                    host.heartbeatFailStart = 0;
                    host.heartbeatLastLogAt = 0;
                    updateStatusFromHello(resp);
                    host.parentChat.refreshQuickMessageStatusQuiet();
                },
                err -> {
                    host.childDiscovery.searchForChildOnNetwork("Heartbeat could not reach child", false);
                    long now = System.currentTimeMillis();
                    host.heartbeatFailCount++;
                    if (host.heartbeatFailStart == 0)
                        host.heartbeatFailStart = now;
                    long delay = heartbeatDelayMs();
                    if (host.heartbeatFailCount <= 2 || now - host.heartbeatLastLogAt >= delay) {
                        host.heartbeatLastLogAt = now;
                        java.text.SimpleDateFormat fmt =
                                new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
                        host.addLog("Connection", "Error", "Heartbeat failed",
                                "Failed from " + fmt.format(new java.util.Date(host.heartbeatFailStart))
                                        + " to " + fmt.format(new java.util.Date(now)) + ": " + err);
                    }
                });
    }

    void updateStatusFromHello(String resp) {
        try {
            SharedPreferences.Editor ed = host.getSharedPreferences("p", 0).edit();
            String reportedP2Fp = "";
            for (String line : (resp == null ? "" : resp).split("\\n")) {
                if (line.startsWith("VERSION:"))
                    ed.putString("remoteVersion", line.substring(8).trim());
                else if (line.startsWith("PROTOCOL:"))
                    ed.putString("remoteProtocol", line.substring(9).trim());
                else if (line.startsWith("CAPABILITIES:"))
                    ed.putString("remoteCapabilities", line.substring(13).trim());
                else if (line.startsWith("PERMISSIONS:"))
                    ed.putString("remotePermissions", line.substring(12).trim());
                else if (line.startsWith("DND:"))
                    ed.putString("remoteDnd", line.substring(4).trim());
                else if (line.startsWith("CHILD_ICON:"))
                    ed.putString("childIcon", host.deviceHub.normalDeviceIcon(line.substring(11).trim()));
                else if (line.startsWith("BATTERY:")) {
                    try {
                        ed.putInt("remoteBattery", Integer.parseInt(line.substring(8).trim()));
                    } catch (Exception ignored) {
                    }
                } else if (line.startsWith("CHARGING:"))
                    ed.putBoolean("remoteCharging", Boolean.parseBoolean(line.substring(9).trim()));
                else if (line.startsWith("WIFI_BARS:")) {
                    try {
                        ed.putInt("remoteWifiBars", Integer.parseInt(line.substring(10).trim()));
                    } catch (Exception ignored) {
                    }
                } else if (line.startsWith("CURRENT_APP:")) {
                    String app = line.substring(12).trim();
                    ed.putString("lastCurrentApp", app)
                            .putString("lastCurrentPackage", currentAppPackage(app));
                } else if (line.startsWith("ASK_PARENT_REQUESTED:"))
                    ed.putBoolean(
                            "childUnlockRequestPending", Boolean.parseBoolean(line.substring(21).trim()));
                else if (line.startsWith("ASK_PARENT_REASON:"))
                    ed.putString("childUnlockRequestReason", line.substring(18).trim());
                else if (line.startsWith("ASK_PARENT_AT:")) {
                    try {
                        ed.putLong("childUnlockRequestAt", Long.parseLong(line.substring(14).trim()));
                    } catch (Exception ignored) {
                    }
                } else if (line.startsWith("SECOND_PARENT_FINGERPRINT:")) {
                    reportedP2Fp = line.substring(26).trim();
                }
            }
            applyRemoteLockState(resp, ed);
            host.liveStatusThisRun = true;
            ed.putLong("lastStatusMs", System.currentTimeMillis())
                    .putBoolean("pairingMismatch", false)
                    .remove("pairingMismatchMessage")
                    .apply();
            if (reportedP2Fp.length() > 0) {
                String regFp =
                        host.getSharedPreferences("p", 0).getString("registeredSecondParentFingerprint", "");
                ChildDevice act = DeviceStore.getActiveDevice(host);
                if (act != null) {
                    act.secondParentFingerprint = reportedP2Fp;
                    if (regFp.length() > 0 && regFp.equals(reportedP2Fp)) {
                        act.hasRogueParentDetected = false;
                        act.rogueParentFingerprint = "";
                    } else {
                        act.hasRogueParentDetected = true;
                        act.rogueParentFingerprint = reportedP2Fp;
                        showRogueParentNotification(act.nickname, reportedP2Fp);
                    }
                    DeviceStore.saveOrUpdateDevice(host, act);
                }
            }
            if ("dashboard".equals(host.currentScreen))
                host.runOnUiThread(() -> host.parentDashboard.showJavaDashboardPrototype());
        } catch (Exception e) {
            host.addLog("Connection", "Error", "Heartbeat parse failed", e.getMessage());
        }
    }

    void showRogueParentNotification(String deviceName, String fingerprint) {
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            String ch = "security_alerts_v1";
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel c = new NotificationChannel(
                        ch, "Parental-Link Security Alerts", NotificationManager.IMPORTANCE_HIGH);
                c.setDescription("Unauthorized parent access alerts");
                c.enableVibration(true);
                nm.createNotificationChannel(c);
            }
            Intent open = new Intent(host, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(
                    host, 901, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(host, ch)
                                                                 : new Notification.Builder(host);
            b.setContentTitle("🚨 Unauthorized Parent Detected")
                    .setContentText(
                            "Unknown parent device sent commands to " + deviceName + ". Tap to re-instate.")
                    .setStyle(new Notification.BigTextStyle().bigText(
                            "An unknown parent device (fingerprint: " + fingerprint + ") sent commands to '"
                            + deviceName
                            + "'. Re-instate this device by removing and re-pairing to generate fresh security keys."))
                    .setSmallIcon(R.drawable.ic_notification_link)
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .setPriority(Notification.PRIORITY_MAX);
            nm.notify(901, b.build());
        } catch (Exception ignored) {
        }
    }

    void clearRogueAlertsIfNoneRemaining() {
        try {
            boolean any = false;
            for (ChildDevice d : DeviceStore.getAllDevices(host)) {
                if (d != null && d.hasRogueParentDetected) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
                nm.cancel(901);
            }
        } catch (Exception ignored) {
        }
    }

    void prototypeAllowRequest() {
        host.parentCommands.cmdWithCallback("enable_use", "prototype_request",
                resp
                -> {
                    host.parentDashboard.clearUnlockRequestLocal();
                    setLocalLockState(false);
                    setLocalTimeoutState(false);
                    host.toast("Device enabled");
                    host.parentDashboard.showJavaDashboardPrototype();
                },
                err -> {
                    host.toast("Enable failed");
                    host.out(err);
                });
    }

    void prototypeSnoozeRequest() {
        host.parentCommands.cmdWithCallback("snooze_ask_parent", "15",
                resp
                -> {
                    host.parentDashboard.clearUnlockRequestLocal();
                    host.toast("Snoozed");
                    host.parentDashboard.showJavaDashboardPrototype();
                },
                err -> {
                    host.toast("Snooze failed");
                    host.out(err);
                });
    }

    void ignoreSecurityAttention() {
        host.getSharedPreferences("p", 0)
                .edit()
                .putLong("securityAttentionIgnoredUntil",
                        System.currentTimeMillis() + 7L * 24L * 60L * 60L * 1000L)
                .apply();
        host.toast("Security attention hidden for 1 week");
        host.parentDashboard.showJavaDashboardPrototype();
    }

    void showPrototypeTimeoutDialog() {
        host.mediaControls.showTimeoutPicker(true);
    }

    String currentAppPackage(String raw) {
        String app = raw == null ? "" : raw.trim();
        int start = app.lastIndexOf('('), end = app.lastIndexOf(')');
        if (start >= 0 && end > start)
            return app.substring(start + 1, end).trim();
        if (app.startsWith("com.") || app.startsWith("org."))
            return app;
        return host.getSharedPreferences("p", 0).getString("lastCurrentPackage", "");
    }

    String currentAppCategory(String raw) {
        String app = raw == null ? "" : raw.trim();
        int start = app.lastIndexOf('['), end = app.lastIndexOf(']');
        if (start >= 0 && end > start)
            return app.substring(start + 1, end).trim();
        return "";
    }

    View currentAppIcon(String pkg, String app) {
        ImageView icon = new ImageView(host);
        try {
            if (pkg != null && pkg.length() > 0) {
                icon.setImageDrawable(host.getPackageManager().getApplicationIcon(pkg));
                icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
                return icon;
            }
        } catch (Exception ignored) {
        }
        if ("YouTube".equalsIgnoreCase(app) || "youtube".equalsIgnoreCase(app)) {
            icon.setImageResource(host.getResources().getIdentifier(
                    "mock_youtube_icon", "drawable", host.getPackageName()));
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            return icon;
        }
        return host.parentDashboard.protoIcon("ic_proto_question", Color.rgb(245, 160, 45), 28);
    }

    void setLocalLockState(boolean disabled) {
        host.getSharedPreferences("p", 0).edit().putBoolean("parentChildDisabled", disabled).apply();
    }

    void setLocalTimeoutState(boolean active) {
        host.getSharedPreferences("p", 0).edit().putBoolean("parentTimeoutActive", active).apply();
    }

    void applyRemoteLockState(String resp, SharedPreferences.Editor ed) {
        try {
            Boolean active = null;
            String mode = "";
            long until = 0;
            for (String line : (resp == null ? "" : resp).split("\\n")) {
                if (line.startsWith("LOCK_ACTIVE:"))
                    active = Boolean.parseBoolean(line.substring(12).trim());
                else if (line.startsWith("LOCK_MODE:"))
                    mode = line.substring(10).trim();
                else if (line.startsWith("LOCK_UNTIL:")) {
                    try {
                        until = Long.parseLong(line.substring(11).trim());
                    } catch (Exception ignored) {
                    }
                }
            }
            if (active == null)
                return;
            boolean oldTimeout = host.getSharedPreferences("p", 0).getBoolean("parentTimeoutActive", false);
            boolean oldDisabled = host.getSharedPreferences("p", 0).getBoolean("parentChildDisabled", false);
            boolean timeout = active && "timeout".equals(mode);
            boolean disabled = active && !timeout;
            ed.putBoolean("parentTimeoutActive", timeout)
                    .putBoolean("parentChildDisabled", disabled)
                    .putString("childLockMode", mode)
                    .putLong("childLockUntil", until);
            if (oldTimeout && !timeout)
                host.addLog("Activity", "Info", "Child tablet left timeout",
                        "Child reported timeout is no longer active");
            if (oldDisabled && !disabled)
                host.addLog("Activity", "Info", "Child tablet unblocked",
                        "Child reported device block is no longer active");
        } catch (Exception e) {
            host.addLog("Connection", "Warning", "Lock state parse failed", e.getMessage());
        }
    }

    void refreshRemoteLockState(String resp) {
        SharedPreferences.Editor ed = host.getSharedPreferences("p", 0).edit();
        applyRemoteLockState(resp, ed);
        ed.apply();
    }

    void rememberUsageRows(String resp) {
        StringBuilder rows = new StringBuilder();
        boolean usage = false;
        int n = 0;
        for (String line : (resp == null ? "" : resp).split("\\n")) {
            String clean = line.trim();
            if (clean.equals("Usage today:")) {
                usage = true;
                continue;
            }
            if (!usage || clean.length() == 0)
                continue;
            if (clean.endsWith(" min") && clean.contains(": ")) {
                rows.append(clean).append("\n");
                if (++n >= 20)
                    break;
            }
        }
        host.getSharedPreferences("p", 0).edit().putString("todayUsageRows", rows.toString().trim()).apply();
    }
}
