package com.voltcanary.identity.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.identity.config.IdentityAuthProperties;
import com.voltcanary.identity.domain.IdentityFailure;
import com.voltcanary.identity.i18n.IdentityMessages;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/** Recovery credentials are recoverable for delivery only from encrypted, short-lived outbox rows. */
@Service
public class RecoveryMailCipher {

    private static final int AES_KEY_BYTES = 32;
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final String KEY_ALGORITHM = "AES";
    private static final String ENCRYPTION_TRANSFORMATION = "AES/GCM/NoPadding";

    private final String configuredKey;
    private final ObjectMapper mapper;
    private final SecureRandom random = new SecureRandom();

    public RecoveryMailCipher(IdentityAuthProperties properties, ObjectMapper mapper) {
        configuredKey = properties.getMailEncryptionKey();
        this.mapper = mapper;
    }

    public void requireConfigured() {
        key();
    }

    private SecretKeySpec key() {
        try {
            if (configuredKey == null || configuredKey.isBlank()) {
                throw new IllegalArgumentException();
            }
            byte[] material = Base64.getDecoder().decode(configuredKey);
            if (material.length != AES_KEY_BYTES) {
                throw new IllegalArgumentException();
            }
            return new SecretKeySpec(material, KEY_ALGORITHM);
        } catch (IllegalArgumentException invalid) {
            throw IdentityFailure.RECOVERY_ENCRYPTION_UNAVAILABLE.because(
                IdentityMessages.RECOVERY_ENCRYPTION_UNAVAILABLE
            );
        }
    }

    public String encrypt(RecoveryMail.Message message) {
        var key = key();
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            random.nextBytes(iv);
            var cipher = Cipher.getInstance(ENCRYPTION_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] payload = cipher.doFinal(mapper.writeValueAsBytes(message));
            return Base64.getEncoder().encodeToString(
                ByteBuffer.allocate(iv.length + payload.length)
                    .put(iv)
                    .put(payload)
                    .array()
            );
        } catch (GeneralSecurityException | JsonProcessingException failure) {
            throw new IllegalStateException("Could not encrypt recovery delivery", failure);
        }
    }

    public RecoveryMail.Message decrypt(String payload) {
        var key = key();
        try {
            var buffer = ByteBuffer.wrap(Base64.getDecoder().decode(payload));
            byte[] iv = new byte[GCM_IV_BYTES];
            buffer.get(iv);
            byte[] encrypted = new byte[buffer.remaining()];
            buffer.get(encrypted);
            var cipher = Cipher.getInstance(ENCRYPTION_TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return mapper.readValue(cipher.doFinal(encrypted), RecoveryMail.Message.class);
        } catch (
            GeneralSecurityException
            | IOException
            | IllegalArgumentException
            | BufferUnderflowException failure
        ) {
            throw new IllegalStateException("Could not decrypt recovery delivery", failure);
        }
    }
}
