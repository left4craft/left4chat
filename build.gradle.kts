plugins {
    java
    alias(libs.plugins.shadow)
}

group = "me.sisko"
version = "2.3.0"
description = "Cross-server chat, private messages, AFK and Discord sync for Left4Craft"

java {
    // Paper's API class files are major version 69 (Java 25), so the
    // compiler has to be at least 25 to read them.
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

dependencies {
    // Provided by the server. Also puts Adventure, Gson and Guava on the
    // compile classpath, none of which get shaded.
    compileOnly(libs.paper.api)

    // Permissions, primary groups and chat prefixes. Replaces Vault, which was
    // only ever a thin wrapper over this.
    compileOnly(libs.luckperms.api)

    // Nicknames. Built from the sibling left4craft/Nicky repository; refresh
    // with `./gradlew -p ../Nicky build && cp ../Nicky/build/libs/Nicky-*.jar libs/`.
    compileOnly(files("libs/Nicky-2.0.0.jar"))

    // /back, homes and money on Survival, and the plot limit on Creative.
    compileOnly(libs.essentialsx) { isTransitive = false }
    compileOnly(libs.plotsquared) { isTransitive = false }
    compileOnly(libs.guice) { isTransitive = false } // in PlotSquared's API

    testImplementation(libs.paper.api)
    testImplementation(files("libs/Nicky-2.0.0.jar"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)

    implementation(libs.jedis)
    implementation(libs.hikaricp)
    implementation(libs.postgresql)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 25
    options.compilerArgs.addAll(listOf("-Xlint:all", "-parameters"))
}

tasks.test {
    useJUnitPlatform()
    // Otherwise Gradle keeps the result of a run without a database.
    inputs.property("testPostgresPort", providers.environmentVariable("TEST_POSTGRES_PORT").orElse(""))
}

tasks.processResources {
    val props = mapOf("version" to version)
    inputs.properties(props)
    filesMatching("paper-plugin.yml") { expand(props) }
}

tasks.shadowJar {
    archiveClassifier = ""

    // Several plugins on this network ship Redis clients, connection pools and
    // Postgres drivers of their own. Keeping ours under our package stops them
    // fighting over the classpath.
    listOf(
        "redis.clients",
        "org.apache.commons.pool2",
        "org.json",
        "io.github.resilience4j",
        "io.vavr",
        "com.zaxxer.hikari",
        "org.postgresql",
    ).forEach { relocate(it, "me.sisko.left4chat.lib.$it") }

    dependencies {
        // All provided by Paper.
        exclude(dependency("org.slf4j:.*"))
        exclude(dependency("com.google.code.gson:.*"))
        // Compile-time-only annotation stubs pulled in transitively.
        exclude(dependency("com.google.errorprone:.*"))
        exclude(dependency("org.checkerframework:.*"))
    }

    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/maven/**")
    exclude("com/google/errorprone/**")

    // The service-file transformer has to see every copy of
    // META-INF/services/java.sql.Driver before it can merge them. Of everything
    // else one copy is enough, and with two the jar comes out different every time.
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

tasks.jar {
    // Only the shaded jar is installable; keep the thin one out of the way.
    archiveClassifier = "thin"
}
