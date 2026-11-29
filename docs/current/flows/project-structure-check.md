# Project Structure Check

`scripts/check-project-structure.ps1` is the repeatable guardrail for repository
layout and code-organization drift.

Run it from the repository root:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/check-project-structure.ps1
```

The check fails fast for structural violations that should not enter the tree:

- Java package declarations that do not match source paths.
- Spring controllers, JPA entities, repositories, `@Autowired`, or direct
  `@Value` usage outside their expected packages.
- Empty production source package directories and `.gitkeep` placeholders under
  production Java source.
- New generic `*ConfigService` or `*SettingsService` classes in backend
  `service` packages.

The check reports these risks as warnings so existing large units can be
decomposed without blocking unrelated validation. A successful exit means the
structural rules passed; it does not certify that the code has no complexity debt:

- Java production classes over 350 physical lines, including plain JDBC adapters
  and orchestration classes without Spring annotations.
- Java constructors with more than 8 parameters. The largest explicit overload
  is inspected, including package-private constructors; generic type arguments
  and annotation arguments are not counted as separate parameters. Lombok
  required fields are counted when there is no explicit constructor.
- Frontend `*Page.tsx` files over 600 lines.
- Python modules under `ml-service/app/services/` over 350 lines.
- Wildcard imports in production Java code.

Regression fixtures run without Docker:

```powershell
npm run quality-tools:test
```

The architecture check validates dependency direction, not the semantic location
of every business decision. Reviewers must still check that persistence adapters
delegate business policy to application components. Assistant plan policies under
`orchestration/plan` additionally reject persistence adapters, JDBC, web and Kafka
dependencies, including fully qualified references.

Manual fixture check:

1. Temporarily create a backend production service named
   `ExampleConfigService.java` under a `service` package and verify the script
   exits non-zero.
2. Temporarily lower one warning threshold in the script and verify the warning
   block prints while the script still exits zero.
3. Revert the temporary fixture and threshold edits before committing.

`npm run docs:check` verifies UTF-8 and local Markdown/image targets in the current
documentation. `npm run quality-tools:test` covers the validators and portable
local Kubernetes path renderer. Application components in `configurable` and
`variable` depend on persistence ports; dashboard ports use independent contracts.
Owner HTTP exchanges share a bounded transport, while fixed routes and error
policies belong to focused owner clients. Scheduler leases and outbox fencing are
shared infrastructure with service-owned metrics and schedules.

UI CSS entry points import ordered chapter files. Keep that order when editing
feature styles: later responsive and product rules are intentional parts of the
cascade. ML tests own their application runtime, settings, registry and artifact
folder; scenario suites contain their test implementations rather than aliases
to methods in another suite.
