import com.github.gradle.node.npm.task.NpmTask
import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("bestnode.java-conventions")
    id("org.springframework.boot")
    alias(libs.plugins.node.gradle)
}

description = "BestNode server: accounts, tournaments, game arbitration and live spectating"

repositories {
    // chesslib is published on JitPack only; nothing else may come from there (ADR 0007).
    exclusiveContent {
        forRepository {
            maven("https://jitpack.io")
        }
        filter {
            includeGroup("com.github.bhlangonijr")
        }
    }
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation(project(":bestnode-protocol"))
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    // Accounts (F05, ADR 0023): Spring Security for WebFlux, mail over SMTP, BouncyCastle for Argon2id
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation(libs.bouncycastle)
    implementation(libs.chesslib)
    runtimeOnly("org.postgresql:r2dbc-postgresql")
    // JDBC only for Flyway (ADR 0008); an architecture rule keeps it out of the main code.
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("io.projectreactor:reactor-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation(libs.archunit.junit5)
    testImplementation(libs.embedded.postgres)
    testImplementation(platform(libs.embedded.postgres.binaries.bom))
    testRuntimeOnly("io.zonky.test.postgres:embedded-postgres-binaries-linux-amd64")
}

// The web UI (ADR 0009): built with the Node version below, tested with Vitest in `check`, and served from the
// jar's static resources.
val frontend = layout.projectDirectory.dir("src/main/frontend")
val frontendSources = listOf("src", "public", "index.html", "package.json", "package-lock.json", "tsconfig.json", "vite.config.ts")
    .map { frontend.file(it) }

node {
    version = "24.24.0"
    download = true
    npmInstallCommand = "ci"
    nodeProjectDir = frontend.asFile
}

val buildFrontend = tasks.register<NpmTask>("buildFrontend") {
    description = "Type-checks and bundles the web UI."
    dependsOn(tasks.npmInstall)
    val output = layout.buildDirectory.dir("frontend")
    args = listOf("run", "build")
    environment = mapOf("BESTNODE_UI_OUT" to output.get().asFile.absolutePath)
    inputs.files(frontendSources)
    outputs.dir(output)
}

val testFrontend = tasks.register<NpmTask>("testFrontend") {
    description = "Runs the web UI's Vitest tests."
    dependsOn(tasks.npmInstall)
    args = listOf("run", "test")
    inputs.files(frontendSources)
    inputs.dir(rootProject.layout.projectDirectory.dir("branding")) // palette.test.ts checks the logo files

    val marker = layout.buildDirectory.file("frontend-tests/passed")
    outputs.file(marker)
    doLast { marker.get().asFile.writeText("passed\n") }
}

tasks.processResources {
    from(buildFrontend) {
        into("static")
    }
}

tasks.check {
    dependsOn(testFrontend)
}
