package com.voltcanary.common.web;

import static com.voltcanary.common.web.ConfigurableOwnerReads.MAX_BYTES;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.UUID;

final class AccountLifecycleOwnerClient extends OwnerRevisionClient {

    AccountLifecycleOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] accountLifecycle(String internalToken, UUID actor, long deadline) {
        if (internalToken == null || internalToken.isBlank() || actor == null) throw new Failure(
            "ACCOUNT_OWNER_UNAVAILABLE"
        );
        if (System.nanoTime() - deadline >= 0) throw new Failure("OWNER_SNAPSHOT_EXPIRED");
        try {
            return transport.exchange(
                org.springframework.http.HttpMethod.GET,
                "/internal/accounts/users/{id}/lifecycle",
                new Object[] { actor },
                "X-Internal-Service-Token",
                internalToken,
                null,
                deadline,
                status -> {
                    if (status == 404) throw new Failure("ACCOUNT_UNAVAILABLE");
                    if (status != 200) throw new Failure("ACCOUNT_OWNER_UNAVAILABLE");
                }
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure("ACCOUNT_OWNER_UNAVAILABLE");
        }
    }
}
