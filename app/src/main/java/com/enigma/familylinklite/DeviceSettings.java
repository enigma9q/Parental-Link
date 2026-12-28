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
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.storage.DeviceStore;
import com.enigma.familylinklite.storage.SavedConnection;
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

final class DeviceSettings {
    private final MainActivity host;

    DeviceSettings(MainActivity host) {
        this.host = host;
    }

    void chooseDeviceIcon(String current, java.util.function.Consumer<String> picked) {
        String[] icons = host.parentChat.deviceIconChoices();
        GridLayout grid = new GridLayout(host);
        int columns = 5;
        grid.setColumnCount(columns);
        grid.setPadding(
                UiFactory.dp(host, 6), UiFactory.dp(host, 6), UiFactory.dp(host, 6), UiFactory.dp(host, 6));
        int dialogWidth =
                Math.min(host.getResources().getDisplayMetrics().widthPixels - UiFactory.dp(host, 48),
                        UiFactory.dp(host, 360));
        int cellSize = Math.max(UiFactory.dp(host, 46),
                Math.min(UiFactory.dp(host, 58),
                        (dialogWidth - UiFactory.dp(host, 12)) / columns - UiFactory.dp(host, 4)));
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle("Device icon").setView(grid).create();
        for (String icon : icons) {
            TextView cell = host.activityViews.tv(icon, 28);
            cell.setGravity(Gravity.CENTER);
            cell.setIncludeFontPadding(false);
            cell.setPadding(0, 0, 0, 0);
            cell.setBackground(UiFactory.actionShape(host,
                    host.deviceHub.normalDeviceIcon(current).equals(icon) ? Color.rgb(214, 232, 255)
                                                                          : UiFactory.panel(host),
                    10, UiFactory.border(host)));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cellSize;
            lp.height = cellSize;
            lp.setMargins(UiFactory.dp(host, 2), UiFactory.dp(host, 2), UiFactory.dp(host, 2),
                    UiFactory.dp(host, 2));
            grid.addView(cell, lp);
            cell.setOnClickListener(v -> {
                picked.accept(icon);
                dialog.dismiss();
            });
        }
        dialog.show();
    }

