package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.web.client.RestClient;

/** The reviewed rule operations wired like in production, without a Spring context. */
final class ReviewedRuleCutoversFixture {

    private ReviewedRuleCutoversFixture() {}

    static ReviewedRuleCutovers create(
        DataSource source,
        RuleCompilationSnapshots snapshots,
        RestClient.Builder builder,
        AnalyticsDownstreamProperties properties
    ) {
        var wiring = new VclRuleWiring();
        var parser = wiring.vclParser();
        var compiler = wiring.vclCompiler(parser);
        var alert = wiring.alertOwnerReads(builder, properties);
        var device = wiring.deviceOwnerReads(builder, properties);
        var bundles = new JdbcCompilationBundleStore(source);
        var deployments = new JdbcRuleDeployments(source, bundles);
        var keyed = new JdbcKeyedStateStore(source);
        var compilation = new ReviewedRuleCompilation(
            bundles,
            new NativeDatasetDependencies(source),
            snapshots,
            device,
            parser,
            compiler
        );
        return new ReviewedRuleCutovers(
            compilation,
            new ReviewedWindowComparisons(snapshots, parser, compiler, compilation),
            new ReviewedHistoricalMeasures(
                deployments,
                keyed,
                snapshots,
                parser,
                compiler,
                compilation,
                Clock.systemUTC()
            ),
            new ReviewedWindowCorrections(
                deployments,
                keyed,
                snapshots,
                alert,
                parser,
                compiler,
                compilation
            ),
            new ReviewedRuleLifecycle(deployments, snapshots, alert, parser, compiler, compilation)
        );
    }
}
