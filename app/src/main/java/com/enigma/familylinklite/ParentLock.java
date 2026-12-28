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

final class ParentLock {
    private final MainActivity host;

    ParentLock(MainActivity host) {
        this.host = host;
    }

    void showParentAppLock() {
        host.currentScreen = "parent_app_lock";
        lockBase();
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String savedMaster = parentMasterPassword();
        long lockUntil = p.getLong("pinLockUntil", 0);
        long now = System.currentTimeMillis();
        boolean bioEnabled = p.getBoolean("parentBiometricUnlock", false) && canUseDeviceCredential();
        host.root.addView(host.activityViews.tv("Parental-Link", 26));
        host.root.addView(host.activityViews.tv(parentLockPurposeTitle(), 18));
        host.root.addView(UiFactory.mutedText(host,
                "Use the parent master password. This is the same password used for child devices.", 14));
        if (lockUntil > now) {
            long sec = Math.max(1, (lockUntil - now + 999) / 1000);
            host.root.addView(
                    host.activityViews.tv("Too many wrong attempts. Try again in " + sec + " seconds.", 16));
            host.handler.postDelayed(() -> showParentAppLock(), Math.min(lockUntil - now, 60000));
            return;
        }
        if (savedMaster.length() == 0) {
            showCreateParentMasterPassword(p);
            return;
        }
        if (!host.authPromptLaunched && bioEnabled) {
            host.authPromptLaunched = true;
            host.handler.postDelayed(() -> launchDeviceCredential(), 250);
        }
        TextView dots = host.activityViews.tv("", 32);
        dots.setGravity(Gravity.CENTER);
        host.root.addView(dots);
        final StringBuilder entered = new StringBuilder();
        GridLayout pad = new GridLayout(host);
        pad.setColumnCount(3);
        pad.setPadding(0, 24, 0, 16);
        String[] labels = bioEnabled
                ? new String[] {"1", "2", "3", "4", "5", "6", "7", "8", "9", "Back", "0", "Bio"}
                : new String[] {"1", "2", "3", "4", "5", "6", "7", "8", "9", "Back", "0", "Clear"};
        for (String label : labels) {
            Button b = host.activityViews.btn(label);
            pad.addView(b,
                    new ViewGroup.LayoutParams(
                            host.getResources().getDisplayMetrics().widthPixels / 3 - 28, 130));
            b.setOnClickListener(v -> {
                String t = ((Button) v).getText().toString();
                if (t.equals("Back")) {
                    if (entered.length() > 0)
                        entered.deleteCharAt(entered.length() - 1);
                } else if (t.equals("Clear")) {
                    entered.setLength(0);
                } else if (t.equals("Bio")) {
                    launchDeviceCredential();
                } else {
                    if (entered.length() < 8)
                        entered.append(t);
                }
                StringBuilder stars = new StringBuilder();
                for (int i = 0; i < entered.length(); i++) stars.append("* ");
                dots.setText(stars.toString());
                if (entered.length() >= 4 && entered.toString().equals(savedMaster)) {
                    unlockParentApp("master password");
                } else if (entered.length() == 8 && !entered.toString().equals(savedMaster)) {
                    registerWrongPinAttempt();
                }
            });
        }
        host.root.addView(pad);
        host.root.addView(host.activityViews.tv(bioEnabled
                        ? "Biometrics are enabled. Master password remains the fallback."
                        : "Biometric unlock can be enabled from Settings.",
                13));
    }

    String parentLockPurposeTitle() {
        if ("add_parent".equals(host.pendingSecureAction))
            return "Authorize add parent";
        if ("disable_parent_biometric".equals(host.pendingSecureAction)
                || "toggle_require_unlock_on_start".equals(host.pendingSecureAction))
            return "Authorize lock setting change";
        return "Unlock parent dashboard";
    }

    void lockBase() {
        host.clearUiCallbacks();
        host.root = UiFactory.attachRoot(host);
        host.root.setPadding(36, 72, 36, 36);
        host.log = host.activityViews.tv("", 14);
    }

