# Clean up code quality debt

## Why

A review on 2026-12-31 found the same small mistakes repeated across the services: SQL and HTTP errors in service classes, queries inside loops, collaborators created by hand, methods of 200–400 lines, statuses compared as text and swallowed exceptions. The lint and format commands from CI already fail on the current commit. A few of the mistakes are real defects, such as a deletion queue that can stop and memory that is never released.

The existing checks do not catch most of this. Fixing the code without tightening the checks would let the same mistakes return.

## What Changes

- Make the current lint and format commands pass.
- Fix the confirmed defects in [findings.md](findings.md) first, each with a regression test.
- Replace confirmed queries and remote calls inside loops with batch reads.
- Move remote calls out of database transactions.
- Move SQL, `EntityManager` and Kafka access out of service classes into repositories and adapters. Move HTTP statuses out of service and domain code.
- Inject collaborators instead of creating them, and split constructors and methods that do too much.
- Replace raw status text with the owning enum and take the current time from an injected `Clock`.
- Remove copied classes, unused classes and inline full class names.
- Add indexes for foreign keys that need them.
- Extend the architecture and structure checks so that each fixed category cannot come back.

No public API, event or screen changes are intended. An error response may change only where the current one is wrong, and such a change is recorded in the API documentation.

## Impact

- Affected code: all backend services and `backend/common`, `ml-service`, `frontend`, `scripts`, deployment manifests.
- Affected spec: `backend-architecture`.
- Database: new indexes through Flyway migrations. No data is rewritten.
- Other active changes edit the same files. The formatting and mechanical rewrites touch hundreds of files, so they land as separate commits when no other worktree has unmerged backend work.
- This change is not part of the commercial launch order. The defects in section 2 of the tasks can be taken earlier on their own.

## Non-Goals

- New product features, or a new service split.
- Rewriting the rule engine or the assistant runtime. Their large methods are divided along existing steps, with behavior kept.
- Moving the backend to another framework, or replacing `JdbcTemplate` with JPA.
- Compatibility paths for old formats. The platform is pre-production.
