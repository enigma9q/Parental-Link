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
import com.enigma.familylinklite.security.*;
import com.enigma.familylinklite.security.Credentials;
import com.enigma.familylinklite.security.CryptoUtils;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

final class PrimaryPairing {
    private final ChildServerService host;

    PrimaryPairing(ChildServerService host) {
        this.host = host;
    }

    String handlePair(String line, String ip) {
        try {
            String[] p = line.split("\\|");
            String code = p.length > 1 ? p[1].replaceAll("\\D", "") : "";
            String parentId = p.length > 2 ? p[2] : "";
            if (p.length != 4 || parentId.isEmpty() || !code.matches("[0-9]{6}"))
                return "NO|update-required";
            SharedPreferences prefs = host.getSharedPreferences("p", 0);
            boolean linked =
                prefs.getBoolean("childLinked", false) || prefs.getBoolean("childConnected", false);
            boolean recoveryOpen = prefs.getLong("parentRelinkUntil", 0) > System.currentTimeMillis();
            if (linked && !recoveryOpen)
                return "NO|relink-not-authorised";
            if (code.equals(currentPairCode(host.key))) {
                byte[] fresh = ParentIdentity.randomKey();
                String wrapped = ParentIdentity.wrap(p[3], fresh);
                String previousParentId = prefs.getString("parentDeviceId", "");
                SharedPreferences.Editor editor =
                    prefs.edit()
                        .putString("role", "child")
                        .putBoolean("childConnected", true)
                        .putBoolean("childLinked", true)
                        .putString("parentDeviceId", parentId)
                        .putString("parentIp", ip)
                        .putString("parentName", prefs.getString("parentName", "Parent Control"))
                        .putLong("childPairedAt", System.currentTimeMillis())
                        .remove("parentRelinkUntil");
                if (recoveryOpen)
                    editor.putString("previousParentDeviceId", previousParentId)
                        .putLong("parentRelinkedAt", System.currentTimeMillis());
                ParentAccess.clear(editor)
                    .remove("lastAdminTime")
                    .putString("key", Credentials.seal("key", ParentIdentity.encode(fresh)));
                if (!editor.commit())
                    return "NO|storage";
                host.key = fresh;
                host.broadcast(recoveryOpen ? "Parent re-linked from this child device."
                                            : "Pairing approved for " + ip + ". Child is now linked.");
                host.sendBroadcast(new Intent("com.enigma.familylinklite.CHILD_PAIRED"));
                try {
                    Intent open = new Intent(host, MainActivity.class);
                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    open.putExtra("open", "child_dashboard");
                    host.startActivity(open);
                } catch (Exception ignored) {
                }
                String deviceName = (Build.MANUFACTURER + " " + Build.MODEL).trim().replace("|", " ");
                return "OK|" + wrapped + "|" + host.childDiscoveryResponder.pairingId() + "|" + APP_VERSION
                    + "|" + PROTOCOL_VERSION + "|" + MIN_PROTOCOL + "|" + CAPABILITIES + "|" + deviceName;
            }
            host.blockedIps.put(ip, System.currentTimeMillis() + 60000);
            host.broadcast("Wrong pairing code from " + ip + ". Blocked for 60 seconds.");
            return "NO|wrong-code";
        } catch (Exception e) {
            return "NO|" + e.getMessage();
        }
    }

    String currentPairCode(byte[] k) {
        return CryptoUtils.currentPairCode(k, pairCodeEpochMs());
    }

    long pairCodeEpochMs() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        long epoch = p.getLong("pairCodeEpochMs", 0);
        if (epoch <= 0) {
            epoch = System.currentTimeMillis();
            p.edit().putLong("pairCodeEpochMs", epoch).apply();
        }
        return epoch;
    }
}
