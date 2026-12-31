package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.*;

import com.voltcanary.aiagent.service.CreationPeriod;
import com.voltcanary.common.test.LanguageFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;

class CreationPeriodTest {

    @Test
    void theLatestExplicitClarificationOverridesAnEarlierPeriod() {
        assertThat(
            CreationPeriod.explicitOrProposed(
                LanguageFixtures.text("ai-agent-service-ru-fixtures", "CreationPeriodTest.sample1"),
                null,
                List.of(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "CreationPeriodTest.sample2"
                    ),
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "CreationPeriodTest.sample3"
                    )
                )
            )
        ).isEqualTo("LAST_7_DAYS");
        assertThatThrownBy(() ->
            CreationPeriod.explicitOrProposed(
                LanguageFixtures.text("ai-agent-service-ru-fixtures", "CreationPeriodTest.sample4"),
                null,
                List.of(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "CreationPeriodTest.sample5"
                    )
                )
            )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void explicitSupportedWordsTakePrecedenceAndAmbiguousPeriodsAsk() {
        assertThat(
            CreationPeriod.explicitOrProposed(
                LanguageFixtures.text("ai-agent-service-ru-fixtures", "CreationPeriodTest.sample6"),
                "LAST_7_DAYS"
            )
        ).isEqualTo("LAST_24_HOURS");
        assertThat(
            CreationPeriod.explicitOrProposed(
                LanguageFixtures.text("ai-agent-service-ru-fixtures", "CreationPeriodTest.sample7"),
                null
            )
        ).isEqualTo("LAST_24_HOURS");
        assertThat(
            CreationPeriod.explicitOrProposed(
                LanguageFixtures.text("ai-agent-service-ru-fixtures", "CreationPeriodTest.sample8"),
                null
            )
        ).isEqualTo("LAST_6_HOURS");
        assertThat(CreationPeriod.explicitOrProposed("last 7 days", null)).isEqualTo("LAST_7_DAYS");
        assertThat(
            CreationPeriod.explicitOrProposed(
                LanguageFixtures.text("ai-agent-service-ru-fixtures", "CreationPeriodTest.sample9"),
                null
            )
        ).isNull();
        assertThatThrownBy(() ->
            CreationPeriod.explicitOrProposed(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "CreationPeriodTest.sample10"
                ),
                null
            )
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
