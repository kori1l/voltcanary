package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.model.*;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.*;
import com.voltcanary.aiagent.service.DeviceCreationCompiler;
import com.voltcanary.common.test.LanguageFixtures;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class DeviceCreationCompilerTest {

    private final DeviceCreationCompiler compiler = new DeviceCreationCompiler();
    private final UUID user = UUID.randomUUID();
    private final Prepared context = new Prepared(
        new Scope(user, UUID.randomUUID()),
        Map.of(),
        List.of(
            new ResourceRef(
                "type-ref",
                PlanningResourceKind.TYPE,
                "FRIDGE",
                Map.of(
                    "displayName",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample1"
                    )
                )
            ),
            new ResourceRef(
                "location-ref",
                PlanningResourceKind.LOCATION,
                UUID.randomUUID().toString(),
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample2"
                    )
                )
            )
        )
    );

    @Test
    void compilesOnlyAnExplicitSingleDeviceWithAuthorizedReferences() {
        var plan = compile(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample3"
            ),
            Map.of(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample4"
                ),
                "deviceTypeRef",
                "type-ref",
                "locationRef",
                "location-ref",
                "manufacturer",
                "Invented",
                "model",
                "Default"
            )
        );
        assertThat(plan.actions()).hasSize(1);
        var action = plan.actions().getFirst();
        assertThat(action.requiresConfirmation()).isTrue();
        assertThat(action.parameters())
            .containsEntry("type", "FRIDGE")
            .containsEntry(
                "locationName",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample5"
                )
            )
            .doesNotContainKeys("manufacturer", "model", "deviceTypeRef", "locationRef");
        assertThat(action.description()).contains(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample6"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample7"
            )
        );
        assertThat(compiler.duplicateReview(plan, true).explanation()).contains(
            "a separate device"
        );
        assertThat(compiler.duplicateReview(plan, true).actions()).isEqualTo(plan.actions());
    }

    @Test
    void asksRatherThanInventingNamesTypesOrLocations() {
        assertThat(
            compile(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample9"
                ),
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample10"
                    ),
                    "type",
                    "FRIDGE"
                )
            ).actions()
        ).isEmpty();
        assertThat(
            compile(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample11"
                ),
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample12"
                    ),
                    "type",
                    "unknown"
                )
            ).actions()
        ).isEmpty();
        assertThat(
            compile(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample13"
                ),
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample14"
                    ),
                    "type",
                    "FRIDGE",
                    "locationRef",
                    "foreign"
                )
            ).actions()
        ).isEmpty();
    }

    @Test
    void acceptsAnExactPlainNameSuppliedAsAClarificationAnswer() {
        var result = compiler.compile(
            plan(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample15"
                ),
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample16"
                    ),
                    "type",
                    "FRIDGE"
                )
            ),
            new Prepared(
                context.scope(),
                Map.of(
                    "clarificationAnswers",
                    List.of(
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DeviceCreationCompilerTest.sample17"
                        )
                    )
                ),
                context.refs()
            )
        );
        assertThat(result.actions()).hasSize(1);
    }

    @Test
    void countsRequestedDevicesRatherThanTelemetrySamplesOrNumberedSteps() {
        for (String message : List.of(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample18"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample19"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample20"
            )
        )) {
            assertThat(
                compile(
                    message,
                    Map.of(
                        "name",
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DeviceCreationCompilerTest.sample21"
                        ),
                        "type",
                        "FRIDGE"
                    )
                ).actions()
            )
                .as(message)
                .hasSize(1);
        }
        for (String message : List.of(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample22"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample23"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample24"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample25"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample26"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample27"
            )
        )) {
            assertThat(
                compile(
                    message,
                    Map.of(
                        "name",
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DeviceCreationCompilerTest.sample28"
                        ),
                        "type",
                        "FRIDGE"
                    )
                ).actions()
            )
                .as(message)
                .isEmpty();
        }
    }

    @Test
    void rejectsUnsafeOrUnsupportedCreationEvenWhenModelProducesAnAction() {
        for (String message : List.of(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample29"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample30"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample31"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample32"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample33"
            )
        )) {
            assertThat(
                compile(
                    message,
                    Map.of(
                        "name",
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DeviceCreationCompilerTest.sample34"
                        ),
                        "type",
                        "FRIDGE"
                    )
                ).actions()
            )
                .as(message)
                .isEmpty();
        }
        assertThat(
            compile(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample35"
                ),
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample36"
                    ),
                    "type",
                    "FRIDGE",
                    "ownerId",
                    user.toString()
                )
            ).actions()
        ).isEmpty();
    }

    @Test
    void duplicateLocationLabelsRequireClarification() {
        var refs = new ArrayList<>(context.refs());
        refs.add(
            new ResourceRef(
                "another-ref",
                PlanningResourceKind.LOCATION,
                UUID.randomUUID().toString(),
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceCreationCompilerTest.sample37"
                    )
                )
            )
        );
        var plan = plan(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample38"
            ),
            Map.of(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample39"
                ),
                "type",
                "FRIDGE",
                "locationRef",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample40"
                )
            )
        );
        assertThat(
            compiler.compile(plan, new Prepared(context.scope(), Map.of(), refs)).actions()
        ).isEmpty();
    }

    @Test
    void aBrandLikeDeviceNameDoesNotSupplyManufacturerOrModel() {
        var result = compile(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample41"
            ),
            Map.of(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample42"
                ),
                "type",
                "FRIDGE",
                "manufacturer",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample43"
                ),
                "model",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample44"
                )
            )
        );
        assertThat(result.actions().getFirst().parameters()).doesNotContainKeys(
            "manufacturer",
            "model"
        );
        var explicit = compile(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DeviceCreationCompilerTest.sample45"
            ),
            Map.of(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceCreationCompilerTest.sample46"
                ),
                "type",
                "FRIDGE",
                "manufacturer",
                "Bosch",
                "model",
                "K1"
            )
        );
        assertThat(explicit.actions().getFirst().parameters())
            .containsEntry("manufacturer", "Bosch")
            .containsEntry("model", "K1");
    }

    private AgentPlan compile(String message, Map<String, Object> fields) {
        return compiler.compile(plan(message, fields), context);
    }

    private AgentPlan plan(String message, Map<String, Object> fields) {
        return new AgentPlan(
            UUID.randomUUID(),
            user,
            message,
            "summary",
            "explanation",
            List.of(),
            List.of(
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_DEVICE,
                    "title",
                    "description",
                    true,
                    fields
                )
            ),
            Instant.now()
        );
    }
}