    boolean canUseDeviceCredential() {
        KeyguardManager km = (KeyguardManager) host.getSystemService(KEYGUARD_SERVICE);
        return Build.VERSION.SDK_INT >= 21 && km != null && km.isDeviceSecure();
    }

    void launchDeviceCredential() {
        try {
            KeyguardManager km = (KeyguardManager) host.getSystemService(KEYGUARD_SERVICE);
            if (Build.VERSION.SDK_INT >= 21 && km != null && km.isDeviceSecure()) {
                Intent i = km.createConfirmDeviceCredentialIntent("Parental-Link", parentLockPurposeTitle());
                if (i != null) {
                    host.credentialPromptActive = true;
                    host.startActivityForResult(i, AUTH_REQUEST);
                }
            }
        } catch (Exception e) {
            host.credentialPromptActive = false;
            host.toast("Biometric unlock unavailable");
        }
    }

    void unlockParentApp(String method) {
        SharedPreferences.Editor e = host.getSharedPreferences("p", 0).edit();
        e.putInt("pinFailCount", 0).putLong("pinLockUntil", 0).apply();
        host.unlockedThisRun = true;
        host.addLog("Parent app unlocked by " + method);
        String action = host.pendingSecureAction;
        host.pendingSecureAction = "";
        if ("add_parent".equals(action)) {
            host.addLog("Security", "Info", "Add parent unlocked",
                    "Parent security unlock completed before showing second-parent QR");
            host.parentEnrollment.showAddParentScaffoldUnlocked();
            return;
        }
        if ("unlock_request".equals(action)) {
            host.parentDashboard.showUnlockRequestScreen();
            return;
        }
        if ("disable_parent_biometric".equals(action)) {
            host.getSharedPreferences("p", 0)
                    .edit()
                    .putBoolean("parentBiometricUnlock", false)
                    .putBoolean("parentLockConfigured", true)
                    .apply();
            host.addLog("Security", "Info", "Biometric unlock disabled", "Parent lock check completed first");
            host.toast("Biometric unlock disabled");
            host.settingsScreens.showSettingsScreen();
            return;
        }
        if ("toggle_require_unlock_on_start".equals(action)) {
            SharedPreferences p = host.getSharedPreferences("p", 0);
            boolean current = p.getBoolean("requireUnlockOnStart", true);
            boolean next = !current;
            p.edit().putBoolean("requireUnlockOnStart", next)
                    .putBoolean("parentLockConfigured", true)
                    .apply();
            host.addLog("Security", "Info", "Require password on startup toggled", "New value: " + next);
            host.toast(next ? "Password required on startup" : "Direct startup without password enabled");
            host.settingsScreens.showSettingsScreen();
            return;
        }
        host.parentDashboard.showJavaDashboardPrototype();
    }

