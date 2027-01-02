package com.modosimples.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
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
 * The simple screen: background, clock, lock/settings button and the app grid.
 * Used by the home screen and, as a thumbnail, by the Appearance screen preview.
 */
class SimpleScreenView(ctx: Context, private val interactive: Boolean = true) : FrameLayout(ctx) {

    private fun dp(v: Int) = context.dp(v)

    private val wallpaper = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val scrim = View(ctx)
    private val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val pager = Pager(ctx)
    private val dots = LinearLayout(ctx).apply { gravity = Gravity.CENTER }
    /** Icon of each app, along with the entry it came from (updated app = new entry = new icon). */
    private val icons = HashMap<String, Pair<AppEntry, Drawable>>()
    private var iconGeneration = IconPacks.generation
    val actionButton = ImageView(ctx)
    val settingsButton = ImageView(ctx)
    val focusButton = ImageView(ctx)
    val emptyText = TextView(ctx)
    /** Focus mode line below the date (hidden outside focus mode). */
    val focusText = TextView(ctx)
    private val clock = TextClock(ctx)
    private val date = TextClock(ctx)

    /** Search bar (only in the list of all apps in normal mode). */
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

        if (interactive) content.padForSystemBars(dp(20), dp(20), dp(20), dp(8), ime = true)
        else content.setPadding(dp(20), dp(56), dp(20), dp(8))

