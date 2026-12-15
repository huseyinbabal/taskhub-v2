# Kubernetes and GitOps

Flux keeps the cluster equal to `main` (SPEC § Session 4, `gitops`). Nobody runs `kubectl apply` against the apps;
rolling back means reverting a commit. The manifests and the kind setup are described in
[`deploy/README.md`](../deploy/README.md).

```
deploy/clusters/local/            # what Flux reconciles for the local cluster
├── flux-system/                  # written by `flux bootstrap` (controllers, GitRepository, root Kustomization)
├── infrastructure.yaml           # Kustomization → deploy/infrastructure (namespace, PostgreSQL)
├── apps.yaml                     # Kustomization → deploy/overlays/local, dependsOn: infrastructure
└── image-automation.yaml         # ImageRepository/ImagePolicy per app + ImageUpdateAutomation (commits to main)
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
| Roll back | See [Rolling back](#rolling-back). Never `kubectl` by hand. |
| Pause during an incident | `flux suspend kustomization apps`, then `flux resume kustomization apps` |

## Image automation

1. `publish.yml` pushes `main-<run_number>` on every merge to `main` (`docs/ci-cd.md`).
2. Each `ImageRepository` scans GHCR every minute.
3. Each `ImagePolicy` picks the highest `main-<n>`, comparing numbers, so `main-10` beats `main-9`.
4. `ImageUpdateAutomation` rewrites the tags at the setter markers in `deploy/overlays/local/kustomization.yaml`
   and pushes the result to `main` as `fluxcdbot`, using the read-write deploy key from bootstrap.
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

## Secrets

The Secrets `taskhub-db` and `taskhub-jwt` are not in Git, and Flux doesn't manage them. Create them before bootstrap
with `deploy/kind/create-secrets.sh`. Without them, PostgreSQL doesn't become Ready, and `infrastructure` stays
not-Ready and keeps retrying. A real environment would bring them in through an external secrets operator or SOPS.
That's not in V1.
