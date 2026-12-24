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
        versionCode = 10001
        versionName = "1.0.1"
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
 * Formato das notas: "## O que mudou" (didático, vai para a release do GitHub) e
 * "## Resumo no app" (curto, mostrado no app; blocos "### pt", "### en"... opcionais).
 * Na release, o resumo fica entre os marcadores que o app procura (Updates.kt).
 */
object ReleaseNotes {
    const val DETAILS = "o que mudou"
    const val SUMMARY = "resumo no app"
    const val SUMMARY_MAX = 700
    const val APP_START = "<!-- app-summary:start -->"
    const val APP_END = "<!-- app-summary:end -->"
    private val lang = Regex("""^[a-z]{2,3}(-[A-Za-z0-9]{2,4})?$""")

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

    fun problems(text: String): List<String> {
        val s = sections(text)
        val errors = mutableListOf<String>()
        val details = s[DETAILS]
        if (details == null) errors += "falta a seção \"## O que mudou\""
        else if (meaningful(details).length < 30) errors += "\"## O que mudou\" está vazia ou curta demais: explique o que mudou"
        val summary = s[SUMMARY]
        if (summary == null) { errors += "falta a seção \"## Resumo no app\""; return errors }
        val blocks = blocks(summary)
        if (blocks.isEmpty()) errors += "\"## Resumo no app\" está vazia"
        for ((l, t) in blocks) {
            val where = if (l != null) "\"## Resumo no app\" ($l)" else "\"## Resumo no app\""
            if (l != null && !lang.matches(l)) errors += "$where: \"### $l\" não é um código de língua (use pt, en, es...)"
            if (meaningful(t).length < 10) errors += "$where está vazio ou curto demais"
            if (t.length > SUMMARY_MAX) errors += "$where tem ${t.length} caracteres; o máximo é $SUMMARY_MAX (aparece na tela do celular)"
        }
        return errors
    }

    /** Texto da release do GitHub (as notas geradas pelo GitHub entram depois, pelo --generate-notes). */
    fun releaseBody(text: String): String {
        val s = sections(text)
        return "$APP_START\n## Resumo\n\n${s[SUMMARY]}\n$APP_END\n\n## O que mudou\n\n${s[DETAILS]}\n"
    }
}

val releaseNotesDir = rootProject.file("release-notes")
val currentVersion = android.defaultConfig.versionName!!
val versionFile = Regex("""\d+\.\d+\.\d+\.md""")

// Confere todas as notas e exige a da versão atual: quem aumenta a versão escreve as notas junto.
val checkReleaseNotes by tasks.registering {
    group = "verification"
    description = "Falha se faltar release-notes/<versionName>.md ou se alguma nota estiver fora do formato."
    val dir = releaseNotesDir
    val version = currentVersion
    inputs.dir(dir)
    inputs.property("version", version)
    doLast {
        val files = dir.listFiles().orEmpty().filter { it.isFile && it.name != "README.md" }
        val problems = mutableListOf<String>()
        files.filterNot { versionFile.matches(it.name) }.forEach {
            problems += "release-notes/${it.name}: o nome deve ser a versão (X.Y.Z.md)"
        }
        if (files.none { it.name == "$version.md" }) {
            problems += "release-notes/$version.md não existe: crie as notas da versão $version (modelo em release-notes/README.md)"
        }
        files.filter { versionFile.matches(it.name) }.sortedBy { it.name }.forEach { f ->
            ReleaseNotes.problems(f.readText()).forEach { problems += "release-notes/${f.name}: $it" }
        }
        if (problems.isNotEmpty()) throw GradleException("Notas da versão:\n" + problems.joinToString("\n"))
    }
}

// Texto da release do GitHub, usado pelo workflow de release: app/build/release-notes.md
val releaseNotes by tasks.registering {
    group = "distribution"
    description = "Gera app/build/release-notes.md a partir de release-notes/<versionName>.md."
    dependsOn(checkReleaseNotes)
    val source = File(releaseNotesDir, "$currentVersion.md")
    val target = layout.buildDirectory.file("release-notes.md")
    inputs.file(source)
    outputs.file(target)
    doLast { target.get().asFile.writeText(ReleaseNotes.releaseBody(source.readText())) }
}

// lintVital (só checagens "fatal") já roda no assembleRelease; aqui também no debug.
tasks.matching { it.name == "assembleDebug" }.configureEach {
    dependsOn("lintDebug")
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(checkHardcodedUiText, checkReleaseNotes)
}
