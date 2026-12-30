package com.voltcanary.device;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@org.springframework.context.annotation.Import(
    { com.voltcanary.common.web.UserIdentityConfiguration.class, com.voltcanary.common.web.OrganizationAudit.class }
)
@SpringBootApplication
@EnableScheduling
public class DeviceServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeviceServiceApplication.class, args);
    }
}
