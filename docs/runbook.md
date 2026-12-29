# Runbook

One entry per alert (`observability/alerts/taskhub.rules.yaml`). Firing alerts are listed in Grafana under
*Alerting → Alert rules*. Nobody is notified yet: the stack has no Alertmanager, because no destination is decided.

Before you start:

```bash
alias k='kubectl --context kind-taskhub'
k -n observability get secret grafana -o jsonpath='{.data.admin-password}' | base64 -d; echo
k -n observability port-forward svc/grafana 3000:80     # http://localhost:3000, user admin
```

The dashboards are in *Dashboards → TaskHub*. "RED" and "Runtime" below mean those two.

**Undo a bad release** by reverting it on `main`. Flux deploys the reverted build like any other. `kubectl rollout undo`
doesn't last, because Flux puts the state from Git back.

**Escalate** by opening a GitHub issue with the alert name, the start time, a link to a trace and what you already tried.
The repository owner takes it from there.

## TaskHubHighErrorRatio

**Means:** more than 2 % of REST requests got a 5xx answer for 5 minutes. Users see failures.

**Confirm:**
1. RED → *Error ratio* of taskhub-api shows which endpoints fail.
2. The status tells the kind of failure. In *Explore → Prometheus*:
   `sum by (uri, status) (rate(http_server_requests_seconds_count{job="taskhub", status=~"5.."}[5m]))`
3. The reason is in *Explore → Loki*:
   `{namespace="taskhub", container="taskhub-api"} | json | log_level=~"WARN|ERROR"`. Follow the link on a line to its
   trace.

**First actions:**
- **503, log says "Database timeout":** the database is slow or gone.
  - Check `k -n taskhub get cluster,pods`. The cluster should say "Cluster in healthy state".
  - Check Runtime → *Requests waiting for a connection*. If requests wait while the database is healthy, a slow query or
    a lock holds the connections.
- **500, log says "Unhandled exception":** a bug. If it started with a release, undo the release.

**Escalate** when the database is unhealthy and doesn't recover by itself within 10 minutes, or when the cause is a bug
that no release explains.

## TaskHubHighLatency

**Means:** for 10 minutes, the slowest 1 % of REST requests took longer than 500 ms. The API works, but feels slow.

**Confirm:**
1. RED → *p99 latency* shows whether one endpoint is slow or all of them. With little traffic, a few slow requests are
   enough to raise it.
2. Find slow requests in *Explore → Tempo*:
   `{resource.service.name="taskhub-api" && kind=server && duration>500ms}`. The trace shows where the time goes.

**First actions:**
- **All endpoints are slow:** look at Runtime. CPU near 100 % or a lot of time in GC means that the pod is too small for
  the load. Raise `replicas` in `deploy/overlays/local/kustomization.yaml`, through a PR.
- **Requests wait for a connection:** see *Database timeout* above.
- **The time is in `PublishTaskEvent`:** notification-service answers slowly. A request waits up to 500 ms for it. Go on
  with [TaskHubNotificationsFailing](#taskhubnotificationsfailing).
- **One endpoint is slow:** probably its query. If it started with a release, undo the release.

**Escalate** when it lasts longer than an hour, or when TaskHubHighErrorRatio fires as well.

## TaskHubNotificationsFailing

**Means:** for 2 minutes, taskhub-api could not hand more than 0.5 task events per second to notification-service.
Subscribers miss these events, and they are not sent again. The REST API is not affected. With little traffic the alert
stays silent even if every event is lost.

**Confirm:**
1. RED → *Publish calls by result* shows the reason, and *Tasks created and failed notifications* the share.
2. `k -n taskhub get pods -l app.kubernetes.io/name=notification-service` shows whether it runs.

**First actions:**
- **UNAVAILABLE, no ready pod:** look at `k -n taskhub describe deploy notification-service` and at the logs of the last
  crash, `k -n taskhub logs deploy/notification-service -c notification-service --previous`. If it was scaled down by
  hand, `flux --context kind-taskhub reconcile kustomization apps` restores it.
- **DEADLINE_EXCEEDED:** it runs but needs more than 500 ms. Look at its CPU and GC on Runtime. A few of these right after
  a deploy are normal.
- **PERMISSION_DENIED or UNAVAILABLE with a ready pod:** probably Istio. Check the latest changes to
  `deploy/base/istio-policies.yaml`.

**Escalate** when the pod is ready and the reason is still unclear after 30 minutes.

## TaskHubPodRestarting

**Means:** a container in namespace `taskhub` restarted within the last 15 minutes. That includes PostgreSQL and the Istio
sidecars. The alert ends by itself 15 minutes after the last restart.

**Confirm:** `k -n taskhub get pods` shows the restarts, and this shows the reason:

```bash
k -n taskhub describe pod <pod> | grep -A7 'Last State'
```

**First actions:**
- **OOMKilled:** the container used more memory than its limit. Compare *Heap in use* and *Memory outside the heap* on
  Runtime with the limit in `deploy/base/`. Raise the limit through a PR.
- **Error, with a Java exception at the end of `k -n taskhub logs <pod> -c <container> --previous`:** often a missing
  Secret or an unreachable database at startup. If it started with a release, undo the release.
- **Killed by its liveness probe** (`k -n taskhub get events --field-selector involvedObject.name=<pod>`): the app hung.
  Save the logs before the pod is replaced.
- **Many pods at once:** the node or Docker itself restarted. Nothing to do once all pods are ready.

**Escalate** when a container keeps restarting, or at once when it is PostgreSQL's primary.