    void askDeviceDetails(boolean firstRun) {
        host.activityViews.base("Edit child device");
        host.currentScreen = "device_edit";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String currentChildName = p.getString("childNickname", "Child tablet");

        host.root.addView(host.menuScreens.sectionLabel("Device name"));
        LinearLayout nameRow = new LinearLayout(host);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView iconButton = host.activityViews.tv(
                host.deviceHub.deviceIconEmoji(p.getString("childIcon", "\uD83D\uDCFA")), 30);
        iconButton.setGravity(Gravity.CENTER);
        iconButton.setBackground(
                UiFactory.actionShape(host, UiFactory.panel(host), 12, UiFactory.border(host)));
        EditText nick = host.activityViews.oneLine("Device name");
        nick.setText(currentChildName);
        nameRow.addView(
                iconButton, new LinearLayout.LayoutParams(UiFactory.dp(host, 54), UiFactory.dp(host, 54)));
        nameRow.addView(nick, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 54), 1));
        host.root.addView(nameRow);

        final String[] selectedIcon = {
                host.deviceHub.deviceIconEmoji(p.getString("childIcon", "\uD83D\uDCFA"))};
        iconButton.setOnClickListener(v -> chooseDeviceIcon(selectedIcon[0], icon -> {
            selectedIcon[0] = icon;
            iconButton.setText(icon);
            p.edit().putString("childIcon", icon).apply();
            ChildDevice active = DeviceStore.getActiveDevice(host);
            if (active != null) {
                active.icon = icon;
                DeviceStore.saveOrUpdateDevice(host, active);
            }
            host.parentCommands.cmdWithCallback("set_child_icon", icon, ok -> {}, err -> {});
            host.toast("Icon updated");
        }));

        nick.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) {
                String n = s.toString().trim();
                String nickVal = n.length() > 0 ? n : "Child tablet";
                p.edit().putString("childNickname", nickVal).apply();
                ChildDevice active = DeviceStore.getActiveDevice(host);
                if (active != null) {
                    active.nickname = nickVal;
                    DeviceStore.saveOrUpdateDevice(host, active);
                }
            }
        });

        host.root.addView(host.menuScreens.menuDivider());
        host.root.addView(host.menuScreens.sectionLabel("Connection"));
        LinearLayout conn = new LinearLayout(host);
        conn.setOrientation(LinearLayout.HORIZONTAL);
        TextView info = host.activityViews.tv("Saved IP: " + p.getString("childIp", "not set")
                        + "\nLast status: " + deviceLastStatusText() + "\nPairing: "
                        + (p.getBoolean("pairingMismatch", false) ? "possible mismatch" : "normal"),
                14);
        LinearLayout tools = new LinearLayout(host);
        tools.setOrientation(LinearLayout.VERTICAL);
        Button test = iconTextButton("ic_proto_test", "Test");
        Button remove = iconTextButton("ic_proto_power", "Remove");
        remove.setTextColor(UiFactory.red());
        tools.addView(test, new LinearLayout.LayoutParams(UiFactory.dp(host, 96), UiFactory.dp(host, 44)));
        tools.addView(remove, new LinearLayout.LayoutParams(UiFactory.dp(host, 96), UiFactory.dp(host, 44)));
        conn.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        conn.addView(tools);
        host.root.addView(conn);

        test.setOnClickListener(v -> testChildConnection());
        remove.setOnClickListener(
                v -> confirmRemoveDeviceDirect(p.getString("childNickname", "Child tablet")));

        host.root.addView(host.menuScreens.menuDivider());
        host.root.addView(host.menuScreens.sectionLabel("Language"));
        host.root.addView(host.familySettings.languageOptions(true));
    }

    void confirmRemoveDeviceDirect(String childName) {
        new AlertDialog.Builder(host)
                .setTitle("Remove " + childName + "?")
                .setMessage("Are you sure you want to remove " + childName
                        + " from this parent app?\n\nTo manage this device again in the future, you will need to re-pair it.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove",
                        (d, w) -> {
                            new SavedConnection(host).forgetChild();
                            host.dashboardSync.clearRogueAlertsIfNoneRemaining();
                            host.toast(childName + " removed");
                            int count = DeviceStore.count(host);
                            if (count > 1) {
                                host.deviceHub.showDeviceHubScreen();
                            } else if (count == 1) {
                                host.dashboardSync.loadLatestSavedChild();
                                host.parentDashboard.showJavaDashboardPrototype();
                            } else {
                                host.showStart();
                            }
                        })
                .show();
    }

    void promptMasterPasswordChange() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        SavedConnection sc = new SavedConnection(host);
        if (sc.hasRegisteredSecondParent()) {
            List<ChildDevice> devices = DeviceStore.getAllDevices(host);
            boolean anyOffline = false;
            long now = System.currentTimeMillis();
            for (ChildDevice d : devices) {
                if (d != null && (d.lastStatusMs == 0 || now - d.lastStatusMs > 10 * 60 * 1000L)) {
                    anyOffline = true;
                    break;
                }
            }
            if (anyOffline) {
                new AlertDialog.Builder(host)
                        .setTitle("⚠️ All Devices Must Be Online")
                        .setMessage(
                                "Because a 2nd parent is registered, changing the master password requires all supervised child devices to be online to synchronize credentials simultaneously.\n\nPlease ensure all child devices are connected to Wi-Fi before changing the password.")
                        .setPositiveButton("OK", null)
                        .show();
                return;
            }
        }
        String current = p.getString("parentPassword", "");
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText oldPass = host.activityViews.oneLine("Current master password");
        oldPass.setInputType(InputType.TYPE_CLASS_NUMBER);
        oldPass.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        if (current.length() > 0)
            box.addView(oldPass);
        EditText newPass = host.activityViews.oneLine("New master password (4-8 digits)");
        newPass.setInputType(InputType.TYPE_CLASS_NUMBER);
        newPass.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        box.addView(newPass);
        new AlertDialog.Builder(host)
                .setTitle("Change master password")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save",
                        (d, w) -> {
                            String old = oldPass.getText().toString().trim();
                            String pass = newPass.getText().toString().trim();
                            if (current.length() > 0 && !current.equals(old)) {
                                host.toast("Current password is wrong");
                                return;
                            }
                            if (pass.length() < 4 || pass.length() > 8) {
                                host.toast("Use 4 to 8 digits for the master password");
                                return;
                            }
                            p.edit().putString("parentPassword", pass)
                                    .putString("masterPassword", pass)
                                    .putBoolean("masterPasswordSet", true)
                                    .apply();
                            List<ChildDevice> devices = DeviceStore.getAllDevices(host);
                            for (ChildDevice dev : devices) {
                                if (dev != null && dev.ip != null && dev.ip.length() > 0
                                        && dev.parentKeyBase64 != null && dev.parentKeyBase64.length() > 0) {
                                    try {
                                        byte[] devKey = Base64.getDecoder().decode(dev.parentKeyBase64);
                                        new CommandClient(host).send(dev.ip, devKey, "set_parent_password",
                                                p.getString("parentName", "Parent Control") + "|" + pass,
                                                r -> {}, e -> {});
                                    } catch (Exception ignored) {
                                    }
                                }
                            }
                            host.toast("Master password changed");
                            if ("app_settings".equals(host.currentScreen))
                                host.settingsScreens.showAppSettingsScreen();
                            else
                                askDeviceDetails(false);
                        })
                .show();
    }

    String deviceLastStatusText() {
        long last = host.getSharedPreferences("p", 0).getLong("lastStatusMs", 0);
        if (last <= 0)
            return "never";
        long min = (System.currentTimeMillis() - last) / 60000;
        return min <= 0 ? "just now" : min + " min ago";
    }

    String deviceHealthLine() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        if (p.getBoolean("pairingMismatch", false))
            return "Repair pairing needed";
        long last = p.getLong("lastStatusMs", 0);
        if (last <= 0)
            return "No child status yet";
        long min = (System.currentTimeMillis() - last) / 60000;
        if (min > 10)
            return "Stale - last sync " + host.parentDashboard.elapsedMinutesText(min) + " ago";
        return "Online - last sync "
                + (min <= 0 ? "just now" : host.parentDashboard.elapsedMinutesText(min) + " ago");
    }

    void clearChildStatusOnly() {
        host.getSharedPreferences("p", 0)
                .edit()
                .remove("remoteVersion")
                .remove("remoteProtocol")
                .remove("remotePermissions")
                .remove("remoteCapabilities")
                .remove("remoteDnd")
                .remove("lastCurrentApp")
                .remove("lastStatusMs")
                .remove("todayMinutes")
                .remove("remoteBattery")
                .remove("remoteCharging")
                .remove("remoteWifiBars")
                .remove("devicesNotificationSummary")
                .remove("pairingMismatch")
                .remove("pairingMismatchMessage")
                .apply();
        host.addLog(
                "Connection", "Info", "Child status cleared", "Waiting for a fresh encrypted status update");
    }

    void testChildConnection() {
        host.parentCommands.cmdWithCallback("hello", "",
                resp
                -> {
                    host.toast("Child responded");
                    host.addLog("Connection", "Info", "Child connection test", resp);
                    host.getSharedPreferences("p", 0)
                            .edit()
                            .putBoolean("pairingMismatch", false)
                            .remove("pairingMismatchMessage")
                            .remove("pairingMismatchReason")
                            .apply();
                    askDeviceDetails(false);
                },
                err -> {
                    host.toast("Connection test failed");
                    host.addLog("Connection", "Error", "Child connection test failed", err);
                    if (host.getSharedPreferences("p", 0).getBoolean("pairingMismatch", false))
                        host.pairingRecovery.showPairingRecoveryScreen();
                    else
                        askDeviceDetails(false);
                });
    }

    Button iconTextButton(String drawable, String label) {
        Button b = host.activityViews.btn(label);
        try {
            android.graphics.drawable.Drawable d = host.getResources().getDrawable(
                    host.getResources().getIdentifier(drawable, "drawable", host.getPackageName()));
            d.setTint(UiFactory.blue());
            b.setCompoundDrawablesWithIntrinsicBounds(d, null, null, null);
            b.setCompoundDrawablePadding(UiFactory.dp(host, 6));
        } catch (Exception ignored) {
        }
        return b;
    }

    void showLanguageScreen(boolean targetChild) {
        host.activityViews.base("Language");
        host.currentScreen = targetChild ? "child_language" : "language";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String current = targetChild ? p.getString("childLanguage", "system") : LanguageManager.current(host);
        host.root.addView(
                host.activityViews.tv(targetChild ? host.activityViews.tr(R.string.screen_language_child)
                                                  : host.activityViews.tr(R.string.screen_language_app),
                        18));
        host.root.addView(host.activityViews.tv(host.activityViews.tr(R.string.language_help), 13));
        RadioGroup group = new RadioGroup(host);
        group.setOrientation(RadioGroup.VERTICAL);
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
        host.root.addView(group);
        Button save = host.activityViews.btn(host.activityViews.tr(R.string.save));
        host.root.addView(save);
        save.setOnClickListener(v -> {
            RadioButton rb = group.findViewById(group.getCheckedRadioButtonId());
            String lang = rb == null ? "system" : String.valueOf(rb.getTag());
            if (targetChild) {
                p.edit().putString("childLanguage", lang).apply();
                host.parentCommands.cmdWithCallback("set_language", lang,
                        resp
                        -> {
                            host.toast(host.activityViews.tr(R.string.child_language_saved));
                            host.deviceHub.showDevicesScreen();
                        },
                        err -> {
                            host.toast(host.activityViews.tr(R.string.saved_locally_child_failed));
                            host.deviceHub.showDevicesScreen();
                        });
            } else {
                LanguageManager.set(host, lang);
                host.toast(host.activityViews.tr(R.string.language_saved));
                host.recreate();
            }
        });
    }

    void confirmRemoveChildDevice() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String child = p.getString("childNickname", "Child tablet");
        String master = p.getString("parentPassword", "");
        String msg = "Remove " + child + " from this parent app?";
        new AlertDialog.Builder(host)
                .setTitle("Remove child device?")
                .setMessage(msg
                        + "\n\nIf the child is online, Parental-Link will remove the parent link from the child first. If it is offline, write down the child master password before removing it locally.\n\nMaster password: "
                        + (master.length() > 0 ? master : "not set"))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (d, w) -> tryRemoveChildDeviceOnline())
                .show();
    }

    void tryRemoveChildDeviceOnline() {
        host.parentCommands.cmdWithCallback("remove_parental_link", "parent_removed",
                resp
                -> {
                    host.addLog("Security", "Info", "Child removal requested", resp);
                    host.getSharedPreferences("p", 0)
                            .edit()
                            .putBoolean("childRemovalPending", true)
                            .putString("childRemovalStatus", resp)
                            .apply();
                    host.toast("Removal request sent. Authorise on child device.");
                    host.parentDashboard.showSafeDashboardJava();
                },
                err -> { showOfflineChildRemovalWarning(err); });
    }

    void showOfflineChildRemovalWarning(String err) {
        String master = host.getSharedPreferences("p", 0).getString("parentPassword", "");
        AlertDialog dlg =
                new AlertDialog.Builder(host)
                        .setTitle("Child device is offline")
                        .setMessage(
                                "The child device did not acknowledge removal. Removing it now may leave Parental-Link active on the child device.\n\nWrite down the child master password and use it on the child device: Unlock settings > Remove Parental-Link settings.\n\nMaster password: "
                                + (master.length() > 0 ? master : "not set") + "\n\nError: " + err)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Remove locally in 5", null)
                        .create();
        dlg.setOnShowListener(di -> {
            Button b = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setEnabled(false);
            final int[] r = {5};
            Runnable tick = new Runnable() {
                public void run() {
                    if (!dlg.isShowing())
                        return;
                    if (r[0] > 0) {
                        b.setText("Remove locally in " + r[0]);
                        r[0]--;
                        host.handler.postDelayed(this, 1000);
                    } else {
                        b.setText("Remove locally");
                        b.setEnabled(true);
                    }
                }
            };
            tick.run();
            b.setOnClickListener(v -> {
                dlg.dismiss();
                removeChildLocally();
            });
        });
        dlg.show();
    }

    void removeChildLocally() {
        host.getSharedPreferences("p", 0)
                .edit()
                .remove("childIp")
                .remove("parentKey")
                .remove("childNickname")
                .remove("childIcon")
                .remove("remoteVersion")
                .remove("remoteProtocol")
                .remove("remotePermissions")
                .remove("remoteCapabilities")
                .remove("remoteDnd")
                .remove("lastCurrentApp")
                .remove("lastStatusMs")
                .remove("todayMinutes")
                .remove("remoteBattery")
                .remove("remoteCharging")
                .remove("remoteWifiBars")
                .remove("devicesNotificationSummary")
                .remove("childRemovalRequested")
                .remove("childRemovalMethod")
                .remove("childRemovalPending")
                .remove("pairingMismatch")
                .remove("pairingMismatchMessage")
                .remove("childUnlockRequestPending")
                .remove("childUnlockRequestReason")
                .remove("childUnlockRequestAt")
                .remove("childUnlockSnoozeUntil")
                .putBoolean("childDeviceRemoved", true)
                .apply();
        host.addLog("Security", "Info", "Child device removal cleanup", "Local child status cleared");
        host.addLog("Security", "Info", "Child device removed locally",
                "Parent app removed saved child connection");
        host.toast("Child device removed");
        host.showStartOrSaved();
    }

    void showProfilesScreen() {
        host.activityViews.base("Profiles");
        host.currentScreen = "profiles";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        boolean all = p.getBoolean("profileSendAll", false);
        host.root.addView(host.menuScreens.sectionLabel("Send profile to"));
        LinearLayout target = new LinearLayout(host);
        target.setOrientation(LinearLayout.HORIZONTAL);
        Button current = all ? host.activityViews.btn(new DeviceProfile(host).childNickname())
                             : UiFactory.primaryButton(host, new DeviceProfile(host).childNickname());
        Button allDevices =
                all ? UiFactory.primaryButton(host, "All devices") : host.activityViews.btn("All devices");
        target.addView(current, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        target.addView(allDevices, new LinearLayout.LayoutParams(0, UiFactory.dp(host, 44), 1));
        host.root.addView(target);
        current.setOnClickListener(v -> {
            p.edit().putBoolean("profileSendAll", false).apply();
            showProfilesScreen();
        });
        allDevices.setOnClickListener(v -> {
            p.edit().putBoolean("profileSendAll", true).apply();
            showProfilesScreen();
        });
        host.root.addView(host.menuScreens.sectionLabel("Profiles"));
        Button homework = host.menuScreens.menuButton("profiles");
        homework.setText("Homework mode");
        Button bedtime = host.menuScreens.menuButton("profiles");
        bedtime.setText("Bedtime mode");
        Button free = host.menuScreens.menuButton("profiles");
        free.setText("Free use: remove all limitations");
        host.root.addView(homework);
        host.root.addView(bedtime);
        host.root.addView(free);
        homework.setOnClickListener(v -> sendProfile("homework"));
        bedtime.setOnClickListener(v -> sendProfile("bedtime"));
        free.setOnClickListener(v -> confirmRemoveAllLimitationsCommand());
    }

    void sendProfile(String profile) {
        boolean all = host.getSharedPreferences("p", 0).getBoolean("profileSendAll", false);
        host.parentCommands.cmd("profile", profile);
        host.toast(all ? "Profile sent to all saved devices"
                       : "Profile sent to " + new DeviceProfile(host).childNickname());
    }

    void confirmRemoveAllLimitationsCommand() {
        new AlertDialog.Builder(host)
                .setTitle("Remove all limitations?")
                .setMessage(
                        "This sends a Free use command to the child device. It removes timeout, disable mode, active profile and blocked-app limitations.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(
                        "Remove all", (d, w) -> host.parentCommands.cmd("remove_all_limitations", "free_use"))
                .show();
    }

    void showSecondParentScreen() {
        host.activityViews.base("Second parent");
        host.currentScreen = "second_parent";
        host.root.addView(host.activityViews.tv(
                "Second-parent approval groundwork. A second parent should be approved by the first parent before the child accepts the new device.",
                15));
        host.root.addView(host.activityViews.tv("Current parent identity: "
                        + host.getSharedPreferences("p", 0).getString("parentName", "Parent Control")
                        + "\nDevice ID: " + host.getSharedPreferences("p", 0).getString("localDeviceId", ""),
                14));
        Button request = host.activityViews.btn("Create approval request scaffold");
        host.root.addView(request);
        request.setOnClickListener(v -> {
            host.getSharedPreferences("p", 0).edit().putBoolean("securityAttention", true).apply();
            host.addLog("Second parent approval request created");
            host.toast("Approval request scaffold created");
        });
        Button back = host.activityViews.btn("Back to dashboard");
        host.root.addView(back);
        back.setOnClickListener(v -> host.showStartOrSaved());
    }
}
