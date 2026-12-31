package com.voltcanary.gateway.config;

import com.voltcanary.common.security.JwtAccessTokenService;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayRuntimeConfiguration {

    @Bean
    public Clock gatewayClock() {
        return Clock.systemUTC();
    }

    /** Holds only public keys: the gateway checks tokens and never creates them. */
    @Bean
    public JwtAccessTokenService accessTokenService(GatewayJwtProperties properties) {
        return new JwtAccessTokenService(
            properties.getKeyId(),
            properties.getPublicKeys(),
            properties.getIssuer(),
            properties.getAudience()
        );
    }
}
