package com.voltcanary.device.domain;

import com.voltcanary.device.i18n.DeviceMessages;

/**
 * A mistake that the caller can correct, with a text for that person. A plain
 * {@link IllegalArgumentException} is an internal check and its text is only for the log.
 */
public class InvalidRequestException extends IllegalArgumentException {

    private final DeviceMessages reason;
    private final transient Object[] arguments;

    public InvalidRequestException(DeviceMessages reason, Object... arguments) {
        this(null, reason, arguments);
    }

    public InvalidRequestException(Throwable cause, DeviceMessages reason, Object... arguments) {
        super(reason.english(arguments), cause);
        this.reason = reason;
        this.arguments = arguments.clone();
    }

    /** @return the text in the language of the current request */
    public String userText() {
        return reason.text(arguments);
    }
}
