package com.voltcanary.ingestion.security;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/** Deployment PEM material only. Keys stay out of source configuration and diagnostics. */
public final class ConnectorCertificates {

    private static final String KEY_BEGIN = "-----BEGIN PRIVATE KEY-----";
    private static final String KEY_END = "-----END PRIVATE KEY-----";
    private static final int MIN_RSA_BITS = 2048;

    private ConnectorCertificates() {}

    public static List<X509Certificate> certificates(String pem) {
        try {
            var input = new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII));
            var chain = CertificateFactory.getInstance("X.509")
                .generateCertificates(input)
                .stream()
                .map(X509Certificate.class::cast)
                .toList();
            if (chain.isEmpty()) {
                throw new SecurityException();
            }
            for (var cert : chain) {
                cert.checkValidity();
            }
            return chain;
        } catch (GeneralSecurityException failure) {
            throw new SecurityException(failure);
        }
    }

    public static KeyPair keyPair(X509Certificate certificate, String pem) {
        var text = pem.strip();
        if (!text.startsWith(KEY_BEGIN) || !text.endsWith(KEY_END)) {
            throw new SecurityException();
        }
        byte[] bytes = Base64.getDecoder().decode(
            text
                .substring(KEY_BEGIN.length(), text.length() - KEY_END.length())
                .replaceAll("\\s", "")
        );
        try {
            var key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(bytes));
            if (
                !(key instanceof RSAPrivateCrtKey privateKey) ||
                !(certificate.getPublicKey() instanceof RSAPublicKey publicKey) ||
                publicKey.getModulus().bitLength() < MIN_RSA_BITS ||
                !publicKey.getModulus().equals(privateKey.getModulus()) ||
                !publicKey.getPublicExponent().equals(privateKey.getPublicExponent())
            ) {
                throw new SecurityException();
            }
            return new KeyPair(publicKey, privateKey);
        } catch (GeneralSecurityException failure) {
            throw new SecurityException(failure);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }
}
