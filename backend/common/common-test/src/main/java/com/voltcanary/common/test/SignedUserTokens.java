package com.voltcanary.common.test;

import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.common.security.UserRole;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.UUID;

/** Ephemeral per-JVM test key. Applications must explicitly opt in through test properties. */
public final class SignedUserTokens {

    public static final String KEY_ID = "isolated-test";
    public static final String PUBLIC_KEYS;
    private static final int RSA_KEY_BITS = 2048;
    private static final long TOKEN_TTL_SECONDS = 900;
    private static final JwtAccessTokenService TOKENS;

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(RSA_KEY_BITS);
            KeyPair pair = generator.generateKeyPair();
            PUBLIC_KEYS =
                KEY_ID + "=" + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
            TOKENS = new JwtAccessTokenService(
                KEY_ID,
                Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()),
                PUBLIC_KEYS,
                "voltcanary-identity",
                "voltcanary-api"
            );
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private SignedUserTokens() {}

    public static String create(UUID user, String email, String role) {
        return create(user, email, UserRole.valueOf(role));
    }

    public static String create(UUID user, String email, UserRole role) {
        return TOKENS.create(user.toString(), email, role, TOKEN_TTL_SECONDS);
    }
}
