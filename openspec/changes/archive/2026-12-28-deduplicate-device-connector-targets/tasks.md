## Implementation

- [x] 1.1 Add account-scoped parameter lookup and enforce strong identity on source writes.
- [x] 1.2 Scope HSL reservations to the owner and deliver shared observations to each authorized binding.
- [x] 1.3 Verify source matching, write guards and cross-account isolation. On 2026-12-15, the device Maven reactor and the full connector suite passed. The local Docker run passed all 12 checks, including fresh HSL positions for two accounts following the same public bus.
- [x] 2.1 Check device identity before the assistant creates a review, with an owned-device alternative and a persisted navigation reference.
- [x] 2.2 Verify the name-only and live HSL duplicates and the new-device control. On 2026-12-15, GPT-6 Luna in Docker with embeddings disabled passed all three cases in run `20261215-ai-dedup-v5-r2`, including an HSL bus with fresh GPS and a confirmed new device without a source.
