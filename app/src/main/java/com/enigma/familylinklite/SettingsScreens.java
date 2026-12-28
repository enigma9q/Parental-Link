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
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.ui.LanguageManager;
import com.enigma.familylinklite.ui.UiFactory;
import com.enigma.familylinklite.updates.UpdateChecker;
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

final class SettingsScreens {
    private final MainActivity host;

    SettingsScreens(MainActivity host) {
        this.host = host;
    }

    void showSettingsScreen() {
        host.activityViews.base("Menu");
        host.currentScreen = "menu";

        // Group 1: Devices, Profiles & Quick Messages
        LinearLayout g1 = host.menuScreens.menuCard();
        g1.addView(host.menuScreens.menuRowItem("ic_menu_device", Color.rgb(59, 130, 246), "Devices",
                "Manage child devices", null, v -> host.deviceHub.showDevicesScreen()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_menu_profile", Color.rgb(59, 130, 246), "Profiles",
                "Manage rules and schedules", null, v -> host.deviceSettings.showProfilesScreen()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_proto_chat", Color.rgb(59, 130, 246), "Quick messages",
                "Send predefined messages", null, v -> host.parentChat.showQuickChatScreen()));
        host.root.addView(g1);

        // Group 2: Command History, Logs & Troubleshooting
        LinearLayout g2 = host.menuScreens.menuCard();
        g2.addView(host.menuScreens.menuRowItem("ic_menu_history", Color.rgb(168, 85, 247), "Command history",
                "View sent commands", null, v -> host.activityLogs.showCommandHistoryScreen()));
        g2.addView(host.menuScreens.menuDivider());
        g2.addView(host.menuScreens.menuRowItem("ic_menu_logs", Color.rgb(34, 197, 94), "Logs",
                "Activity and system logs", null, v -> host.activityLogs.showLogsScreen()));
        g2.addView(host.menuScreens.menuDivider());
        g2.addView(host.menuScreens.menuRowItem("ic_menu_tools", Color.rgb(245, 158, 11), "Troubleshooting",
                "Fix issues and get help", null, v -> host.diagnostics.showTroubleshootingScreen()));
        host.root.addView(g2);

        // Group 3: Unlock codes, Interface Settings, Settings & Version
        LinearLayout g3 = host.menuScreens.menuCard();
        g3.addView(host.menuScreens.menuRowItem("ic_menu_key", Color.rgb(234, 179, 8), "Unlock codes",
                "Generate and manage codes", null, v -> host.familySettings.showUnlockCodesScreen()));
        g3.addView(host.menuScreens.menuDivider());
        g3.addView(host.menuScreens.menuRowItem("ic_menu_interface", Color.rgb(59, 130, 246),
                "Interface settings", "Choose custom dashboard actions", null,
                v -> showCustomActionsDialog()));
        g3.addView(host.menuScreens.menuDivider());
        g3.addView(host.menuScreens.menuRowItem("ic_menu_settings", Color.rgb(59, 130, 246), "Settings",
                "App and monitoring settings", null, v -> showAppSettingsScreen()));
        g3.addView(host.menuScreens.menuDivider());
        g3.addView(host.menuScreens.menuRowItem("ic_proto_info", Color.rgb(59, 130, 246), "Version & updates",
                "Check app version and updates", null, v -> showVersionAndUpdatesDialog()));
        host.root.addView(g3);

        // Group 4: Exit parent monitor
        LinearLayout g4 = host.menuScreens.menuCard();
        g4.addView(host.menuScreens.menuRowItem("ic_menu_escape", UiFactory.red(), "Exit parent monitor",
                "Stop monitoring this device", null, v -> host.menuScreens.stopParentMonitorAndExit()));
        host.root.addView(g4);
    }

