package com.voltcanary.identity.service;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.identity.config.IdentityDownstreamProperties;
import com.voltcanary.identity.domain.IdentityFailure;
import com.voltcanary.identity.i18n.IdentityMessages;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class DeviceAccountLifecycleClient {

    /** Agreed with the device service, which refuses a longer list. */
    public static final int MAX_USERS_PER_REQUEST = 100;

    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Service-Token";

    private final RestClient restClient;
    private final IdentityDownstreamProperties properties;

    public DeviceAccountLifecycleClient(
        RestClient.Builder restClientBuilder,
        IdentityDownstreamProperties properties
    ) {
        this.properties = properties;
        this.restClient = restClientBuilder.baseUrl(properties.getDeviceServiceBaseUrl()).build();
    }

    /** @return users that have a device account; the others are left out */
    public Map<UUID, AccountStatus> findAccountStatuses(Collection<UUID> userIds) {
        if (userIds.size() > MAX_USERS_PER_REQUEST) {
            throw IdentityFailure.DEVICE_LIFECYCLE_REQUEST_INVALID.because(
                IdentityMessages.TOO_MANY_USERS_IN_LIFECYCLE_LOOKUP
            );
        }
        if (userIds.isEmpty()) {
            return Map.of();
        }
        try {
            var found = restClient
                .post()
                .uri("/internal/accounts/users/lifecycle-statuses")
                .header(INTERNAL_TOKEN_HEADER, properties.getInternalServiceToken())
                .body(new AccountLifecycleStatusRequest(List.copyOf(userIds)))
                .retrieve()
                .body(AccountLifecycleStatusResponse[].class);
            if (found == null) {
                throw IdentityFailure.DEVICE_LIFECYCLE_UNAVAILABLE.because(
                    IdentityMessages.LIFECYCLE_LOOKUP_RETURNED_NO_BODY
                );
            }
            return Arrays.stream(found).collect(
                Collectors.toMap(
                    AccountLifecycleStatusResponse::userId,
                    AccountLifecycleStatusResponse::status
                )
            );
        } catch (RestClientException unavailable) {
            throw IdentityFailure.DEVICE_LIFECYCLE_UNAVAILABLE.because(
                IdentityMessages.LIFECYCLE_LOOKUP_FAILED,
                unavailable
            );
        }
    }

    private record AccountLifecycleStatusRequest(List<UUID> userIds) {}

    private record AccountLifecycleStatusResponse(UUID userId, AccountStatus status) {}
}
