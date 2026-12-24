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

// lintVital (só checagens "fatal") já roda no assembleRelease; aqui também no debug.
tasks.matching { it.name == "assembleDebug" }.configureEach {
    dependsOn("lintDebug")
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(checkHardcodedUiText)
}
