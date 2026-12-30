package com.voltcanary.device.workspace;

import com.voltcanary.device.workspace.OrganizationUnitRepository.Unit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class OrganizationUnits {

    private static final long INITIAL_REVISION = 1L;

    public record Edit(String name, UUID parentId, UUID locationId, Long expectedRevision) {}

    private final OrganizationAccounts organizations;
    private final OrganizationUnitRepository units;
    private final ResourceGrantRepository resources;

    @Transactional(readOnly = true)
    public List<Unit> list(UUID actor, UUID workspace) {
        return units.list(managedAccount(actor, workspace, false));
    }

    @Transactional
    public Unit save(UUID actor, UUID workspace, UUID id, Edit edit) {
        UUID account = managedAccount(actor, workspace, true);
        if (edit.name() == null || edit.name().isBlank() ||
            edit.name().length() > OrganizationAccounts.MAX_NAME_LENGTH ||
            (id == null) != (edit.expectedRevision() == null)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
        }
        Map<UUID, Unit> tree = units.list(account).stream()
            .collect(Collectors.toMap(Unit::id, Function.identity()));
        if (id != null && !tree.containsKey(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (id != null && tree.get(id).revision() != edit.expectedRevision()) conflict();
        var visited = new HashSet<UUID>();
        if (id != null) visited.add(id);
        UUID parent = edit.parentId();
        while (parent != null) {
            if (!visited.add(parent)) conflict();
            Unit ancestor = tree.get(parent);
            if (ancestor == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
            parent = ancestor.parentId();
        }
        if (edit.locationId() != null && !units.lockLocation(account, edit.locationId())) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
        }
        Unit result = new Unit(
            id == null ? UUID.randomUUID() : id,
            edit.name().strip(),
            edit.parentId(),
            edit.locationId(),
            id == null ? INITIAL_REVISION : edit.expectedRevision() + ResourceGrantPolicy.REVISION_INCREMENT
        );
        if (id == null) {
            units.insert(workspace, account, result);
        } else if (!units.update(account, result, edit.expectedRevision())) {
            conflict();
        }
        resources.changed(workspace, account, actor,
            id == null ? ResourceAuditAction.UNIT_CREATED : ResourceAuditAction.UNIT_UPDATED, result.id());
        return result;
    }

    @Transactional
    public void delete(UUID actor, UUID workspace, UUID id, long revision) {
        UUID account = managedAccount(actor, workspace, true);
        if (units.list(account).stream().anyMatch(unit -> id.equals(unit.parentId()))) conflict();
        if (!units.delete(account, id, revision)) conflict();
        resources.changed(workspace, account, actor, ResourceAuditAction.UNIT_DELETED, id);
    }

    private UUID managedAccount(UUID actor, UUID workspace, boolean lock) {
        var binding = organizations.current(actor, workspace);
        if (!binding.membership().role().canManage()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        // Serialize graph edits before reading ancestry, including edits of different siblings.
        if (lock && resources.version(workspace, binding.accountId(), true) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return binding.accountId();
    }

    private static void conflict() {
        throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
}
