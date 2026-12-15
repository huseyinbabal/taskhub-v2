# Deploy

Kubernetes manifests for TaskHub (SPEC § Session 4, `gitops`). Flux takes over applying them in T27. Until then,
the local cluster is set up by hand, as below.

```
deploy/
├── kind/cluster.yaml          # local kind cluster "taskhub" (node image pinned)
├── kind/create-secrets.sh     # creates the Secrets with random values; nothing goes to Git
├── infrastructure/            # namespace + single-replica PostgreSQL (local only); applied before the apps
├── base/                      # both apps: ServiceAccount, Service, Deployment, generated ConfigMap
├── overlays/local/            # kind: 1 replica each, image tags
└── check.sh                   # kustomize build + kubeconform + "no Secret objects" for every kustomization
```

## Local cluster (kind)

Needs Docker with about 4 CPUs and 6 GB of memory (more once Istio arrives in T29), plus `kind`, `kubectl` and
`openssl`.

```bash
kind create cluster --config deploy/kind/cluster.yaml     # context: kind-taskhub
kubectl apply -k deploy/infrastructure                      # namespace taskhub + PostgreSQL
deploy/kind/create-secrets.sh                               # taskhub-db, taskhub-jwt (kept if they exist)
kubectl -n taskhub rollout status statefulset/postgres
kubectl apply -k deploy/overlays/local
kubectl -n taskhub rollout status deploy/taskhub-api deploy/notification-service
kubectl -n taskhub port-forward svc/taskhub-api 8080:8080   # then use api.http against localhost:8080
```

Tear down with `kind delete cluster --name taskhub`.

The images come from GHCR (`ghcr.io/huseyinbabal/taskhub-v2/<app>`) and are multi-arch (amd64 + arm64), so kind on
Apple Silicon pulls them natively. To try a local build without publishing, build the image, tag it with the
overlay's tag and load it:

```bash
docker build -f taskhub-api/Dockerfile -t ghcr.io/huseyinbabal/taskhub-v2/taskhub-api:<tag> .
kind load docker-image --name taskhub ghcr.io/huseyinbabal/taskhub-v2/taskhub-api:<tag>
```

## Secrets

Manifests only reference Secrets by name, and no Secret object is ever committed. `deploy/check.sh` fails if one is
rendered. Each Secret below lives in namespace `taskhub`:

| Secret | Keys | Used by |
|---|---|---|
| `taskhub-db` | `username`, `password` | PostgreSQL (`POSTGRES_USER`/`POSTGRES_PASSWORD`), taskhub-api (`SPRING_DATASOURCE_*`) |
| `taskhub-jwt` | `secret` (≥ 32 bytes) | taskhub-api (signs), notification-service (verifies subscriber tokens) |

`create-secrets.sh` never replaces an existing Secret. The database password has to keep matching the data that's
already in the PostgreSQL volume. To rotate the password, delete the Secret and the `data-postgres-0` PVC together.

## Hardening and runtime settings (base)

- **Pods:**
  - `runAsNonRoot`; UID/GID 10001 (PostgreSQL: 70);
  - `seccompProfile: RuntimeDefault`;
  - no service account token mounted;
  - one ServiceAccount per app (Istio identities, T29).
- **Containers:**
  - `readOnlyRootFilesystem` with an `emptyDir` on `/tmp`;
  - `allowPrivilegeEscalation: false`;
  - all capabilities dropped.
- **Probes** (`/actuator/health/*`; notification-service serves Actuator on 8081):
  - a startup probe on liveness, with up to 3 minutes for JVM startup;
  - then liveness, and readiness for traffic.
- **Rollouts:** `RollingUpdate` with `maxUnavailable: 0`. A config change gets a new ConfigMap hash, which rolls the
  pods.
- **Resources:** requests and limits on every container. The JVM uses 75 % of the memory limit as heap.

## Checks

```bash
deploy/check.sh    # needs kustomize (or kubectl) and kubeconform
```
