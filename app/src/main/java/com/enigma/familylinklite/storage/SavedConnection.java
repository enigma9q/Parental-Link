package com.enigma.familylinklite.storage;
import android.content.Context;
import android.content.SharedPreferences;
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.security.Credentials;
import com.enigma.familylinklite.security.*;
import java.util.Base64;

public final class SavedConnection {
    private final Context context;
    private final SharedPreferences prefs;

    public SavedConnection(Context context) {
        this.context = context;
        this.prefs = context.getSharedPreferences(AppConfig.PREFS, 0);
    }

    public String role() {
        return prefs.getString("role", "");
    }
    public String childIp() {
        return prefs.getString("childIp", "");
    }
    public String parentKeyBase64() {
        return Credentials.read(prefs, "parentKey");
    }
    public String parentName() {
        return prefs.getString("parentName", AppConfig.DEFAULT_PARENT_NAME);
    }
    public String localDeviceId() {
        return prefs.getString("localDeviceId", "");
    }

    public boolean hasParentConnection() {
        if (!"parent".equals(role()))
            return false;
        if (DeviceStore.count(context) > 0)
            return true;
        return childIp().length() > 0 && parentKeyBase64().length() > 0
            && !prefs.getBoolean("childDeviceRemoved", false);
    }

    public byte[] parentKeyBytesOrNull() {
        try {
            String saved = parentKeyBase64();
            return saved.length() == 0 ? null : Base64.getDecoder().decode(saved);
        } catch (Exception ignored) {
            return null;
        }
    }

    public void setRole(String role) {
        prefs.edit().putString("role", role).apply();
    }

    public void saveParentConnection(String ip, String parentKeyBase64) {
        prefs.edit()
            .putString("role", "parent")
            .putString("childIp", ip)
            .putString("parentKey", Credentials.seal("parentKey", parentKeyBase64))
            .putBoolean("childDeviceRemoved", false)
            .apply();
        ChildDevice d = DeviceStore.getActiveDevice(context);
        if (d == null) {
            d = new ChildDevice();
            d.nickname = prefs.getString("childNickname", "Child tablet");
            d.icon = prefs.getString("childIcon", "\uD83D\uDCFA");
        }
        d.ip = ip;
        d.parentKeyBase64 = parentKeyBase64;
        DeviceStore.saveOrUpdateDevice(context, d);
    }

    public void saveChildIp(String ip) {
        prefs.edit().putString("childIp", ip).apply();
        ChildDevice d = DeviceStore.getActiveDevice(context);
        if (d != null) {
            d.ip = ip;
            DeviceStore.saveOrUpdateDevice(context, d);
        }
    }

    public void forgetChild() {
        ChildDevice active = DeviceStore.getActiveDevice(context);
        if (active != null) {
            DeviceStore.removeDevice(context, active.id);
        }
        prefs.edit()
            .remove("childIp")
            .remove("parentKey")
            .remove("childNickname")
            .remove("childIcon")
            .remove("remoteVersion")
            .remove("remoteProtocol")
            .remove("remotePermissions")
            .remove("lastStatusMs")
            .remove("pairingMismatch")
            .remove("pairingMismatchMessage")
            .remove("childUnlockRequestPending")
            .remove("lastParentChat")
            .remove("lastQuickChildStatus")
            .putBoolean("childDeviceRemoved", true)
            .apply();
    }

    public String registeredSecondParentFingerprint() {
        return prefs.getString("registeredSecondParentFingerprint", "");
    }

    public String registeredSecondParentName() {
        return prefs.getString("registeredSecondParentName", "2nd Parent");
    }

    public boolean hasRegisteredSecondParent() {
        return registeredSecondParentFingerprint().length() > 0;
    }

    public void saveRegisteredSecondParent(String fingerprint, String name) {
        prefs.edit()
            .putString("registeredSecondParentFingerprint", fingerprint != null ? fingerprint : "")
            .putString("registeredSecondParentName", name != null && name.length() > 0 ? name : "2nd Parent")
            .putLong("secondParentRegisteredAt", System.currentTimeMillis())
            .apply();
    }

    public void clearRegisteredSecondParent() {
        prefs.edit()
            .remove("registeredSecondParentFingerprint")
            .remove("registeredSecondParentName")
            .remove("secondParentRegisteredAt")
            .apply();
    }
}
