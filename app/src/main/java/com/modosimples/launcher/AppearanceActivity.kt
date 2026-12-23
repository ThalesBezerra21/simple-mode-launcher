package com.modosimples.launcher

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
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
class AppearanceActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var preview: SimpleScreenView
    /** Moldura da prévia: criada uma vez e reaproveitada, para não piscar a cada mudança. */
    private var previewWrapper: View? = null
    private var wallpaperRow: HorizontalScrollView? = null
    /** Miniaturas de fundo pelo valor salvo ("preset:N", "image"), para marcar a escolhida sem refazer a tela. */
    private val swatches = LinkedHashMap<String, Swatch>()
    private class Swatch(val col: View, val ring: GradientDrawable, val label: TextView, val name: String)
    private var packs: List<IconPacks.Info> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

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
        packs = IconPacks.installed(this)
        // Pacote escolhido foi desinstalado: volta para os ícones do sistema.
        if (prefs.iconPack != null && packs.none { it.pkg == prefs.iconPack }) prefs.iconPack = null
        syncIconPack()
        build()
    }

    private fun build() {
        val y = scroll.scrollY
        val x = wallpaperRow?.scrollX // null na primeira vez: rola até o fundo escolhido
        content.removeAllViews()

        content.addView(Ui.text(this, getString(R.string.appearance), 30f, bold = true))
        content.addView(previewWrapper ?: previewFrame().also { previewWrapper = it })
        refreshPreview()

        section(getString(R.string.background))
        content.addView(wallpaperPicker())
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
        content.addView(iconPackPicker())

        section(getString(R.string.app_names))
        content.addView(segmented(
            listOf(getString(R.string.show) to getString(R.string.with_name), getString(R.string.hide) to getString(R.string.icon_only)),
            if (prefs.showLabels) 0 else 1
        ) { prefs.showLabels = it == 0; build() })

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
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Ui.ACCENT, Color.argb(90, 255, 255, 255))
        )
        isChecked = prefs.lockScreenWallpaper
        setOnCheckedChangeListener { _, on ->
            prefs.lockScreenWallpaper = on
            syncLockScreen()
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) }
    }

    private fun markSwatch(sw: Swatch, selected: Boolean) {
        // Escolhido: contorno azul por cima da borda da miniatura; senão, a borda clara fininha.
        if (selected) sw.ring.setStroke(dp(3), Ui.ACCENT) else sw.ring.setStroke(dp(1), Color.argb(60, 255, 255, 255))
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
                setStroke(dp(2), Color.argb(70, 255, 255, 255))
                cornerRadius = dp(22).toFloat()
            }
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
            setTextColor(Color.WHITE)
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

    /** "Padrão do sistema" + os pacotes de ícones instalados, um por linha. */
    private fun iconPackPicker(): View {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, 0)
        }
        val current = prefs.iconPack
        fun row(label: String, icon: android.graphics.drawable.Drawable?, selected: Boolean, pkg: String?) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(this@AppearanceActivity, if (selected) Ui.ACCENT else Ui.TILE, 16)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                contentDescription = label + if (selected) ", " + getString(R.string.selected) else ""
                setOnClickListener {
                    if (prefs.iconPack == pkg) return@setOnClickListener
                    prefs.iconPack = pkg
                    syncIconPack()
                    build()
                }
            }
            r.addView(ImageView(this).apply {
                if (icon != null) setImageDrawable(icon) else setImageResource(android.R.drawable.sym_def_app_icon)
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            r.addView(Ui.text(this, label, 17f, bold = selected).apply {
                setPadding(dp(14), 0, 0, 0)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
        }
        row(getString(R.string.system_default), null, current == null, null)
        for (p in packs) row(p.label, p.icon, current == p.pkg, p.pkg)
        if (packs.isEmpty()) {
            list.addView(Ui.text(this, getString(R.string.no_icon_packs), 14f, Ui.MUTED).apply {
                setPadding(dp(4), dp(10), dp(4), 0)
            })
        }
        return list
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
            setStroke(dp(1), Color.argb(60, 255, 255, 255))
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
                addView(oneLine(Ui.text(this@AppearanceActivity, title, 17f, bold = true), 17, 11),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(oneLine(Ui.text(this@AppearanceActivity, subtitle, 13f,
                    if (on) Color.argb(220, 255, 255, 255) else Ui.MUTED), 13, 9),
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
            typeface = Typeface.DEFAULT_BOLD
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
    }
}
