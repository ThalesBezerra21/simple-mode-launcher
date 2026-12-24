package com.modosimples.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextClock
import android.widget.TextView
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars
import java.util.Locale

/**
 * A tela simples: fundo, relógio, botão de cadeado/configurações e a grade de apps.
 * Usada pela tela inicial e, em miniatura, pela prévia da tela de Aparência.
 */
class SimpleScreenView(ctx: Context, private val interactive: Boolean = true) : FrameLayout(ctx) {

    private fun dp(v: Int) = context.dp(v)

    private val wallpaper = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val scrim = View(ctx)
    private val pager = Pager(ctx)
    private val dots = LinearLayout(ctx).apply { gravity = Gravity.CENTER }
    /** Ícone de cada app, junto com a entrada de onde veio (app atualizado = entrada nova = ícone novo). */
    private val icons = HashMap<String, Pair<AppEntry, Drawable>>()
    private var iconGeneration = IconPacks.generation
    val actionButton = ImageView(ctx)
    val settingsButton = ImageView(ctx)
    val emptyText = TextView(ctx)
    private val clock = TextClock(ctx)
    private val date = TextClock(ctx)

    /** Barra de pesquisa (só na lista de todos os apps do modo normal). */
    val searchBox = EditText(ctx).apply {
        hint = context.getString(R.string.search_apps)
        setHintTextColor(Color.argb(170, 255, 255, 255))
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_GO
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        background = GradientDrawable().apply {
            setColor(Color.argb(60, 255, 255, 255))
            cornerRadius = context.dp(26).toFloat()
        }
        setPadding(context.dp(18), context.dp(13), context.dp(18), context.dp(13))
        setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
        compoundDrawablePadding = context.dp(10)
        contentDescription = context.getString(R.string.search_apps)
        visibility = View.GONE
    }

    init {
        setBackgroundColor(Color.BLACK)
        addView(wallpaper, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (interactive) content.padForSystemBars(dp(20), dp(20), dp(20), dp(8), ime = true)
        else content.setPadding(dp(20), dp(56), dp(20), dp(8))

        // Cabeçalho
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val clockCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        clockCol.addView(clock.apply {
            format24Hour = "HH:mm"; format12Hour = "h:mm"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 68f)
            includeFontPadding = false
            setShadowLayer(dp(8).toFloat(), 0f, dp(2).toFloat(), Color.argb(90, 0, 0, 0))
        })
        clockCol.addView(date.apply {
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
            format24Hour = pattern; format12Hour = pattern
            setTextColor(Color.argb(220, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setPadding(dp(2), dp(4), 0, 0)
            setShadowLayer(dp(6).toFloat(), 0f, dp(1).toFloat(), Color.argb(90, 0, 0, 0))
        })
        header.addView(clockCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        for (b in listOf(settingsButton, actionButton)) {
            b.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(55, 255, 255, 255))
            }
            b.setPadding(dp(13), dp(13), dp(13), dp(13))
            b.isClickable = true
        }
        settingsButton.setImageResource(R.drawable.ic_settings)
        settingsButton.contentDescription = context.getString(R.string.settings)
        settingsButton.alpha = 0.75f
        header.addView(settingsButton, LinearLayout.LayoutParams(dp(50), dp(50)).apply {
            topMargin = dp(10); marginEnd = dp(12)
        })
        header.addView(actionButton, LinearLayout.LayoutParams(dp(50), dp(50)).apply { topMargin = dp(10) })
        content.addView(header)

        emptyText.apply {
            setTextColor(Color.argb(220, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(64), dp(16), dp(16))
            visibility = View.GONE
        }
        content.addView(searchBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(20) })
        content.addView(emptyText)

        // Apps em páginas: desliza para o lado para ver mais (sem rolagem vertical).
        content.addView(pager, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)))
        pager.onPageChanged = { updateDots() }
        pager.onResize = { post { buildPages() } }
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Na prévia, nada é clicável. */
    override fun onInterceptTouchEvent(ev: MotionEvent) = !interactive || super.onInterceptTouchEvent(ev)

    private var wallpaperKey: String? = null
    private var fontId: String? = null

    /** Aplica fundo e fonte; não faz nada se nada mudou (é chamado a cada volta ao início). */
    fun applyWallpaper(prefs: Prefs) {
        val key = Look.wallpaperKey(context, prefs)
        if (key != wallpaperKey) {
            Look.applyWallpaper(context, prefs, wallpaper, scrim)
            wallpaperKey = key
        }
        val font = prefs.labelFont
        if (font != fontId) {
            applyFont(font)
            fontId = font
            labelTypeface = null
            request?.let { buildPages() } // os nomes dos apps também usam a fonte
        }
    }

    /** Relógio, data e textos da tela com a fonte escolhida para os nomes dos apps. */
    private fun applyFont(id: String) {
        val chosen = Fonts.typeface(context, id)
        clock.typeface = chosen ?: Typeface.create("sans-serif-light", Typeface.NORMAL)
        date.typeface = chosen ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
        emptyText.typeface = chosen ?: Typeface.DEFAULT
        searchBox.typeface = chosen ?: Typeface.DEFAULT
    }

