package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureCode;
import com.voltcanary.common.business.failure.FailureKind;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;

class ApplicationFailureHandlerTest {

    private enum TestFailure implements FailureCode {
        ROW_MISSING;

        @Override
        public FailureKind kind() {
            return FailureKind.NOT_FOUND;
        }
    }

    @Test
    void answersLikeAnHttpExceptionWithTheSameStatusAndReason() throws Exception {
        var response = new MockHttpServletResponse();
        new ApplicationFailureHandler().handle(
            new ApplicationFailure(TestFailure.ROW_MISSING, "Row not found"),
            response
        );
        var http = new ResponseStatusException(
            org.springframework.http.HttpStatus.NOT_FOUND,
            "Row not found"
        );
        assertThat(response.getStatus()).isEqualTo(http.getStatusCode().value());
        assertThat(response.getErrorMessage()).isEqualTo(http.getReason());
    }

    @Test
    void everyKindHasItsOwnErrorStatus() {
        var statuses = Arrays.stream(FailureKind.values())
            .map(ApplicationFailureHandler::status)
            .toList();
        assertThat(statuses)
            .doesNotHaveDuplicates()
            .allMatch(status -> status.isError());
    }
}
