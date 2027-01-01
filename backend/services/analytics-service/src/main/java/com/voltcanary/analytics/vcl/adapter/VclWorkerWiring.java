package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.common.web.VclWorkerIdentityProperties;
import com.voltcanary.vcl.VclCompiler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** The diagnostic scheduler remains opt-in; owner adapters can be reused by later worker stages. */
@Configuration
public class VclWorkerWiring {

    @Bean
    @ConditionalOnProperty(prefix = "app.vcl.worker", name = "enabled", havingValue = "true")
    WorkerPausedWindows workerPausedWindows(
        JdbcKeyedStateStore store,
        JdbcRuleDeployments deployments
    ) {
        return new WorkerPausedWindows(store, deployments);
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.vcl.worker", name = "enabled", havingValue = "true")
    WorkerJournalWindowOpening workerJournalWindowOpening(
        JdbcKeyedStateStore store,
        WorkerRuleCompilationSnapshots snapshots,
        VclCompiler compiler
    ) {
        return new WorkerJournalWindowOpening(store, snapshots, compiler);
    }

    @Bean
    @ConditionalOnProperty(
        prefix = "app.vcl.worker",
        name = "alert-effects-enabled",
        havingValue = "true"
    )
    WorkerWindowAlertDelivery workerWindowAlertDelivery(
        JdbcKeyedStateStore store,
        JdbcRuleDeployments deployments,
        RestClient.Builder builder,
        AnalyticsDownstreamProperties downstream,
        VclWorkerIdentityProperties identity
    ) {
        return new WorkerWindowAlertDelivery(store, deployments, builder, downstream, identity);
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.vcl.worker", name = "enabled", havingValue = "true")
    WorkerEvaluatorReadiness workerEvaluatorReadiness(
        WorkerStartCheckpoints checkpoints,
        VclCompiler compiler
    ) {
        return new WorkerEvaluatorReadiness(checkpoints, compiler);
    }

    @Bean
    WorkerDeploymentAdmission workerDeploymentAdmission(
        JdbcRuleDeployments deployments,
        WorkerGrantReads grants,
        WorkerPolicyReads policies,
        WorkerSourceCaptureReads owners
    ) {
        return new WorkerDeploymentAdmission(deployments, grants, policies, owners);
    }

    @Bean
    WorkerRuleCompilationSnapshots workerRuleCompilationSnapshots(
        JdbcRuleDeployments deployments,
        WorkerSourceCaptureSnapshots captures,
        WorkerGrantReads grants,
        WorkerPolicyReads policies,
        WorkerCircleReads circles,
        WorkerStartCheckpoints checkpoints
    ) {
        return new WorkerRuleCompilationSnapshots(
            deployments,
            captures,
            grants,
            policies,
            circles,
            checkpoints
        );
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.vcl.worker", name = "enabled", havingValue = "true")
    WorkerDueWindows workerDueWindows(
        WorkerDeploymentAdmission admission,
        WorkerRuleCompilationSnapshots recovery,
        JdbcKeyedStateStore store,
        VclCompiler compiler
    ) {
        return new WorkerDueWindows(admission, recovery, store, compiler);
    }
}
