# ADR 0004: End-to-end tests live in their own module and start both apps as processes

Status: accepted
Date: 2026-12-08

## Context

T22 (#26) planned the cross-service `*E2EIT` inside taskhub-api, with notification-service as a test dependency. That doesn't work for two reasons:

- **Both apps share the package root `com.huseyin.taskhub`** (CLAUDE.md). taskhub-api's component scan covers all of notification-service's classes, and notification-service's scan covers taskhub-api's `notification` package. With both on one classpath, every `@SpringBootTest` in taskhub-api would also pick up `NotificationGrpcService`, the interceptors and `SubscriberRegistry`, and a gRPC server would start inside taskhub-api.
- **Each app's main artifact is the repackaged Spring Boot jar** (classes under `BOOT-INF/`), which can't be used as a normal dependency.

## Decision

The project owner chose this on 2026-12-08:

- A test-only Maven module **`e2e-tests`**, last in the reactor. It depends on both apps with every transitive dependency excluded. The dependency exists only so Maven builds the apps first and `dependency:properties` can pass their jar paths to Failsafe.
- Each `*E2EIT` starts the apps **as separate JVMs with `java -jar`**, the way they ship. PostgreSQL comes from Testcontainers, and the tests talk to the apps over real HTTP and gRPC. Process output goes to `e2e-tests/target/e2e-logs/`, and a failing assertion prints the last log lines.

## Consequences

- Nothing is shared between the apps' classpaths, and the test exercises the real artifacts, configuration (`JWT_SECRET`, CLI arguments) and shutdown behaviour.
- `./mvnw verify` gets about 10 s slower. Running only the E2E tests needs the apps built: `./mvnw -pl e2e-tests -am verify`.
- JaCoCo doesn't see code that runs in the child processes. Coverage stays measured in the app modules, and `e2e-tests` skips the gate.
- Each test starts the processes it needs, so the tests don't depend on their order.
