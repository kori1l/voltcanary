package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.query.WidgetQueryDecoder;
import java.util.List;
import org.junit.jupiter.api.Test;

class DashboardScopeContractTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final WidgetQueryDecoder decoder = new WidgetQueryDecoder(mapper);

    @Test
    void absentBindingsAndPresentDynamicScopesKeepDistinctDefaults() {
        assertThat(decoder.scope(null).mode()).isEqualTo(DashboardScopeMode.ALL);
        assertThat(decoder.scope(mapper.createObjectNode()).mode()).isEqualTo(
            DashboardScopeMode.DYNAMIC
        );
        assertThat(decoder.scope(mapper.createObjectNode().putNull("mode")).mode()).isEqualTo(
            DashboardScopeMode.DYNAMIC
        );
        assertThat(
            decoder.scope(mapper.createObjectNode().put("mode", "UNBOUND")).mode()
        ).isEqualTo(DashboardScopeMode.UNBOUND);
    }

    @Test
    void invalidScalarsAndForeignModesCannotBecomeResourceSelections() {
        for (Object invalid : List.of(0, 1, true, "0", "UNKNOWN", "RELATIVE", "PERIODIC")) {
            var scope = mapper.createObjectNode().set("mode", mapper.valueToTree(invalid));
            assertThatThrownBy(() -> decoder.scope(scope)).isInstanceOf(DashboardFailure.class);
        }
        assertThatThrownBy(() ->
            decoder.scope(mapper.createObjectNode().put("mode", "FIXED"))
        ).isInstanceOf(DashboardFailure.class);
    }
}
