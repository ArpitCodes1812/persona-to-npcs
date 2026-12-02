plugins {
    java
    id("com.gradleup.shadow") version "8.3.5"
}

group = "dev.livingvillagers"
version = "0.1.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Paper provides Gson at runtime, so nothing needs shading.
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")

    // The core package is plain Java, so tests run without a server.
    testImplementation("com.google.code.gson:gson:2.11.0")
    testImplementation(platform("org.junit:junit-bom:5.11.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
}

tasks.processResources {
    filesMatching("plugin.yml") { expand("version" to project.version) }
    // One source of truth for reaction templates, shared with the web API.
    from("../shared/reactions.json")
}

tasks.shadowJar {
    archiveClassifier.set("")
    archiveFileName.set("LivingVillagers-${project.version}.jar")
}

tasks.build { dependsOn(tasks.shadowJar) }
