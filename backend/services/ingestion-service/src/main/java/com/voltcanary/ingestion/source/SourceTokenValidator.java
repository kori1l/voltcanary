package com.voltcanary.ingestion.source;

import com.voltcanary.common.business.source.SourceTokenPolicy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

@Component
public class SourceTokenValidator {

    public String prefix(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Source token is required");
        }
        return token.substring(
            0,
            Math.min(SourceTokenPolicy.LOOKUP_PREFIX_CHARACTERS, token.length())
        );
    }

    public boolean matches(String rawToken, String expectedHash) {
        return (
            expectedHash != null &&
            MessageDigest.isEqual(
                sha256Hex(rawToken).getBytes(StandardCharsets.UTF_8),
                expectedHash.getBytes(StandardCharsets.UTF_8)
            )
        );
    }

    private String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance(SourceTokenPolicy.DIGEST_ALGORITHM).digest(
                value.getBytes(StandardCharsets.UTF_8)
            );
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Failed to hash source token", exception);
        }
    }
}
