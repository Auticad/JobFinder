package com.jobfinder.settings;

import com.jobfinder.security.JwtProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Cifra i valori segreti delle impostazioni (chiavi API) con AES-256-GCM.
 * Formato salvato: "v1:" + base64(iv di 12 byte + testo cifrato con tag).
 */
@Component
public class SecretCipher {

    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);
    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(@Value("${app.settings.encryption-key:}") String configuredKey, JwtProperties jwt) {
        byte[] raw;
        if (configuredKey != null && !configuredKey.isBlank()) {
            raw = Base64.getDecoder().decode(configuredKey.trim());
            if (raw.length != 32) {
                throw new IllegalStateException("SETTINGS_ENCRYPTION_KEY deve essere il base64 di 32 byte");
            }
        } else {
            log.warn("SETTINGS_ENCRYPTION_KEY non impostata: la chiave di cifratura viene derivata da JWT_SECRET");
            raw = sha256(jwt.secret());
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] enc = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + enc.length).put(iv).put(enc).array());
        } catch (Exception e) {
            throw new IllegalStateException("Cifratura non riuscita", e);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) {
            throw new IllegalStateException("Valore cifrato in formato sconosciuto");
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES));
            return new String(c.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Impossibile decifrare un'impostazione: la chiave di cifratura è cambiata? Reinserisci il valore", e);
        }
    }

    // ---------- cifratura legata a un contesto (AAD) ----------
    // Il contesto (es. "cv:42:file") entra nell'autenticazione GCM: una riga copiata o scambiata nel database
    // con un'altra non si decifra più. Formato byte: iv di 12 byte + testo cifrato con tag.

    private static final String CTX_PREFIX = "v2:";

    public byte[] encryptBytes(byte[] plain, String context) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] enc = c.doFinal(plain);
            return ByteBuffer.allocate(iv.length + enc.length).put(iv).put(enc).array();
        } catch (Exception e) {
            throw new IllegalStateException("Cifratura non riuscita", e);
        }
    }

    public byte[] decryptBytes(byte[] stored, String context) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, stored, 0, IV_BYTES));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return c.doFinal(stored, IV_BYTES, stored.length - IV_BYTES);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Impossibile decifrare il documento: la chiave di cifratura è cambiata o il dato è stato alterato", e);
        }
    }

    public String encryptText(String plain, String context) {
        return CTX_PREFIX + Base64.getEncoder().encodeToString(encryptBytes(plain.getBytes(StandardCharsets.UTF_8), context));
    }

    public String decryptText(String stored, String context) {
        if (stored == null || !stored.startsWith(CTX_PREFIX)) {
            throw new IllegalStateException("Valore cifrato in formato sconosciuto");
        }
        byte[] all = Base64.getDecoder().decode(stored.substring(CTX_PREFIX.length()));
        return new String(decryptBytes(all, context), StandardCharsets.UTF_8);
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
