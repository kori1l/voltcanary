package com.voltcanary.device.configurable.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.voltcanary.device.configurable.domain.NativeSchemaMigrationReview;
import com.voltcanary.device.configurable.port.NativeMigrationDependencies;
import com.voltcanary.vcl.VclException;
import java.time.Clock;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NativeSchemaMigrationReviewTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void retainsTheExistingDigestAndPublicView() throws Exception {
        try (
            var input = getClass().getResourceAsStream(
                "/native-schema-migration-review-golden.json"
            )
        ) {
            var golden = mapper.readTree(input);
            var stored = mapper
                .copy()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .treeToValue(golden.path("stored"), NativeSchemaMigrationReview.class);
            assertEquals(
                golden.at("/stored/review_digest").textValue(),
                NativeSchemaMigrationReviews.digest(stored)
            );
            assertEquals(
                golden.path("view"),
                mapper.readTree(mapper.writeValueAsBytes(NativeSchemaMigrationReviews.view(stored)))
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "true", "null", "\"UNSUPPORTED\"", "\"reset\"" })
    void rejectsInvalidModesBeforeReadingTheOwner(String rawMode) throws Exception {
        var source = mock(DataSource.class);
        var dependencies = mock(NativeMigrationDependencies.class);
        var migrations = new JdbcNativeSchemaMigrations(source, Clock.systemUTC(), dependencies);
        var request = mapper.createObjectNode();
        request.set("dataMode", mapper.readTree(rawMode));
        request.putObject("schema");
        request.putArray("mappings");
        assertEquals(
            "REQUEST_FIELDS_INVALID",
            assertThrows(VclException.class, () ->
                migrations.prepare(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    request
                )
            ).code()
        );
        verifyNoInteractions(source, dependencies);
    }
}
