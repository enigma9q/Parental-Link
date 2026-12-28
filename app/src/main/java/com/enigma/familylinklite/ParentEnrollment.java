package com.enigma.familylinklite;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.*;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.network.CommandClient;
import com.enigma.familylinklite.security.Credentials;
import com.enigma.familylinklite.security.*;
import com.enigma.familylinklite.storage.DeviceStore;
import java.util.*;
import org.json.JSONObject;

final class ParentEnrollment {
    private final MainActivity host;
    private ChildDevice selected;
    private String request;
    private long expires;
    private boolean scanning;
    ParentEnrollment(MainActivity host) {
        this.host = host;
    }
    private SharedPreferences prefs() {
        return host.getSharedPreferences("p", 0);
    }
    boolean secondary() {
        return "second_parent".equals(prefs().getString("parentRole", ""));
    }
    void showAddParentScaffold() {
        if (secondary()) {
            join();
            return;
        }
        String master = host.parentLock.parentMasterPassword();
        if (master.isEmpty()) {
            host.parentLock.showParentAppLock();
            return;
        }
        EditText pin = pinField("Parent PIN");
        new AlertDialog.Builder(host)
            .setTitle("Manage second parent")
            .setView(pin)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue",
                (d, w) -> {
                    if (master.equals(pin.getText().toString()))
                        showAddParentScaffoldUnlocked();
                    else
                        host.toast("Incorrect parent PIN");
                })
            .show();
    }
    private EditText pinField(String hint) {
        EditText edit = host.activityViews.oneLine(hint);
        edit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        return edit;
    }
    void showAddParentScaffoldUnlocked() {
        if (secondary())
            return;
        List<ChildDevice> devices = DeviceStore.getAllDevices(host);
        if (devices.isEmpty()) {
            host.toast("Pair a child first");
            return;
        }
        String[] names = new String[devices.size()];
        for (int i = 0; i < names.length; i++) {
            ChildDevice c = devices.get(i);
            names[i] =
                c.nickname + " • " + prefs().getString("approvedName." + c.id, "No confirmed second parent");
        }
        new AlertDialog.Builder(host)
            .setTitle("Choose a child")
            .setItems(names, (dialog, index) -> manage(devices.get(index)))
            .show();
    }
    private void manage(ChildDevice child) {
        new AlertDialog.Builder(host)
            .setTitle(child.nickname)
            .setItems(new String[] {"Scan second parent's phone", "Revoke second parent and pending invite",
                          "Change child settings PIN"},
                (d, index) -> {
                    if (index == 0) {
                        selected = child;
                        request = null;
                        expires = System.currentTimeMillis() + 300000;
                        scanNow();
                    } else if (index == 1) {
                        new AlertDialog.Builder(host)
                            .setTitle("Revoke access to " + child.nickname + "?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Revoke",
                                (a, b)
                                    -> send(child, "revoke_parent", "",
                                        r -> {
                                            prefs()
                                                .edit()
                                                .remove("approved." + child.id)
                                                .remove("approvedName." + child.id)
                                                .remove("pending." + child.id)
                                                .remove("pendingName." + child.id)
                                                .apply();
                                            host.toast("Access revoked on " + child.nickname);
                                        }))
                            .show();
                    } else {
                        EditText pin = pinField("New child settings PIN");
                        new AlertDialog.Builder(host)
                            .setTitle("Change PIN on " + child.nickname)
                            .setView(pin)
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Save",
                                (a, b) -> {
                                    String value = pin.getText().toString();
                                    if (!value.matches("[0-9]{4,8}")
                                        || value.equals(Credentials.pin(prefs()))) {
                                        host.toast("Use 4-8 digits different from your parent PIN");
                                        return;
                                    }
                                    send(child, "set_child_pin", value, r -> host.toast("Child PIN updated"));
                                })
                            .show();
                    }
                })
            .show();
    }
    private void send(ChildDevice child, String type, String value, CommandClient.Callback ok) {
        new CommandClient(host).send(child.ip, ParentIdentity.decode(child.parentKeyBase64), type, value, ok,
            err -> host.toast("No confirmation from " + child.nickname + ". Check Wi-Fi and retry."));
    }
    private void scanNow() {
        scanning = true;
        host.childSettings.startQrScanSafely();
    }
    boolean isScanning() {
        return scanning;
    }
    void cancelScan() {
        scanning = false;
        selected = null;
    }
    private void qr(String title, String message, String data, boolean join) {
        host.activityViews.base(title);
        host.currentScreen = "add_parent";
        host.root.addView(host.activityViews.tv(message, 16));
        ImageView image = new ImageView(host);
        image.setAdjustViewBounds(true);
        image.setImageBitmap(host.networkTools.qrBitmap(data, 720));
        host.root.addView(image, new LinearLayout.LayoutParams(-1, -2));
        if (join) {
            Button scan = host.activityViews.btn("Scan approval from primary parent");
            scan.setOnClickListener(v -> scanNow());
            host.root.addView(scan);
        }
        Button done = host.activityViews.btn(join ? "Cancel" : "Done");
        done.setOnClickListener(v -> {
            request = null;
            cancelScan();
            host.showStartOrSaved();
        });
        host.root.addView(done);
    }
    void join() {
        if (!secondary() && (DeviceStore.count(host) > 0 || "child".equals(prefs().getString("role", "")))) {
            host.toast("Already configured");
            return;
        }
        try {
            selected = null;
            request = UUID.randomUUID().toString();
            expires = System.currentTimeMillis() + 300000;
            String pub = ParentIdentity.publicKey();
            qr("Join family",
                "Have the primary parent scan this code. Compare the phone ID on both screens. Valid for five minutes.\n"
                    + ParentIdentity.id(pub).substring(0, 15),
                "PL2:request:" + request + ":" + pub, true);
        } catch (Exception e) {
            host.toast("Device identity unavailable");
        }
    }
    boolean scan(String data) {
        if (!scanning)
            return data.startsWith("PL2:");
        scanning = false;
        try {
            if (System.currentTimeMillis() > expires || data.length() > 3000)
                throw new IllegalArgumentException();
            String[] parts = data.split(":", -1);
            if (parts.length != 4 || !"PL2".equals(parts[0]))
                throw new IllegalArgumentException();
            if (selected != null && "request".equals(parts[1]) && !secondary()) {
                ChildDevice child = selected;
                selected = null;
                String nonce = UUID.fromString(parts[2]).toString(), pub = parts[3],
                       id = ParentIdentity.id(pub);
                EditText name = host.activityViews.oneLine("Second parent's name");
                name.setText(prefs().getString("name." + id, ""));
                new AlertDialog.Builder(host)
                    .setTitle("Approve access to " + child.nickname + "?")
                    .setMessage("Check the phone ID: " + id.substring(0, 15)
                        + "\nThe previous second parent keeps access until activation.")
                    .setView(name)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Approve",
                        (d, w) -> {
                            String label = name.getText().toString().trim();
                            if (label.isEmpty() || label.length() > 32
                                || label.matches("(?s).*[\\p{Cntrl}|].*")) {
                                host.toast("Enter a name of 1–32 characters");
                                return;
                            }
                            EditText verify = pinField("Confirm parent PIN");
                            new AlertDialog.Builder(host)
                                .setTitle("Authorize " + label)
                                .setView(verify)
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Confirm",
                                    (a, b) -> {
                                        if (!Credentials.pin(prefs()).equals(verify.getText().toString())) {
                                            host.toast("Incorrect parent PIN");
                                            return;
                                        }
                                        host.unlockedThisRun = true;
                                        approve(child, nonce, pub, id, label);
                                    })
                                .show();
                        })
                    .show();
            } else if (request != null && "grant".equals(parts[1])) {
                JSONObject grant =
                    new JSONObject(CryptoUtils.decryptAesGcm(ParentIdentity.unwrap(parts[2]), parts[3]));
                if (!request.equals(grant.getString("nonce"))
                    || !ParentIdentity.id(ParentIdentity.publicKey()).equals(grant.getString("parent")))
                    throw new SecurityException();
                confirm(grant);
            } else
                throw new IllegalArgumentException();
        } catch (Exception e) {
            host.toast("Invalid or expired code. Start again.");
        }
        return true;
    }
    private void approve(ChildDevice child, String nonce, String pub, String id, String name) {
        try {
            if (System.currentTimeMillis() > expires)
                throw new SecurityException();
            JSONObject grant = new JSONObject()
                                   .put("name", name)
                                   .put("parent", id)
                                   .put("key", ParentIdentity.encode(ParentIdentity.randomKey()));
            String admin = grant.toString();
            grant.put("nonce", nonce).put("id", child.id).put("child", child.nickname).put("ip", child.ip);
            byte[] transport = ParentIdentity.randomKey();
            String qrData = "PL2:grant:" + ParentIdentity.wrap(pub, transport) + ":"
                + CryptoUtils.encryptAesGcm(transport, grant.toString());
            send(child, "invite_parent", admin, r -> {
                prefs()
                    .edit()
                    .putString("pending." + child.id, id)
                    .putString("pendingName." + child.id, name)
                    .putString("name." + id, name)
                    .apply();
                qr("Approve " + name,
                    "Scan with the second phone to activate access to " + child.nickname
                        + ". Expires in five minutes.",
                    qrData, false);
            });
        } catch (Exception e) {
            host.toast("Cannot prepare invitation. Start again.");
        }
    }
    private void confirm(JSONObject grant) throws Exception {
        ChildDevice child = new ChildDevice();
        child.id = grant.getString("id");
        child.nickname = grant.getString("child");
        child.ip = grant.getString("ip");
        child.parentKeyBase64 = grant.getString("key");
        child.isWaitingHandshake = false;
        String id = grant.getString("parent"), name = grant.getString("name");
        if (child.id.isEmpty() || !android.util.Patterns.IP_ADDRESS.matcher(child.ip).matches()
            || ParentIdentity.decode(child.parentKeyBase64).length != 32)
            throw new SecurityException();
        if (DeviceStore.getDeviceById(host, child.id) == null && !DeviceStore.canAddDevice(host)) {
            host.toast("Device limit reached");
            return;
        }
        EditText input = pinField("Create a local parent PIN (4-8 digits)");
        boolean first = !secondary();
        AlertDialog.Builder dialog = new AlertDialog.Builder(host)
                                         .setTitle("Join as " + name + "?")
                                         .setMessage("Access to " + child.nickname + " on this phone.");
        if (!first)
            input.setHint("Confirm local parent PIN");
        dialog.setView(input);
        dialog.setNegativeButton("Cancel", null)
            .setPositiveButton("Join",
                (d, w) -> {
                    String pin = input.getText().toString();
                    if (!first && !Credentials.pin(prefs()).equals(pin)) {
                        host.toast("Incorrect parent PIN");
                        return;
                    }
                    if (first && !pin.matches("[0-9]{4,8}")) {
                        host.toast("Use 4-8 digits. Scan approval again.");
                        return;
                    }
                    if (request == null || !request.equals(grant.optString("nonce"))
                        || System.currentTimeMillis() > expires) {
                        host.toast("Invitation expired");
                        return;
                    }
                    new CommandClient(host).activate(child.ip, ParentIdentity.decode(child.parentKeyBase64),
                        id,
                        r
                        -> {
                            request = null;
                            if (first)
                                Credentials.savePin(prefs(), pin);
                            prefs()
                                .edit()
                                .putString("localDeviceId", id)
                                .putString("parentRole", "second_parent")
                                .putString("role", "parent")
                                .putString("parentName", name)
                                .putBoolean("parentLockConfigured", true)
                                .putBoolean("requireUnlockOnStart", true)
                                .putBoolean("setupCompleted", true)
                                .putString("approved." + child.id, id)
                                .apply();
                            DeviceStore.saveOrUpdateDevice(host, child);
                            DeviceStore.setActiveDeviceId(host, child.id);
                            host.unlockedThisRun = true;
                            host.showStartOrSaved();
                        },
                        err -> host.toast("Activation not confirmed. Check Wi-Fi and scan approval again."));
                })
            .show();
    }
}
