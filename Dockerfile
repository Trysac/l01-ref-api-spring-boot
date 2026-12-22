# syntax=docker/dockerfile:1
# Docker phase (odd/tasks/docker-phase.md D3). Official Eclipse Temurin JRE pinned as tag@digest
# (docs/docker-phase.md). The boot jar is built on the host first (`make image` runs
# `./gradlew bootJar`; tests run in `make ci`): downloading Gradle inside the build timed out
# (E-docker-1). The jar is unpacked in layers; the runtime is the JRE, non-root, no build tools.
# ADR-0010: a JDK 25 AOT cache (app.aot) from a training start at build time halves startup.
FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb AS layers
WORKDIR /src
COPY build/libs/*[0-9].jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination /out

FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
WORKDIR /app
# The Temurin image lags the Ubuntu security archive (Trivy: CVE-2026-150246 HIGH in login/passwd in
# wave 1; 9 MEDIUM with a fix in dpkg/perl-base in wave 3), so every pending Ubuntu update is applied
# at build time (ADR-0011, docs/security-notes.md).
RUN apt-get update && apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 aforo && useradd --system --uid 10001 --gid aforo --no-create-home aforo
COPY --from=layers /out/dependencies/ ./
COPY --from=layers /out/spring-boot-loader/ ./
COPY --from=layers /out/snapshot-dependencies/ ./
COPY --from=layers /out/application/ ./
# ADR-0010 amendment 2: G1, not the SerialGC that JVM ergonomics picks for containers under 1792 MiB.
ENV SERVER_ADDRESS=0.0.0.0 SERVER_PORT=8080 JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+ExitOnOutOfMemoryError -XX:+UseG1GC"
# Training start (in-memory H2, stops after the context refresh) records the AOT cache.
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar app.jar
USER 10001:10001
EXPOSE 8080
# Trivy DS-0026: the image carries its own readiness check (compose.yaml defines the same one).
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=6 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /readyz HTTP/1.0\\r\\n\\r\\n' >&3 && head -1 <&3 | grep -q ' 200 '"]
ENTRYPOINT ["java", "-XX:AOTCache=app.aot", "-jar", "app.jar"]
