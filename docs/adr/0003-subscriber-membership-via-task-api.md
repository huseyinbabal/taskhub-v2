# ADR 0003: Subscriber project membership comes from task-api

Status: accepted
Date: 2026-12-08

## Context

SPEC § Session 3 says `SubscribeTaskEvents` needs a user token, and the stream only sees projects the user belongs to. notification-service has no database (V1), so it has to learn memberships from somewhere. T18 (#21) offered two options:

1. **A `project_ids` claim in the JWT.** taskhub-api writes the user's project ids into the token at login, and notification-service only reads the token.
2. **Ask task-api at subscribe time.** notification-service calls taskhub-api's existing REST API with the subscriber's own token.

## Decision

Option 2, chosen by the project owner on 2026-12-08.

- `JwtAuthInterceptor` runs on `SubscribeTaskEvents` only. It verifies the bearer token with the shared HS256 key (`JWT_SECRET`, same as taskhub-api), the same way taskhub-api does. A missing or invalid token gets `UNAUTHENTICATED`.
- `TaskApiProjectMembership` then asks taskhub-api, **forwarding the subscriber's token**, so task-api's own rules decide (members and admins can see a project):
  - Requested `project_ids`: `GET /api/v1/projects/{id}` for each one. 403 → `PERMISSION_DENIED`, 404 → `NOT_FOUND`, 401 → `UNAUTHENTICATED`. Other errors and timeouts (`taskhub.task-api.timeout`, 2 s) → `UNAVAILABLE`.
  - No `project_ids`: every page of `GET /api/v1/projects` (size 100). The stream gets exactly those projects. A user with no projects gets an empty stream, not every project.
- **A requested project the user isn't in fails the whole subscribe with `PERMISSION_DENIED`.** It is not silently filtered out, which mirrors REST's 403 and makes a typo'd id visible.

## Consequences

- taskhub-api and the token stay unchanged. A project created after login is visible on the next subscribe, with no re-login.
- **Runtime coupling:** subscribe depends on taskhub-api being reachable. If it isn't, subscribe fails with `UNAVAILABLE` and the client retries. Publish (task-api → notification-service) is unaffected. In the cluster (T29), the Istio `AuthorizationPolicy` has to allow notification-service → taskhub-api in addition to the publish direction.
- Membership is checked **once, when the stream opens**. A user removed from a project, or whose token expires, keeps the open stream until it ends (cancel, eviction, shutdown). The next subscribe sees the change. This is an accepted V1 gap; closing it would take a membership-change event or periodic re-checks.
- Admins listing "all of mine" get every project that exists at subscribe time, paged through 100 at a time.
