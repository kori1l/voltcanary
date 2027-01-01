package com.voltcanary.alert.controller;

import com.voltcanary.alert.domain.AlertRulePolicy;
import com.voltcanary.alert.domain.AlertRuleScopeFilter;
import com.voltcanary.alert.domain.AlertRuleTypeFilter;
import com.voltcanary.alert.dto.AlertRuleResponse;
import com.voltcanary.alert.dto.AlertRuleTestRequest;
import com.voltcanary.alert.dto.AlertRuleTestResponse;
import com.voltcanary.alert.dto.CreateAlertRuleRequest;
import com.voltcanary.alert.dto.UpdateAlertRuleRequest;
import com.voltcanary.alert.service.AlertRulePreview;
import com.voltcanary.alert.service.AlertRuleQueries;
import com.voltcanary.alert.service.AlertRuleService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.beans.PropertyEditorSupport;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/alert-rules")
@ApiResponses({
    @ApiResponse(responseCode = "400", description = "Invalid alert rule request or filter"),
    @ApiResponse(responseCode = "401", description = "Missing authenticated user context"),
    @ApiResponse(
        responseCode = "404",
        description = "Alert rule was not found in the caller account scope"
    ),
})
@RequiredArgsConstructor
public class AlertRuleController {

    private static final int FIRST_PAGE_INDEX = AlertRulePolicy.FIRST_PAGE;

    private static final int DEFAULT_RULE_PAGE_SIZE = AlertRulePolicy.MAX_PAGE_SIZE;

    private final AlertRuleService service;
    private final AlertRuleQueries queries;
    private final AlertRulePreview preview;

    @InitBinder
    void bindFilters(WebDataBinder binder) {
        binder.registerCustomEditor(
            AlertRuleTypeFilter.class,
            filterEditor(AlertRuleTypeFilter::parse)
        );
        binder.registerCustomEditor(
            AlertRuleScopeFilter.class,
            filterEditor(AlertRuleScopeFilter::parse)
        );
    }

    private static <E extends Enum<E>> PropertyEditorSupport filterEditor(
        Function<String, E> parser
    ) {
        return new PropertyEditorSupport() {
            @Override
            public void setAsText(String value) {
                setValue(parser.apply(value));
            }
        };
    }

    @GetMapping
    public List<AlertRuleResponse> list(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @RequestParam(value = "enabled", required = false) Boolean enabled,
        @RequestParam(value = "ruleType", required = false) AlertRuleTypeFilter ruleType,
        @RequestParam(value = "scopeType", required = false) AlertRuleScopeFilter scopeType,
        @RequestParam(value = "metric", required = false) String metric,
        @RequestParam(value = "page", defaultValue = "" + FIRST_PAGE_INDEX) int page,
        @RequestParam(value = "size", defaultValue = "" + DEFAULT_RULE_PAGE_SIZE) int size
    ) {
        return queries.list(userId, accountId, enabled, ruleType, scopeType, metric, page, size);
    }

    @GetMapping("/effective")
    public List<AlertRuleResponse> effective(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestParam("deviceId") UUID deviceId
    ) {
        return queries.effectiveForDevice(userId, accountId, deviceId, correlationId);
    }

    @PostMapping("/test")
    public AlertRuleTestResponse test(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId,
        @RequestBody(required = false) AlertRuleTestRequest request
    ) {
        return preview.test(userId, accountId, correlationId, request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AlertRuleResponse create(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
        @RequestBody(required = false) CreateAlertRuleRequest request
    ) {
        return service.create(userId, accountId, request, idempotencyKey);
    }

    @GetMapping("/{id}")
    public AlertRuleResponse get(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @PathVariable("id") UUID id
    ) {
        return queries.get(id, userId, accountId);
    }

    @PutMapping("/{id}")
    public AlertRuleResponse update(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @PathVariable("id") UUID id,
        @RequestBody(required = false) UpdateAlertRuleRequest request
    ) {
        return service.update(id, userId, accountId, request);
    }

    @PostMapping("/{id}/enable")
    public AlertRuleResponse enable(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @PathVariable("id") UUID id
    ) {
        return service.setEnabled(id, userId, accountId, true);
    }

    @PostMapping("/{id}/disable")
    public AlertRuleResponse disable(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @PathVariable("id") UUID id
    ) {
        return service.setEnabled(id, userId, accountId, false);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
        @RequestHeader(value = "X-User-Id", required = false) String userId,
        @RequestHeader(value = "X-Account-Id", required = false) String accountId,
        @PathVariable("id") UUID id
    ) {
        service.delete(id, userId, accountId);
    }
}
