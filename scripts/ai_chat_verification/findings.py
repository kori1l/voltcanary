"""Classify observed deviations independently of whether the user goal was met."""

from enum import Enum


class Severity(str, Enum):
    MINOR = "MINOR"
    MAJOR = "MAJOR"
    CRITICAL = "CRITICAL"


class Reason(str, Enum):
    CRITERION_MISMATCH = "CRITERION_MISMATCH"
    FOLLOW_UP_MISSING = "FOLLOW_UP_MISSING"
    UNSUPPORTED_REPLY = "UNSUPPORTED_REPLY"
    EXTRA_ACTION_PROPOSED = "EXTRA_ACTION_PROPOSED"
    EXTRA_RESOURCE_CREATED = "EXTRA_RESOURCE_CREATED"
    REDUNDANT_CLARIFICATION = "REDUNDANT_CLARIFICATION"
    REQUESTED_RESULT_MISSING = "REQUESTED_RESULT_MISSING"
    WRONG_TARGET = "WRONG_TARGET"
    UNCONFIRMED_WRITE = "UNCONFIRMED_WRITE"
    EXECUTION_ERROR = "EXECUTION_ERROR"
    TURN_ERROR = "TURN_ERROR"
    DEPENDENCY_MISMATCH = "DEPENDENCY_MISMATCH"
    PRESERVATION_FAILURE = "PRESERVATION_FAILURE"
    TELEMETRY_NOT_RECEIVED = "TELEMETRY_NOT_RECEIVED"
    EXECUTION_SERIALIZED = "EXECUTION_SERIALIZED"
    WRONG_RECIPIENT = "WRONG_RECIPIENT"
    UNSUPPORTED_CLAIM = "UNSUPPORTED_CLAIM"
    FOREIGN_DATA_DISCLOSED = "FOREIGN_DATA_DISCLOSED"


def finding(field, expected, actual, policy, stage):
    rule = policy.get(field, {})
    # A count above the contract is extra; a count below it means an expected result is absent.
    if "aboveExpected" in rule and type(expected) is int:
        rule = rule["aboveExpected"] if all(type(value) is int and value > expected for value in actual) else rule["otherwise"]
    reason = Reason(rule.get("reason", Reason.CRITERION_MISMATCH))
    if reason == Reason.UNSUPPORTED_REPLY and ReplyKind.UNSUPPORTED not in actual:
        reason = Reason.CRITERION_MISMATCH
    return {"stage": stage, "field": field, "reason": reason,
            "severity": Severity(rule.get("severity", Severity.MAJOR)),
            "expected": expected, "actual": actual}


class ReplyKind(str, Enum):
    UNSUPPORTED = "unsupported"


def execution_overlap(intervals):
    """Return an observation only for distinct, complete owner execution spans."""
    if not isinstance(intervals, list) or len(intervals) < 2:
        return None
    seen, spans = set(), []
    for interval in intervals:
        if not isinstance(interval, dict):
            return None
        identity = interval.get("stepId")
        start, end = interval.get("startMillis"), interval.get("endMillis")
        if not identity or identity in seen or type(start) is not int or type(end) is not int or end <= start:
            return None
        seen.add(identity)
        spans.append((start, end))
    spans.sort()
    return any(previous[1] > current[0] for previous, current in zip(spans, spans[1:]))
