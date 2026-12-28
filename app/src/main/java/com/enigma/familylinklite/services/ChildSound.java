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

final class ChildSound {
    private final ChildServerService host;

    ChildSound(ChildServerService host) {
        this.host = host;
    }

    String childAudioStatus() {
        String ts = host.getSharedPreferences("p", 0).getString("lastChildAudioMessage", "");
        if (ts.length() == 0)
            return "No child audio message ready.";
        return "Child audio message ready: " + ts;
    }

    String handleVolumeCommand(String value) {
        try {
            String stream = "media";
            int percent = 50;
            String mode = "set";
            if (value != null && value.contains("|")) {
                String[] p = value.split("\\|");
                if (p.length > 0)
                    stream = p[0];
                if (p.length > 1 && p[1].length() > 0)
                    percent = Integer.parseInt(p[1]);
                if (p.length > 2)
                    mode = p[2];
            } else
                percent = Integer.parseInt(value);
            stream = normalStreamName(stream);
            percent = Math.max(0, Math.min(100, percent));
            SharedPreferences rules = host.getSharedPreferences("rules", 0);
            if ("mute".equalsIgnoreCase(mode)) {
                enableStickyMute(stream);
                return "Mute enforced for " + stream + ". Previous level saved.";
            }
            if ("unmute".equalsIgnoreCase(mode)) {
                int restored = disableStickyMute(stream);
                return "Mute removed for " + stream + ". Restored previous level: " + restored + "%";
            }
            if ("current".equalsIgnoreCase(mode)) {
                int maxPct = rules.getInt("volume_max_" + stream, 100);
                percent = Math.min(percent, Math.max(0, Math.min(100, maxPct)));
                setVol(stream, percent, true);
                return "Current volume " + stream + " set to " + percent + "%";
            }
            rules.edit().putInt("volume_max_" + stream, percent).apply();
            if (!rules.getBoolean("volume_muted_" + stream, false))
                setVol(stream, Math.min(currentVolumePercent(stream), percent), true);
            return "Volume " + stream + " " + mode + " set to " + percent + "%";
        } catch (Exception e) {
            return "Volume command failed: " + e.getMessage();
        }
    }

    String normalStreamName(String stream) {
        if (stream == null)
            return "media";
        stream = stream.toLowerCase(java.util.Locale.US);
        if (stream.contains("call"))
            return "calls";
        if (stream.contains("notification"))
            return "notifications";
        if (stream.contains("system"))
            return "system";
        return "media";
    }

    int streamId(String stream) {
        stream = normalStreamName(stream);
        if (stream.contains("call"))
            return AudioManager.STREAM_VOICE_CALL;
        if (stream.contains("notification"))
            return AudioManager.STREAM_NOTIFICATION;
        if (stream.contains("system"))
            return AudioManager.STREAM_SYSTEM;
        return AudioManager.STREAM_MUSIC;
    }

    int currentVolumePercent(String stream) {
        try {
            AudioManager a = (AudioManager) host.getSystemService(AUDIO_SERVICE);
            int sid = streamId(stream);
            int max = Math.max(1, a.getStreamMaxVolume(sid));
            return Math.round(a.getStreamVolume(sid) * 100f / max);
        } catch (Exception e) {
            return 0;
        }
    }

    void setVol(String stream, int percent, boolean unmute) {
        AudioManager a = (AudioManager) host.getSystemService(AUDIO_SERVICE);
        int sid = streamId(stream);
        int max = a.getStreamMaxVolume(sid);
        int v = Math.max(0, Math.min(max, Math.round(max * percent / 100f)));
        if (unmute) {
            try {
                a.adjustStreamVolume(sid, AudioManager.ADJUST_UNMUTE, 0);
            } catch (Exception ignored) {
            }
        }
        a.setStreamVolume(sid, v, 0);
    }

    void enableStickyMute(String stream) {
        stream = normalStreamName(stream);
        SharedPreferences rules = host.getSharedPreferences("rules", 0);
        int current = currentVolumePercent(stream);
        int savedPrev = rules.getInt("volume_prev_" + stream, -1);
        int prev = current > 0
            ? current
            : (savedPrev > 0 ? savedPrev : Math.max(1, rules.getInt("volume_max_" + stream, 50)));
        rules.edit().putBoolean("volume_muted_" + stream, true).putInt("volume_prev_" + stream, prev).apply();
        AudioManager a = (AudioManager) host.getSystemService(AUDIO_SERVICE);
        int sid = streamId(stream);
        try {
            a.adjustStreamVolume(sid, AudioManager.ADJUST_MUTE, 0);
        } catch (Exception ignored) {
        }
        a.setStreamVolume(sid, 0, 0);
        host.broadcast("Mute enforced: " + stream);
    }

    int disableStickyMute(String stream) {
        stream = normalStreamName(stream);
        SharedPreferences rules = host.getSharedPreferences("rules", 0);
        int prev =
            rules.getInt("volume_prev_" + stream, Math.max(1, rules.getInt("volume_max_" + stream, 50)));
        int maxPct = rules.getInt("volume_max_" + stream, 100);
        int restore = Math.max(0, Math.min(prev, maxPct));
        rules.edit().putBoolean("volume_muted_" + stream, false).apply();
        setVol(stream, restore, true);
        host.broadcast("Mute removed: " + stream + " restored to " + restore + "%");
        return restore;
    }

