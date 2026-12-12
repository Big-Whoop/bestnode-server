import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("bestnode.java-conventions")
    id("org.springframework.boot")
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
    implementation(libs.chesslib)
    runtimeOnly("org.postgresql:r2dbc-postgresql")
    // JDBC only for Flyway (ADR 0008); an architecture rule keeps it out of the main code.
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("io.projectreactor:reactor-test")
    testImplementation(libs.archunit.junit5)
    testImplementation(libs.embedded.postgres)
    testImplementation(platform(libs.embedded.postgres.binaries.bom))
    testRuntimeOnly("io.zonky.test.postgres:embedded-postgres-binaries-linux-amd64")
}
