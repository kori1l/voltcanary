package com.voltcanary.analytics.vcl.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class StorageFailureTest {

    @Test
    void keepsTheCauseAndLogsNoRowValues(CapturedOutput output) {
        var cause = new SQLException("Key (account)=(private value) already exists", "40001", 7);

        var failure = StorageFailure.of("KEY_STORAGE_UNAVAILABLE", cause);

        assertThat(failure.code()).isEqualTo("KEY_STORAGE_UNAVAILABLE");
        assertThat(failure).hasCause(cause);
        assertThat(output).contains("sqlState=40001", "vendorCode=7");
        assertThat(output).doesNotContain("private value");
    }
}
