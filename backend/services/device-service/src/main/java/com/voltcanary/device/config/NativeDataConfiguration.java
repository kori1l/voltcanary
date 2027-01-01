package com.voltcanary.device.config;

import com.voltcanary.device.configurable.adapter.HttpNativeMigrationDependencies;
import com.voltcanary.device.configurable.adapter.JdbcCollectionReviews;
import com.voltcanary.device.configurable.adapter.JdbcNativeDatasetCatalog;
import com.voltcanary.device.configurable.adapter.JdbcNativeHistoryLeases;
import com.voltcanary.device.configurable.adapter.JdbcNativeHistoryRows;
import com.voltcanary.device.configurable.adapter.JdbcNativeImports;
import com.voltcanary.device.configurable.adapter.JdbcNativeRowMutations;
import com.voltcanary.device.configurable.adapter.JdbcNativeRowQueries;
import com.voltcanary.device.configurable.adapter.JdbcNativeRowReviews;
import com.voltcanary.device.configurable.adapter.JdbcNativeSchemaMigrations;
import com.voltcanary.device.configurable.adapter.JdbcNativeSharedRowChanges;
import com.voltcanary.device.configurable.adapter.JdbcNativeSharedRows;
import com.voltcanary.device.configurable.adapter.JdbcNativeSharing;
import com.voltcanary.device.configurable.adapter.NativeDependencyProperties;
import com.voltcanary.device.configurable.adapter.NativeGenerationRetention;
import com.voltcanary.device.configurable.adapter.NativeQueryCursor;
import com.voltcanary.device.configurable.adapter.WorkspaceNativeIdentity;
import com.voltcanary.device.configurable.port.NativeCollectionReviewStore;
import com.voltcanary.device.configurable.port.NativeDatasetCatalog;
import com.voltcanary.device.configurable.port.NativeHistoryLeases;
import com.voltcanary.device.configurable.port.NativeHistoryRows;
import com.voltcanary.device.configurable.port.NativeImports;
import com.voltcanary.device.configurable.port.NativeMigrationDependencies;
import com.voltcanary.device.configurable.port.NativeRowMutations;
import com.voltcanary.device.configurable.port.NativeRowQueries;
import com.voltcanary.device.configurable.port.NativeRowReviews;
import com.voltcanary.device.configurable.port.NativeSchemaMigrations;
import com.voltcanary.device.configurable.port.NativeSharedRowChanges;
import com.voltcanary.device.configurable.port.NativeSharedRows;
import com.voltcanary.device.configurable.port.NativeSharing;
import com.voltcanary.device.configurable.port.NativeWorkspaceIdentity;
import com.voltcanary.device.settings.InternalServiceProperties;
import com.voltcanary.device.workspace.CurrentWorkspaceMembership;
import com.voltcanary.device.workspace.WorkspaceResourceAccess;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(NativeDependencyProperties.class)
public class NativeDataConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.native-data.retention-enabled", havingValue = "true")
    NativeGenerationRetention nativeGenerationRetention(
        DataSource source,
        Clock clock,
        @Value("${app.native-data.retention-grace:30d}") Duration grace
    ) {
        return new NativeGenerationRetention(source, clock, grace);
    }

    @Bean
    NativeHistoryLeases nativeHistoryLeases(DataSource source, Clock clock) {
        return new JdbcNativeHistoryLeases(source, clock);
    }

    @Bean
    NativeHistoryRows nativeHistoryRows(
        DataSource source,
        NativeQueryCursor cursors,
        NativeWorkspaceIdentity identity
    ) {
        return new JdbcNativeHistoryRows(source, cursors, identity);
    }

    @Bean
    NativeWorkspaceIdentity nativeWorkspaceIdentity(
        CurrentWorkspaceMembership membership,
        WorkspaceResourceAccess resources
    ) {
        return new WorkspaceNativeIdentity(membership, resources);
    }

    @Bean
    NativeSharing nativeSharing(DataSource source, Clock clock, NativeWorkspaceIdentity identity) {
        return new JdbcNativeSharing(source, clock, identity);
    }

    @Bean
    NativeSharedRowChanges nativeSharedRowChanges(
        DataSource source,
        Clock clock,
        NativeWorkspaceIdentity identity
    ) {
        return new JdbcNativeSharedRowChanges(source, clock, identity);
    }

    @Bean
    NativeSharedRows nativeSharedRows(
        DataSource source,
        NativeQueryCursor cursors,
        NativeWorkspaceIdentity identity
    ) {
        return new JdbcNativeSharedRows(source, cursors, identity);
    }

    @Bean
    NativeSchemaMigrations nativeSchemaMigrations(
        DataSource source,
        Clock clock,
        NativeMigrationDependencies dependencies
    ) {
        return new JdbcNativeSchemaMigrations(source, clock, dependencies);
    }

    @Bean
    NativeMigrationDependencies nativeMigrationDependencies(
        DataSource source,
        NativeDependencyProperties properties,
        InternalServiceProperties internal
    ) {
        return new HttpNativeMigrationDependencies(source, properties, internal.getServiceToken());
    }

    @Bean
    NativeImports nativeImports(DataSource source, Clock clock) {
        return new JdbcNativeImports(source, clock);
    }

    @Bean
    NativeDatasetCatalog nativeDatasetCatalog(DataSource source) {
        return new JdbcNativeDatasetCatalog(source);
    }

    @Bean
    Clock nativeDataClock() {
        return Clock.systemUTC();
    }

    @Bean
    NativeCollectionReviewStore nativeCollectionReviewStore(DataSource source, Clock clock) {
        return new JdbcCollectionReviews(source, clock);
    }

    @Bean
    NativeRowReviews nativeRowReviews(DataSource source, Clock clock) {
        return new JdbcNativeRowReviews(source, clock);
    }

    @Bean
    NativeRowMutations nativeRowMutations(DataSource source, Clock clock) {
        return new JdbcNativeRowMutations(source, clock);
    }

    @Bean
    NativeQueryCursor nativeQueryCursor(
        Clock clock,
        @Value("${app.native-data.cursor-key:}") String encoded
    ) {
        byte[] key;
        if (encoded.isBlank()) {
            key = new byte[32];
            new SecureRandom().nextBytes(key);
        } else {
            try {
                key = Base64.getDecoder().decode(encoded);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Invalid native cursor signing key encoding");
            }
        }
        return new NativeQueryCursor(key, clock);
    }

    @Bean
    NativeRowQueries nativeRowQueries(DataSource source, NativeQueryCursor cursors) {
        return new JdbcNativeRowQueries(source, cursors);
    }
}
