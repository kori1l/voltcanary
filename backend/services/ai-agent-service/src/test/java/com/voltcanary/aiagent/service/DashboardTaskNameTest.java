package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.test.LanguageFixtures;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DashboardTaskNameTest {

    @Test
    void standaloneRenameUsesCurrentCommandEvenWithAnExistingReview() {
        assertThat(
            DashboardTaskName.standaloneCommand(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskNameTest.sample1"
                )
            )
        ).isEqualTo(
            LanguageFixtures.text("ai-agent-service-ru-fixtures", "DashboardTaskNameTest.sample2")
        );
        assertThat(
            DashboardTaskName.standaloneCommand(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskNameTest.sample3"
                )
            )
        ).isNull();
    }

    @Test
    void initialQuotedDashboardNameIsAKnownFactBeforeTheOperationModelRuns() {
        assertThat(
            DashboardTaskName.explicit(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskNameTest.sample4"
                ),
                Map.of()
            )
        ).isEqualTo(
            LanguageFixtures.text("ai-agent-service-ru-fixtures", "DashboardTaskNameTest.sample5")
        );
        assertThat(
            DashboardTaskName.explicit("Create dashboard \"My tram\" with a map", Map.of())
        ).isEqualTo("My tram");
        assertThat(
            DashboardTaskName.explicit(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskNameTest.sample6"
                ),
                Map.of()
            )
        ).isEqualTo(
            LanguageFixtures.text("ai-agent-service-ru-fixtures", "DashboardTaskNameTest.sample7")
        );
        assertThat(
            DashboardTaskName.explicit(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskNameTest.sample8"
                ),
                Map.of()
            )
        ).isNull();
        assertThat(
            DashboardTaskName.explicit(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskNameTest.sample9"
                ),
                Map.of("previousDashboardIntent", Map.of())
            )
        ).isNull();
    }
}
