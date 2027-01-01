package com.voltcanary.alert.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.domain.Persistable;

/** Suppressions are only added. Knowing that a row is new saves the read before each insert. */
@Entity
@Table(name = "alert_suppressions")
@Getter
@Setter
public class AlertSuppression implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "device_id", nullable = false)
    private UUID deviceId;

    @Column(name = "alert_id")
    private UUID alertId;

    @Column(name = "source_event_id")
    private UUID sourceEventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_event_type", nullable = false)
    private SuppressedEventType sourceEventType;

    @Column(name = "maintenance_window_id", nullable = false)
    private UUID maintenanceWindowId;

    @Column(name = "maintenance_window_version", nullable = false)
    private long maintenanceWindowVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "suppression_reason", nullable = false)
    private SuppressionReason suppressionReason;

    @Column(name = "event_time", nullable = false)
    private Instant eventTime;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean stored;

    @Override
    public boolean isNew() {
        return !stored;
    }

    @PostLoad
    @PostPersist
    void markStored() {
        stored = true;
    }
}
