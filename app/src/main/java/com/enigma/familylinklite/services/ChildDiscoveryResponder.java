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

final class ChildDiscoveryResponder {
    private final ChildServerService host;

    ChildDiscoveryResponder(ChildServerService host) {
        this.host = host;
    }

    void startDiscovery() {
        if (host.discoveryThread != null && host.discoveryThread.isAlive())
            return;
        host.discoveryThread = new Thread(() -> {
            DatagramSocket listen = null;
            long lastSent = 0;
            try {
                listen = new DatagramSocket(null);
                listen.setReuseAddress(true);
                listen.bind(new InetSocketAddress(AppConfig.DISCOVERY_PORT));
                listen.setSoTimeout(2000);
            } catch (Exception e) {
                host.broadcast("Discovery listener unavailable: " + e.getMessage());
            }
            int[] burst = {0, 5, 15};
            for (int delay : burst) {
                if (!host.running)
                    return;
                try {
                    Thread.sleep(delay * 1000L);
                } catch (Exception ignored) {
                }
                sendDiscovery();
                lastSent = System.currentTimeMillis();
            }
            byte[] buf = new byte[512];
            while (host.running) {
                try {
                    if (listen != null) {
                        DatagramPacket req = new DatagramPacket(buf, buf.length);
                        listen.receive(req);
                        String msg = new String(req.getData(), 0, req.getLength(), StandardCharsets.UTF_8);
                        String[] parts = msg.split("\\|");
                        if ((parts.length >= 2 && parts[0].equals("FLITE_FIND")
                                && parts[1].equals(pairingId()))
                            || (parts.length >= 1 && parts[0].equals("FLITE_PAIR_FIND")))
                            sendDiscovery();
                    }
                } catch (SocketTimeoutException ignored) {
                } catch (Exception e) {
                    if (host.running)
                        host.broadcast("Discovery request read failed: " + e.getMessage());
                }
                long now = System.currentTimeMillis();
                if (now - lastSent > 30000L) {
                    sendDiscovery();
                    lastSent = now;
                }
            }
            try {
                if (listen != null)
                    listen.close();
            } catch (Exception ignored) {
            }
        }, "Parental-LinkDiscovery");
        host.discoveryThread.start();
    }

    void sendDiscovery() {
        try {
            SharedPreferences p = host.getSharedPreferences("p", 0);
            if (!"child".equals(p.getString("role", "child")))
                return;
            boolean linked = p.getBoolean("childLinked", false) || p.getBoolean("childConnected", false);
            boolean recoveryOpen = p.getLong("parentRelinkUntil", 0) > System.currentTimeMillis();
            String state = (!linked || recoveryOpen) ? "READY" : "LINKED";
            String name = p.getString("childNickname", "Child tablet").replace("|", " ").trim();
            String code = ""; // Pairing codes are only shown on the child.
            String payload = "FLITE|1|" + PORT + "|" + pairingId() + "|" + name + "|" + APP_VERSION + "|"
                + state + "|" + code;
            byte[] data = payload.getBytes(StandardCharsets.UTF_8);
            DatagramSocket ds = new DatagramSocket();
            ds.setBroadcast(true);
            DatagramPacket packet = new DatagramPacket(
                data, data.length, InetAddress.getByName("255.255.255.255"), AppConfig.DISCOVERY_PORT);
            ds.send(packet);
            ds.close();
        } catch (Exception e) {
            host.broadcast("Discovery broadcast failed: " + e.getMessage());
        }
    }

    String pairingId() {
        return CryptoUtils.pairingId(host.key);
    }
}
