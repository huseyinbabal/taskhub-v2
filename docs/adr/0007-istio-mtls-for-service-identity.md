# ADR 0007: Istio mTLS for service-to-service identity

Status: accepted
Date: 2026-12-29

## Context

`PublishTaskEvent` has no credentials check in the application (SPEC § Session 3). In the cluster, something has to
make sure that only taskhub-api can call it. The options were a shared service token, TLS certificates managed by
the apps, or a service mesh.

## Decision

- **Istio in sidecar mode**: `base` and `istiod` 1.32.2 as Flux HelmReleases in `deploy/infrastructure/istio`. They
  belong to the `infrastructure` Kustomization, so istiod runs before any app pod is created.
- **Identity is the ServiceAccount.** Each app has its own, and its mTLS certificate carries it. `PeerAuthentication`
  is STRICT for the `taskhub` namespace, so plaintext calls to an app are refused.
- **Deny by default** (`deploy/base/istio-policies.yaml`). An empty `AuthorizationPolicy` denies everything, and these
  are the only exceptions:

  | Caller | May call |
  |---|---|
  | `taskhub/taskhub-api` | `PublishTaskEvent` on notification-service |
  | `istio-ingress/istio-ingress` | `SubscribeTaskEvents` on notification-service (the app also checks the user's JWT) |
  | `taskhub/notification-service` | `GET /api/v1/projects` and `/api/v1/projects/{id}` on taskhub-api (ADR 0003) |
  | `observability/prometheus` | `GET /actuator/prometheus` on both apps (ADR 0008) |

- **PostgreSQL stays outside the mesh.** Its pods opt out of injection, because the CloudNativePG operator runs outside
  the mesh and has to reach them.

## Consequences

- The apps contain no service credentials and no TLS code. Outside the cluster the gRPC channel is plaintext, and
  nothing protects `PublishTaskEvent` (known gap, SPEC § Session 3).
- A new service-to-service call is denied until a rule for it is merged.
- A policy change reaches open connections only once Envoy drains them, up to 45 s later.
- The STRICT mode and the policies don't cover PostgreSQL. What protects it is its password.
- **There is no ingress gateway in V1.** The subscribe rule names the identity a gateway has to use. Adding one also
  needs a rule that lets it call taskhub-api's REST API.
- `kubectl port-forward` connects inside the pod, behind the sidecar, so it bypasses mTLS and the policies. That keeps
  local access simple. It also means that anyone with port-forward rights on the namespace can publish events.
- Each app pod gets an extra proxy container and an init container that needs `NET_ADMIN` and `NET_RAW` to redirect
  traffic. The Istio CNI plugin would remove that need, at the price of another node component.