    void registerWrongPinAttempt() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        int fails = p.getInt("pinFailCount", 0) + 1;
        long[] delays = {5000L, 30000L, 60000L, 900000L, 3600000L};
        long d = delays[Math.min(fails - 1, delays.length - 1)];
        p.edit().putInt("pinFailCount", fails)
                .putLong("pinLockUntil", System.currentTimeMillis() + d)
                .apply();
        host.addLog("Wrong parent master password attempt");
        host.toast("Wrong master password");
        showParentAppLock();
    }

    String parentMasterPassword() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String master = p.getString("masterPassword", "");
        if (master.length() == 0)
            master = p.getString("parentPassword", "");
        if (master.length() == 0) {
            String oldPin = p.getString("appPin", "");
            if (oldPin.length() > 0) {
                p.edit().putString("masterPassword", oldPin)
                        .putString("parentPassword", oldPin)
                        .putBoolean("masterPasswordSet", true)
                        .remove("appPin")
                        .apply();
                master = oldPin;
            }
        }
        return master;
    }

    void showCreateParentMasterPassword(SharedPreferences p) {
        host.root.addView(
                host.activityViews.tv("Create one 4 to 8 digit master password for this parent.", 15));
        host.root.addView(UiFactory.mutedText(
                host, "This same password unlocks the parent app and supervises child device settings.", 13));
        EditText p1 = new EditText(host);
        p1.setHint("Master password");
        p1.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        p1.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        host.root.addView(p1);
        addNumericPad(p1, 8, false);
        Button save = host.activityViews.btn("Save master password and unlock");
        host.root.addView(save);
        save.setOnClickListener(v -> {
            String a = p1.getText().toString().trim();
            if (a.length() < 4 || a.length() > 8) {
                host.toast("Use 4 to 8 digits");
                return;
            }
            p.edit().putString("masterPassword", a)
                    .putString("parentPassword", a)
                    .putBoolean("masterPasswordSet", true)
                    .remove("appPin")
                    .putInt("pinFailCount", 0)
                    .putLong("pinLockUntil", 0)
                    .apply();
            unlockParentApp("new master password");
        });
    }

    void addNumericPad(EditText target, int maxDigits, boolean compact) {
        GridLayout pad = new GridLayout(host);
        pad.setColumnCount(3);
        pad.setPadding(0, UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8));
        for (String label :
                new String[] {"1", "2", "3", "4", "5", "6", "7", "8", "9", "\u232B", "0", "Clear"}) {
            Button b = host.activityViews.btn(label);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = (host.getResources().getDisplayMetrics().widthPixels - UiFactory.dp(host, 56)) / 3;
            lp.height = UiFactory.dp(host, compact ? 48 : 56);
            lp.setMargins(UiFactory.dp(host, 3), UiFactory.dp(host, 3), UiFactory.dp(host, 3),
                    UiFactory.dp(host, 3));
            pad.addView(b, lp);
            b.setOnClickListener(v -> {
                String t = ((Button) v).getText().toString();
                String s = target.getText().toString();
                if (t.equals("\u232B")) {
                    if (s.length() > 0)
                        target.setText(s.substring(0, s.length() - 1));
                } else if (t.equals("Clear"))
                    target.setText("");
                else if (s.length() < maxDigits)
                    target.setText(s + t);
                target.setSelection(target.getText().length());
            });
        }
        host.root.addView(pad);
    }

    void addLargeUnlockPad(EditText target, int maxDigits) {
        GridLayout pad = new GridLayout(host);
        pad.setColumnCount(3);
        pad.setPadding(0, UiFactory.dp(host, 8), 0, UiFactory.dp(host, 8));
        int wide = host.getResources().getConfiguration().screenWidthDp >= 600 ? 1 : 0;
        int keyWidth =
                Math.min((host.getResources().getDisplayMetrics().widthPixels - UiFactory.dp(host, 64)) / 3,
                        UiFactory.dp(host, wide == 1 ? 86 : 96));
        int keyHeight = UiFactory.dp(host, wide == 1 ? 46 : 54);
        for (String label :
                new String[] {"1", "2", "3", "4", "5", "6", "7", "8", "9", "\u232B", "0", "Clear"}) {
            Button b = host.activityViews.btn(label);
            b.setTextSize(label.length() == 1 ? 20 : 13);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = keyWidth;
            lp.height = keyHeight;
            lp.setMargins(UiFactory.dp(host, 3), UiFactory.dp(host, 3), UiFactory.dp(host, 3),
                    UiFactory.dp(host, 3));
            pad.addView(b, lp);
            b.setOnClickListener(v -> {
                String t = ((Button) v).getText().toString();
                String s = target.getText().toString();
                if (t.equals("\u232B")) {
                    if (s.length() > 0)
                        target.setText(s.substring(0, s.length() - 1));
                } else if (t.equals("Clear"))
                    target.setText("");
                else if (s.length() < maxDigits)
                    target.setText(s + t);
                target.setSelection(target.getText().length());
            });
        }
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        host.root.addView(pad, plp);
    }
}
