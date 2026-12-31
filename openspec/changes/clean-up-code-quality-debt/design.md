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

OpenRewrite is the first choice, with its recipes for braces and for shortening full class names. Prettier runs afterwards. If a recipe handles Java 21 syntax badly, the repository's own Java syntax tree is used instead.

### Errors below the controller

Service and domain code throws a typed exception with an error code from an enum. The exception handler of each service turns the code into a status and a localized message. The existing response format is kept.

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

New rules go into `scripts/lib/java-boundaries.mjs` and `scripts/check-project-structure.ps1`. A category that is not clean yet gets a baseline list, and the check fails only for new places. The baseline may only shrink.

## Risks

- **Conflicts with active changes.** Agree on the time of the mechanical commits, and take one service at a time for structural work.
- **Changed error responses.** Compare status and body for each touched endpoint before and after.
- **Hidden behavior in long methods.** Split only with covering tests, in steps small enough to review.
- **Index creation on large tables.** Use concurrent creation in PostgreSQL migrations for telemetry tables.

## Open Questions

- Should the prototype screens in `frontend` be checked like product code, or moved to a separate folder and excluded on purpose?
- Is Kubernetes a supported target now? If not, D12 needs only a note in the documentation.
