plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.modosimples.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.modosimples.launcher"
        minSdk = 26
        targetSdk = 35
        // Version MAJOR.MINOR.PATCH (SemVer); versionCode derived from it:
        // MAJOR*10000 + MINOR*100 + PATCH (MINOR and PATCH up to 99). Release tag: vMAJOR.MINOR.PATCH.
        versionCode = 20201
        versionName = "2.2.1"
    }

    // Release signing: only when the SIGNING_* variables exist (in CI they come from the GitHub
    // secrets; see CONTRIBUTING.md). Without them, assembleRelease builds an unsigned APK.
    val storeFilePath = System.getenv("SIGNING_STORE_FILE")
    if (!storeFilePath.isNullOrBlank()) {
        signingConfigs {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // Generates locales_config from the values-xx folders: on Android 13+ the app shows up
    // in Settings → App language, with every language it has.
    androidResources {
        generateLocaleConfig = true
    }

    // Translations are required: the build breaks if a string is missing in some language
    // or if there's hard-coded text (not from strings.xml) in UI texts.
    lint {
        fatal += setOf(
            "MissingTranslation", // string without a translation in values-pt / values-es
            "ExtraTranslation",   // translation of a string that doesn't exist in values/
            "MissingQuantity",    // plural without the quantities the language requires
            "HardcodedText",      // hard-coded android:text="..." in XML
            "SetTextI18n",        // setText("...") / text = "..." with hard-coded text in Kotlin
            "StringFormatCount",  // %1$d present in one language and missing in another
            "StringFormatMatches",
            "UnusedResources",    // string, color, drawable... that nothing uses (a string is translated in every language)
            // Performance: patterns that make the app slow or leak memory.
            "ApplySharedPref",       // commit() blocks the thread until it's written to disk; use apply()
            "DrawAllocation",        // creating objects in onDraw/onMeasure/onLayout (runs every frame)
            "Recycle",               // TypedArray, VelocityTracker, Cursor... without recycle()/close()
            "StaticFieldLeak",       // Context/View kept in a static field (leaks the whole screen)
            "UseSparseArrays",       // HashMap<Int, X> instead of SparseArray
            "UseValueOf",            // new Integer(...) instead of valueOf
            "UnspecifiedRegisterReceiverFlag", // registerReceiver without EXPORTED/NOT_EXPORTED (breaks on Android 14+)
            "WakelockTimeout",       // wakelock without a timeout (drains the battery)
            // Project rules (module lint-checks):
            "DirectClockRead",       // current time read without Clock, which the tests set
            "DirectIconLoad",        // app icon read without the icon cache; use Icons.get
            "SlowCallOnMainThread",  // @BackgroundThread function called from onCreate/onResume/a click...
            "ScreenRecreate",        // recreate() to show a change, which flickers
            "BlockedPermission",     // permission that makes Play Protect block the install, or banking apps not open
        )
        abortOnError = true
        checkReleaseBuilds = true
        // The tests aren't part of the APK: without this, building it also downloads Robolectric.
        ignoreTestSources = true
    }

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.systemProperty("robolectric.graphicsMode", "NATIVE") // real drawing and text sizes
            it.maxHeapSize = "2g"
            it.maxParallelForks = 2
            it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        }
    }
}

dependencies {
    // Project lint rules (DirectIconLoad, SlowCallOnMainThread, BlockedPermission, DirectClockRead, ScreenRecreate); not part of the APK.
    lintChecks(project(":lint-checks"))

    // Tests (see "Tests" in CONTRIBUTING.md): Robolectric runs the app on a simulated Android.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("org.mockito:mockito-core:5.12.0")
}

