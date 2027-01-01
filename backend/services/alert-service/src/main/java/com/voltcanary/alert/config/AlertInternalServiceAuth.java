package com.voltcanary.alert.config;

import com.voltcanary.common.web.InternalServiceToken;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class AlertInternalServiceAuth {

    public static final String HEADER = InternalServiceToken.HEADER;

    private final AlertInternalProperties properties;

    public void require(String token) {
        if (!InternalServiceToken.matches(properties.getServiceToken(), token)) {
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Invalid internal service token"
            );
        }
    }
}
