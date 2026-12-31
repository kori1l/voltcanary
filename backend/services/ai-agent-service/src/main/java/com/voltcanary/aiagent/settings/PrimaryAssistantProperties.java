package com.voltcanary.aiagent.settings;

import java.util.Objects;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Explicit local cutover; old immutable reviews remain readable/executable in either mode. */
@Component
@ConfigurationProperties(prefix = "app.ai.orchestration")
@Getter
public class PrimaryAssistantProperties {

    @Setter
    private boolean enabled;

    @Setter
    private boolean nativeDataEnabled;

    private PrimaryExecutionProfile profile = PrimaryExecutionProfile.STANDARD;

    public void setProfile(PrimaryExecutionProfile profile) {
        this.profile = Objects.requireNonNull(profile);
    }
}
