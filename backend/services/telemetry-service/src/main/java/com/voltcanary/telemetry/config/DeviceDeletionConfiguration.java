package com.voltcanary.telemetry.config;

import com.voltcanary.common.web.DeviceDeletionAuthorization;
import com.voltcanary.common.web.JdbcDeviceFence;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class DeviceDeletionConfiguration {

    @Bean
    DeviceDeletionAuthorization deviceDeletionAuthorization(
        @Value("${DEVICE_SERVICE_URI:http://localhost:8082}") String devices,
        @Value("${INTERNAL_SERVICE_TOKEN}") String token
    ) {
        return new DeviceDeletionAuthorization(devices, token);
    }

    @Bean
    JdbcDeviceFence deviceFence(JdbcTemplate jdbc) {
        return new JdbcDeviceFence(jdbc);
    }
}
