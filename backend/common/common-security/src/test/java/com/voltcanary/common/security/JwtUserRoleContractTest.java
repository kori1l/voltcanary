package com.voltcanary.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class JwtUserRoleContractTest {

    private static final int TEST_RSA_BITS = 2048;
    private static final long TOKEN_TTL_SECONDS = 300;
    private static final String KEY_ID = "role-contract";
    private static final String ISSUER = "role-issuer";
    private static final String AUDIENCE = "role-audience";
    private static RSAPrivateKey privateKey;
    private static JwtAccessTokenService tokens;

    @BeforeAll
    static void keys() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(TEST_RSA_BITS);
        var pair = generator.generateKeyPair();
        privateKey = (RSAPrivateKey) pair.getPrivate();
        tokens = new JwtAccessTokenService(
            KEY_ID,
            Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()),
            KEY_ID + "=" + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()),
            ISSUER,
            AUDIENCE
        );
    }

    @Test
    void issuerAndVerifierRetainTheIdentityRoleVocabulary() throws Exception {
        assertEquals(
            Set.of("USER", "ADMIN", "SUPPORT"),
            Arrays.stream(UserRole.values()).map(Enum::name).collect(Collectors.toSet())
        );
        for (UserRole role : UserRole.values()) {
            String token = tokens.create(
                UUID.randomUUID().toString(),
                "actor@example.invalid",
                role,
                TOKEN_TTL_SECONDS
            );
            assertEquals(
                role.name(),
                SignedJWT.parse(token).getJWTClaimsSet().getStringClaim("role")
            );
            assertEquals(role, tokens.validate(token).role());
        }
    }

    @Test
    void verifierRejectsUnknownWorkspaceWorkerAndNonTextualRoleClaims() throws Exception {
        for (Object role : Arrays.asList(
            "VIEWER",
            "OWNER",
            "VCL_WORKER",
            "user",
            "",
            0,
            1,
            true,
            null
        )) {
            String token = signedRole(role);
            assertThrows(
                IllegalArgumentException.class,
                () -> tokens.validate(token),
                "Role claim: " + role
            );
        }
    }

    private String signedRole(Object role) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(AUDIENCE)
            .subject(UUID.randomUUID().toString())
            .jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(TOKEN_TTL_SECONDS)))
            .claim("email", "actor@example.invalid")
            .claim("typ", "access")
            .claim("role", role)
            .build();
        var jwt = new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(),
            claims
        );
        jwt.sign(new RSASSASigner(privateKey));
        return jwt.serialize();
    }
}
