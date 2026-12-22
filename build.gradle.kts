// Aforo API, Java 25 / Spring Boot 4: R1 pilot implementation (contract: r1-aforo-spec 1.0.0).
plugins {
    java
    jacoco
    id("org.springframework.boot") version "4.2.1"
    // Docker phase D3: GraalVM native image, applied only with -Paforo.native=true (see below).
    id("org.graalvm.buildtools.native") version "1.1.21" apply false
}

val nativeImage = providers.gradleProperty("aforo.native").map { it == "true" }.getOrElse(false)
if (nativeImage) apply(plugin = "org.graalvm.buildtools.native")

group = "dev.aforo"
version = "1.1.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

springBoot {
    // META-INF/build-info.properties: the version reported by /readyz.
    buildInfo()
}

repositories {
    mavenCentral()
}

val bom = dependencies.platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES)

dependencies {
    implementation(bom)
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    // ADR-0009: our own run-time OTLP span exporter (works in the native image too).
    implementation("io.opentelemetry:opentelemetry-exporter-otlp")
    implementation("com.nimbusds:nimbus-jose-jwt:10.5")
    implementation("org.bouncycastle:bcprov-jdk18on:1.85")
    implementation("com.networknt:json-schema-validator:1.5.9")
    implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml")
    runtimeOnly("org.postgresql:postgresql")
    runtimeOnly("com.h2database:h2")

    testImplementation(bom)
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.5.1")
    // Docker phase (D1): PostgreSQL 18 through Testcontainers, tag `docker` / AFORO_TEST_DB=postgres.
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial", "-parameters"))
    // -Werror for our sources only: Spring AOT generates raw-type code (native build, D3).
    if (!name.startsWith("compileAot")) options.compilerArgs.add("-Werror")
}

tasks.test {
    useJUnitPlatform {
        // Tests that need a real PostgreSQL (Testcontainers) run in the Docker phase only.
        if (System.getenv("AFORO_WITH_DOCKER") != "true") excludeTags("docker")
    }
    maxParallelForks = 1
    jvmArgs("-Xmx768m")
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    reports {
        xml.required = true
        html.required = true
    }
}

tasks.jacocoTestCoverageVerification {
    violationRules {
        rule {
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.85".toBigDecimal()
            }
        }
    }
}

// Contract resources inside the app (the app must run without the .aforo-spec clone).
// `syncContract` copies them from the pinned clone; `checkContract` (part of `check`) fails
// when the copies differ from the clone, and is skipped when the clone is absent.
val contractSource = layout.projectDirectory.dir(".aforo-spec/contract")
val contractTarget = layout.projectDirectory.dir("src/main/resources/aforo")
val contractFiles = mapOf(
    "openapi.yaml" to "openapi.yaml",
    "problems.yaml" to "problems.yaml",
    "seed/seed-v1.json" to "seed-v1.json",
)

tasks.register("syncContract") {
    group = "contract"
    description = "Copies openapi.yaml, problems.yaml and seed-v1.json from .aforo-spec/contract."
    val source = contractSource.asFile
    val target = contractTarget.asFile
    doLast {
        target.mkdirs()
        contractFiles.forEach { (from, to) ->
            source.resolve(from).copyTo(target.resolve(to), overwrite = true)
        }
    }
}

val checkContract = tasks.register("checkContract") {
    group = "verification"
    description = "Fails when the contract copies in src/main/resources/aforo differ from .aforo-spec."
    val source = contractSource.asFile
    val target = contractTarget.asFile
    doLast {
        if (!source.isDirectory) {
            logger.warn("checkContract skipped: ${source} not found (run `make spec`)")
            return@doLast
        }
        val stale = contractFiles.filter { (from, to) ->
            val copy = target.resolve(to)
            !copy.isFile || !copy.readBytes().contentEquals(source.resolve(from).readBytes())
        }
        if (stale.isNotEmpty()) {
            throw GradleException("Contract copies are stale: ${stale.values}. Run ./gradlew syncContract")
        }
    }
}

tasks.named("check") { dependsOn(checkContract) }

// Docker phase D3: OCI image with Cloud Native Buildpacks (Paketo), builder and run image pinned by
// digest (docs/docker-phase.md). `./gradlew bootBuildImage` -> aforo-l01:paketo (JVM);
// `./gradlew bootBuildImage -Paforo.native=true` -> aforo-l01:native (GraalVM native image).
tasks.named<org.springframework.boot.gradle.tasks.bundling.BootBuildImage>("bootBuildImage") {
    builder = "paketobuildpacks/builder-noble-java-tiny:0.0.246@sha256:db750b466bfe53bdf93c5288310c1aeff6cf67c10ee596171dc6db4acf917977"
    runImage = "paketobuildpacks/ubuntu-noble-run-tiny:0.0.179@sha256:aac76dcf1e03412b77c200a98d8b7702186caeb687d09c682b2f228c560eb67c"
    imageName = if (nativeImage) "aforo-l01:native" else "aforo-l01:paketo"
    environment.put("BP_JVM_VERSION", "25")
    // ADR-0011: no runtime CA-certificate helper. Its Go binary (ca-certificates buildpack 3.14.8,
    // Go stdlib 1.27.4) carried 5 High CVEs with no buildpack release yet; the app uses no
    // certificate bindings, and the run image's system CA store is unchanged.
    environment.put("BP_RUNTIME_CERT_BINDING_DISABLED", "true")
    if (nativeImage) {
        environment.put("BP_NATIVE_IMAGE", "true")
        // Bound the native-image compiler on a shared laptop (WSL capped at 24 GB).
        environment.put("BP_NATIVE_IMAGE_BUILD_ARGUMENTS", "-J-Xmx10g")
    }
}
