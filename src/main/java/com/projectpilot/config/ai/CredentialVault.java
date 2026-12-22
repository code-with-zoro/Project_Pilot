package com.projectpilot.config.ai;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CredentialVault {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public CredentialVault(@Value("${pilot.encryption-key}") String encoded) {
        byte[] bytes = Base64.getDecoder().decode(encoded);
        if (bytes.length != 32) throw new IllegalArgumentException("Expected 256-bit credential key");
        key = new SecretKeySpec(bytes, "AES");
    }

    public String encrypt(String value, String context) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        var encoder = Base64.getEncoder();
        return encoder.encodeToString(nonce) + "." + encoder.encodeToString(
            crypt(Cipher.ENCRYPT_MODE, nonce, value.getBytes(StandardCharsets.UTF_8), context));
    }

    public String decrypt(String stored, String context) {
        String[] parts = stored.split("[.]");
        var decoder = Base64.getDecoder();
        return new String(crypt(Cipher.DECRYPT_MODE, decoder.decode(parts[0]),
            decoder.decode(parts[1]), context), StandardCharsets.UTF_8);
    }

    private byte[] crypt(int mode, byte[] nonce, byte[] data, String context) {
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Credential operation failed");
        }
    }
}
