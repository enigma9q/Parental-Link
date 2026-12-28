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
import com.enigma.familylinklite.devices.DeviceProfile;
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.storage.PermissionReport;
import com.enigma.familylinklite.ui.UiFactory;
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

final class Diagnostics {
    private final MainActivity host;

    Diagnostics(MainActivity host) {
        this.host = host;
    }

    void showTroubleshootingScreen() {
        host.activityViews.base("Troubleshooting");
        host.currentScreen = "troubleshooting";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String role = p.getString("role", "");
        if ("child".equals(role)) {
            LinearLayout childCard = host.familySettings.settingsCard("\uD83D\uDCF1 Child device status");
            childCard.addView(diagnosticRow("Server", "running", "\u2713", "Child service"));
            childCard.addView(diagnosticRow("Device admin",
                    host.childSettings.isDeviceAdminActive() ? "Enabled" : "Needed",
                    host.childSettings.isDeviceAdminActive() ? "\u2713" : "X", "Screen lock"));
            childCard.addView(diagnosticRow("App usage access",
                    host.childSettings.hasUsageAccess() ? "Enabled" : "Needed",
                    host.childSettings.hasUsageAccess() ? "\u2713" : "X", "Current app"));
            childCard.addView(diagnosticRow("Accessibility",
                    host.childSettings.isAccessibilityEnabled() ? "Enabled" : "Needed",
                    host.childSettings.isAccessibilityEnabled() ? "\u2713" : "X", "App blocking"));
            childCard.addView(diagnosticRow("Notifications",
                    host.childPermissions.hasNotificationPermission() ? "Enabled" : "Needed",
                    host.childPermissions.hasNotificationPermission() ? "\u2713" : "X", "Alerts"));
            childCard.addView(diagnosticRow("Camera",
                    host.childPermissions.hasCameraPermission() ? "Enabled" : "Needed",
                    host.childPermissions.hasCameraPermission() ? "\u2713" : "X", "QR pairing"));
            childCard.addView(diagnosticRow("Microphone",
                    host.childPermissions.hasMicrophonePermission() ? "Enabled" : "Needed",
                    host.childPermissions.hasMicrophonePermission() ? "\u2713" : "X", "Chat audio"));
            childCard.addView(diagnosticRow("Draw over apps",
                    host.childPermissions.hasOverlayPermission() ? "Enabled" : "Needed",
                    host.childPermissions.hasOverlayPermission() ? "\u2713" : "X", "Prompts"));
            host.root.addView(childCard);

            LinearLayout btnRow = new LinearLayout(host);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            Button logs = host.activityViews.btn("Open logs");
            Button restart = host.activityViews.btn("Restart server");
            btnRow.addView(logs, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1);
            rlp.setMargins(UiFactory.dp(host, 8), 0, 0, 0);
            btnRow.addView(restart, rlp);
            host.root.addView(btnRow);
            logs.setOnClickListener(v -> host.activityLogs.showLogsScreen());
            restart.setOnClickListener(v -> host.childHome.startChildService());
            return;
        }

        // Parent phone diagnostic card
        LinearLayout parentCard = host.familySettings.settingsCard("\uD83D\uDCF1 Parent phone");
        parentCard.addView(diagnosticRow("Local network",
                host.networkTools.getIp() != null && host.networkTools.getIp().length() > 0
                        ? host.networkTools.getIp()
                        : "Unknown",
                host.networkTools.getIp() != null && host.networkTools.getIp().length() > 0 ? "\u2713" : "?",
                "This phone"));
        parentCard.addView(
                diagnosticRow("Saved child", host.childIp.length() > 0 ? host.childIp : "Not saved",
                        host.childIp.length() > 0 ? "\u2713" : "?", "Last known address"));
        parentCard.addView(diagnosticRow("Pairing",
                p.getBoolean("pairingMismatch", false) ? "Repair needed" : "Looks good",
                p.getBoolean("pairingMismatch", false) ? "X" : "\u2713",
                p.getBoolean("pairingMismatch", false)
                        ? p.getString("pairingMismatchReason", "Saved pairing did not match")
                        : "Encrypted key saved"));
        host.root.addView(parentCard);

        // Per-device Diagnostics with Dropdown selector
        List<ChildDevice> devices = DeviceStore.getAllDevices(host);
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String targetNick = activeDev != null ? activeDev.nickname : new DeviceProfile(host).childNickname();

        LinearLayout devCard = host.familySettings.settingsCard("\uD83D\uDCFA " + targetNick);
        if (devices.size() > 1) {
            LinearLayout switcherRow = new LinearLayout(host);
            switcherRow.setOrientation(LinearLayout.HORIZONTAL);
            switcherRow.setGravity(Gravity.CENTER_VERTICAL);
            switcherRow.setPadding(0, 0, 0, UiFactory.dp(host, 8));
            TextView switchPrompt = UiFactory.mutedText(host, "Select device for analysis:", 12);
            switcherRow.addView(
                    switchPrompt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            Button switchBtn = host.activityViews.btn(targetNick + " \u25BE");
            switchBtn.setTextSize(12);
            switchBtn.setPadding(UiFactory.dp(host, 10), 0, UiFactory.dp(host, 10), 0);
            switchBtn.setOnClickListener(v -> {
                String[] names = new String[devices.size()];
                for (int i = 0; i < devices.size(); i++) names[i] = devices.get(i).nickname;
                new AlertDialog.Builder(host)
                        .setTitle("Select device to diagnose")
                        .setItems(names,
                                (dialog, which) -> {
                                    DeviceStore.setActiveDeviceId(host, devices.get(which).id);
                                    host.dashboardSync.loadLatestSavedChild();
                                    showTroubleshootingScreen();
                                })
                        .show();
            });
            switcherRow.addView(switchBtn,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36)));
            devCard.addView(switcherRow);
            devCard.addView(host.menuScreens.menuDivider());
        }

