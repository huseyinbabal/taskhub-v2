// 50 users who read and create tasks at the same time (SPEC § Session 5, requirement 8). See load/README.md.
//   k6 run load/tasks-smoke.js
import http from 'k6/http';
import { check, fail, sleep } from 'k6';

const API = `${__ENV.BASE_URL || 'http://localhost:8080'}/api/v1`;
const VUS = 50;
const TEAMS = 10; // users with one project each; 5 VUs share one
const TASKS_PER_PROJECT = 30; // more than one page
const JSON_BODY = { 'Content-Type': 'application/json' };

export const options = {
  scenarios: {
    // A freshly started JVM is slow until its code is compiled. Failures count here, response times don't.
    warmup: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [{ duration: '30s', target: VUS }],
      gracefulRampDown: '5s',
      gracefulStop: '5s',
    },
    load: { executor: 'constant-vus', vus: VUS, startTime: '35s', duration: '2m' },
  },
  thresholds: {
    'http_req_duration{scenario:load}': ['p(95)<300'],
    http_req_failed: ['rate<0.01'],
    // Without any data the other thresholds pass. 50 VUs make about 6000 requests in 2 minutes.
    'http_reqs{scenario:load}': ['count>5000'],
    checks: ['rate>0.99'],
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};

function post(path, body, token, name = 'setup') {
  const headers = token ? { ...JSON_BODY, Authorization: `Bearer ${token}` } : JSON_BODY;
  return http.post(`${API}${path}`, JSON.stringify(body), { headers, tags: { name } });
}

function get(path, token, name) {
  return http.get(`${API}${path}`, { headers: { Authorization: `Bearer ${token}` }, tags: { name } });
}

function expect(response, status) {
  if (response.status !== status) {
    fail(`setup: ${response.request.method} ${response.url} answered ${response.status}: ${response.body}`);
  }
  return response.json();
}

function newTask(assigneeId) {
  return { title: 'Load test task', description: 'Created by load/tasks-smoke.js', priority: 'MEDIUM', assigneeId };
}

export function setup() {
  const run = Date.now();
  const teams = [];
  for (let i = 0; i < TEAMS; i++) {
    const username = `load-${run}-${i}`;
    // A throwaway account that exists only for this run.
    const password = `load-${run}`;
    const user = expect(post('/auth/register', { username, email: `${username}@example.com`, password }), 201);
    const token = expect(post('/auth/login', { username, password }), 200).accessToken;
    const projectId = expect(post('/projects', { name: `Load test ${run}` }, token), 201).id;
    const taskIds = [];
    for (let t = 0; t < TASKS_PER_PROJECT; t++) {
      taskIds.push(expect(post(`/projects/${projectId}/tasks`, newTask(user.id), token), 201).id);
    }
    teams.push({ userId: user.id, token, projectId, taskIds });
  }
  return teams;
}

export default function (teams) {
  const { userId, token, projectId, taskIds } = teams[__VU % teams.length];
  const tasks = `/projects/${projectId}/tasks`;
  const dice = Math.random();
  let response;
  let expected = 200;
  if (dice < 0.4) {
    response = get(`${tasks}?status=TODO&sort=createdAt,desc`, token, 'list project tasks');
  } else if (dice < 0.65) {
    response = get(`${tasks}/${taskIds[Math.floor(Math.random() * taskIds.length)]}`, token, 'get task');
  } else if (dice < 0.8) {
    response = get('/tasks?assignee=me', token, 'list my tasks');
  } else {
    response = post(tasks, newTask(userId), token, 'create task');
    expected = 201;
  }
  if (!check(response, { 'expected status': (r) => r.status === expected })) {
    console.error(`${response.request.method} ${response.url}: ${response.status} ${response.error} ${response.body}`);
  }
  sleep(0.5 + Math.random()); // a user looks at the result before the next click
}

export function teardown(teams) {
  // Deletes the tasks too. The API can't delete users, so they stay.
  for (const { token, projectId } of teams) {
    http.del(`${API}/projects/${projectId}`, null, { headers: { Authorization: `Bearer ${token}` } });
  }
}
