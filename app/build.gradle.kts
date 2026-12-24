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
        // Versão MAJOR.MINOR.PATCH (SemVer); versionCode derivado dela:
        // MAJOR*10000 + MINOR*100 + PATCH (MINOR e PATCH até 99). Tag da release: vMAJOR.MINOR.PATCH.
        versionCode = 10100
        versionName = "1.1.0"
    }

    // Assinatura de release: só quando as variáveis SIGNING_* existem (no CI vêm dos secrets
    // do GitHub; veja CONTRIBUTING.md). Sem elas, assembleRelease gera um APK não assinado.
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

    // Gera o locales_config a partir das pastas values-xx: no Android 13+ o app aparece
    // em Configurações → Idioma do app, com todas as línguas que ele tem.
    androidResources {
        generateLocaleConfig = true
    }

    // Tradução obrigatória: o build quebra se faltar uma string em alguma língua
    // ou se houver texto fixo (não vindo de strings.xml) em textos da interface.
    lint {
        fatal += setOf(
            "MissingTranslation", // string sem tradução em values-pt / values-es
            "ExtraTranslation",   // tradução de uma string que não existe em values/
            "MissingQuantity",    // plural sem as quantidades exigidas pela língua
            "HardcodedText",      // android:text="..." fixo em XML
            "SetTextI18n",        // setText("...") / text = "..." com texto fixo no Kotlin
            "StringFormatCount",  // %1$d presente numa língua e ausente em outra
            "StringFormatMatches",
            // Desempenho: padrões que deixam o app lento ou vazam memória.
            "ApplySharedPref",       // commit() trava a thread até gravar no disco; use apply()
            "DrawAllocation",        // criar objetos em onDraw/onMeasure/onLayout (roda a cada quadro)
            "Recycle",               // TypedArray, VelocityTracker, Cursor... sem recycle()/close()
            "StaticFieldLeak",       // Context/View guardado em campo estático (vaza a tela inteira)
            "UseSparseArrays",       // HashMap<Int, X> no lugar de SparseArray
            "UseValueOf",            // new Integer(...) em vez de valueOf
            "UnspecifiedRegisterReceiverFlag", // registerReceiver sem EXPORTED/NOT_EXPORTED (Android 14+ quebra)
            "WakelockTimeout",       // wakelock sem tempo limite (gasta bateria)
        )
        abortOnError = true
        checkReleaseBuilds = true
    }
}

// O Lint pega setText("..."), mas não a forma Kotlin `view.text = "..."`, nem Toast,
// contentDescription, hint ou title. Esta checagem cobre esses casos. Literais sem
// letras ("+", "●") passam; para liberar uma linha de propósito, use `// i18n-ignore`.
val checkHardcodedUiText by tasks.registering {
    group = "verification"
    description = "Falha se houver texto de interface fixo no código Kotlin."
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
                }?.let { "${file.relativeTo(projectDir)}:${i + 1}: texto fixo ${it.groupValues[2]} — use getString(R.string.…)" }
            }
        }
        if (problems.isNotEmpty()) throw GradleException("Textos sem tradução:\n" + problems.joinToString("\n"))
    }
}

// ---------- Notas da versão (release-notes/X.Y.Z.md; veja CONTRIBUTING.md) ----------

/**
 * Formato das notas:
 * - "## What's new": explicação didática, em inglês. É o texto da release do GitHub (as notas
 *   geradas pelo GitHub entram depois, pelo --generate-notes).
 * - "## In-app summary": resumo curto, um bloco "### xx" para cada língua do app. Não vai para o
 *   texto da release: vira o anexo in-app-summary.json, que o app mostra na tela de nova versão.
 */
object ReleaseNotes {
    const val DETAILS = "what's new"
    const val SUMMARY = "in-app summary"
    const val SUMMARY_MAX = 700

    /** Seções "## Título" (em minúsculas) → conteúdo, sem comentários HTML. */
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

    /** Texto sem títulos e sem itens de lista vazios (o que sobra de um modelo não preenchido). */
    private fun meaningful(text: String) = text.lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !Regex("""[-*+]\s*(…|\.\.\.)?""").matches(it) }
        .joinToString(" ")

    /** Blocos do resumo: língua (null = texto antes do primeiro ###) → texto. */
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
     * Problemas de formato. [languages] = línguas exigidas no resumo (as do app); null = não
     * exige todas (notas de versões antigas, escritas quando o app tinha outras línguas).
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

    /** Texto da release do GitHub: só a explicação, em inglês. */
    fun releaseBody(text: String) = "## What's new\n\n${sections(text)[DETAILS]}\n"

    /** Anexo in-app-summary.json: {"en": "...", "pt": "...", ...} com o Markdown de cada língua. */
    fun summaryJson(text: String): String {
        val map = blocks(sections(text)[SUMMARY].orEmpty()).filter { it.first != null }.associate { it.first!! to it.second }
        return groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(map)) + "\n"
    }

    /**
     * Línguas do app, das pastas values-xx que têm strings.xml: values = en, values-pt = pt,
     * values-zh-rCN = zh-CN; values-in (nome antigo do Android) = id.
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

// Confere as notas e exige a da versão atual, com o resumo em todas as línguas do app:
// quem aumenta a versão escreve as notas junto.
val checkReleaseNotes by tasks.registering {
    group = "verification"
    description = "Falha se faltar release-notes/<versionName>.md ou se alguma nota estiver fora do formato."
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

// Para o workflow de release: app/build/release-notes.md (texto da release) e
// app/build/in-app-summary.json (anexo da release lido pelo app).
val releaseNotes by tasks.registering {
    group = "distribution"
    description = "Gera o texto da release e o in-app-summary.json a partir de release-notes/<versionName>.md."
    dependsOn(checkReleaseNotes)
    val source = File(releaseNotesDir, "$currentVersion.md")
    val body = layout.buildDirectory.file("release-notes.md")
    val summary = layout.buildDirectory.file("in-app-summary.json")
    inputs.file(source)
    outputs.files(body, summary)
    doLast {
        val text = source.readText()
        body.get().asFile.writeText(ReleaseNotes.releaseBody(text))
        summary.get().asFile.writeText(ReleaseNotes.summaryJson(text))
    }
}

// lintVital (só checagens "fatal") já roda no assembleRelease; aqui também no debug.
tasks.matching { it.name == "assembleDebug" }.configureEach {
    dependsOn("lintDebug")
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(checkHardcodedUiText, checkReleaseNotes)
}
