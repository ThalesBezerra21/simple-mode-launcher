package com.modosimples.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars
import kotlin.concurrent.thread

/** Fundo, tamanho e estilo dos blocos, com prévia ao vivo da tela simples. */
class AppearanceActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var preview: SimpleScreenView
    /** Moldura da prévia: criada uma vez e reaproveitada, para não piscar a cada mudança. */
    private var previewWrapper: View? = null
    private var wallpaperRow: HorizontalScrollView? = null
    /** Borda da moldura da prévia (muda de cor com o tema). */
    private var previewBorder: GradientDrawable? = null
    /** Miniaturas de fundo pelo valor salvo ("preset:N", "image"), para marcar a escolhida sem refazer a tela. */
    private val swatches = LinkedHashMap<String, Swatch>()
    private class Swatch(val col: View, val ring: GradientDrawable, val label: TextView, val name: String)
    private var packs: List<IconPacks.Info> = emptyList()
    /** Textos de progresso dos downloads de pacotes, para atualizar sem refazer a tela. */
    private val downloadStatus = HashMap<String, TextView>()
    /** Downloads em andamento e pacotes baixados na última montagem da tela. */
    private var downloadState = ""
    private val downloadListener: () -> Unit = { onDownloadsChanged() }
    /** Rolagem a restaurar depois de refazer a tela (troca da fonte do app). */
    private var restoreScrollY: Int? = null
    /** Fileiras de fontes ("app", "labels"), para manter a rolagem lateral ao refazer a tela. */
    private val fontRows = HashMap<String, HorizontalScrollView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        restoreScrollY = savedInstanceState?.getInt(STATE_SCROLL)

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs)
        packs = Perf.section("Appearance.iconPacks") { IconPacks.available(this) }
        IconPackDownloads.addListener(downloadListener)
        // Pacote escolhido foi desinstalado: volta para os ícones do sistema.
        if (prefs.iconPack != null && packs.none { it.pkg == prefs.iconPack }) prefs.iconPack = null
        syncIconPack()
        // Voltando de uma subtela (ordem, seletor de foto...) sem nada mudado: a tela fica como está.
        if (builtState == null || builtState != screenState()) Perf.section("Appearance.build") { build() }
    }

    /** Tudo o que a tela mostra; se não mudou, não precisa remontar. */
    private var builtState: List<Any?>? = null
    private fun screenState(): List<Any?> = listOf(
        prefs.snapshot(), Look.wallpaperKey(this, prefs), IconPacks.generation, packs, currentDownloadState(),
        Apps.changeCount, palette,
    )

    override fun onPause() {
        super.onPause()
        IconPackDownloads.removeListener(downloadListener)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SCROLL, scroll.scrollY)
    }

    private fun build() {
        builtState = screenState()
        val y = restoreScrollY ?: scroll.scrollY
        restoreScrollY = null
        val x = wallpaperRow?.scrollX // null na primeira vez: rola até o fundo escolhido
        content.removeAllViews()

        content.addView(Ui.text(this, getString(R.string.appearance), 30f, bold = true))
        Perf.section("Appearance.preview") {
            content.addView(previewWrapper ?: previewFrame().also { previewWrapper = it })
            previewBorder?.setStroke(dp(2), palette.line)
            refreshPreview()
        }

        content.addView(dailyShuffleSwitch())

        section(getString(R.string.theme))
        content.addView(segmented(
            listOf(
                getString(R.string.theme_dark) to getString(R.string.theme_dark_sub),
                getString(R.string.theme_light) to getString(R.string.theme_light_sub),
                getString(R.string.theme_system) to getString(R.string.theme_system_sub),
                getString(R.string.theme_wallpaper) to getString(R.string.theme_wallpaper_sub),
            ),
            prefs.themeMode
        ) { prefs.themeMode = it; applyTheme() })

        section(getString(R.string.background))
        content.addView(Perf.section("Appearance.wallpapers") { wallpaperPicker() })
        if (Look.lockScreenSupported(this)) content.addView(lockScreenSwitch())

        section(getString(R.string.icon_size))
        content.addView(segmented(
            listOf(getString(R.string.size_small) to getString(R.string.size_small_sub), getString(R.string.size_medium) to getString(R.string.size_medium_sub), getString(R.string.size_large) to getString(R.string.size_large_sub)),
            prefs.iconSize
        ) { prefs.iconSize = it; build() })

        section(getString(R.string.tile_style))
        content.addView(segmented(
            listOf(getString(R.string.style_colors) to getString(R.string.style_colors_sub), getString(R.string.style_glass) to getString(R.string.style_glass_sub), getString(R.string.style_dark) to getString(R.string.style_dark_sub), getString(R.string.style_none) to getString(R.string.icon_only)),
            prefs.tileStyle
        ) { prefs.tileStyle = it; build() })

        section(getString(R.string.icon_pack))
        content.addView(Perf.section("Appearance.iconPackList") { iconPackPicker() })

        section(getString(R.string.app_names))
        content.addView(segmented(
            listOf(getString(R.string.show) to getString(R.string.with_name), getString(R.string.hide) to getString(R.string.icon_only)),
            if (prefs.showLabels) 0 else 1
        ) { prefs.showLabels = it == 0; build() })

        section(getString(R.string.font_labels))
        content.addView(Perf.section("Appearance.fonts") { fontPicker("labels", prefs.labelFont) { prefs.labelFont = it; build() } })

        section(getString(R.string.font_app))
        content.addView(fontPicker("app", prefs.appFont) {
            prefs.appFont = it
            recreate() // as telas do app pegam a fonte pelo tema: refaz esta para mostrar já
        })

        section(getString(R.string.order))
        content.addView(Ui.button(this, getString(R.string.arrange_order)) {
            startActivity(Intent(this, OrderActivity::class.java))
        })

        // Restaura as rolagens antes do primeiro desenho (com post, aparecia um quadro no início).
        val row = wallpaperRow!!
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                content.viewTreeObserver.removeOnPreDrawListener(this)
                scroll.scrollTo(0, y)
                row.scrollTo(x ?: selectedSwatchX(), 0)
                return true
            }
        })
    }

    /** Posição da fileira de fundos que deixa o escolhido à vista, perto do começo. */
    private fun selectedSwatchX(): Int {
        val col = swatches[prefs.wallpaper]?.col ?: return 0
        return (col.left - dp(24)).coerceAtLeast(0)
    }

    /** Marca o fundo escolhido e atualiza só a prévia (a tela não é refeita). */
    private fun selectWallpaper(value: String) {
        prefs.wallpaper = value
        preview.applyWallpaper(prefs)
        for ((key, sw) in swatches) markSwatch(sw, key == value)
        syncLockScreen()
        // Tema "Do fundo": as cores do app acompanham o fundo novo.
        if (prefs.themeMode == Theme.MODE_WALLPAPER) applyTheme()
    }

    /** Aplica o tema escolhido nesta tela na hora, sem fechá-la. */
    private fun applyTheme() {
        reapplyTheme()
        scroll.setBackgroundColor(Ui.BG)
        build()
    }

    /** Com a opção ligada, leva o fundo atual para a tela de bloqueio. */
    private fun syncLockScreen() {
        if (!prefs.lockScreenWallpaper || !Look.lockScreenSupported(this)) return
        Look.applyToLockScreen(this, prefs) { ok ->
            if (!ok) Toast.makeText(this, getString(R.string.could_not_set_lock_screen), Toast.LENGTH_LONG).show()
        }
    }

    /** "Usar também na tela de bloqueio": vale para o fundo atual e para as próximas trocas. */
    private fun lockScreenSwitch(): View = Switch(this).apply {
        text = getString(R.string.lock_screen_too)
        setTextColor(Ui.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        background = Ui.rounded(this@AppearanceActivity, Ui.TILE, 16)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        Theme.tintSwitch(this, palette)
        isChecked = prefs.lockScreenWallpaper
        setOnCheckedChangeListener { _, on ->
            prefs.lockScreenWallpaper = on
            syncLockScreen()
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) }
    }

    /** "Surpresa do dia": fundo, fontes e ícones sorteados todo dia. Ao ligar, já sorteia. */
    private fun dailyShuffleSwitch(): View = Switch(this).apply {
        text = getString(R.string.daily_shuffle)
        setTextColor(Ui.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        background = Ui.rounded(this@AppearanceActivity, Ui.TILE, 16)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        Theme.tintSwitch(this, palette)
        isChecked = prefs.dailyShuffle
        setOnCheckedChangeListener { _, on ->
            prefs.dailyShuffle = on
            if (!on) return@setOnCheckedChangeListener
            DailyShuffle.shuffleNow(this@AppearanceActivity, prefs)
            recreate() // a fonte do app pode ter mudado
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(16) }
    }

    private fun markSwatch(sw: Swatch, selected: Boolean) {
        // Escolhido: contorno azul por cima da borda da miniatura; senão, a borda clara fininha.
        if (selected) sw.ring.setStroke(dp(3), Ui.ACCENT) else sw.ring.setStroke(dp(1), palette.line)
        sw.label.setTextColor(if (selected) Ui.TEXT else Ui.MUTED)
        sw.col.contentDescription = sw.name + if (selected) ", " + getString(R.string.selected) else ""
    }

    /** Atualiza a prévia com as escolhas atuais (fundo, apps, tamanho, estilo, nomes). */
    private fun refreshPreview() {
        preview.applyWallpaper(prefs)
        val apps = Apps.allowed(this, prefs.allowedApps).ifEmpty { Apps.launchable(this).take(4) }
        preview.showApps(apps, prefs.iconSize, prefs.tileStyle, prefs.showLabels) {}
    }

    /** Miniatura da tela simples, do tamanho proporcional da tela do aparelho. */
    private fun previewFrame(): View {
        val dm = resources.displayMetrics
        val scale = 0.42f
        val frame = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(22).toFloat())
            }
            clipToOutline = true
            foreground = GradientDrawable().apply {
                setStroke(dp(2), palette.line)
                cornerRadius = dp(22).toFloat()
            }.also { previewBorder = it }
        }
        preview = SimpleScreenView(this, interactive = false).apply {
            pivotX = 0f; pivotY = 0f
            scaleX = scale; scaleY = scale
        }
        frame.addView(preview, FrameLayout.LayoutParams(dm.widthPixels, dm.heightPixels))

        preview.actionButton.setImageResource(R.drawable.ic_lock)
        preview.actionButton.alpha = 0.75f

        val wrapper = LinearLayout(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(20), 0, dp(4))
        }
        wrapper.addView(frame, LinearLayout.LayoutParams(
            (dm.widthPixels * scale).toInt(), (dm.heightPixels * scale).toInt()
        ))
        return wrapper
    }

    private fun wallpaperPicker(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        swatches.clear()

        // Foto já escolhida (se houver)
        Look.wallpaperBitmap(this)?.let { bmp ->
            row.addView(swatch(getString(R.string.your_photo), "image", ImageView(this).apply {
                setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP
            }))
        }
        // Escolher nova foto
        row.addView(swatch(getString(R.string.choose_photo), null, TextView(this).apply {
            text = "+"
            gravity = Gravity.CENTER
            setTextColor(Ui.TEXT)
            textSize = 30f
            setBackgroundColor(Ui.TILE)
        }) { pickImage() })
        // Fundos prontos
        Look.PRESETS.forEachIndexed { i, p ->
            row.addView(swatch(getString(p.name), "preset:$i", View(this).apply {
                background = Look.presetDrawable(i)
            }))
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
            wallpaperRow = this
        }
    }

    /** Lê o pacote de ícones escolhido em segundo plano e atualiza a prévia quando terminar. */
    private fun syncIconPack() = IconPacks.sync(this, prefs.iconPack) { if (!isDestroyed) build() }

    private fun currentDownloadState(): String = IconPackDownloads.CATALOG.joinToString(",") {
        it.pkg + ":" + (IconPackDownloads.progress(it.pkg) != null) + ":" + IconPackDownloads.isDownloaded(this, it.pkg)
    }

    /** Download andou: só troca o texto; começou, terminou ou foi apagado: refaz a lista. */
    private fun onDownloadsChanged() {
        if (isDestroyed) return
        val state = currentDownloadState()
        if (state != downloadState) {
            packs = IconPacks.available(this)
            if (prefs.iconPack != null && packs.none { it.pkg == prefs.iconPack }) prefs.iconPack = null
            syncIconPack()
            build()
            return
        }
        for ((pkg, view) in downloadStatus) {
            val pack = IconPackDownloads.find(pkg) ?: continue
            IconPackDownloads.progress(pkg)?.let { view.text = progressText(pack, it) }
        }
    }

    private fun progressText(pack: IconPackDownloads.Pack, p: IconPackDownloads.Progress): String =
        getString(R.string.icon_pack_downloading, (p.done * 100 / pack.bytes).toInt().coerceIn(0, 100))

    private fun size(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(this, bytes)

    private fun confirmDownload(pack: IconPackDownloads.Pack) {
        val theme = if (palette.light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
            else android.R.style.Theme_DeviceDefault_Dialog_Alert
        android.app.AlertDialog.Builder(this, theme)
            .setTitle(getString(R.string.icon_pack_confirm_title, pack.name))
            .setMessage(getString(R.string.icon_pack_confirm_message, size(pack.bytes)))
            .setPositiveButton(R.string.download) { _, _ -> startDownload(pack) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun startDownload(pack: IconPackDownloads.Pack) {
        val app = applicationContext
        IconPackDownloads.start(this, pack) { failure ->
            val msg = when (failure) {
                null -> null
                IconPackDownloads.Failure.NETWORK -> R.string.icon_pack_failed_network
                IconPackDownloads.Failure.CHECKSUM -> R.string.icon_pack_failed_checksum
                IconPackDownloads.Failure.STORAGE -> R.string.icon_pack_failed_storage
            }
            if (msg != null) Toast.makeText(app, app.getString(msg), Toast.LENGTH_LONG).show()
            // Deu certo e a tela ainda está aberta: já escolhe o pacote baixado.
            else if (!isDestroyed && prefs.iconPack == null) {
                prefs.iconPack = pack.pkg
                syncIconPack()
                build()
            }
        }
    }

    /**
     * "Padrão do sistema" + os pacotes instalados ou baixados, um por linha; embaixo, os
     * pacotes open source que dá para baixar (ver [IconPackDownloads]).
     */
    private fun iconPackPicker(): View {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, 0)
        }
        downloadStatus.clear()
        downloadState = currentDownloadState()
        val current = prefs.iconPack

        /** Linha da lista: ícone, nome (e uma linha menor opcional) e um botão opcional à direita. */
        fun row(
            label: String, sub: String?, icon: android.graphics.drawable.Drawable?, selected: Boolean,
            onClick: () -> Unit, trailing: View? = null,
        ): TextView? {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(this@AppearanceActivity, if (selected) Ui.ACCENT else Ui.TILE, 16)
                setPadding(dp(16), dp(12), dp(12), dp(12))
                contentDescription = listOfNotNull(label, sub, if (selected) getString(R.string.selected) else null).joinToString(", ")
                setOnClickListener { onClick() }
            }
            r.addView(ImageView(this).apply {
                if (icon != null) setImageDrawable(icon) else setImageResource(android.R.drawable.sym_def_app_icon)
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            val fg = if (selected) Ui.onColor(Ui.ACCENT) else Ui.TEXT
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, dp(8), 0)
            }
            texts.addView(Ui.text(this, label, 17f, fg, bold = selected).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val subView = sub?.let {
                Ui.text(this, it, 13f, if (selected) Palette.withAlpha(fg, 220) else Ui.MUTED).also { t -> texts.addView(t) }
            }
            r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (trailing != null) r.addView(trailing)
            list.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
            return subView
        }

        fun choose(pkg: String?) {
            if (prefs.iconPack == pkg) return
            prefs.iconPack = pkg
            syncIconPack()
            build()
        }

        row(getString(R.string.system_default), null, null, current == null, { choose(null) })
        for (p in packs) {
            val dl = if (p.downloaded) IconPackDownloads.find(p.pkg) else null
            val selected = current == p.pkg
            val delete = dl?.let { pack ->
                ImageView(this).apply {
                    setImageResource(android.R.drawable.ic_menu_delete)
                    setColorFilter(if (selected) Ui.onColor(Ui.ACCENT) else Ui.MUTED)
                    contentDescription = getString(R.string.icon_pack_delete, pack.name)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = Ui.rounded(this@AppearanceActivity, android.graphics.Color.TRANSPARENT, 20)
                    setOnClickListener { IconPackDownloads.delete(this@AppearanceActivity, pack.pkg) }
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                }
            }
            row(p.label, dl?.let { getString(R.string.icon_pack_downloaded, it.credit) }, p.icon, selected, { choose(p.pkg) }, delete)
        }

        val offered = IconPackDownloads.CATALOG.filter { d -> packs.none { it.pkg == d.pkg } }
        if (offered.isNotEmpty()) {
            list.addView(Ui.text(this, getString(R.string.icon_pack_get_more), 14f, Ui.MUTED).apply {
                setPadding(dp(4), dp(18), dp(4), 0)
            })
            for (d in offered) {
                val progress = IconPackDownloads.progress(d.pkg)
                val status = if (progress != null) progressText(d, progress)
                    else getString(R.string.icon_pack_download_size, size(d.bytes))
                val arrow = getDrawable(android.R.drawable.stat_sys_download)?.mutate()?.apply { setTint(Ui.ACCENT) }
                val subView = row(d.name, status + "\n" + d.credit, arrow, false, {
                    if (IconPackDownloads.progress(d.pkg) != null) IconPackDownloads.cancel(d.pkg)
                    else confirmDownload(d)
                })
                if (progress != null && subView != null) {
                    // A linha de status vira só o progresso (o crédito fica de fora enquanto baixa).
                    subView.text = status
                    downloadStatus[d.pkg] = subView
                }
            }
        }
        return list
    }

    /** Fileira com as fontes, cada uma escrita nela mesma. */
    private fun fontPicker(key: String, selected: String, onSelect: (String) -> Unit): View {
        val oldX = fontRows[key]?.scrollX
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        for (f in Fonts.ALL) {
            val on = f.id == Fonts.get(selected).id
            val name = getString(f.name)
            val face = Fonts.typeface(this, f.id) ?: Typeface.DEFAULT
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Ui.rounded(this@AppearanceActivity, if (on) Ui.ACCENT else Ui.TILE, 16)
                setPadding(dp(8), dp(12), dp(8), dp(12))
                contentDescription = name + if (on) ", " + getString(R.string.selected) else ""
                setOnClickListener { if (!on) onSelect(f.id) }
                addView(Ui.text(this@AppearanceActivity, "Aa", 30f, Ui.onColor(if (on) Ui.ACCENT else Ui.TILE)).apply {
                    typeface = face
                    gravity = Gravity.CENTER
                })
                addView(oneLine(Ui.text(this@AppearanceActivity, name, 13f,
                    if (on) Ui.onColor(Ui.ACCENT) else Ui.MUTED), 13, 9).apply { typeface = face },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }, LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
            fontRows[key] = this
            // Mesma rolagem de antes; na primeira vez, deixa a fonte escolhida à vista.
            val i = Fonts.ALL.indexOf(Fonts.get(selected))
            val x = oldX ?: ((i - 1) * dp(104)).coerceAtLeast(0)
            viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    viewTreeObserver.removeOnPreDrawListener(this)
                    scrollTo(x, 0)
                    return true
                }
            })
        }
    }

    /** Miniatura de um fundo. [value] é o valor salvo ao tocar; null = ação ([onClick]). */
    private fun swatch(label: String, value: String?, inner: View, onClick: (() -> Unit)? = null): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), 0, dp(4), 0)
            contentDescription = label
            setOnClickListener { if (value != null) selectWallpaper(value) else onClick?.invoke() }
        }
        // Contorno desenhado na própria miniatura (mesma forma e mesmo recorte): encosta
        // exatamente na borda, sem sobrar fundo entre o contorno e a imagem.
        val ringShape = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), palette.line)
        }
        val ring = FrameLayout(this).apply { setPadding(dp(4), dp(4), dp(4), dp(4)) }
        val clip = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(14).toFloat())
            }
            clipToOutline = true
            foreground = ringShape
            addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        ring.addView(clip, FrameLayout.LayoutParams(dp(64), dp(104)))
        col.addView(ring)
        // Nomes compridos ("Algodão doce") diminuem para caber em vez de ficarem cortados.
        val text = oneLine(Ui.text(this, label, 13f, Ui.MUTED), 13, 10).apply { setPadding(0, dp(6), 0, 0) }
        col.addView(text, LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT))
        if (value != null) {
            val sw = Swatch(col, ringShape, text, label)
            swatches[value] = sw
            markSwatch(sw, prefs.wallpaper == value)
        }
        return col
    }

    private fun segmented(options: List<Pair<String, String>>, selected: Int, onSelect: (Int) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        options.forEachIndexed { i, (title, subtitle) ->
            val on = i == selected
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Ui.rounded(this@AppearanceActivity, if (on) Ui.ACCENT else Ui.TILE, 16)
                setPadding(dp(6), dp(14), dp(6), dp(14))
                contentDescription = "$title, $subtitle" + if (on) ", " + getString(R.string.selected) else ""
                setOnClickListener { onSelect(i) }
                val fg = if (on) Ui.onColor(Ui.ACCENT) else Ui.TEXT
                addView(oneLine(Ui.text(this@AppearanceActivity, title, 17f, fg, bold = true), 17, 11),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(oneLine(Ui.text(this@AppearanceActivity, subtitle, 13f,
                    if (on) Palette.withAlpha(fg, 220) else Ui.MUTED), 13, 9),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // MATCH_PARENT na altura: todos os blocos da linha ficam com a altura do maior.
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        return row
    }

    /** Texto numa linha só, que diminui para caber (com fonte grande ou nomes compridos). */
    private fun oneLine(t: TextView, maxSp: Int, minSp: Int): TextView = t.apply {
        gravity = Gravity.CENTER
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
    }

    private fun section(title: String) {
        content.addView(Ui.text(this, title.uppercase(), 13f, Ui.MUTED, bold = true).apply {
            setPadding(dp(4), dp(26), 0, 0)
        })
    }

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        // Com o bloqueio total, libera o seletor de imagens só enquanto ele estiver aberto.
        Kiosk.allowExternal(this, prefs, intent)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_IMAGE)
        } catch (e: Exception) {
            Kiosk.clearExternal(this, prefs)
            Toast.makeText(this, getString(R.string.could_not_open_gallery), Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_IMAGE || resultCode != RESULT_OK || uri == null) return
        Toast.makeText(this, getString(R.string.applying_photo), Toast.LENGTH_SHORT).show()
        thread {
            val ok = Look.saveWallpaper(this, uri)
            runOnUiThread {
                if (ok) { prefs.wallpaper = "image"; syncLockScreen() }
                else Toast.makeText(this, getString(R.string.could_not_use_image), Toast.LENGTH_LONG).show()
                build()
            }
        }
    }

    companion object {
        private const val REQ_IMAGE = 1
        private const val STATE_SCROLL = "scroll_y"
    }
}
