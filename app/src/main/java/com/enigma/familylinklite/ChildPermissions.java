package com.enigma.familylinklite;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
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

final class ChildPermissions {
    private final MainActivity host;

    ChildPermissions(MainActivity host) {
        this.host = host;
    }

    boolean isDefaultLauncher() {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo resolveInfo =
                    host.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolveInfo != null && resolveInfo.activityInfo != null) {
                return host.getPackageName().equals(resolveInfo.activityInfo.packageName);
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    void openHomeLauncherSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                android.app.role.RoleManager roleManager =
                        (android.app.role.RoleManager) host.getSystemService(ROLE_SERVICE);
                if (roleManager != null
                        && roleManager.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)) {
                    if (!roleManager.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                        Intent intent =
                                roleManager.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME);
                        host.startActivity(intent);
                        return;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        try {
            Intent intent = new Intent(Settings.ACTION_HOME_SETTINGS);
            host.startActivity(intent);
        } catch (Exception e) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
                host.startActivity(intent);
            } catch (Exception e2) {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_HOME);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                host.startActivity(intent);
            }
        }
    }

    boolean childLocalPermissionsOk() {
        return isDefaultLauncher() && host.childSettings.isDeviceAdminActive()
                && host.childSettings.hasUsageAccess() && host.childSettings.isAccessibilityEnabled()
                && hasNotificationPermission() && hasCameraPermission() && hasMicrophonePermission()
                && hasOverlayPermission() && hasNotificationPolicyAccess() && isBatteryUnrestricted();
    }

    boolean hasNotificationPermission() {
        try {
            return Build.VERSION.SDK_INT < 33
                    || host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    boolean hasCameraPermission() {
        try {
            return Build.VERSION.SDK_INT < 23
                    || host.checkSelfPermission(Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    boolean hasMicrophonePermission() {
        try {
            return Build.VERSION.SDK_INT < 23
                    || host.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    boolean hasNotificationPolicyAccess() {
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            return nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Exception e) {
            return false;
        }
    }

    boolean hasOverlayPermission() {
        try {
            if (Build.VERSION.SDK_INT < 23)
                return true;
            if (Settings.canDrawOverlays(host))
                return true;
            AppOpsManager a = (AppOpsManager) host.getSystemService(APP_OPS_SERVICE);
            if (a != null) {
                int mode = a.checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                        android.os.Process.myUid(), host.getPackageName());
                return mode == AppOpsManager.MODE_ALLOWED;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    boolean isBatteryUnrestricted() {
        try {
            PowerManager pm = (PowerManager) host.getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(host.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    void openOverlayPermissionSettings() {
        Intent i = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + host.getPackageName()));
        try {
            host.startActivity(i);
        } catch (Exception e) {
            try {
                host.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Exception ignored) {
                host.startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }
    }

    void openBatteryPermissionSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 23 && !isBatteryUnrestricted()) {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + host.getPackageName()));
                host.startActivity(i);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            host.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception e) {
            host.startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    String childLocalPermissionSummary() {
        return "launcher=" + isDefaultLauncher() + ", admin=" + host.childSettings.isDeviceAdminActive()
                + ", usage=" + host.childSettings.hasUsageAccess()
                + ", accessibility=" + host.childSettings.isAccessibilityEnabled()
                + ", notifications=" + hasNotificationPermission() + ", camera=" + hasCameraPermission()
                + ", microphone=" + hasMicrophonePermission() + ", overlay=" + hasOverlayPermission()
                + ", dndPolicy=" + hasNotificationPolicyAccess() + ", battery=" + isBatteryUnrestricted();
    }
}
