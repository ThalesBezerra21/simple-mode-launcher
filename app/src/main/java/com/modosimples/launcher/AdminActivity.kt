package com.modosimples.launcher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars
import java.util.Date

/**
 * Configurações. Abrem em qualquer modo. Com o modo simples ativo, as mudanças
 * importantes (apps, PIN, launcher, sair do modo simples…) pedem o PIN; a aparência não.
 */
class AdminActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout

    /** PIN já digitado nesta visita às configurações. */
    private var pinOk = false
    private var pendingAction: (() -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val refreshStats = object : Runnable {
        override fun run() {
            statsCard?.let { old ->
                val idx = content.indexOfChild(old)
                if (idx >= 0) {
                    content.removeViewAt(idx)
                    content.addView(buildStatsCard(), idx)
                }
            }
            handler.postDelayed(this, 30_000)
        }
    }
    private var statsCard: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (!prefs.hasPin()) {
            // Ainda não configurado: a HomeActivity cuida da criação do PIN.
            startActivity(Intent(this, HomeActivity::class.java)); finish(); return
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        }
        setContentView(scroll)
        if (prefs.unlocked) askNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs)
        build()
        handler.postDelayed(refreshStats, 30_000)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshStats)
        super.onPause()
    }

    private val locked get() = !prefs.unlocked

    /** Executa a ação; no modo simples pede o PIN antes (uma vez por visita). */
    private fun protectedAction(action: () -> Unit) {
        if (!locked || pinOk) {
            action()
        } else {
            pendingAction = action
            @Suppress("DEPRECATION")
            startActivityForResult(PinActivity.verify(this), REQ_PIN)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_PIN -> {
                val action = pendingAction
                pendingAction = null
                if (resultCode == RESULT_OK) {
                    pinOk = true
                    action?.invoke()
                }
            }
            REQ_NEW_PIN -> if (resultCode == RESULT_OK)
                Toast.makeText(this, "PIN alterado", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Tela ----------

    private fun build() {
        val y = scroll.scrollY
        content.removeAllViews()

        content.addView(Ui.text(this, "Modo Simples", 30f, bold = true))
        content.addView(statusLine())

        statsCard = buildStatsCard()
        content.addView(statsCard)

        if (locked) {
            content.addView(Ui.button(this, "Sair do modo simples", Ui.ACCENT) { exitSimpleMode() }
                .withLock())
        } else {
            content.addView(Ui.button(this, "▶  Ativar modo simples agora", Ui.ACCENT) { activateSimpleMode() })
        }

        section("Tela simples")
        val n = prefs.allowedApps.size
        content.addView(Ui.button(this, "Apps mostrados  ·  $n selecionado${if (n == 1) "" else "s"}") {
            protectedAction { startActivity(Intent(this, AppPickerActivity::class.java)) }
        }.withLock())
        content.addView(Ui.button(this, "Aparência: fundo, tamanho e ordem dos ícones") {
            startActivity(Intent(this, AppearanceActivity::class.java))
        })

        section("Modo normal e segurança")
        content.addView(Ui.button(this, "Launcher do modo normal  ·  ${normalLauncherLabel()}") {
            protectedAction { chooseNormalLauncher() }
        }.withLock())
        content.addView(CheckBox(this).apply {
            text = "Voltar ao modo simples quando a tela desligar"
            if (locked && !pinOk) Ui.markLocked(this)
            setTextColor(Ui.TEXT)
            textSize = 17f
            isChecked = prefs.autoLockOnScreenOff
            setPadding(dp(8), dp(16), 0, dp(16))
            setOnClickListener {
                isChecked = prefs.autoLockOnScreenOff // só muda depois do PIN
                protectedAction { prefs.autoLockOnScreenOff = !prefs.autoLockOnScreenOff; build() }
            }
        })
        content.addView(Ui.button(this, "Alterar PIN") {
            protectedAction {
                @Suppress("DEPRECATION")
                startActivityForResult(PinActivity.create(this), REQ_NEW_PIN)
            }
        }.withLock())

        section("Launcher padrão")
        if (Apps.isDefaultHome(this)) {
            content.addView(Ui.text(this, "✓ Este app é o launcher padrão.", 16f, Ui.MUTED))
        } else {
            content.addView(Ui.text(this,
                "⚠ Este app ainda não é o launcher padrão. Sem isso o botão Home não leva ao modo simples.",
                16f, Ui.DANGER))
            content.addView(Ui.button(this, "Definir como launcher padrão") {
                protectedAction { openOutside(Intent(Settings.ACTION_HOME_SETTINGS)) }
            }.withLock())
        }

        section("Bloqueio total")
        if (Kiosk.isOwner(this)) {
            content.addView(Ui.text(this,
                "✓ Ativo. No modo simples, a barra de notificações, a tela de apps recentes e " +
                    "a troca de launcher ficam bloqueadas; só os apps escolhidos (e o telefone) podem ser abertos.",
                16f, Ui.MUTED))
            content.addView(Ui.button(this, "Desativar bloqueio total", Ui.TILE) {
                protectedAction { confirmRemoveOwner() }
            }.withLock())
        } else {
            content.addView(Ui.text(this,
                "Inativo. Sem ele, alguém pode sair do modo simples pela barra de notificações " +
                    "ou pelos apps recentes.\n\nPara ativar, conecte o celular ao computador e rode " +
                    "(é preciso remover as contas do aparelho antes e adicioná-las depois):",
                16f, Ui.MUTED))
            content.addView(Ui.text(this,
                "adb shell dpm set-device-owner $packageName/.AdminReceiver",
                15f, Ui.TEXT).apply {
                    typeface = android.graphics.Typeface.MONOSPACE
                    setTextIsSelectable(true)
                    background = Ui.rounded(this@AdminActivity, Ui.TILE, 10)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(10) }
                })

            section("Proteção dos apps recentes")
            if (GuardService.isEnabled(this)) {
                content.addView(Ui.text(this,
                    "✓ Ativa. No modo simples, a tela de apps recentes e qualquer app fora da tela simples " +
                        "fecham na hora. Para desligar, saia do modo simples e desative \"${getString(R.string.guard_label)}\" " +
                        "em Configurações → Acessibilidade.",
                    16f, Ui.MUTED))
            } else {
                content.addView(Ui.text(this,
                    "Sem o bloqueio total, a tela de apps recentes (do launcher do sistema, com o papel de parede dele) " +
                        "deixa abrir outros apps. Esta proteção fecha essa tela na hora no modo simples.\n\n" +
                        "Em Acessibilidade, ative \"${getString(R.string.guard_label)}\". Se a opção estiver " +
                        "cinza, abra Configurações → Apps → Modo Simples → ⋮ → \"Permitir configurações restritas\" " +
                        "e tente de novo.",
                    16f, Ui.MUTED))
                content.addView(Ui.button(this, "Ativar proteção", Ui.ACCENT) {
                    protectedAction { openOutside(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }.withLock())
            }
        }

        if (locked && !pinOk) {
            content.addView(Ui.text(this, "", 14f, Ui.MUTED).apply {
                text = Ui.withInlineLock(this@AdminActivity, "🔒 = pede o PIN enquanto o modo simples estiver ativo.")
            }
                .apply { setPadding(dp(4), dp(24), 0, 0) })
        }

        scroll.post { scroll.scrollTo(0, y) }
    }

    /** Marca o botão com o cadeado pequeno quando ele vai pedir o PIN. */
    private fun Button.withLock(): Button {
        if (locked && !pinOk) Ui.markLocked(this)
        return this
    }

    private fun statusLine(): View {
        val since = DateFormat.getTimeFormat(this).format(Date(prefs.modeSince))
        val label = if (locked) "Modo simples ativo" else "Modo normal ativo"
        val color = if (locked) SIMPLE_COLOR else NORMAL_COLOR
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(4))
            addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) })
            addView(Ui.text(context, "$label desde $since", 16f, Ui.MUTED))
        }
    }

    /** Cartão em destaque com os números de hoje. */
    private fun buildStatsCard(): View {
        val day = Stats.today(this, prefs)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(32, 38, 56), Color.rgb(22, 24, 32))
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(40, 255, 255, 255))
            }
            setPadding(dp(22), dp(20), dp(22), dp(22))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16); bottomMargin = dp(6) }
        }
        card.addView(Ui.text(this, "HOJE", 13f, Ui.MUTED, bold = true))

        // Saídas do modo simples
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // Centraliza o texto no número: alinhar pela base depende do espaço que cada fonte
            // reserva abaixo dos algarismos (na Samsung o texto ficava baixo demais).
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(0, dp(8), 0, dp(14))
            // Sem cortar padding da fonte: em fontes como a da Samsung os números são mais altos.
            addView(Ui.text(context, "${day.exits}", 56f, Ui.TEXT, bold = true))
            addView(Ui.text(context,
                if (day.exits == 1) "vez que o modo simples\nfoi desativado" else "vezes que o modo simples\nfoi desativado",
                16f, Ui.MUTED).apply { setPadding(dp(14), 0, 0, 0) })
        })

        if (!day.hasAccess) {
            // Sem a permissão não dá para saber quando a tela esteve em uso.
            card.addView(Ui.text(this,
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P)
                    "O tempo de uso precisa do Android 9 ou mais recente."
                else
                    "Para mostrar o tempo de uso em cada modo (só com a tela ligada e desbloqueada), " +
                        "permita o acesso aos dados de uso.",
                16f, Ui.MUTED))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                card.addView(Ui.button(this, "Permitir acesso aos dados de uso", Ui.ACCENT) {
                    protectedAction { openUsageAccessSettings() }
                }.withLock().apply { gravity = Gravity.CENTER })
            }
            card.contentDescription = "Hoje: o modo simples foi desativado ${day.exits} vezes. " +
                "Tempo de uso indisponível: falta permitir o acesso aos dados de uso."
            return card
        }

        card.addView(Ui.text(this, "TEMPO DE USO · TELA LIGADA E DESBLOQUEADA", 12f, Ui.MUTED, bold = true)
            .apply { setPadding(0, 0, 0, dp(8)) })

        // Barra de proporção
        val total = (day.simpleMs + day.normalMs).coerceAtLeast(1)
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(Color.argb(30, 255, 255, 255)) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            if (day.simpleMs > 0) addView(View(context).apply { setBackgroundColor(SIMPLE_COLOR) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, day.simpleMs.toFloat() / total))
            if (day.normalMs > 0) addView(View(context).apply { setBackgroundColor(NORMAL_COLOR) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, day.normalMs.toFloat() / total))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(12)))

        // Tempos
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
            addView(timeColumn("Modo simples", day.simpleMs, SIMPLE_COLOR),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(timeColumn("Modo normal", day.normalMs, NORMAL_COLOR),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        card.contentDescription = "Hoje: o modo simples foi desativado ${day.exits} vezes. " +
            "Tempo de uso no modo simples: ${Stats.formatDuration(day.simpleMs)}. " +
            "Tempo de uso no modo normal: ${Stats.formatDuration(day.normalMs)}."
        return card
    }

    private fun timeColumn(label: String, ms: Long, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
            addView(Ui.text(context, label, 15f, Ui.MUTED))
        })
        addView(Ui.text(context, Stats.formatDuration(ms), 22f, Ui.TEXT, bold = true).apply {
            setPadding(0, dp(4), 0, 0)
        })
    }

    private fun section(title: String) {
        content.addView(Ui.text(this, title.uppercase(), 13f, Ui.MUTED, bold = true).apply {
            setPadding(dp(4), dp(28), 0, 0)
        })
    }

    // ---------- Ações ----------

    private fun activateSimpleMode() {
        if (prefs.allowedApps.isEmpty()) {
            Toast.makeText(this, "Escolha pelo menos um app primeiro", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, AppPickerActivity::class.java))
            return
        }
        prefs.unlocked = false
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun exitSimpleMode() = protectedAction {
        Stats.countExit(this)
        prefs.unlocked = true
        // A HomeActivity encerra o bloqueio total e abre o modo normal.
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    /** Abre outro app; com o bloqueio total ativo isso não é permitido. */
    private fun openOutside(intent: Intent) {
        if (Kiosk.isActive(this)) {
            Toast.makeText(this, "Disponível no modo normal", Toast.LENGTH_LONG).show()
        } else {
            // A proteção (GuardService) libera essa tela do sistema até voltar para cá.
            if (locked) Kiosk.allowExternal(this, prefs, intent)
            try {
                startActivity(intent)
            } catch (_: Exception) {
                Kiosk.clearExternal(this, prefs)
                Toast.makeText(this, "Não foi possível abrir", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Abre a tela do sistema onde se libera o acesso aos dados de uso. */
    private fun openUsageAccessSettings() {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .setData(android.net.Uri.parse("package:$packageName"))
        val intent = if (packageManager.resolveActivity(direct, 0) != null) direct
        else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        openOutside(intent)
    }

    /** A notificação "Voltar ao modo simples" precisa dessa permissão no Android 13+. */
    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val perm = Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) return
        if (Kiosk.isOwner(this)) {
            getSystemService(DevicePolicyManager::class.java).setPermissionGrantState(
                AdminReceiver.component(this), packageName, perm,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
            )
        } else {
            requestPermissions(arrayOf(perm), 0)
        }
    }

    private fun normalLauncherLabel(): String {
        val cn = prefs.normalLauncher?.let { ComponentName.unflattenFromString(it) }
            ?: return "lista deste app"
        return Apps.otherLaunchers(this).firstOrNull { it.activityInfo.packageName == cn.packageName }
            ?.loadLabel(packageManager)?.toString() ?: "lista deste app"
    }

    private fun chooseNormalLauncher() {
        val launchers = Apps.otherLaunchers(this)
        val names = listOf("Lista de apps deste launcher") + launchers.map { it.loadLabel(packageManager).toString() }
        AlertDialog.Builder(this)
            .setTitle("Ao sair do modo simples, abrir:")
            .setItems(names.toTypedArray()) { _, which ->
                prefs.normalLauncher = if (which == 0) null else launchers[which - 1].activityInfo.let {
                    ComponentName(it.packageName, it.name).flattenToString()
                }
                build()
            }
            .show()
    }

    private fun confirmRemoveOwner() {
        AlertDialog.Builder(this)
            .setTitle("Desativar bloqueio total?")
            .setMessage("O modo simples continuará funcionando, mas será possível sair dele pela barra de " +
                "notificações. Para reativar será preciso usar o adb de novo. Necessário para desinstalar o app.")
            .setPositiveButton("Desativar") { _, _ -> Kiosk.removeOwner(this); build() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    companion object {
        private const val REQ_PIN = 1
        private const val REQ_NEW_PIN = 2
        private val SIMPLE_COLOR = Color.rgb(76, 141, 255)
        private val NORMAL_COLOR = Color.rgb(255, 159, 10)
    }
}