// Lint catches setText("..."), but not the Kotlin form `view.text = "..."`, nor Toast,
// contentDescription, hint or title. This check covers those cases. Literals without
// letters ("+", "●") pass; to allow a line on purpose, use `// i18n-ignore`.
val checkHardcodedUiText by tasks.registering {
    group = "verification"
    description = "Fails if there is hard-coded UI text in the Kotlin code."
    val sources = fileTree("src/main/java") { include("**/*.kt") }
    inputs.files(sources)
    doLast {
        val sinks = listOf(
            Regex("""\b(text|hint|contentDescription|title|subtitle)\s*=\s*("(?:[^"\\]|\\.)*")"""),
            Regex("""\b(setText|setHint|setTitle|setMessage|setContentDescription)\(\s*("(?:[^"\\]|\\.)*")"""),
            Regex("""\b(makeText)\([^,]+,\s*("(?:[^"\\]|\\.)*")"""),
        )
        val template = Regex("""\$\{[^}]*\}|\$\w+""")
        val problems = sources.flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                if ("i18n-ignore" in line || line.trimStart().startsWith("//") || line.trimStart().startsWith("*")) return@mapIndexedNotNull null
                sinks.firstNotNullOfOrNull { re ->
                    re.find(line)?.takeIf { m ->
                        m.groupValues[2].replace(template, "").any(Char::isLetter)
                    }
                }?.let { "${file.relativeTo(projectDir)}:${i + 1}: hard-coded text ${it.groupValues[2]}, use getString(R.string.…)" }
            }
        }
        if (problems.isNotEmpty()) throw GradleException("Untranslated texts:\n" + problems.joinToString("\n"))
    }
}

// ---------- Release notes (release-notes/X.Y.Z.md; see CONTRIBUTING.md) ----------

/**
 * Notes format:
 * - "## What's new": didactic explanation, in English. It's the GitHub release text (the notes
 *   GitHub generates come after it, through --generate-notes).
 * - "## In-app summary": short summary, one "### xx" block per app language. It doesn't go into
 *   the release text: it becomes the in-app-summary.json asset, which the app shows on the new version screen.
 */
object ReleaseNotes {
    const val DETAILS = "what's new"
    const val SUMMARY = "in-app summary"
    const val SUMMARY_MAX = 700
    /** X.Y.0 versions in the in-app summary: the app doesn't read a file over 256 KB. */
    const val FEATURE_VERSIONS = 5

    /** "## Title" sections (lower case) → content, without HTML comments. */
    fun sections(text: String): Map<String, String> {
        val clean = text.replace("\r\n", "\n").replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        val out = LinkedHashMap<String, StringBuilder>()
        var current: StringBuilder? = null
        for (line in clean.lines()) {
            val m = Regex("""^##\s+(.+?)\s*#*\s*$""").find(line)
            if (m != null) current = StringBuilder().also { out[m.groupValues[1].trim().lowercase()] = it }
            else current?.append(line)?.append('\n')
        }
        return out.mapValues { it.value.toString().trim() }
    }

