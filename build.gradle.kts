plugins {
    java
}

group = "com.infinite"
version = "1.0.0"

val paperVersion = "26.2.build.135-stable"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    // Loaded at runtime by Paper's library loader (see plugin.yml "libraries")
    compileOnly("com.zaxxer:HikariCP:6.3.0")

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("com.zaxxer:HikariCP:6.3.0")
    testImplementation("org.xerial:sqlite-jdbc:3.50.3.0")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

tasks.test {
    useJUnitPlatform()
    systemProperty("infinite.longsim", System.getProperty("infinite.longsim", "false"))
    systemProperty("infinite.simhours", System.getProperty("infinite.simhours", "100"))
    maxHeapSize = "2g"
    testLogging { events("failed"); showStandardStreams = false; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("plugin.yml") { expand(props) }
}

tasks.jar {
    archiveFileName.set("INFINITE-${project.version}.jar")
}
