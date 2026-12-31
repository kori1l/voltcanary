package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.vcl.VclException;
import java.sql.SQLException;
import lombok.extern.slf4j.Slf4j;

/** Turns a database failure into a VCL code and keeps the reason for operators. */
@Slf4j
final class StorageFailure {

    private StorageFailure() {}

    /** The SQL message can contain row values, so only its state and code are logged. */
    static VclException of(String code, SQLException cause) {
        log.warn(
            "vclStorageFailed code={} sqlState={} vendorCode={}",
            code,
            cause.getSQLState(),
            cause.getErrorCode()
        );
        var failure = new VclException(code, "");
        failure.initCause(cause);
        return failure;
    }
}
