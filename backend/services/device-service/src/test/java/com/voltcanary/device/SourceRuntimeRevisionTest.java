package com.voltcanary.device;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.DataSource;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SourceRuntimeRevisionTest {

    @Test
    void revisionsRemainPersistableAndStrictlyIncreaseEvenWhenClockMovesBackwards() {
        var source = new DataSource();
        var now = Instant.parse("2026-11-24T00:00:00.123456789Z");
        source.advanceRuntimeVersion(now);
        long previous = source.runtimeConfigVersion();
        source.advanceRuntimeVersion(now.minusSeconds(1));
        assertThat(source.runtimeConfigVersion()).isGreaterThan(previous);
        assertThat(source.getUpdatedAt().getNano() % 1_000).isZero();
    }

    @Test
    void everyOwnerMustBeActiveAndRevocationRemainsStrongerThanDisable() {
        var source = new DataSource();
        source.setEnabled(true);
        source.setStatus(SourceStatus.ACTIVE);
        for (var account : AccountStatus.values()) {
            for (var device : DeviceStatus.values()) {
                assertThat(source.runtimeStatus(account, device)).isEqualTo(
                    account == AccountStatus.ACTIVE && device == DeviceStatus.ACTIVE
                        ? SourceStatus.ACTIVE
                        : SourceStatus.DISABLED
                );
            }
        }
        source.setStatus(SourceStatus.REVOKED);
        assertThat(source.runtimeStatus(AccountStatus.DISABLED, DeviceStatus.DISABLED)).isEqualTo(
            SourceStatus.REVOKED
        );
    }
}
