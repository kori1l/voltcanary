package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReviewedExecutionWireTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID planId = UUID.fromString("e2a75cfa-0519-4aa4-a387-88e4c945c6a6");
    private final UUID actionId = UUID.fromString("7995bd62-228d-4529-b58f-5add511367c1");

    @Test
    void retainsTheReceiptJsonContract() throws Exception {
        var receipt = new ExecutePlanResponse(
            planId,
            ReviewedPlanStatus.SUCCESS,
            List.of(
                new ActionExecutionResponse(
                    actionId,
                    "CREATE_DEVICE",
                    ActionExecutionStatus.SUCCESS,
                    Map.of("deviceId", "device-1"),
                    null
                )
            )
        );
        var expected = mapper.readTree(
            """
            {"planId":"e2a75cfa-0519-4aa4-a387-88e4c945c6a6","status":"SUCCESS",
             "actions":[{"actionId":"7995bd62-228d-4529-b58f-5add511367c1",
             "tool":"CREATE_DEVICE","status":"SUCCESS","result":{"deviceId":"device-1"},"error":null}]}
            """
        );
        JsonNode actual = mapper.valueToTree(receipt);
        assertThat(actual).isEqualTo(expected);
        assertThat(mapper.treeToValue(expected, ExecutePlanResponse.class)).isEqualTo(receipt);
    }

    @Test
    void readsPendingActionsInAnInProgressSnapshot() throws Exception {
        var snapshot = mapper.readValue(
            """
            {"planId":"e2a75cfa-0519-4aa4-a387-88e4c945c6a6","status":"RUNNING",
             "actions":[
               {"actionId":"7995bd62-228d-4529-b58f-5add511367c1","tool":"CREATE_DEVICE","status":"RUNNING","result":{}},
               {"actionId":"a7afad23-07f5-4644-a6af-000062f462d1","tool":"CREATE_DATA_SOURCE","status":"READY","result":{}}]}
            """,
            ExecutePlanResponse.class
        );
        assertThat(snapshot.status()).isEqualTo(ReviewedPlanStatus.RUNNING);
        assertThat(snapshot.actions())
            .extracting(ActionExecutionResponse::status)
            .containsExactly(ActionExecutionStatus.RUNNING, ActionExecutionStatus.READY);
    }

    @Test
    void rejectsStatesOutsideEachOwningWorkflow() {
        assertThatThrownBy(() ->
            mapper.readValue(
                """
                {"planId":"e2a75cfa-0519-4aa4-a387-88e4c945c6a6","status":"SUCCEEDED","actions":[]}
                """,
                ExecutePlanResponse.class
            )
        ).isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue(
                """
                {"actionId":"7995bd62-228d-4529-b58f-5add511367c1","tool":"CREATE_DEVICE","status":"PARTIAL_SUCCESS","result":{}}
                """,
                ActionExecutionResponse.class
            )
        ).isInstanceOf(JsonMappingException.class);
    }
}