    /** Text without headings and without empty list items (what's left of an unfilled template). */
    private fun meaningful(text: String) = text.lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !Regex("""[-*+]\s*(…|\.\.\.)?""").matches(it) }
        .joinToString(" ")

    /** Summary blocks: language (null = text before the first ###) → text. */
    fun blocks(summary: String): List<Pair<String?, String>> {
        val out = mutableListOf<Pair<String?, StringBuilder>>(null to StringBuilder())
        for (line in summary.lines()) {
            val m = Regex("""^###\s+(.+?)\s*#*\s*$""").find(line)
            if (m != null) out += m.groupValues[1].trim() to StringBuilder()
            else out.last().second.append(line).append('\n')
        }
        return out.map { it.first to it.second.toString().trim() }.filter { it.first != null || it.second.isNotEmpty() }
    }

    /**
     * Format problems. [languages] = languages required in the summary (the app's); null = doesn't
     * require all of them (notes of old versions, written when the app had other languages).
     */
    fun problems(text: String, languages: List<String>?): List<String> {
        val s = sections(text)
        val errors = mutableListOf<String>()
        val details = s[DETAILS]
        if (details == null) errors += "missing \"## What's new\" section"
        else if (meaningful(details).length < 30) errors += "\"## What's new\" is empty or too short: explain what changed"
        val summary = s[SUMMARY]
        if (summary == null) { errors += "missing \"## In-app summary\" section"; return errors }
        val blocks = blocks(summary)
        if (blocks.any { it.first == null }) errors += "\"## In-app summary\": put the text under a \"### xx\" language heading"
        val found = blocks.mapNotNull { it.first }
        found.groupBy { it }.filterValues { it.size > 1 }.keys.forEach { errors += "\"## In-app summary\": \"### $it\" appears more than once" }
        if (languages != null) {
            (languages - found.toSet()).forEach { errors += "\"## In-app summary\": missing \"### $it\" (the app has this language)" }
            (found.toSet() - languages.toSet()).forEach { errors += "\"## In-app summary\": \"### $it\" is not one of the app's languages (${languages.joinToString(", ")})" }
        }
        for ((l, t) in blocks) {
            if (l == null) continue
            if (meaningful(t).length < 10) errors += "\"## In-app summary\" ($l) is empty or too short"
            if (t.length > SUMMARY_MAX) errors += "\"## In-app summary\" ($l) has ${t.length} characters; the limit is $SUMMARY_MAX (it's shown on the phone screen)"
        }
        return errors
    }

    /** GitHub release text: only the explanation, in English. */
    fun releaseBody(text: String) = "## What's new\n\n${sections(text)[DETAILS]}\n"

    private fun summaries(text: String): Map<String, String> =
        blocks(sections(text)[SUMMARY].orEmpty()).filter { it.first != null }.associate { it.first!! to it.second }

    private fun numbers(version: String) = version.split('.').map { it.toInt() }

    /**
     * in-app-summary.json asset: {"en": "...", "pt": "...", ...} with each language's Markdown, and in
     * "versions" the same for each version someone may be missing: the last X.Y.0 ones and the
     * hotfixes of the current one. The app chooses by the installed version (see Updates.summaryFor).
     * Versions up to 2.2.0 don't know "versions" and show the text of the language itself, so in a
     * hotfix that one also has the news of X.Y.0. [notes]: text of each version's file.
     */
    fun summaryJson(version: String, notes: Map<String, String>): String {
        val (major, minor, patch) = numbers(version)
        val published = notes.keys.filter { v ->
            val (a, b, c) = numbers(v)
            compareValuesBy(listOf(a, b, c), listOf(major, minor, patch), { it[0] }, { it[1] }, { it[2] }) <= 0
        }
        val hotfixes = published.filter { numbers(it).take(2) == listOf(major, minor) && numbers(it)[2] > 0 }
        val features = published.filter { numbers(it)[2] == 0 }
            .sortedWith(compareBy({ numbers(it)[0] }, { numbers(it)[1] })).takeLast(FEATURE_VERSIONS)
        val versions = (features + hotfixes).associateWith { summaries(notes.getValue(it)) }
        val own = summaries(notes.getValue(version))
        val news = versions["$major.$minor.0"].takeIf { patch > 0 }.orEmpty()
        val map = own.mapValues { (lang, text) -> listOfNotNull(text, news[lang]).joinToString("\n") } + ("versions" to versions)
        return groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(map)) + "\n"
    }

    /**
     * App languages, from the values-xx folders that have a strings.xml: values = en, values-pt = pt,
     * values-zh-rCN = zh-CN; values-in (Android's old name) = id.
     */
    fun appLanguages(res: File): List<String> = res.listFiles().orEmpty()
        .filter { it.isDirectory && File(it, "strings.xml").isFile }
        .mapNotNull { dir ->
            when {
                dir.name == "values" -> "en"
                else -> Regex("""^values-([a-z]{2,3})(?:-r([A-Z]{2}))?$""").find(dir.name)?.let { m ->
                    val lang = if (m.groupValues[1] == "in") "id" else m.groupValues[1]
                    if (m.groupValues[2].isEmpty()) lang else "$lang-${m.groupValues[2]}"
                }
            }
        }
        .sortedBy { if (it == "en") "" else it }
}

val releaseNotesDir = rootProject.file("release-notes")
val currentVersion = android.defaultConfig.versionName!!
val versionFile = Regex("""\d+\.\d+\.\d+\.md""")
val appLanguages = ReleaseNotes.appLanguages(file("src/main/res"))

