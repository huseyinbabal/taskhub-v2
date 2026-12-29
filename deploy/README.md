# Deploy

Kubernetes manifests for TaskHub (SPEC § Session 4, `gitops`). Flux applies all of it. Installing Flux and the
day-to-day GitOps work are covered in [`docs/kubernetes-gitops.md`](../docs/kubernetes-gitops.md).

```
deploy/
├── flux/flux-instance.yaml    # Flux itself (Flux Operator), syncing deploy/clusters/local from main
├── clusters/local/            # Flux Kustomizations (infrastructure → database → apps, observability) and image automation
├── infrastructure/            # taskhub namespace + CloudNativePG operator (HelmRelease)
│   ├── istio/                 # Istio base + istiod (HelmReleases)
│   ├── observability/         # Prometheus, Loki, Tempo, Alloy, Grafana (HelmReleases; config in /observability)
│   └── postgres/              # the PostgreSQL Cluster (CloudNativePG), local only
├── base/                      # both apps: ServiceAccount, Service, Deployment, generated ConfigMap; Istio policies
├── overlays/local/            # kind: 1 replica each, image tags written by Flux image automation
├── kind/cluster.yaml          # local kind cluster "taskhub" (node image pinned)
├── kind/create-secrets.sh     # creates taskhub-jwt with a random value; nothing goes to Git
└── check.sh                   # kustomize build + kubeconform + "no Secret objects" for every directory
```

## Local cluster (kind)

Needs Docker with about 4 CPUs and 8 GB of memory, plus `kind`, `kubectl`, `helm`,
`flux` and `openssl`. Follow [Install Flux](../docs/kubernetes-gitops.md#install-flux-one-time-by-a-human). After
that, everything in this directory arrives through Flux:

```bash
flux get kustomizations                                     # infrastructure, database, apps, observability: Ready
kubectl -n taskhub get pods
kubectl -n taskhub port-forward svc/taskhub-api 8080:8080   # then use api.http against localhost:8080
```

Tear down with `kind delete cluster --name taskhub`.

The images come from GHCR (`ghcr.io/huseyinbabal/taskhub-v2/<app>`) and are multi-arch (amd64 + arm64), so kind on
Apple Silicon pulls them natively.

## PostgreSQL (CloudNativePG)

`infrastructure/postgres/cluster.yaml` declares one `Cluster` named `postgres` (PostgreSQL 17, 1 instance, 1Gi). The
operator creates:
- the pod, its PVC and the bootstrap of database `taskhub`, owned by user `taskhub`;
- the Services `postgres-rw` (primary, which taskhub-api uses), `postgres-ro` and `postgres-r`;
- the Secret `postgres-app` with `username`, `password` and `uri`. The password is generated in-cluster and never
  leaves it.

## Observability

Prometheus, Loki, Tempo, Alloy and Grafana run in namespace `observability` (ADR 0008). To open Grafana:

```bash
kubectl -n observability get secret grafana -o jsonpath='{.data.admin-password}' | base64 -d; echo
kubectl -n observability port-forward svc/grafana 3000:80   # http://localhost:3000, user admin
```

- **Dashboards:** *Dashboards → TaskHub*. **TaskHub RED** shows rate, error ratio and p99 latency per endpoint for both
  services. **TaskHub Runtime** shows what happens inside them: JVM memory, GC, CPU, threads, the database connection
  pool and Tomcat. Both come from `observability/dashboards/`; to change one, edit it in Grafana, export the JSON and
  commit it.
- **Alerts:** *Alerting → Alert rules*. What to do about each one is in the [runbook](../docs/runbook.md).
- **Traces:** *Explore → Tempo → Search*. "Logs for this span" on a span opens its log lines in Loki.
- **Logs:** *Explore → Loki*, for example `{namespace="taskhub", container="taskhub-api"} | json`. A line with a
  `traceId` links back to its trace.
- **Metrics:** *Explore → Prometheus*. `up{job="taskhub"}` shows whether both apps are scraped.

## Secrets

Manifests only reference Secrets by name, and no Secret object is ever committed. `deploy/check.sh` fails if one is
rendered. Each Secret below lives in namespace `taskhub`:

| Secret | Keys | Created by | Used by |
|---|---|---|---|
| `postgres-app` | `username`, `password` | CloudNativePG | taskhub-api (`SPRING_DATASOURCE_*`) |
| `taskhub-jwt` | `secret` (≥ 32 bytes) | `kind/create-secrets.sh` | taskhub-api (signs), notification-service (verifies) |

## Hardening and runtime settings (base)

- **Pods:**
  - `runAsNonRoot`, UID/GID 10001;
  - `seccompProfile: RuntimeDefault`;
  - no service account token mounted;
  - one ServiceAccount per app (its Istio identity, ADR 0007).
  - The PostgreSQL pods are hardened by the CloudNativePG operator's defaults (non-root, read-only root filesystem,
    no capabilities).
- **Containers:**
  - `readOnlyRootFilesystem` with an `emptyDir` on `/tmp`;
  - `allowPrivilegeEscalation: false`;
  - all capabilities dropped.
- **Probes** (`/actuator/health/*`; both apps serve Actuator on 8081):
  - a startup probe on liveness, with up to 3 minutes for JVM startup;
  - then liveness, and readiness for traffic.
- **Rollouts:** `RollingUpdate` with `maxUnavailable: 0`. A config change gets a new ConfigMap hash, which rolls the
  pods.
- **Resources:** requests and limits on every container. The JVM uses 75 % of the memory limit as heap.

## Checks

```bash
observability/check.sh   # alert rules, their unit tests and runbook entries; needs promtool
deploy/check.sh    # needs kustomize (or kubectl) and kubeconform
```
