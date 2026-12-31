package com.voltcanary.device.config;

import com.voltcanary.common.security.BearerUserIdentity;
import com.voltcanary.common.security.JwtAccessTokenService;
import com.voltcanary.device.settings.DeviceJwtProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AccessTokenConfiguration {

    @Bean
    BearerUserIdentity bearerUserIdentity(DeviceJwtProperties properties) {
        return new BearerUserIdentity(
            new JwtAccessTokenService(
                properties.getKeyId(),
                properties.getPublicKeys(),
                properties.getIssuer(),
                properties.getAudience()
            )
        );
    }
}
