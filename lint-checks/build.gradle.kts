// Project lint rules, run by `./gradlew lint` (and by assembleRelease) on the app.
// The lint API version must follow the Android Gradle Plugin: AGP X.Y.Z → lint (X+23).Y.Z.
plugins {
    id("java-library")
    id("org.jetbrains.kotlin.jvm")
}

val lintVersion = "31.8.2"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    compileOnly("com.android.tools.lint:lint-api:$lintVersion")
    compileOnly("com.android.tools.lint:lint-checks:$lintVersion")
    testImplementation("com.android.tools.lint:lint-api:$lintVersion")
    testImplementation("com.android.tools.lint:lint-tests:$lintVersion")
    testImplementation("com.android.tools.lint:lint:$lintVersion")
    testImplementation("junit:junit:4.13.2")
}

// The rule tests type-check Android classes (Activity, View...): they need the SDK.
tasks.test {
    val sdk = System.getenv("ANDROID_HOME") ?: rootProject.file("local.properties").takeIf { it.isFile }
        ?.readLines()?.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter("=")
    if (sdk != null) environment("ANDROID_HOME", sdk)
}
