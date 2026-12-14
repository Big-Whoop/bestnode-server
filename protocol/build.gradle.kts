plugins {
    id("bestnode.java-conventions")
    `java-library`
    `maven-publish`
}

// Its own version: raised with every change, because the Nexus repository refuses to publish a version twice.
version = "0.13.0"
description = "The messages between a BestNode client and server. Plain Java, no Spring."

java {
    withSourcesJar()
    withJavadocJar()
}

dependencies {
    // Annotations only; the server and the client bring their own Jackson.
    api(libs.jackson.annotations)

    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testImplementation("tools.jackson.core:jackson-databind")
}

publishing {
    publications {
        create<MavenPublication>("protocol") {
            from(components["java"])
            pom {
                name = "BestNode protocol"
                description = project.description
                url = "https://github.com/Big-Whoop/bestnode-server"
                licenses {
                    license {
                        name = "Apache-2.0"
                        url = "https://www.apache.org/licenses/LICENSE-2.0"
                    }
                }
            }
        }
    }
    repositories {
        // Peter's Nexus in the homelab until Maven Central (F08, ADR 0020): readable without a login in the
        // LAN, plain HTTP. The publish workflow passes the user and password of the publishing account.
        maven {
            name = "BestNodeNexus"
            url = uri("http://truenas.lan.fahsel.ch:8081/repository/maven-releases/")
            isAllowInsecureProtocol = true
            credentials {
                username = System.getenv("NEXUS_USER")
                password = System.getenv("NEXUS_PASSWORD")
            }
        }
    }
}

tasks.javadoc {
    // Record components and enum constants explain themselves; doclint checks everything else.
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}
