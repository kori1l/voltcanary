package com.voltcanary.ingestion.adapter.opcua;

import com.voltcanary.ingestion.adapter.http.CredentialProvider;
import com.voltcanary.ingestion.security.ConnectorCertificates;
import java.security.cert.X509Certificate;
import java.util.EnumSet;
import java.util.function.UnaryOperator;
import org.eclipse.milo.opcua.sdk.client.OpcUaClientConfigBuilder;
import org.eclipse.milo.opcua.sdk.client.identity.AnonymousProvider;
import org.eclipse.milo.opcua.sdk.client.identity.IdentityProvider;
import org.eclipse.milo.opcua.sdk.client.identity.UsernameProvider;
import org.eclipse.milo.opcua.sdk.client.identity.X509IdentityProvider;
import org.eclipse.milo.opcua.stack.core.security.DefaultClientCertificateValidator;
import org.eclipse.milo.opcua.stack.core.security.MemoryCertificateQuarantine;
import org.eclipse.milo.opcua.stack.core.security.MemoryTrustListManager;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.util.CertificateUtil;
import org.eclipse.milo.opcua.stack.core.util.validation.ValidationCheck;

record OpcUaSecurity(OpcUaAdapterConfig config, CredentialProvider credentials) {
    private String resolve(String ref) {
        if (ref == null) {
            throw new SecurityException();
        }
        return credentials
            .resolve(ref, config.credentialAccess())
            .filter(value -> !value.isBlank())
            .orElseThrow(SecurityException::new);
    }

    IdentityProvider identity() {
        return switch (config.authenticationMode()) {
            case ANONYMOUS -> AnonymousProvider.INSTANCE;
            case USERNAME -> new UsernameProvider(
                resolve(config.usernameCredentialRef()),
                resolve(config.passwordCredentialRef())
            );
            case CERTIFICATE -> {
                var chain = ConnectorCertificates.certificates(
                    resolve(config.clientCertificateRef())
                );
                var keys = ConnectorCertificates.keyPair(
                    chain.getFirst(),
                    resolve(config.privateKeyRef())
                );
                yield new X509IdentityProvider(chain, keys.getPrivate());
            }
        };
    }

    UnaryOperator<OpcUaClientConfigBuilder> prepare() {
        if (config.securityPolicy() == SecurityPolicy.None) {
            return UnaryOperator.identity();
        }
        var chain = ConnectorCertificates.certificates(resolve(config.applicationCertificateRef()));
        var keyPair = ConnectorCertificates.keyPair(
            chain.getFirst(),
            resolve(config.applicationPrivateKeyRef())
        );
        var application = CertificateUtil.getSanUri(chain.getFirst()).orElseThrow(
            SecurityException::new
        );
        var trust = new MemoryTrustListManager();
        trust.setTrustedCertificates(
            ConnectorCertificates.certificates(resolve(config.trustListRef()))
        );
        var checks = EnumSet.of(
            ValidationCheck.HOSTNAME,
            ValidationCheck.VALIDITY,
            ValidationCheck.APPLICATION_URI,
            ValidationCheck.KEY_USAGE_END_ENTITY,
            ValidationCheck.EXTENDED_KEY_USAGE_END_ENTITY
        );
        return builder ->
            builder
                .setApplicationUri(application)
                .setCertificateIdentity(keyPair, chain.toArray(X509Certificate[]::new))
                .setCertificateValidator(
                    new DefaultClientCertificateValidator(
                        trust,
                        checks,
                        new MemoryCertificateQuarantine()
                    )
                );
    }
}
