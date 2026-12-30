package com.voltcanary.dashboard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@org.springframework.context.annotation.Import({
    com.voltcanary.common.web.OrganizationSelectionFilter.class, com.voltcanary.common.web.OrganizationAudit.class
})
@SpringBootApplication
@ConfigurationPropertiesScan
public class DashboardServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DashboardServiceApplication.class, args);
    }
}