        // Header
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
        clockCol.addView(focusText.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2), dp(8), 0, 0)
            setShadowLayer(dp(6).toFloat(), 0f, dp(1).toFloat(), Color.argb(90, 0, 0, 0))
            visibility = View.GONE
        })
        header.addView(clockCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        for (b in listOf(settingsButton, actionButton, focusButton)) {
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
        focusButton.setImageResource(R.drawable.ic_focus)
        focusButton.contentDescription = context.getString(R.string.focus_mode)
        focusButton.alpha = 0.75f
        // Focus sits below the lock: three buttons in a row would cut the clock on narrow screens.
        val topButtons = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        topButtons.addView(settingsButton, LinearLayout.LayoutParams(dp(50), dp(50)).apply { marginEnd = dp(12) })
        topButtons.addView(actionButton, LinearLayout.LayoutParams(dp(50), dp(50)))
        val buttons = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        buttons.addView(topButtons, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        buttons.addView(focusButton, LinearLayout.LayoutParams(dp(50), dp(50)).apply { topMargin = dp(10) })
        header.addView(buttons, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })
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

        // Apps in pages: swipe sideways to see more (no vertical scrolling).
        content.addView(pager, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)))
        pager.onPageChanged = { updateDots() }
        pager.onResize = { post { buildPages() } }
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** In the preview, nothing is clickable. */
    override fun onInterceptTouchEvent(ev: MotionEvent) = !interactive || super.onInterceptTouchEvent(ev)

    /** Shows everything, or only the background. */
    fun showContent(show: Boolean) {
        content.visibility = if (show) View.VISIBLE else View.INVISIBLE
    }

    private var wallpaperKey: String? = null
    private var fontId: String? = null

    /** Applies background and font; does nothing if nothing changed (called every time it goes back home). */
    fun applyLook(look: ScreenLook) {
        val key = Look.wallpaperKey(context, look.wallpaper)
        if (key != wallpaperKey) {
            Look.applyWallpaper(look.wallpaper, wallpaper, scrim)
            wallpaperKey = key
        }
        if (look.labelFont != fontId) {
            applyFont(look.labelFont)
            fontId = look.labelFont
        }
    }

    /** Clock, date and screen texts with the font chosen for the app names. */
    private fun applyFont(id: String) {
        val chosen = Fonts.typeface(context, id)
        clock.typeface = chosen ?: Typeface.create("sans-serif-light", Typeface.NORMAL)
        date.typeface = chosen ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
        focusText.typeface = chosen ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
        emptyText.typeface = chosen ?: Typeface.DEFAULT
        searchBox.typeface = chosen ?: Typeface.DEFAULT
    }

    private class Request(
        val apps: List<AppEntry>, val size: Int, val style: Int, val showLabels: Boolean, val font: String,
        val onClick: (AppEntry) -> Unit, val onLongClick: ((AppEntry) -> Unit)?,
    ) {
        /** Same content on screen (the clicks are read from the current request, so they don't count). */
        fun sameLook(o: Request) = apps == o.apps && size == o.size && style == o.style &&
            showLabels == o.showLabels && font == o.font && (onLongClick == null) == (o.onLongClick == null)
    }
    private var request: Request? = null
    /** Icon pack generation used in the last build. */
    private var builtGeneration = -1

    /** Shows the apps with [look]; the pages are built according to the space available on the screen. */
    fun showApps(
        apps: List<AppEntry>, look: ScreenLook, size: Int = look.iconSize, showLabels: Boolean = look.showLabels,
        onLongClick: ((AppEntry) -> Unit)? = null, onClick: (AppEntry) -> Unit,
    ) {
        val next = Request(apps, size, look.tileStyle, showLabels, look.labelFont, onClick, onLongClick)
        val old = request
        request = next
        // Going back home with nothing changed doesn't rebuild the grid (the most common case).
        if (old != null && old.sameLook(next) && builtGeneration == IconPacks.generation && pager.pageCount > 0) return
        buildPages()
    }

    /** Redraws the apps with the current icons (after the icon pack finishes loading). */
    fun refreshIcons() {
        icons.clear()
        iconGeneration = IconPacks.generation
        buildPages()
    }

    /** Goes back to the first page. */
    fun firstPage() = pager.setPage(0)

    private fun buildPages() = Perf.section("SimpleScreen.buildPages") { buildPagesNow() }

    /** Builds the next page of the list of all apps, one at a time so the screen doesn't freeze. */
    private var nextPage: Runnable? = null

    private fun buildPagesNow() {
        val req = request ?: return
        val w = pager.width
        val h = pager.height
        if (w == 0 || h == 0) return // no size yet: onResize calls again
        builtGeneration = IconPacks.generation
        nextPage?.let { removeCallbacks(it) }
        nextPage = null

        val keep = pager.currentPage
        pager.removeAllViews()
        val padTop = dp(20)
        val padBottom = dp(4)
        val available = h - padTop - padBottom

        // Builds the rows and measures each one; fills each page until nothing else fits.
        val widthSpec = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val heightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val rows = rows(req).iterator()
        var row = if (rows.hasNext()) rows.next() else null
        fun addPage() {
            val page = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, padTop, 0, padBottom)
            }
            var used = 0
            while (true) {
                val r = row ?: break
                r.measure(widthSpec, heightSpec)
                if (page.childCount > 0 && used + r.measuredHeight > available) break
                page.addView(r)
                used += r.measuredHeight
                row = if (rows.hasNext()) rows.next() else null
            }
            pager.addView(page)
        }
        // The list of all apps may have dozens of rows: first only up to the page on screen.
        while (row != null && (req.size != Look.SIZE_MINI || pager.pageCount <= keep)) addPage()
        pager.setPage(keep, animate = false)
        updateDots()
        if (row == null) return
        nextPage = object : Runnable {
            override fun run() {
                Perf.section("SimpleScreen.nextPage") { addPage() }
                updateDots()
                if (row != null) post(this) else nextPage = null
            }
        }.also { post(it) }
    }

    /** The rows are created as they are read. */
    private fun rows(req: Request): Sequence<View> {
        if (iconGeneration != IconPacks.generation) { icons.clear(); iconGeneration = IconPacks.generation }
        val cols = Look.columns(req.size)
        val gap = if (req.size == Look.SIZE_MINI) 0 else context.dp(if (req.size == Look.SIZE_SMALL) 6 else 8)
        val font = Fonts.typeface(context, req.font) // once per build, not once per tile
        // The list of all apps doesn't wait for the icons: the ones not read yet show up later.
        if (req.size != Look.SIZE_MINI) Perf.section("SimpleScreen.icons") { loadIcons(req.apps) }
        if (Look.usesAppColor(req.size, req.style)) Perf.section("SimpleScreen.colors") {
            for (app in req.apps) Look.appColorFor(app, icons.getValue(app.key).second)
        }
        return req.apps.chunked(cols).asSequence().map { rowApps ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (app in rowApps) {
                val image = ImageView(context)
                val icon = iconOrLater(app, image)
                val tile = Look.tile(context, app, icon, req.size, req.style, req.showLabels, font, image)
                // Reads the current request: the grid can be reused with new callbacks.
                tile.setOnClickListener { request?.onClick?.invoke(app) }
                if (req.onLongClick != null) tile.setOnLongClickListener { request?.onLongClick?.invoke(app); true }
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(gap, gap, gap, gap)
                })
            }
            // Fills the last row so the tiles keep their width. The spacer must be
            // MATCH_PARENT too: if any child has a fixed height, LinearLayout ignores the
            // height of the MATCH_PARENT children and the tiles end up with zero height.
            repeat(cols - rowApps.size) {
                row.addView(Space(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(gap, gap, gap, gap)
                })
            }
            row
        }
    }

    /** Icon of [app], or an empty one while it's read; [image] gets it then. */
    private fun iconOrLater(app: AppEntry, image: ImageView): Drawable {
        icons[app.key]?.takeIf { it.first === app }?.let { return it.second }
        val generation = iconGeneration
        val now = Icons.getOrLater(context, app) { late ->
            image.setImageDrawable(late)
            if (iconGeneration == generation) icons[app.key] = app to late
        } ?: return ColorDrawable(Color.TRANSPARENT)
        icons[app.key] = app to now
        return now
    }

    /** Makes sure [icons] has each app's icon (reuses the loaded ones; the new ones in parallel). */
    private fun loadIcons(apps: List<AppEntry>) {
        val missing = apps.filter { icons[it.key]?.first !== it }
        if (missing.isEmpty()) return
        Icons.get(context, missing).forEachIndexed { i, d -> icons[missing[i].key] = missing[i] to d }
    }

    /** Page dots. They become invisible (not gone) so the pages' space doesn't change. */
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
