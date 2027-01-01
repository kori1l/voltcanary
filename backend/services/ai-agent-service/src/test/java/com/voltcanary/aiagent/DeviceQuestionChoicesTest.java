package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.adapter.langgraph4j.LangGraphAgentRunner;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.orchestration.plan.IntentOrchestration;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.service.DeviceQuestionChoices;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class DeviceQuestionChoicesTest {

    private static final String NAME = "Ring bus";
    private static final String DEVICE_FIELD = "deviceId";
    private static final UUID FIRST = UUID.fromString("11111111-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID SECOND = UUID.fromString("22222222-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final int PROTOCOL_LABEL_LIMIT = 255;

    private final IntentScenarioSupport f;
    private final PrimaryDeviceReads devices = mock(PrimaryDeviceReads.class);

    DeviceQuestionChoicesTest() throws Exception {
        f = new IntentScenarioSupport();
    }

    @Test
    void differentNamesAreShownWithoutExtraDetails() {
        device(FIRST, NAME, "Volvo", null);
        device(SECOND, "River bus", "Volvo", null);

        assertThat(labels(question("Source 1", FIRST, "Source 2", SECOND))).containsExactly(
            NAME,
            "River bus"
        );
        verify(devices, never()).location(any(), any());
    }

    @Test
    void sameNamesAreToldApartByTheFactsThatDiffer() {
        var north = UUID.randomUUID();
        var south = UUID.randomUUID();
        device(FIRST, NAME, "Volvo", north);
        device(SECOND, NAME.toUpperCase(java.util.Locale.ROOT), "Volvo", south);
        location(north, "North depot");
        location(south, "South depot");

        var question = question("Source 1", FIRST, "Source 2", SECOND);
        var presented = choices().present(question, f.session);

        assertThat(presented.choices())
            .extracting(AssistantProtocol.QuestionChoicesItem::label)
            .containsExactly(NAME + " — North depot", "RING BUS — South depot");
        assertThat(presented.choices())
            .extracting(AssistantProtocol.QuestionChoicesItem::bindings)
            .containsExactlyElementsOf(
                question
                    .choices()
                    .stream()
                    .map(AssistantProtocol.QuestionChoicesItem::bindings)
                    .toList()
            );
    }

    @Test
    void indistinguishableDevicesFallBackToTheirIdentifier() {
        device(FIRST, NAME, null, null);
        device(SECOND, NAME, null, null);

        assertThat(labels(question("Source 1", FIRST, "Source 2", SECOND))).containsExactly(
            NAME + " — ID 11111111",
            NAME + " — ID 22222222"
        );
    }

    @Test
    void aLongNameKeepsTheDistinguishingPart() {
        String name = "b".repeat(PROTOCOL_LABEL_LIMIT);
        device(FIRST, name, null, null);
        device(SECOND, name, null, null);

        assertThat(labels(question("Source 1", FIRST, "Source 2", SECOND)))
            .allMatch(label -> label.length() == PROTOCOL_LABEL_LIMIT)
            .doesNotHaveDuplicates();
    }

    @Test
    void unavailableDevicesKeepTheQuestionAnswerable() {
        when(devices.device(any(), any())).thenThrow(
            new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)
        );
        var question = question("Source 1", FIRST, "Source 2", SECOND);

        assertThat(choices().present(question, f.session)).isEqualTo(question);
    }

    @Test
    void choicesAboutOtherValuesAreNotTouched() {
        var question = new AssistantProtocol.Question(
            "Which type?",
            List.of("type"),
            List.of(choice("Pump", "type", "PUMP"))
        );

        assertThat(choices().present(question, f.session)).isSameAs(question);
        verifyNoInteractions(devices);
    }

    @Test
    void theStoredQuestionAndTheNextTurnUseTheSameNames() {
        device(FIRST, NAME, null, null);
        device(SECOND, NAME, null, null);
        var answered = new AtomicReference<AssistantProtocol.PendingQuestion>();
        var runtime = new IntentOrchestration(
            f.store,
            f.graph,
            model(answered),
            f::compile,
            f.receipts,
            new IntentOrchestration.Runtime(
                f.mapper,
                f.validator,
                f.clock,
                Duration.ofMinutes(30),
                f.traces,
                new LangGraphAgentRunner(),
                (input, step, session, nameRequested) -> false,
                choices()
            )
        );
        var asked = runtime.submit(
            f.session,
            f.conversation,
            null,
            f.submit("Create a dashboard for the ring bus", 0, null),
            "policy",
            "1",
            f.skills
        );
        var stored = f.store.read(f.session.owner(), asked.planId()).pendingQuestion();
        String second = NAME + " — ID 22222222";
        assertThat(stored.question().choices())
            .extracting(AssistantProtocol.QuestionChoicesItem::label)
            .containsExactly(NAME + " — ID 11111111", second);

        runtime.submit(
            f.session,
            f.conversation,
            asked.planId(),
            f.submit(second, asked.revision(), stored.questionId()),
            "policy",
            "1",
            f.skills
        );
        assertThat(answered.get()).isEqualTo(stored);
    }

    private OrchestrationPorts.Models model(
        AtomicReference<AssistantProtocol.PendingQuestion> answered
    ) {
        return new OrchestrationPorts.Models() {
            @Override
            public AssistantProtocol.PlannerResponse plan(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                return f.plan(
                    input,
                    List.of(
                        new AssistantProtocol.StepProposal(
                            "dashboard",
                            "CREATE_DASHBOARD",
                            List.of(),
                            List.of(),
                            List.of("goal")
                        )
                    )
                );
            }

            @Override
            public AssistantProtocol.StepResponse step(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                if (input.token().answeredQuestion() == null) return new AssistantProtocol.StepResponseQuestion(
                    AssistantProtocol.VERSION,
                    "step.response",
                    StepOutcome.QUESTION,
                    "Two buses match",
                    question("Source 1", FIRST, "Source 2", SECOND)
                );
                answered.set(input.token().answeredQuestion());
                return f.prepared(
                    "CREATE_DASHBOARD",
                    f.mapper
                        .createObjectNode()
                        .put(DEVICE_FIELD, SECOND.toString())
                        .put("name", "Map")
                );
            }
        };
    }

    private DeviceQuestionChoices choices() {
        return new DeviceQuestionChoices(devices);
    }

    private List<String> labels(AssistantProtocol.Question question) {
        return choices()
            .present(question, f.session)
            .choices()
            .stream()
            .map(AssistantProtocol.QuestionChoicesItem::label)
            .toList();
    }

    private AssistantProtocol.Question question(
        String firstLabel,
        UUID first,
        String secondLabel,
        UUID second
    ) {
        return new AssistantProtocol.Question(
            "Which bus?",
            List.of(DEVICE_FIELD),
            List.of(
                choice(firstLabel, DEVICE_FIELD, first.toString()),
                choice(secondLabel, DEVICE_FIELD, second.toString())
            )
        );
    }

    private AssistantProtocol.QuestionChoicesItem choice(String label, String field, String value) {
        return new AssistantProtocol.QuestionChoicesItem(
            label,
            List.of(
                new AssistantProtocol.Input(
                    field,
                    new AssistantProtocol.BindingLiteral(
                        BindingKind.LITERAL,
                        f.mapper.valueToTree(value)
                    )
                )
            )
        );
    }

    private void device(UUID id, String name, String manufacturer, UUID location) {
        when(devices.device(eq(id), any())).thenReturn(
            f.mapper
                .createObjectNode()
                .put("name", name)
                .put("manufacturer", manufacturer)
                .put("locationId", location == null ? null : location.toString())
        );
    }

    private void location(UUID id, String name) {
        when(devices.location(eq(id), any())).thenReturn(
            f.mapper.createObjectNode().put("name", name)
        );
    }
}
