plugins {
    java
    id("org.springframework.boot") version "4.1.2"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "io.github.ggaleano47"
version = "0.1.0"
description = "Policy coverage service: thread-safe claims and coverage transfers, plus three reproducible JVM incidents"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

// Load generator: plain JDK code (java.net.http + virtual threads), kept apart from the service.
val loadtest = sourceSets.create("loadtest")

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

tasks.bootJar {
    archiveFileName = "policy-coverage.jar"
}

tasks.register<JavaExec>("loadTest") {
    group = "application"
    description = "Sends claims, bulk claims and coverage transfers to a running service and prints throughput every second."
    classpath = loadtest.runtimeClasspath
    mainClass = "io.github.ggaleano47.coverage.loadtest.LoadGenerator"
    args(
        providers.gradleProperty("baseUrl").getOrElse("http://localhost:8080"),
        providers.gradleProperty("seconds").getOrElse("60"),
        providers.gradleProperty("workers").getOrElse("32"),
        providers.gradleProperty("largeBulks").getOrElse("true"),
    )
}
