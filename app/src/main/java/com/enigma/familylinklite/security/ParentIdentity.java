package com.enigma.familylinklite.security;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.*;
import java.security.spec.*;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** Enrollment key stays on the enrolling phone. Only the public part is scanned. */
public final class ParentIdentity {
    private static final String ALIAS = "parental-link.parent.v1";
    private ParentIdentity() {}
    private static synchronized KeyStore store() throws Exception {
        KeyStore s = KeyStore.getInstance("AndroidKeyStore");
        s.load(null);
        if (!s.containsAlias(ALIAS)) {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
            gen.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                    .build());
            gen.generateKeyPair();
        }
        return s;
    }
    public static String publicKey() throws Exception {
        return encode(store().getCertificate(ALIAS).getPublicKey().getEncoded());
    }
    public static String id(String pub) throws Exception {
        return "p2-"
            + Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(decode(pub)));
    }
    public static String encode(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }
    public static byte[] decode(String s) {
        return Base64.getDecoder().decode(s);
    }
    public static byte[] randomKey() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return b;
    }
    private static byte[] rsa(int mode, Key key, byte[] data) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(mode, key,
            new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT));
        return c.doFinal(data);
    }
    public static String wrap(String pub, byte[] data) throws Exception {
        PublicKey k = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decode(pub)));
        if (((java.security.interfaces.RSAPublicKey) k).getModulus().bitLength() != 2048)
            throw new GeneralSecurityException();
        return encode(rsa(Cipher.ENCRYPT_MODE, k, data));
    }
    public static byte[] unwrap(String cipher) throws Exception {
        return rsa(Cipher.DECRYPT_MODE, store().getKey(ALIAS, null), decode(cipher));
    }
}
