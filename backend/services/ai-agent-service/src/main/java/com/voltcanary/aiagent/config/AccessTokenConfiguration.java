package com.voltcanary.aiagent.config;

import com.voltcanary.aiagent.settings.AiAgentJwtProperties;
import com.voltcanary.common.security.JwtAccessTokenService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AccessTokenConfiguration {

    @Bean
    JwtAccessTokenService accessTokens(AiAgentJwtProperties properties) {
        return new JwtAccessTokenService(
            properties.getKeyId(),
            properties.getPublicKeys(),
            properties.getIssuer(),
            properties.getAudience()
        );
    }
}
