package com.voltcanary.device.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.configurable.application.NativeImportWorkflows;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class NativeImportCapabilitiesTest {

    private static final String EXPECTED_CAPABILITIES = """
    {
      "profile": "native-import-2",
      "modes": ["ATOMIC_INSERT", "ATOMIC_UPSERT", "STAGED_REPLACE", "CHUNKED_UPSERT"],
      "formats": ["CSV", "JSONL"],
      "maxSourceBytes": 1048576,
      "maxPlanBytes": 16777216,
      "maxAtomicRows": 500,
      "maxReplacementRows": 500,
      "maxChunkedRows": 10000,
      "chunkRows": 100,
      "references": {"maxOwners": 32, "maxKeys": 2048, "cardinality": "EXACT_ONE", "owner": "NATIVE"}
    }
    """;

    @Test
    void sharedPoliciesAndEnumsPreserveTheAdvertisedJsonContract() throws Exception {
        var users = mock(AuthenticatedUserResolver.class);
        var controller = new NativeImportsController(users, mock(NativeImportWorkflows.class));
        var headers = new HttpHeaders();
        var mapper = new ObjectMapper();

        var response = mapper.valueToTree(controller.capabilities(headers));

        assertThat(response).isEqualTo(mapper.readTree(EXPECTED_CAPABILITIES));
        verify(users).resolve(headers);
    }
}
