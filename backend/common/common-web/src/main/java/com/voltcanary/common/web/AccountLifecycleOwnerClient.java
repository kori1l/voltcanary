package com.voltcanary.common.web;

import com.voltcanary.common.web.ConfigurableOwnerReads.Failure;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

final class AccountLifecycleOwnerClient extends OwnerRevisionClient {

    private static final OwnerResponsePolicy ACCOUNT_LIFECYCLE_RESPONSE = new OwnerResponsePolicy(
        OwnerReadFailureCode.ACCOUNT_OWNER_UNAVAILABLE,
        Map.of(HttpStatus.NOT_FOUND, OwnerReadFailureCode.ACCOUNT_UNAVAILABLE)
    );

    AccountLifecycleOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] accountLifecycle(String internalToken, UUID actor, long deadline) {
        if (internalToken == null || internalToken.isBlank() || actor == null) {
            throw new Failure(OwnerReadFailureCode.ACCOUNT_OWNER_UNAVAILABLE);
        }
        if (System.nanoTime() - deadline >= 0) {
            throw new Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        try {
            return transport.exchange(
                HttpMethod.GET,
                "/internal/accounts/users/{id}/lifecycle",
                new Object[] { actor },
                INTERNAL_SERVICE_TOKEN_HEADER,
                internalToken,
                null,
                deadline,
                ACCOUNT_LIFECYCLE_RESPONSE
            );
        } catch (Failure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new Failure(OwnerReadFailureCode.ACCOUNT_OWNER_UNAVAILABLE);
        }
    }
}
