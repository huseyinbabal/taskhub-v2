# Kubernetes and GitOps

Flux keeps the cluster equal to `main` (SPEC § Session 4, `gitops`). Nobody runs `kubectl apply` against the apps;
rolling back means a Git change. The manifests themselves are described in [`deploy/README.md`](../deploy/README.md),
and the decisions in [ADR 0006](adr/0006-flux-operator-and-cloudnative-pg.md) and
[ADR 0007](adr/0007-istio-mtls-for-service-identity.md).

```
deploy/flux/flux-instance.yaml    # Flux itself (Flux Operator FluxInstance); applied once per cluster
deploy/clusters/local/            # what Flux reconciles for the local cluster (the FluxInstance's sync.path)
├── infrastructure.yaml           # Kustomizations "infrastructure" (namespace, CloudNativePG, Istio)
│                                 #   and "database" (PostgreSQL Cluster), in that order, plus "observability"
├── apps.yaml                     # Kustomization "apps" → deploy/overlays/local, dependsOn: database
└── image-automation.yaml         # ImageRepository/ImagePolicy per app + ImageUpdateAutomation (commits to main)
```

The FluxInstance creates `GitRepository/flux-system` (this repository, `main`, every 1 min) and
`Kustomization/flux-system` (`deploy/clusters/local`). That one creates the others, which run in this order:

1. **`infrastructure`**: the `taskhub` namespace, the CloudNativePG operator and Istio (HelmReleases, CRDs included).
   `wait: true` means Ready only once the operator and istiod run, so app pods always get their sidecar.
2. **`database`**: the CNPG `Cluster` `postgres`.
   - A CEL health check makes it Ready only when the Cluster reports `Ready=True`. Flux's generic check would pass
     a brand-new Cluster immediately.
   - `prune: false`, so deleting the file by mistake never deletes the data.
3. **`apps`**: both Deployments. Ready once they are rolled out. `prune: true`, so a manifest removed from Git is
   removed from the cluster.
4. **`observability`**: Prometheus, Loki, Tempo, Alloy and Grafana
   ([ADR 0008](adr/0008-observability-stack.md)). It waits for `infrastructure` and runs next to the other two.
   Nothing waits for it.

## Install Flux (one-time, by a human)

The Flux Operator installs and upgrades Flux from the `FluxInstance`. There's no `flux bootstrap`, and no Flux
controller manifests live in Git. The one secret Flux needs is a Git token, so these steps are yours.

1. Create the cluster and the JWT Secret ([`deploy/README.md`](../deploy/README.md)):
   ```bash
   kind create cluster --config deploy/kind/cluster.yaml
   kubectl create namespace taskhub
   deploy/kind/create-secrets.sh
   ```
2. Install the Flux Operator (pinned chart version):
   ```bash
   helm install flux-operator oci://ghcr.io/controlplaneio-fluxcd/charts/flux-operator \
     --version 0.64.0 --namespace flux-system --create-namespace --wait
   ```
3. Create the Git credentials. Image automation pushes tag commits to `main` with them. Use a fine-grained PAT for
   this repository with **Contents: read and write**, and never commit it:
   ```bash
   kubectl -n flux-system create secret generic flux-system \
     --from-literal=username=git --from-literal=password=<token>
   ```
4. Hand the cluster to Flux:
   ```bash
   kubectl apply -f deploy/flux/flux-instance.yaml
   kubectl -n flux-system wait fluxinstance/flux --for=condition=Ready --timeout=5m
   flux get kustomizations     # flux-system, infrastructure, database, apps, observability: all Ready after a few minutes
   ```

To upgrade Flux, change `spec.distribution.version` in `flux-instance.yaml` and apply it. Patch releases of `2.9.x`
roll out on their own.

## Day to day

