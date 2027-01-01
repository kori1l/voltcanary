package com.voltcanary.aiagent.port;

import java.util.UUID;

public interface PrimaryReviewBindings {
    void bind(UUID review, UUID plan, String step);

    /** Moves an unchanged review to another step of the plan that already owns it. */
    boolean rebind(UUID review, UUID plan, String step);
}
