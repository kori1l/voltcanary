package com.voltcanary.identity.config;

import com.voltcanary.common.security.JwtAccessTokenService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AccessTokenConfiguration {

    @Bean
    JwtAccessTokenService accessTokens(IdentityJwtProperties properties) {
        return new JwtAccessTokenService(
            properties.getKeyId(),
            properties.getPrivateKey(),
            properties.getPublicKeys(),
            properties.getIssuer(),
            properties.getAudience()
        );
    }
}
