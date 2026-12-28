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
import com.enigma.familylinklite.security.CryptoUtils;
import com.enigma.familylinklite.services.ChildServerService;
import com.enigma.familylinklite.ui.UiFactory;
import com.enigma.familylinklite.ui.screens.ChildHomeScreen;
import com.enigma.familylinklite.ui.screens.ChildRequestScreen;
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

final class ChildHome {
    private final MainActivity host;

    ChildHome(MainActivity host) {
        this.host = host;
    }

    void showChildAskParentScreen() {
        host.activityViews.base("Ask Parent");
        host.currentScreen = "child_requests";
        ChildRequestScreen.render(host, host.root, new ChildRequestScreen.Actions() {
            public void request(String reason) {
                sendChildRequestToParent(reason);
            }
            public void goBack() {
                showChild();
            }
        });
    }

    void sendChildRequestToParent(String reason) {
        try {
            Intent i = new Intent(host, ChildServerService.class);
            i.setAction("ASK_PARENT_UNLOCK");
            i.putExtra("reason", reason);
            if (Build.VERSION.SDK_INT >= 26)
                host.startForegroundService(i);
            else
                host.startService(i);
            host.toast("Request sent. Keep this device on the same Wi-Fi.");
        } catch (Exception e) {
            host.toast("Request failed");
            host.addLog("Child request failed: " + e.getMessage());
        }
        showChild();
    }

    void reinitialiseChildPairing() {
        try {
            SharedPreferences.Editor e = host.getSharedPreferences("p", 0).edit();
            e.remove("key");
            e.remove("pairCodeEpochMs");
            e.remove("parentKey");
            e.remove("parentIp");
            e.remove("parentName");
            e.remove("parentDeviceId");
            e.remove("childConnected");
            e.remove("childLinked");
            e.remove("pairingMismatch");
            e.remove("pairingMismatchReason");
            e.putString("role", "child");
            e.apply();
            host.key = null;
            host.childPairingDetailsVisible = true;
            startChildService();
            host.toast("New pairing code created");
            host.addLog("Child pairing reinitialised from QR screen");
            showChild();
        } catch (Exception ex) {
            host.toast("Could not reinitialise pairing");
        }
    }

    void changePairingMode() {
        try {
            String id = host.getSharedPreferences("p", 0).getString(
                    "localDeviceId", UUID.randomUUID().toString());
            host.getSharedPreferences("p", 0).edit().clear().putString("localDeviceId", id).apply();
            host.toast("Choose parent or child mode");
            host.showStart();
        } catch (Exception e) {
            host.showStart();
        }
    }

    void showChildRemovalAuthorisationScreen() {
        host.activityViews.base("Removal requested");
        host.currentScreen = "child_removal_authorisation";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.root.addView(host.activityViews.tv(
                "A parent requested to remove this device from Parental-Link monitoring.", 17));
        host.root.addView(host.activityViews.tv(
                "Authorise this only if you intend to stop monitoring on this child device.", 14));
        String reason = p.getString("childRemovalReason", "parent request");
        host.root.addView(host.activityViews.tv("Request: " + reason, 13));
        EditText pass = host.activityViews.oneLine("Master password / parent password");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Button approve = host.activityViews.btn("Authorise removal");
        Button deny = host.activityViews.btn("Keep monitoring");
        host.root.addView(pass);
        host.root.addView(approve);
        host.root.addView(deny);
        approve.setOnClickListener(removalClick -> {
            String saved = host.getSharedPreferences("p", 0).getString(
                    "masterPassword", host.getSharedPreferences("p", 0).getString("parentPassword", ""));
            String entered = pass.getText().toString();
            if (saved.length() > 0 && !saved.equals(entered)) {
                host.toast("Wrong password");
                return;
            }
            authoriseChildRemovalNow();
        });
        deny.setOnClickListener(removalDenyClick -> {
            host.getSharedPreferences("p", 0)
                    .edit()
                    .putBoolean("childRemovalPending", false)
                    .putString("childRemovalReason", "")
                    .apply();
            host.toast("Monitoring kept");
            showChild();
        });
    }

    void authoriseChildRemovalNow() {
        try {
            String id = host.getSharedPreferences("p", 0).getString(
                    "localDeviceId", java.util.UUID.randomUUID().toString());
            host.getSharedPreferences("rules", 0).edit().clear().apply();
            host.getSharedPreferences("p", 0)
                    .edit()
                    .clear()
                    .putString("localDeviceId", id)
                    .putString("role", "child")
                    .apply();
            host.toast("Parental-Link monitoring removed");
            host.addLog("Child authorised parental link removal");
            showChild();
        } catch (Exception ex) {
            host.toast("Could not remove monitoring");
        }
    }

