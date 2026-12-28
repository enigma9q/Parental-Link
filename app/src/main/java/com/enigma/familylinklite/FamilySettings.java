package com.enigma.familylinklite;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.devices.DeviceProfile;
import com.enigma.familylinklite.services.ParentMonitorService;
import com.enigma.familylinklite.ui.LanguageManager;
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

final class FamilySettings {
    private final MainActivity host;

    FamilySettings(MainActivity host) {
        this.host = host;
    }

    LinearLayout settingsCard(String title) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiFactory.dp(host, 16), UiFactory.dp(host, 14), UiFactory.dp(host, 16),
                UiFactory.dp(host, 14));
        card.setBackground(UiFactory.actionShape(host, UiFactory.panel(host), 16, UiFactory.border(host)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, 0, 0, UiFactory.dp(host, 14));
        card.setLayoutParams(clp);
        if (title != null && title.length() > 0) {
            TextView header = host.activityViews.tv(title, 13);
            header.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            header.setTextColor(UiFactory.blue());
            header.setPadding(0, 0, 0, UiFactory.dp(host, 8));
            card.addView(header);
        }
        return card;
    }

    void showDetailedSettingsScreen() {
        host.activityViews.base("Settings");
        host.currentScreen = "settings";
        SharedPreferences p = host.getSharedPreferences("p", 0);

        // 1. Appearance Card
        LinearLayout appCard = settingsCard("🎨 Appearance & Language");
        TextView themeLbl = UiFactory.mutedText(host, "Application Theme", 12);
        appCard.addView(themeLbl);
        appCard.addView(host.menuScreens.themeModeRow());
        View div1 = host.menuScreens.menuDivider();
        div1.setPadding(0, UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8));
        appCard.addView(div1);
        TextView langLbl = UiFactory.mutedText(host, "Interface Language", 12);
        appCard.addView(langLbl);
        appCard.addView(languageOptions(false));
        host.root.addView(appCard);

        // 2. Extra Dashboard Actions Card
        LinearLayout actionCard = settingsCard("⚡ Dashboard Extra Actions");
        TextView actionHelp =
                UiFactory.mutedText(host, "Customize the quick action slots on the parent dashboard.", 12);
        actionHelp.setPadding(0, 0, 0, UiFactory.dp(host, 6));
        actionCard.addView(actionHelp);
        actionCard.addView(host.menuScreens.settingsRow("Quick Action Slot 1",
                host.menuScreens.slotDescription(1) + "  (Tap to change)",
                v -> host.menuScreens.chooseQuickSlot(1)));
        actionCard.addView(host.menuScreens.menuDivider());
        actionCard.addView(host.menuScreens.settingsRow("Quick Action Slot 2",
                host.menuScreens.slotDescription(2) + "  (Tap to change)",
                v -> host.menuScreens.chooseQuickSlot(2)));
        host.root.addView(actionCard);

        // 3. Security & App Lock Card
        LinearLayout lockCard = settingsCard("🔒 Security & Lock");
        lockCard.addView(parentBiometricUnlockRow());
        lockCard.addView(host.menuScreens.menuDivider());
        lockCard.addView(parentRequireUnlockOnStartRow());
        host.root.addView(lockCard);

        // 4. Background Monitoring Card
        LinearLayout monitorCard = settingsCard("📡 Service & Monitoring");
        monitorCard.addView(parentPermanentNotificationRow());
        host.root.addView(monitorCard);

        // 5. Version & Updates Card
        LinearLayout verCard = settingsCard("ℹ️ Version & Updates");
        String latest = p.getString("latestVersion", "");
        TextView version = UiFactory.mutedText(
                host, "Current: " + APP_VERSION + (latest.length() > 0 ? "   Latest: " + latest : ""), 13);
        version.setPadding(0, 0, 0, UiFactory.dp(host, 8));
        verCard.addView(version);
        Button update = host.menuScreens.menuButton("updates");
        boolean updateReady = latest.length() > 0 && !latest.equals(APP_VERSION);
        update.setText(updateReady ? "Open latest release" : "Check for updates");
        verCard.addView(update);
        update.setOnClickListener(v -> {
            String url = host.getSharedPreferences("p", 0).getString("latestReleaseUrl", "");
            if (updateReady && url.length() > 0)
                host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            else
                host.checkLatestRelease(DEFAULT_REPO, version);
        });
        host.root.addView(verCard);

        // 6. Reset & Management Card
        LinearLayout dangerCard = settingsCard("⚠️ Reset Parental-Link");
        TextView dangerHelp = UiFactory.mutedText(
                host, "Clears local connections and resets the app to the first-time setup wizard.", 12);
        dangerHelp.setPadding(0, 0, 0, UiFactory.dp(host, 8));
        dangerCard.addView(dangerHelp);
        Button resetBtn = UiFactory.button(host, "Delete local Parental-Link settings");
        resetBtn.setTextColor(UiFactory.red());
        resetBtn.setOnClickListener(v -> confirmRemoveParentalControl());
        dangerCard.addView(resetBtn);
        host.root.addView(dangerCard);
    }

    void showLauncherSettingsScreen() {
        host.activityViews.base("Launcher");
        host.currentScreen = "launcher_settings";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        host.root.addView(UiFactory.mutedText(host,
                "These settings apply to " + new DeviceProfile(host).childNickname()
                        + " and are sent over the encrypted child connection.",
                14));
        CheckBox swipe = new CheckBox(host);
        swipe.setText("Swipe up opens app drawer");
        swipe.setTextColor(UiFactory.textColor(host));
        swipe.setTextSize(15);
        swipe.setChecked(p.getBoolean("childLauncherSwipe", true));
        CheckBox compact = new CheckBox(host);
        compact.setText("Use compact app rows");
        compact.setTextColor(UiFactory.textColor(host));
        compact.setTextSize(15);
        compact.setChecked(p.getBoolean("childLauncherCompact", false));
        host.root.addView(swipe);
        host.root.addView(host.menuScreens.menuDivider());
        host.root.addView(compact);
        Button apply = host.menuScreens.menuButton("launcher_settings");
        apply.setText("Apply to child launcher");
        host.root.addView(apply);
        apply.setOnClickListener(v -> {
            boolean s = swipe.isChecked(), c = compact.isChecked();
            p.edit().putBoolean("childLauncherSwipe", s).putBoolean("childLauncherCompact", c).apply();
            String payload = "swipe=" + (s ? "1" : "0") + "|compact=" + (c ? "1" : "0");
            host.parentCommands.cmdWithCallback("launcher_config", payload,
                    resp
                    -> {
                        host.toast("Launcher updated");
                        host.menuScreens.showDeviceActionsMenu();
                    },
                    err -> {
                        host.toast("Launcher update failed");
                        host.out(err);
                    });
        });
    }

    CheckBox parentBiometricUnlockRow() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        CheckBox box = new CheckBox(host);
        box.setText(host.parentLock.canUseDeviceCredential()
                        ? "Unlock with biometrics/device credential\nMaster password remains the fallback"
                        : "Unlock with biometrics unavailable\nSet a secure screen lock on this phone first");
        box.setTextColor(UiFactory.textColor(host));
        box.setTextSize(15);
        box.setChecked(
                host.parentLock.canUseDeviceCredential() && p.getBoolean("parentBiometricUnlock", false));
        box.setEnabled(host.parentLock.canUseDeviceCredential());
        box.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 4), UiFactory.dp(host, 8), UiFactory.dp(host, 4));
        box.setOnCheckedChangeListener((button, checked) -> {
            if (checked) {
                p.edit().putBoolean("parentBiometricUnlock", true)
                        .putBoolean("parentLockConfigured", true)
                        .apply();
                return;
            }
            if (p.getBoolean("parentBiometricUnlock", false)) {
                button.setChecked(true);
                host.pendingSecureAction = "disable_parent_biometric";
                host.authPromptLaunched = false;
                host.parentLock.showParentAppLock();
            } else
                p.edit().putBoolean("parentBiometricUnlock", false)
                        .putBoolean("parentLockConfigured", true)
                        .apply();
        });
        return box;
    }

    CheckBox parentRequireUnlockOnStartRow() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        CheckBox box = new CheckBox(host);
        box.setText("Require password on app startup\nMaster password prompt on app startup and resume");
        box.setTextColor(UiFactory.textColor(host));
        box.setTextSize(15);
        box.setChecked(p.getBoolean("requireUnlockOnStart", true));
        box.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 4), UiFactory.dp(host, 8), UiFactory.dp(host, 4));
        box.setOnCheckedChangeListener((button, checked) -> {
            boolean current = host.getSharedPreferences("p", 0).getBoolean("requireUnlockOnStart", true);
            if (checked != current) {
                button.setChecked(current);
                host.pendingSecureAction = "toggle_require_unlock_on_start";
                host.authPromptLaunched = false;
                host.parentLock.showParentAppLock();
            }
        });
        return box;
    }

    CheckBox parentPermanentNotificationRow() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        CheckBox box = new CheckBox(host);
        box.setText("Permanent parent notification\nKeep parent monitor visible");
        box.setTextColor(UiFactory.textColor(host));
        box.setTextSize(15);
        box.setChecked(p.getBoolean("parentPermanentNotification", false));
        box.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 4), UiFactory.dp(host, 8), UiFactory.dp(host, 4));
        box.setOnCheckedChangeListener((button, checked) -> {
            p.edit().putBoolean("parentPermanentNotification", checked).apply();
            if (checked)
                host.startService(new Intent(host, ParentMonitorService.class));
            else
                stopParentMonitorAndExitNotificationOnly();
        });
        return box;
    }

    void stopParentMonitorAndExitNotificationOnly() {
        try {
            host.stopService(new Intent(host, ParentMonitorService.class));
        } catch (Exception ignored) {
        }
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            if (nm != null)
                nm.cancel(ParentMonitorService.NOTIFICATION_ID);
        } catch (Exception ignored) {
        }
    }

    RadioGroup languageOptions(boolean targetChild) {
        RadioGroup group = new RadioGroup(host);
        group.setOrientation(RadioGroup.VERTICAL);
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String current = targetChild ? p.getString("childLanguage", "system") : LanguageManager.current(host);
        String[] values = {"system", "en", "el", "fr"};
        for (String val : values) {
            RadioButton rb = new RadioButton(host);
            rb.setId(View.generateViewId());
            rb.setText(LanguageManager.label(val));
            rb.setTextColor(UiFactory.textColor(host));
            rb.setTag(val);
            group.addView(rb);
            if (val.equals(current))
                group.check(rb.getId());
        }
        group.setOnCheckedChangeListener((g, id) -> {
            RadioButton rb = g.findViewById(id);
            if (rb == null)
                return;
            String lang = String.valueOf(rb.getTag());
            if (targetChild) {
                p.edit().putString("childLanguage", lang).apply();
                host.parentCommands.cmd("set_language", lang);
            } else {
                LanguageManager.set(host, lang);
                host.recreate();
            }
        });
        return group;
    }

    // BACKLOG: Re-visit remote multi-parent removal authorization, supervisor handshake, and offline challenge recovery.

    void confirmRemoveParentalControl() {
        String devices = childDeviceListText();
        StringBuilder msg = new StringBuilder();
        msg.append(
                "Are you sure you want to reset and delete all Parental-Link settings on this device?\n\n");
        msg.append(
                "This will clear all local configuration, paired connections, and return to the first-time setup.\n");
        if (devices.trim().length() > 0) {
            msg.append("\nAssociated devices:\n").append(devices);
        }
        AlertDialog dlg = new AlertDialog.Builder(host)
                                  .setTitle("Reset Parental-Link?")
                                  .setMessage(msg.toString())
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
                resetLocalParentalLinkData();
            });
        });
        dlg.show();
    }

    String childDeviceListText() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String nickname = p.getString("childNickname", "Child device");
        String ip = p.getString("childIp", "");
        String line = "- " + nickname + (ip.length() > 0 ? " (" + ip + ")" : "");
        return line + "\n";
    }

    void resetLocalParentalLinkData() {
        try {
            host.stopService(new Intent(host, ParentMonitorService.class));
        } catch (Exception ignored) {
        }
        host.getSharedPreferences("p", 0).edit().clear().apply();
        host.unlockedThisRun = false;
        host.authPromptLaunched = false;
        host.childIp = "";
        host.key = null;
        host.toast("Parental-Link settings removed");
        host.showStart();
    }

    void showUnlockCodesScreen() {
        host.activityViews.base("Unlock codes");
        host.currentScreen = "unlock_codes";
        TextView current = host.activityViews.tv("Generating...", 30);
        current.setGravity(Gravity.CENTER);
        host.root.addView(current);
        View bar = new View(host);
        bar.setBackgroundColor(UiFactory.green());
        host.root.addView(bar,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 8)));
        Button gen = host.menuScreens.menuButton("unlock_codes");
        gen.setText("Generate new code");
        host.root.addView(gen);
        gen.setOnClickListener(v -> generateUnlockCode(current, bar));
        generateUnlockCode(current, bar);
        host.root.addView(host.log);
    }

    void generateUnlockCode(TextView current, View bar) {
        String who = host.getSharedPreferences("p", 0).getString("parentName", "Parent Control");
        host.parentCommands.cmdWithCallback("otp_generate", who,
                resp
                -> {
                    String code = resp.replace("OTP:", "").trim();
                    current.setText(code.length() > 0 ? code : "No code returned");
                    host.addLog("One-time unlock code generated");
                    startCodeTimer(bar, 300000L);
                },
                err -> {
                    current.setText("Failed to generate code");
                    host.out(err);
                });
    }

    void startCodeTimer(View bar, long totalMs) {
        long start = System.currentTimeMillis();
        int full = Math.max(1, host.getResources().getDisplayMetrics().widthPixels - UiFactory.dp(host, 28));
        Runnable tick = new Runnable() {
            public void run() {
                if (bar.getParent() == null)
                    return;
                long elapsed = System.currentTimeMillis() - start;
                float left = Math.max(0f, 1f - (float) elapsed / (float) totalMs);
                int w = Math.max(UiFactory.dp(host, 8), (int) (full * left));
                ViewGroup.LayoutParams lp = bar.getLayoutParams();
                lp.width = w;
                bar.setLayoutParams(lp);
                bar.setBackgroundColor(left > 0.5f
                                ? UiFactory.green()
                                : (left > 0.2f ? Color.rgb(245, 180, 40) : UiFactory.red()));
                if (left > 0)
                    host.handler.postDelayed(this, 1000);
            }
        };
        tick.run();
    }

    // 0 = User/Installed apps, 1 = All apps, 2 = System apps
}