        long last = p.getLong("lastStatusMs", 0);
        long age = last > 0 ? (System.currentTimeMillis() - last) / 60000 : -1;
        boolean connected = last > 0 && age < 30;
        String checked = lastCheckedText(last);

        devCard.addView(diagnosticRow("Connection",
                connected ? (age < 1 ? "Just now" : host.parentDashboard.elapsedMinutesText(age) + " ago")
                          : checked,
                connected ? "\u2713" : "?", "Encrypted heartbeat"));
        devCard.addView(diagnosticRow("Version",
                connected ? p.getString("remoteVersion", "Unknown") : checked,
                (connected && p.getString("remoteVersion", "").length() > 0) ? "\u2713" : "?", "Child app"));
        remotePermissionRows(p, connected, checked);
        devCard.addView(diagnosticRow("DND access", connected ? p.getString("remoteDnd", "Unknown") : checked,
                (connected && p.getString("remoteDnd", "").length() > 0) ? "\u2713" : "?",
                "Ping during DND"));
        host.root.addView(devCard);

        LinearLayout actions = new LinearLayout(host);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button refresh = host.activityViews.btn("Refresh");
        Button logs = host.activityViews.btn("Open logs");
        Button export = host.activityViews.btn("Export logs");
        actions.addView(refresh, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 42), 1));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 42), 1);
        llp.setMargins(UiFactory.dp(host, 6), 0, 0, 0);
        actions.addView(logs, llp);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 42), 1);
        elp.setMargins(UiFactory.dp(host, 6), 0, 0, 0);
        actions.addView(export, elp);
        host.root.addView(actions);

        refresh.setOnClickListener(v -> {
            host.parentCommands.cmdWithCallback("usage", "today",
                    resp
                    -> {
                        host.appRestrictions.updateUsageViews(resp, host.activityViews.tv("", 1), null);
                        host.dashboardSync.rememberUsageRows(resp);
                        host.dashboardSync.refreshRemoteLockState(resp);
                        host.addLog("Connection", "Info", "Diagnostics refreshed", resp);
                        showTroubleshootingScreen();
                    },
                    err -> {
                        host.childDiscovery.requestChildDiscovery();
                        host.addLog("Connection", "Error", "Diagnostics refresh failed", err);
                        host.out(err);
                        showTroubleshootingScreen();
                    });
        });
        logs.setOnClickListener(v -> host.activityLogs.showLogsScreen());
        export.setOnClickListener(v -> {
            String data = host.getSharedPreferences("p", 0).getString("logs", "");
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Parental-Link logs");
            send.putExtra(Intent.EXTRA_TEXT, data.length() > 0 ? data : "No logs");
            host.startActivity(Intent.createChooser(send, "Export logs"));
        });
    }

    View diagnosticRow(String label, String value, String state, String detail) {
        boolean bad = "X".equals(state);
        boolean unknown = "?".equals(state);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiFactory.dp(host, 6), 0, UiFactory.dp(host, 6));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = host.activityViews.tv(label, 15);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        TextView sub = UiFactory.mutedText(host,
                (value == null ? "" : value) + (detail != null && detail.length() > 0 ? " - " + detail : ""),
                12);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        texts.addView(sub,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView icon = host.activityViews.tv(bad ? "Fix" : (unknown ? "Check" : "OK"), 12);
        icon.setGravity(Gravity.CENTER);
        icon.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        icon.setTextColor(Color.WHITE);
        icon.setIncludeFontPadding(false);
        icon.setPadding(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8), 0);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(bad ? UiFactory.red() : (unknown ? Color.rgb(120, 130, 145) : UiFactory.green()));
        bg.setCornerRadius(UiFactory.dp(host, 999));
        icon.setBackground(bg);
        LinearLayout.LayoutParams ilp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 26));
        ilp.setMargins(UiFactory.dp(host, 8), 0, 0, 0);
        row.addView(icon, ilp);
        box.addView(row,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View divider = new View(host);
        divider.setBackgroundColor(UiFactory.border(host));
        box.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        box.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    View statusRow(String label, boolean ok, String detail) {
        return diagnosticRow(label, detail, ok ? "\u2713" : "X", "");
    }

    String lastCheckedText(long last) {
        if (last <= 0)
            return "Not checked yet";
        long min = (System.currentTimeMillis() - last) / 60000;
        return "Last checked " + host.parentDashboard.elapsedMinutesText(min) + " ago";
    }

    void remotePermissionRows(SharedPreferences p, boolean connected, String checked) {
        String raw = p.getString("remotePermissions", "");
        PermissionReport report = PermissionReport.parse(raw);
        if (!connected || raw.trim().length() == 0) {
            host.root.addView(diagnosticRow("Device admin", checked, "?", "Screen lock"));
            host.root.addView(diagnosticRow("App usage access", checked, "?", "Current app, most used apps"));
            host.root.addView(diagnosticRow("Accessibility", checked, "?", "Blocking apps"));
            host.root.addView(diagnosticRow("Notifications", checked, "?", "Alerts"));
            host.root.addView(diagnosticRow("Camera", checked, "?", "QR pairing"));
            host.root.addView(diagnosticRow("Microphone", checked, "?", "Chat audio"));
            host.root.addView(diagnosticRow("Draw over apps", checked, "?", "Prompts"));
            host.root.addView(diagnosticRow("Battery unrestricted", checked, "?", "Background service"));
            return;
        }
        for (Map.Entry<String, Boolean> e : report.values.entrySet()) {
            String label = permissionLabel(e.getKey());
            boolean ok = Boolean.TRUE.equals(e.getValue());
            host.root.addView(diagnosticRow(
                    label, ok ? "Enabled" : "Needed", ok ? "\u2713" : "X", permissionHelp(e.getKey())));
        }
    }

    String permissionLabel(String key) {
        if ("admin".equals(key))
            return "Device admin";
        if ("usage".equals(key))
            return "App usage access";
        if ("accessibility".equals(key))
            return "Accessibility";
        if ("notifications".equals(key))
            return "Notifications";
        if ("camera".equals(key))
            return "Camera";
        if ("microphone".equals(key))
            return "Microphone";
        if ("overlay".equals(key))
            return "Draw over apps";
        if ("dndPolicy".equals(key))
            return "Do Not Disturb access";
        if ("battery".equals(key))
            return "Battery unrestricted";
        return key;
    }

    String permissionHelp(String key) {
        if ("admin".equals(key))
            return "Screen lock";
        if ("usage".equals(key))
            return "Current app, most used apps";
        if ("accessibility".equals(key))
            return "Blocking apps";
        if ("notifications".equals(key))
            return "Alerts";
        if ("camera".equals(key))
            return "QR pairing and future visual checks";
        if ("microphone".equals(key))
            return "Chat audio and future voice checks";
        if ("overlay".equals(key))
            return "Prompts";
        if ("dndPolicy".equals(key))
            return "Ping during DND";
        if ("battery".equals(key))
            return "Background service";
        return "";
    }

    void showVersionScreen() {
        host.settingsScreens.showSettingsScreen();
    }
}
