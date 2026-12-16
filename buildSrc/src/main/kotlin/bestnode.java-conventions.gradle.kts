import org.springframework.boot.gradle.plugin.SpringBootPlugin

// Shared by every module: Java 25, Maven Central, versions from the Spring Boot BOM, JUnit Platform.
plugins {
    java
}

group = "ch.fahsel.bestnode"
version = "0.1.0-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // The BOM manages test versions everywhere; modules that ship Spring add it to implementation themselves.
    testImplementation(platform(SpringBootPlugin.BOM_COORDINATES))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // a failure shows its whole message in the build's output (for WebTestClient the request and the response), so
    // that a failure on a CI runner can be understood from the log alone
    testLogging {
        events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
