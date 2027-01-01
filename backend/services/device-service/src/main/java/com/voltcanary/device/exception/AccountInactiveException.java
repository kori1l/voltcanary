package com.voltcanary.device.exception;

import com.voltcanary.device.i18n.DeviceMessages;

public class AccountInactiveException extends RuntimeException {

    private final DeviceMessages reason;

    public AccountInactiveException(DeviceMessages reason) {
        super(reason.english());
        this.reason = reason;
    }

    /** @return the text in the language of the current request */
    public String userText() {
        return reason.text();
    }
}
