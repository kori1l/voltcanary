package com.voltcanary.device.config;

import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.device.settings.InternalServiceProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class InternalServiceAuth {

    public static final String HEADER = InternalServiceToken.HEADER;

    private final InternalServiceProperties properties;

    public void require(String token) {
        if (!InternalServiceToken.matches(properties.getServiceToken(), token)) {
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Invalid internal service token"
            );
        }
    }
}
