package com.voltcanary.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Short-lived machine assertion for one exact scoped request. It is never a user access token or owner grant. */
public final class VclWorkerAssertion {

    private static final String CLAIM_ISS = "iss";
    private static final String CLAIM_AUD = "aud";
    private static final String CLAIM_JTI = "jti";
    private static final String CLAIM_TYP = "typ";
    private static final String CLAIM_IAT = "iat";
    private static final String CLAIM_EXP = "exp";
    private static final String CLAIM_ACTOR = "actor";
    private static final String CLAIM_ACCOUNT = "account";
    private static final String CLAIM_RULE = "rule";
    private static final String CLAIM_EPOCH = "epoch";
    private static final String CLAIM_GRANT = "grant";
    private static final String CLAIM_TARGET = "target";
    private static final String CLAIM_OPERATION = "operation";
    private static final String CLAIM_REQUEST_DIGEST = "requestDigest";

    public static final String HEADER = "X-VCL-Worker-Assertion";
    public static final int DEFAULT_LIFETIME_SECONDS = 20;
    private static final int MIN_LIFETIME_SECONDS = 1;
    private static final int MAX_LIFETIME_SECONDS = 30;
    private static final int MIN_KEY_BYTES = 32;
    private static final int MAX_KEY_BYTES = 128;
    private static final int MAX_KEY_ID_CHARACTERS = 32;
    private static final int MIN_AUDIENCE_CHARACTERS = 3;
    private static final int MAX_AUDIENCE_CHARACTERS = 64;
    public static final int MAX_SERIALIZED_CHARACTERS = 4096;
    private static final int MAX_RESOURCE_CHARACTERS = 512;
    private static final int MAX_BODY_BYTES = 262_144;
    private static final int SHA256_HEX_CHARACTERS = 64;
    private static final String WORKER_RESOURCE_PREFIX = "/internal/vcl/";
    private static final String DIGEST_ALGORITHM = "SHA-256";
    private static final Pattern KEY_ID = Pattern.compile(
        "[A-Za-z0-9_-]{1," + MAX_KEY_ID_CHARACTERS + "}"
    );
    private static final Pattern AUDIENCE = Pattern.compile(
        "[a-z][a-z0-9-]{" +
            (MIN_AUDIENCE_CHARACTERS - 1) +
            "," +
            (MAX_AUDIENCE_CHARACTERS - 1) +
            "}"
    );
    private static final Pattern REQUEST_DIGEST = Pattern.compile(
        "[0-9a-f]{" + SHA256_HEX_CHARACTERS + "}"
    );

    public static final String TYPE = "vcl-worker-read-1";
    private static final String ISSUER = "voltcanary-analytics-worker";
    private static final Set<String> FIELDS = Set.of(
        CLAIM_ISS,
        CLAIM_AUD,
        CLAIM_JTI,
        CLAIM_TYP,
        CLAIM_IAT,
        CLAIM_EXP,
        CLAIM_ACTOR,
        CLAIM_ACCOUNT,
        CLAIM_RULE,
        CLAIM_EPOCH,
        CLAIM_GRANT,
        CLAIM_TARGET,
        CLAIM_OPERATION,
        CLAIM_REQUEST_DIGEST
    );

    public record Scope(
        UUID actor,
        UUID account,
        UUID rule,
        UUID epoch,
        UUID grant,
        UUID target,
        VclWorkerOperation operation,
        String requestDigest
    ) {
        public Scope {
            Objects.requireNonNull(actor);
            Objects.requireNonNull(account);
            Objects.requireNonNull(rule);
            Objects.requireNonNull(epoch);
            Objects.requireNonNull(grant);
            Objects.requireNonNull(target);
            if (
                operation == null ||
                requestDigest == null ||
                !REQUEST_DIGEST.matcher(requestDigest).matches()
            ) {
                throw new IllegalArgumentException("Invalid worker scope");
            }
        }
    }

    private final byte[] key;
    private final String keyId;
    private final String audience;
    private final Clock clock;

    public VclWorkerAssertion(byte[] key, String keyId, String audience, Clock clock) {
        if (
            key == null ||
            key.length < MIN_KEY_BYTES ||
            key.length > MAX_KEY_BYTES ||
            keyId == null ||
            !KEY_ID.matcher(keyId).matches() ||
            audience == null ||
            !AUDIENCE.matcher(audience).matches()
        ) {
            throw new IllegalArgumentException("Worker signing key unavailable");
        }
        this.key = key.clone();
        this.keyId = keyId;
        this.audience = audience;
        this.clock = Objects.requireNonNull(clock);
    }

