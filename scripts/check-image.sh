#!/usr/bin/env sh
# Checks a built app image against SPEC § Session 4 (delivery): runs as UID 10001 and stays under 300 MB.
# Usage: scripts/check-image.sh <image>
set -eu

image="${1:?usage: $0 <image>}"
max_bytes=$((300 * 1000 * 1000))
status=0

uid=$(docker run --rm --entrypoint id "$image" -u)
if [ "$uid" = "10001" ]; then
    echo "ok   $image runs as UID $uid"
else
    echo "FAIL $image runs as UID $uid, expected 10001"
    status=1
fi

size=$(docker image inspect "$image" --format '{{.Size}}')
if [ "$size" -lt "$max_bytes" ]; then
    echo "ok   $image is $((size / 1000 / 1000)) MB (< 300 MB)"
else
    echo "FAIL $image is $((size / 1000 / 1000)) MB, limit is 300 MB"
    status=1
fi

exit "$status"
