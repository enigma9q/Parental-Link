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
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.services.ChildServerService;
import com.enigma.familylinklite.storage.DeviceStore;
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

final class DeviceHub {
    private final MainActivity host;

    DeviceHub(MainActivity host) {
        this.host = host;
    }

    void showDeviceHubScreen() {
        showHomeScreen();
    }

    void showHomeScreen() {
        host.activityViews.base("Device Hub");
        host.currentScreen = "home";
        List<ChildDevice> devices = DeviceStore.getAllDevices(host);

        ChildDevice rogueDev = null;
        for (ChildDevice d : devices) {
            if (d != null && d.hasRogueParentDetected) {
                rogueDev = d;
                break;
            }
        }
        if (rogueDev != null) {
            LinearLayout rogueCard = new LinearLayout(host);
            rogueCard.setOrientation(LinearLayout.VERTICAL);
            rogueCard.setPadding(UiFactory.dp(host, 14), UiFactory.dp(host, 12), UiFactory.dp(host, 14),
                    UiFactory.dp(host, 12));
            rogueCard.setBackground(
                    UiFactory.actionShape(host, Color.argb(45, 239, 68, 68), 14, Color.rgb(239, 68, 68)));
            LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rclp.setMargins(0, 0, 0, UiFactory.dp(host, 12));
            rogueCard.setLayoutParams(rclp);

            TextView rTitle = host.activityViews.tv("🚨 Security Alert: Unauthorized Parent Detected", 15);
            rTitle.setTextColor(Color.rgb(220, 38, 38));
            rTitle.setTypeface(Typeface.DEFAULT_BOLD);
            rogueCard.addView(rTitle);

            String desc = "Device '" + rogueDev.nickname
                    + "' reported commands executed by an unregistered parent fingerprint: "
                    + rogueDev.rogueParentFingerprint
                    + ".\n\nTo secure your family network, this child device must be re-instated (removed and re-paired) to issue fresh security keys.";
            TextView rDesc = UiFactory.mutedText(host, desc, 13);
            rDesc.setTextColor(UiFactory.textColor(host));
            rDesc.setPadding(0, UiFactory.dp(host, 4), 0, UiFactory.dp(host, 8));
            rogueCard.addView(rDesc);

            Button removeFix = UiFactory.primaryButton(host, "🗑️ Re-instate Device (Remove & Re-pair)");
            removeFix.setBackground(
                    UiFactory.actionShape(host, Color.rgb(220, 38, 38), 10, Color.rgb(220, 38, 38)));
            final ChildDevice targetRogue = rogueDev;
            removeFix.setOnClickListener(
                    v -> host.deviceSettings.confirmRemoveDeviceDirect(targetRogue.nickname));
            rogueCard.addView(removeFix);

            host.root.addView(rogueCard);
        }

        LinearLayout topBar = new LinearLayout(host);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(
                UiFactory.dp(host, 4), UiFactory.dp(host, 4), UiFactory.dp(host, 4), UiFactory.dp(host, 8));

        TextView titleTv = host.activityViews.tv("Supervised Devices (" + devices.size() + "/10)", 17);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        Button syncBtn = host.deviceSettings.iconTextButton("ic_proto_test", "Sync all");
        syncBtn.setTextSize(12);
        syncBtn.setPadding(UiFactory.dp(host, 10), 0, UiFactory.dp(host, 10), 0);
        syncBtn.setOnClickListener(v -> {
            host.toast("Syncing all devices...");
            syncAllDevicesAsync();
            host.handler.postDelayed(() -> {
                if ("home".equals(host.currentScreen))
                    showHomeScreen();
            }, 1200);
        });
        topBar.addView(syncBtn,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36)));

        if (DeviceStore.canAddDevice(host)) {
            Button addBtn = UiFactory.primaryButton(host, "+ Pair");
            addBtn.setTextSize(12);
            addBtn.setPadding(UiFactory.dp(host, 10), 0, UiFactory.dp(host, 10), 0);
            addBtn.setOnClickListener(v -> host.childPairing.showParentConnection(""));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36));
            alp.setMargins(UiFactory.dp(host, 6), 0, 0, 0);
            topBar.addView(addBtn, alp);
        }
        host.root.addView(topBar);

        int waiting = DeviceStore.getWaitingDevicesCount(host);
        if (waiting > 0) {
            LinearLayout alertCard = new LinearLayout(host);
            alertCard.setOrientation(LinearLayout.HORIZONTAL);
            alertCard.setGravity(Gravity.CENTER_VERTICAL);
            alertCard.setPadding(UiFactory.dp(host, 12), UiFactory.dp(host, 10), UiFactory.dp(host, 12),
                    UiFactory.dp(host, 10));
            alertCard.setBackground(
                    UiFactory.actionShape(host, Color.argb(30, 234, 179, 8), 12, Color.rgb(234, 179, 8)));
            LinearLayout.LayoutParams aclp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            aclp.setMargins(0, 0, 0, UiFactory.dp(host, 10));
            alertCard.setLayoutParams(aclp);
            TextView alertTv = host.activityViews.tv("\uD83D\uDFE1 2nd Parent Setup: " + waiting
                            + " device(s) waiting for automatic handshake on local Wi-Fi.",
                    13);
            alertTv.setTextColor(Color.rgb(180, 120, 0));
            alertCard.addView(alertTv);
            host.root.addView(alertCard);
        }

        if (devices.isEmpty()) {
            TextView empty = UiFactory.mutedText(host,
                    "No child devices paired yet.\nTap '+ Pair' to connect your first tablet or phone.", 14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, UiFactory.dp(host, 40), 0, UiFactory.dp(host, 40));
            host.root.addView(empty);
            return;
        }

        for (ChildDevice d : devices) {
            host.root.addView(buildDeviceHubCard(d));
        }
    }

    void syncAllDevicesAsync() {
        long now = System.currentTimeMillis();
        if (now - host.lastHomeSyncMs < 8000L)
            return;
        host.lastHomeSyncMs = now;
        host.childDiscovery.startDiscoveryListener();
        host.childDiscovery.requestChildDiscovery();
        List<ChildDevice> list = DeviceStore.getAllDevices(host);
        for (ChildDevice d : list) {
            if (d != null && d.ip != null && d.ip.length() > 0 && d.parentKeyBase64 != null
                    && d.parentKeyBase64.length() > 0) {
                try {
                    byte[] devKey = Base64.getDecoder().decode(d.parentKeyBase64);
                    new CommandClient(host).send(d.ip, devKey, "usage", "today",
                            resp
                            -> {
                                DeviceStore.updateFromUsageResponse(host, d.id, resp);
                                ChildDevice updated = DeviceStore.getDeviceById(host, d.id);
                                if (updated != null && updated.hasRogueParentDetected) {
                                    host.runOnUiThread(
                                            ()
                                                    -> host.dashboardSync.showRogueParentNotification(
                                                            updated.nickname,
                                                            updated.rogueParentFingerprint));
                                }
                            },
                            err -> {});
                } catch (Exception ignored) {
                }
            }
        }
    }

    View buildDeviceHubCard(ChildDevice d) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiFactory.dp(host, 14), UiFactory.dp(host, 12), UiFactory.dp(host, 14),
                UiFactory.dp(host, 12));
        card.setBackground(UiFactory.actionShape(host, UiFactory.panel(host), 16, UiFactory.border(host)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, 0, 0, UiFactory.dp(host, 12));
        card.setLayoutParams(clp);

        LinearLayout topRow = new LinearLayout(host);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        // Avatar Icon with Status Dot
        FrameLayout avatarFrame = new FrameLayout(host);
        TextView iv = host.activityViews.tv(deviceIconEmoji(d.icon), 30);
        iv.setGravity(Gravity.CENTER);
        iv.setIncludeFontPadding(false);
        iv.setPadding(0, 0, 0, 0);
        iv.setBackground(UiFactory.actionShape(host, UiFactory.panel2(host), 14, UiFactory.border(host)));
        FrameLayout.LayoutParams ivLp =
                new FrameLayout.LayoutParams(UiFactory.dp(host, 56), UiFactory.dp(host, 56));
        avatarFrame.addView(iv, ivLp);

        long now = System.currentTimeMillis();
        boolean waiting = d.isWaitingFirstConnect();
        boolean online = !waiting && d.lastStatusMs > 0 && now - d.lastStatusMs < 10L * 60L * 1000L;
        int statusColor = waiting
                ? Color.rgb(234, 179, 8)
                : (online ? UiFactory.green()
                          : (d.pairingMismatch ? UiFactory.red() : Color.rgb(150, 160, 175)));

        TextView dot = new TextView(host);
        dot.setBackground(UiFactory.rounded(host, statusColor, 99));
        FrameLayout.LayoutParams dotLp =
                new FrameLayout.LayoutParams(UiFactory.dp(host, 12), UiFactory.dp(host, 12));
        dotLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        dotLp.setMargins(0, 0, UiFactory.dp(host, 2), UiFactory.dp(host, 2));
        avatarFrame.addView(dot, dotLp);

        LinearLayout.LayoutParams aflp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 58), UiFactory.dp(host, 58));
        aflp.setMargins(0, 0, UiFactory.dp(host, 12), 0);
        topRow.addView(avatarFrame, aflp);

        // Name and Status Column
        LinearLayout nameCol = new LinearLayout(host);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout nameRow = new LinearLayout(host);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView nameTv = host.activityViews.tv(d.nickname != null ? d.nickname : "Child tablet", 17);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameRow.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        String timeStr = waiting
                ? "Waiting for connection"
                : (d.lastStatusMs > 0
                                  ? host.parentDashboard.elapsedMinutesText((now - d.lastStatusMs) / 60000)
                                          + " ago"
                                  : "offline");
        TextView timeTv = UiFactory.mutedText(host, timeStr, 12);
        nameRow.addView(timeTv);
        nameCol.addView(nameRow);

        if (waiting) {
            TextView wTv = host.activityViews.tv("\uD83D\uDFE1 Waiting for automatic handshake", 13);
            wTv.setTextColor(Color.rgb(180, 120, 0));
            wTv.setPadding(0, UiFactory.dp(host, 3), 0, 0);
            nameCol.addView(wTv);
        } else if (d.lastUnlockRequestAt > 0 && d.lastUnlockRequestReason != null
                && d.lastUnlockRequestReason.length() > 0) {
            TextView reqTv = host.activityViews.tv("\u26A0\uFE0F Asked: " + d.lastUnlockRequestReason, 13);
            reqTv.setTextColor(Color.rgb(220, 38, 38));
            reqTv.setTypeface(Typeface.DEFAULT_BOLD);
            reqTv.setPadding(0, UiFactory.dp(host, 3), 0, 0);
            nameCol.addView(reqTv);
        } else if (d.lastChatMessage != null && d.lastChatMessage.length() > 0) {
            TextView chatTv = UiFactory.mutedText(host, "\uD83D\uDCAC " + d.lastChatMessage, 13);
            chatTv.setMaxLines(1);
            chatTv.setEllipsize(TextUtils.TruncateAt.END);
            chatTv.setPadding(0, UiFactory.dp(host, 2), 0, 0);
            nameCol.addView(chatTv);
        } else {
            String appText =
                    d.currentApp != null && d.currentApp.length() > 0 && !"Unavailable".equals(d.currentApp)
                    ? d.currentApp
                    : "Idle";
            TextView appTv = UiFactory.mutedText(host, "\uD83D\uDCF1 " + appText, 13);
            appTv.setMaxLines(1);
            appTv.setEllipsize(TextUtils.TruncateAt.END);
            nameCol.addView(appTv);
        }
        topRow.addView(nameCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(topRow);

        // Unlock Request Action Buttons (if pending)
        if (!waiting && d.lastUnlockRequestAt > 0 && d.lastUnlockRequestReason != null
                && d.lastUnlockRequestReason.length() > 0) {
            LinearLayout reqBox = new LinearLayout(host);
            reqBox.setOrientation(LinearLayout.HORIZONTAL);
            reqBox.setPadding(0, UiFactory.dp(host, 8), 0, 0);
            Button approve = UiFactory.primaryButton(host, "Approve (15m)");
            approve.setTextSize(12);
            Button deny = host.activityViews.btn("Deny");
            deny.setTextSize(12);
            deny.setTextColor(UiFactory.red());
            reqBox.addView(approve, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 36), 1));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 36), 1);
            dlp.setMargins(UiFactory.dp(host, 8), 0, 0, 0);
            reqBox.addView(deny, dlp);
            approve.setOnClickListener(v -> {
                DeviceStore.setActiveDeviceId(host, d.id);
                host.dashboardSync.loadLatestSavedChild();
                host.parentCommands.cmdWithCallback("enable_use", "15", resp -> {
                    host.toast("Approved 15m unlock");
                    d.lastUnlockRequestReason = "";
                    d.lastUnlockRequestAt = 0;
                    DeviceStore.saveOrUpdateDevice(host, d);
                    showHomeScreen();
                }, err -> host.toast("Failed to approve"));
            });
            deny.setOnClickListener(v -> {
                DeviceStore.setActiveDeviceId(host, d.id);
                host.dashboardSync.loadLatestSavedChild();
                host.parentCommands.cmdWithCallback("snooze_ask_parent", "30", resp -> {
                    host.toast("Request dismissed");
                    d.lastUnlockRequestReason = "";
                    d.lastUnlockRequestAt = 0;
                    DeviceStore.saveOrUpdateDevice(host, d);
                    showHomeScreen();
                }, err -> host.toast("Failed to dismiss"));
            });
            card.addView(reqBox);
        }

        // Telemetry Row
        if (!waiting) {
            StringBuilder stats = new StringBuilder();
            stats.append("\u23F3 ").append(d.todayMinutes).append("m active today");
            if (d.battery >= 0) {
                stats.append(" \u2022 ")
                        .append(d.isCharging ? "\uD83D\uDD0C " : "\uD83D\uDD0B ")
                        .append(d.battery)
                        .append("%");
            }
            if (d.wifiBars >= 0) {
                stats.append(" \u2022 \uD83D\uDCF6 Wi-Fi");
            }
            if (d.isLocked) {
                stats.append(" \u2022 \uD83D\uDD12 Locked");
            }
            TextView statsTv = UiFactory.mutedText(host, stats.toString(), 11);
            statsTv.setPadding(0, UiFactory.dp(host, 8), 0, 0);
            card.addView(statsTv);
        }

        // Action Toolbar
        LinearLayout actionsRow = new LinearLayout(host);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setPadding(0, UiFactory.dp(host, 8), 0, 0);
        Button chatBtn = host.deviceSettings.iconTextButton("ic_proto_chat", "Chat");
        chatBtn.setTextSize(12);
        Button dashBtn = host.deviceSettings.iconTextButton("ic_proto_settings", "Dashboard");
        dashBtn.setTextSize(12);
        actionsRow.addView(chatBtn, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 36), 1));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 36), 1);
        dlp.setMargins(UiFactory.dp(host, 8), 0, 0, 0);
        actionsRow.addView(dashBtn, dlp);
        card.addView(actionsRow);

        chatBtn.setOnClickListener(v -> {
            DeviceStore.setActiveDeviceId(host, d.id);
            host.dashboardSync.loadLatestSavedChild();
            host.parentChat.showQuickChatScreen();
        });
        dashBtn.setOnClickListener(v -> {
            DeviceStore.setActiveDeviceId(host, d.id);
            host.dashboardSync.loadLatestSavedChild();
            host.parentDashboard.showJavaDashboardPrototype();
        });

        card.setOnClickListener(v -> {
            DeviceStore.setActiveDeviceId(host, d.id);
            host.dashboardSync.loadLatestSavedChild();
            if (d.isWaitingFirstConnect()) {
                host.childPairing.showParentConnection("", d.ip);
            } else {
                host.parentDashboard.showJavaDashboardPrototype();
            }
        });

        card.setOnLongClickListener(v -> {
            showDeviceHubOptionsDialog(d);
            return true;
        });

        return card;
    }

    void showDeviceHubOptionsDialog(ChildDevice d) {
        String[] options = {"\uD83D\uDCCA Open Dashboard", "\uD83D\uDCAC Open Chat",
                "\u270F\uFE0F Edit Device Name & Icon", "\uD83D\uDD11 Emergency Offline Unlock Code",
                "\uD83D\uDDD1\uFE0F Remove Device"};
        new AlertDialog.Builder(host)
                .setTitle(deviceIconEmoji(d.icon) + " " + d.nickname)
                .setItems(options,
                        (dialog, which) -> {
                            DeviceStore.setActiveDeviceId(host, d.id);
                            host.dashboardSync.loadLatestSavedChild();
                            if (which == 0) {
                                host.parentDashboard.showJavaDashboardPrototype();
                            } else if (which == 1) {
                                host.parentChat.showQuickChatScreen();
                            } else if (which == 2) {
                                host.deviceSettings.askDeviceDetails(false);
                            } else if (which == 3) {
                                showEmergencyOfflineCodeDialog(d);
                            } else if (which == 4) {
                                host.deviceSettings.confirmRemoveDeviceDirect(d.nickname);
                            }
                        })
                .show();
    }

    void showEmergencyOfflineCodeDialog(ChildDevice d) {
        String pass = host.getSharedPreferences("p", 0).getString(
                "parentPassword", host.getSharedPreferences("p", 0).getString("masterPassword", ""));
        String code = ChildServerService.calculateDailyOfflineChallenge(d != null ? d.id : "", pass);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiFactory.dp(host, 18), UiFactory.dp(host, 12), UiFactory.dp(host, 18),
                UiFactory.dp(host, 12));

        TextView title = host.activityViews.tv(
                "Today's Offline Emergency Code for " + (d != null ? d.nickname : "Child") + ":", 14);
        box.addView(title);

        TextView codeTv = host.activityViews.tv(code, 34);
        codeTv.setGravity(Gravity.CENTER);
        codeTv.setTypeface(Typeface.DEFAULT_BOLD);
        codeTv.setTextColor(UiFactory.blue());
        codeTv.setPadding(0, UiFactory.dp(host, 14), 0, UiFactory.dp(host, 14));
        box.addView(codeTv);

        TextView desc = UiFactory.mutedText(host,
                "If this tablet has no Wi-Fi or cannot reach your phone, enter this 6-digit code on the tablet's Parent Unlock prompt to immediately end timeouts and unlock.",
                13);
        box.addView(desc);

        new AlertDialog.Builder(host)
                .setTitle("\uD83D\uDD11 Emergency Offline Code")
                .setView(box)
                .setPositiveButton("OK", null)
                .show();
    }

    void showDevicesScreen() {
        host.activityViews.base("Manage devices");
        host.currentScreen = "devices";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String role = p.getString("role", "");
        if ("child".equals(role)) {
            host.root.addView(host.menuScreens.sectionLabel(host.activityViews.tr(R.string.parents)));
            host.root.addView(deviceListRow("\uD83D\uDC64", p.getString("parentName", "Parent Control"),
                    "Trusted parent", 0, null, null));
            host.root.addView(host.menuScreens.menuDivider());
            host.root.addView(UiFactory.mutedText(host,
                    "Only paired parents are shown here. Child devices are managed from the parent app.",
                    13));
            return;
        }

        host.root.addView(host.menuScreens.sectionLabel(host.activityViews.tr(R.string.parents)));
        host.root.addView(deviceListRow("\uD83D\uDC64", p.getString("parentName", "Parent Control"),
                "This parent device", 0, host.activityViews.tr(R.string.add_parent),
                v -> host.parentEnrollment.showAddParentScaffold()));
        host.root.addView(host.menuScreens.menuDivider());

        List<ChildDevice> devices = DeviceStore.getAllDevices(host);
        ChildDevice activeDev = DeviceStore.getActiveDevice(host);
        String activeId = activeDev != null ? activeDev.id : "";

        host.root.addView(host.menuScreens.sectionLabel("Supervised devices (" + devices.size() + "/10)"));
        if (devices.isEmpty()) {
            host.root.addView(UiFactory.mutedText(host, "No child devices paired yet.", 13));
        } else {
            long now = System.currentTimeMillis();
            for (ChildDevice d : devices) {
                boolean isActive = d.id.equals(activeId);
                boolean online = d.lastStatusMs > 0 && now - d.lastStatusMs < 10L * 60L * 1000L;
                int dotColor = d.pairingMismatch ? UiFactory.red()
                                                 : (online ? UiFactory.green() : Color.rgb(150, 160, 175));
                String sub = (isActive ? "(Active) " : "") + (d.ip.length() > 0 ? d.ip : "no IP") + " \u2022 "
                        + d.todayMinutes + "m today" + (d.battery >= 0 ? " \u2022 " + d.battery + "%" : "");

                LinearLayout row = deviceListRow(deviceIconEmoji(d.icon),
                        d.nickname + (isActive ? " \u2713" : ""), sub, dotColor, "Edit", v -> {
                            DeviceStore.setActiveDeviceId(host, d.id);
                            host.dashboardSync.loadLatestSavedChild();
                            host.deviceSettings.askDeviceDetails(false);
                        });
                row.setOnClickListener(v -> {
                    DeviceStore.setActiveDeviceId(host, d.id);
                    host.dashboardSync.loadLatestSavedChild();
                    host.parentDashboard.showJavaDashboardPrototype();
                });
                host.root.addView(row);
                host.root.addView(host.menuScreens.menuDivider());
            }
        }

        if (DeviceStore.canAddDevice(host)) {
            host.root.addView(deviceActionRow("ic_proto_plus", host.activityViews.tr(R.string.add_device),
                    "Pair another child device (up to 10)", v -> host.childPairing.showParentConnection("")));
        } else {
            host.root.addView(UiFactory.mutedText(host, "Maximum 10 devices paired.", 12));
        }

        if (devices.size() > 1) {
            host.root.addView(host.menuScreens.menuDivider());
            host.root.addView(deviceActionRow("ic_menu_device", "Open Device Hub",
                    "View device list in chat overview layout", v -> showDeviceHubScreen()));
        }
    }

    LinearLayout deviceListRow(String icon, String title, String sub, int statusColor, String action,
            View.OnClickListener click) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 6), UiFactory.dp(host, 8), UiFactory.dp(host, 6));
        TextView iv = host.activityViews.tv(deviceIconEmoji(icon), 22);
        iv.setGravity(Gravity.CENTER);
        iv.setIncludeFontPadding(false);
        iv.setBackground(UiFactory.actionShape(host, UiFactory.panel(host), 12, UiFactory.border(host)));
        LinearLayout.LayoutParams ilp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 42), UiFactory.dp(host, 42));
        ilp.setMargins(0, 0, UiFactory.dp(host, 10), 0);
        row.addView(iv, ilp);
        LinearLayout bodyBox = new LinearLayout(host);
        bodyBox.setOrientation(LinearLayout.VERTICAL);
        TextView main = host.activityViews.tv(title, 15);
        main.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        main.setSingleLine(true);
        TextView detail = UiFactory.mutedText(host, sub == null ? "" : sub, 12);
        detail.setSingleLine(false);
        detail.setMaxLines(2);
        bodyBox.addView(main);
        bodyBox.addView(detail);
        row.addView(bodyBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (statusColor != 0) {
            TextView dot = host.activityViews.tv("", 1);
            dot.setBackground(UiFactory.rounded(host, statusColor, 99));
            LinearLayout.LayoutParams dlp =
                    new LinearLayout.LayoutParams(UiFactory.dp(host, 10), UiFactory.dp(host, 10));
            dlp.setMargins(UiFactory.dp(host, 6), 0, UiFactory.dp(host, 6), 0);
            row.addView(dot, dlp);
        }
        if (action != null) {
            Button b = host.deviceSettings.iconTextButton(
                    "Edit".equalsIgnoreCase(action) ? "ic_proto_edit" : "ic_proto_plus", action);
            b.setTextSize(12);
            b.setPadding(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8), 0);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36));
            blp.setMargins(UiFactory.dp(host, 6), 0, 0, 0);
            row.addView(b, blp);
            b.setOnClickListener(click);
        }
        return row;
    }

    View deviceActionRow(String icon, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 6), UiFactory.dp(host, 8), UiFactory.dp(host, 6));
        ImageView iv = new ImageView(host);
        int res = host.getResources().getIdentifier(icon, "drawable", host.getPackageName());
        iv.setImageResource(res != 0 ? res : R.drawable.ic_proto_question);
        iv.setColorFilter(UiFactory.blue());
        row.addView(iv, new LinearLayout.LayoutParams(UiFactory.dp(host, 24), UiFactory.dp(host, 24)));
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView t = host.activityViews.tv(title, 15);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        TextView s = UiFactory.mutedText(host, sub, 12);
        box.addView(t);
        box.addView(s);
        box.setPadding(UiFactory.dp(host, 10), 0, 0, 0);
        row.addView(box, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView arrow = UiFactory.mutedText(host, "›", 20);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(UiFactory.dp(host, 24), UiFactory.dp(host, 36)));
        row.setOnClickListener(click);
        return row;
    }

    int connectionStateColor() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        long last = p.getLong("lastStatusMs", 0);
        if (p.getBoolean("pairingMismatch", false))
            return UiFactory.red();
        if (last > 0 && System.currentTimeMillis() - last < 10L * 60L * 1000L)
            return UiFactory.green();
        return Color.rgb(120, 130, 145);
    }

    String deviceIconEmoji(String icon) {
        return normalDeviceIcon(icon);
    }

    String normalDeviceIcon(String icon) {
        String v = icon == null ? "" : icon.trim();
        if (v.length() == 0)
            return "\uD83D\uDCFA";
        if (v.codePointCount(0, v.length()) <= 2 && !v.matches("[A-Za-z ]+"))
            return v;
        String low = v.toLowerCase(Locale.US);
        if (low.contains("phone"))
            return "\uD83D\uDCF2";
        if (low.contains("tablet"))
            return "\uD83D\uDCFA";
        if (low.contains("baby"))
            return "\uD83D\uDC76";
        if (low.contains("girl"))
            return "\uD83D\uDC67";
        if (low.contains("boy"))
            return "\uD83D\uDC66";
        if (low.contains("teen") || low.contains("kid") || low.contains("child"))
            return "\uD83E\uDDD2";
        if (low.contains("rainbow"))
            return "\uD83C\uDF08";
        if (low.contains("star"))
            return "\u2B50";
        if (low.contains("dog"))
            return "\uD83D\uDC36";
        if (low.contains("cat"))
            return "\uD83D\uDC31";
        if (low.contains("unicorn"))
            return "\uD83E\uDD84";
        return "\uD83D\uDCFA";
    }

    // 0 = Banner (5m), 1 = Full Screen Attention, 2 = Full Screen + Lock Device
}
