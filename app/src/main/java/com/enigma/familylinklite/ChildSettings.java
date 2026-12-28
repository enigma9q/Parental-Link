package com.enigma.familylinklite;

import android.Manifest;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.ui.UiFactory;
import com.google.zxing.*;
import com.google.zxing.integration.android.IntentIntegrator;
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

final class ChildSettings {
    private final MainActivity host;

    ChildSettings(MainActivity host) {
        this.host = host;
    }

    void showChildSettingsGate() {
        if (host.childSettingsSessionUnlocked) {
            showChildSettings("session");
            return;
        }
        host.activityViews.base("Unlock settings");
        host.currentScreen = "child_settings_gate";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.root.addView(host.activityViews.tv(
                "Enter a one-time code from the parent app or the child master password.", 15));
        EditText code = host.activityViews.oneLine("Code or master password");
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        host.root.addView(code);
        host.parentLock.addLargeUnlockPad(code, 8);
        Button unlock = host.activityViews.btn("Unlock settings");
        Button back = host.activityViews.btn("Back to dashboard");
        host.root.addView(unlock);
        host.root.addView(back);
        unlock.setOnClickListener(v -> {
            String entered = code.getText().toString().trim();
            String master = p.getString("parentPassword", "");
            String otp = p.getString("childOtp", "");
            if (entered.length() == 0) {
                host.toast("Enter a code");
                return;
            }
            if (otp.length() > 0 && entered.equals(otp)) {
                host.childSettingsSessionUnlocked = true;
                p.edit().remove("childOtp").remove("childOtpParent").apply();
                showChildSettings("one-time code");
                return;
            }
            if (master.length() > 0 && entered.equals(master)) {
                host.childSettingsSessionUnlocked = true;
                showChildSettings("master password");
                return;
            }
            host.addLog("Wrong child settings unlock attempt");
            host.toast("Wrong code");
        });
        back.setOnClickListener(v -> host.childHome.showChild());
    }