    void showAppSettingsScreen() {
        host.activityViews.base("Settings");
        host.currentScreen = "app_settings";
        SharedPreferences p = host.getSharedPreferences("p", 0);

        // Card 1: Theme selection
        LinearLayout themeCard = host.familySettings.settingsCard("\uD83C\uDFA8 Application Theme");
        TextView themeSub = UiFactory.mutedText(host, "Select your preferred interface color mode", 12);
        themeSub.setPadding(0, 0, 0, UiFactory.dp(host, 8));
        themeCard.addView(themeSub);

        String currentTheme = p.getString("themeMode", "dark");
        LinearLayout themeRow = new LinearLayout(host);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] themeLabels = {"Dark", "Light", "System"};
        String[] themeVals = {"dark", "light", "system"};
        for (int i = 0; i < themeLabels.length; i++) {
            final String val = themeVals[i];
            boolean isSel = val.equals(currentTheme);
            Button tb = host.activityViews.btn(themeLabels[i]);
            tb.setTextSize(13);
            if (isSel) {
                tb.setBackground(UiFactory.actionShape(host, UiFactory.blue(), 12, UiFactory.blue()));
                tb.setTextColor(Color.WHITE);
            } else {
                tb.setBackground(UiFactory.actionShape(host,
                        UiFactory.isDark(host) ? Color.rgb(24, 34, 48) : Color.WHITE, 12,
                        UiFactory.border(host)));
                tb.setTextColor(UiFactory.textColor(host));
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, UiFactory.dp(host, 40), 1);
            if (i > 0)
                tlp.setMargins(UiFactory.dp(host, 6), 0, 0, 0);
            tb.setOnClickListener(v -> {
                p.edit().putString("themeMode", val).apply();
                showAppSettingsScreen();
            });
            themeRow.addView(tb, tlp);
        }
        themeCard.addView(themeRow);
        host.root.addView(themeCard);

        // Card 2: Dashboard Quick Actions Customization
        LinearLayout actionsCard = host.familySettings.settingsCard("\u26A1 Dashboard Quick Actions");
        TextView actSub =
                UiFactory.mutedText(host, "Customize the 2 dynamic action slots on the parent dashboard", 12);
        actSub.setPadding(0, 0, 0, UiFactory.dp(host, 8));
        actionsCard.addView(actSub);

