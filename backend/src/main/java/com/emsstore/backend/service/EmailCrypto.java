package com.emsstore.backend.service;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class EmailCrypto {
    private static final int NONCE_LENGTH = 12;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public EmailCrypto(@Value("${app.email.encryption-key:}") String encodedKey) {
        try {
            this.key = Base64.getDecoder().decode(encodedKey);
            if (key.length != 32) throw new IllegalArgumentException("EMAIL_ENCRYPTION_KEY debe ser Base64 de 32 bytes");
        } catch (RuntimeException ex) {
            throw new IllegalStateException("EMAIL_ENCRYPTION_KEY debe contener una clave Base64 de 32 bytes", ex);
        }
    }

    public byte[] encrypt(String plaintext) {
        try {
            byte[] nonce = new byte[NONCE_LENGTH];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext).array();
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo cifrar el correo pendiente", ex);
        }
    }

    public String decrypt(byte[] encrypted) {
        try {
            ByteBuffer buffer = ByteBuffer.wrap(encrypted);
            byte[] nonce = new byte[NONCE_LENGTH];
            buffer.get(nonce);
            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(ciphertext), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo descifrar el correo pendiente", ex);
        }
    }
}
