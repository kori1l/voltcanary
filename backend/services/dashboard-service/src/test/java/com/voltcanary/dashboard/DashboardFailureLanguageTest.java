package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.dashboard.config.DashboardAsyncConfiguration;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.failure.DashboardFailureText;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.i18n.LocaleContextHolder;

class DashboardFailureLanguageTest {

    private static final String DETAIL = "Draft not found";

    @AfterEach
    void defaultLanguage() {
        LocaleContextHolder.resetLocaleContext();
    }

    @ParameterizedTest
    @EnumSource(DashboardFailureCode.class)
    void everyCodeIsExplainedInTheLanguageOfTheReader(DashboardFailureCode code) {
        var failure = new DashboardFailure(code, DETAIL);
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertThat(DashboardFailureText.of(failure)).isEqualTo(DETAIL);

        LocaleContextHolder.setLocale(Locale.GERMAN);
        assertThat(DashboardFailureText.of(failure)).isNotBlank().isNotEqualTo(DETAIL);
    }

    @Test
    void panelStreamKeepsTheLanguageOfItsRequest() throws Exception {
        var executor = new DashboardAsyncConfiguration().dashboardStreamExecutor();
        executor.initialize();
        try {
            var failure = new DashboardFailure(DashboardFailureCode.NOT_FOUND, DETAIL);
            LocaleContextHolder.setLocale(Locale.GERMAN);
            String expected = DashboardFailureText.of(failure);

            assertThat(
                executor.submit(() -> DashboardFailureText.of(failure)).get()
            ).isEqualTo(expected);
        } finally {
            executor.shutdown();
        }
    }
}
