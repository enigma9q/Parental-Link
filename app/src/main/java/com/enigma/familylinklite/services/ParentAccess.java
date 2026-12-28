package com.enigma.familylinklite.services;

import android.content.SharedPreferences;
import com.enigma.familylinklite.security.*;
import java.util.*;
import org.json.JSONObject;

/** Select the authenticated channel before trusting any sender or command fields. */
final class ParentAccess {
    private final ChildServerService service;
    private final SharedPreferences prefs;
    ParentAccess(ChildServerService service) {
        this.service = service;
        prefs = service.getSharedPreferences("p", 0);
    }
    static final Set<String> ALLOWED =
        Collections.unmodifiableSet(new HashSet<>(Arrays.asList("activate_parent", "hello", "usage",
            "current_app", "ping", "message", "chat", "quick_chat", "chat_status", "volume",
            "child_audio_status", "lock_screen", "lock_timeout", "disable_use", "enable_use", "stop_timeout",
            "snooze_ask_parent", "list_apps", "blocked_apps", "block_app", "unblock_app", "app_icon",
            "block_current", "timeout_app", "timeout_current_app", "profile", "call_child")));
    static SharedPreferences.Editor clear(SharedPreferences.Editor e) {
        return e.remove("guestKey")
            .remove("guestId")
            .remove("guestName")
            .remove("pendingKey")
            .remove("pendingId")
            .remove("pendingName")
            .remove("pendingUntil")
            .remove("lastSecondParentFingerprint")
            .remove("lastSecondParentName")
            .remove("lastSecondParentSeen")
            .remove("pending_p2_token");
    }
    synchronized String reply(String line) throws Exception {
        if (!prefs.getBoolean("childLinked", false))
            throw new SecurityException();
        byte[] channel = service.key;
        boolean guest = false, pending = false;
        String json;
        try {
            json = CryptoUtils.decryptAesGcm(channel, line);
        } catch (Exception primaryFailure) {
            guest = true;
            try {
                channel = key("guestKey");
                json = CryptoUtils.decryptAesGcm(channel, line);
            } catch (Exception inactive) {
                if (System.currentTimeMillis() >= prefs.getLong("pendingUntil", 0))
                    throw new SecurityException();
                pending = true;
                channel = key("pendingKey");
                json = CryptoUtils.decryptAesGcm(channel, line);
            }
        }
        JSONObject packet = new JSONObject(json);
        String id = prefs.getString(pending ? "pendingId" : guest ? "guestId" : "parentDeviceId", "");
        String type = packet.getString("type");
        String result;
        long now = System.currentTimeMillis(), time = packet.optLong("time", 0);
        if (id.isEmpty() || !id.equals(packet.optString("senderId")) || time < now - 120000
            || time > now + 120000 || packet.optString("id").isEmpty() || (guest && !ALLOWED.contains(type))
            || (pending && !"activate_parent".equals(type))) {
            result = "DENIED";
        } else if (pending) {
            String name = prefs.getString("pendingName", "");
            boolean saved =
                prefs.edit()
                    .putString("guestId", id)
                    .putString("guestName", name)
                    .putString("guestKey", Credentials.seal("guestKey", ParentIdentity.encode(channel)))
                    .remove("pendingUntil")
                    .remove("pendingKey")
                    .remove("pendingId")
                    .remove("pendingName")
                    .putString("lastSecondParentFingerprint", id)
                    .putString("lastSecondParentName", name)
                    .putLong("lastSecondParentSeen", now)
                    .commit();
            result = saved ? "ACTIVE:" + packet.getString("id") : "DENIED";
        } else if (guest && "activate_parent".equals(type)) {
            result = "ACTIVE:" + packet.getString("id");
        } else if (type.equals("invite_parent") || type.equals("revoke_parent")
            || type.equals("set_child_pin")) {
            result = admin(packet);
        } else {
            if (guest) {
                packet.put("sender", prefs.getString("guestName", "Parent"));
                prefs.edit().putLong("lastSecondParentSeen", now).apply();
            }
            result = service.childCommandRouter.handle(packet);
        }
        return CryptoUtils.encryptAesGcm(channel, result);
    }
    private byte[] key(String field) {
        byte[] k = ParentIdentity.decode(Credentials.read(prefs, field));
        if (k.length != 32)
            throw new SecurityException();
        return k;
    }
    private String admin(JSONObject packet) throws Exception {
        String type = packet.getString("type"), value = packet.getString("value");
        long time = packet.getLong("time");
        if (time <= prefs.getLong("lastAdminTime", 0))
            return "DENIED";
        SharedPreferences.Editor e = prefs.edit().putLong("lastAdminTime", time);
        if (type.equals("revoke_parent"))
            clear(e);
        else if (type.equals("set_child_pin")) {
            if (!value.matches("[0-9]{4,8}"))
                return "DENIED";
            e.putString("localPin", Credentials.seal("localPin", value))
                .remove("masterPassword")
                .remove("parentPassword");
        } else {
            JSONObject grant = new JSONObject(value);
            String id = grant.getString("parent"), name = grant.getString("name"),
                   key = grant.getString("key");
            if (!id.matches("p2-[A-Za-z0-9_-]{43}") || name.isEmpty() || name.length() > 32
                || ParentIdentity.decode(key).length != 32)
                return "DENIED";
            e.putString("pendingId", id)
                .putString("pendingName", name)
                .putString("pendingKey", Credentials.seal("pendingKey", key))
                .putLong("pendingUntil", System.currentTimeMillis() + 300000);
        }
        return e.commit() ? "OK:" + packet.getString("id") : "DENIED";
    }
}