// Checks the notes and requires the one for the current version, with the summary in every app language:
// whoever bumps the version writes the notes along with it.
val checkReleaseNotes by tasks.registering {
    group = "verification"
    description = "Fails if release-notes/<versionName>.md is missing or a notes file is malformed."
    val dir = releaseNotesDir
    val version = currentVersion
    val languages = appLanguages
    inputs.dir(dir)
    inputs.property("version", version)
    inputs.property("languages", languages)
    doLast {
        val files = dir.listFiles().orEmpty().filter { it.isFile && it.name != "README.md" }
        val problems = mutableListOf<String>()
        files.filterNot { versionFile.matches(it.name) }.forEach {
            problems += "release-notes/${it.name}: the name must be the version (X.Y.Z.md)"
        }
        if (files.none { it.name == "$version.md" }) {
            problems += "release-notes/$version.md doesn't exist: write the notes for $version (template in release-notes/README.md)"
        }
        files.filter { versionFile.matches(it.name) }.sortedBy { it.name }.forEach { f ->
            val required = if (f.name == "$version.md") languages else null
            ReleaseNotes.problems(f.readText(), required).forEach { problems += "release-notes/${f.name}: $it" }
        }
        if (problems.isNotEmpty()) throw GradleException("Release notes:\n" + problems.joinToString("\n"))
    }
}

// For the release workflow: app/build/release-notes.md (release text) and
// app/build/in-app-summary.json (release asset read by the app).
val releaseNotes by tasks.registering {
    group = "distribution"
    description = "Generates the release text and in-app-summary.json from release-notes/<versionName>.md."
    dependsOn(checkReleaseNotes)
    val source = File(releaseNotesDir, "$currentVersion.md")
    val dir = releaseNotesDir
    val version = currentVersion
    val names = versionFile
    val body = layout.buildDirectory.file("release-notes.md")
    val summary = layout.buildDirectory.file("in-app-summary.json")
    inputs.dir(dir)
    inputs.property("version", version)
    outputs.files(body, summary)
    doLast {
        val text = source.readText()
        val notes = dir.listFiles().orEmpty().filter { names.matches(it.name) }.associate { it.nameWithoutExtension to it.readText() }
        body.get().asFile.writeText(ReleaseNotes.releaseBody(text))
        summary.get().asFile.writeText(ReleaseNotes.summaryJson(version, notes))
    }
}

// Points git at the versioned hooks in .githooks/ (commit message and English checks, see
// "Language and commits" in CONTRIBUTING.md) the first time someone builds a clone. Leaves a
// core.hooksPath that is already set alone, and does nothing in CI or without git.
val installGitHooks by tasks.registering {
    group = "build setup"
    description = "Sets git core.hooksPath to .githooks if it isn't set yet."
    val root = rootProject.projectDir
    onlyIf { System.getenv("CI") == null && File(root, ".git").exists() }
    doLast {
        fun git(vararg args: String): Pair<Int, String> = try {
            val process = ProcessBuilder("git", *args).directory(root).redirectErrorStream(true).start()
            val out = process.inputStream.bufferedReader().readText().trim()
            process.waitFor() to out
        } catch (e: java.io.IOException) {
            -1 to ""
        }
        val (code, current) = git("config", "--get", "core.hooksPath")
        when {
            code == -1 -> logger.warn("git not found: run `git config core.hooksPath .githooks` to turn on the commit hooks.")
            current.isEmpty() -> {
                git("config", "core.hooksPath", ".githooks")
                logger.lifecycle("Git hooks turned on (core.hooksPath = .githooks). See \"Language and commits\" in CONTRIBUTING.md.")
            }
            current != ".githooks" -> logger.warn("core.hooksPath is \"$current\", so the repository's hooks in .githooks/ are off (see CONTRIBUTING.md).")
        }
    }
}

// lintVital (only "fatal" checks) already runs in assembleRelease; here it runs in debug too.
tasks.matching { it.name == "assembleDebug" }.configureEach {
    dependsOn("lintDebug")
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(installGitHooks, checkHardcodedUiText, checkReleaseNotes, ":detekt")
}
