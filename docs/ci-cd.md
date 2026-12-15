# CI/CD

How changes get from a pull request to images in GHCR (SPEC § Session 4, `delivery`). Deployment from GHCR to the
cluster is Flux's job (T26–T28).

## Pull requests: `.github/workflows/ci.yml`

Runs on every pull request. A new push to the PR cancels the run in progress.

| Check (job name) | What it does |
|---|---|
| `Maven verify` | `./mvnw -B verify -Pcoverage` runs every test level (unit, slice, `*IT` with Testcontainers, `*E2EIT`), Spotless and the JaCoCo gate. It then uploads the surefire, failsafe, JaCoCo and E2E logs as the `test-and-coverage-reports` artifact. |
| `Image taskhub-api`, `Image notification-service` | Builds the image without pushing it. `scripts/check-image.sh` checks UID 10001 and < 300 MB. Then a Trivy scan fails on any **fixable** HIGH or CRITICAL finding. |

### When Trivy fails

The log names the package, the CVE and the fixed version:

- **An Alpine package** (`busybox`, `libssl3`, …): the runtime stage runs `apk upgrade`, and CI always rebuilds that stage, so a re-run picks up fixes as soon as Alpine publishes them. If the fix isn't in the 3.22 repositories yet, bump the pinned `alpine` digest or version.
- **A Java library**: upgrade it through the Spring Boot BOM if the BOM manages it. If it's a transitive dependency the BOM doesn't manage, pin it in the parent `pom.xml` `dependencyManagement` with a comment saying when to drop the pin. Guava is an example. Pinning a version outside the BOM is an "ask first" change (CLAUDE.md).

## Merges to `main`: `.github/workflows/publish.yml`

Runs on every push to `main`, and on `v*.*.*` tags.

1. `Warm Maven cache` resolves the image builds' dependencies once and caches `~/.m2` for `main`. PR caches aren't visible to `main`. Parallel cold builds get HTTP 429 from Maven Central.
2. `Publish <app>`, once per app, builds and pushes `ghcr.io/<owner>/<repo>/<app>` (here `ghcr.io/huseyinbabal/taskhub-v2/taskhub-api` and `…/notification-service`) with these tags. The repository in the path keeps the names from colliding with packages other repositories own under the same account.

   | Tag | When | Example |
   |---|---|---|
   | `sha-<short>` | always | `sha-18e994f` |
   | `main-<run_number>` | push to `main`; numeric and increasing, so Flux's `ImagePolicy` can sort it | `main-42` |
   | `<version>` | push of a `vX.Y.Z` tag | `1.2.0` |

   Each image carries:
   - an **SPDX SBOM** and **SLSA provenance** (`mode=max`) as BuildKit attestations in the image index;
   - a **Sigstore-signed build provenance attestation** (`actions/attest-build-provenance`), stored on GitHub and pushed to GHCR next to the image.

### Checking a published image

```bash
# Tags and attestation manifests (SBOM + provenance) in the image index
docker buildx imagetools inspect ghcr.io/huseyinbabal/taskhub-v2/taskhub-api:main-42
docker buildx imagetools inspect ghcr.io/huseyinbabal/taskhub-v2/taskhub-api:main-42 --format '{{ json .SBOM }}' | head
# GitHub-signed provenance
gh attestation verify oci://ghcr.io/huseyinbabal/taskhub-v2/taskhub-api:main-42 --repo huseyinbabal/taskhub-v2
```

The attestations also appear in the repository's **Actions → Attestations** page, and on each package version in GHCR.

## One-time setup (done by a human)

The agent doesn't change these. They're repository settings (CLAUDE.md, "ask first").

### Branch protection on `main`

**Settings → Branches → Add branch ruleset**. A classic "branch protection rule" works the same way.

1. Target: the default branch (`main`). Enforcement: **Active**.
2. **Require a pull request before merging**, with **1** required approval. Optionally, also dismiss stale approvals when new commits are pushed.
3. **Require status checks to pass**, and require branches to be up to date. Add these checks, all from GitHub Actions. They appear in the list once they've run at least once:
   - `Maven verify`
   - `Image taskhub-api`
   - `Image notification-service`
4. **Block force pushes** and **restrict deletions**.
5. Leave the bypass list empty for now. T28 (Flux image automation) has to decide how Flux commits image tags under this rule: a deploy key with a bypass, or a branch plus an auto-merged PR.

Check it from the CLI:

```bash
gh api repos/huseyinbabal/taskhub-v2/rules/branches/main   # rulesets
gh api repos/huseyinbabal/taskhub-v2/branches/main/protection  # classic rule (404 when none)
```

### GHCR package visibility

The first publish creates the two packages under the repository owner, linked to this repository through the `org.opencontainers.image.source` label. Check **Packages → `<app>` → Package settings**:

- **Visibility.** If you set it to public, the kind cluster can pull without credentials. If it stays private, the cluster needs an image pull secret (T26).
- **Manage Actions access** should list this repository with **Write**, so later runs can push.
