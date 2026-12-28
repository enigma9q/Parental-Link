package com.enigma.familylinklite.security;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Non-exportable installation key. Bind each encrypted record to its purpose. */
public final class Credentials {
    private static final String ALIAS = "parental-link.local.v1";
    private Credentials() {}
    private static synchronized SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS))
            return (SecretKey) store.getKey(ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
    public static String seal(String purpose, String plain) {
        if (plain == null || plain.isEmpty())
            return "";
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            c.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            return "vault1:" + Base64.getEncoder().encodeToString(c.getIV()) + ":"
                + Base64.getEncoder().encodeToString(c.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot secure local credential", e);
        }
    }
    public static String read(SharedPreferences p, String purpose) {
        String record = p.getString(purpose, "");
        if (record.isEmpty())
            return "";
        if (!record.startsWith("vault1:")) {
            p.edit().putString(purpose, seal(purpose, record)).apply();
            return record;
        }
        try {
            String[] parts = record.split(":");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(
                Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.getDecoder().decode(parts[1])));
            c.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(Base64.getDecoder().decode(parts[2])), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot open local credential", e);
        }
    }
    public static String pin(SharedPreferences p) {
        String pin = read(p, "localPin");
        if (pin.isEmpty()) {
            pin = p.getString("masterPassword", p.getString("parentPassword", p.getString("appPin", "")));
            if (!pin.isEmpty())
                savePin(p, pin);
        }
        return pin;
    }
    public static void savePin(SharedPreferences p, String value) {
        if (!value.matches("[0-9]{4,8}"))
            throw new IllegalArgumentException("Invalid PIN");
        p.edit()
            .putString("localPin", seal("localPin", value))
            .remove("masterPassword")
            .remove("parentPassword")
            .remove("appPin")
            .putBoolean("masterPasswordSet", true)
            .apply();
    }
}
