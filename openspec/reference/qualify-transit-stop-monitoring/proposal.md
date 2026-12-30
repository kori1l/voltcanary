# Change: Qualify the transit monitoring vertical scenario and model profiles

**SUPERSEDED AS IMPLEMENTATION SCOPE (2026-11-03):** use the
[configurable operations program](../../changes/README.md#configurable-operations-program)
and [generic architecture](../../../docs/target/configurable-operations-platform.md).
Retain this proposal only as scenario constraints/fixtures. Do not implement a
specialized transit core from it. User stopped implementation; it remains stopped.

Status: proposed 2026-11-03; planning only. No runtime, deployment, provider-setting change or paid/live trial is authorized by creating this proposal.

## Why

A convincing chat or live map is not proof of correct missed-service detection, resumable setup or economic multi-model execution. The scenario needs independent event outcomes, negative cases and measured complete-task quality.

## What Changes

- Freeze independent event and dialogue corpora with exact source/device/trip/stop/rule/dashboard assertions.
- Measure deterministic detection, restart/replay/late correction, browser-closed evaluation, access safety and bounded pilot capacity.
- Separate offline fixtures, real-feed compatibility and explicitly authorized real-model/profile trials; keep complete first-pass/recovered/final and cost accounting.

## Dependencies

Harness/contracts can start with this proposal. Final qualification consumes T1–T6 and retains existing A5/V/R/A6 acceptance ownership; it does not create a cycle requiring qualification before implementation.

## Design and Impact

[Authoritative target architecture](../../../docs/target/transit-stop-monitoring.md), [acceptance](../../../docs/target/transit-stop-monitoring-acceptance.md), [program](../../changes/README.md#transit-stop-monitoring-program). See design.md for implementation boundaries and specs/transit-stop-monitoring-qualification/spec.md for required behavior. Current APIs remain compatible until an explicit implementation changes them.

## Out of Scope

No invented live telemetry, assumed mandatory stops, unrestricted scripts/connectors, automatic publication, hidden model escalation, second assistant/ledger, paid model trials or new infrastructure framework. Existing failed A5/A6 evidence and release gates remain open.
