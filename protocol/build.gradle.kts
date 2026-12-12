plugins {
    id("bestnode.java-conventions")
    `java-library`
    `maven-publish`
}

// Its own version: raised with every change, because GitHub Packages refuses to publish a version twice.
version = "0.3.0"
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
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/Big-Whoop/bestnode-server")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }
    }
}

tasks.javadoc {
    // Record components and enum constants explain themselves; doclint checks everything else.
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}
