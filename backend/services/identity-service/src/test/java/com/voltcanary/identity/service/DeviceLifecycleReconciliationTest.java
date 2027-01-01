package com.voltcanary.identity.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.common.web.SchedulerLockService;
import com.voltcanary.identity.config.IdentityDownstreamProperties;
import com.voltcanary.identity.domain.IdentityFailure;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.repository.UserRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

/** The device service is asked once for a group of users, not once for each user. */
class DeviceLifecycleReconciliationTest {

    private static final int GROUP = DeviceAccountLifecycleClient.MAX_USERS_PER_REQUEST;

    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<UUID, AccountStatus> deviceAccounts = new HashMap<>();
    private final List<List<UUID>> requests = new ArrayList<>();
    private final UserRepository users = mock(UserRepository.class);
    private final IdentityLifecycleOutboxService outbox = mock(
        IdentityLifecycleOutboxService.class
    );
    private UUID unavailableFor;
    private DeviceAccountLifecycleClient client;
    private IdentityLifecycleReconciliationJob job;

    @BeforeEach
    void connect() {
        var properties = new IdentityDownstreamProperties();
        properties.setDeviceServiceBaseUrl("http://device.test");
        properties.setInternalServiceToken("token of this test");
        properties.setDeviceLifecycleReconciliationEnabled(true);
        properties.setDeviceLifecycleReconciliationBatchSize(2 * GROUP + 1);
        client = new DeviceAccountLifecycleClient(
            JacksonRestClients.builder().requestFactory((uri, method) ->
                new MockClientHttpRequest(method, uri) {
                    @Override
                    protected ClientHttpResponse executeInternal() throws IOException {
                        assertThat(getMethod()).isEqualTo(HttpMethod.POST);
                        assertThat(getURI()).hasPath("/internal/accounts/users/lifecycle-statuses");
                        return answer(mapper.readTree(getBodyAsBytes()));
                    }
                }
            ),
            properties
        );
        var locks = mock(SchedulerLockService.class);
        when(locks.acquire(any(), any())).thenReturn(true);
        job = new IdentityLifecycleReconciliationJob(properties, users, client, outbox, locks);
    }

    @Test
    void asksOnceForAGroup() {
        checked(
            Stream.generate(() -> user(UserStatus.ACTIVE))
                .limit(1)
                .toList()
        );
        assertThat(requests).hasSize(1);

        requests.clear();
        checked(
            Stream.generate(() -> user(UserStatus.ACTIVE))
                .limit(GROUP)
                .toList()
        );
        assertThat(requests)
            .singleElement()
            .satisfies(ids -> assertThat(ids).hasSize(GROUP));

        requests.clear();
        checked(
            Stream.generate(() -> user(UserStatus.ACTIVE))
                .limit(GROUP + 1)
                .toList()
        );
        assertThat(requests).extracting(List::size).containsExactly(GROUP, 1);
    }

    @Test
    void repairsDifferentAndMissingAccounts() {
        User equal = user(UserStatus.ACTIVE);
        User different = user(UserStatus.DISABLED);
        User notCreatedYet = user(UserStatus.ACTIVE);
        User missing = user(UserStatus.DISABLED);
        deviceAccounts.put(different.getId(), AccountStatus.ACTIVE);
        deviceAccounts.remove(notCreatedYet.getId());
        deviceAccounts.remove(missing.getId());

        checked(List.of(equal, different, notCreatedYet, missing));

        verify(outbox).enqueueAccountLifecycle(different);
        verify(outbox).enqueueAccountLifecycle(missing);
        verify(outbox, never()).enqueueAccountLifecycle(equal);
        verify(outbox, never()).enqueueAccountLifecycle(notCreatedYet);
    }

    @Test
    void continuesAfterAFailedGroupAndAfterAFailedUser() {
        List<User> all = IntStream.range(0, 2 * GROUP + 1)
            .mapToObj(index -> user(UserStatus.DISABLED))
            .toList();
        all.forEach(user -> deviceAccounts.put(user.getId(), AccountStatus.ACTIVE));
        unavailableFor = all.getFirst().getId();
        doThrow(new IllegalStateException("not stored"))
            .when(outbox)
            .enqueueAccountLifecycle(all.get(GROUP));

        checked(all);

        assertThat(requests).hasSize(3);
        verify(outbox, never()).enqueueAccountLifecycle(all.getFirst());
        verify(outbox).enqueueAccountLifecycle(all.get(GROUP + 1));
        verify(outbox).enqueueAccountLifecycle(all.getLast());
    }

    @Test
    void reportsAnUnavailableDeviceServiceWithATypedFailure() {
        unavailableFor = UUID.randomUUID();
        assertThatThrownBy(() ->
            client.findAccountStatuses(List.of(unavailableFor))
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(IdentityFailure.DEVICE_LIFECYCLE_UNAVAILABLE)
        );
        assertThat(client.findAccountStatuses(List.of())).isEmpty();
        assertThatThrownBy(() ->
            client.findAccountStatuses(
                Stream.generate(UUID::randomUUID)
                    .limit(GROUP + 1)
                    .toList()
            )
        ).isInstanceOf(ApplicationFailure.class);
        assertThat(requests).hasSize(1);
    }

    private void checked(List<User> batch) {
        when(users.reconciliationBatch(any(), any())).thenReturn(batch);
        job.reconcileDeviceLifecycle();
    }

    private User user(UserStatus status) {
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setStatus(status);
        deviceAccounts.put(user.getId(), IdentityAccountProjection.status(status));
        return user;
    }

    private ClientHttpResponse answer(JsonNode request) throws IOException {
        List<UUID> ids = new ArrayList<>();
        request.path("userIds").forEach(id -> ids.add(UUID.fromString(id.asText())));
        requests.add(ids);
        if (ids.contains(unavailableFor)) {
            return new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE);
        }
        var found = ids
            .stream()
            .filter(deviceAccounts::containsKey)
            .map(id ->
                Map.of(
                    "userId",
                    id,
                    "accountId",
                    UUID.randomUUID(),
                    "status",
                    deviceAccounts.get(id)
                )
            )
            .toList();
        var response = new MockClientHttpResponse(mapper.writeValueAsBytes(found), HttpStatus.OK);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return response;
    }
}
