package com.voltcanary.device.configurable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.voltcanary.device.configurable.domain.NativeAccessPolicy;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import org.junit.jupiter.api.Test;

class NativeAccessPolicyContractTest {

    private static final String EXPECTED_CANONICAL =
        "{\"actions\":[\"INSERT\",\"READ\",\"UPDATE\"],\"readFieldIds\":[\"00000000-0000-0000-0000-000000000001\",\"00000000-0000-0000-0000-000000000002\"],\"rows\":{\"mode\":\"ALL\",\"recordIds\":[]},\"writeFieldIds\":[\"00000000-0000-0000-0000-000000000001\"]}";
    private static final String EXPECTED_DIGEST =
        "b8bfc978280e11ad6c5752cf00d8818136d83e1f9e1319a262ce69d1dda1db57";

    @Test
    void typedActionsKeepCanonicalOrderingAndScopeConstraints() throws Exception {
        var input = NativeFixtures.MAPPER.readTree(EXPECTED_CANONICAL);
        ((com.fasterxml.jackson.databind.node.ObjectNode) input)
            .putArray("actions")
            .add("UPDATE")
            .add("READ")
            .add("INSERT");
        var policy = NativeAccessPolicy.parse(input);
        assertEquals(EXPECTED_CANONICAL, VclCanonical.encode(policy.json()));
        assertEquals(EXPECTED_DIGEST, VclCanonical.sha256(VclCanonical.encode(policy.json())));
        assertEquals(policy, NativeAccessPolicy.parse(policy.json()));
        ((com.fasterxml.jackson.databind.node.ObjectNode) input.path("rows")).put("mode", "IDS");
        assertThrows(VclException.class, () -> NativeAccessPolicy.parse(input));
    }

    @Test
    void foreignAndDuplicateActionsAndModesFailAdmission() throws Exception {
        for (String action : new String[] { "READ_ALL", "read", "ACTIVE" }) {
            var input =
                (com.fasterxml.jackson.databind.node.ObjectNode) NativeFixtures.MAPPER.readTree(
                    EXPECTED_CANONICAL
                );
            input.putArray("actions").add("READ").add(action);
            assertThrows(VclException.class, () -> NativeAccessPolicy.parse(input));
        }
        var input = (com.fasterxml.jackson.databind.node.ObjectNode) NativeFixtures.MAPPER.readTree(
            EXPECTED_CANONICAL
        );
        input.putArray("actions").add("READ").add("READ");
        assertThrows(VclException.class, () -> NativeAccessPolicy.parse(input));
        input.putArray("actions").add("READ");
        ((com.fasterxml.jackson.databind.node.ObjectNode) input.path("rows")).put("mode", "ANY");
        assertThrows(VclException.class, () -> NativeAccessPolicy.parse(input));
    }
}
