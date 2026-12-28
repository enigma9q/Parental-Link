package com.enigma.familylinklite.storage;
import android.content.Context;
import android.content.SharedPreferences;
import com.enigma.familylinklite.core.AppConfig;
import com.enigma.familylinklite.devices.ChildDevice;
import com.enigma.familylinklite.security.Credentials;
import com.enigma.familylinklite.security.*;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class DeviceStore {
    public static final int MAX_DEVICES = 10;
    private static final String PREF_DEVICES_JSON = "saved_devices_json_v1";
    private static final String PREF_ACTIVE_DEVICE_ID = "active_child_device_id";

    private DeviceStore() {}

    public static synchronized List<ChildDevice> getAllDevices(Context context) {
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        String raw = Credentials.read(p, PREF_DEVICES_JSON);
        List<ChildDevice> list = new ArrayList<>();
        if (raw.length() > 0) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    ChildDevice d = ChildDevice.fromJson(arr.getJSONObject(i));
                    if (d != null && d.id != null && d.id.length() > 0) {
                        list.add(d);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // Migrate single legacy device if list is empty but parent connection exists
        if (list.isEmpty() && "parent".equals(p.getString("role", ""))) {
            String legacyIp = p.getString("childIp", "").trim();
            String legacyKey = Credentials.read(p, "parentKey").trim();
            if (legacyIp.length() > 0 && legacyKey.length() > 0
                && !p.getBoolean("childDeviceRemoved", false)) {
                ChildDevice legacy = new ChildDevice();
                legacy.id = p.getString("childInternalId", "child-legacy-1");
                legacy.nickname = p.getString("childNickname", "Child tablet");
                legacy.icon = p.getString("childIcon", "\uD83D\uDCFA");
                legacy.ip = legacyIp;
                legacy.parentKeyBase64 = legacyKey;
                legacy.lastStatusMs = p.getLong("lastStatusMs", 0);
                legacy.battery = p.getInt("remoteBattery", -1);
                legacy.isCharging = p.getBoolean("remoteCharging", false);
                legacy.wifiBars = p.getInt("remoteWifiBars", -1);
                legacy.currentApp = p.getString("lastCurrentApp", "");
                legacy.todayMinutes = p.getLong("todayMinutes", 0);
                legacy.lastUnlockRequestReason = p.getString("childUnlockRequestReason", "");
                if (p.getBoolean("childUnlockRequestPending", false)) {
                    legacy.lastUnlockRequestAt =
                        p.getLong("childUnlockRequestAt", System.currentTimeMillis());
                }
                legacy.lastChatMessage = p.getString("lastQuickChildStatus", "");
                legacy.pairingMismatch = p.getBoolean("pairingMismatch", false);
                legacy.remoteVersion = p.getString("remoteVersion", "");
                list.add(legacy);
                saveDeviceListInternal(p, list);
                p.edit().putString(PREF_ACTIVE_DEVICE_ID, legacy.id).apply();
            }
        }
        return list;
    }

    public static synchronized int count(Context context) {
        return getAllDevices(context).size();
    }

    public static synchronized boolean canAddDevice(Context context) {
        return count(context) < MAX_DEVICES;
    }

    public static synchronized ChildDevice getActiveDevice(Context context) {
        List<ChildDevice> devices = getAllDevices(context);
        if (devices.isEmpty())
            return null;
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        String activeId = p.getString(PREF_ACTIVE_DEVICE_ID, "");
        for (ChildDevice d : devices) {
            if (d.id != null && d.id.equals(activeId)) {
                return d;
            }
        }
        // Fallback to first device
        ChildDevice first = devices.get(0);
        p.edit().putString(PREF_ACTIVE_DEVICE_ID, first.id).apply();
        return first;
    }

    public static synchronized ChildDevice getDeviceById(Context context, String id) {
        if (id == null || id.length() == 0)
            return null;
        for (ChildDevice d : getAllDevices(context)) {
            if (id.equals(d.id))
                return d;
        }
        return null;
    }

    public static synchronized void setActiveDeviceId(Context context, String id) {
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        p.edit().putString(PREF_ACTIVE_DEVICE_ID, id).apply();
        syncActiveDeviceToLegacyPrefs(context);
    }

    public static synchronized boolean saveOrUpdateDevice(Context context, ChildDevice device) {
        if (device == null || device.id == null || device.id.length() == 0)
            return false;
        List<ChildDevice> list = getAllDevices(context);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (device.id.equals(list.get(i).id)) {
                list.set(i, device);
                found = true;
                break;
            }
        }
        if (!found) {
            if (list.size() >= MAX_DEVICES)
                return false;
            list.add(device);
        }
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        saveDeviceListInternal(p, list);
        if (!found || device.id.equals(p.getString(PREF_ACTIVE_DEVICE_ID, ""))) {
            p.edit().putString(PREF_ACTIVE_DEVICE_ID, device.id).apply();
            syncActiveDeviceToLegacyPrefs(context);
        }
        return true;
    }

    public static synchronized void updateDeviceStatus(Context context, String deviceId, String currentApp,
        long todayMinutes, int battery, boolean charging, int wifiBars, boolean locked, String unlockReason,
        long unlockAt, String chatPreview) {
        List<ChildDevice> list = getAllDevices(context);
        boolean changed = false;
        for (ChildDevice d : list) {
            if (d.id.equals(deviceId)) {
                if (currentApp != null && currentApp.length() > 0)
                    d.currentApp = currentApp;
                if (todayMinutes >= 0)
                    d.todayMinutes = todayMinutes;
                if (battery >= 0)
                    d.battery = battery;
                d.isCharging = charging;
                if (wifiBars >= 0)
                    d.wifiBars = wifiBars;
                d.isLocked = locked;
                if (unlockReason != null) {
                    d.lastUnlockRequestReason = unlockReason;
                    d.lastUnlockRequestAt = unlockAt;
                }
                if (chatPreview != null && chatPreview.length() > 0) {
                    d.lastChatMessage = chatPreview;
                    d.lastChatTime = System.currentTimeMillis();
                }
                d.lastStatusMs = System.currentTimeMillis();
                changed = true;
                break;
            }
        }
        if (changed) {
            SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
            saveDeviceListInternal(p, list);
            if (deviceId.equals(p.getString(PREF_ACTIVE_DEVICE_ID, ""))) {
                syncActiveDeviceToLegacyPrefs(context);
            }
        }
    }

    public static synchronized void removeDevice(Context context, String id) {
        List<ChildDevice> list = getAllDevices(context);
        ChildDevice removed = null;
        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).id)) {
                removed = list.remove(i);
                break;
            }
        }
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        saveDeviceListInternal(p, list);
        if (list.isEmpty()) {
            p.edit()
                .remove(PREF_ACTIVE_DEVICE_ID)
                .remove("childIp")
                .remove("parentKey")
                .remove("childNickname")
                .remove("childIcon")
                .putBoolean("childDeviceRemoved", true)
                .apply();
        } else {
            String activeId = p.getString(PREF_ACTIVE_DEVICE_ID, "");
            if (id.equals(activeId)) {
                p.edit().putString(PREF_ACTIVE_DEVICE_ID, list.get(0).id).apply();
            }
            syncActiveDeviceToLegacyPrefs(context);
        }
    }

    public static synchronized void syncActiveDeviceToLegacyPrefs(Context context) {
        ChildDevice active = getActiveDevice(context);
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        SharedPreferences.Editor ed = p.edit();
        if (active != null) {
            ed.putString("childIp", active.ip != null ? active.ip : "")
                .putString("parentKey", Credentials.seal("parentKey", active.parentKeyBase64))
                .putString("childNickname", active.nickname != null ? active.nickname : "Child tablet")
                .putString("childIcon", active.icon != null ? active.icon : "\uD83D\uDCFA")
                .putString("childInternalId", active.id != null ? active.id : "")
                .putLong("lastStatusMs", active.lastStatusMs)
                .putInt("remoteBattery", active.battery)
                .putBoolean("remoteCharging", active.isCharging)
                .putInt("remoteWifiBars", active.wifiBars)
                .putString("lastCurrentApp", active.currentApp != null ? active.currentApp : "")
                .putLong("todayMinutes", active.todayMinutes)
                .putBoolean("childUnlockRequestPending",
                    active.lastUnlockRequestAt > 0 && active.lastUnlockRequestReason.length() > 0)
                .putString("childUnlockRequestReason",
                    active.lastUnlockRequestReason != null ? active.lastUnlockRequestReason : "")
                .putLong("childUnlockRequestAt", active.lastUnlockRequestAt)
                .putString(
                    "lastQuickChildStatus", active.lastChatMessage != null ? active.lastChatMessage : "")
                .putBoolean("childDeviceRemoved", false)
                .putBoolean("pairingMismatch", active.pairingMismatch);
        }
        ed.apply();
    }

    public static synchronized void importDevicesFromInvite(Context context, List<ChildDevice> imported) {
        if (imported == null || imported.isEmpty())
            return;
        List<ChildDevice> current = getAllDevices(context);
        for (ChildDevice imp : imported) {
            if (imp == null || imp.id == null || imp.id.length() == 0)
                continue;
            boolean found = false;
            for (ChildDevice cur : current) {
                if (imp.id.equals(cur.id)) {
                    found = true;
                    if (imp.ip != null && imp.ip.length() > 0)
                        cur.ip = imp.ip;
                    if (imp.nickname != null && imp.nickname.length() > 0)
                        cur.nickname = imp.nickname;
                    if (imp.icon != null && imp.icon.length() > 0)
                        cur.icon = imp.icon;
                    if (imp.inviteToken != null && imp.inviteToken.length() > 0)
                        cur.inviteToken = imp.inviteToken;
                    break;
                }
            }
            if (!found) {
                if (current.size() < MAX_DEVICES) {
                    imp.isWaitingHandshake = true;
                    current.add(imp);
                }
            }
        }
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        saveDeviceListInternal(p, current);
        if (!current.isEmpty() && p.getString(PREF_ACTIVE_DEVICE_ID, "").length() == 0) {
            p.edit().putString(PREF_ACTIVE_DEVICE_ID, current.get(0).id).apply();
            syncActiveDeviceToLegacyPrefs(context);
        }
    }

    public static synchronized int getWaitingDevicesCount(Context context) {
        int count = 0;
        for (ChildDevice d : getAllDevices(context)) {
            if (d.isWaitingFirstConnect())
                count++;
        }
        return count;
    }

    public static synchronized boolean trusted(SharedPreferences p, String child, String reported) {
        if (reported.isEmpty())
            return false;
        if (reported.equals(p.getString("pending." + child, ""))) {
            String name = p.getString("pendingName." + child, "Parent");
            p.edit()
                .putString("approved." + child, reported)
                .putString("approvedName." + child, name)
                .remove("pending." + child)
                .remove("pendingName." + child)
                .apply();
            return true;
        }
        return reported.equals(p.getString("approved." + child, ""));
    }

    public static synchronized void updateFromUsageResponse(Context context, String deviceId, String resp) {
        if (resp == null || resp.trim().length() == 0 || deviceId == null)
            return;
        List<ChildDevice> list = getAllDevices(context);
        for (ChildDevice d : list) {
            if (d.id.equals(deviceId)) {
                for (String line : resp.split("\\n")) {
                    String clean = line.trim();
                    if (clean.startsWith("Total active:") || clean.startsWith("Today minutes:")) {
                        try {
                            String num = clean.replaceAll("[^0-9]", "");
                            if (num.length() > 0)
                                d.todayMinutes = Long.parseLong(num);
                        } catch (Exception ignored) {
                        }
                    } else if (clean.startsWith("CURRENT_APP:")) {
                        d.currentApp = clean.substring(12).trim();
                    } else if (clean.startsWith("BATTERY:")) {
                        try {
                            d.battery = Integer.parseInt(clean.substring(8).trim());
                        } catch (Exception ignored) {
                        }
                    } else if (clean.startsWith("CHARGING:")) {
                        d.isCharging = Boolean.parseBoolean(clean.substring(9).trim());
                    } else if (clean.startsWith("WIFI_BARS:")) {
                        try {
                            d.wifiBars = Integer.parseInt(clean.substring(10).trim());
                        } catch (Exception ignored) {
                        }
                    } else if (clean.startsWith("LOCK_ACTIVE:")) {
                        d.isLocked = Boolean.parseBoolean(clean.substring(12).trim());
                    } else if (clean.startsWith("ASK_PARENT_REQUESTED:")) {
                        boolean pending = Boolean.parseBoolean(clean.substring(21).trim());
                        if (!pending) {
                            d.lastUnlockRequestReason = "";
                            d.lastUnlockRequestAt = 0;
                        }
                    } else if (clean.startsWith("ASK_PARENT_REASON:")) {
                        d.lastUnlockRequestReason = clean.substring(18).trim();
                    } else if (clean.startsWith("ASK_PARENT_AT:")) {
                        try {
                            d.lastUnlockRequestAt = Long.parseLong(clean.substring(14).trim());
                        } catch (Exception ignored) {
                        }
                    } else if (clean.startsWith("SECOND_PARENT_FINGERPRINT:")) {
                        d.secondParentFingerprint = clean.substring(26).trim();
                        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
                        if (d.secondParentFingerprint.length() > 0) {
                            if (!trusted(p, d.id, d.secondParentFingerprint)) {
                                d.hasRogueParentDetected = true;
                                d.rogueParentFingerprint = d.secondParentFingerprint;
                            }
                        }
                    } else if (clean.startsWith("SECOND_PARENT_NAME:")) {
                        d.secondParentName = clean.substring(19).trim();
                    } else if (clean.startsWith("SECOND_PARENT_SEEN:")) {
                        try {
                            d.secondParentLastSeen = Long.parseLong(clean.substring(19).trim());
                        } catch (Exception ignored) {
                        }
                    }
                }
                d.lastStatusMs = System.currentTimeMillis();
                d.pairingMismatch = false;
                break;
            }
        }
        SharedPreferences p = context.getSharedPreferences(AppConfig.PREFS, 0);
        saveDeviceListInternal(p, list);
        if (deviceId.equals(p.getString(PREF_ACTIVE_DEVICE_ID, ""))) {
            syncActiveDeviceToLegacyPrefs(context);
        }
    }

    private static void saveDeviceListInternal(SharedPreferences p, List<ChildDevice> list) {
        JSONArray arr = new JSONArray();
        for (ChildDevice d : list) {
            if (d != null)
                arr.put(d.toJson());
        }
        p.edit().putString(PREF_DEVICES_JSON, Credentials.seal(PREF_DEVICES_JSON, arr.toString())).apply();
    }
}
