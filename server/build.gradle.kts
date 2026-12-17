import com.github.gradle.node.npm.task.NpmTask
import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("bestnode.java-conventions")
    id("org.springframework.boot")
    alias(libs.plugins.node.gradle)
}

description = "BestNode server: accounts, tournaments, game arbitration and live spectating"

// The server's own version line (F28, ADR 0047), independent of the client's: a release sets it from its dispatch
// (-Pbestnode.version=0.10.0); everything else is a snapshot of the next one.
version = providers.gradleProperty("bestnode.version").getOrElse("0.10.0-SNAPSHOT")

springBoot {
    // META-INF/build-info.properties: the version in hello, on the site settings and in /actuator/info
    buildInfo {
        excludes = setOf("time")
    }
}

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

// The server's launcher (F28, ADR 0047): a small program of its own, plain Java, outside the server application and
// its rules, like the client's (client ADR 1005); it starts the server version the server chose, in this JVM.
val launcher: SourceSet = sourceSets.create("launcher")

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
    // Swiss pairing by minimum-weight perfect matching (F36, ADR 0054)
    implementation(libs.jgrapht.core)
    // Site pages in Markdown, rendered and escaped on the server (F47, ADR 0063)
    implementation(libs.commonmark)
    implementation(libs.commonmark.tables)
    implementation(libs.commonmark.autolink)
    runtimeOnly("org.postgresql:r2dbc-postgresql")
    // JDBC only for Flyway (ADR 0008); an architecture rule keeps it out of the main code.
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(launcher.output)
    testImplementation("io.projectreactor:reactor-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation(libs.archunit.junit5)
    testImplementation(libs.embedded.postgres)
    testImplementation(platform(libs.embedded.postgres.binaries.bom))
    testRuntimeOnly("io.zonky.test.postgres:embedded-postgres-binaries-linux-amd64")
}

tasks.bootJar {
    manifest {
        attributes("Implementation-Version" to project.version)
    }
}

val launcherJar = tasks.register<Jar>("launcherJar") {
    description = "Packs the server's launcher (F28)."
    archiveFileName = "bestnode-server-launcher.jar"
    from(launcher.output)
    manifest {
        attributes("Main-Class" to "ch.fahsel.bestnode.launcher.Launcher", "Implementation-Version" to project.version)
    }
}

tasks.assemble {
    dependsOn(launcherJar)
}

// The web UI (ADR 0009): built with the Node version below, tested with Vitest in `check`, and served from the
// jar's static resources.
val frontend = layout.projectDirectory.dir("src/main/frontend")
val frontendSources = listOf("src", "public", "index.html", "package.json", "package-lock.json", "tsconfig.json", "vite.config.ts")
    .map { frontend.file(it) } + layout.projectDirectory.dir("src/main/resources/i18n") // the language files (F48)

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
