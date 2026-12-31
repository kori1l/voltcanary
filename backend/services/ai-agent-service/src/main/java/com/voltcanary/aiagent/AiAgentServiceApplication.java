package com.voltcanary.aiagent;

import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.OrganizationSelectionFilter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@Import({
    ApplicationFailureHandler.class,
    CommercialClient.class,
    OrganizationSelectionFilter.class,
})
@SpringBootApplication
@EnableScheduling
public class AiAgentServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiAgentServiceApplication.class, args);
    }
}
