package com.voltcanary.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VclWorkerProtocolContractTest {

    private static final byte[] KEY = new byte[32];
    private static final Instant NOW = Instant.parse("2026-11-06T15:00:00Z");
    private static final String PATH =
        "/internal/vcl/source-bindings/00000000-0000-0000-0000-000000000006/capture?schemaRevision=3";

    @Test
    void allSupportedOperationsRemainTextualInTheActualSignedClaimSet() throws Exception {
        for (String wire : List.of(
            "SOURCE_CAPTURE",
            "SOURCE_OBSERVATIONS",
            "SOURCE_COVERAGE",
            "SOURCE_COVERAGE_SEARCH",
            "DATASET_DESCRIPTION",
            "DATASET_ASOF_MANIFEST",
            "DATASET_ASOF",
            "DATASET_ASOF_SPLIT",
            "GRANT_DESCRIPTION",
            "EVIDENCE_POLICY",
            "SPATIAL_CIRCLE",
            "WINDOW_ALERT_EFFECT",
            "WINDOW_ALERT_RECEIPT",
            "WINDOW_ALERT_SETTLEMENT"
        )) {
            var scope = scope(VclWorkerOperation.fromWire(wire));
            var signed = signer().sign(scope, 20);
            var claims = SignedJWT.parse(signed).getJWTClaimsSet();
            assertEquals(wire, claims.getStringClaim("operation"));
            assertEquals(
                Set.of(
                    "iss",
                    "aud",
                    "jti",
                    "typ",
                    "iat",
                    "exp",
                    "actor",
                    "account",
                    "rule",
                    "epoch",
                    "grant",
                    "target",
                    "operation",
                    "requestDigest"
                ),
                claims.getClaims().keySet()
            );
            assertEquals(
                scope,
                signer().verify(signed, scope.operation(), scope.target(), scope.requestDigest())
            );
        }
        assertEquals("X-VCL-Worker-Assertion", VclWorkerAssertion.HEADER);
    }

    @Test
    void correctlySignedMalformedOperationClaimsStillFailAtTheActualVerifier() throws Exception {
        var scope = scope(VclWorkerOperation.SOURCE_CAPTURE);
        var original = SignedJWT.parse(signer().sign(scope, 20));
        for (Object value : Arrays.asList(
            null,
            0,
            true,
            List.of("SOURCE_CAPTURE"),
            Map.of("operation", "SOURCE_CAPTURE"),
            "0",
            "source_capture",
            "UNREGISTERED_OPERATION"
        )) {
            var forged = new SignedJWT(
                original.getHeader(),
                new JWTClaimsSet.Builder(original.getJWTClaimsSet())
                    .claim("operation", value)
                    .build()
            );
            forged.sign(new MACSigner(KEY));
            assertThrows(IllegalArgumentException.class, () ->
                signer().verify(
                    forged.serialize(),
                    scope.operation(),
                    scope.target(),
                    scope.requestDigest()
                )
            );
        }
        var tooLong = new SignedJWT(
            original.getHeader(),
            new JWTClaimsSet.Builder(original.getJWTClaimsSet())
                .expirationTime(Date.from(NOW.plusSeconds(31)))
                .build()
        );
        tooLong.sign(new MACSigner(KEY));
        assertThrows(IllegalArgumentException.class, () ->
            signer().verify(
                tooLong.serialize(),
                scope.operation(),
                scope.target(),
                scope.requestDigest()
            )
        );
    }

    @Test
    void exactRequestFramingKeepsIndependentDigestsAndBindsMethodPathAndBody() {
        byte[] body = "{\"cut\":\"fixed\"}".getBytes(StandardCharsets.UTF_8);
        var get = VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, PATH, new byte[0]);
        var post = VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.POST, PATH, body);
        assertEquals("03109ee982e7cc3c345835a4cb7d3cf72901b69a1611f6722c4c4b71167bcabf", get);
        assertEquals("3245b0809ceb4f0d1b3339ca3488eba942ef7c5902de4248c604bb7b9b3c0f8d", post);
        var scope = scope(VclWorkerOperation.SOURCE_CAPTURE);
        var token = signer().sign(scope, 20);
        for (String changed : List.of(
            VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.POST, PATH, new byte[0]),
            VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, PATH + "0", new byte[0]),
            VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, PATH, body)
        )) {
            assertFalse(scope.requestDigest().equals(changed));
            assertThrows(IllegalArgumentException.class, () ->
                signer().verify(token, scope.operation(), scope.target(), changed)
            );
        }
    }

    @Test
    void cryptoAndRequestBoundsKeepTheirExistingUnitsAndEdges() {
        String prefix = "/internal/vcl/";
        String bounded = prefix + "x".repeat(512 - prefix.length());
        VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, bounded, new byte[262_144]);
        assertThrows(IllegalArgumentException.class, () ->
            VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, bounded + "x", new byte[0])
        );
        assertThrows(IllegalArgumentException.class, () ->
            VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, PATH, new byte[262_145])
        );
        assertThrows(IllegalArgumentException.class, () ->
            VclWorkerAssertion.requestDigest(
                VclWorkerRequestMethod.GET,
                prefix + "a\nb",
                new byte[0]
            )
        );
        new VclWorkerAssertion(
            new byte[128],
            "worker-1",
            "device-service",
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        for (int length : List.of(31, 129)) {
            assertThrows(IllegalArgumentException.class, () ->
                new VclWorkerAssertion(
                    new byte[length],
                    "worker-1",
                    "device-service",
                    Clock.fixed(NOW, ZoneOffset.UTC)
                )
            );
        }
        for (String operation : List.of("UNREGISTERED_OPERATION", "source_capture", "0")) {
            assertThrows(IllegalArgumentException.class, () ->
                VclWorkerOperation.fromWire(operation)
            );
        }
        for (String method : List.of("PUT", "DELETE", "get", "0")) {
            assertThrows(IllegalArgumentException.class, () ->
                VclWorkerRequestMethod.fromWire(method)
            );
        }
    }

    private VclWorkerAssertion signer() {
        return new VclWorkerAssertion(
            KEY,
            "worker-1",
            "device-service",
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private VclWorkerAssertion.Scope scope(VclWorkerOperation operation) {
        return new VclWorkerAssertion.Scope(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            UUID.fromString("00000000-0000-0000-0000-000000000002"),
            UUID.fromString("00000000-0000-0000-0000-000000000003"),
            UUID.fromString("00000000-0000-0000-0000-000000000004"),
            UUID.fromString("00000000-0000-0000-0000-000000000005"),
            UUID.fromString("00000000-0000-0000-0000-000000000006"),
            operation,
            VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.GET, PATH, new byte[0])
        );
    }
}
