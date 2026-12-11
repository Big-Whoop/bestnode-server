import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("bestnode.java-conventions")
    id("org.springframework.boot")
}

description = "BestNode server: accounts, tournaments, game arbitration and live spectating"

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation(project(":bestnode-protocol"))
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("io.projectreactor:reactor-test")
    testImplementation(libs.archunit.junit5)
}
