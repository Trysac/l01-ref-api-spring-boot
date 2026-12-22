# syntax=docker/dockerfile:1
# Docker phase (odd/tasks/docker-phase.md D3). Official Eclipse Temurin JRE pinned as tag@digest
# (docs/docker-phase.md). The boot jar is built on the host first (`make image` runs
# `./gradlew bootJar`; tests run in `make ci`): downloading Gradle inside the build timed out
# (E-docker-1). The jar is unpacked in layers; the runtime is the JRE, non-root, no build tools.
# ADR-0010: a JDK 25 AOT cache (app.aot) from a training start at build time halves startup.
FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:4d4dcd22a86e89648ddee73ca484ae307df38d26c33a7475fe0b0458d2da2c0e AS layers
WORKDIR /src
COPY build/libs/*[0-9].jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination /out

FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:4d4dcd22a86e89648ddee73ca484ae307df38d26c33a7475fe0b0458d2da2c0e
WORKDIR /app
# Trivy found CVE-2026-150246 (HIGH) in login/passwd 1:4.13+dfsg1-4ubuntu3.2 of the pinned base; the
# fixed Ubuntu packages are applied until the Temurin image is rebuilt (docs/docker-phase.md).
RUN apt-get update && apt-get install -y --no-install-recommends --only-upgrade login passwd \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 aforo && useradd --system --uid 10001 --gid aforo --no-create-home aforo
COPY --from=layers /out/dependencies/ ./
COPY --from=layers /out/spring-boot-loader/ ./
COPY --from=layers /out/snapshot-dependencies/ ./
COPY --from=layers /out/application/ ./
ENV SERVER_ADDRESS=0.0.0.0 SERVER_PORT=8080 JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+ExitOnOutOfMemoryError"
# Training start (in-memory H2, stops after the context refresh) records the AOT cache.
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:AOTCache=app.aot", "-jar", "app.jar"]
