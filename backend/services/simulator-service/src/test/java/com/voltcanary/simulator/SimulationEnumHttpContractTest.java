package com.voltcanary.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.simulator.controller.SimulationController;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.domain.SimulationProtocol;
import com.voltcanary.simulator.dto.SaveSimulationConfigRequest;
import com.voltcanary.simulator.runner.SimulationRunManager;
import com.voltcanary.simulator.runner.SimulationRunQueries;
import com.voltcanary.simulator.service.SimulationProfileService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SimulationEnumHttpContractTest {

    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID DEVICE = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final String PATH = "/simulation/devices/" + DEVICE + "/config";
    private final ObjectMapper mapper = new ObjectMapper();
    private final SimulationProfileService profiles = mock(SimulationProfileService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
        new SimulationController(
            profiles,
            mock(SimulationRunManager.class),
            mock(SimulationRunQueries.class)
        )
    )
        .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
        .build();

    @ParameterizedTest
    @ValueSource(
        strings = { "0", "1", "true", "null", "[]", "{}", "\"0\"", "\"UNKNOWN\"", "\"http\"" }
    )
    void invalidProfileAndProtocolNeverReachPersistence(String invalid) throws Exception {
        for (String field : new String[] { "profile", "protocol" }) {
            var body = body();
            body.set(field, mapper.readTree(invalid));
            mvc.perform(
                put(PATH)
                    .header("X-User-Id", ACTOR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.toString())
            ).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(profiles);
    }

    @Test
    void namedValuesKeepTheCurrentRequestAndResponseWires() throws Exception {
        mvc.perform(
            put(PATH)
                .header("X-User-Id", ACTOR)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body().toString())
        ).andExpect(status().isOk());
        var request = ArgumentCaptor.forClass(SaveSimulationConfigRequest.class);
        verify(profiles).save(eq(ACTOR), eq(DEVICE), request.capture());
        assertEquals(SimulationProfile.FRIDGE, request.getValue().profile());
        assertEquals(SimulationProtocol.HTTP, request.getValue().protocol());
        assertEquals("FRIDGE", mapper.valueToTree(request.getValue().profile()).textValue());
        assertEquals("HTTP", mapper.valueToTree(request.getValue().protocol()).textValue());
    }

    private ObjectNode body() {
        return mapper
            .createObjectNode()
            .put("dataSourceId", "00000000-0000-0000-0000-000000000003")
            .put("name", "Typed simulator")
            .put("profile", "FRIDGE")
            .put("protocol", "HTTP")
            .put("yamlConfig", "schemaVersion: 1");
    }
}
