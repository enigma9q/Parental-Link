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

final class ChildCommandRouter {
    private final ChildServerService host;

    ChildCommandRouter(ChildServerService host) {
        this.host = host;
    }

    String handle(JSONObject j) throws Exception {
        int otherProtocol = j.optInt("protocol", 1);
        int otherMin = j.optInt("minProtocol", 1);
        if (PROTOCOL_VERSION < otherMin || otherProtocol < MIN_PROTOCOL)
            return "Update required: incompatible protocol";
        String commandId = j.optString("id", "");
        if (commandId.length() > 0) {
            if (host.recentCommands.contains(commandId))
                return "Duplicate command ignored";
            host.recentCommands.add(commandId);
            if (host.recentCommands.size() > 200) {
                Iterator<String> it = host.recentCommands.iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
        }
        String type = j.optString("type"), value = j.optString("value");
        if (type.equals("launcher_config")) {
            return host.childRestrictions.applyLauncherConfig(value);
        }
        if (type.equals("set_child_icon")) {
            String icon = value == null ? "\uD83D\uDCFA" : value.trim();
            if (icon.length() == 0)
                icon = "\uD83D\uDCFA";
            host.getSharedPreferences("p", 0).edit().putString("childIcon", icon).apply();
            host.showCommandNotification("Device icon changed", icon);
            return "Child icon saved";
        }
        if (type.equals("call_child")) {
            host.childMessages.showIncomingCall();
            host.showCommandNotification("Incoming parent call", "Parent wants to call this device.");
            return "Incoming call shown";
        }
        if (type.equals("message")) {
            host.childMessages.showFullScreen("Message from parent", value, false);
            host.showCommandNotification("Message from parent", value);
            return "Message shown";
        }
        if (type.equals("chat")) {
            host.childMessages.showChatMessage(value);
            host.showCommandNotification("Chat from parent", value);
            return "Chat shown";
        }
        if (type.equals("quick_chat")) {
            host.childMessages.showQuickChatOverlay(value);
            host.showCommandNotification("Chat", host.childMessages.quickChatSummary(value));
            return "Chat shown";
        }
        if (type.equals("chat_status")) {
            return host.childMessages.childChatStatus();
        }
        if (type.equals("set_language")) {
            String lang = value == null ? "system" : value.trim();
            if (!(lang.equals("system") || lang.equals("en") || lang.equals("el") || lang.equals("fr")))
                return "Invalid language";
            host.getSharedPreferences("p", 0).edit().putString("appLanguage", lang).apply();
            host.showCommandNotification("Language changed", "Language: " + lang);
            return "Language saved: " + lang;
        }
        if (type.equals("otp_generate")) {
            String who = value != null && value.length() > 0 ? value : "Parent Control";
            String code =
                String.format(java.util.Locale.US, "%06d", new java.security.SecureRandom().nextInt(1000000));
            host.getSharedPreferences("p", 0)
                .edit()
                .putString("childOtp", com.enigma.familylinklite.security.Credentials.seal("childOtp",code)).putLong("childOtpExpires",System.currentTimeMillis()+300000)
                .putString("childOtpParent", who)
                .apply();
            host.broadcast("One-time unlock code generated for " + who);
            return "OTP:" + code;
        }
        if (type.equals("ping")) {
            if (value.equals("start")) {
                host.childSound.startAlarm();
                return "Ping start";
            } else {
                host.childSound.stopAlarm();
                host.sendBroadcast(new Intent("com.enigma.familylinklite.CLOSE_PING"));
                return "Ping stop";
            }
        }
        if (type.equals("dnd_allow_ping")) {
            return host.childSound.allowPingThroughDnd();
        }
        if (type.equals("dnd_restore")) {
            return host.childSound.restoreDndFilter();
        }
        if (type.equals("volume")) {
            return host.childSound.handleVolumeCommand(value);
        }
        if (type.equals("hello")) {
            return "VERSION: " + APP_VERSION + "\nPROTOCOL: " + PROTOCOL_VERSION
                + "\nCAPABILITIES: " + CAPABILITIES + "\nPERMISSIONS: " + host.childStatus.permissionStatus()
                + "\nDND: " + host.childSound.dndStatus() + "\nBATTERY: " + host.childStatus.batteryPercent()
                + "\nCHARGING: " + host.childStatus.isCharging()
                + "\nWIFI_BARS: " + host.childStatus.wifiBars() + "\n"
                + host.childStatus.childRemovalStatusLines() + host.childStatus.unlockRequestStatusLines();
        }
        if (type.equals("usage")) {
            return host.childUsage.usageToday();
        }
        if (type.equals("current_app")) {
            return "CURRENT_APP: " + host.childUsage.currentApp();
        }
        if (type.equals("block_current")) {
            String app = host.childUsage.currentPackage();
            if (app.length() == 0)
                return "No current app detected. Enable Usage Access on the tablet.";
            String res = host.childRestrictions.blockApp(app, 1440);
            host.childMessages.showFullScreen(
                "Blocked app", host.childRestrictions.appLabel(app) + " is blocked until tomorrow.", true);
            return res;
        }
        if (type.equals("timeout_app")) {
            String[] parts = value == null ? new String[0] : value.split("\\|", 2);
            String app = parts.length > 0 ? parts[0].trim() : "";
            int mins = 30;
            try {
                if (parts.length > 1)
                    mins = Integer.parseInt(parts[1].trim());
            } catch (Exception ignored) {
            }
            if (app.length() == 0)
                return "No app provided";
            return host.childRestrictions.blockApp(app, Math.max(1, mins));
        }
        if (type.equals("lock_screen")) {
            return host.childRestrictions.lockNow("Parent requested screen lock");
        }
        if (type.equals("lock_timeout")) {
            host.childUsage.rememberReturnPackage("");
            int mins = 0;
            try {
                mins = Integer.parseInt(value.trim());
            } catch (Exception ignored) {
            }
            long until = System.currentTimeMillis() + Math.max(1, mins) * 60000L;
            host.getSharedPreferences("rules", 0)
                .edit()
                .putLong("lock_until", until)
                .putString("lock_mode", "timeout")
                .apply();
            host.childMessages.showFullScreen(
                "Timeout active", "This device is in timeout for " + Math.max(1, mins) + " minutes.", true);
            host.showCommandNotification(
                "Tablet timeout", "Timeout active for " + Math.max(1, mins) + " minutes.");
            return "Timeout active for " + Math.max(1, mins) + " minutes";
        }
        if (type.equals("disable_use")) {
            host.childUsage.rememberReturnPackage("");
            long until = System.currentTimeMillis() + 24L * 60L * 60000L;
            host.getSharedPreferences("rules", 0)
                .edit()
                .putLong("lock_until", until)
                .putString("lock_mode", "disable")
                .apply();
            host.childMessages.showFullScreen(
                "Device disabled", "Your parent disabled this device until tomorrow.", true);
            host.showCommandNotification("Device disabled", "Disabled until tomorrow.");
            return "Device disabled until tomorrow";
        }
        if (type.equals("enable_use") || type.equals("stop_timeout")) {
            host.getSharedPreferences("rules", 0)
                .edit()
                .remove("lock_until")
                .remove("lock_mode")
                .remove("last_unlock_request")
                .remove("last_unlock_reason")
                .remove("ask_parent_snooze_until")
                .apply();
            host.childMessages.closeAttentionAndReturnHome(
                "Device enabled", "Parental-Link disabled screen removed.");
            host.showCommandNotification("Device enabled", "Parental-Link disabled screen removed.");
            return "Device use enabled";
        }
        if (type.equals("snooze_ask_parent")) {
            int mins = 15;
            try {
                mins = Integer.parseInt(value.trim());
            } catch (Exception ignored) {
            }
            long until = System.currentTimeMillis() + Math.max(1, mins) * 60000L;
            host.getSharedPreferences("rules", 0).edit().putLong("ask_parent_snooze_until", until).apply();
            host.showCommandNotification(
                "Ask parent snoozed", "Ask Parent is paused for " + Math.max(1, mins) + " minutes.");
            return "Ask Parent snoozed for " + Math.max(1, mins) + " minutes";
        }
        if (type.equals("update_prompt")) {
            host.showCommandNotification("Parental-Link update",
                "Parent requests update to " + (value.length() > 0 ? value : "the latest version")
                    + ". Open the parent release page and install when available.");
            return "Update prompt shown";
        }
        if (type.equals("child_audio_status")) {
            return host.childSound.childAudioStatus();
        }
        if (type.equals("list_apps")) {
            return host.childRestrictions.installedAppsList();
        }
        if (type.equals("block_app")) {
            return host.childRestrictions.blockAppByPackage(value);
        }
        if (type.equals("timeout_current_app")) {
            String app = host.childUsage.currentPackage();
            if (app.length() == 0)
                return "No current app detected. Enable Usage Access on the tablet.";
            int mins = 30;
            try {
                mins = Integer.parseInt(value.trim());
            } catch (Exception ignored) {
            }
            return host.childRestrictions.blockApp(app, Math.max(1, mins));
        }
        if (type.equals("blocked_apps")) {
            return host.childRestrictions.blockedAppsList();
        }
        if (type.equals("unblock_app")) {
            String pkg = value == null ? "" : value.trim();
            if (pkg.length() == 0)
                return "No package provided";
            host.getSharedPreferences("rules", 0).edit().remove("blocked_until_" + pkg).apply();
            host.broadcast("Unblocked app: " + pkg);
            return "Unblocked app: " + pkg;
        }
        if (type.equals("app_icon")) {
            return host.getAppIconBase64(value);
        }
        if (type.equals("verify_offline_challenge")) {
            return host.verifyOfflineChallenge(value);
        }
        if (type.equals("remove_parental_link")) {
            host.getSharedPreferences("p", 0)
                .edit()
                .putBoolean("childRemovalPending", true)
                .putString("childRemovalReason", value == null ? "parent request" : value)
                .putLong("childRemovalRequestedAt", System.currentTimeMillis())
                .apply();
            host.showCommandNotification("Removal authorisation needed",
                "Parent requested removal. Open Parental-Link "
                    + "on the child device to authorise.");
            host.broadcast("Parent requested removal. Authorisation needed on child device.");
            return "Removal request received on child. Authorisation needed on "
                + "child device";
        }
        if (type.equals("remove_all_limitations")) {
            return host.childRestrictions.removeAllLimitations("parent command");
        }
        if (type.equals("profile")) {
            return host.childRestrictions.applyProfile(value);
        }
        return "Unknown command";
    }
}
