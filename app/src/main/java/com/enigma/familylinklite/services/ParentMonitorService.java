package com.enigma.familylinklite.services;

import android.app.*;
import android.content.*;
import android.graphics.BitmapFactory;
import android.os.*;
import com.enigma.familylinklite.MainActivity;
import com.enigma.familylinklite.R;
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.storage.SavedConnection;
import com.enigma.familylinklite.ui.StatusFormatter;

public class ParentMonitorService extends Service {
    public static final int NOTIFICATION_ID = 3;
    static final String CHANNEL = "parent_monitor";
    final Handler handler = new Handler(Looper.getMainLooper());
    Runnable pollLoop = new Runnable() {
        public void run() {
            android.content.SharedPreferences p = getSharedPreferences("p", 0);
            if (!p.getBoolean("parentPermanentNotification", false)) {
                stopSelf();
                return;
            }
            pollChildStatus();
            handler.postDelayed(this, p.getBoolean("childUnlockRequestPending", false) ? 10000L : 30000L);
        }
    };
    public IBinder onBind(Intent i) {
        return null;
    }
    public void onCreate() {
        super.onCreate();
        createChannel();
    }
    public int onStartCommand(Intent intent, int flags, int startId) {
        android.content.SharedPreferences p = getSharedPreferences("p", 0);
        String title = notificationTitle(p);
        String text = notificationSummary(p);
        boolean permanent = p.getBoolean("parentPermanentNotification", false);
        try {
            Notification n = notification(title, text, permanent);
            if (permanent)
                startForeground(NOTIFICATION_ID, n);
            else
                getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, n);
        } catch (Exception ignored) {
        }
        if (permanent) {
            handler.removeCallbacks(pollLoop);
            handler.post(pollLoop);
            return START_STICKY;
        }
        final int sid = startId;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
            } catch (Exception ignored) {
            }
            try {
                stopSelf(sid);
            } catch (Exception ignored) {
            }
        }, 3000L);
        return START_NOT_STICKY;
    }
    public void onDestroy() {
        handler.removeCallbacks(pollLoop);
        try {
            getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    void pollChildStatus() {
        try {
            java.util.List<com.enigma.familylinklite.devices.ChildDevice> devices =
                com.enigma.familylinklite.storage.DeviceStore.getAllDevices(this);
            if (devices.isEmpty()) {
                SavedConnection c = new SavedConnection(this);
                if (!c.hasParentConnection())
                    return;
                byte[] key = c.parentKeyBytesOrNull();
                if (key == null)
                    return;
                new CommandClient(this).send(c.childIp(), key, "hello", "",
                    resp
                    -> {
                        applyHello(resp, null);
                        refreshNotification();
                        pollChatStatus(c.childIp(), key, null);
                    },
                    err -> { refreshNotification(); });
                return;
            }
            for (com.enigma.familylinklite.devices.ChildDevice d : devices) {
                if (d.ip == null || d.ip.length() == 0)
                    continue;
                byte[] key = null;
                try {
                    key = java.util.Base64.getDecoder().decode(d.parentKeyBase64);
                } catch (Exception ignored) {
                }
                if (key == null)
                    continue;
                final byte[] fKey = key;
                final com.enigma.familylinklite.devices.ChildDevice dev = d;
                new CommandClient(this).send(d.ip, key, "hello", "", resp -> {
                    applyHello(resp, dev);
                    refreshNotification();
                    pollChatStatus(dev.ip, fKey, dev);
                }, err -> refreshNotification());
            }
        } catch (Exception ignored) {
        }
    }

    void pollChatStatus(String ip, byte[] key, com.enigma.familylinklite.devices.ChildDevice dev) {
        new CommandClient(this).send(ip, key, "chat_status", "",
            resp
            -> {
                String compact = compactChatStatus(resp);
                if (compact.length() > 0) {
                    String old = dev != null
                        ? dev.lastChatMessage
                        : getSharedPreferences("p", 0).getString("lastQuickChildStatus", "");
                    if (!compact.equals(old)) {
                        if (dev != null) {
                            dev.lastChatMessage = compact;
                            dev.lastChatTime = System.currentTimeMillis();
                            com.enigma.familylinklite.storage.DeviceStore.saveOrUpdateDevice(this, dev);
                            showParentNotice(dev.nickname + " chat reply", compact);
                        } else {
                            getSharedPreferences("p", 0)
                                .edit()
                                .putString("lastQuickChildStatus", compact)
                                .apply();
                            showParentNotice("Chat reply", compact);
                        }
                    }
                }
                refreshNotification();
            },
            err -> {});
    }

    void applyHello(String resp, com.enigma.familylinklite.devices.ChildDevice dev) {
        android.content.SharedPreferences p = getSharedPreferences("p", 0);
        android.content.SharedPreferences.Editor ed = p.edit();
        boolean requested = p.getBoolean("childUnlockRequestPending", false);
        String reason = p.getString("childUnlockRequestReason", "limitation");
        long askAt = p.getLong("childUnlockRequestAt", System.currentTimeMillis());
        int batt = -1;
        boolean charging = false;
        int wifi = -1;
        String curApp = "";
        long todayMins = -1;

        for (String line : (resp == null ? "" : resp).split("\\n")) {
            if (dev != null && line.startsWith("SECOND_PARENT_FINGERPRINT:")) {
                com.enigma.familylinklite.storage.DeviceStore.trusted(p, dev.id, line.substring(26).trim());
            }
            if (line.startsWith("VERSION:"))
                ed.putString("remoteVersion", line.substring(8).trim());
            else if (line.startsWith("PERMISSIONS:"))
                ed.putString("remotePermissions", line.substring(12).trim());
            else if (line.startsWith("DND:"))
                ed.putString("remoteDnd", line.substring(4).trim());
            else if (line.startsWith("BATTERY:")) {
                try {
                    batt = Integer.parseInt(line.substring(8).trim());
                    ed.putInt("remoteBattery", batt);
                } catch (Exception ignored) {
                }
            } else if (line.startsWith("CHARGING:")) {
                charging = Boolean.parseBoolean(line.substring(9).trim());
                ed.putBoolean("remoteCharging", charging);
            } else if (line.startsWith("WIFI_BARS:")) {
                try {
                    wifi = Integer.parseInt(line.substring(10).trim());
                    ed.putInt("remoteWifiBars", wifi);
                } catch (Exception ignored) {
                }
            } else if (line.startsWith("CURRENT_APP:")) {
                curApp = line.substring(12).trim();
                ed.putString("lastCurrentApp", curApp);
            } else if (line.startsWith("USAGE_TOTAL_MINUTES:")) {
                try {
                    todayMins = Long.parseLong(line.substring(20).trim());
                    ed.putLong("todayMinutes", todayMins);
                } catch (Exception ignored) {
                }
            } else if (line.startsWith("ASK_PARENT_REQUESTED:")) {
                requested = Boolean.parseBoolean(line.substring(21).trim());
                ed.putBoolean("childUnlockRequestPending", requested);
            } else if (line.startsWith("ASK_PARENT_REASON:")) {
                reason = line.substring(18).trim();
                ed.putString("childUnlockRequestReason", reason);
            } else if (line.startsWith("ASK_PARENT_AT:")) {
                try {
                    askAt = Long.parseLong(line.substring(14).trim());
                    ed.putLong("childUnlockRequestAt", askAt);
                } catch (Exception ignored) {
                }
            }
        }
        ed.putLong("lastStatusMs", System.currentTimeMillis()).apply();

        if (dev != null) {
            dev.lastStatusMs = System.currentTimeMillis();
            if (batt >= 0)
                dev.battery = batt;
            dev.isCharging = charging;
            if (wifi >= 0)
                dev.wifiBars = wifi;
            if (curApp.length() > 0)
                dev.currentApp = curApp;
            if (todayMins >= 0)
                dev.todayMinutes = todayMins;
            if (requested) {
                dev.lastUnlockRequestReason = reason;
                dev.lastUnlockRequestAt = askAt;
            } else {
                dev.lastUnlockRequestReason = "";
                dev.lastUnlockRequestAt = 0;
            }
            com.enigma.familylinklite.storage.DeviceStore.saveOrUpdateDevice(this, dev);
        }

        if (requested) {
            long alerted = p.getLong("lastParentUnlockAlertAt", 0);
            if (askAt != alerted) {
                p.edit().putLong("lastParentUnlockAlertAt", askAt).apply();
                String targetTitle = (dev != null ? dev.nickname : "Child") + " unlock request";
                showParentNotice(targetTitle, reason);
            }
        }
    }

    String compactChatStatus(String resp) {
        if (resp == null)
            return "";
        for (String line : resp.split("\\n")) {
            if (line.startsWith("Child action:"))
                return line.substring("Child action:".length()).trim();
            if (line.startsWith("Last child reply:"))
                return line.substring("Last child reply:".length()).trim();
            if (line.startsWith("Last child chat:"))
                return line.substring("Last child chat:".length()).trim();
        }
        return "";
    }
    void refreshNotification() {
        try {
            android.content.SharedPreferences p = getSharedPreferences("p", 0);
            startForeground(
                NOTIFICATION_ID, notification(notificationTitle(p), notificationSummary(p), true));
        } catch (Exception ignored) {
        } catch (Error ignored) {
        }
    }
    void showParentNotice(String title, String text) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            String ch = "parent_alerts_v2";
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel c = new NotificationChannel(
                    ch, "Parental-Link parent alerts", NotificationManager.IMPORTANCE_HIGH);
                c.enableVibration(true);
                nm.createNotificationChannel(c);
            }
            Intent i = new Intent(this, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(
                this, 31, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch)
                                                                 : new Notification.Builder(this);
            b.setContentTitle(title)
                .setContentText(firstLine(text))
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_notification_link)
                .setLargeIcon(BitmapFactory.decodeResource(getResources(), R.mipmap.ic_launcher))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
            nm.notify(31, b.build());
        } catch (Exception ignored) {
        }
    }

    String notificationTitle(android.content.SharedPreferences p) {
        java.util.List<com.enigma.familylinklite.devices.ChildDevice> devices =
            com.enigma.familylinklite.storage.DeviceStore.getAllDevices(this);
        int total = devices.size();
        if (total == 0) {
            String childIp = p.getString("childIp", "").trim();
            String parentKey = p.getString("parentKey", "").trim();
            boolean removed = p.getBoolean("childDeviceRemoved", false);
            if (childIp.length() == 0 || parentKey.length() == 0 || removed)
                return "P-L Devices: none paired";
            return "P-L Devices: 1 paired";
        }
        int online = 0;
        long now = System.currentTimeMillis();
        for (com.enigma.familylinklite.devices.ChildDevice d : devices) {
            if (d.lastStatusMs > 0 && now - d.lastStatusMs < 10L * 60L * 1000L)
                online++;
        }
        return "P-L Devices: " + online + " of " + total + " online";
    }

    String notificationSummary(android.content.SharedPreferences p) {
        java.util.List<com.enigma.familylinklite.devices.ChildDevice> devices =
            com.enigma.familylinklite.storage.DeviceStore.getAllDevices(this);
        if (devices.isEmpty())
            return "No paired child devices";
        StringBuilder sb = new StringBuilder();
        long now = System.currentTimeMillis();
        for (int i = 0; i < devices.size(); i++) {
            com.enigma.familylinklite.devices.ChildDevice d = devices.get(i);
            boolean online = d.lastStatusMs > 0 && now - d.lastStatusMs < 10L * 60L * 1000L;
            if (i > 0)
                sb.append(" \u2022 ");
            sb.append(normalDeviceIcon(d.icon)).append(" ").append(d.nickname).append(": ");
            if (!online)
                sb.append("offline");
            else
                sb.append(d.todayMinutes).append("m");
            if (d.lastUnlockRequestAt > 0 && d.lastUnlockRequestReason.length() > 0) {
                sb.append(" (\u26A0\uFE0F unlock request)");
            }
        }
        return sb.toString();
    }

    String powerStatus(android.content.SharedPreferences p) {
        int battery = p.getInt("remoteBattery", -1);
        boolean charging = p.getBoolean("remoteCharging", false);
        return (charging ? "\uD83D\uDD0C" : "\uD83D\uDD0B") + (battery >= 0 ? battery + "%" : "--");
    }
    String dndStatus(android.content.SharedPreferences p) {
        return "\uD83D\uDD15" + StatusFormatter.conciseDndStatus(p);
    }
    String normalDeviceIcon(String icon) {
        String v = icon == null ? "" : icon.trim();
        if (v.length() == 0)
            return "\uD83D\uDCFA";
        if (v.codePointCount(0, v.length()) <= 2 && !v.matches("[A-Za-z ]+"))
            return v;
        String low = v.toLowerCase(java.util.Locale.US);
        if (low.contains("phone"))
            return "\uD83D\uDCF2";
        if (low.contains("tablet"))
            return "\uD83D\uDCFA";
        if (low.contains("baby"))
            return "\uD83D\uDC76";
        if (low.contains("girl"))
            return "\uD83D\uDC67";
        if (low.contains("boy"))
            return "\uD83D\uDC66";
        if (low.contains("teen") || low.contains("kid") || low.contains("child"))
            return "\uD83E\uDDD2";
        if (low.contains("rainbow"))
            return "\uD83C\uDF08";
        if (low.contains("star"))
            return "\u2B50";
        if (low.contains("dog"))
            return "\uD83D\uDC36";
        if (low.contains("cat"))
            return "\uD83D\uDC31";
        if (low.contains("unicorn"))
            return "\uD83E\uDD84";
        return "\uD83D\uDCFA";
    }

    Notification notification(String title, String text, boolean ongoing) {
        Intent i = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                             .setContentTitle(title)
                             .setContentText(firstLine(text))
                             .setStyle(new Notification.BigTextStyle().bigText(text))
                             .setSmallIcon(R.drawable.ic_notification_link)
                             .setLargeIcon(BitmapFactory.decodeResource(getResources(), R.mipmap.ic_launcher))
                             .setContentIntent(pi)
                             .setOngoing(ongoing)
                             .setOnlyAlertOnce(true)
                             .build();
        if (ongoing)
            n.flags |= Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR;
        return n;
    }
    String firstLine(String text) {
        if (text == null)
            return "";
        int n = text.indexOf('\n');
        return n >= 0 ? text.substring(0, n) : text;
    }
    String cleanAppName(String raw) {
        if (raw == null)
            return "";
        String x = raw.trim();
        if (x.length() == 0)
            return "";
        if (x.equalsIgnoreCase("Unavailable"))
            return "Unavailable";
        int par = x.indexOf(" (");
        if (par > 0)
            x = x.substring(0, par).trim();
        if (x.startsWith("com.") || x.contains(".")) {
            try {
                android.content.pm.PackageManager pm = getPackageManager();
                android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(x, 0);
                return pm.getApplicationLabel(ai).toString();
            } catch (Exception ignored) {
            }
        }
        return x;
    }

    void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL, "Parental-Link Parent Monitor", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }
}
