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
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.storage.DeviceStore;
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

final class ParentEnrollment {
    private final MainActivity host;

    ParentEnrollment(MainActivity host) {
        this.host = host;
    }

    void showAddParentScaffold() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String masterPw = host.parentLock.parentMasterPassword();
        if (masterPw.length() == 0) {
            showAddParentScaffoldUnlocked();
            return;
        }
        EditText input = host.activityViews.oneLine("Master password");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(8)});
        new AlertDialog.Builder(host)
                .setTitle("Enter Master Password")
                .setMessage(
                        "For security, generating a 2nd parent invite strictly requires validating your master password.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Verify",
                        (d, w) -> {
                            String entered = input.getText().toString().trim();
                            if (entered.equals(masterPw)) {
                                showAddParentScaffoldUnlocked();
                            } else {
                                host.toast("Incorrect master password");
                            }
                        })
                .show();
    }

    void showAddParentScaffoldUnlocked() {
        host.activityViews.base("Add parent");
        host.currentScreen = "add_parent";
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String invite = addParentInvitePayload();
        List<ChildDevice> devices = DeviceStore.getAllDevices(host);
        host.root.addView(host.activityViews.tv("Add 2nd Parent", 20));
        host.root.addView(UiFactory.mutedText(host,
                "Scan this QR on the 2nd parent phone. All " + devices.size()
                        + " child devices will be imported. When child tablets connect to this phone, they will automatically pair with the 2nd parent over Wi-Fi.",
                14));
        ImageView qr = new ImageView(host);
        qr.setAdjustViewBounds(true);
        qr.setImageBitmap(host.networkTools.qrBitmap(invite, 260));
        LinearLayout.LayoutParams qlp =
                new LinearLayout.LayoutParams(UiFactory.dp(host, 260), UiFactory.dp(host, 260));
        qlp.gravity = Gravity.CENTER_HORIZONTAL;
        host.root.addView(qr, qlp);
        host.root.addView(host.activityViews.tv("Parent: " + p.getString("parentName", "Parent Control")
                        + "\nChildren included: " + devices.size()
                        + "\nInvite token: " + p.getString("secondParentPendingToken", ""),
                13));
        Button mark = host.activityViews.btn("Keep invite active in background");
        Button back = host.activityViews.btn("Back to Devices");
        host.root.addView(mark);
        host.root.addView(back);
        mark.setOnClickListener(v -> {
            p.edit().putBoolean("secondParentSetupPending", true)
                    .putLong("secondParentSetupAt", System.currentTimeMillis())
                    .apply();
            host.addLog("Security", "Info", "Second-parent invite active",
                    "Automatic handshakes will proceed as children connect");
            host.toast("2nd parent invite active");
            host.deviceHub.showHomeScreen();
        });
        back.setOnClickListener(v -> host.deviceHub.showDevicesScreen());
    }

    String addParentInvitePayload() {
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String p1Id = p.getString("localDeviceId", "");
        String p1Name = p.getString("parentName", "Parent Control");
        String p1Ip = host.networkTools.getIp();
        String token = UUID.randomUUID().toString().substring(0, 8);
        String p2Fp = "p2-" + UUID.randomUUID().toString().substring(0, 12);
        String masterPass = p.getString("parentPassword", p.getString("masterPassword", ""));
        p.edit().putString("secondParentPendingToken", token)
                .putString("secondParentPendingId", "")
                .putString("registeredSecondParentFingerprint", p2Fp)
                .putString("registeredSecondParentName", "2nd Parent")
                .putBoolean("secondParentSetupPending", true)
                .putLong("secondParentSetupAt", System.currentTimeMillis())
                .apply();
        List<ChildDevice> devices = DeviceStore.getAllDevices(host);
        JSONArray arr = new JSONArray();
        for (ChildDevice d : devices) {
            if (d != null) {
                JSONObject j = new JSONObject();
                try {
                    j.put("id", d.id);
                    j.put("name", d.nickname);
                    j.put("icon", d.icon);
                    j.put("ip", d.ip);
                    j.put("token", token);
                    if (d.parentKeyBase64 != null && d.parentKeyBase64.length() > 0) {
                        j.put("key", d.parentKeyBase64);
                    }
                } catch (Exception ignored) {
                }
                arr.put(j);
            }
        }
        return "family-link://add-parent?p1Id=" + Uri.encode(p1Id) + "&p1Name=" + Uri.encode(p1Name)
                + "&p1Ip=" + Uri.encode(p1Ip) + "&p2Fp=" + Uri.encode(p2Fp)
                + "&masterPass=" + Uri.encode(masterPass) + "&token=" + Uri.encode(token)
                + "&devices=" + Uri.encode(arr.toString()) + "&created=" + System.currentTimeMillis();
    }

    void handleAddParentInvite(Uri u) {
        String fromName = u.getQueryParameter("p1Name");
        if (fromName == null)
            fromName = u.getQueryParameter("fromName");
        String fromId = u.getQueryParameter("p1Id");
        if (fromId == null)
            fromId = u.getQueryParameter("fromId");
        String token = u.getQueryParameter("token");
        String p2Fp = u.getQueryParameter("p2Fp");
        String masterPass = u.getQueryParameter("masterPass");
        String rawDevices = u.getQueryParameter("devices");
        SharedPreferences p = host.getSharedPreferences("p", 0);
        String assignedFp = (p2Fp != null && p2Fp.length() > 0)
                ? p2Fp
                : ("p2-" + UUID.randomUUID().toString().substring(0, 12));
        SharedPreferences.Editor pe =
                p.edit().putString("invitingParentName", fromName == null ? "Parent 1" : fromName)
                        .putString("invitingParentId", fromId == null ? "" : fromId)
                        .putString("importedInviteToken", token == null ? "" : token)
                        .putString("localDeviceId", assignedFp)
                        .putString("parentRole", "second_parent")
                        .putString("role", "parent")
                        .putBoolean("secondParentInviteImported", true);
        if (masterPass != null && masterPass.length() > 0) {
            pe.putString("parentPassword", masterPass)
                    .putString("masterPassword", masterPass)
                    .putBoolean("masterPasswordSet", true);
        }
        pe.apply();
        List<ChildDevice> imported = new ArrayList<>();
        if (rawDevices != null && rawDevices.length() > 0) {
            try {
                JSONArray arr = new JSONArray(rawDevices);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject j = arr.getJSONObject(i);
                    ChildDevice d = new ChildDevice();
                    d.id = j.optString("id", "child-" + UUID.randomUUID().toString());
                    d.nickname = j.optString("name", "Child tablet");
                    d.icon = j.optString("icon", "\uD83D\uDCFA");
                    d.ip = j.optString("ip", "");
                    d.inviteToken = j.optString("token", token != null ? token : "");
                    String k = j.optString("key", "");
                    if (k.length() > 0) {
                        d.parentKeyBase64 = k;
                        d.isWaitingHandshake = false;
                    } else {
                        d.isWaitingHandshake = true;
                    }
                    imported.add(d);
                }
            } catch (Exception ignored) {
            }
        }
        DeviceStore.importDevicesFromInvite(host, imported);
        host.toast("Imported " + imported.size() + " devices from "
                + (fromName != null ? fromName : "Parent 1"));
        host.deviceHub.showHomeScreen();
    }

    void showSecondParentImportScreen() {
        host.deviceHub.showHomeScreen();
    }
}