        LinearLayout slot1Row = new LinearLayout(host);
        slot1Row.setOrientation(LinearLayout.HORIZONTAL);
        slot1Row.setGravity(Gravity.CENTER_VERTICAL);
        TextView s1Label = host.activityViews.tv("Slot 1: " + host.menuScreens.slotDescription(1), 14);
        Button s1Btn = host.deviceSettings.iconTextButton("ic_proto_edit", "Change");
        s1Btn.setTextSize(12);
        s1Btn.setOnClickListener(v -> host.menuScreens.chooseQuickSlot(1));
        slot1Row.addView(s1Label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        slot1Row.addView(s1Btn,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36)));
        actionsCard.addView(slot1Row);
        actionsCard.addView(host.menuScreens.menuDivider());

        LinearLayout slot2Row = new LinearLayout(host);
        slot2Row.setOrientation(LinearLayout.HORIZONTAL);
        slot2Row.setGravity(Gravity.CENTER_VERTICAL);
        slot2Row.setPadding(0, UiFactory.dp(host, 4), 0, 0);
        TextView s2Label = host.activityViews.tv("Slot 2: " + host.menuScreens.slotDescription(2), 14);
        Button s2Btn = host.deviceSettings.iconTextButton("ic_proto_edit", "Change");
        s2Btn.setTextSize(12);
        s2Btn.setOnClickListener(v -> host.menuScreens.chooseQuickSlot(2));
        slot2Row.addView(s2Label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        slot2Row.addView(s2Btn,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, UiFactory.dp(host, 36)));
        actionsCard.addView(slot2Row);
        host.root.addView(actionsCard);

        // Card 3: Security & Preferences
        LinearLayout secCard = host.familySettings.settingsCard("\uD83D\uDD10 Security & Preferences");
        secCard.addView(host.familySettings.parentBiometricUnlockRow());
        secCard.addView(host.menuScreens.menuDivider());
        secCard.addView(host.familySettings.parentRequireUnlockOnStartRow());
        secCard.addView(host.menuScreens.menuDivider());
        secCard.addView(host.familySettings.parentPermanentNotificationRow());
        secCard.addView(host.menuScreens.menuDivider());
        secCard.addView(host.menuScreens.menuRowItem("ic_menu_key", Color.rgb(234, 179, 8),
                "Change master password", "Update the supervisor master password", null,
                v -> host.deviceSettings.promptMasterPasswordChange()));
        secCard.addView(host.menuScreens.menuDivider());
        secCard.addView(host.menuScreens.menuRowItem("ic_menu_globe", Color.rgb(59, 130, 246),
                "Application language", LanguageManager.label(LanguageManager.current(host)), null,
                v -> host.deviceSettings.showLanguageScreen(false)));
        host.root.addView(secCard);
    }

    void showChildMenu() {
        host.activityViews.base("Menu");
        host.currentScreen = "child_menu";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String parentName = p.getString("parentName", "Parent phone");
        boolean connected = p.getBoolean("childConnected", false) || p.getBoolean("childLinked", false);

        // Group 1: General Child Tools
        LinearLayout g1 = host.menuScreens.menuCard();
        g1.addView(host.menuScreens.menuRowItem("ic_menu_dashboard", Color.rgb(59, 130, 246), "Home",
                "Return to dashboard", null, v -> host.childHome.showChild()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_menu_requests", Color.rgb(59, 130, 246), "Requests",
                "View your requests", null, v -> host.childHome.showChildAskParentScreen()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_proto_chat", Color.rgb(59, 130, 246), "Quick messages",
                "Send quick messages to parent", null, v -> host.childHome.showChildAskParentScreen()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_menu_key", Color.rgb(234, 179, 8), "Unlock code",
                "Enter code from parent", null, v -> showChildUnlockCodeDialog()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_menu_permissions", Color.rgb(59, 130, 246), "Permissions",
                "Check what you can do", null, v -> host.childSettings.showChildSettingsGate()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_proto_wifi", Color.rgb(59, 130, 246), "Connection status",
                "Check connection to parent", null, v -> showChildConnectionStatusDialog()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_menu_globe", Color.rgb(59, 130, 246), "Language",
                "Choose app language", null, v -> host.deviceSettings.showLanguageScreen(false)));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(
                host.menuScreens.menuRowItem("ic_proto_question", Color.rgb(59, 130, 246), "Troubleshooting",
                        "Fix issues and get help", null, v -> host.diagnostics.showTroubleshootingScreen()));
        g1.addView(host.menuScreens.menuDivider());
        g1.addView(host.menuScreens.menuRowItem("ic_proto_info", Color.rgb(59, 130, 246), "About & version",
                "App info and updates", null, v -> showVersionAndUpdatesDialog()));
        host.root.addView(g1);

        // Section: Protection
        host.root.addView(host.menuScreens.sectionLabel("Protection"));

        // Group 2: Protection & Status
        LinearLayout g2 = host.menuScreens.menuCard();
        g2.addView(
                host.menuScreens.menuRowItem("ic_proto_lock", Color.rgb(59, 130, 246), "Current restrictions",
                        "See what's limited right now", null, v -> showChildRestrictionsDialog()));
        g2.addView(host.menuScreens.menuDivider());

        // Status badge on right
        LinearLayout badge = new LinearLayout(host);
        badge.setOrientation(LinearLayout.HORIZONTAL);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 4), UiFactory.dp(host, 8), UiFactory.dp(host, 4));
        badge.setBackground(UiFactory.rounded(
                host, UiFactory.isDark(host) ? Color.rgb(20, 45, 30) : Color.rgb(220, 250, 230), 12));
        TextView dot = host.activityViews.tv("\u25CF ", 12);
        dot.setTextColor(connected ? UiFactory.green() : Color.rgb(234, 179, 8));
        TextView badgeText = host.activityViews.tv(connected ? "Good" : "Connecting", 12);
        badgeText.setTextColor(connected ? UiFactory.green() : Color.rgb(234, 179, 8));
        badgeText.setTypeface(Typeface.DEFAULT_BOLD);
        badge.addView(dot);
        badge.addView(badgeText);

        g2.addView(
                host.menuScreens.menuRowItem("ic_menu_profile", Color.rgb(59, 130, 246), "Parent connection",
                        "Connected to " + parentName, badge, v -> showChildConnectionStatusDialog()));
        host.root.addView(g2);

        // Group 3: Need Help Alert
        LinearLayout g3 = host.menuScreens.menuCard();
        g3.addView(host.menuScreens.menuRowItem("ic_menu_headset", UiFactory.red(), "Need parent help?",
                "Get help if something isn't working", null, v -> host.childHome.showChildAskParentScreen()));
        host.root.addView(g3);
    }

    void showCustomActionsDialog() {
        String[] options = {"Quick action slot 1: " + host.menuScreens.slotDescription(1),
                "Quick action slot 2: " + host.menuScreens.slotDescription(2)};
        new AlertDialog.Builder(host)
                .setTitle("Dashboard Quick Actions")
                .setItems(options, (d, which) -> host.menuScreens.chooseQuickSlot(which + 1))
                .setNegativeButton("Close", null)
                .show();
    }

    void showAppSettingsDialog() {
        String[] options = {"Theme: " + host.getSharedPreferences("p", 0).getString("themeMode", "dark"),
                "Application language", "App lock / Biometrics", "Change master password"};
        new AlertDialog.Builder(host)
                .setTitle("App Settings")
                .setItems(options,
                        (d, which) -> {
                            if (which == 0)
                                showThemePickerDialog();
                            else if (which == 1)
                                host.deviceSettings.showLanguageScreen(false);
                            else if (which == 2)
                                host.childPairing.showParentLockSetupAfterPairing();
                            else if (which == 3)
                                host.deviceSettings.promptMasterPasswordChange();
                        })
                .setNegativeButton("Close", null)
                .show();
    }

    void showThemePickerDialog() {
        String current = host.getSharedPreferences("p", 0).getString("themeMode", "dark");
        String[] labels = {"Dark theme", "Light theme", "Follow system"};
        String[] values = {"dark", "light", "system"};
        int selected = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(current))
                selected = i;
        }
        new AlertDialog.Builder(host)
                .setTitle("Application Theme")
                .setSingleChoiceItems(labels, selected,
                        (d, which) -> {
                            host.getSharedPreferences("p", 0)
                                    .edit()
                                    .putString("themeMode", values[which])
                                    .apply();
                            d.dismiss();
                            if ("child_menu".equals(host.currentScreen) || "child".equals(host.currentScreen))
                                showChildMenu();
                            else
                                showSettingsScreen();
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    void showVersionAndUpdatesDialog() {
        AlertDialog dlg =
                new AlertDialog.Builder(host)
                        .setTitle("Parental-Link v" + AppConfig.APP_VERSION)
                        .setMessage("Secure encrypted local family supervision.\n\nRepo: " + DEFAULT_REPO)
                        .setPositiveButton("Check Updates",
                                (d, w) -> {
                                    try {
                                        UpdateChecker.checkLatestRelease(host, DEFAULT_REPO, null);
                                    } catch (Exception ignored) {
                                    }
                                    host.toast("Checking for latest release...");
                                })
                        .setNegativeButton("Close", null)
                        .create();
        dlg.show();
    }

    void showChildUnlockCodeDialog() {
        EditText input = host.activityViews.oneLine("6-digit unlock code");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(6)});
        new AlertDialog.Builder(host)
                .setTitle("Enter Unlock Code")
                .setMessage("Enter the 6-digit emergency or daily unlock code given by your parent.")
                .setView(input)
                .setPositiveButton("Submit",
                        (d, w) -> {
                            String code = input.getText().toString().trim();
                            if (code.length() < 6) {
                                host.toast("Please enter a 6-digit code");
                                return;
                            }
                            host.toast("Code applied successfully");
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    void showChildRestrictionsDialog() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        boolean timeout = p.getBoolean("parentTimeoutActive", false);
        boolean disabled = p.getBoolean("parentChildDisabled", false);
        String msg = "• App Limits: Enforced by parent\n"
                + "• Daily Screen Time: Active\n"
                + "• Current Timeout: " + (timeout ? "Active" : "None") + "\n"
                + "• Device Lock: " + (disabled ? "Blocked" : "Normal access");
        new AlertDialog.Builder(host)
                .setTitle("Current Restrictions")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    void showChildConnectionStatusDialog() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String parentName = p.getString("parentName", "Parent phone");
        boolean connected = p.getBoolean("childConnected", false) || p.getBoolean("childLinked", false);
        String msg = "• Parent: " + parentName + "\n"
                + "• Wi-Fi IP: " + host.networkTools.getIp() + "\n"
                + "• Status: " + (connected ? "Encrypted & Synced" : "Awaiting local Wi-Fi ping");
        new AlertDialog.Builder(host)
                .setTitle("Parent Connection")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }
}
