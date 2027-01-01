package com.voltcanary.dashboard.config;

import com.voltcanary.common.security.JwtAccessTokenService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AccessTokenConfiguration {

    @Bean
    JwtAccessTokenService accessTokens(DashboardJwtProperties properties) {
        return new JwtAccessTokenService(
            properties.keyId(),
            properties.publicKeys(),
            properties.issuer(),
            properties.audience()
        );
    }
}
