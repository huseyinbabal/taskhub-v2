# ADR 0008: Observability stack in the cluster, scraped over mTLS

Status: accepted
Date: 2026-12-29

## Context

Session 5 needs metrics, logs and traces of both services in one Grafana. SPEC § Repository layout also planned the
stack for `compose.yaml`. Two things in the cluster stand in the way of scraping: `/actuator/prometheus` on
taskhub-api needs a user token, and Istio refuses plaintext and denies every caller that no policy names (ADR 0007).

## Decision

- **Cluster only.** The stack runs on kind and not in compose, so there is one setup to maintain. In `dev` the apps
  log readable text and send no spans.
- **Five HelmReleases** in `deploy/infrastructure/observability`: Prometheus, Loki, Tempo, Alloy, Grafana. Loki and
  Tempo run as one process each, with a volume. The configuration we write ourselves lives in `observability/`.
- **Its own Flux Kustomization**, `observability`. It depends on `infrastructure`, and nothing depends on it.
- **taskhub-api serves Actuator on port 8081 in the cluster**, like notification-service. On that port
  `/actuator/prometheus` needs no user token. The Service doesn't expose the port. Where Actuator shares the API's port
  (local runs), the token stays required.
- **Prometheus is the only one allowed to scrape.** Its pod has an Istio sidecar that redirects no traffic and only
  writes the workload certificate to a volume. Prometheus presents that certificate when it scrapes, and an
  `AuthorizationPolicy` admits its ServiceAccount to port 8081. The rule can't name the path: Istio treats a port that
  no Service declares as TCP.

## Consequences

- Prometheus doesn't check which pod answers a scrape (`insecure_skip_verify`), because Istio certificates name a
  ServiceAccount and not a host.
- The rest of the stack is outside the mesh. Spans, and all traffic between Grafana, Loki, Tempo and Prometheus, are
  plaintext inside the cluster, and any pod can query them.
- Alloy reads the logs of every container on the node, through a read-only mount of `/var/log`.
- `traceId` is structured metadata in Loki and not a label. A label would create one stream per trace.
- Data is kept for 3 days (logs, traces) and 7 days (metrics). Grafana has no volume, so changes made in its UI are
  lost when the pod restarts.