    void showChild() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        if (p.getBoolean("setupCompleted", false)
                || (p.getBoolean("childConnected", false) && !p.getBoolean("childRemovalPending", false))) {
            host.startActivity(new Intent(host, ChildLauncherActivity.class));
            host.finish();
            return;
        }
        host.childSettingsSessionUnlocked = false;
        host.activityViews.base("");
        host.currentScreen = "child";
        listenChildDashboardEvents();
        if (p.getBoolean("childRemovalPending", false)) {
            showChildRemovalAuthorisationScreen();
            return;
        }
        SharedPreferences childPrefs = host.getSharedPreferences("p", 0);
        SharedPreferences.Editor childEdit = childPrefs.edit().putString("role", "child");
        if (!childPrefs.getBoolean("childThemeDefaultSet", false))
            childEdit.putString("themeMode", "light").putBoolean("childThemeDefaultSet", true);
        childEdit.apply();
        startChildService();
        ensureChildKeepAliveAccess();
        boolean connected = p.getBoolean("childConnected", false) || p.getBoolean("childLinked", false)
                || p.getBoolean("childRemovalPending", false);
        if (!connected && !p.getBoolean("setupCompleted", false)) {
            SetupWizard.renderStepHeader(host, host.root, 1, "Scan & Connect");
        }
        ChildHomeScreen.PairViews pv = ChildHomeScreen.render(host, host.root, connected,
                host.childPairingDetailsVisible, p.getString("parentName", "Parent Control"),
                host.childPermissions.childLocalPermissionsOk(),
                v
                -> startChildService(),
                v
                -> host.childSettings.showChildSettingsGate(),
                v
                -> {
                    host.childPairingDetailsVisible = !host.childPairingDetailsVisible;
                    showChild();
                },
                v
                -> host.startActivity(
                        new Intent(host, com.enigma.familylinklite.audio.ChildAudioMessageActivity.class)),
                v
                -> host.startActivity(
                        new Intent(host, com.enigma.familylinklite.chat.ChildChatActivity.class)),
                p.getString("lastParentChat", "").length() > 0,
                v
                -> showChildAskParentScreen(),
                v
                -> host.deviceSettings.showLanguageScreen(false),
                v
                -> host.diagnostics.showTroubleshootingScreen(),
                p.getBoolean("setupCompleted", false) ? v
                -> host.menuScreens.showUserMenu()
                                                      : null,
                host.deviceHub.deviceIconEmoji(p.getString("childIcon", "\uD83D\uDCFA")),
                v -> showChildIconPicker());
        host.childPairCodeView = pv.code;
        host.childCountdownView = pv.countdown;
        host.childQrView = pv.qr;
        host.childPairExpiryView = pv.expiry;
        updateChildPairingViews();
        if (!connected) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button reinitPairingButton = host.activityViews.btn("Refresh code");
            Button modeButton = host.activityViews.btn("Change mode");
            row.addView(reinitPairingButton, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
            row.addView(modeButton, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
            host.root.addView(row);
            reinitPairingButton.setOnClickListener(reinitClick -> reinitialiseChildPairing());
            modeButton.setOnClickListener(v -> changePairingMode());
        }
    }

