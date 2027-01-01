package com.voltcanary.device.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.domain.Location;
import com.voltcanary.device.dto.LocationRequest;
import com.voltcanary.device.dto.LocationResponse;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.LocationRepository;
import com.voltcanary.device.repository.RegistryQueries;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LocationService {

    private final RegistryQueries queries;
    private final LocationHierarchy hierarchy;
    private final AccountService accountService;
    private final LocationRepository locationRepository;
    private final DeviceRegistryEventPublisher eventPublisher;
    private final DeviceAuditService auditService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public LocationResponse create(AuthenticatedUser user, LocationRequest request) {
        Account account = accountService.currentAccount(user);
        Instant now = clock.instant();

        Snapshot previous = null;
        Location location = new Location();
        location.setId(UUID.randomUUID());
        location.setAccountId(account.getId());
        applyRequest(user, location, request);
        location.setCreatedAt(now);
        location.setUpdatedAt(now);

        Location saved = locationRepository.save(location);
        auditService.change(
            user,
            saved.getAccountId(),
            saved.getId(),
            Action.LOCATION_CHANGED,
            previous,
            Snapshot.related(saved.getParentId())
        );
        auditService.record(user, account.getId(), AuditedAction.LOCATION_CREATED, saved.getId());
        eventPublisher.publish(
            RegistryResource.LOCATION,
            RegistryAction.CREATED,
            account.getId(),
            null,
            saved.getId(),
            null
        );
        return toResponse(saved);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<LocationResponse> list(AuthenticatedUser user) {
        return list(user, null, null, null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<LocationResponse> list(
        AuthenticatedUser user,
        String search,
        Integer limit,
        Integer offset
    ) {
        Account account = accountService.currentAccount(user);
        return queries
            .locations(account.getId(), search, limit, offset)
            .stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public LocationResponse get(AuthenticatedUser user, UUID id) {
        return toResponse(findOwned(user, id));
    }

    @Transactional
    public LocationResponse update(AuthenticatedUser user, UUID id, LocationRequest request) {
        Location location = findOwned(user, id);
        var previous = Snapshot.related(location.getParentId());
        applyRequest(user, location, request);
        location.setUpdatedAt(clock.instant());
        Location saved = locationRepository.save(location);
        auditService.change(
            user,
            saved.getAccountId(),
            saved.getId(),
            Action.LOCATION_CHANGED,
            previous,
            Snapshot.related(saved.getParentId())
        );
        auditService.record(
            user,
            saved.getAccountId(),
            AuditedAction.LOCATION_UPDATED,
            saved.getId()
        );
        eventPublisher.publish(
            RegistryResource.LOCATION,
            RegistryAction.UPDATED,
            saved.getAccountId(),
            null,
            saved.getId(),
            null
        );
        return toResponse(saved);
    }

    @Transactional
    public void delete(AuthenticatedUser user, UUID id) {
        Location location = findOwned(user, id);
        auditService.change(
            user,
            location.getAccountId(),
            id,
            Action.LOCATION_CHANGED,
            Snapshot.related(location.getParentId()),
            null
        );
        locationRepository.delete(location);
        auditService.record(
            user,
            location.getAccountId(),
            AuditedAction.LOCATION_DELETED,
            location.getId()
        );
        eventPublisher.publish(
            RegistryResource.LOCATION,
            RegistryAction.DELETED,
            location.getAccountId(),
            null,
            location.getId(),
            null
        );
    }

    public Location findOwned(AuthenticatedUser user, UUID id) {
        Account account = accountService.currentAccount(user);
        return locationRepository
            .findByIdAndAccountId(id, account.getId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.LOCATION_NOT_FOUND));
    }

    private LocationResponse toResponse(Location location) {
        return new LocationResponse(
            location.getId(),
            location.getName(),
            location.getDescription(),
            location.getParentId(),
            location.getBuilding(),
            location.getFloor(),
            location.getRoom(),
            location.getZone(),
            fromTagsJson(location.getTagsJson())
        );
    }

    private String normalizeRequired(String value, String field) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            throw new InvalidRequestException(DeviceMessages.FIELD_REQUIRED, field);
        }
        return normalized;
    }

    private String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private void applyRequest(AuthenticatedUser user, Location location, LocationRequest request) {
        hierarchy.validate(location.getAccountId(), location.getId(), request.parentId());
        if (request.parentId() != null) {
            Location parent = findOwned(user, request.parentId());
            if (location.getId() != null && parent.getId().equals(location.getId())) {
                throw new InvalidRequestException(DeviceMessages.LOCATION_IS_ITS_OWN_PARENT);
            }
            location.setParentId(parent.getId());
        } else {
            location.setParentId(null);
        }
        location.setName(normalizeRequired(request.name(), "name"));
        location.setDescription(normalizeOptional(request.description()));
        location.setBuilding(normalizeOptional(request.building()));
        location.setFloor(normalizeOptional(request.floor()));
        location.setRoom(normalizeOptional(request.room()));
        location.setZone(normalizeOptional(request.zone()));
        location.setTagsJson(toTagsJson(request.tags()));
    }

    private String toTagsJson(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return "[]";
        }
        List<String> normalized = tags
            .stream()
            .map(this::normalizeOptional)
            .filter(tag -> tag != null)
            .distinct()
            .toList();
        try {
            return objectMapper.writeValueAsString(normalized);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid location tags");
        }
    }

    private List<String> fromTagsJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid persisted location tags", exception);
        }
    }
}