    void startVolumeEnforcer() {
        if (host.volumeThread != null && host.volumeThread.isAlive())
            return;
        host.volumeThread = new Thread(() -> {
            while (host.running) {
                try {
                    Thread.sleep(2500);
                } catch (Exception ignored) {
                }
                try {
                    enforceVolume("media");
                    enforceVolume("calls");
                    enforceVolume("notifications");
                    enforceVolume("system");
                } catch (Exception ignored) {
                }
            }
        }, "Parental-LinkVolumeEnforcer");
        host.volumeThread.start();
    }

    void enforceVolume(String stream) {
        stream = normalStreamName(stream);
        SharedPreferences rules = host.getSharedPreferences("rules", 0);
        AudioManager a = (AudioManager) host.getSystemService(AUDIO_SERVICE);
        int sid = streamId(stream);
        if (rules.getBoolean("volume_muted_" + stream, false)) {
            int current = a.getStreamVolume(sid);
            boolean isMuted = false;
            try {
                isMuted = a.isStreamMute(sid);
            } catch (Exception ignored) {
            }
            if (current > 0 || !isMuted) {
                try {
                    a.adjustStreamVolume(sid, AudioManager.ADJUST_MUTE, 0);
                } catch (Exception ignored) {
                }
                a.setStreamVolume(sid, 0, 0);
                host.broadcast("Mute restored by parent rule: " + stream);
            }
            return;
        }
        int maxPct = rules.getInt("volume_max_" + stream, -1);
        if (maxPct < 0)
            return;
        int max = a.getStreamMaxVolume(sid);
        int current = a.getStreamVolume(sid);
        int allowed = Math.max(0, Math.min(max, Math.round(max * maxPct / 100f)));
        if (current > allowed) {
            a.setStreamVolume(sid, allowed, 0);
            host.broadcast("Volume reduced to parent maximum: " + stream + " " + maxPct + "%");
        }
    }

    String dndStatus() {
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            int filter = nm.getCurrentInterruptionFilter();
            boolean access = nm.isNotificationPolicyAccessGranted();
            String label = "unknown";
            if (filter == NotificationManager.INTERRUPTION_FILTER_ALL)
                label = "OFF";
            else if (filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY
                || filter == NotificationManager.INTERRUPTION_FILTER_ALARMS
                || filter == NotificationManager.INTERRUPTION_FILTER_NONE)
                label = "ON";
            return label + " / policy access " + (access ? "yes" : "no");
        } catch (Exception e) {
            return "unknown";
        }
    }

    String allowPingThroughDnd() {
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            if (nm == null)
                return "DND service unavailable";
            if (!nm.isNotificationPolicyAccessGranted())
                return "DND policy access missing";
            host.previousDndFilter = nm.getCurrentInterruptionFilter();
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
            host.getSharedPreferences("rules", 0)
                .edit()
                .putInt("previous_dnd_filter", host.previousDndFilter)
                .apply();
            return "DND temporarily opened for ping";
        } catch (Exception e) {
            return "DND change failed: " + e.getMessage();
        }
    }

    String restoreDndFilter() {
        try {
            NotificationManager nm = (NotificationManager) host.getSystemService(NOTIFICATION_SERVICE);
            if (nm == null)
                return "DND service unavailable";
            int saved =
                host.getSharedPreferences("rules", 0).getInt("previous_dnd_filter", host.previousDndFilter);
            if (nm.isNotificationPolicyAccessGranted() && saved > 0) {
                nm.setInterruptionFilter(saved);
                host.getSharedPreferences("rules", 0).edit().remove("previous_dnd_filter").apply();
                host.previousDndFilter = -1;
                return "DND restored";
            }
            return "DND restore skipped";
        } catch (Exception e) {
            return "DND restore failed: " + e.getMessage();
        }
    }

    void setMediaVol(int percent) {
        AudioManager a = (AudioManager) host.getSystemService(AUDIO_SERVICE);
        int max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int v = Math.max(0, Math.min(max, Math.round(max * percent / 100f)));
        a.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
    }

    void startAlarm() {
        host.alarm = true;
        host.getSharedPreferences("rules", 0).edit().putBoolean("ping_active", true).apply();
        allowPingThroughDnd();
        try {
            AudioManager a = (AudioManager) host.getSystemService(AUDIO_SERVICE);
            int maxMusic = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int maxAlarm = a.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            int targetMusic = Math.max(1, Math.round(maxMusic * 0.85f));
            int targetAlarm = Math.max(1, Math.round(maxAlarm * 0.85f));
            a.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            a.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_UNMUTE, 0);
            a.setStreamVolume(AudioManager.STREAM_MUSIC, targetMusic, 0);
            a.setStreamVolume(AudioManager.STREAM_ALARM, targetAlarm, 0);
        } catch (Exception ignored) {
        }
        if (host.tone == null)
            host.tone = new ToneGenerator(AudioManager.STREAM_ALARM, 80);
        host.showCommandNotification("Parent is pinging",
            "The tablet is playing a softer attention chime. "
                + "Stop it from the tablet or parent phone.");
        try {
            Intent pi = new Intent(host, com.enigma.familylinklite.PingActivity.class);
            pi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            host.startActivity(pi);
        } catch (Exception ignored) {
        }
        new Thread(() -> {
            while (host.alarm) {
                try {
                    host.tone.startTone(ToneGenerator.TONE_PROP_PROMPT, 450);
                    Thread.sleep(2600);
                } catch (Exception ignored) {
                }
            }
        }, "Parental-LinkPingChime").start();
    }

    void stopAlarm() {
        host.alarm = false;
        host.getSharedPreferences("rules", 0).edit().putBoolean("ping_active", false).apply();
        if (host.tone != null)
            host.tone.stopTone();
        restoreDndFilter();
    }
}
