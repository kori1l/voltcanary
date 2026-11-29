## ADDED Requirements

### Requirement: ML Transport Matches The ASGI HTTP Server

Analytics ML training and inference SHALL use bounded HTTP/1.1 transport to the
current ML server without cleartext HTTP/2 upgrade attempts.

#### Scenario: Java sends training and inference requests to ML

- **WHEN** analytics sends valid training or inference JSON
- **THEN** HTTP negotiation SHALL NOT reject the request before body validation
- **AND** configured timeouts SHALL remain enforced.

### Requirement: ML Failures Have Safe Structural Diagnostics

ML validation diagnostics SHALL identify bounded field locations and error types.
Analytics transport failures SHALL identify operation, correlation and cause
classes. Diagnostics SHALL NOT expose request bodies, response bodies, header
secrets or exception input values.

#### Scenario: Request validation fails

- **WHEN** ML rejects a malformed request
- **THEN** operators SHALL see its structural location and validation type
- **AND** the rejected value SHALL NOT appear in logs.
