# Design

## Context

The findings mix four kinds of work: a few defects, structural problems, thousands of mechanical style changes, and gaps in the checks. They carry different risk, so they must not be mixed in one commit.

## Decisions

### Order of work

1. Passing checks, so later failures are visible.
2. Defects, each with a test that fails before the fix.
3. Loops with queries, then transactions.
4. Structure: layers, injection, large classes, types.
5. Mechanical rewrites across all files.
6. Stricter checks for each category, as soon as that category is clean.

### Separate commits for mechanical changes

Formatting, inline class names and braces change hundreds of files without changing behavior. Each gets its own commit made by a tool, with no manual edits in it. The commit is listed in `.git-blame-ignore-revs`.

A script uses the Java syntax tree that the repository already has for Prettier. OpenRewrite was the first idea, but it would need new build plugins only for one run. Prettier runs afterwards.

### Errors below the controller

Service and domain code throws a typed exception with an error code from an enum. `ApplicationFailure`, `FailureCode` and `FailureKind` live in `common-business-contracts` and know nothing about HTTP. One shared handler in `common-web` maps the kind to a status and calls `sendError`, so status and body are the same as with `ResponseStatusException`. Identity keeps its own body and maps the failure in its own handler.

The text of `ResponseStatusException` never reached clients: no service sets `server.error.include-message`, and Spring Boot leaves the message out by default. The same holds for `ApplicationFailure`, whose text is an English diagnostic for logs. Only texts that a service returns through its own handler need localization.

Alternative considered: keep `ResponseStatusException` and only ban it in domain code. This is less work, but consumers and jobs would still handle HTTP errors.

### Data access

A service depends on a repository or a port. SQL moves without being rewritten, so the change can be reviewed as a move. Coordinators that need an explicit transaction may keep `TransactionTemplate`.

### Large classes and methods

A method is split along the steps it already has. Record or value types replace long parameter lists. Line counts are a signal and not a target: a class is not split only to pass a limit. Each split starts from tests that cover the current behavior; where none exist, they are written first.

### Copied classes

Identical technical classes move to `backend/common`. Classes that repeat a domain concept, such as maintenance windows, stay separate unless both services need the same contract, because sharing them would couple the services.

### Batch reads

A batch read accepts a bounded set of identifiers and returns a map. Access rules stay the same: a missing or forbidden item gives the same answer as before. Tests assert the number of queries, not only the result.

### Checks that prevent a return

New rules live in `scripts/lib/java-quality.mjs` and run with `npm run architecture:check`. Places that exist when a rule is added are counted per file in `scripts/java-quality-baseline.json`. The check fails for new places and for entries that are no longer needed, so the baseline only shrinks.

### Tests and the running development stack

Default service addresses point to localhost, where a developer often runs the full stack. A test without its own address then reads real data. `IsolatedTestEnvironment` in `common-test` replaces every default address with a closed port, so each test must name the database or server that it uses.

## Risks

- **Conflicts with active changes.** Agree on the time of the mechanical commits, and take one service at a time for structural work.
- **Changed error responses.** Compare status and body for each touched endpoint before and after.
- **Hidden behavior in long methods.** Split only with covering tests, in steps small enough to review.
- **Index creation on large tables.** Use concurrent creation in PostgreSQL migrations for telemetry tables.

## Open Questions

- Should the prototype screens in `frontend` be checked like product code, or moved to a separate folder and excluded on purpose?
- Is Kubernetes a supported target now? If not, D12 needs only a note in the documentation.
