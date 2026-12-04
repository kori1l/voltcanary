package com.voltcanary.device.configurable.adapter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.voltcanary.device.configurable.domain.NativeAccessReviewStatus;
import com.voltcanary.vcl.VclException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Independent canonical fixture anchors stored review hash framing and actor authority. */
class NativeAccessReviewStorageTest {

    private static final String CANONICAL_DEFINITION =
        "{\"policy\":{\"actions\":[\"READ\"],\"readFieldIds\":[\"00000000-0000-0000-0000-000000000001\"],\"rows\":{\"mode\":\"ALL\",\"recordIds\":[]},\"writeFieldIds\":[]},\"subject\":{\"id\":\"00000000-0000-0000-0000-000000000009\",\"kind\":\"USER\"},\"workspaceId\":\"00000000-0000-0000-0000-000000000005\"}";
    private static final String DEFINITION_DIGEST =
        "71247d343b729e5b135c99dcda3959518078333b72e4a8641d4cf716b4532472";
    private static final String REVIEW_DIGEST =
        "dc44682dd807e926be9a136e522e208057181560936a50b09faecaf1e15e80a5";

    private static NativeAccessReviewRow row(String definition, UUID actor) {
        return new NativeAccessReviewRow(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            UUID.fromString("00000000-0000-0000-0000-000000000002"),
            actor,
            UUID.fromString("00000000-0000-0000-0000-000000000004"),
            UUID.fromString("00000000-0000-0000-0000-000000000005"),
            UUID.fromString("00000000-0000-0000-0000-000000000006"),
            UUID.fromString("00000000-0000-0000-0000-000000000007"),
            "review",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            definition,
            DEFINITION_DIGEST,
            REVIEW_DIGEST,
            NativeAccessReviewStatus.PREPARED,
            UUID.fromString("00000000-0000-0000-0000-000000000008"),
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            null,
            1,
            0,
            1,
            Instant.parse("2026-12-04T00:15:00Z")
        );
    }

    @Test
    void originalCanonicalBytesAndActorRemainBoundToTheReview() {
        UUID actor = UUID.fromString("00000000-0000-0000-0000-000000000003");
        assertDoesNotThrow(() -> JdbcNativeSharing.verify(row(CANONICAL_DEFINITION, actor)));
        assertThrows(VclException.class, () ->
            JdbcNativeSharing.verify(row(CANONICAL_DEFINITION + " ", actor))
        );
        assertThrows(VclException.class, () ->
            JdbcNativeSharing.verify(
                row(CANONICAL_DEFINITION, UUID.fromString("00000000-0000-0000-0000-000000000010"))
            )
        );
    }
}
