> **G5** · [Current queue and completion rules](../README.md#execution)
> Requires G1–G4 contracts. Bind a versioned source mapping in two independent accounts. Verify remapped references, rollback and absence of embedded secrets before publishing.

# Implementation and Verification

- [ ] 2.1 Implement package dependency/install/update manifests using GX and strict import contracts; verify no-copy external reads and rejected unsafe write mappings.

- [ ] 1.1 Specify package manifest, version/digest, compatibility and reviewed install/update contracts.
- [ ] 1.2 Implement generic schema/field/ref mapping preview and idempotent bounded import/install steps.
- [ ] 1.3 Implement HSL/GTFS adapter and template against shared tables/operators with direction/service-day quality tests.
- [ ] 1.4 Add fleet-work and third-domain fixtures using existing source/import contracts.
- [ ] 1.5 Test package updates, failed imports, partial installation, ownership and unsupported provider diagnostics.


- [ ] 3.1 Verify mapping chains, complete validation counts, duplicate rejection and native/external precondition separation under A52/A53/A63/A65.

## 103. Bus scenario expressibility and evidence

- [ ] 103.1 Specify and qualify versioned trip/stop occurrence resolver/reference binding, bounded context fan-out and operational event support; verify loops/adjacent platforms/midnight and next_stop change against actual canonical input traces (BUS03-BUS07).
