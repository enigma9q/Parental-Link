package com.enigma.familylinklite;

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

final class ParentCommands {
    private final MainActivity host;

    ParentCommands(MainActivity host) {
        this.host = host;
    }

    void cmd(String type, String value) {
        cmdWithCallback(type, value, resp -> { host.out(resp); }, err -> { host.out(err); });
    }

    void recordCommandStatus(String id, String command, String status, String details, String value) {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String safe = (details == null ? "" : details.replace("\n", " ").replace("|", "/"));
        String safeValue = (value == null ? "" : value.replace("\n", " ").replace("|", "/"));
        String line = System.currentTimeMillis() + "|" + id + "|" + command + "|" + status + "|" + safe + "|"
                + safeValue;
        String hist = p.getString("commandHistory", "");
        String[] old = hist.length() == 0 ? new String[0] : hist.split("\n");
        StringBuilder next = new StringBuilder(line);
        int kept = 0;
        for (String row : old) {
            if (row.trim().length() == 0)
                continue;
            String[] parts = row.split("\\|", -1);
            if (parts.length > 1 && parts[1].equals(id))
                continue;
            if (kept++ >= 24)
                break;
            next.append("\n").append(row);
        }
        p.edit().putString(
                        "lastCommandStatus", host.parentDashboard.prettyCommandName(command) + ": " + status)
                .putString("commandHistory", next.toString())
                .putString("commandLifecycleHistory", next.toString())
                .apply();
    }

    void cmdWithCallback(String type, String value, Ok ok, Err err) {
        String commandLabel = type == null ? "command" : type;
        String commandId = java.util.UUID.randomUUID().toString();
        String commandValue = value == null ? "" : value;
        boolean quiet = commandLabel.equals("otp_generate") || commandLabel.equals("verify_offline_challenge") || commandLabel.equals("usage") || commandLabel.equals("blocked_apps")
                || commandLabel.equals("list_apps") || commandLabel.equals("hello")
                || commandLabel.equals("chat_status");
        if (!quiet) {
            host.out("Sending: " + commandLabel);
            recordCommandStatus(commandId, commandLabel, "Sending", commandValue, commandValue);
        }
        new CommandClient(host).send(host.childIp, host.key, type, value,
                resp
                -> {
                    if (!quiet) {
                        host.out("Delivered: " + commandLabel);
                        recordCommandStatus(commandId, commandLabel, "Delivered", resp, commandValue);
                    }
                    if ("disable_use".equals(commandLabel))
                        host.dashboardSync.setLocalLockState(true);
                    if ("enable_use".equals(commandLabel)) {
                        host.dashboardSync.setLocalLockState(false);
                        host.dashboardSync.setLocalTimeoutState(false);
                    }
                    if ("lock_timeout".equals(commandLabel))
                        host.dashboardSync.setLocalTimeoutState(true);
                    if ("stop_timeout".equals(commandLabel))
                        host.dashboardSync.setLocalTimeoutState(false);
                    if ("remove_all_limitations".equals(commandLabel)) {
                        host.dashboardSync.setLocalLockState(false);
                        host.dashboardSync.setLocalTimeoutState(false);
                    }
                    ok.call(resp);
                },
                e -> {
                    String low = e == null ? "" : e.toLowerCase(java.util.Locale.US);
                    if (low.contains("handshake") || low.contains("decrypt") || low.contains("auth")
                            || low.contains("bad tag") || low.contains("pairing mismatch")) {
                        String message = e == null ? "Pairing mismatch" : e;
                        host.getSharedPreferences("p", 0)
                                .edit()
                                .putBoolean("pairingMismatch", true)
                                .putString("pairingMismatchReason", message)
                                .putString("pairingMismatchMessage", message)
                                .putLong("pairingMismatchAt", System.currentTimeMillis())
                                .apply();
                        host.addLog("Security", "Warning", "Pairing mismatch detected", message);
                    }
                    if (!quiet) {
                        host.out("Failed: " + commandLabel);
                        recordCommandStatus(commandId, commandLabel, "Failed", e, commandValue);
                    }
                    err.call(e);
                });
    }
}
