package com.voltcanary.dashboard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Starts the whole service without a database: no request of this test reaches one. */
@SpringBootTest(
    properties = {
        "spring.flyway.enabled=false",
        "spring.datasource.url=jdbc:postgresql://database.invalid/dashboard",
        "app.dashboard.read.internal-service-token=test-only",
    }
)
@AutoConfigureMockMvc
class DashboardWiringTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void aRequestWithoutATokenGetsTheTypedErrorBody() throws Exception {
        mvc.perform(get("/dashboards"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
            .andExpect(jsonPath("$.path").value("/dashboards"));
    }
}
