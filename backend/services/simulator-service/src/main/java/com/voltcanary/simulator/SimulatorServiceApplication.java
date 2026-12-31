package com.voltcanary.simulator;

import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UserIdentityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@Import({
    ApplicationFailureHandler.class,
    CommercialClient.class,
    UserIdentityConfiguration.class,
})
@SpringBootApplication
@EnableScheduling
public class SimulatorServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(SimulatorServiceApplication.class, args);
    }
}
