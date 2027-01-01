package com.voltcanary.ingestion.connector;

import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import com.voltcanary.ingestion.adapter.api.ConnectorAddressPolicy;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Public addresses are allowed. Any other network needs an explicit deployment entry. */
@Component
@ConfigurationProperties(prefix = "app.ingestion.connector-addresses")
public class ConnectorNetworkPolicy implements ConnectorAddressPolicy {

    private static final List<Network> RESTRICTED = Stream.of(
        "0.0.0.0/8",
        "10.0.0.0/8",
        "100.64.0.0/10",
        "127.0.0.0/8",
        "169.254.0.0/16",
        "172.16.0.0/12",
        "192.0.0.0/24",
        "192.168.0.0/16",
        "198.18.0.0/15",
        "224.0.0.0/3",
        "::/96",
        "64:ff9b::/96",
        "64:ff9b:1::/48",
        "2002::/16",
        "fc00::/7",
        "fe80::/9",
        "ff00::/8"
    )
        .map(Network::parse)
        .toList();

    private List<Network> allowed = List.of();

    public void setAllowedNetworks(List<String> networks) {
        allowed = networks
            .stream()
            .filter(network -> !network.isBlank())
            .map(Network::parse)
            .toList();
    }

    @Override
    public void require(String host) {
        for (InetAddress address : resolve(host)) {
            if (
                RESTRICTED.stream().anyMatch(network -> network.contains(address)) &&
                allowed.stream().noneMatch(network -> network.contains(address))
            ) {
                throw new AdapterFailure(AdapterFailure.Code.ADDRESS_NOT_ALLOWED, null);
            }
        }
    }

    private static InetAddress[] resolve(String host) {
        try {
            return InetAddress.getAllByName(host);
        } catch (UnknownHostException unknown) {
            throw new AdapterFailure(AdapterFailure.Code.OPERATION_FAILED, unknown);
        }
    }

    record Network(InetAddress base, int prefix) {
        private static final String SEPARATOR = "/";
        private static final String LITERAL_ADDRESS = "[0-9.]+|[0-9a-fA-F:.]*:[0-9a-fA-F:.]*";

        static Network parse(String value) {
            var parts = value.trim().split(SEPARATOR);
            if (parts.length != 2 || !parts[0].matches(LITERAL_ADDRESS)) {
                throw invalid(value);
            }
            try {
                var base = InetAddress.getByName(parts[0]);
                int prefix = Integer.parseInt(parts[1]);
                if (prefix < 0 || prefix > bits(base)) {
                    throw invalid(value);
                }
                return new Network(base, prefix);
            } catch (UnknownHostException | NumberFormatException malformed) {
                throw invalid(value);
            }
        }

        boolean contains(InetAddress address) {
            if (bits(address) != bits(base)) {
                return false;
            }
            int host = bits(base) - prefix;
            return number(address).shiftRight(host).equals(number(base).shiftRight(host));
        }

        private static int bits(InetAddress address) {
            return address.getAddress().length * Byte.SIZE;
        }

        private static BigInteger number(InetAddress address) {
            return new BigInteger(1, address.getAddress());
        }

        private static IllegalArgumentException invalid(String value) {
            return new IllegalArgumentException("Invalid connector network " + value);
        }
    }
}
