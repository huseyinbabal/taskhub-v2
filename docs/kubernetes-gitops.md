# Kubernetes and GitOps

Flux keeps the cluster equal to `main` (SPEC § Session 4, `gitops`). Nobody runs `kubectl apply` against the apps;
rolling back means reverting a commit. The manifests and the kind setup are described in
[`deploy/README.md`](../deploy/README.md).

```
deploy/clusters/local/            # what Flux reconciles for the local cluster
├── flux-system/                  # written by `flux bootstrap` (controllers, GitRepository, root Kustomization)
├── infrastructure.yaml           # Kustomization → deploy/infrastructure (namespace, PostgreSQL)
└── apps.yaml                     # Kustomization → deploy/overlays/local, dependsOn: infrastructure
```

`flux-system` reconciles `deploy/clusters/local`, which creates the two Kustomizations:

- `infrastructure` waits until its objects are healthy (`wait: true`).
- `apps` only starts after `infrastructure` is Ready, and is Ready itself only once both Deployments are rolled out.
- Both have `prune: true`: removing a manifest from Git deletes the object.

## Bootstrap (one-time, by a human)

`flux bootstrap github` installs the controllers and adds a **deploy key** to the repository. It also **pushes a
commit straight to `main`** (`deploy/clusters/local/flux-system/`). Because it changes the repository and needs a
personal token, the agent doesn't run it.

1. Create the cluster and the Secrets ([`deploy/README.md`](../deploy/README.md)):
   ```bash
   kind create cluster --config deploy/kind/cluster.yaml
   kubectl create namespace taskhub
   deploy/kind/create-secrets.sh
   ```
2. Create a token for bootstrap. For a fine-grained PAT, limit it to this repository with **Administration: read and
   write** (to add the deploy key) and **Contents: read and write**. Export it only in your shell:
   ```bash
   export GITHUB_TOKEN=<token>
   ```
3. Bootstrap. The image automation controllers are included now, so T28 doesn't need a second bootstrap.
   `--read-write-key` lets Flux push image tag updates later.
   ```bash
   flux bootstrap github \
     --owner=huseyinbabal --repository=taskhub-v2 --personal \
     --branch=main --path=deploy/clusters/local \
     --components-extra=image-reflector-controller,image-automation-controller \
     --read-write-key
   ```
   If branch protection on `main` doesn't allow direct pushes, bootstrap's push fails. Run it as an admin with bypass,
   or bootstrap before turning protection on.
4. Check:
   ```bash
   flux get kustomizations          # flux-system, infrastructure, apps: all Ready
   kubectl -n taskhub get pods
   ```

The token is only needed for bootstrap. Afterwards Flux uses the deploy key, and the token can be revoked.

## Day to day

| Task | How |
|---|---|
| Deploy a change | Merge to `main`. Flux picks it up within the `GitRepository` interval (1 min) and applies it. |
| Deploy now | `flux reconcile kustomization apps --with-source` |
| See what Flux did | `flux get kustomizations`, `flux events`, `flux logs --kind=Kustomization --name=apps` |
| Roll back | `git revert` the commit and merge. Never `kubectl` by hand. |
| Pause during an incident | `flux suspend kustomization apps`, then `flux resume kustomization apps` |

### Manual changes don't stick

kustomize-controller re-applies every object on each reconciliation (every 10 min, or on `flux reconcile`), so
fields set in Git win. A `kubectl scale deploy/taskhub-api --replicas=3` goes back to the overlay's 1 on the next
reconciliation. Fields that Git doesn't set (for example an extra label) aren't reverted. Put everything that
matters in Git.

## Secrets

The Secrets `taskhub-db` and `taskhub-jwt` are not in Git, and Flux doesn't manage them. Create them before bootstrap
with `deploy/kind/create-secrets.sh`. Without them, PostgreSQL doesn't become Ready, and `infrastructure` stays
not-Ready and keeps retrying. A real environment would bring them in through an external secrets operator or SOPS.
That's not in V1.
