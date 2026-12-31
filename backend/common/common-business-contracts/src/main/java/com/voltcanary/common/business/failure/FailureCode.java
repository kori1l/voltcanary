package com.voltcanary.common.business.failure;

/** Implemented by one enum per service, with a constant for every distinct failure. */
public interface FailureCode {
    String name();

    FailureKind kind();
}
