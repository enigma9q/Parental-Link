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
import com.enigma.familylinklite.ui.UiFactory;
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

final class PairingRecovery {
    private final MainActivity host;

    PairingRecovery(MainActivity host) {
        this.host = host;
    }

    void showPairingRecoveryScreen() {
        host.activityViews.base("Device unlinked / reset");
        host.currentScreen = "pairing_recovery";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String msg = p.getString("pairingMismatchMessage",
                p.getString("pairingMismatchReason",
                        "The child tablet was reset, unlinked, or its pairing settings were cleared."));
        host.root.addView(host.activityViews.tv("Child tablet is no longer linked", 20));
        host.root.addView(UiFactory.mutedText(host, msg, 14));
        host.root.addView(UiFactory.mutedText(host,
                "To resume supervision, pair with the child tablet again, or remove the device from this parent app.",
                13));
        Button repair = UiFactory.primaryButton(host, "Pair Device Again");
        Button reset = host.activityViews.btn("Remove Device from Parent App");
        Button back = host.activityViews.btn("Back to Dashboard");
        host.root.addView(repair);
        host.root.addView(reset);
        host.root.addView(back);
        repair.setOnClickListener(v -> host.childPairing.showParentConnection(""));
        reset.setOnClickListener(v -> confirmResetLocalPairing());
        back.setOnClickListener(v -> host.parentDashboard.showJavaDashboardPrototype());
        host.root.addView(host.log);
    }

    // BACKLOG: Re-visit remote multi-parent removal authorization, supervisor handshake, and offline challenge recovery.

    void confirmResetLocalPairing() {
        AlertDialog dlg =
                new AlertDialog.Builder(host)
                        .setTitle("Reset local pairing?")
                        .setMessage(
                                "Are you sure you want to remove the saved child pairing on this parent device?\n\nThis will return to the pairing screen.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Reset in 3", null)
                        .create();
        dlg.setOnShowListener(di -> {
            Button b = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            b.setEnabled(false);
            final int[] remaining = {3};
            Runnable tick = new Runnable() {
                public void run() {
                    if (!dlg.isShowing())
                        return;
                    if (remaining[0] > 0) {
                        b.setText("Reset in " + remaining[0]);
                        remaining[0]--;
                        host.handler.postDelayed(this, 1000);
                    } else {
                        b.setText("Reset");
                        b.setEnabled(true);
                    }
                }
            };
            tick.run();
            b.setOnClickListener(v -> {
                dlg.dismiss();
                resetLocalChildPairingOnly();
            });
        });
        dlg.show();
    }

    void resetLocalChildPairingOnly() {
        host.getSharedPreferences("p", 0)
                .edit()
                .remove("childIp")
                .remove("parentKey")
                .remove("childNickname")
                .remove("childIcon")
                .remove("remoteVersion")
                .remove("remoteProtocol")
                .remove("remotePermissions")
                .remove("remoteCapabilities")
                .remove("remoteDnd")
                .remove("lastCurrentApp")
                .remove("lastCurrentPackage")
                .remove("lastStatusMs")
                .remove("todayMinutes")
                .remove("remoteBattery")
                .remove("remoteCharging")
                .remove("remoteWifiBars")
                .remove("devicesNotificationSummary")
                .remove("pairingMismatch")
                .remove("pairingMismatchMessage")
                .remove("pairingMismatchReason")
                .remove("pairingMismatchAt")
                .remove("childUnlockRequestPending")
                .remove("childUnlockRequestReason")
                .remove("childUnlockRequestAt")
                .remove("childUnlockSnoozeUntil")
                .putBoolean("childDeviceRemoved", true)
                .apply();
        host.childIp = "";
        host.key = null;
        host.addLog(
                "Security", "Warning", "Local child pairing reset", "Reset was confirmed on parent device");
        host.toast("Local pairing reset");
        host.showStartOrSaved();
    }

    void showRepairPairingScreen() {
        showRepairPairingScreen("", host.getSharedPreferences("p", 0).getString("childIp", host.childIp));
    }

    void showRepairPairingScreen(String prefillCode, String prefillIp) {
        host.activityViews.base("Repair pairing");
        host.currentScreen = "repair_pairing";
        host.root.addView(host.activityViews.tv(
                "Use this if the child app was reset, the IP belongs to another device, or the saved pairing is stale.",
                15));
        EditText ip = host.activityViews.oneLine("Child IP address");
        ip.setText(prefillIp == null ? "" : prefillIp);
        EditText code = host.activityViews.oneLine("New pairing code");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (prefillCode != null && prefillCode.length() > 0)
            code.setText(prefillCode.replaceAll("\\D", ""));
        host.root.addView(ip);
        host.root.addView(code);
        Button scan = host.activityViews.btn("Scan QR");
        Button repair = host.activityViews.btn("Repair pairing");
        Button back = host.activityViews.btn("Back");
        host.root.addView(scan);
        host.root.addView(repair);
        host.root.addView(back);
        scan.setOnClickListener(v -> host.childSettings.startQrScanSafely());
        repair.setOnClickListener(v -> {
            String newIp = ip.getText().toString().trim();
            String newCode = code.getText().toString().trim();
            if (newIp.length() == 0 || newCode.length() == 0) {
                host.toast("Enter child IP and code");
                return;
            }
            host.deviceSettings.clearChildStatusOnly();
            host.childPairing.pairWithChild(newIp, newCode);
        });
        back.setOnClickListener(v -> showPairingRecoveryScreen());
        host.root.addView(host.log);
    }
}
