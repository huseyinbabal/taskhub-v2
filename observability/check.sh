#!/usr/bin/env sh
# Checks the alert rules (SPEC § Session 5, requirement 6): valid, behaving as their unit tests say, and each one
# linked to its own entry in docs/runbook.md.
# Usage: observability/check.sh        Needs promtool (comes with Prometheus).
set -eu
cd "$(dirname "$0")"
rules=alerts/taskhub.rules.yaml
runbook=../docs/runbook.md
url=https://github.com/huseyinbabal/taskhub-v2/blob/main/docs/runbook.md

promtool check rules "$rules"
promtool test rules alerts/taskhub.rules.test.yaml

status=0
for alert in $(sed -n 's/^ *- alert: *//p' "$rules"); do
    anchor=$(printf '%s' "$alert" | tr '[:upper:]' '[:lower:]')
    if ! grep -qx "## $alert" "$runbook"; then
        echo "FAIL $alert: no entry in docs/runbook.md"
        status=1
    elif ! grep -q "runbook_url: $url#$anchor\$" "$rules"; then
        echo "FAIL $alert: no runbook_url that ends in #$anchor"
        status=1
    else
        echo "ok   $alert: runbook entry"
    fi
done
exit "$status"
