rootProject.name = "left4chat"

pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        // Only for what Central doesn't have, so that neither can pass off its own copy of the other's libraries.
        exclusiveContent {
            forRepository { maven("https://repo.papermc.io/repository/maven-public/") }
            filter { includeGroupAndSubgroups("io.papermc"); includeGroup("com.mojang"); includeGroup("net.md-5") }
        }
        // EssentialsX's own repository stops at 2.21.
        exclusiveContent {
            forRepository { maven("https://api.modrinth.com/maven") }
            filter { includeGroup("maven.modrinth") }
        }
    }
}

// Ranges such as "8.+" take the newest release when somebody runs `./gradlew dependencies --write-locks`, which
// left4ops does every week. Every other build uses the exact versions in the committed lockfiles.
val ranges = mutableSetOf<String>()
gradle.beforeProject {
    // Without this a missing lockfile would silently mean the newest versions.
    dependencyLocking.lockMode = LockMode.STRICT
    buildscript.dependencyLocking.lockMode = LockMode.STRICT
    listOf(buildscript.configurations, configurations).forEach { all ->
        all.configureEach {
            dependencies.all { if ("+" in version.orEmpty()) ranges += "$group:$name" }
            resolutionStrategy.activateDependencyLocking()
            resolutionStrategy.componentSelection.all {
                if (Regex("(?i)[.-](alpha|beta|rc|cr|m\\d|snapshot)").containsMatchIn(candidate.version) &&
                    "${candidate.group}:${candidate.module}" in ranges
                ) reject("not a release")
            }
        }
    }
}
