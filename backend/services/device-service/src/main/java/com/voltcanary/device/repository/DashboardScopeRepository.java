package com.voltcanary.device.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.security.ResourceAuthorizationPolicy;
import com.voltcanary.device.domain.DashboardCadencePolicy;
import com.voltcanary.device.domain.DashboardScope;
import com.voltcanary.device.domain.DashboardScope.Cadence;
import com.voltcanary.device.domain.DashboardScope.ScopedDevice;
import com.voltcanary.device.domain.DashboardScope.ScopedLocation;
import com.voltcanary.device.domain.DashboardScopeSelection;
import com.voltcanary.device.domain.DeviceFailure;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class DashboardScopeRepository {

    private static final String SCOPED_DEVICES =
        " FROM devices d JOIN device_types t ON t.id=d.device_type_id LEFT JOIN locations l ON l.id=d.location_id AND l.account_id=d.account_id";

    /** The WHERE clause of one scope and its parameters, in the order of the placeholders. */
    private record Filter(String where, Object[] parameters) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final EnergyMeterRepository meters;
    private final Clock clock;

    /** @param permitted devices that a workspace decision allows; null when the user owns the account */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DashboardScope resolve(
        UUID accountId,
        DashboardScopeSelection request,
        Set<UUID> permitted
    ) {
        if (request.mode() == DashboardScopeMode.UNBOUND) {
            return new DashboardScope(0, 0, List.of(), List.of(), clock.instant());
        }
        long denied =
            permitted != null
                ? 0
                : deniedBindings(accountId, request.deviceIds(), "devices") +
                  deniedBindings(accountId, request.locationIds(), "locations");
        Set<UUID> locations = request.includeSubtree()
            ? subtree(accountId, request.locationIds())
            : request.locationIds();
        var filter = filter(accountId, request, locations, permitted);
        long count = requireBounded(filter);
        List<ScopedDevice> devices = devices(filter);
        Set<UUID> relevantLocations =
            permitted == null ? new HashSet<>(request.locationIds()) : new HashSet<>();
        devices
            .stream()
            .map(ScopedDevice::locationId)
            .filter(Objects::nonNull)
            .forEach(relevantLocations::add);
        return new DashboardScope(
            count,
            denied,
            withOperatingData(accountId, devices),
            locationMetadata(accountId, relevantLocations),
            clock.instant()
        );
    }

    private Filter filter(
        UUID accountId,
        DashboardScopeSelection request,
        Set<UUID> locations,
        Set<UUID> permitted
    ) {
        List<Object> parameters = new ArrayList<>(List.of(accountId));
        String where = " WHERE d.account_id=?";
        if (permitted != null) {
            if (permitted.isEmpty()) {
                where += " AND false";
            } else {
                where += " AND d.id IN (" + placeholders(permitted.size()) + ")";
                parameters.addAll(permitted);
            }
        }
        if (!request.deviceIds().isEmpty()) {
            where += " AND d.id IN (" + placeholders(request.deviceIds().size()) + ")";
            parameters.addAll(request.deviceIds());
        }
        if (!request.locationIds().isEmpty()) {
            if (locations.isEmpty()) {
                where += " AND false";
            } else {
                where += " AND d.location_id IN (" + placeholders(locations.size()) + ")";
                parameters.addAll(locations);
            }
        }
        if (!request.deviceTypes().isEmpty()) {
            where += " AND t.code IN (" + placeholders(request.deviceTypes().size()) + ")";
            parameters.addAll(request.deviceTypes());
        }
        if (!request.locationTags().isEmpty()) {
            where +=
                " AND jsonb_exists_any(coalesce(l.tags_json,'[]')::jsonb, ARRAY[" +
                placeholders(request.locationTags().size()) +
                "]::text[])";
            parameters.addAll(request.locationTags());
        }
        return new Filter(where, parameters.toArray());
    }

    private long requireBounded(Filter filter) {
        long count = jdbc.queryForObject(
            "SELECT count(*)" + SCOPED_DEVICES + filter.where(),
            Long.class,
            filter.parameters()
        );
        if (count > ResourceAuthorizationPolicy.MAX_DEVICES_PER_DECISION) {
            throw DeviceFailure.DASHBOARD_SCOPE_TOO_LARGE.because(
                "Scope exceeds " +
                    ResourceAuthorizationPolicy.MAX_DEVICES_PER_DECISION +
                    " devices; choose a narrower binding"
            );
        }
        return count;
    }

    private List<ScopedDevice> devices(Filter filter) {
        return jdbc.query(
            "SELECT d.id,d.name,t.code,d.location_id,d.status,d.updated_at" +
                SCOPED_DEVICES +
                filter.where() +
                " ORDER BY d.created_at,d.id",
            (row, index) ->
                new ScopedDevice(
                    row.getObject("id", UUID.class),
                    row.getString("name"),
                    row.getString("code"),
                    row.getObject("location_id", UUID.class),
                    DeviceStatus.valueOf(row.getString("status")),
                    Cadence.UNKNOWN,
                    row.getTimestamp("updated_at").toInstant(),
                    List.of()
                ),
            filter.parameters()
        );
    }

    private List<ScopedDevice> withOperatingData(UUID accountId, List<ScopedDevice> devices) {
        List<UUID> deviceIds = devices.stream().map(ScopedDevice::id).toList();
        Map<UUID, Cadence> cadences = cadences(deviceIds);
        var energyMeters = meters.definitions(accountId, deviceIds);
        return devices
            .stream()
            .map(device ->
                new ScopedDevice(
                    device.id(),
                    device.name(),
                    device.type(),
                    device.locationId(),
                    device.registrationStatus(),
                    cadences.getOrDefault(device.id(), Cadence.UNKNOWN),
                    device.updatedAt(),
                    energyMeters.getOrDefault(device.id(), List.of())
                )
            )
            .toList();
    }

    private long deniedBindings(UUID accountId, Set<UUID> ids, String table) {
        if (ids.isEmpty()) {
            return 0;
        }
        List<Object> args = new ArrayList<>(List.of(accountId));
        args.addAll(ids);
        long owned = jdbc.queryForObject(
            "SELECT count(*) FROM " +
                table +
                " WHERE account_id=? AND id IN (" +
                placeholders(ids.size()) +
                ")",
            Long.class,
            args.toArray()
        );
        return ids.size() - owned;
    }

    private Set<UUID> subtree(UUID accountId, Set<UUID> roots) {
        if (roots.isEmpty()) {
            return Set.of();
        }
        List<Object> args = new ArrayList<>(List.of(accountId));
        args.addAll(roots);
        args.add(accountId);
        return new HashSet<>(
            jdbc.query(
                """
                WITH RECURSIVE tree AS (
                  SELECT id FROM locations WHERE account_id=? AND id IN (
                """ +
                    placeholders(roots.size()) +
                    """
                    ) UNION SELECT l.id FROM locations l JOIN tree p ON l.parent_id=p.id WHERE l.account_id=?
                    ) SELECT id FROM tree
                    """,
                (row, index) -> row.getObject("id", UUID.class),
                args.toArray()
            )
        );
    }

    private List<ScopedLocation> locationMetadata(UUID accountId, Set<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Object> args = new ArrayList<>(List.of(accountId));
        args.addAll(ids);
        return jdbc.query(
            "SELECT id,name,parent_id,tags_json FROM locations WHERE account_id=? AND id IN (" +
                placeholders(ids.size()) +
                ") ORDER BY id",
            (row, index) ->
                new ScopedLocation(
                    row.getObject("id", UUID.class),
                    row.getString("name"),
                    row.getObject("parent_id", UUID.class),
                    tags(row.getString("tags_json"))
                ),
            args.toArray()
        );
    }

    private Map<UUID, Cadence> cadences(List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<Cadence>> sources = new HashMap<>();
        var arguments = new ArrayList<Object>();
        arguments.add(SourceStatus.ACTIVE.name());
        arguments.addAll(ids);
        jdbc.query(
            "SELECT device_id,type,adapter_config_json FROM data_sources WHERE enabled=true AND status=? AND device_id IN (" +
                placeholders(ids.size()) +
                ")",
            row -> {
                UUID id = row.getObject("device_id", UUID.class);
                DashboardFreshnessPolicy policy =
                    DataSourceType.valueOf(row.getString("type")) == DataSourceType.CSV
                        ? DashboardFreshnessPolicy.MANUAL
                        : DashboardFreshnessPolicy.PERIODIC;
                sources
                    .computeIfAbsent(id, unused -> new ArrayList<>())
                    .add(new Cadence(interval(row.getString("adapter_config_json")), policy));
            },
            arguments.toArray()
        );
        Map<UUID, Cadence> result = new HashMap<>();
        sources.forEach((id, entries) -> {
            DashboardFreshnessPolicy policy = entries
                .stream()
                .allMatch(entry -> entry.policy() == DashboardFreshnessPolicy.MANUAL)
                ? DashboardFreshnessPolicy.MANUAL
                : DashboardFreshnessPolicy.PERIODIC;
            Long seconds = entries
                .stream()
                .filter(entry -> entry.policy() == DashboardFreshnessPolicy.PERIODIC)
                .map(Cadence::seconds)
                .filter(Objects::nonNull)
                .min(Long::compareTo)
                .orElse(null);
            result.put(id, new Cadence(seconds, policy));
        });
        return result;
    }

    private Long interval(String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonNode config = mapper.readTree(json);
            for (String key : DashboardCadencePolicy.SECONDS_FIELDS) {
                if (config.path(key).isNumber()) {
                    long value = config.path(key).asLong();
                    if (
                        value >= DashboardCadencePolicy.MIN_INTERVAL_SECONDS &&
                        value <= DashboardCadencePolicy.MAX_INTERVAL.toSeconds()
                    ) {
                        return value;
                    }
                }
            }
            for (String key : DashboardCadencePolicy.MILLIS_FIELDS) {
                if (config.path(key).isNumber()) {
                    long value = config.path(key).asLong();
                    if (
                        value >= DashboardCadencePolicy.MIN_INTERVAL_MILLIS &&
                        value <= DashboardCadencePolicy.MAX_INTERVAL.toMillis()
                    ) {
                        return Math.ceilDiv(value, DashboardCadencePolicy.MILLIS_PER_SECOND);
                    }
                }
            }
        } catch (JsonProcessingException ignored) {
            // Malformed configuration is unknown cadence; never expose its content.
        }
        return null;
    }

    private List<String> tags(String json) {
        if (json == null) {
            return List.of();
        }
        try {
            return mapper.readerForListOf(String.class).readValue(json);
        } catch (JsonProcessingException ignored) {
            // Unreadable tags are no reason to hide the whole fleet.
            return List.of();
        }
    }

    private String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }
}
