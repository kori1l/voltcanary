package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.CompilationBundle;
import com.voltcanary.analytics.vcl.CompilationBundleStore;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleDeploymentPolicy;
import com.voltcanary.analytics.vcl.RuleDeploymentState;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

/** Durable deployment identities. Activation requires a fresh owner check; this is not a worker or effect port. */
@Component
public final class JdbcRuleDeployments {

    private static final String STORAGE_UNAVAILABLE = "DEPLOYMENT_STORAGE_UNAVAILABLE";
    private static final String UNIQUE_VIOLATION = "23505";
    private static final int MAX_PAGE_SIZE = 128;
    private static final int MAX_PAGE_OFFSET = 1_000_000;

    @FunctionalInterface
    public interface FreshAuthority {
        void verify(RuleDeployment deployment);
    }

    @FunctionalInterface
    public interface CutoverAuthority {
        void verify(
            RuleDeployment previous,
            RuleDeployment next,
            RuleDeployment.CutoverStart start
        );
    }

    private final DataSource source;
    private final DeployedRuleBundles bundles;

    public JdbcRuleDeployments(DataSource source, CompilationBundleStore bundles) {
        this.source = Objects.requireNonNull(source);
        this.bundles = new DeployedRuleBundles(bundles);
    }

    public RuleDeployment stage(UUID actor, CompilationBundle bundle, UUID epoch) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(bundle);
        Objects.requireNonNull(epoch);
        var identity = bundles.requireStored(bundle);
        var candidate = new RuleDeployment(
            actor,
            bundle.accountId(),
            identity.rule(),
            epoch,
            bundle.id(),
            bundle.digest(),
            identity.grant(),
            RuleDeploymentState.STAGED,
            0
        );
        try (var connection = source.getConnection()) {
            require(connection.getAutoCommit(), "DEPLOYMENT_AUTOCOMMIT_REQUIRED");
            try (
                var insert = connection.prepareStatement(
                    """
                    INSERT INTO vcl_rule_deployments(account_id,rule_id,deployment_epoch,bundle_id,bundle_digest,grant_id,actor_id,state)
                    VALUES(?,?,?,?,?,?,?,'STAGED')
                    """
                )
            ) {
                insert.setObject(1, candidate.account());
                insert.setObject(2, candidate.rule());
                insert.setObject(3, candidate.epoch());
                insert.setObject(4, candidate.bundle());
                insert.setString(5, candidate.bundleDigest());
                insert.setObject(6, candidate.grant());
                insert.setObject(7, candidate.actor());
                insert.executeUpdate();
                return candidate;
            }
        } catch (SQLException error) {
            if (!UNIQUE_VIOLATION.equals(error.getSQLState())) {
                throw storageFailure(error);
            }
        }
        var existing = find(candidate.account(), candidate.epoch()).orElseThrow(() ->
            invalid(STORAGE_UNAVAILABLE)
        );
        require(existing.sameIdentity(candidate), "DEPLOYMENT_EPOCH_REUSED");
        return existing;
    }

    /** A caller must perform fresh owner/grant/bundle admission inside the locked transaction. */
    public RuleDeployment activate(UUID account, UUID epoch, FreshAuthority authority) {
        Objects.requireNonNull(authority);
        return transaction(connection -> {
            var current = RuleDeploymentRows.locked(connection, account, epoch);
            RuleDeploymentPolicy.requireActivation(current.state());
            bundles.verified(current);
            authority.verify(current);
            if (current.state() == RuleDeploymentState.ACTIVE) {
                return current;
            }
            try (
                var update = connection.prepareStatement(
                    """
                    UPDATE vcl_rule_deployments SET state='ACTIVE',active_slot=1,revision=revision+1,
                    changed_at=CURRENT_TIMESTAMP WHERE account_id=? AND deployment_epoch=? AND revision=?
                    """
                )
            ) {
                update.setObject(1, account);
                update.setObject(2, epoch);
                update.setLong(3, current.revision());
                require(update.executeUpdate() == 1, "DEPLOYMENT_REVISION_CHANGED");
            }
            return current.changedTo(RuleDeploymentState.ACTIVE);
        });
    }

    public RuleDeployment revoke(UUID account, UUID epoch) {
        return transaction(connection -> {
            var current = RuleDeploymentRows.locked(connection, account, epoch);
            if (
                current.state() == RuleDeploymentState.REVOKED ||
                current.state() == RuleDeploymentState.PAUSED
            ) {
                return current;
            }
            try (
                var update = connection.prepareStatement(
                    """
                    UPDATE vcl_rule_deployments SET state='REVOKED',active_slot=NULL,drain_before=NULL,revision=revision+1,
                    changed_at=CURRENT_TIMESTAMP WHERE account_id=? AND deployment_epoch=? AND revision=?
                    """
                )
            ) {
                update.setObject(1, account);
                update.setObject(2, epoch);
                update.setLong(3, current.revision());
                require(update.executeUpdate() == 1, "DEPLOYMENT_REVISION_CHANGED");
            }
            return current.changedTo(RuleDeploymentState.REVOKED);
        });
    }

    /** A confirmed owner pause stops the logical rule, including draining and pending epochs. */
    RuleDeployment pause(UUID account, UUID epoch, FreshAuthority authority) {
        Objects.requireNonNull(authority);
        return transaction(connection -> {
            var current = RuleDeploymentRows.locked(connection, account, epoch);
            require(
                current.state() == RuleDeploymentState.ACTIVE ||
                    current.state() == RuleDeploymentState.PAUSED,
                "DEPLOYMENT_CHANGED"
            );
            bundles.verified(current);
            authority.verify(current);
            if (current.state() == RuleDeploymentState.ACTIVE) {
                try (
                    var update = JdbcKeyedStateStore.prepare(
                        connection,
                        """
                        UPDATE vcl_rule_deployments SET state='REVOKED',active_slot=NULL,drain_before=NULL,
                            paused_at=?,revision=revision+1,changed_at=CURRENT_TIMESTAMP
                        WHERE account_id=? AND rule_id=? AND (state='ACTIVE' OR
                            (state='STAGED' AND (drain_before IS NOT NULL OR starts_at IS NOT NULL)))
                        """
                    )
                ) {
                    update.setObject(
                        1,
                        JdbcKeyedStateStore.now(connection).atOffset(ZoneOffset.UTC)
                    );
                    update.setObject(2, account);
                    update.setObject(3, current.rule());
                    require(update.executeUpdate() > 0, "DEPLOYMENT_CHANGED");
                }
            }
            return RuleDeploymentRows.locked(connection, account, epoch);
        });
    }

    /** Persist the evaluator-owned ACK once the exact epoch has been prepared for execution. */
    void acknowledgeEvaluatorReadiness(RuleDeployment expected, EvaluatorReadiness readiness) {
        transaction(connection -> {
            var current = RuleDeploymentRows.locked(
                connection,
                expected.account(),
                expected.epoch()
            );
            require(expected.equals(current), "DEPLOYMENT_CHANGED");
            require(
                current.bundleDigest().equals(readiness.bundleDigest()),
                "DEPLOYMENT_BUNDLE_CHANGED"
            );
            bundles.verified(current);
            EvaluatorReadiness.acknowledge(connection, current, readiness);
            return current;
        });
    }

    /** Stage or finish a reviewed slot transfer. Only finishing can move the active slot. */
    RuleDeployment cutover(
        UUID account,
        UUID nextEpoch,
        RuleDeployment.CutoverStart start,
        RuleStartCheckpointRecipe recipe,
        CutoverAuthority authority,
        boolean finish
    ) {
        Objects.requireNonNull(authority);
        var cutover = new JdbcRuleCutover(bundles, authority, start, recipe);
        return transaction(connection -> {
            try {
                return cutover.run(connection, account, nextEpoch, finish);
            } catch (SQLException error) {
                if (UNIQUE_VIOLATION.equals(error.getSQLState())) {
                    throw invalid("DEPLOYMENT_ACTIVE_SLOT_TAKEN");
                }
                throw error;
            }
        });
    }

    RuleStartCheckpointRecipe readStartRecipe(UUID account, UUID epoch) {
        try (var connection = source.getConnection()) {
            return JdbcRuleCutover.readStartRecipe(connection, account, epoch);
        } catch (SQLException error) {
            throw storageFailure(error);
        }
    }

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    private <T> T transaction(Work<T> work) {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            }
        } catch (SQLException error) {
            throw storageFailure(error);
        }
    }

    public Optional<RuleDeployment> find(UUID account, UUID epoch) {
        try (var connection = source.getConnection()) {
            var deployment = RuleDeploymentPages.find(connection, account, epoch);
            deployment.ifPresent(bundles::verified);
            return deployment;
        } catch (SQLException error) {
            throw storageFailure(error);
        }
    }

    List<RuleDeployment> pendingEvaluatorReadiness(int limit, int offset) {
        requirePage(limit, offset);
        try (var connection = source.getConnection()) {
            return RuleDeploymentPages.withoutReadiness(connection, limit, offset);
        } catch (SQLException error) {
            throw storageFailure(error);
        }
    }

    /** Discovery is a candidate list, never authorization to execute. */
    public List<RuleDeployment> active(int limit) {
        return activePage(limit, 0);
    }

    /** Bounded ordered page; callers restart at zero after the last page. */
    public List<RuleDeployment> activePage(int limit, int offset) {
        return page(limit, offset, false, false);
    }

    List<RuleDeployment> executablePage(int limit, int offset) {
        return page(limit, offset, true, false);
    }

    List<RuleDeployment> journalPage(int limit, int offset) {
        return page(limit, offset, true, true);
    }

    private List<RuleDeployment> page(
        int limit,
        int offset,
        boolean includeDraining,
        boolean requireSessionTimer
    ) {
        requirePage(limit, offset);
        try (var connection = source.getConnection()) {
            var deployments = RuleDeploymentPages.page(
                connection,
                limit,
                offset,
                includeDraining,
                requireSessionTimer
            );
            deployments.forEach(bundles::verified);
            return deployments;
        } catch (SQLException error) {
            throw storageFailure(error);
        }
    }

    CompilationBundle bundle(RuleDeployment deployment) {
        return bundles.bundle(deployment);
    }

    CompilationBundle storedBundle(RuleDeployment deployment) {
        return bundles.storedBundle(deployment);
    }

    private static void requirePage(int limit, int offset) {
        require(
            limit >= 1 && limit <= MAX_PAGE_SIZE && offset >= 0 && offset <= MAX_PAGE_OFFSET,
            "DEPLOYMENT_SCAN_LIMIT"
        );
    }

    private static void require(boolean valid, String code) {
        if (!valid) {
            throw invalid(code);
        }
    }

    private static VclException storageFailure(SQLException cause) {
        return StorageFailure.of(STORAGE_UNAVAILABLE, cause);
    }

    private static VclException invalid(String code) {
        return new VclException(code, "");
    }
}
