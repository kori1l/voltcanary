package com.voltcanary.analytics;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.config.MlLifecycleFilterConverter;
import com.voltcanary.analytics.controller.MlDatasetController;
import com.voltcanary.analytics.controller.MlModelRegistryController;
import com.voltcanary.analytics.controller.MlTrainingController;
import com.voltcanary.analytics.domain.MlLifecycleFilter;
import com.voltcanary.analytics.service.AnalyticsAccessService;
import com.voltcanary.analytics.service.MlDatasetService;
import com.voltcanary.analytics.service.MlExternalDatasetImportService;
import com.voltcanary.analytics.service.MlFeaturePipelineService;
import com.voltcanary.analytics.service.MlHorizonLabelGenerationService;
import com.voltcanary.analytics.service.MlModelRegistryService;
import com.voltcanary.analytics.service.MlTrainingService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MlLifecycleFilterHttpTest {

    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final List<String> ROUTES = List.of(
        "/analytics/ml/datasets",
        "/analytics/ml/training-runs",
        "/analytics/ml/models",
        "/analytics/ml/deployment-policies"
    );
    private final MlDatasetService datasets = mock(MlDatasetService.class);
    private final MlTrainingService training = mock(MlTrainingService.class);
    private final MlModelRegistryService registry = mock(MlModelRegistryService.class);
    private final AnalyticsAccessService access = mock(AnalyticsAccessService.class);

    private MockMvc mvc() {
        var conversion = new DefaultFormattingConversionService();
        conversion.addConverter(new MlLifecycleFilterConverter());
        return MockMvcBuilders.standaloneSetup(
            new MlDatasetController(
                datasets,
                mock(MlExternalDatasetImportService.class),
                mock(MlFeaturePipelineService.class),
                mock(MlHorizonLabelGenerationService.class),
                access,
                new ObjectMapper()
            ),
            new MlTrainingController(training, access),
            new MlModelRegistryController(registry, access)
        )
            .setConversionService(conversion)
            .build();
    }

    @Test
    void rejectsUnknownFiltersBeforeInvokingAnyInventoryService() throws Exception {
        var mvc = mvc();
        for (var route : ROUTES) {
            mvc.perform(
                get(route).header("X-Account-Id", ACCOUNT).param("statusFilter", "unknown")
            ).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(datasets, training, registry, access);
    }

    @Test
    void normalizesQueryValuesAndPassesTheEnumThroughAllControllers() throws Exception {
        var mvc = mvc();
        for (var route : ROUTES) {
            mvc.perform(
                get(route).header("X-Account-Id", ACCOUNT).param("statusFilter", " ArChIvEd ")
            ).andExpect(status().isOk());
        }
        verify(datasets).list(ACCOUNT, MlLifecycleFilter.ARCHIVED, 0, 100);
        verify(training).list(ACCOUNT, MlLifecycleFilter.ARCHIVED, 0, 100);
        verify(registry).listModels(ACCOUNT, MlLifecycleFilter.ARCHIVED);
        verify(registry).listPolicies(ACCOUNT, MlLifecycleFilter.ARCHIVED);
    }

    @Test
    void preservesDefaultAndCurrentQuerySelection() throws Exception {
        var mvc = mvc();
        mvc.perform(get("/analytics/ml/models").header("X-Account-Id", ACCOUNT)).andExpect(
            status().isOk()
        );
        mvc.perform(
            get("/analytics/ml/deployment-policies")
                .header("X-Account-Id", ACCOUNT)
                .param("statusFilter", "current")
        ).andExpect(status().isOk());
        verify(registry).listModels(ACCOUNT, MlLifecycleFilter.DEFAULT);
        verify(registry).listPolicies(ACCOUNT, MlLifecycleFilter.ACTIVE);
    }
}
