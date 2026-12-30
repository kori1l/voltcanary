> **GX** · [Current queue and completion rules](../README.md#execution)
> Start with G1 identity and capability discovery on an isolated database. Verify revoked grants, partial results and uncertain writes by independent readback before enabling mutation.

# Implementation and Verification

- [ ] 1.1 Implement adapter capability/type/query/snapshot/change/mutation protocol from the normative contract.
- [ ] 1.2 Implement reviewed connection test/introspection and dataset mappings with secretRef/egress/object allowlists.
- [ ] 1.3 Implement bounded parameterized reads and scoped source schema/key drift checks.
- [ ] 1.4 Implement selective projection/capture readiness and honest incomplete/deletion quality.
- [ ] 1.5 Implement verified remote mutation/CAS/atomic receipt/status and cross-DB saga reconciliation.
- [ ] 1.6 Test direct reads without copying, source permission intersection, drift, outages, lost ACK and unsupported writes.
- [ ] 1.7 Publish tested vendor capability matrices and capacity evidence; run owning domain/security checks.


- [ ] 3.1 Implement key codec/locator lifecycle, NOT_VISIBLE recovery, atomic in-flight deduplication and A54-A56 source-adapter tests.
