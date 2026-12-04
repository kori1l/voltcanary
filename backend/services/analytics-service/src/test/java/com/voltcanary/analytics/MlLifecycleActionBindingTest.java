package com.voltcanary.analytics;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.voltcanary.analytics.config.MlLifecycleActionConverter;
import com.voltcanary.analytics.controller.MlLabelController;
import com.voltcanary.analytics.domain.MlLifecycleAction;
import com.voltcanary.analytics.dto.MlLifecycleImpactResponse;
import com.voltcanary.analytics.service.AnalyticsAccessService;
import com.voltcanary.analytics.service.MlLabelService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(MlLabelController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(MlLifecycleActionConverter.class)
class MlLifecycleActionBindingTest {

    private static final UUID ACCOUNT = UUID.fromString("c9bed035-3d06-4e1a-9f77-198c7b229005");
    private static final UUID LABEL = UUID.fromString("a5f5cae1-e3d7-4f4a-98cc-b2dac68735c9");
    private static final String IMPACT_PATH = "/analytics/ml/labels/" + LABEL + "/lifecycle-impact";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MlLabelService service;

    @MockitoBean
    private AnalyticsAccessService access;

    private void allowImpactRead() {
        when(service.impact(eq(ACCOUNT), eq(LABEL), any(MlLifecycleAction.class))).thenAnswer(
            call -> new MlLifecycleImpactResponse(call.getArgument(2), false, "Allowed", List.of())
        );
    }

    @Test
    void missingActionUsesDeleteAndPreservesLowercaseWireValue() throws Exception {
        allowImpactRead();
        mvc.perform(get(IMPACT_PATH).header("X-Account-Id", ACCOUNT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.action").value("delete"));
    }

    @Test
    void queryBindingPreservesSupportedCaseAndWhitespaceNormalization() throws Exception {
        allowImpactRead();
        mvc.perform(get(IMPACT_PATH).header("X-Account-Id", ACCOUNT).param("action", " ARCHIVE "))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.action").value("archive"));
    }

    @Test
    void unsupportedActionIsRejectedBeforeReadingOrChangingLifecycleState() throws Exception {
        mvc.perform(
            get(IMPACT_PATH).header("X-Account-Id", ACCOUNT).param("action", "purge")
        ).andExpect(status().isBadRequest());
        verifyNoInteractions(service, access);
    }
}
