# Identity Auth Contract

This contract describes the current identity-service and API Gateway auth surface.

## Roles

- `USER`: regular application user.
- `SUPPORT`: support/operator user. Alert support reads allow this role; ML writes do not.
- `ADMIN`: identity administrator. Required for `/auth/admin/**`.

The authoritative platform role enum is `common-security.UserRole`: `USER`,
`ADMIN`, `SUPPORT`. Identity persistence, user responses, verified JWT claims and
human principals retain that type. JWT role claims must be textual names from
this vocabulary. Unknown roles, workspace `OWNER`, legacy `VIEWER`, worker role
markers, numeric claims and boolean claims are rejected by token validation.
Admin role-update JSON also rejects non-textual and unsupported values.

Gateway authorization consumes the verified typed claims placed by its JWT
filter. Forwarded user-role headers are a transport projection, and an unverified
admin header grants no access. Workspace membership roles remain independent.
Device worker actors use `DeviceActorRole.VCL_WORKER` with authority from their
verified worker assertion; that marker cannot be converted to a human JWT role.

Resource ownership checks remain the responsibility of downstream services.
The gateway and user-facing services each authenticate the bearer access token.
Direct service requests require the same JWT. `X-User-*`, `X-Account-*`,
workspace and capability headers cannot authenticate or override verified
claims. Collector and internal-service credentials cannot authorize user APIs.
See the [consumer inventory](../architecture/08-security.md#identity-consumer-and-migration-inventory-2026-10-20).

## Public Endpoints

- `POST /auth/register`
- `POST /auth/login`
- `POST /auth/refresh`
- `POST /auth/logout`
- `POST /auth/forgot-password`
- `POST /auth/reset-password`
- `POST /auth/email-verification/request`
- `POST /auth/email-verification/confirm`

`/auth/logout` validates and revokes the supplied refresh token. `/auth/refresh` rotates refresh tokens and rejects reuse.

## Authenticated User Endpoints

- `GET /auth/me`
- `POST /auth/logout-all`
- `POST /auth/change-password`

These endpoints require `Authorization: Bearer <accessToken>`.

## Admin Endpoints

All admin endpoints require `Authorization: Bearer <accessToken>` for a user with role `ADMIN`.

- `GET /auth/admin/users`
- `PATCH /auth/admin/users/{userId}/status`
- `PATCH /auth/admin/users/{userId}/role`
- `DELETE /auth/admin/users/{userId}`
- `GET /auth/admin/users/{userId}/sessions`
- `POST /auth/admin/users/{userId}/sessions/revoke`

Supported statuses are `ACTIVE`, `DISABLED`, `LOCKED`, `PENDING_VERIFICATION`, and `DELETED`.

`DELETE /auth/admin/users/{userId}` is a soft delete. It sets the user status to
`DELETED`, revokes active refresh sessions, and syncs the downstream
device-service account lifecycle when lifecycle sync is enabled.

Inactive statuses (`DISABLED`, `LOCKED`, `PENDING_VERIFICATION`, `DELETED`) are
rejected for login and refresh. Existing access tokens are not revoked at the JWT
layer, but downstream services must enforce lifecycle state. Device-service
blocks `/accounts/current` and internal source existence for inactive accounts,
so old source tokens cannot continue ingestion after user deletion. For
`DELETED` accounts, device-service also soft-cleans the registry by
decommissioning owned devices and revoking owned data sources without
hard-deleting historical registry rows.

## Token Contract

Access tokens are JWTs signed with `RS256`.

Required JWT values:

- Header `kid`
- `iss=voltcanary-identity`
- `aud=voltcanary-api`
- `jti`
- `typ=access`
- `sub`
- `email`
- `role`
- `iat`
- `exp`

Identity signs tokens with the configured private key. API Gateway and shared validators verify using configured public keys in `kid=base64;kid2=base64` format.

Default TTLs:

- Access token: `900` seconds
- Refresh token: `2592000` seconds
- Password reset token: `900` seconds
- Email verification token: `86400` seconds

## Gateway Headers

For protected routes the gateway removes incoming client identity headers and sets these values from the validated access token:

- `X-User-Id`
- `X-User-Email`
- `X-User-Role`

## Error Shape

Identity-service generated errors use:

```json
{
  "code": "authentication_failed",
  "message": "Invalid email or password",
  "path": "/auth/login",
  "correlationId": "request-correlation-id",
  "timestamp": "2026-05-24T00:00:00Z"
}
```

Public login and token failures keep messages generic. Detailed failure reasons are kept in login audit records.