    void listenChildDashboardEvents() {
        try {
            if (host.br != null)
                host.unregisterReceiver(host.br);
        } catch (Exception ignored) {
        }
        host.br = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                if ("com.enigma.familylinklite.CHILD_PAIRED".equals(i.getAction())) {
                    host.childPairingDetailsVisible = false;
                    if (!host.getSharedPreferences("p", 0).getBoolean("setupCompleted", false)) {
                        host.childPairing.showSetupStep3();
                    } else {
                        showChild();
                    }
                } else
                    host.out(i.getStringExtra("msg"));
            }
        };
        IntentFilter filter = new IntentFilter("com.enigma.familylinklite.LOG");
        filter.addAction("com.enigma.familylinklite.CHILD_PAIRED");
        if (Build.VERSION.SDK_INT >= 33)
            host.registerReceiver(host.br, filter, RECEIVER_NOT_EXPORTED);
        else
            host.registerReceiver(host.br, filter);
    }

    void ensureChildKeepAliveAccess() {
        // Unprompted permission requests removed. All permissions are configured cleanly during Step 3.
    }

    void showChildIconPicker() {
        String current = host.getSharedPreferences("p", 0).getString("childIcon", "\uD83D\uDCFA");
        host.deviceSettings.chooseDeviceIcon(current, icon -> {
            host.getSharedPreferences("p", 0).edit().putString("childIcon", icon).apply();
            host.toast("Icon saved");
            showChild();
        });
    }

    void addChildPublicOptions() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button launcher = host.activityViews.btn("Test launcher");
        Button language = host.activityViews.btn("Language");
        Button theme = host.activityViews.btn("Theme");
        row.addView(launcher, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
        row.addView(language, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
        row.addView(theme, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 46), 1));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(host.getResources().getConfiguration().screenWidthDp >= 600
                                ? UiFactory.dp(host, 420)
                                : ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        host.root.addView(row, lp);
        launcher.setOnClickListener(v -> host.startActivity(new Intent(host, ChildLauncherActivity.class)));
        language.setOnClickListener(v -> host.deviceSettings.showLanguageScreen(false));
        theme.setOnClickListener(v -> showChildThemeScreen());
    }

    void promptParentRelink() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String saved = p.getString("parentPassword", "");
        if (saved.length() == 0) {
            host.toast("Set a parent master password before using recovery");
            return;
        }
        EditText input = host.activityViews.oneLine("Parent master password");
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        new AlertDialog.Builder(host)
                .setTitle("Re-link parent")
                .setMessage(
                        "This authorises one new parent installation for 10 minutes. The child keeps its local restrictions and app settings.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open re-link",
                        (d, w) -> {
                            if (!saved.equals(input.getText().toString().trim())) {
                                host.toast("Wrong password");
                                return;
                            }
                            p.edit().putLong("parentRelinkUntil",
                                            System.currentTimeMillis() + 10L * 60L * 1000L)
                                    .putLong("parentRelinkOpenedAt", System.currentTimeMillis())
                                    .apply();
                            host.childPairingDetailsVisible = true;
                            host.toast(
                                    "Re-link is open for 10 minutes. Scan the pairing QR from the reset parent app.");
                            showChild();
                        })
                .show();
    }

    void showChildThemeScreen() {
        host.activityViews.base("Theme");
        host.currentScreen = "child_theme";
        host.root.addView(UiFactory.mutedText(
                host, "Theme follows the device by default. You can override it here.", 14));
        host.root.addView(host.menuScreens.themeModeRow());
        Button back = host.activityViews.btn("Back");
        host.root.addView(back);
        back.setOnClickListener(v -> showChild());
    }

    void updateChildPairingViews() {
        try {
            byte[] k = host.networkTools.getOrCreateKey();
            String code = host.networkTools.currentPairCode(k);
            long epoch = host.networkTools.pairCodeEpochMs();
            long elapsed = Math.max(0, System.currentTimeMillis() - epoch) % CryptoUtils.PAIR_CODE_WINDOW_MS;
            int remaining = (int) Math.max(1, (CryptoUtils.PAIR_CODE_WINDOW_MS - elapsed) / 1000L);
            String formattedCode =
                    code.length() == 6 ? (code.substring(0, 3) + "  " + code.substring(3)) : code;
            if (host.childPairCodeView != null)
                host.childPairCodeView.setText(formattedCode);
            int mins = remaining / 60;
            int secs = remaining % 60;
            String timeText = String.format(java.util.Locale.US, "%d:%02d", mins, secs);
            if (host.childCountdownView != null)
                host.childCountdownView.setText(
                        "IP: " + host.networkTools.getIp() + " \u2022 Code refreshes in " + timeText);
            if (host.childPairExpiryView != null) {
                host.childPairExpiryView.setProgress(remaining);
                if (Build.VERSION.SDK_INT >= 21) {
                    int c = remaining > 120 ? UiFactory.green()
                                            : (remaining > 45 ? Color.rgb(245, 180, 40) : UiFactory.red());
                    host.childPairExpiryView.setProgressTintList(
                            android.content.res.ColorStateList.valueOf(c));
                }
            }
            if (host.childQrView != null) {
                String ip = host.networkTools.getIp();
                String payload = "family-link://pair?code=" + code + "&ip=" + ip;
                host.childQrView.setImageBitmap(host.networkTools.qrBitmap(payload, 240));
            }
            if ("child".equals(host.currentScreen) && host.childPairCodeView != null)
                host.handler.postDelayed(() -> updateChildPairingViews(), 1000);
        } catch (Exception ignored) {
        }
    }

    void startChildService() {
        try {
            host.networkTools.getOrCreateKey();
            Intent i = new Intent(host, ChildServerService.class);
            if (Build.VERSION.SDK_INT >= 26)
                host.startForegroundService(i);
            else
                host.startService(i);
            host.toast("Child server running");
        } catch (Exception e) {
            host.toast("Server start failed");
            host.out(e.getMessage());
        }
    }

    String currentAppDisplay() {
        String app = host.getSharedPreferences("p", 0).getString("lastCurrentApp", "");
        return app.length() > 0 ? app : "unknown";
    }
}
