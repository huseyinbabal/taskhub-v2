# syntax=docker/dockerfile:1
# notification-service image (SPEC § Session 4, delivery; ADR 0005). Build from the repository root:
#   docker build -f notification-service/Dockerfile -t notification-service .

# 0. Optional Maven repository seed. Empty by default; CI overrides it with `--build-context m2=$HOME/.m2` so the
#    build reuses the runner's cached artifacts instead of downloading them all from Maven Central again.
FROM scratch AS m2

# 1. Build the jar. glibc-based on purpose: protoc and the gRPC codegen plugin are glibc binaries. Runs on the build
#    machine's platform: the jar is architecture-independent, so a multi-arch build compiles it once, natively.
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 --mount=type=bind,from=m2,target=/tmp/m2-seed \
    cp -a /tmp/m2-seed/. /root/.m2/ \
    && ./mvnw -B -q -pl notification-service -am package -Dmaven.test.skip=true -Djacoco.skip=true \
    && cp notification-service/target/notification-service-*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --destination /extracted

# 2. A trimmed Java runtime, linked on Alpine (musl) to match the runtime stage.
FROM eclipse-temurin:25-jdk-alpine@sha256:22edbb1021420ae6e248519d1af07577742314d67d4c60fcbb2e285b7e47fa78 AS jre
RUN jlink --add-modules java.se,jdk.unsupported,jdk.management,jdk.crypto.cryptoki,jdk.naming.dns,jdk.zipfs \
          --strip-debug --no-man-pages --no-header-files --output /jre

# 3. Runtime: Alpine + the linked JRE + the layered app, least-changing layers first.
FROM alpine:3.22@sha256:49340b346798875b5592e5d420241f2f9cfba5f47e62ebb1446a1b34734e898f AS runtime
ENV JAVA_HOME=/opt/java PATH=/opt/java/bin:$PATH
COPY --from=jre /jre /opt/java
# apk upgrade: take Alpine security fixes released after the pinned base digest (the Trivy gate fails on them).
RUN apk upgrade --no-cache \
    && addgroup -S -g 10001 app && adduser -S -D -H -u 10001 -G app app
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER 10001:10001
# gRPC, then Actuator
EXPOSE 9090 8081
# exec form: java is PID 1 and gets SIGTERM directly, so Boot's graceful shutdown runs on `docker stop`.
# --enable-native-access: Netty loads native code, and the JVM would print a plain-text warning into the JSON logs.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "--enable-native-access=ALL-UNNAMED", "-jar", "app.jar"]
