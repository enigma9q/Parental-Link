package com.enigma.familylinklite.services;

import static com.enigma.familylinklite.services.ChildServerService.*;

import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.app.usage.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.media.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import com.enigma.familylinklite.AdminReceiver;
import com.enigma.familylinklite.ChildServerWatchdogReceiver;
import com.enigma.familylinklite.MainActivity;
import com.enigma.familylinklite.R;
import com.enigma.familylinklite.chat.ChatIcons;
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.security.CryptoUtils;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

final class ChildMessages {
    private final ChildServerService host;

    ChildMessages(ChildServerService host) {
        this.host = host;
    }

    void showChatMessage(String text) {
        try {
            Intent i = new Intent(host, com.enigma.familylinklite.chat.ChatMessageActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra("message", text == null ? "" : text);
            host.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    void showQuickChatOverlay(String value) {
        try {
            String mode = "full", emoji = "chat", text = "Message from parent", flag = "normal";
            int minutes = 0;
            String[] parts = value == null ? new String[0] : value.split("\\|", 5);
            if (parts.length >= 3 && (parts[0].equals("banner") || parts[0].equals("full"))) {
                mode = parts[0];
                emoji = parts[1].trim().length() > 0 ? parts[1].trim() : emoji;
                text = parts[2].trim().length() > 0 ? parts[2].trim() : text;
                try {
                    if (parts.length > 3)
                        minutes = Integer.parseInt(parts[3].trim());
                } catch (Exception ignored) {
                }
                if (parts.length > 4)
                    flag = parts[4].trim();
            } else {
                String[] legacy = value == null ? new String[0] : value.split("\\|", 2);
                emoji = legacy.length > 0 && legacy[0].trim().length() > 0 ? legacy[0].trim() : emoji;
                text = legacy.length > 1 && legacy[1].trim().length() > 0 ? legacy[1].trim() : text;
            }
            boolean block = flag.equals("block");
            String reason = "Message from parent: " + text;
            if (block) {
                long until = System.currentTimeMillis() + 24L * 60L * 60000L;
                host.getSharedPreferences("rules", 0)
                    .edit()
                    .putLong("lock_until", until)
                    .putString("lock_mode", "message_block")
                    .putString("lock_reason", reason)
                    .apply();
            }
            if ("banner".equals(mode) && !block && !canShowOverlayBanner()) {
                showQuickChatNotification(emoji, text, minutes);
                return;
            }
            Intent i = new Intent(host, com.enigma.familylinklite.chat.QuickChatOverlayActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra("mode", mode);
            i.putExtra("emoji", emoji);
            i.putExtra("text", text);
            i.putExtra("minutes", minutes);
            i.putExtra("blocking", block);
            i.putExtra("reason", block ? reason : "Message from parent");
            try {
                host.startActivity(i);
                showQuickChatNotification(emoji, text, minutes);
            } catch (Exception e) {
                showQuickChatNotification(emoji, text, minutes);
            }
        } catch (Exception ignored) {
        }
    }

    boolean canShowOverlayBanner() {
        try {
            return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(host);
        } catch (Exception e) {
            return false;
        }
    }

    void showQuickChatNotification(String iconKey, String text, int minutes) {
        try {
            String stamp = com.enigma.familylinklite.storage.ChatStore.now();
            String label = ChatIcons.titlePrefix(iconKey);
            host.getSharedPreferences("p", 0)
                .edit()
                .putString("lastParentQuickMessage", text + " at " + stamp)
                .apply();
            com.enigma.familylinklite.storage.ChatStore.append(host, "Parent", text, "quick");
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            String ch = "child_quick_messages_v1";
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel c = new NotificationChannel(
                    ch, "Parental-Link chat messages", NotificationManager.IMPORTANCE_HIGH);
                c.setDescription("Chat messages from parent");
                c.enableVibration(true);
                nm.createNotificationChannel(c);
            }
            Intent open = new Intent(host, com.enigma.familylinklite.chat.QuickChatOverlayActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            open.putExtra("mode", "full");
            open.putExtra("emoji", iconKey);
            open.putExtra("text", text);
            open.putExtra("minutes", minutes);
            PendingIntent openPi = PendingIntent.getActivity(
                host, 301, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent yes = new Intent(host, com.enigma.familylinklite.ChildQuickActionReceiver.class)
                             .setAction("com.enigma.familylinklite.QUICK_DISMISS")
                             .putExtra("emoji", iconKey)
                             .putExtra("text", text);
            PendingIntent yesPi = PendingIntent.getBroadcast(
                host, 302, yes, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent inFive = new Intent(host, com.enigma.familylinklite.ChildQuickActionReceiver.class)
                                .setAction("com.enigma.familylinklite.QUICK_SNOOZE")
                                .putExtra("emoji", iconKey)
                                .putExtra("text", text);
            PendingIntent inFivePi = PendingIntent.getBroadcast(
                host, 303, inFive, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent noAnswer = new Intent(host, com.enigma.familylinklite.ChildQuickActionReceiver.class)
                                  .setAction("com.enigma.familylinklite.QUICK_NO_ANSWER")
                                  .putExtra("emoji", iconKey)
                                  .putExtra("text", text);
            PendingIntent noAnswerPi = PendingIntent.getBroadcast(
                host, 304, noAnswer, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(host, ch)
                                                                 : new Notification.Builder(host);
            b.setContentTitle(label + ": " + text)
                .setContentText("Message from parent")
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_notification_link)
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE)
                .addAction(android.R.drawable.ic_menu_send, "Yes", yesPi)
                .addAction(android.R.drawable.ic_menu_recent_history, "In 5", inFivePi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "No", noAnswerPi);
            if (Build.VERSION.SDK_INT >= 26)
                b.setTimeoutAfter(Math.max(1, minutes > 0 ? minutes : 5) * 60000L);
            nm.notify(301, b.build());
        } catch (Exception e) {
            host.broadcast("Chat notification failed: " + e.getMessage());
        }
    }

    String quickChatSummary(String value) {
        String mode = "full", iconKey = "chat", text = "Message from parent";
        String[] parts = value == null ? new String[0] : value.split("\\|", 5);
        if (parts.length >= 3 && (parts[0].equals("banner") || parts[0].equals("full"))) {
            mode = parts[0];
            iconKey = parts[1].trim().length() > 0 ? parts[1].trim() : iconKey;
            text = parts[2].trim().length() > 0 ? parts[2].trim() : text;
        } else {
            String[] legacy = value == null ? new String[0] : value.split("\\|", 2);
            iconKey = legacy.length > 0 ? legacy[0].trim() : iconKey;
            text = legacy.length > 1 ? legacy[1].trim() : text;
        }
        return ChatIcons.titlePrefix(iconKey) + ": " + text + " ("
            + (mode.equals("banner") ? "banner" : "full screen") + ")";
    }

    String childChatStatus() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String reply = p.getString("lastChildChatReply", "");
        String sent = p.getString("lastChildChatSent", "");
        String parent = p.getString("lastParentChat", "");
        String quick = p.getString("lastParentQuickMessage", "");
        String quickAction = p.getString("lastChildQuickAction", "");
        String seen = p.getString("lastParentChatSeen", "");
        String history = com.enigma.familylinklite.storage.ChatStore.lastLines(host, 10);
        if (reply.length() == 0 && sent.length() == 0 && parent.length() == 0 && quick.length() == 0
            && quickAction.length() == 0 && history.startsWith("No chat"))
            return "No message activity yet.";
        StringBuilder sb = new StringBuilder();
        if (quick.length() > 0)
            sb.append("Last chat message: ").append(quick);
        if (quickAction.length() > 0) {
            if (sb.length() > 0)
                sb.append("\n");
            sb.append("Child action: ").append(quickAction);
        }
        if (parent.length() > 0) {
            if (sb.length() > 0)
                sb.append("\n");
            sb.append("Last parent message: ").append(parent);
        }
        if (seen.length() > 0) {
            if (sb.length() > 0)
                sb.append("\n");
            sb.append("Parent message: ").append(seen);
        }
        if (reply.length() > 0) {
            if (sb.length() > 0)
                sb.append("\n");
            sb.append("Last child reply: ").append(reply);
        }
        if (sent.length() > 0) {
            if (sb.length() > 0)
                sb.append("\n");
            sb.append("Last child chat: ").append(sent);
        }
        if (history.length() > 0 && !history.startsWith("No chat")) {
            if (sb.length() > 0)
                sb.append("\n\n");
            sb.append("Recent messages:\n").append(history);
        }
        return sb.toString();
    }

    void showFullScreen(String title, String text, boolean blocking) {
        try {
            Intent i = new Intent(host, com.enigma.familylinklite.AttentionActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra("title", title);
            i.putExtra("text", text);
            i.putExtra("blocking", blocking);
            i.putExtra("reason", title);
            host.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    void closeAttentionAndReturnHome(String title, String text) {
        host.sendBroadcast(new Intent("com.enigma.familylinklite.CLOSE_ATTENTION"));
        try {
            Intent i = new Intent(host, com.enigma.familylinklite.AttentionActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("unlocked", true);
            i.putExtra("title", title);
            i.putExtra("text", text);
            i.putExtra("blocking", false);
            host.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    void showIncomingCall() {
        try {
            Intent i = new Intent(host, com.enigma.familylinklite.calls.CallActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra("mode", "incoming");
            i.putExtra("parent", host.getSharedPreferences("p", 0).getString("parentName", "Parent"));
            host.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    void requestParentUnlock(String reason) {
        SharedPreferences p = host.getSharedPreferences("rules", 0);
        long now = System.currentTimeMillis();
        long snoozeUntil = p.getLong("ask_parent_snooze_until", 0);
        if (snoozeUntil > now) {
            long mins = Math.max(1, (snoozeUntil - now + 59999) / 60000);
            host.broadcast("Ask Parent snoozed for " + mins + " min");
            host.showCommandNotification("Ask Parent paused", "Ask again in " + mins + " min.");
            return;
        }
        long last = p.getLong("last_unlock_request", 0);
        String cleanReason = (reason == null || reason.trim().length() == 0) ? "limitation" : reason.trim();
        if (now - last < 5 * 60 * 1000L) {
            host.broadcast("Unlock request already sent recently");
            host.showCommandNotification(
                "Unlock request pending", "Your parent was already notified. Try again later.");
            return;
        }
        p.edit().putLong("last_unlock_request", now).putString("last_unlock_reason", cleanReason).apply();
        host.showCommandNotification("Unlock requested", "Child asks to unlock: " + cleanReason);
        host.broadcast("Child requested unlock: " + cleanReason);
    }
}
