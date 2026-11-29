## ADDED Requirements

### Requirement: Fleet Glyph Cleanup Respects Parent React Commits

Independent React roots used by fleet map glyphs SHALL be released without
synchronously unmounting a root during a parent React commit. Repeated disposal
SHALL be harmless and SHALL NOT retain active glyph roots after cleanup settles.

#### Scenario: Navigate away from a populated fleet

- **WHEN** a populated fleet map unmounts during route navigation
- **THEN** its independent glyph roots SHALL be released after the parent commit
- **AND** React SHALL NOT report a synchronous nested-root unmount warning.
