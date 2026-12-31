package com.voltcanary.ingestion.mqtt;

import com.voltcanary.ingestion.config.IngestionProperties.MqttBroker;
import com.voltcanary.ingestion.security.ConnectorCertificates;
import java.net.URI;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;

final class MqttTls {

    private static final String TLS_SCHEME = "ssl";
    private static final String TCP_SCHEME = "tcp";
    private static final String KEY_ALIAS = "subscriber";

    private MqttTls() {}

    static void validate(MqttBroker settings) {
        URI endpoint = URI.create(settings.getBrokerUrl());
        boolean secure = TLS_SCHEME.equals(endpoint.getScheme());
        if (
            endpoint.getHost() == null ||
            endpoint.getUserInfo() != null ||
            (!secure && !TCP_SCHEME.equals(endpoint.getScheme())) ||
            (settings.getClientCertificate() == null) != (settings.getPrivateKey() == null) ||
            (!secure &&
                (settings.getTrustList() != null || settings.getClientCertificate() != null))
        ) {
            throw new IllegalArgumentException("MQTT TLS configuration");
        }
    }

    static void configure(MqttBroker settings, MqttConnectOptions options) throws Exception {
        if (!TLS_SCHEME.equals(URI.create(settings.getBrokerUrl()).getScheme())) {
            return;
        }
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        KeyStore anchors = null;
        if (settings.getTrustList() != null) {
            anchors = emptyStore();
            var certificates = ConnectorCertificates.certificates(
                Files.readString(settings.getTrustList())
            );
            for (var certificate : certificates) {
                anchors.setCertificateEntry(Integer.toString(anchors.size()), certificate);
            }
        }
        trust.init(anchors);
        KeyManager[] keys = {};
        if (settings.getClientCertificate() != null) {
            var chain = ConnectorCertificates.certificates(
                Files.readString(settings.getClientCertificate())
            );
            var pair = ConnectorCertificates.keyPair(
                chain.getFirst(),
                Files.readString(settings.getPrivateKey())
            );
            var identities = emptyStore();
            char[] transientPassword = new char[0];
            identities.setKeyEntry(
                KEY_ALIAS,
                pair.getPrivate(),
                transientPassword,
                chain.toArray(X509Certificate[]::new)
            );
            var factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(identities, transientPassword);
            keys = factory.getKeyManagers();
        }
        var context = SSLContext.getInstance("TLS");
        context.init(keys, trust.getTrustManagers(), null);
        options.setSocketFactory(context.getSocketFactory());
        options.setHttpsHostnameVerificationEnabled(true);
    }

    private static KeyStore emptyStore() throws Exception {
        var store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        return store;
    }
}
