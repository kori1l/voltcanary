package com.voltcanary.device;

import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.UserIdentityConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@Import({
    ApplicationFailureHandler.class,
    OrganizationAudit.class,
    UserIdentityConfiguration.class,
})
@SpringBootApplication
@EnableScheduling
public class DeviceServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeviceServiceApplication.class, args);
    }
}
