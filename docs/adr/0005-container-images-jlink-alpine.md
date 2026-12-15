# ADR 0005: Container images use a jlink-trimmed JRE on Alpine

Status: accepted
Date: 2026-12-15

## Context

T23 (#28) requires one image per app that is under 300 MB, runs as UID 10001, and reuses its dependency layers after a code-only change (SPEC § Session 4, delivery). The obvious runtime bases are too big for taskhub-api, whose jar alone is 84 MB:

| Runtime base (linux/arm64, `docker image ls`) | Size | + taskhub-api |
|---|---|---|
| `eclipse-temurin:25-jre` (Ubuntu) | 357 MB | ~440 MB |
| `eclipse-temurin:25-jre-alpine` | 231 MB | ~315 MB |

The build also can't run on Alpine. `protobuf-maven-plugin` downloads `protoc` and the gRPC Java plugin as glibc binaries, which don't run on musl.

## Decision

Each `Dockerfile` has three stages, and every base image is pinned by digest:

1. **build**: `eclipse-temurin:25-jdk` (glibc). It runs `./mvnw -pl <app> -am package` with a BuildKit cache mount for `~/.m2`, then `java -Djarmode=tools -jar app.jar extract --layers`.
2. **jre**: `eclipse-temurin:25-jdk-alpine`. `jlink` links a runtime from these modules: `java.se`, `jdk.unsupported`, `jdk.management`, `jdk.crypto.cryptoki`, `jdk.naming.dns` and `jdk.zipfs`. It uses `--strip-debug --no-man-pages --no-header-files`. The JDK ships no `jmods`; jlink links from the run-time image (JEP 493). The result is 98 MB.
3. **runtime**: `alpine:3.22` with the linked JRE. It adds the Boot layers in order (`dependencies`, `spring-boot-loader`, `snapshot-dependencies`, `application`), and runs as `10001:10001` with `java -XX:MaxRAMPercentage=75 -jar app.jar` in exec form, so the JVM gets SIGTERM.

The module list is `java.se` plus a few `jdk.*` modules rather than a `jdeps`-computed minimum. Running `jdeps` over a Boot fat jar is unreliable, and a missing module only shows up at runtime, on the code path that needs it. `java.se` costs a few MB more and removes that risk.

## Consequences

- taskhub-api is 190 MB and notification-service is 145 MB.
- After a code-only change, only the `application` layer (~170 kB) changes. The Maven build is reproducible (fixed jar timestamps), so an unchanged class gives an identical layer.
- There's no shell-less "distroless" hardening: Alpine keeps `sh` and `apk`. Revisit this if the Trivy scan (T24) or the cluster policy asks for less.
- musl: Netty's native epoll transport is glibc-only, so it falls back to NIO. The JVM prints a `System::loadLibrary` native-access warning at startup, which is harmless.
- A new JDK module dependency (e.g. a library using `jdk.httpserver`) means adding it to the `jlink` list in both Dockerfiles.
- Bumping a base image means updating its digest. Renovate or Dependabot can automate that later.