    private class Request(
        val apps: List<AppEntry>, val size: Int, val style: Int, val showLabels: Boolean,
        val onClick: (AppEntry) -> Unit, val onLongClick: ((AppEntry) -> Unit)?,
    ) {
        /** Mesmo conteúdo na tela (os cliques são lidos do pedido atual, então não contam). */
        fun sameLook(o: Request) = apps == o.apps && size == o.size && style == o.style &&
            showLabels == o.showLabels && (onLongClick == null) == (o.onLongClick == null)
    }
    private var request: Request? = null
    /** Geração do pacote de ícones usada na última montagem. */
    private var builtGeneration = -1
    /** Fonte dos nomes dos apps, criada uma vez por montagem (não uma por bloco). */
    private var labelTypeface: Typeface? = null

    /** Mostra os apps; as páginas são montadas conforme o espaço disponível na tela. */
    fun showApps(
        apps: List<AppEntry>, size: Int, style: Int, showLabels: Boolean = true,
        onLongClick: ((AppEntry) -> Unit)? = null, onClick: (AppEntry) -> Unit,
    ) {
        val next = Request(apps, size, style, showLabels, onClick, onLongClick)
        val old = request
        request = next
        // Voltar ao início sem nada mudado não remonta a grade (é o caso mais comum).
        if (old != null && old.sameLook(next) && builtGeneration == IconPacks.generation && pager.pageCount > 0) return
        buildPages()
    }

    /** Redesenha os apps com os ícones atuais (depois que o pacote de ícones termina de carregar). */
    fun refreshIcons() {
        icons.clear()
        iconGeneration = IconPacks.generation
        buildPages()
    }

    /** Volta para a primeira página. */
    fun firstPage() = pager.setPage(0)

    private fun buildPages() = Perf.section("SimpleScreen.buildPages") { buildPagesNow() }

    private fun buildPagesNow() {
        val req = request ?: return
        val w = pager.width
        val h = pager.height
        if (w == 0 || h == 0) return // ainda sem tamanho: onResize chama de novo
        builtGeneration = IconPacks.generation

        val keep = pager.currentPage
        pager.removeAllViews()
        val padTop = dp(20)
        val padBottom = dp(4)
        val available = h - padTop - padBottom

        // Monta as linhas e mede cada uma; enche cada página até não caber mais.
        val widthSpec = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val heightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        var page: LinearLayout? = null
        var used = 0
        for (row in rows(req)) {
            row.measure(widthSpec, heightSpec)
            val rh = row.measuredHeight
            if (page == null || (page.childCount > 0 && used + rh > available)) {
                page = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, padTop, 0, padBottom)
                }
                pager.addView(page)
                used = 0
            }
            page.addView(row)
            used += rh
        }
        pager.setPage(keep, animate = false)
        updateDots()
    }

    private fun rows(req: Request): List<View> {
        if (iconGeneration != IconPacks.generation) { icons.clear(); iconGeneration = IconPacks.generation }
        val cols = Look.columns(req.size)
        val gap = if (req.size == Look.SIZE_MINI) 0 else context.dp(if (req.size == Look.SIZE_SMALL) 6 else 8)
        val font = labelTypeface ?: Look.labelTypeface(context).also { labelTypeface = it }
        Perf.section("SimpleScreen.icons") { loadIcons(req.apps) }
        if (Look.usesAppColor(req.size, req.style)) Perf.section("SimpleScreen.colors") {
            for (app in req.apps) Look.appColorFor(app, icons.getValue(app.key).second)
        }
        return Perf.section("SimpleScreen.tiles") { req.apps.chunked(cols).map { rowApps ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (app in rowApps) {
                val icon = icons.getValue(app.key).second
                val tile = Look.tile(context, app, icon, req.size, req.style, req.showLabels, font)
                // Lê o pedido atual: a grade pode ser reaproveitada com callbacks novos.
                tile.setOnClickListener { request?.onClick?.invoke(app) }
                if (req.onLongClick != null) tile.setOnLongClickListener { request?.onLongClick?.invoke(app); true }
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(gap, gap, gap, gap)
                })
            }
            // Completa a última linha para os blocos manterem a largura. O espaço precisa ser
            // MATCH_PARENT também: se algum filho tiver altura fixa, o LinearLayout ignora a
            // altura dos filhos MATCH_PARENT e os blocos ficam com altura zero.
            repeat(cols - rowApps.size) {
                row.addView(Space(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(gap, gap, gap, gap)
                })
            }
            row
        } }
    }

    /** Garante em [icons] o ícone de cada app (reaproveita os já carregados; os novos, em paralelo). */
    private fun loadIcons(apps: List<AppEntry>) {
        val missing = apps.filter { icons[it.key]?.first !== it }
        if (missing.isEmpty()) return
        Icons.get(context, missing).forEachIndexed { i, d -> icons[missing[i].key] = missing[i] to d }
    }

    /** Bolinhas de página. Ficam invisíveis (não somem) para o espaço das páginas não mudar. */
    private fun updateDots() {
        val n = pager.pageCount
        dots.visibility = if (n > 1) View.VISIBLE else View.INVISIBLE
        dots.contentDescription = context.getString(R.string.page_of, pager.currentPage + 1, n)
        if (dots.childCount != n) {
            dots.removeAllViews()
            repeat(n) {
                dots.addView(View(context).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
                }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { setMargins(dp(5), 0, dp(5), 0) })
            }
        }
        for (i in 0 until n) dots.getChildAt(i).alpha = if (i == pager.currentPage) 0.95f else 0.35f
    }
}
