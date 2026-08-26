package com.enigma.familylinklite.devices;

import org.json.JSONObject;

public class ChildDevice {
    public String id;
    public String nickname;
    public String icon;
    public String ip;
    public String parentKeyBase64;
    public long lastStatusMs;
    public int battery;
    public boolean isCharging;
    public int wifiBars;
    public String currentApp;
    public long todayMinutes;
    public boolean isLocked;
    public boolean isTimeout;
    public String lastUnlockRequestReason;
    public long lastUnlockRequestAt;
    public String lastChatMessage;
    public String lastChatSender;
    public long lastChatTime;
    public boolean pairingMismatch;
    public String remoteVersion;
    public boolean isWaitingHandshake;
    public String inviteToken;
    public String secondParentFingerprint;
    public String secondParentName;
    public long secondParentLastSeen;
    public boolean hasRogueParentDetected;
    public String rogueParentFingerprint;

    public boolean isWaitingFirstConnect() {
        return isWaitingHandshake || parentKeyBase64 == null || parentKeyBase64.trim().length() == 0;
    }

    public ChildDevice() {
        this.id = "child-" + java.util.UUID.randomUUID().toString();
        this.nickname = "Child tablet";
        this.icon = "\uD83D\uDCFA";
        this.ip = "";
        this.parentKeyBase64 = "";
        this.battery = -1;
        this.wifiBars = -1;
        this.currentApp = "";
        this.secondParentFingerprint = "";
        this.secondParentName = "";
        this.secondParentLastSeen = 0;
        this.hasRogueParentDetected = false;
        this.rogueParentFingerprint = "";
    }

    public JSONObject toJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("id", id != null ? id : "");
            j.put("nickname", nickname != null ? nickname : "Child tablet");
            j.put("icon", icon != null ? icon : "\uD83D\uDCFA");
            j.put("ip", ip != null ? ip : "");
            j.put("parentKeyBase64", parentKeyBase64 != null ? parentKeyBase64 : "");
            j.put("lastStatusMs", lastStatusMs);
            j.put("battery", battery);
            j.put("isCharging", isCharging);
            j.put("wifiBars", wifiBars);
            j.put("currentApp", currentApp != null ? currentApp : "");
            j.put("todayMinutes", todayMinutes);
            j.put("isLocked", isLocked);
            j.put("isTimeout", isTimeout);
            j.put("lastUnlockRequestReason", lastUnlockRequestReason != null ? lastUnlockRequestReason : "");
            j.put("lastUnlockRequestAt", lastUnlockRequestAt);
            j.put("lastChatMessage", lastChatMessage != null ? lastChatMessage : "");
            j.put("lastChatSender", lastChatSender != null ? lastChatSender : "");
            j.put("lastChatTime", lastChatTime);
            j.put("pairingMismatch", pairingMismatch);
            j.put("remoteVersion", remoteVersion != null ? remoteVersion : "");
            j.put("isWaitingHandshake", isWaitingHandshake);
            j.put("inviteToken", inviteToken != null ? inviteToken : "");
            j.put("secondParentFingerprint", secondParentFingerprint != null ? secondParentFingerprint : "");
            j.put("secondParentName", secondParentName != null ? secondParentName : "");
            j.put("secondParentLastSeen", secondParentLastSeen);
            j.put("hasRogueParentDetected", hasRogueParentDetected);
            j.put("rogueParentFingerprint", rogueParentFingerprint != null ? rogueParentFingerprint : "");
        } catch (Exception ignored) {}
        return j;
    }

    public static ChildDevice fromJson(JSONObject j) {
        if (j == null) return null;
        ChildDevice d = new ChildDevice();
        d.id = j.optString("id", d.id);
        d.nickname = j.optString("nickname", "Child tablet");
        d.icon = j.optString("icon", "\uD83D\uDCFA");
        d.ip = j.optString("ip", "");
        d.parentKeyBase64 = j.optString("parentKeyBase64", "");
        d.lastStatusMs = j.optLong("lastStatusMs", 0);
        d.battery = j.optInt("battery", -1);
        d.isCharging = j.optBoolean("isCharging", false);
        d.wifiBars = j.optInt("wifiBars", -1);
        d.currentApp = j.optString("currentApp", "");
        d.todayMinutes = j.optLong("todayMinutes", 0);
        d.isLocked = j.optBoolean("isLocked", false);
        d.isTimeout = j.optBoolean("isTimeout", false);
        d.lastUnlockRequestReason = j.optString("lastUnlockRequestReason", "");
        d.lastUnlockRequestAt = j.optLong("lastUnlockRequestAt", 0);
        d.lastChatMessage = j.optString("lastChatMessage", "");
        d.lastChatSender = j.optString("lastChatSender", "");
        d.lastChatTime = j.optLong("lastChatTime", 0);
        d.pairingMismatch = j.optBoolean("pairingMismatch", false);
        d.remoteVersion = j.optString("remoteVersion", "");
        d.isWaitingHandshake = j.optBoolean("isWaitingHandshake", false);
        d.inviteToken = j.optString("inviteToken", "");
        d.secondParentFingerprint = j.optString("secondParentFingerprint", "");
        d.secondParentName = j.optString("secondParentName", "");
        d.secondParentLastSeen = j.optLong("secondParentLastSeen", 0);
        d.hasRogueParentDetected = j.optBoolean("hasRogueParentDetected", false);
        d.rogueParentFingerprint = j.optString("rogueParentFingerprint", "");
        return d;
    }
}
