# Load test

`tasks-smoke.js` simulates 50 users who work at the same time: 80 % of their requests read tasks, 20 % create one, with
a pause of 0.5 to 1.5 s in between. After 30 s of warm-up it measures for 2 minutes.

It fails unless (SPEC § Session 5, requirement 8):

| Threshold | Why |
|---|---|
| 95 % of requests take less than 300 ms | the goal in the SPEC |
| less than 1 % of requests fail, warm-up included | the goal in the SPEC |
| more than 5000 requests during the measurement | without data, k6 reports the other thresholds as passed |

## Run it in the cluster

The k6 operator (`deploy/infrastructure/observability/k6-operator.yaml`) runs the script in a pod next to the app.

```bash
alias k='kubectl --context kind-taskhub'
k apply -k load
k -n observability get testrun tasks-smoke -w                              # until STAGE is "finished", about 3 minutes
k -n observability logs -l k6_cr=tasks-smoke,runner=true -c k6 --tail=60   # the result
k delete -k load
```

- "finished" only means that the run is over. The ✓ and ✗ in the log tell whether it passed.
- To run it again, delete it first. A TestRun runs only once.
- **Don't skip the delete.** It also removes the rule that lets k6 through the mesh to the API (`access.yaml`).
- Every run leaves 10 users `load-…` in the database, because the API can't delete users. Projects and tasks are removed.

During development, `k6 run load/tasks-smoke.js` tests an app on `localhost:8080`. Set `-e BASE_URL=…` for another
address. Those numbers don't count as a result, because app, database and k6 then compete without limits.

## Measure the app, not the laptop

Everything runs on one machine here, so k6 and all other programs take CPU from the app.

**Before the run**
- Plug in the laptop, close heavy programs, and don't build anything meanwhile.
- Don't merge anything. Flux would replace the pods in the middle of the run.
- Don't use `kubectl port-forward` for the measurement. It sends everything through one tunnel over the laptop, and
  always to the same pod.

**After the run**
- **Compare k6 with the app.** The app measures its own response times. In Grafana, *Explore → Prometheus*:
  `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{application="taskhub-api", uri=~"/api.*"}[2m])))`.
  If k6 reports a much higher p95, the time was lost outside the app: in k6, the sidecars or a busy machine.
- **Check the number of requests.** About 6000 is normal. Far fewer means that k6 or the app could not keep up.
- **Check the pod's limits.** Runtime dashboard: if the CPU is at its limit, the app itself is the bottleneck, and that
  is a real result.
- **Repeat it.** Compare two runs. If their p95 differs a lot, something else was using the machine.

## Reference setup

| | |
|---|---|
| Machine | Apple M4 Max, 128 GB; Docker Desktop with 12 CPUs and 25 GB |
| Cluster | kind, one node, with everything Flux installs |
| taskhub-api, notification-service | 1 pod each, limit 1 CPU and 768 MiB for taskhub-api |
| PostgreSQL | 3 instances, limit 1 CPU and 512 MiB each |
| Tracing | every request |

Result on 2026-12-29, with image `main-20`:

| | |
|---|---|
| p95, measured by k6 | 6 ms |
| p95, measured by the app | 5 ms |
| p99 / slowest request | 10 ms / 84 ms |
| Failed requests | 0 of 7084 |
| Requests during the measurement | 5994 (37 per second) |

The run before it passed too, with a p95 of 10 ms and 4 failed requests, although Flux replaced both pods meanwhile.
