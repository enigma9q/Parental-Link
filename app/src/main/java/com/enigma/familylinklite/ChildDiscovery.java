package com.enigma.familylinklite;

import static com.enigma.familylinklite.MainActivity.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.protocol.CommandPacket;
import com.enigma.familylinklite.security.CryptoUtils;
import com.enigma.familylinklite.storage.SavedConnection;
import com.google.zxing.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

final class ChildDiscovery {
    private final MainActivity host;

    ChildDiscovery(MainActivity host) {
        this.host = host;
    }

    void startDiscoveryListener() {
        if (host.discoveryListenThread != null && host.discoveryListenThread.isAlive())
            return;
        host.discoveryListenThread = new Thread(() -> {
            try {
                DatagramSocket ds = new DatagramSocket(null);
                ds.setReuseAddress(true);
                ds.bind(new InetSocketAddress(DISCOVERY_PORT));
                byte[] buf = new byte[512];
                while (true) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    ds.receive(p);
                    String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    String[] parts = msg.split("\\|", -1);
                    if (parts.length >= 4 && parts[0].equals("FLITE")) {
                        String ip = p.getAddress().getHostAddress();
                        String name = parts.length > 4 ? parts[4] : "Child device";
                        String version = parts.length > 5 ? parts[5] : "";
                        String ready = parts.length > 6 ? parts[6] : "";
                        String code = "";
                        boolean known = false;
                        try {
                            known = host.key != null && parts[3].equals(pairingId());
                        } catch (Exception ignored) {
                        }
                        if (known) {
                            if (!ip.equals(host.childIp)) {
                                host.childIp = ip;
                                new SavedConnection(host).saveChildIp(host.childIp);
                                host.addLog(
                                    "Connection", "Info", "Child rediscovered", "New IP: " + host.childIp);
                                host.runOnUiThread(() -> {
                                    host.toast("Child rediscovered at " + host.childIp);
                                    if ("dashboard".equals(host.currentScreen))
                                        host.dashboardSync.prototypeRefresh(true);
                                });
                            }
                        } else {
                            SharedPreferences prefs = host.getSharedPreferences("p", 0);
                            String savedIp = prefs.getString("childIp", "");
                            if (savedIp.length() > 0 && savedIp.equals(ip) && "READY".equalsIgnoreCase(ready)
                                && host.key != null) {
                                prefs.edit()
                                    .putBoolean("pairingMismatch", true)
                                    .putString(
                                        "pairingMismatchReason", "Child device was reset and unlinked.")
                                    .putString("pairingMismatchMessage",
                                        "Child device was reset or removed settings, and is ready to pair again.")
                                    .putLong("pairingMismatchAt", System.currentTimeMillis())
                                    .apply();
                                host.runOnUiThread(() -> {
                                    if ("dashboard".equals(host.currentScreen))
                                        host.parentDashboard.showJavaDashboardPrototype();
                                });
                            }
                            if ("pair_parent".equals(host.currentScreen)
                                || "devices".equals(host.currentScreen)) {
                                if ("READY".equalsIgnoreCase(ready)) {
                                    updateLiveDiscoveredChild(ip, name, version, ready, code);
                                }
                            }
                        }
                    } else if (parts.length >= 2 && parts[0].equals("FLITE_CHILD_REMOVED")) {
                        String removedIp = p.getAddress().getHostAddress();
                        SharedPreferences prefs = host.getSharedPreferences("p", 0);
                        String savedIp = prefs.getString("childIp", "");
                        if (savedIp.length() > 0 && savedIp.equals(removedIp)) {
                            prefs.edit()
                                .putBoolean("pairingMismatch", true)
                                .putString("pairingMismatchReason", "Child settings were reset.")
                                .putString("pairingMismatchMessage",
                                    "Child tablet removed Parental-Link settings and is no longer linked.")
                                .putLong("pairingMismatchAt", System.currentTimeMillis())
                                .apply();
                            host.runOnUiThread(() -> {
                                host.toast("Child tablet unlinked or reset");
                                if ("dashboard".equals(host.currentScreen))
                                    host.parentDashboard.showJavaDashboardPrototype();
                            });
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }, "Parental-LinkParentDiscovery");
        host.discoveryListenThread.start();
    }

    void updateLiveDiscoveredChild(String ip, String name, String version, String ready, String code) {
        if (ip == null || ip.trim().length() == 0)
            return;
        final String cleanIp = ip.trim();
        long now = System.currentTimeMillis();
        String cleanCode = code == null ? "" : code.replaceAll("\\D", "");
        DiscoveredChildDevice existing = host.liveDiscoveredChildren.get(cleanIp);
        boolean isNew = existing == null;
        boolean codeChanged = false;
        if (isNew) {
            DiscoveredChildDevice d =
                new DiscoveredChildDevice(cleanIp, name, version, ready, cleanCode, now);
            host.liveDiscoveredChildren.put(cleanIp, d);
        } else {
            existing.lastSeenMs = now;
            existing.name = name;
            existing.version = version;
            existing.ready = ready;
            if (cleanCode.length() > 0 && !cleanCode.equals(existing.code)) {
                existing.code = cleanCode;
                existing.codeUpdatedAtMs = now;
                existing.codeJustChanged = true;
                codeChanged = true;
            }
        }
        final boolean notifyCodeChange = codeChanged;
        final String updatedCode = cleanCode;
        final String deviceName = name;
        host.runOnUiThread(() -> {
            if (notifyCodeChange) {
                host.toast("Pairing code for " + deviceName + " updated to " + updatedCode);
                if (host.pairCodeAlertNotice != null) {
                    host.pairCodeAlertNotice.setText(
                        "\u26A0 Pairing code for " + deviceName + " updated to " + updatedCode);
                    host.pairCodeAlertNotice.setVisibility(View.VISIBLE);
                }
            }
            if ("pair_parent".equals(host.currentScreen))
                host.childPairing.refreshDiscoveredChildrenUI();
        });
    }

    void requestChildDiscovery() {
        try {
            String payload = host.key == null
                ? "FLITE_PAIR_FIND|" + host.getSharedPreferences("p", 0).getString("localDeviceId", "")
                : "FLITE_FIND|" + pairingId() + "|"
                    + host.getSharedPreferences("p", 0).getString("localDeviceId", "");
            byte[] data = payload.getBytes(StandardCharsets.UTF_8);
            new Thread(() -> {
                try {
                    DatagramSocket ds = new DatagramSocket();
                    ds.setBroadcast(true);
                    DatagramPacket p = new DatagramPacket(
                        data, data.length, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT);
                    ds.send(p);
                    ds.close();
                } catch (Exception e) {
                    host.addLog("Connection", "Warning", "Discovery request failed", e.getMessage());
                }
            }, "Parental-LinkFindChild").start();
        } catch (Exception ignored) {
        }
    }

    void searchForChildOnNetwork(String reason, boolean redraw) {
        host.dashboardSync.loadLatestSavedChild();
        SharedPreferences p = host.getSharedPreferences("p", 0);
        if (p.getBoolean("connectionSearchActive", false)) {
            long started = p.getLong("connectionSearchStartedAt", 0);
            if (started > 0 && System.currentTimeMillis() - started < 45000L)
                return;
            clearConnectionSearch();
        }
        host.addLog("Connection", "Info", "Broadcast search started", reason);
        markConnectionSearch("broadcast", redraw);
        requestChildDiscovery();
        new Thread(() -> {
            try {
                Thread.sleep(1800);
            } catch (Exception ignored) {
            }
            if (!host.getSharedPreferences("p", 0).getBoolean("connectionSearchActive", false))
                return;
            scanLocalNetworkForChild(reason, redraw);
        }, "Parental-LinkScanDelay").start();
    }

    void markConnectionSearch(String status, boolean redraw) {
        host.getSharedPreferences("p", 0)
            .edit()
            .putBoolean("connectionSearchActive", true)
            .putLong("connectionSearchStartedAt", System.currentTimeMillis())
            .putString("connectionSearchStatus", status)
            .apply();
        if ("dashboard".equals(host.currentScreen))
            host.parentDashboard.showJavaDashboardPrototype();
    }

    void clearConnectionSearch() {
        host.getSharedPreferences("p", 0)
            .edit()
            .putBoolean("connectionSearchActive", false)
            .remove("connectionSearchStartedAt")
            .remove("connectionSearchStatus")
            .apply();
    }

    void scanLocalNetworkForChild(String reason, boolean redraw) {
        new Thread(() -> {
            try {
                host.dashboardSync.loadLatestSavedChild();
                String own = host.networkTools.getIp();
                String prefix = subnetPrefix(own);
                if (prefix.length() == 0 || host.key == null) {
                    clearConnectionSearch();
                    return;
                }
                host.getSharedPreferences("p", 0)
                    .edit()
                    .putString("connectionSearchStatus", "scanning 0%")
                    .apply();
                host.runOnUiThread(() -> {
                    if ("dashboard".equals(host.currentScreen))
                        host.parentDashboard.showJavaDashboardPrototype();
                });
                host.addLog(
                    "Connection", "Info", "Searching local network", reason + " on " + prefix + "0/24");
                String self = own == null ? "" : own.trim();
                int lastPct = -1;
                int lastActivityPct = -25;
                for (int i = 1; i <= 254; i++) {
                    int pct = Math.min(100, Math.max(1, (int) Math.round(i * 100.0 / 254.0)));
                    if (pct >= lastPct + 10 || pct == 100) {
                        lastPct = pct;
                        host.getSharedPreferences("p", 0)
                            .edit()
                            .putString("connectionSearchStatus", "scanning " + pct + "%")
                            .apply();
                        host.runOnUiThread(() -> {
                            if ("dashboard".equals(host.currentScreen))
                                host.parentDashboard.showJavaDashboardPrototype();
                        });
                    }
                    if (pct >= lastActivityPct + 25 || pct == 100) {
                        lastActivityPct = pct;
                        host.addLog("Connection", "Info", "Network scan " + pct + "%",
                            "Encrypted search on " + prefix + "0/24");
                    }
                    String ip = prefix + i;
                    if (ip.equals(self))
                        continue;
                    String resp = tryEncryptedHello(ip);
                    if (resp != null && resp.contains("VERSION:")) {
                        host.childIp = ip;
                        new SavedConnection(host).saveChildIp(ip);
                        clearConnectionSearch();
                        host.dashboardSync.updateStatusFromHello(resp);
                        host.addLog("Connection", "Info", "Child found on network", "New IP: " + ip);
                        host.runOnUiThread(() -> {
                            host.toast("Child found at " + ip);
                            if ("dashboard".equals(host.currentScreen))
                                host.parentDashboard.showJavaDashboardPrototype();
                        });
                        return;
                    }
                }
                clearConnectionSearch();
                host.addLog("Connection", "Warning", "Network search found no child", reason);
            } catch (Exception e) {
                clearConnectionSearch();
                host.addLog("Connection", "Warning", "Network search failed", e.getMessage());
            }
            host.runOnUiThread(() -> {
                if ("dashboard".equals(host.currentScreen))
                    host.parentDashboard.showJavaDashboardPrototype();
            });
        }, "Parental-LinkNetworkScan").start();
    }

    String subnetPrefix(String ip) {
        try {
            if (ip == null)
                return "";
            String[] parts = ip.trim().split("\\.");
            if (parts.length != 4)
                return "";
            return parts[0] + "." + parts[1] + "." + parts[2] + ".";
        } catch (Exception e) {
            return "";
        }
    }

    String tryEncryptedHello(String ip) {
        Socket socket = null;
        try {
            SavedConnection c = new SavedConnection(host);
            JSONObject packet = CommandPacket.create("hello", "", c.parentName(), c.localDeviceId());
            socket = new Socket();
            socket.connect(new InetSocketAddress(ip, PORT), 260);
            socket.setSoTimeout(700);
            PrintWriter writer = new PrintWriter(socket.getOutputStream(), true);
            writer.println(CommandClient.encrypt(packet.toString(), host.key));
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            String encrypted = reader.readLine();
            if (encrypted == null || encrypted.trim().length() == 0)
                return null;
            return CommandClient.decrypt(encrypted, host.key);
        } catch (Exception ignored) {
            return null;
        } finally {
            try {
                if (socket != null)
                    socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    String pairingId() {
        if (host.parentEnrollment.secondary()) {
            // Discovery advertises the child's primary channel ID, shared in the approved device record.
            return host.getSharedPreferences("p", 0).getString("childInternalId", "");
        }
        return CryptoUtils.pairingId(host.key);
    }
}