| Task | How |
|---|---|
| Deploy a change | Merge to `main`. Flux picks it up within 1 min and applies it. |
| Deploy now | `flux reconcile kustomization apps --with-source` |
| See what Flux did | `flux get kustomizations`, `flux get helmreleases -A`, `flux events` |
| Database status | `kubectl -n taskhub get cluster.postgresql.cnpg.io postgres` |
| Roll back | See [Rolling back](#rolling-back). Never `kubectl` by hand. |
| Pause during an incident | `flux suspend kustomization apps`, then `flux resume kustomization apps` |

## Image automation

1. `publish.yml` pushes `main-<run_number>` on every merge to `main` (`docs/ci-cd.md`).
2. Each `ImageRepository` scans GHCR every minute.
3. Each `ImagePolicy` picks the highest `main-<n>`, comparing numbers, so `main-10` beats `main-9`.
4. `ImageUpdateAutomation` rewrites the tags at the setter markers in `deploy/overlays/local/kustomization.yaml`
   and pushes the result to `main` as `fluxcdbot`, using the `flux-system` Secret.
5. The `apps` Kustomization applies the new revision.

```bash
flux get images all                       # scanned tags, the chosen tag, the last automation run
```

The commit message contains `[skip ci]`. Without it, the tag commit would trigger `publish.yml` and publish another
`main-<n>`. Flux would then commit that one too, and so on, forever.

From a merge to the rollout, most of the time goes to `publish.yml`, which builds both images for two architectures.
After that, Flux needs up to about 3 minutes: one scan interval, then one automation interval, then one Git
interval.

## Rolling back

The tags in Git decide what runs, but with automation active, Git doesn't hold still. If you only revert the
`fluxcdbot` commit, the policy still points at the newest `main-<n>`, and Flux re-commits it within a minute. Pick
one of these:

- **Roll forward (preferred):** revert the *code* change and merge. That publishes a new `main-<n>` with the old
  behaviour, and automation rolls it out like any other release.
- **Pin to an older image:** suspend the automation, then revert the tag commit:
  ```bash
  flux suspend image update taskhub        # stops Flux from writing tags; the cluster keeps reconciling Git
  git revert <fluxcdbot commit> && git push  # or through a PR
  ```
  The `apps` Kustomization rolls back to the old tag. When the fix has been published,
  run `flux resume image update taskhub`.

## Manual changes don't stick

kustomize-controller re-applies every object on each reconciliation (every 10 min, or on `flux reconcile`), so
fields set in Git win. A `kubectl scale deploy/taskhub-api --replicas=3` goes back to the overlay's 1 on the next
reconciliation. Fields that Git doesn't set (for example an extra label) aren't reverted. Put everything that
matters in Git.

## Istio: who may call whom

The rules are in `deploy/base/istio-policies.yaml`, and the reasons in
[ADR 0007](adr/0007-istio-mtls-for-service-identity.md). Everything not listed there is denied. Changing or removing a
rule is a Git change like any other; Flux applies it with the `apps` Kustomization.

A changed rule takes effect within about 45 s, not instantly: connections that are already open keep the old rules until
Envoy drains them. Wait that long before you trust a manual check.

To check the mesh (`istioctl` 1.32):

```bash
istioctl x describe pod <notification-service pod> -n taskhub   # mTLS mode and the policies that apply
istioctl proxy-status                                           # both apps SYNCED with istiod
```

To see a denial, publish from a pod that runs under another ServiceAccount:

```bash
kubectl -n taskhub create serviceaccount intruder
kubectl -n taskhub run intruder --image=fullstorydev/grpcurl:v1.9.3-alpine \
  --overrides='{"spec":{"serviceAccountName":"intruder"}}' --command -- sleep 3600
kubectl -n taskhub cp taskhub-proto/src/main/proto intruder:/tmp/proto -c intruder
kubectl -n taskhub exec intruder -c intruder -- grpcurl -plaintext -import-path /tmp/proto \
  -proto notification/v1/notification.proto -d '{"event_id":"probe"}' \
  notification-service:9090 taskhub.notification.v1.NotificationService/PublishTaskEvent
# Code: PermissionDenied, Message: RBAC: access denied
kubectl -n taskhub delete pod/intruder serviceaccount/intruder
```

## Secrets

None are in Git, and none are rendered by any kustomization (`deploy/check.sh` enforces this). All of them live in
the cluster:

| Secret | Namespace | Created by |
|---|---|---|
| `flux-system` (Git token) | `flux-system` | you, step 3 above |
| `taskhub-jwt` | `taskhub` | `deploy/kind/create-secrets.sh` |
| `postgres-app` (DB owner credentials) | `taskhub` | the CloudNativePG operator, generated in-cluster |

A real environment would bring in `taskhub-jwt` and the Git token through an external secrets operator or SOPS.
That's not in V1.
