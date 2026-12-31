package com.voltcanary.device.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.metrics.DeviceOperationalMetrics;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class DeviceErrorLanguageTest {

    private static final String INTERNAL_REASON = "Stored progress is inconsistent";

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Failures())
        .setControllerAdvice(new DeviceExceptionHandler(mock(DeviceOperationalMetrics.class)))
        .build();

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        textBlock = """
        en | /missing    | 404 | not_found             | Device not found
        ru | /missing    | 404 | not_found             | Устройство не найдено.
        de | /missing    | 404 | not_found             | Device not found
        en | /inactive   | 403 | account_inactive      | Device account is disabled
        ru | /inactive   | 403 | account_inactive      | Аккаунт устройств отключён.
        en | /unsigned   | 401 | authentication_failed | Invalid access token
        ru | /unsigned   | 401 | authentication_failed | Недействительный токен доступа.
        en | /concurrent | 409 | concurrent_change     | Record changed. Reload it before retrying.
        ru | /concurrent | 409 | concurrent_change     | Запись изменилась. Загрузите её заново перед повтором.
        en | /too-long   | 400 | bad_request           | notes must be at most 2000 characters
        ru | /too-long   | 400 | bad_request           | Поле notes: не более 2000 символов.
        de | /too-long   | 400 | bad_request           | notes must be at most 2000 characters
        en | /internal   | 400 | bad_request           | The request is invalid. Check the values and try again.
        ru | /internal   | 400 | bad_request           | Запрос некорректен. Проверьте значения и повторите попытку.
        """
    )
    void answersInTheLanguageOfTheRequest(
        String language,
        String path,
        int status,
        String code,
        String message
    ) throws Exception {
        mvc.perform(get(path).header(HttpHeaders.ACCEPT_LANGUAGE, language))
            .andExpect(status().is(status))
            .andExpect(jsonPath("$.code").value(code))
            .andExpect(jsonPath("$.message").value(message));
    }

    @Test
    void keepsTheExceptionTextEnglishForTheLog() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("ru"));
        try {
            var failure = new InvalidRequestException(DeviceMessages.FIELD_REQUIRED, "name");

            assertThat(failure).hasMessage("name is required");
            assertThat(failure.userText()).isEqualTo("Поле name обязательно.");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @RestController
    static class Failures {

        @GetMapping("/missing")
        void missing() {
            throw new NotFoundException(DeviceMessages.DEVICE_NOT_FOUND);
        }

        @GetMapping("/inactive")
        void inactive() {
            throw new AccountInactiveException(DeviceMessages.DEVICE_ACCOUNT_DISABLED);
        }

        @GetMapping("/unsigned")
        void unsigned() {
            throw new AuthenticationFailedException(DeviceMessages.INVALID_ACCESS_TOKEN);
        }

        @GetMapping("/concurrent")
        void concurrent() {
            throw new OptimisticLockingFailureException("row version");
        }

        @GetMapping("/too-long")
        void tooLong() {
            throw new InvalidRequestException(DeviceMessages.FIELD_TOO_LONG, "notes", 2000);
        }

        @GetMapping("/internal")
        void internal() {
            throw new IllegalArgumentException(INTERNAL_REASON);
        }
    }
}
