package com.voltcanary.device.configurable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.voltcanary.device.configurable.adapter.JdbcNativeRowQueries;
import com.voltcanary.device.configurable.domain.NativeQueryProfile;
import com.voltcanary.vcl.VclScalarMethod;
import com.voltcanary.vcl.VclType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NativeQueryProfileContractTest {

    @Test
    void metadataRetainsExactSqlSubsetAndOrderedWireProfile() {
        var metadata = JdbcNativeRowQueries.capabilities();
        var methods = new ArrayList<String>();
        metadata.path("methods").forEach(value -> methods.add(value.asText()));
        assertEquals(
            List.of("eq", "ne", "lt", "le", "gt", "ge", "and", "or", "not", "is_null", "is_known"),
            methods
        );
        assertEquals("native-live-sql-1", metadata.path("profile").asText());
        assertEquals("SYSTEM_RECORD_ID", metadata.path("order").asText());
        assertFalse(metadata.path("referenceConstants").booleanValue());
        assertFalse(NativeQueryProfile.METHODS.contains(VclScalarMethod.TEXT_PREFIX));
        assertFalse(NativeQueryProfile.METHODS.contains(VclScalarMethod.INSIDE));
        assertFalse(NativeQueryProfile.supportsField(VclType.Kind.POINT));
        assertFalse(NativeQueryProfile.supportsField(VclType.Kind.INTERVAL));
    }
}
