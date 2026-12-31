package com.voltcanary.common.test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import javax.sql.DataSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** Applies all production migrations owned by a fixture's component, in Flyway version order. */
public final class OwnerMigrationChain {

    private OwnerMigrationChain() {}

    public static void apply(DataSource source, String... ownerPrefixes) {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver().getResources(
                "classpath:db/migration/V*.sql"
            );
            var selected = Arrays.stream(resources)
                .filter(resource ->
                    Arrays.stream(ownerPrefixes).anyMatch(prefix ->
                        description(resource).startsWith(prefix)
                    )
                )
                .sorted(
                    Comparator.comparingInt(resource ->
                        Integer.parseInt(resource.getFilename().split("__")[0].substring(1))
                    )
                )
                .toList();
            if (selected.isEmpty()) {
                throw new IllegalStateException("Owner migration chain is empty");
            }
            var migrations = new ResourceDatabasePopulator();
            selected.forEach(migrations::addScript);
            migrations.execute(source);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot discover production owner migrations", failure);
        }
    }

    private static String description(Resource resource) {
        return resource.getFilename().split("__", 2)[1];
    }
}
