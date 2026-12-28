package com.enigma.familylinklite;

import android.Manifest;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.network.PairingClient;
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.storage.SavedConnection;
import com.enigma.familylinklite.ui.UiFactory;
import com.enigma.familylinklite.ui.screens.SetupWizard;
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

final class ChildPairing {
    private final MainActivity host;

    ChildPairing(MainActivity host) {
        this.host = host;
    }

    void showParentConnection(String prefill) {
        showParentConnection(prefill, "");
    }

    void showParentConnection(String prefill, String ipPrefill) {
        host.activityViews.base("Pair child device");
        host.currentScreen = "pair_parent";
        host.getSharedPreferences("p", 0)
                .edit()
                .remove("pairBroadcasts")
                .remove("lastPairBroadcastIp")
                .apply();
        host.liveDiscoveredChildren.clear();
        host.childDiscovery.startDiscoveryListener();
        host.childDiscovery.requestChildDiscovery();

        if (!host.getSharedPreferences("p", 0).getBoolean("setupCompleted", false)) {
            SetupWizard.renderStepHeader(host, host.root, 2, "Pair with Child Tablet");
        }

        LinearLayout scanBanner = new LinearLayout(host);
        scanBanner.setOrientation(LinearLayout.VERTICAL);
        scanBanner.setPadding(UiFactory.dp(host, 14), UiFactory.dp(host, 12), UiFactory.dp(host, 14),
                UiFactory.dp(host, 12));
        scanBanner.setBackground(
                UiFactory.actionShape(host, UiFactory.panel(host), 14, UiFactory.border(host)));

        LinearLayout scanHeader = new LinearLayout(host);
        scanHeader.setOrientation(LinearLayout.HORIZONTAL);
        scanHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView scanIcon = host.activityViews.tv("\uD83D\uDD0E", 18);
        scanIcon.setPadding(0, 0, UiFactory.dp(host, 8), 0);
        host.pairSearchStatus = host.activityViews.tv("Searching local Wi-Fi for child devices...", 14);
        host.pairSearchStatus.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        host.pairSearchStatus.setPadding(0, 0, 0, 0);
        scanHeader.addView(scanIcon);
        scanHeader.addView(host.pairSearchStatus,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        scanBanner.addView(scanHeader);

        android.widget.ProgressBar scanProgress =
                new android.widget.ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        scanProgress.setIndeterminate(true);
        scanBanner.addView(scanProgress,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 6)));
        scanBanner.addView(UiFactory.mutedText(host,
                "Make sure the child tablet is turned on and showing the pairing screen on the same Wi-Fi network.",
                12));
        host.root.addView(scanBanner,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        host.pairCodeAlertNotice = host.activityViews.tv("", 13);
        host.pairCodeAlertNotice.setTextColor(Color.rgb(220, 130, 20));
        host.pairCodeAlertNotice.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        host.pairCodeAlertNotice.setPadding(
                UiFactory.dp(host, 6), UiFactory.dp(host, 4), UiFactory.dp(host, 6), UiFactory.dp(host, 4));
        host.pairCodeAlertNotice.setVisibility(View.GONE);
        host.root.addView(host.pairCodeAlertNotice);

        TextView discoveredTitle = host.menuScreens.sectionLabel("Discovered child devices");
        host.root.addView(discoveredTitle);

        host.pairDiscoveredContainer = new LinearLayout(host);
        host.pairDiscoveredContainer.setOrientation(LinearLayout.VERTICAL);
        host.root.addView(host.pairDiscoveredContainer);

        TextView qrTitle = host.menuScreens.sectionLabel("Direct QR scan");
        host.root.addView(qrTitle);

        LinearLayout qrCard = new LinearLayout(host);
        qrCard.setOrientation(LinearLayout.VERTICAL);
        qrCard.setPadding(UiFactory.dp(host, 14), UiFactory.dp(host, 12), UiFactory.dp(host, 14),
                UiFactory.dp(host, 12));
        qrCard.setBackground(UiFactory.actionShape(host, UiFactory.panel(host), 14, UiFactory.border(host)));

        Button scan = UiFactory.primaryButton(host, "\uD83D\uDCF7 Scan Child QR Code");
        scan.setOnClickListener(v -> host.childSettings.startQrScanSafely());
        qrCard.addView(scan,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 48)));

        TextView qrHint = UiFactory.mutedText(
                host, "Instantly pair by scanning the QR code shown on the child tablet pairing screen.", 12);
        qrHint.setPadding(0, UiFactory.dp(host, 6), 0, 0);
        qrCard.addView(qrHint);
        host.root.addView(qrCard);

        host.log.setMaxLines(5);
        host.root.addView(host.log);

        refreshDiscoveredChildrenUI();
        schedulePeriodicPairSearch();
    }

    void refreshDiscoveredChildrenUI() {
        if (host.pairDiscoveredContainer == null || !"pair_parent".equals(host.currentScreen))
            return;
        host.pairDiscoveredContainer.removeAllViews();
        long now = System.currentTimeMillis();
        java.util.ArrayList<DiscoveredChildDevice> active = new java.util.ArrayList<>();
        java.util.HashSet<String> seenIps = new java.util.HashSet<>();

        for (Map.Entry<String, DiscoveredChildDevice> entry : host.liveDiscoveredChildren.entrySet()) {
            String ipKey = entry.getKey().trim();
            DiscoveredChildDevice d = entry.getValue();
            if (now - d.lastSeenMs > 25000L) {
                host.liveDiscoveredChildren.remove(entry.getKey());
            } else if ("READY".equalsIgnoreCase(d.ready)) {
                if (seenIps.add(ipKey)) {
                    active.add(d);
                }
            }
        }

        if (host.pairSearchStatus != null) {
            host.pairSearchStatus.setText(active.isEmpty()
                            ? "Searching local Wi-Fi for child devices..."
                            : (active.size() + " child device" + (active.size() > 1 ? "s" : "")
                                      + " ready to pair"));
        }

        if (active.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(host);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setPadding(UiFactory.dp(host, 14), UiFactory.dp(host, 12), UiFactory.dp(host, 14),
                    UiFactory.dp(host, 12));
            emptyBox.setBackground(
                    UiFactory.actionShape(host, UiFactory.panel(host), 12, UiFactory.border(host)));
            TextView searchNote = host.activityViews.tv("No child broadcasts detected yet.", 14);
            searchNote.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            searchNote.setPadding(0, 0, 0, UiFactory.dp(host, 4));
            emptyBox.addView(searchNote);
            emptyBox.addView(UiFactory.mutedText(host,
                    "\u2022 Open Parental-Link on the child tablet\n\u2022 Ensure the tablet is on the 'Pair this device' screen\n\u2022 Make sure both devices are on the same Wi-Fi\n\u2022 Or tap 'Scan Child QR Code' below",
                    12));
            host.pairDiscoveredContainer.addView(emptyBox);
            return;
        }

        for (DiscoveredChildDevice d : active) {
            LinearLayout item = new LinearLayout(host);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(UiFactory.dp(host, 12), UiFactory.dp(host, 10), UiFactory.dp(host, 12),
                    UiFactory.dp(host, 10));
            item.setBackground(
                    UiFactory.actionShape(host, UiFactory.panel(host), 14, UiFactory.border(host)));

            TextView avatar = host.activityViews.tv("\uD83D\uDCF1", 24);
            avatar.setGravity(Gravity.CENTER);
            avatar.setBackground(
                    UiFactory.actionShape(host, UiFactory.panel2(host), 12, UiFactory.border(host)));
            item.addView(
                    avatar, new LinearLayout.LayoutParams(UiFactory.dp(host, 46), UiFactory.dp(host, 46)));

            LinearLayout textBox = new LinearLayout(host);
            textBox.setOrientation(LinearLayout.VERTICAL);
            textBox.setPadding(UiFactory.dp(host, 10), 0, UiFactory.dp(host, 10), 0);

            String formattedCode =
                    d.code.length() == 6 ? (d.code.substring(0, 3) + "  " + d.code.substring(3)) : d.code;
            TextView nameView = host.activityViews.tv(d.name, 15);
            nameView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            nameView.setPadding(0, 0, 0, 0);
            textBox.addView(nameView);

            String metaText = "IP: " + d.ip + (d.version.length() > 0 ? " \u2022 v" + d.version : "")
                    + " \u2022 Ready to pair";
            TextView meta = UiFactory.mutedText(host, metaText, 12);
            meta.setPadding(0, UiFactory.dp(host, 2), 0, 0);
            textBox.addView(meta);

            boolean freshCode = now - d.codeUpdatedAtMs < 15000L;
            TextView codeBadge = host.activityViews.tv(
                    "Code: " + formattedCode + (freshCode ? "  \u26A0 Code updated" : ""), 13);
            codeBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            codeBadge.setTextColor(freshCode ? Color.rgb(220, 130, 20) : UiFactory.blue());
            codeBadge.setPadding(0, UiFactory.dp(host, 2), 0, 0);
            textBox.addView(codeBadge);

            item.addView(textBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            Button connectBtn = UiFactory.primaryButton(host, "Connect");
            connectBtn.setPadding(UiFactory.dp(host, 14), 0, UiFactory.dp(host, 14), 0);
            item.addView(connectBtn,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 40)));

            View.OnClickListener click = v -> confirmDiscoveredChild(d.ip, d.name, d.code);
            item.setOnClickListener(click);
            connectBtn.setOnClickListener(click);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, UiFactory.dp(host, 8));
            host.pairDiscoveredContainer.addView(item, lp);
        }
    }

    void confirmDiscoveredChild(String ip, String name, String broadcastCode) {
        String code = broadcastCode == null ? "" : broadcastCode.replaceAll("\\D", "");
        String formattedCode = code.length() == 6 ? (code.substring(0, 3) + "  " + code.substring(3)) : code;
        String message = "Connect to " + name + "\n\nIP Address: " + ip + "\nPairing Code: " + formattedCode
                + "\n\nVerify that this code matches the code on the child tablet screen.";
        new AlertDialog.Builder(host)
                .setTitle("Pair with " + name)
                .setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Connect",
                        (d, w) -> {
                            host.childIp = ip;
                            pairWithChild(ip, code);
                        })
                .show();
    }

    void schedulePeriodicPairSearch() {
        host.handler.postDelayed(() -> {
            if (!"pair_parent".equals(host.currentScreen))
                return;
            host.childDiscovery.requestChildDiscovery();
            refreshDiscoveredChildrenUI();
            schedulePeriodicPairSearch();
        }, 2000);
    }

    void handlePairQr(String data) {
        try {
            String raw = data == null ? "" : data.trim();
            Uri u = Uri.parse(raw);
            if ("family-link".equals(u.getScheme()) && "add-parent".equals(u.getHost())) {
                host.parentEnrollment.handleAddParentInvite(u);
                return;
            }
            String code = raw;
            String ip = "";
            String q = u.getQueryParameter("code");
            String qi = u.getQueryParameter("ip");
            if (q != null)
                code = q;
            if (qi != null)
                ip = qi.trim();
            if (ip.length() == 0) {
                String host = u.getHost();
                if (host != null && isLikelyIp(host))
                    ip = host;
            }
            code = code == null ? "" : code.replaceAll("\\D", "");
            if (code.length() == 0) {
                host.toast("QR code did not contain a pairing code");
                if ("repair_pairing".equals(host.currentScreen))
                    host.pairingRecovery.showRepairPairingScreen();
                else
                    showParentConnection("");
                return;
            }
            if (isLikelyIp(ip)) {
                host.childIp = ip;
                new SavedConnection(host).saveChildIp(ip);
                host.toast("QR scanned. Connecting to " + ip);
                if ("repair_pairing".equals(host.currentScreen))
                    host.deviceSettings.clearChildStatusOnly();
                pairWithChild(ip, code);
                return;
            }
            host.toast("QR scanned. IP missing; enter child IP manually.");
            if ("repair_pairing".equals(host.currentScreen))
                host.pairingRecovery.showRepairPairingScreen(code, "");
            else
                showParentConnection(code, "");
        } catch (Exception e) {
            host.toast("Could not read QR code");
            if ("repair_pairing".equals(host.currentScreen))
                host.pairingRecovery.showRepairPairingScreen();
            else
                showParentConnection("");
        }
    }

    boolean isLikelyIp(String ip) {
        if (ip == null)
            return false;
        String v = ip.trim();
        if (v.length() < 7 || v.length() > 45)
            return false;
        if (v.equals("0.0.0.0"))
            return false;
        if (v.contains("."))
            return v.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}");
        return v.contains(":");
    }

    void pairWithChild(String ip, String code) {
        if (ip == null)
            ip = "";
        if (code == null)
            code = "";
        ip = ip.trim();
        code = code.replaceAll("\\D", "");
        if (ip.length() == 0 || code.length() == 0) {
            host.toast("Enter child IP and pairing code");
            return;
        }
        final String targetIp = ip;
        final String targetCode = code;
        host.out("Pairing with " + targetIp + " ...");
        String parentDeviceId = host.getSharedPreferences("p", 0).getString("localDeviceId", "");
        PairingClient.pair(targetIp, targetCode, parentDeviceId, new PairingClient.Callback() {
            public void onResponse(String resp) {
                if (resp != null && resp.startsWith("OK|")) {
                    String[] parts = resp.split("\\|");
                    String k = parts.length > 1 ? parts[1] : "";
                    host.runOnUiThread(() -> handlePairingSuccess(targetIp, k, resp));
                } else
                    host.runOnUiThread(
                            () -> host.out(resp == null ? "No pairing response from child" : resp));
            }
            public void onFailure(Exception error) {
                host.runOnUiThread(
                        ()
                                -> host.out("Could not reach " + targetIp
                                        + ". Check both devices are on the same Wi-Fi, or use Scan QR if the child shows a different IP."));
            }
        });
    }

    void handlePairingSuccess(String ip, String k, String resp) {
        try {
            new SavedConnection(host).saveParentConnection(ip, k);
            host.childIp = ip;
            try {
                host.key = Base64.getDecoder().decode(k);
            } catch (Exception ignored) {
            }
            host.unlockedThisRun = true;
            savePairingResponse(ip, resp);
            host.getSharedPreferences("p", 0)
                    .edit()
                    .putBoolean("pairingMismatch", false)
                    .remove("pairingMismatchReason")
                    .putLong("lastStatusMs", System.currentTimeMillis())
                    .apply();
            showMasterPasswordAfterPairing(ip, resp);
        } catch (Exception e) {
            host.toast("Pairing saved with errors");
            host.out(e.getMessage());
        }
    }

    void savePairingResponse(String ip, String resp) {
        try {
            String[] p = (resp == null ? "" : resp).split("\\|");
            SharedPreferences.Editor e = host.getSharedPreferences("p", 0).edit();
            e.putString("childIp", ip);
            if (p.length > 3)
                e.putString("remoteVersion", p[3]);
            if (p.length > 4)
                e.putString("remoteProtocol", p[4]);
            if (p.length > 6)
                e.putString("remoteCapabilities", p[6]);
            if (p.length > 7 && p[7].trim().length() > 0)
                e.putString("childDeviceModel", p[7].trim());
            String internal =
                    (p.length > 2 && p[2].length() > 0 ? p[2] : "child-" + UUID.randomUUID().toString());
            e.putString("childInternalId", internal)
                    .putString("childIdentityKey", internal + "@" + ip)
                    .apply();

            ChildDevice d = new ChildDevice();
            d.id = internal;
            d.ip = ip;
            d.parentKeyBase64 = host.getSharedPreferences("p", 0).getString("parentKey", "");
            String model = p.length > 7 && p[7].trim().length() > 0 ? p[7].trim() : "";
            d.nickname = model.length() > 0 ? model : "Child tablet";
            d.icon = "\uD83D\uDCFA";
            if (p.length > 3)
                d.remoteVersion = p[3];
            d.lastStatusMs = System.currentTimeMillis();
            DeviceStore.saveOrUpdateDevice(host, d);
            DeviceStore.setActiveDeviceId(host, d.id);
        } catch (Exception ignored) {
        }
    }

    void showMasterPasswordAfterPairing(String ip, String resp) {
        host.activityViews.base("Child connected");
        host.currentScreen = "pair_master_password";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.root.addView(host.activityViews.tv("Connected to child device", 20));
        host.root.addView(UiFactory.mutedText(host,
                "Name this device and set the parent master password. Keep one password for this parent; it applies to all child devices.",
                14));
        EditText nick = host.activityViews.oneLine("Child name");
        String model = p.getString("childDeviceModel", "").trim();
        nick.setText(p.getString("childNickname", model.length() > 0 ? model : "Child tablet"));
        host.root.addView(nick);
        final String[] selectedIcon = {
                host.deviceHub.deviceIconEmoji(p.getString("childIcon", "\uD83D\uDCFA"))};
        TextView iconButton = host.activityViews.tv(selectedIcon[0], 32);
        iconButton.setGravity(Gravity.CENTER);
        iconButton.setBackground(
                UiFactory.actionShape(host, UiFactory.panel(host), 12, UiFactory.border(host)));
        host.root.addView(
                iconButton, new LinearLayout.LayoutParams(UiFactory.dp(host, 64), UiFactory.dp(host, 58)));
        iconButton.setOnClickListener(v -> host.deviceSettings.chooseDeviceIcon(selectedIcon[0], icon -> {
            selectedIcon[0] = icon;
            iconButton.setText(icon);
        }));
        EditText pass = host.activityViews.oneLine("Master password (4-8 digits)");
        pass.setInputType(InputType.TYPE_CLASS_NUMBER);
        pass.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        pass.setText(host.parentLock.parentMasterPassword());
        host.root.addView(pass);
        host.parentLock.addNumericPad(pass, 8, true);
        host.root.addView(
                UiFactory.mutedText(host, "Child address: " + ip + "\nEncrypted pairing is active.", 14));
        Button save = host.activityViews.btn("Done - app lock");
        host.root.addView(save);
        save.setOnClickListener(v -> {
            String pw = pass.getText().toString().trim();
            if (pw.length() < 4 || pw.length() > 8) {
                host.toast("Use 4 to 8 digits for the master password");
                return;
            }
            String name = nick.getText().toString().trim();
            if (name.length() == 0)
                name = model.length() > 0 ? model : "Child tablet";
            String iconName = selectedIcon[0];
            p.edit().putString("childNickname", name)
                    .putString("childIcon", iconName)
                    .putString("parentPassword", pw)
                    .putString("masterPassword", pw)
                    .putBoolean("masterPasswordSet", true)
                    .remove("appPin")
                    .apply();
            ChildDevice active = DeviceStore.getActiveDevice(host);
            if (active != null) {
                active.nickname = name;
                active.icon = iconName;
                DeviceStore.saveOrUpdateDevice(host, active);
            }
            host.parentCommands.cmdWithCallback("set_child_icon", iconName, iconOk -> {}, iconErr -> {});
            host.parentCommands.cmdWithCallback("set_parent_password",
                    p.getString("parentName", "Parent Control") + "|" + pw,
                    ok
                    -> {
                        host.toast("Child setup saved");
                        if (p.getBoolean("parentLockConfigured", false)) {
                            showWaitingChildPermissionsScreen(ip);
                        } else {
                            showParentLockSetupAfterPairing();
                        }
                    },
                    err -> {
                        host.toast("Saved locally. Child update failed.");
                        if (p.getBoolean("parentLockConfigured", false)) {
                            showWaitingChildPermissionsScreen(ip);
                        } else {
                            showParentLockSetupAfterPairing();
                        }
                    });
        });
        host.root.addView(host.log);
    }

    void showParentLockSetupAfterPairing() {
        host.activityViews.base("Parent app lock");
        host.currentScreen = "parent_lock_setup";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.root.addView(host.activityViews.tv("Use one master password", 20));
        host.root.addView(UiFactory.mutedText(host,
                "The parent master password unlocks this parent app and supervises child device settings. Biometrics can be enabled as a convenience, but the master password stays the fallback.",
                14));
        CheckBox bio = new CheckBox(host);
        bio.setText(host.parentLock.canUseDeviceCredential()
                        ? "Unlock with biometrics/device credential"
                        : "Biometrics unavailable until this phone has a secure screen lock");
        bio.setTextColor(UiFactory.textColor(host));
        bio.setTextSize(15);
        bio.setChecked(
                host.parentLock.canUseDeviceCredential() && p.getBoolean("parentBiometricUnlock", false));
        bio.setEnabled(host.parentLock.canUseDeviceCredential());
        host.root.addView(bio);
        Button done = host.activityViews.btn("Next: Permissions \u2192");
        host.root.addView(done);
        done.setOnClickListener(v -> {
            p.edit().putBoolean("parentBiometricUnlock", bio.isChecked())
                    .putBoolean("parentLockConfigured", true)
                    .putBoolean("requireUnlockOnStart", true)
                    .apply();
            host.unlockedThisRun = true;
            showWaitingChildPermissionsScreen(host.childIp);
        });
    }

    void showWaitingChildPermissionsScreen(String targetIp) {
        host.activityViews.base("Child Permissions");
        host.currentScreen = "waiting_child_permissions";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.root.addView(host.activityViews.tv("Child Device Permissions", 20));
        host.root.addView(UiFactory.mutedText(host,
                "The child tablet requires permissions to enforce screen time and app blocks. You can watch them live as the child grants them on the tablet, or continue directly to Home.",
                14));

        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, UiFactory.dp(host, 12), 0, UiFactory.dp(host, 12));
        host.root.addView(list);

        Runnable refreshList = () -> {
            list.removeAllViews();
            String perms = p.getString("remotePermissions", "");
            list.addView(buildLivePermRow("Device Administrator", perms.contains("admin=true")));
            list.addView(buildLivePermRow("Usage Access", perms.contains("usage=true")));
            list.addView(buildLivePermRow("Accessibility Service", perms.contains("accessibility=true")));
            list.addView(buildLivePermRow("Display Over Other Apps", perms.contains("overlay=true")));
            list.addView(buildLivePermRow("Notifications", perms.contains("notifications=true")));
            list.addView(
                    buildLivePermRow("Battery Optimization (Unrestricted)", perms.contains("battery=true")));
        };
        refreshList.run();

        host.handler.post(new Runnable() {
            public void run() {
                if (!"waiting_child_permissions".equals(host.currentScreen))
                    return;
                host.parentCommands.cmdWithCallback("hello", "",
                        resp
                        -> {
                            parseHelloPerms(resp);
                            refreshList.run();
                        },
                        err -> {});
                host.handler.postDelayed(this, 2500);
            }
        });

        Button done = UiFactory.primaryButton(host, "Continue to Home \u2192");
        done.setOnClickListener(v -> {
            p.edit().putBoolean("setupCompleted", true).apply();
            if (DeviceStore.count(host) > 1) {
                host.deviceHub.showHomeScreen();
            } else {
                host.parentDashboard.showJavaDashboardPrototype();
            }
        });
        host.root.addView(done);
    }

    LinearLayout buildLivePermRow(String title, boolean granted) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(
                UiFactory.dp(host, 10), UiFactory.dp(host, 8), UiFactory.dp(host, 10), UiFactory.dp(host, 8));
        row.setBackground(UiFactory.actionShape(host, UiFactory.panel(host), 10, UiFactory.border(host)));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, 0, 0, UiFactory.dp(host, 8));
        row.setLayoutParams(rlp);

        TextView icon = host.activityViews.tv(granted ? "\u2705" : "\u23F3", 18);
        icon.setPadding(0, 0, UiFactory.dp(host, 10), 0);
        row.addView(icon);

        TextView text = host.activityViews.tv(title, 14);
        text.setTypeface(granted ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView status = host.activityViews.tv(granted ? "Granted" : "Pending", 12);
        status.setTextColor(granted ? UiFactory.green() : Color.rgb(220, 150, 0));
        row.addView(status);
        return row;
    }

    void parseHelloPerms(String resp) {
        if (resp == null)
            return;
        for (String line : resp.split("\\n")) {
            if (line.startsWith("PERMISSIONS:")) {
                host.getSharedPreferences("p", 0)
                        .edit()
                        .putString("remotePermissions", line.substring(12).trim())
                        .apply();
                break;
            }
        }
    }

    void showSetupStep3() {
        host.activityViews.base("Permissions");
        host.currentScreen = "setup_step3";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String role = p.getString("role", "child");
        boolean isChild = "child".equals(role);
        if (isChild) {
            SetupWizard.renderStepHeader(host, host.root, 2, "Permissions & Setup");
            TextView title = host.activityViews.tv("Device Permissions & Setup", 22);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setPadding(0, 0, 0, UiFactory.dp(host, 4));
            host.root.addView(title);
            TextView sub = UiFactory.mutedText(
                    host, "Enable launcher and device permissions for supervision and app limits.", 14);
            sub.setPadding(0, 0, 0, UiFactory.dp(host, 14));
            host.root.addView(sub);

            host.root.addView(SetupWizard.createPermissionItem(host, "Default Home Launcher",
                    "Set Parental-Link as default launcher to supervise child device",
                    host.childPermissions.isDefaultLauncher(), true,
                    host.childPermissions::openHomeLauncherSettings));
            host.root.addView(SetupWizard.createPermissionItem(host, "Device Administrator",
                    "Screen lock, tamper protection & kiosk control",
                    host.childSettings.isDeviceAdminActive(), true,
                    ()
                            -> host.startActivity(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                                            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                                                    new ComponentName(host, AdminReceiver.class)))));
            host.root.addView(SetupWizard.createPermissionItem(host, "Usage Access",
                    "Track daily screen time & limit individual apps", host.childSettings.hasUsageAccess(),
                    true, () -> host.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))));
            host.root.addView(SetupWizard.createPermissionItem(host, "Accessibility Service",
                    "Enforce instant app blocking and protection",
                    host.childSettings.isAccessibilityEnabled(), true,
                    () -> host.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
            host.root.addView(SetupWizard.createPermissionItem(host, "Display Over Other Apps",
                    "Display timeout overlays & parent attention banners",
                    host.childPermissions.hasOverlayPermission(), true,
                    host.childPermissions::openOverlayPermissionSettings));
            host.root.addView(SetupWizard.createPermissionItem(host, "Notifications",
                    "Receive instant chat messages & parental alerts",
                    host.childPermissions.hasNotificationPermission(), true, () -> {
                        if (Build.VERSION.SDK_INT >= 33)
                            host.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 7);
                        else
                            host.toast("Notifications already allowed");
                    }));
            host.root.addView(SetupWizard.createPermissionItem(host, "Battery Optimization",
                    "Keep protection service running reliably in background",
                    host.childPermissions.isBatteryUnrestricted(), true,
                    host.childPermissions::openBatteryPermissionSettings));
            host.root.addView(SetupWizard.createPermissionItem(host, "Camera & Microphone",
                    "Optional: voice messages and video calls to parent",
                    host.childPermissions.hasCameraPermission()
                            && host.childPermissions.hasMicrophonePermission(),
                    false, () -> {
                        if (Build.VERSION.SDK_INT >= 23)
                            host.requestPermissions(new String[] {Manifest.permission.CAMERA,
                                                            Manifest.permission.RECORD_AUDIO},
                                    8);
                    }));

            Button nextBtn = UiFactory.primaryButton(host, "Next: Complete Setup ➔");
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 50));
            flp.setMargins(0, UiFactory.dp(host, 14), 0, UiFactory.dp(host, 16));
            host.root.addView(nextBtn, flp);
            nextBtn.setOnClickListener(v -> showChildReadyScreen());
        } else {
            SetupWizard.renderStepHeader(host, host.root, 3, "Permissions & Access");
            TextView title = host.activityViews.tv("Parent App Permissions", 22);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setPadding(0, 0, 0, UiFactory.dp(host, 4));
            host.root.addView(title);
            TextView sub = UiFactory.mutedText(
                    host, "Enable notifications for alerts and camera for pairing QR scans.", 14);
            sub.setPadding(0, 0, 0, UiFactory.dp(host, 14));
            host.root.addView(sub);

            host.root.addView(SetupWizard.createPermissionItem(host, "Notifications",
                    "Receive child requests, chat replies, and system alerts",
                    host.childPermissions.hasNotificationPermission(), true, () -> {
                        if (Build.VERSION.SDK_INT >= 33)
                            host.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 7);
                        else
                            host.toast("Notifications already allowed");
                    }));
            host.root.addView(SetupWizard.createPermissionItem(host, "Camera",
                    "Quickly scan pairing QR codes from child tablets",
                    host.childPermissions.hasCameraPermission(), false, () -> {
                        if (Build.VERSION.SDK_INT >= 23)
                            host.requestPermissions(new String[] {Manifest.permission.CAMERA}, 8);
                    }));
            Button finish = UiFactory.primaryButton(host, "Complete Setup & Continue");
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 50));
            flp.setMargins(0, UiFactory.dp(host, 16), 0, UiFactory.dp(host, 16));
            host.root.addView(finish, flp);
            finish.setOnClickListener(v -> {
                p.edit().putBoolean("setupCompleted", true).apply();
                host.toast("Setup completed successfully!");
                if (DeviceStore.count(host) > 1) {
                    host.deviceHub.showDeviceHubScreen();
                } else {
                    host.parentDashboard.showJavaDashboardPrototype();
                }
            });
        }
    }

    void showChildReadyScreen() {
        host.activityViews.base("");
        host.currentScreen = "child_ready";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String parentName = p.getString("parentName", "Parent Control");
        boolean allPerms = host.childPermissions.isDefaultLauncher()
                && host.childSettings.isDeviceAdminActive() && host.childSettings.hasUsageAccess()
                && host.childSettings.isAccessibilityEnabled() && host.childPermissions.hasOverlayPermission()
                && host.childPermissions.hasNotificationPermission()
                && host.childPermissions.isBatteryUnrestricted();
        SetupWizard.renderChildReadyStep(host, host.root, parentName, allPerms, () -> {
            p.edit().putBoolean("setupCompleted", true).apply();
            host.toast("Setup completed successfully!");
            host.startActivity(new Intent(host, ChildLauncherActivity.class));
            host.finish();
        });
    }

    String pairingSummary(String ip) {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        return "Connection\nIP: " + ip + "\nVersion: " + p.getString("remoteVersion", "unknown")
                + "\nProtocol: " + p.getString("remoteProtocol", "unknown")
                + "\nAbilities: " + p.getString("remoteCapabilities", "basic commands, usage, requests");
    }

    String permissionSetupText() {
        return "Permissions\nAfter the child connects, the dashboard and troubleshooting screen will show whether Usage Access, Device Admin, Accessibility, notifications, camera, microphone, overlay, DND and battery permissions are enabled on the child device.";
    }

    void showPairingSuccessScreen(String ip) {
        host.parentDashboard.showJavaDashboardPrototype();
    }
}
