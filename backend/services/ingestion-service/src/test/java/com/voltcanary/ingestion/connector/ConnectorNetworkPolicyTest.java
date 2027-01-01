package com.voltcanary.ingestion.connector;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import java.util.List;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ConnectorNetworkPolicyTest {

    private final ConnectorNetworkPolicy policy = new ConnectorNetworkPolicy();

    @ParameterizedTest
    @ValueSource(
        strings = {
            "127.0.0.1",
            "localhost",
            "0.0.0.0",
            "10.1.2.3",
            "172.31.255.255",
            "192.168.1.10",
            "169.254.169.254",
            "100.64.0.1",
            "224.0.0.1",
            "255.255.255.255",
            "2130706433",
            "::1",
            "[::1]",
            "::ffff:127.0.0.1",
            "64:ff9b::7f00:1",
            "fd00::1",
            "fe80::1",
        }
    )
    void deniesInternalAddressesByDefault(String host) {
        assertThatThrownBy(() -> policy.require(host)).isInstanceOfSatisfying(
            AdapterFailure.class,
            failure ->
                Assertions.assertThat(AdapterFailure.classify(failure)).isEqualTo(
                    AdapterFailure.Code.ADDRESS_NOT_ALLOWED
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { "8.8.8.8", "172.32.0.1", "100.128.0.1", "2606:4700:4700::1111" })
    void allowsPublicAddresses(String host) {
        assertThatCode(() -> policy.require(host)).doesNotThrowAnyException();
    }

    @Test
    void opensOnlyTheConfiguredPrivateNetwork() {
        policy.setAllowedNetworks(List.of("10.20.0.0/16"));
        assertThatCode(() -> policy.require("10.20.3.4")).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.require("10.21.0.1")).isInstanceOf(AdapterFailure.class);
        assertThatThrownBy(() -> policy.setAllowedNetworks(List.of("plant.local/16"))).isInstanceOf(
            IllegalArgumentException.class
        );
        assertThatThrownBy(() -> policy.setAllowedNetworks(List.of("10.0.0.0/33"))).isInstanceOf(
            IllegalArgumentException.class
        );
    }
}