    void startQrScanSafely() {
        try {
            if (Build.VERSION.SDK_INT >= 23
                    && host.checkSelfPermission(Manifest.permission.CAMERA)
                            != PackageManager.PERMISSION_GRANTED) {
                host.requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA_SCAN_REQUEST);
                host.toast("Allow camera permission, then press Scan QR again");
                return;
            }
            IntentIntegrator integrator = new IntentIntegrator(host);
            integrator.setPrompt("Scan child pairing QR");
            integrator.setBeepEnabled(false);
            integrator.setOrientationLocked(false);
            integrator.initiateScan();
        } catch (Exception e) {
            host.toast("QR scanner unavailable. Enter the pairing code manually.");
            host.addLog("QR scan failed: " + e.getClass().getSimpleName());
        }
    }

    void showChildSettings(String method) {
        host.activityViews.base(host.activityViews.tr(R.string.child_settings));
        host.currentScreen = "child_settings";
        SharedPreferences p = host.getSharedPreferences("p", 0);

        // 1. Connection & Status Card
        LinearLayout connCard = host.familySettings.settingsCard(
                "\uD83D\uDCE1 " + host.activityViews.tr(R.string.connection_information));
        TextView connSub =
                UiFactory.mutedText(host, host.activityViews.tr(R.string.unlocked_with) + ": " + method, 12);
        connSub.setPadding(0, 0, 0, UiFactory.dp(host, 6));
        connCard.addView(connSub);
        connCard.addView(host.activityViews.tv("Parent: " + p.getString("parentName", "Parent Control")
                        + "\nDevice ID: " + p.getString("localDeviceId", "unknown")
                        + "\nIP: " + host.networkTools.getIp() + "\nServer: \u25CF Running",
                14));
        host.root.addView(connCard);

        // 2. Android Permissions Card
        LinearLayout permCard = host.familySettings.settingsCard(
                "\uD83D\uDEE1\uFE0F " + host.activityViews.tr(R.string.required_access));
        TextView permSub = UiFactory.mutedText(host,
                host.childPermissions.childLocalPermissionsOk()
                        ? ("\u2713 " + host.activityViews.tr(R.string.required_access_ok))
                        : ("\u26A0\uFE0F " + host.activityViews.tr(R.string.new_permissions_needed)),
                13);
        permSub.setTextColor(
                host.childPermissions.childLocalPermissionsOk() ? UiFactory.green() : UiFactory.red());
        permSub.setPadding(0, 0, 0, UiFactory.dp(host, 8));
        permCard.addView(permSub);

        addPermissionRowToCard(permCard, "Default Home Launcher", host.childPermissions.isDefaultLauncher(),
                v -> host.childPermissions.openHomeLauncherSettings());
        addPermissionRowToCard(permCard, host.activityViews.tr(R.string.device_administrator),
                isDeviceAdminActive(),
                v
                -> host.startActivity(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                                        new ComponentName(host, AdminReceiver.class))));
        addPermissionRowToCard(permCard, host.activityViews.tr(R.string.usage_access), hasUsageAccess(),
                v -> host.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        addPermissionRowToCard(permCard, host.activityViews.tr(R.string.accessibility_service),
                isAccessibilityEnabled(),
                v -> host.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        addPermissionRowToCard(permCard, host.activityViews.tr(R.string.notifications),
                host.childPermissions.hasNotificationPermission(), v -> {
                    if (Build.VERSION.SDK_INT >= 33)
                        host.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 7);
                    else
                        host.toast("Notifications allowed");
                });
        addPermissionRowToCard(permCard, "Camera", host.childPermissions.hasCameraPermission(), v -> {
            if (Build.VERSION.SDK_INT >= 23)
                host.requestPermissions(new String[] {Manifest.permission.CAMERA}, 8);
            else
                host.toast("Camera allowed");
        });
        addPermissionRowToCard(permCard, "Microphone", host.childPermissions.hasMicrophonePermission(), v -> {
            if (Build.VERSION.SDK_INT >= 23)
                host.requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 9);
            else
                host.toast("Microphone allowed");
        });
        addPermissionRowToCard(permCard, host.activityViews.tr(R.string.display_over_other_apps),
                host.childPermissions.hasOverlayPermission(),
                v -> host.childPermissions.openOverlayPermissionSettings());
        addPermissionRowToCard(permCard, host.activityViews.tr(R.string.dnd_policy_access),
                host.childPermissions.hasNotificationPolicyAccess(),
                v -> host.startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
        addPermissionRowToCard(permCard, host.activityViews.tr(R.string.battery_unrestricted),
                host.childPermissions.isBatteryUnrestricted(),
                v -> host.childPermissions.openBatteryPermissionSettings());
        host.root.addView(permCard);

        // 3. Actions & Management Card
        LinearLayout actionsCard = host.familySettings.settingsCard("\uD83D\uDE80 Controls & Management");
        Button check = host.activityViews.btn(host.activityViews.tr(R.string.check_again));
        Button restart = host.activityViews.btn(host.activityViews.tr(R.string.restart_server));
        Button travel = host.activityViews.btn(host.activityViews.tr(R.string.remove_all_limitations_travel));
        actionsCard.addView(check);
        actionsCard.addView(restart);
        actionsCard.addView(travel);
        check.setOnClickListener(v -> showChildSettings(method));
        restart.setOnClickListener(v -> host.childHome.startChildService());
        travel.setOnClickListener(v -> confirmChildTravelMode(method));
        host.root.addView(actionsCard);

        // 4. Danger Zone
        LinearLayout dangerCard = host.familySettings.settingsCard(
                "\u26A0\uFE0F " + host.activityViews.tr(R.string.remove_parental_control));
        Button remove = UiFactory.button(host, host.activityViews.tr(R.string.remove_parental_control));
        remove.setTextColor(UiFactory.red());
        dangerCard.addView(remove);
        remove.setOnClickListener(v -> confirmRemoveApp(method));
        host.root.addView(dangerCard);

        host.root.addView(host.log);
        host.activityLogs.listenLogs();
    }

    void addPermissionRowToCard(LinearLayout card, String name, boolean ok, View.OnClickListener action) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiFactory.dp(host, 4), 0, UiFactory.dp(host, 4));
        TextView t = host.activityViews.tv((ok ? "\u2713  " : "\u2715  ") + name, 14);
        t.setTextColor(ok ? UiFactory.textColor(host) : UiFactory.red());
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (!ok) {
            Button b = host.activityViews.btn("Enable");
            b.setTextSize(12);
            b.setPadding(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8), 0);
            b.setOnClickListener(action);
            row.addView(b,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 32)));
        }
        card.addView(row);
    }

    void confirmChildTravelMode(String method) {
        new AlertDialog.Builder(host)
                .setTitle(host.activityViews.tr(R.string.remove_all_limitations_title))
                .setMessage(host.activityViews.tr(R.string.remove_all_limitations_msg) + "\n\n"
                        + host.activityViews.tr(R.string.authorised_by) + ": " + method)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(host.activityViews.tr(R.string.remove_limitations),
                        (d, w) -> {
                            removeAllLocalLimitations(method);
                            showChildSettings(method);
                        })
                .show();
    }

    void removeAllLocalLimitations(String method) {
        SharedPreferences prefs = host.getSharedPreferences("rules", 0);
        SharedPreferences.Editor ed = prefs.edit();
        for (String k : prefs.getAll().keySet()) {
            if (k.startsWith("blocked_until_"))
                ed.remove(k);
        }
        ed.remove("lock_until").remove("lock_mode").remove("active_profile").remove("profile_until").apply();
        host.sendBroadcast(new Intent("com.enigma.familylinklite.CLOSE_ATTENTION"));
        host.addLog("Security", "Info", "Travel mode enabled", "All local limitations removed by " + method);
        host.toast("All limitations removed");
    }

    boolean isDeviceAdminActive() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) host.getSystemService(DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isAdminActive(new ComponentName(host, AdminReceiver.class));
        } catch (Exception e) {
            return false;
        }
    }

    boolean hasUsageAccess() {
        try {
            AppOpsManager a = (AppOpsManager) host.getSystemService(APP_OPS_SERVICE);
            int mode = a.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), host.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    boolean isAccessibilityEnabled() {
        try {
            String enabled = Settings.Secure.getString(
                    host.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return enabled != null
                    && enabled.toLowerCase(Locale.US).contains(host.getPackageName().toLowerCase(Locale.US));
        } catch (Exception e) {
            return false;
        }
    }

    // BACKLOG: Re-visit remote multi-parent removal authorization, supervisor handshake, and offline challenge recovery.

    void confirmRemoveApp(String method) {
        AlertDialog dlg =
                new AlertDialog.Builder(host)
                        .setTitle("Reset child settings?")
                        .setMessage(
                                "Are you sure you want to reset all Parental-Link supervision and settings on this tablet?\n\nThis will clear local restrictions and return to the first-time setup.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Reset in 3", null)
                        .create();
        dlg.setOnShowListener(di -> {
            Button b = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setEnabled(false);
            final int[] remaining = {3};
            Runnable tick = new Runnable() {
                public void run() {
                    if (!dlg.isShowing())
                        return;
                    if (remaining[0] > 0) {
                        b.setText("Reset in " + remaining[0]);
                        remaining[0]--;
                        host.handler.postDelayed(this, 1000);
                    } else {
                        b.setText("Reset");
                        b.setEnabled(true);
                    }
                }
            };
            tick.run();
            b.setOnClickListener(v -> {
                dlg.dismiss();
                clearChildParentalLinkSettings();
                host.toast("Parental-Link settings reset");
                host.showStart();
            });
        });
        dlg.show();
    }

    void requestChildRemoval(String method) {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        p.edit().putBoolean("childRemovalRequested", true)
                .putString("childRemovalMethod", method)
                .putLong("childRemovalRequestedAt", System.currentTimeMillis())
                .apply();
        host.addLog("Security", "Warning", "Child requested removal of Parental-Link settings",
                "Authorised by: " + method);
        showChildRemovalPending(method);
    }

    void showChildRemovalPending(String method) {
        host.activityViews.base(host.activityViews.tr(R.string.removal_requested));
        host.currentScreen = "child_removal_pending";
        host.root.addView(
                host.activityViews.tv(host.activityViews.tr(R.string.parent_informed_next_connection), 16));
        host.root.addView(
                host.activityViews.tv(host.activityViews.tr(R.string.authorised_by) + ": " + method, 14));
        host.root.addView(host.activityViews.tv(
                "Keep this tablet on the same Wi-Fi until the parent confirms removal. If the parent is not available, you can remove local settings manually below.",
                14));
        Button check = host.activityViews.btn(host.activityViews.tr(R.string.check_again));
        Button force = host.activityViews.btn(host.activityViews.tr(R.string.remove_local_settings_now));
        Button back = host.activityViews.btn(host.activityViews.tr(R.string.back));
        host.root.addView(check);
        host.root.addView(force);
        host.root.addView(back);
        check.setOnClickListener(v -> showChildRemovalPending(method));
        force.setOnClickListener(v -> {
            clearChildParentalLinkSettings();
            host.toast(host.activityViews.tr(R.string.settings_removed_locally));
            host.showStart();
        });
        back.setOnClickListener(v -> host.childHome.showChild());
    }

    void clearChildParentalLinkSettings() {
        try {
            host.getSharedPreferences("rules", 0).edit().clear().apply();
        } catch (Exception ignored) {
        }
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String id = p.getString("localDeviceId", UUID.randomUUID().toString());
        new Thread(() -> {
            try {
                byte[] data = ("FLITE_CHILD_REMOVED|" + id).getBytes(StandardCharsets.UTF_8);
                DatagramSocket ds = new DatagramSocket();
                ds.setBroadcast(true);
                DatagramPacket dp = new DatagramPacket(
                        data, data.length, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT);
                ds.send(dp);
                ds.close();
            } catch (Exception ignored) {
            }
        }).start();
        p.edit().clear().putString("localDeviceId", id).apply();
    }
}
