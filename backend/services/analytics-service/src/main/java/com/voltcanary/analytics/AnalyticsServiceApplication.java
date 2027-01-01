package com.voltcanary.analytics;

import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.common.web.UserIdentityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@Import({ ApplicationFailureHandler.class, UserIdentityConfiguration.class })
@EnableAsync
@EnableScheduling
@SpringBootApplication
public class AnalyticsServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AnalyticsServiceApplication.class, args);
    }
}
