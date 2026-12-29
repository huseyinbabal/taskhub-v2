#!/usr/bin/env sh
# Renders every kustomization under deploy/ and checks it (SPEC § Session 4, gitops):
# kubeconform schema validation, and no Secret object in the output (Secrets are referenced by name only).
# Usage: deploy/check.sh        Needs kustomize (or kubectl) and kubeconform.
set -eu
cd "$(dirname "$0")"

render() {
    if [ ! -f "$1/kustomization.yaml" ]; then
        # Flux cluster directories: plain manifests, no kustomization.yaml until `flux bootstrap` adds flux-system/.
        for f in "$1"/*.yaml; do echo "---"; cat "$f"; done
    elif command -v kustomize >/dev/null; then kustomize build "$1"; else kubectl kustomize "$1"; fi
}

# Flux CRDs (Kustomization, GitRepository, Image*) are validated against the community CRD schema catalog.
crds='https://raw.githubusercontent.com/datreeio/CRDs-catalog/main/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json'

status=0
for dir in infrastructure infrastructure/postgres infrastructure/observability overlays/local clusters/local flux; do
    out=$(render "$dir") || { echo "FAIL $dir: kustomize build"; status=1; continue; }
    if printf '%s\n' "$out" | kubeconform -strict -summary -kubernetes-version 1.36.1 -schema-location default -schema-location "$crds" -; then
        echo "ok   $dir: kubeconform"
    else
        echo "FAIL $dir: kubeconform"
        status=1
    fi
    if printf '%s\n' "$out" | grep -Eq '^kind: Secret$'; then
        echo "FAIL $dir renders a Secret; reference it by name instead (deploy/kind/create-secrets.sh)"
        status=1
    else
        echo "ok   $dir: no Secret objects"
    fi
done
exit "$status"
