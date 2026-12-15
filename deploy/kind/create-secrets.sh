#!/usr/bin/env sh
# Creates the Secrets the manifests reference by name, with fresh random values, in the current kube context.
# Nothing is written to disk or to Git (SPEC § Session 4: Secrets are never committed in plain text).
# Idempotent: existing Secrets are left alone, so the database password keeps matching the data volume.
set -eu
ns=taskhub
kubectl get namespace "$ns" >/dev/null 2>&1 || kubectl create namespace "$ns"

create() { # name, then key=value pairs
    name=$1; shift
    if kubectl -n "$ns" get secret "$name" >/dev/null 2>&1; then
        echo "secret/$name exists, kept"
        return
    fi
    args=""
    for pair in "$@"; do args="$args --from-literal=$pair"; done
    # shellcheck disable=SC2086
    kubectl -n "$ns" create secret generic "$name" $args
}

create taskhub-db username=taskhub "password=$(openssl rand -hex 24)"
# HS256 key shared by taskhub-api (signs) and notification-service (verifies); both require >= 32 bytes.
create taskhub-jwt "secret=$(openssl rand -base64 48)"