    public String sign(Scope scope, int seconds) {
        Objects.requireNonNull(scope);
        if (seconds < MIN_LIFETIME_SECONDS || seconds > MAX_LIFETIME_SECONDS) {
            throw new IllegalArgumentException("Invalid worker assertion lifetime");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        var claims = new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(audience)
            .jwtID(UUID.randomUUID().toString())
            .claim(CLAIM_TYP, TYPE)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(seconds)))
            .claim(CLAIM_ACTOR, scope.actor().toString())
            .claim(CLAIM_ACCOUNT, scope.account().toString())
            .claim(CLAIM_RULE, scope.rule().toString())
            .claim(CLAIM_EPOCH, scope.epoch().toString())
            .claim(CLAIM_GRANT, scope.grant().toString())
            .claim(CLAIM_TARGET, scope.target().toString())
            .claim(CLAIM_OPERATION, scope.operation().name())
            .claim(CLAIM_REQUEST_DIGEST, scope.requestDigest())
            .build();
        try {
            var token = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(keyId).build(),
                claims
            );
            token.sign(new MACSigner(key));
            return token.serialize();
        } catch (Exception failure) {
            throw new IllegalStateException("Worker assertion signing failed", failure);
        }
    }

    public Scope verify(
        String serialized,
        VclWorkerOperation operation,
        UUID target,
        String requestDigest
    ) {
        try {
            if (serialized == null || serialized.length() > MAX_SERIALIZED_CHARACTERS) {
                throw new IllegalArgumentException();
            }
            var token = SignedJWT.parse(serialized);
            if (
                !JWSAlgorithm.HS256.equals(token.getHeader().getAlgorithm()) ||
                !keyId.equals(token.getHeader().getKeyID()) ||
                !token.verify(new MACVerifier(key))
            ) {
                throw new IllegalArgumentException();
            }
            var claims = token.getJWTClaimsSet();
            Instant now = clock.instant();
            if (
                !FIELDS.equals(claims.getClaims().keySet()) ||
                !ISSUER.equals(claims.getIssuer()) ||
                !List.of(audience).equals(claims.getAudience()) ||
                !TYPE.equals(claims.getStringClaim(CLAIM_TYP)) ||
                claims.getIssueTime() == null ||
                claims.getExpirationTime() == null ||
                now.isBefore(claims.getIssueTime().toInstant()) ||
                !now.isBefore(claims.getExpirationTime().toInstant()) ||
                claims
                    .getExpirationTime()
                    .toInstant()
                    .isAfter(claims.getIssueTime().toInstant().plusSeconds(MAX_LIFETIME_SECONDS))
            ) {
                throw new IllegalArgumentException();
            }
            UUID.fromString(claims.getJWTID());
            var scope = new Scope(
                uuid(claims, CLAIM_ACTOR),
                uuid(claims, CLAIM_ACCOUNT),
                uuid(claims, CLAIM_RULE),
                uuid(claims, CLAIM_EPOCH),
                uuid(claims, CLAIM_GRANT),
                uuid(claims, CLAIM_TARGET),
                VclWorkerOperation.fromWire(claims.getStringClaim(CLAIM_OPERATION)),
                claims.getStringClaim(CLAIM_REQUEST_DIGEST)
            );
            if (
                scope.operation() != operation ||
                !scope.target().equals(target) ||
                !scope.requestDigest().equals(requestDigest)
            ) {
                throw new IllegalArgumentException();
            }
            return scope;
        } catch (Exception failure) {
            throw new IllegalArgumentException("Invalid worker assertion");
        }
    }

    public static String requestDigest(
        VclWorkerRequestMethod method,
        String resource,
        byte[] body
    ) {
        if (
            method == null ||
            resource == null ||
            !resource.startsWith(WORKER_RESOURCE_PREFIX) ||
            resource.length() > MAX_RESOURCE_CHARACTERS ||
            resource.indexOf('\n') >= 0 ||
            body == null ||
            body.length > MAX_BODY_BYTES
        ) {
            throw new IllegalArgumentException("Invalid worker request");
        }
        try {
            var bytes = MessageDigest.getInstance(DIGEST_ALGORITHM).digest(body);
            var framing = (
                method.name() +
                "\n" +
                resource +
                "\n" +
                HexFormat.of().formatHex(bytes)
            ).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(
                MessageDigest.getInstance(DIGEST_ALGORITHM).digest(framing)
            );
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static UUID uuid(JWTClaimsSet claims, String name) throws ParseException {
        String raw = claims.getStringClaim(name);
        UUID value = UUID.fromString(raw);
        if (!value.toString().equals(raw)) {
            throw new IllegalArgumentException();
        }
        return value;
    }
}
