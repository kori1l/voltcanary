package com.voltcanary.ingestion;

import com.voltcanary.common.web.ApplicationFailureHandler;
import com.voltcanary.common.web.CommercialClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@Import({ ApplicationFailureHandler.class, CommercialClient.class })
@EnableScheduling
@SpringBootApplication
public class IngestionServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(IngestionServiceApplication.class, args);
    }
}
