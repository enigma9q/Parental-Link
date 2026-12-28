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

final class MenuScreens {
    private final MainActivity host;

    MenuScreens(MainActivity host) {
        this.host = host;
    }

    void showUserMenu() {
        SharedPreferences prefs = host.getSharedPreferences("p", 0);
        String role = prefs.getString("role", "");
        if ("child".equals(role)) {
            host.settingsScreens.showChildMenu();
        } else {
            host.settingsScreens.showSettingsScreen();
        }
    }

    LinearLayout menuCard() {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiFactory.actionShape(host, UiFactory.panel(host), 16, UiFactory.border(host)));
        card.setPadding(
                UiFactory.dp(host, 14), UiFactory.dp(host, 4), UiFactory.dp(host, 14), UiFactory.dp(host, 4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, UiFactory.dp(host, 12));
        card.setLayoutParams(lp);
        return card;
    }

    LinearLayout menuRowItem(String iconName, int iconColor, String title, String subtitle, View rightWidget,
            View.OnClickListener click) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiFactory.dp(host, 6), 0, UiFactory.dp(host, 6));
        row.setOnClickListener(click);

        // Colored icon
        ImageView iv = host.parentDashboard.protoIcon(iconName, iconColor, 20);
        LinearLayout.LayoutParams ilp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 24), UiFactory.dp(host, 24));
        ilp.setMargins(0, 0, UiFactory.dp(host, 10), 0);
        row.addView(iv, ilp);

        // Title + Subtitle
        LinearLayout textBox = new LinearLayout(host);
        textBox.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = host.activityViews.tv(title, 15);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(iconColor == UiFactory.red() ? UiFactory.red() : UiFactory.textColor(host));
        TextView subTv = UiFactory.mutedText(host, subtitle, 12);
        textBox.addView(titleTv);
        textBox.addView(subTv);
        row.addView(textBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Chevron or custom widget
        if (rightWidget != null) {
            row.addView(rightWidget);
        } else {
            TextView chevron = host.activityViews.tv("\u203A", 20);
            chevron.setTextColor(UiFactory.mutedTextColor(host));
            chevron.setPadding(UiFactory.dp(host, 4), 0, UiFactory.dp(host, 2), 0);
            row.addView(chevron);
        }
        return row;
    }

    View menuDivider() {
        View v = new View(host);
        v.setBackgroundColor(UiFactory.border(host));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(UiFactory.dp(host, 4), 0, UiFactory.dp(host, 4), 0);
        v.setLayoutParams(lp);
        return v;
    }

    TextView sectionLabel(String text) {
        TextView v = UiFactory.mutedText(host, text.toUpperCase(java.util.Locale.US), 12);
        v.setPadding(
                UiFactory.dp(host, 8), UiFactory.dp(host, 12), UiFactory.dp(host, 8), UiFactory.dp(host, 4));
        return v;
    }

    Button menuButton(String action) {
        String label = menuLabel(action);
        String[] parts = label.split("\\n", 2);
        String title = parts[0];
        String sub = parts.length > 1 ? parts[1] : "";
        String drawable = menuIconDrawable(action);
        int res = drawable.length() > 0
                ? host.getResources().getIdentifier(drawable, "drawable", host.getPackageName())
                : 0;
        String text =
                (res == 0 ? menuIcon(action) + "  " : "") + title + (sub.length() > 0 ? "\n" + sub : "");
        android.text.SpannableString span = new android.text.SpannableString(text);
        int titleStart = text.indexOf(title);
        if (titleStart >= 0) {
            span.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), titleStart,
                    titleStart + title.length(), 0);
            span.setSpan(new android.text.style.RelativeSizeSpan(1.08f), titleStart,
                    titleStart + title.length(), 0);
        }
        if (sub.length() > 0) {
            int subStart = text.indexOf(sub);
            if (subStart >= 0) {
                span.setSpan(
                        new android.text.style.RelativeSizeSpan(0.88f), subStart, subStart + sub.length(), 0);
                span.setSpan(new android.text.style.ForegroundColorSpan(UiFactory.mutedTextColor(host)),
                        subStart, subStart + sub.length(), 0);
            }
        }
        Button b = host.activityViews.btn("");
        b.setText(span);
        if (res != 0) {
            android.graphics.drawable.Drawable icon = host.getDrawable(res);
            if (icon != null) {
                icon.setTint(UiFactory.blue());
                icon.setBounds(0, 0, UiFactory.dp(host, 24), UiFactory.dp(host, 24));
                b.setCompoundDrawables(icon, null, null, null);
                b.setCompoundDrawablePadding(UiFactory.dp(host, 12));
            }
        }
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        b.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setTextColor(UiFactory.textColor(host));
        b.setTextSize(14);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 62));
        lp.setMargins(0, 0, 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    String menuLabel(String action) {
        if (action.equals("dashboard"))
            return "Dashboard\n" + new DeviceProfile(host).childNickname();
        if (action.equals("child_home"))
            return "Home\nReturn to child dashboard";
        if (action.equals("change_mode"))
            return "Change mode\nChoose parent or child setup";
        if (action.equals("child_requests"))
            return "Requests\nView requests to parent";
        if (action.equals("permissions"))
            return "Check permissions\nReview required access";
        if (action.equals("language"))
            return "Application Language\nChoose app language";
        if (action.equals("ping"))
            return "Ring device\nPlay a loud sound on the child device";
        if (action.equals("media_volume"))
            return "Media volume\nAdjust media volume";
        if (action.equals("mute_toggle"))
            return host.getSharedPreferences("p", 0).getBoolean("parentMediaMuted", false)
                    ? "Unmute\nRestore media sound"
                    : "Mute\nMute media sound";
        if (action.equals("enable_device"))
            return "Enable device\nTurn on normal access";
        if (action.equals("stop_timeout"))
            return "Stop timeout\nEnd the current timeout";
        if (action.equals("disable_use"))
            return "Block device\nBlock device use";
        if (action.equals("lock_timeout"))
            return "Timeout\nStart a timed break";
        if (action.equals("remove_all_limitations"))
            return "Remove all limitations\nLift restrictions temporarily";
        if (action.equals("free_use_now"))
            return "Free use now\nGrant free use";
        if (action.equals("launcher_settings"))
            return "Launcher\nChoose child launcher behavior";
        if (action.equals("interface_settings"))
            return "Interface settings\nChoose custom dashboard actions";
        if (action.equals("notification_settings"))
            return "Notification settings\nAllow noisy parent alerts";
        if (action.equals("devices"))
            return host.activityViews.tr(R.string.menu_devices) + "\nManage child devices";
        if (action.equals("blocked_apps"))
            return host.activityViews.tr(R.string.menu_blocked_apps) + "\nLimits, timeouts and blocks";
        if (action.equals("quick_chat"))
            return "Chat\nSend a message";
        if (action.equals("command_history"))
            return host.activityViews.tr(R.string.menu_command_history) + "\nView sent commands";
        if (action.equals("logs"))
            return host.activityViews.tr(R.string.menu_logs) + "\nActivity and system logs";
        if (action.equals("troubleshooting"))
            return host.activityViews.tr(R.string.menu_troubleshooting) + "\nCheck this child device";
        if (action.equals("updates"))
            return host.activityViews.tr(R.string.menu_version_updates) + "\nCheck app version and updates";
        if (action.equals("profiles"))
            return host.activityViews.tr(R.string.menu_profiles) + "\nSend to all devices";
        if (action.equals("profiles_device"))
            return host.activityViews.tr(R.string.menu_profiles) + "\nSend to "
                    + new DeviceProfile(host).childNickname();
        if (action.equals("unlock_codes"))
            return host.activityViews.tr(R.string.menu_unlock_codes) + "\nGenerate codes for this device";
        if (action.equals("settings"))
            return "Settings\nTheme, language and app options";
        if (action.equals("add_device"))
            return host.activityViews.tr(R.string.menu_add_device);
        if (action.equals("exit_parent_monitor"))
            return host.activityViews.tr(R.string.menu_exit_parent_monitor) + "\nStop monitoring service";
        if (action.equals("exit"))
            return host.activityViews.tr(R.string.menu_exit);
        return action;
    }

    String menuIcon(String action) {
        if (action.equals("dashboard"))
            return "\u2302";
        if (action.equals("devices"))
            return "\u25AF";
        if (action.equals("profiles") || action.equals("profiles_device"))
            return "\u25CE";
        if (action.equals("quick_chat"))
            return "\u25B6";
        if (action.equals("logs"))
            return "\u2630";
        if (action.equals("troubleshooting"))
            return "!";
        if (action.equals("unlock_codes"))
            return "#";
        if (action.equals("settings") || action.equals("interface_settings") || action.equals("language"))
            return "\u2699";
        if (action.equals("blocked_apps"))
            return "\u2298";
        if (action.equals("free_use_now") || action.equals("remove_all_limitations"))
            return "\u2713";
        if (action.equals("exit_parent_monitor"))
            return "\u2715";
        return "\u2022";
    }

    String menuIconDrawable(String action) {
        if (action.equals("dashboard"))
            return "ic_menu_dashboard";
        if (action.equals("devices"))
            return "ic_menu_device";
        if (action.equals("profiles") || action.equals("profiles_device"))
            return "ic_menu_profile";
        if (action.equals("quick_chat"))
            return "ic_proto_chat";
        if (action.equals("logs"))
            return "ic_menu_logs";
        if (action.equals("troubleshooting"))
            return "ic_proto_question";
        if (action.equals("unlock_codes"))
            return "ic_menu_key";
        if (action.equals("launcher_settings"))
            return "ic_menu_dashboard";
        if (action.equals("settings") || action.equals("interface_settings") || action.equals("language"))
            return "ic_menu_settings";
        if (action.equals("blocked_apps"))
            return "ic_proto_lock";
        if (action.equals("free_use_now"))
            return "ic_menu_free";
        if (action.equals("remove_all_limitations"))
            return "ic_menu_escape";
        if (action.equals("exit_parent_monitor") || action.equals("exit"))
            return "ic_proto_power";
        if (action.equals("ping"))
            return "ic_proto_ping";
        if (action.equals("media_volume"))
            return "ic_proto_volume";
        if (action.equals("mute_toggle"))
            return host.getSharedPreferences("p", 0).getBoolean("parentMediaMuted", false) ? "ic_proto_volume"
                                                                                           : "ic_proto_mute";
        if (action.equals("lock_timeout") || action.equals("stop_timeout"))
            return "ic_proto_hourglass";
        if (action.equals("enable_device") || action.equals("disable_use"))
            return "ic_proto_power";
        return "";
    }

    String shortMenuLabel(String action) {
        String m = menuLabel(action);
        int i = m.indexOf('\n');
        return i >= 0 ? m.substring(0, i) : m;
    }

    String slotDescription(int slot) {
        String v = host.getSharedPreferences("p", 0).getString("quickSlot" + slot, "");
        return v.length() == 0 ? "+ Choose action" : shortMenuLabel(v);
    }

    void chooseQuickSlot(int slot) {
        String[] actions = {"Clear slot", "Ring device", "Media volume", "Mute / unmute", "Chat",
                "Manage apps", "Free use now", "Remove all limitations", "Devices", "Profiles",
                "Troubleshooting"};
        String[] values = {"", "ping", "media_volume", "mute_toggle", "quick_chat", "blocked_apps",
                "free_use_now", "remove_all_limitations", "devices", "profiles", "troubleshooting"};
        new AlertDialog.Builder(host)
                .setTitle("Quick action slot " + slot)
                .setItems(actions,
                        (d, which) -> {
                            host.getSharedPreferences("p", 0)
                                    .edit()
                                    .putString("quickSlot" + slot, values[which])
                                    .apply();
                            if ("menu".equals(host.currentScreen))
                                host.settingsScreens.showSettingsScreen();
                            else
                                host.parentDashboard.showJavaDashboardPrototype();
                        })
                .show();
    }

    void attachDashboardSwipe(View v) {
        if (v == null)
            return;
        v.setOnTouchListener((view, event) -> {
            if (!"dashboard".equals(host.currentScreen))
                return false;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    host.swipeStartX = event.getX();
                    host.swipeStartY = event.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    float dx = event.getX() - host.swipeStartX;
                    float dy = event.getY() - host.swipeStartY;
                    if (Math.abs(dx) > 160 && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                        host.settingsScreens.showSettingsScreen();
                        return true;
                    }
                    return false;
            }
            return false;
        });
    }

    void handleMenuAction(String action) {
        if (action.equals("dashboard"))
            host.parentDashboard.showJavaDashboardPrototype();
        else if (action.equals("child_home"))
            host.childHome.showChild();
        else if (action.equals("change_mode"))
            host.childHome.changePairingMode();
        else if (action.equals("child_requests"))
            host.childHome.showChildAskParentScreen();
        else if (action.equals("permissions"))
            host.childSettings.showChildSettingsGate();
        else if (action.equals("language"))
            host.settingsScreens.showSettingsScreen();
        else if (action.equals("media_volume"))
            host.mediaControls.showVolumeScreen();
        else if (action.equals("mute_toggle"))
            toggleMediaMute();
        else if (action.equals("enable_device"))
            host.parentCommands.cmdWithCallback("enable_use", "menu",
                    resp
                    -> {
                        host.dashboardSync.setLocalLockState(false);
                        host.dashboardSync.setLocalTimeoutState(false);
                        host.toast("Device enabled");
                        host.parentDashboard.showConnectedParent(false);
                    },
                    err -> {
                        host.toast("Enable failed");
                        host.out(err);
                    });
        else if (action.equals("disable_use"))
            host.parentCommands.cmdWithCallback("disable_use", "24h",
                    resp
                    -> {
                        host.dashboardSync.setLocalLockState(true);
                        host.toast("Device disabled");
                        host.parentDashboard.showConnectedParent(false);
                    },
                    err -> {
                        host.toast("Disable failed");
                        host.out(err);
                    });
        else if (action.equals("stop_timeout"))
            host.parentCommands.cmdWithCallback("stop_timeout", "menu",
                    resp
                    -> {
                        host.dashboardSync.setLocalTimeoutState(false);
                        host.toast("Timeout stopped");
                        host.parentDashboard.showConnectedParent(false);
                    },
                    err -> {
                        host.toast("Stop timeout failed");
                        host.out(err);
                    });
        else if (action.equals("lock_timeout"))
            host.mediaControls.showTimeoutDialog();
        else if (action.equals("remove_all_limitations"))
            host.deviceSettings.confirmRemoveAllLimitationsCommand();
        else if (action.equals("logs") || action.equals("command_history"))
            host.activityLogs.showLogsScreen();
        else if (action.equals("troubleshooting"))
            host.diagnostics.showTroubleshootingScreen();
        else if (action.equals("updates"))
            host.settingsScreens.showSettingsScreen();
        else if (action.equals("devices"))
            host.deviceHub.showDevicesScreen();
        else if (action.equals("add_device"))
            host.childPairing.showParentConnection("");
        else if (action.equals("blocked_apps"))
            host.appRestrictions.showBlockedAppsScreen();
        else if (action.equals("launcher_settings"))
            host.familySettings.showLauncherSettingsScreen();
        else if (action.equals("quick_chat"))
            host.parentChat.showQuickChatScreen();
        else if (action.equals("ping"))
            host.parentCommands.cmd("ping", "start");
        else if (action.equals("profiles")) {
            host.getSharedPreferences("p", 0).edit().putBoolean("profileSendAll", true).apply();
            host.deviceSettings.showProfilesScreen();
        } else if (action.equals("profiles_device")) {
            host.getSharedPreferences("p", 0).edit().putBoolean("profileSendAll", false).apply();
            host.deviceSettings.showProfilesScreen();
        } else if (action.equals("unlock_codes"))
            host.familySettings.showUnlockCodesScreen();
        else if (action.equals("interface_settings") || action.equals("settings")) {
            if ("child".equals(host.getSharedPreferences("p", 0).getString("role", "")))
                host.childSettings.showChildSettingsGate();
            else
                host.settingsScreens.showSettingsScreen();
        } else if (action.equals("free_use_now"))
            host.parentCommands.cmdWithCallback("remove_all_limitations", "free_use_now",
                    resp
                    -> {
                        host.dashboardSync.setLocalLockState(false);
                        host.dashboardSync.setLocalTimeoutState(false);
                        host.toast("Free use enabled");
                        host.parentDashboard.showConnectedParent(false);
                    },
                    err -> {
                        host.toast("Free use failed");
                        host.out(err);
                    });
        else if (action.equals("notification_settings"))
            host.parentNotifications.openAppNotificationSettings();
        else if (action.equals("exit_parent_monitor"))
            stopParentMonitorAndExit();
        else if (action.equals("exit")) {
            host.moveTaskToBack(true);
        } else
            host.toast(action + " will be added later");
    }

    void toggleMediaMute() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        boolean muted = p.getBoolean("parentMediaMuted", false);
        if (muted) {
            host.parentCommands.cmdWithCallback("volume",
                    "media|" + p.getInt("volume_current_media", 50) + "|unmute",
                    resp
                    -> {
                        p.edit().putBoolean("parentMediaMuted", false).apply();
                        host.toast("Unmuted");
                        host.parentDashboard.showJavaDashboardPrototype();
                    },
                    err -> {
                        host.toast("Unmute failed");
                        host.out(err);
                    });
        } else {
            host.parentCommands.cmdWithCallback("volume", "media|0|mute",
                    resp
                    -> {
                        p.edit().putBoolean("parentMediaMuted", true).apply();
                        host.toast("Muted");
                        host.parentDashboard.showJavaDashboardPrototype();
                    },
                    err -> {
                        host.toast("Mute failed");
                        host.out(err);
                    });
        }
    }

    void stopParentMonitorAndExit() {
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
        host.addLog("Parent monitor stopped");
        host.toast("Parent monitor stopped");
        host.handler.postDelayed(() -> {
            try {
                host.finishAndRemoveTask();
            } catch (Exception e) {
                host.finish();
            }
        }, 250);
    }

    RadioGroup themeModeRow() {
        RadioGroup group = new RadioGroup(host);
        group.setOrientation(RadioGroup.VERTICAL);
        String current = host.getSharedPreferences("p", 0).getString("themeMode", "dark");
        String[] labels = {"Dark", "Light", "System"};
        String[] values = {"dark", "light", "system"};
        for (int i = 0; i < labels.length; i++) {
            RadioButton rb = new RadioButton(host);
            rb.setId(View.generateViewId());
            rb.setText(labels[i]);
            rb.setTextColor(UiFactory.textColor(host));
            rb.setTag(values[i]);
            group.addView(rb);
            if (values[i].equals(current))
                group.check(rb.getId());
        }
        group.setOnCheckedChangeListener((g, id) -> {
            RadioButton rb = g.findViewById(id);
            if (rb != null) {
                host.getSharedPreferences("p", 0)
                        .edit()
                        .putString("themeMode", String.valueOf(rb.getTag()))
                        .apply();
                if ("child_menu".equals(host.currentScreen) || "child_theme".equals(host.currentScreen))
                    host.settingsScreens.showChildMenu();
                else
                    host.settingsScreens.showSettingsScreen();
            }
        });
        return group;
    }

    TextView settingsRow(String title, String sub, View.OnClickListener click) {
        TextView row = host.activityViews.tv(title + "\n" + sub + "   >", 15);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        row.setBackgroundColor(Color.TRANSPARENT);
        row.setPadding(UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8), 0);
        row.setOnClickListener(click);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiFactory.dp(host, 62));
        lp.setMargins(0, 0, 0, 0);
        row.setLayoutParams(lp);
        return row;
    }

    void showDeviceActionsMenu() {
        host.settingsScreens.showSettingsScreen();
    }
}
