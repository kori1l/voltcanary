package com.voltcanary.analytics.config;

import com.voltcanary.common.web.JacksonRestClients;
import java.time.Duration;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    private static final Duration MAX_CONNECT_TIMEOUT = Duration.ofSeconds(5);

    @Bean
    @Primary
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder restClientBuilder() {
        return JacksonRestClients.builder();
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder telemetryRestClientBuilder(AnalyticsDownstreamProperties properties) {
        return bounded(properties.getTelemetryService().getTimeout());
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder deviceRestClientBuilder(AnalyticsDownstreamProperties properties) {
        return bounded(properties.getDeviceService().getTimeout());
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder alertRestClientBuilder(AnalyticsDownstreamProperties properties) {
        return bounded(properties.getAlertService().getTimeout());
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder mlRestClientBuilder(AnalyticsDownstreamProperties properties) {
        return bounded(
            properties.getMlService().getTimeout(),
            java.net.http.HttpClient.Version.HTTP_1_1
        );
    }

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    RestClient.Builder mlTrainingRestClientBuilder(AnalyticsDownstreamProperties properties) {
        return bounded(
            properties.getMlTrainingTimeout(),
            java.net.http.HttpClient.Version.HTTP_1_1
        );
    }

    private RestClient.Builder bounded(Duration timeout) {
        return bounded(timeout, java.net.http.HttpClient.Version.HTTP_2);
    }

    private RestClient.Builder bounded(Duration timeout, java.net.http.HttpClient.Version version) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Downstream timeout must be positive");
        }
        var factory = new JdkClientHttpRequestFactory(
            java.net.http.HttpClient.newBuilder()
                .version(version)
                .connectTimeout(
                    timeout.compareTo(MAX_CONNECT_TIMEOUT) > 0 ? MAX_CONNECT_TIMEOUT : timeout
                )
                .build()
        );
        factory.setReadTimeout(timeout);
        return JacksonRestClients.builder().requestFactory(factory);
    }
}
