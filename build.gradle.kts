plugins {
    id("com.android.application") version "8.8.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.0.21" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
}

// Unused Kotlin code (imports, parameters, private members) in every module, tests included.
// Android Lint doesn't look for it; unused resources are up to its UnusedResources check.
detekt {
    source.setFrom("app/src", "lint-checks/src")
    config.setFrom("config/detekt/detekt.yml")
    basePath = projectDir.path
}
