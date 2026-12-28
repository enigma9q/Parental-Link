package com.enigma.familylinklite;

import android.Manifest;
import android.app.*;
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

final class ParentNotifications {
    private final MainActivity host;

    ParentNotifications(MainActivity host) {
        this.host = host;
    }

    void ensureParentNotificationChannels() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
                android.net.Uri sound = android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;
                NotificationChannel alerts = new NotificationChannel("parent_alerts_v2",
                        "Parental-Link urgent parent alerts", NotificationManager.IMPORTANCE_HIGH);
                alerts.setDescription(
                        "Noisy popup alerts for child unlock requests and urgent parent actions");
                alerts.enableVibration(true);
                alerts.setSound(sound,
                        new android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                nm.createNotificationChannel(alerts);
                NotificationChannel commands = new NotificationChannel("parent_command_status",
                        "Parental-Link command status", NotificationManager.IMPORTANCE_DEFAULT);
                commands.setDescription("Status updates for commands sent to the child device");
                commands.enableVibration(false);
                nm.createNotificationChannel(commands);
            }
        } catch (Exception ignored) {
        }
    }

    boolean parentAlertsAllowed() {
        if (Build.VERSION.SDK_INT < 33)
            return true;
        return host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    void openAppNotificationSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                               .putExtra(Settings.EXTRA_APP_PACKAGE, host.getPackageName());
            host.startActivity(i);
        } catch (Exception e) {
            host.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + host.getPackageName())));
        }
    }

    void showParentAlertNotification(String title, String text) {
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            String ch = "parent_alerts_v2";
            android.net.Uri sound = android.provider.Settings.System.DEFAULT_NOTIFICATION_URI;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel c = new NotificationChannel(
                        ch, "Parental-Link parent alerts", NotificationManager.IMPORTANCE_HIGH);
                c.setDescription("Urgent parent alerts from the child device");
                c.enableVibration(true);
                c.setSound(sound,
                        new android.media.AudioAttributes.Builder()
                                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build());
                nm.createNotificationChannel(c);
            }
            Intent i = new Intent(host, MainActivity.class).putExtra("open", "unlock_request");
            PendingIntent pi = PendingIntent.getActivity(
                    host, 22, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent allow = new Intent(host, ParentActionReceiver.class)
                                   .setAction("com.enigma.familylinklite.ALLOW_CHILD_UNLOCK");
            PendingIntent allowPi = PendingIntent.getBroadcast(
                    host, 23, allow, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent snooze = new Intent(host, ParentActionReceiver.class)
                                    .setAction("com.enigma.familylinklite.SNOOZE_CHILD_REQUEST");
            PendingIntent snoozePi = PendingIntent.getBroadcast(
                    host, 24, snooze, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(host, ch)
                                                                 : new Notification.Builder(host);
            b.setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setSmallIcon(R.drawable.ic_notification_link)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE)
                    .addAction(android.R.drawable.ic_menu_upload, "Allow", allowPi)
                    .addAction(android.R.drawable.ic_menu_recent_history, "Snooze", snoozePi);
            nm.notify(22, b.build());
        } catch (Exception ignored) {
        }
    }
}
