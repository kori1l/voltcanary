package com.voltcanary.dashboard;

import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.OrganizationSelectionFilter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Import;

@Import({
    ApplicationFailureHandler.class,
    OrganizationAudit.class,
    OrganizationSelectionFilter.class,
})
@SpringBootApplication
@ConfigurationPropertiesScan
public class DashboardServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DashboardServiceApplication.class, args);
    }
}
