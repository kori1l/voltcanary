package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.Meter;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties("app.commercial")
@Getter
@Setter
public class CommercialPolicy {

    private int trialDays = 14;
    private long trialPriceMicros = 0;
    private Duration reservationLifetime = Duration.ofMinutes(10);
    private Duration demoLifetime = Duration.ofDays(1);

    private long providerWarningMicros = 800_000;
    private String operatorToken;
    private Map<Meter, Long> trial = new EnumMap<>(Meter.class);
    private Map<Meter, Long> global = new EnumMap<>(Meter.class);
}
