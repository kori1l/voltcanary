package com.voltcanary.alert.configurable.domain;

import java.time.Duration;

public final class RuleReservationLimits {

    public static final int MAX_ACTIVE_RESERVATIONS = 100;
    public static final Duration RESERVATION_TTL = Duration.ofMinutes(15);

    private RuleReservationLimits() {}
}
