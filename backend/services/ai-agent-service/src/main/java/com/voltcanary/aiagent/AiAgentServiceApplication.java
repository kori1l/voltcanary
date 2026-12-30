package com.voltcanary.aiagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@org.springframework.context.annotation.Import({
    com.voltcanary.common.web.OrganizationSelectionFilter.class,
    com.voltcanary.common.web.CommercialClient.class,
})
@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class AiAgentServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiAgentServiceApplication.class, args);
    }
}
