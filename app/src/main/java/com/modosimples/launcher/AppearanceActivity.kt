package com.modosimples.launcher

import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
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

/**
 * Background, tile size and style, with a live preview of the simple screen. Changes the default
 * look or, with [EXTRA_LIST], the look of a focus list, which goes back in the result without being
 * saved. The options of the whole app (app font, lock screen...) only show for the default look.
 */
class AppearanceActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    /** What this screen changes: [prefs] or [focusLook]. */
    private lateinit var look: ScreenLook
    private var focusList: FocusList? = null
    private var focusLook: FocusLook? = null
    /** "Default" / "Use default" next to the title of each part of a focus list's look. */
    private val defaults = HashMap<LookPart, TextView>()
    /** Sets the theme colors of each view again: a new theme doesn't need to rebuild the screen (see [themed]). */
    private val recolors = ArrayList<() -> Unit>()
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var preview: SimpleScreenView
    /** Preview frame: created once and reused, so it doesn't flicker on every change. */
    private var previewWrapper: View? = null
    private var wallpaperRow: HorizontalScrollView? = null
    /** Border of the preview frame (changes color with the theme). */
    private var previewBorder: GradientDrawable? = null
    /** Background thumbnails by saved value ("preset:N", "image"), to mark the chosen one without rebuilding the screen. */
    private val swatches = LinkedHashMap<String, WallpaperSwatch>()
    private var packs: List<IconPacks.Info> = emptyList()
    /** Progress texts of the icon pack downloads, to update them without rebuilding the screen. */
    private val downloadStatus = HashMap<String, TextView>()
    /** Downloads in progress and downloaded packs at the last screen build. */
    private var downloadState = ""
    private val downloadListener: () -> Unit = { onDownloadsChanged() }
    /** Scroll position to restore after recreating the screen (rotation, for example). */
    private var restoreScrollY: Int? = null
    /** Positions of the screen that this one replaces, until the first build (see [openAgain]). */
    private var replaced: Bundle? = null
    /** Font rows ("app", "labels"), to keep the horizontal scroll when rebuilding the screen. */
    private val fontRows = HashMap<String, HorizontalScrollView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before the base class, which applies the theme of [look].
        prefs = Prefs(this)
        (savedInstanceState?.getString(EXTRA_LIST) ?: intent.getStringExtra(EXTRA_LIST))?.let {
            focusList = Focus.unpack(it)
            focusLook = FocusLook(prefs, focusList!!.look)
        }
        look = focusLook ?: prefs
        super.onCreate(savedInstanceState)
        restoreScrollY = savedInstanceState?.getInt(STATE_SCROLL)
        if (savedInstanceState == null) replaced = intent.getBundleExtra(EXTRA_POSITIONS)

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        }
        setContentView(scroll)
    }

    /** The theme being edited, which may not be the one in use. */
    override fun themeLook(): ScreenLook = look

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs)
        packs = Perf.section("Appearance.iconPacks") { IconPacks.available(this) }
        IconPackDownloads.addListener(downloadListener)
        dropMissingPack()
        syncIconPack()
        // Coming back from a sub-screen (order, photo picker...) with nothing changed: the screen stays as it is.
        if (builtState == null || builtState != screenState()) Perf.section("Appearance.build") { build() }
    }

    /** Everything the screen shows; if it didn't change, no rebuild is needed. */
    private var builtState: List<Any?>? = null
    private fun screenState(): List<Any?> = listOf(
        prefs.snapshot(), Look.wallpaperKey(this, look.wallpaper), IconPacks.generation, packs, currentDownloadState(),
        Apps.changeCount, palette, currentList(),
    )

    override fun onPause() {
        super.onPause()
        scroll.removeCallbacks(showSurprise) // coming back, onResume sees the new font
        IconPackDownloads.removeListener(downloadListener)
        // The other screens go back to the icons in use.
        if (isFinishing && focusList != null) IconPacks.sync(this, prefs.activeLook.iconPack) {}
    }

    /** The focus list with the changes made here, or null for the default look. */
    private fun currentList(): FocusList? = focusList?.copy(look = focusLook!!.changes)

    override fun finish() {
        currentList()?.let { setResult(RESULT_OK, Intent().putExtra(EXTRA_LIST, Focus.pack(it))) }
        super.finish()
    }

    /** The chosen pack was uninstalled: falls back to the default (focus list) or to the system icons. */
    private fun dropMissingPack() {
        if (look.iconPack == null || packs.any { it.pkg == look.iconPack }) return
        if (focusLook?.changes?.containsKey(LookPart.ICON_PACK) == true) focusLook!!.reset(LookPart.ICON_PACK)
        else prefs.iconPack = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SCROLL, scroll.scrollY)
        currentList()?.let { outState.putString(EXTRA_LIST, Focus.pack(it)) }
    }

    private fun build() {
        builtState = screenState()
        val y = restoreScrollY ?: scroll.scrollY
        restoreScrollY = null
        val from = replaced
        // null the first time: scrolls to the chosen background
        val x = if (from != null) from.position(STATE_WALLPAPERS) else wallpaperRow?.scrollX
        content.removeAllViews()
        defaults.clear()
        recolors.clear()
        val list = focusList

        content.addView(themedText(getString(R.string.appearance), 30f, bold = true) { Ui.TEXT })
        if (list != null) content.addView(themedText(list.name.ifEmpty { getString(R.string.focus_mode) }, 16f) { Ui.MUTED })
        Perf.section("Appearance.preview") {
            content.addView(previewWrapper ?: previewFrame().also { previewWrapper = it })
            refreshPreview()
        }

        if (list == null) content.addView(dailyShuffleSwitch())
        section(getString(R.string.theme), LookPart.THEME)
        content.addView(segmented(
            listOf(
                getString(R.string.theme_dark) to getString(R.string.theme_dark_sub),
                getString(R.string.theme_light) to getString(R.string.theme_light_sub),
                getString(R.string.theme_system) to getString(R.string.theme_system_sub),
                getString(R.string.theme_wallpaper) to getString(R.string.theme_wallpaper_sub),
            ),
            look.themeMode
        ) { look.themeMode = it; applyTheme() })

        section(getString(R.string.background), LookPart.WALLPAPER)
        content.addView(Perf.section("Appearance.wallpapers") { wallpaperPicker() })
        if (list == null && Look.lockScreenSupported(this)) content.addView(lockScreenSwitch())

        section(getString(R.string.icon_size), LookPart.ICON_SIZE)
        content.addView(segmented(
            listOf(getString(R.string.size_small) to getString(R.string.size_small_sub), getString(R.string.size_medium) to getString(R.string.size_medium_sub), getString(R.string.size_large) to getString(R.string.size_large_sub)),
            look.iconSize
        ) { look.iconSize = it; build() })

        section(getString(R.string.tile_style), LookPart.TILE_STYLE)
        content.addView(segmented(
            listOf(getString(R.string.style_colors) to getString(R.string.style_colors_sub), getString(R.string.style_glass) to getString(R.string.style_glass_sub), getString(R.string.style_dark) to getString(R.string.style_dark_sub), getString(R.string.style_none) to getString(R.string.icon_only)),
            look.tileStyle
        ) { look.tileStyle = it; build() })

        section(getString(R.string.icon_pack), LookPart.ICON_PACK)
        content.addView(Perf.section("Appearance.iconPackList") { iconPackPicker() })

        section(getString(R.string.app_names), LookPart.SHOW_LABELS)
        content.addView(segmented(
            listOf(getString(R.string.show) to getString(R.string.with_name), getString(R.string.hide) to getString(R.string.icon_only)),
            if (look.showLabels) 0 else 1
        ) { look.showLabels = it == 0; build() })

        section(getString(R.string.font_labels), LookPart.LABEL_FONT)
        content.addView(Perf.section("Appearance.fonts") { fontPicker("labels", look.labelFont) { changeLabelFont(it) } })

        if (list == null) {
            section(getString(R.string.font_app))
            content.addView(fontPicker("app", prefs.appFont) { changeAppFont(it) })
        }

        section(getString(R.string.order))
        content.addView(Ui.button(this, getString(R.string.arrange_order)) {
            val order = Intent(this, OrderActivity::class.java)
            @Suppress("DEPRECATION")
            if (list == null) startActivity(order)
            else startActivityForResult(order.putExtra(OrderActivity.EXTRA_APPS, ArrayList(list.apps)), REQ_ORDER)
        }.themed { tile(false); setTextColor(tileText(false)) })
        frameColors()

        // Restores the scroll positions before the first draw (with post, one frame showed at the start).
        val row = wallpaperRow!!
        // The preview only draws its apps after the first layout: the old screen stays until then.
        content.beforeNextDraw(skipFrame = from != null) {
            replaced = null
            val fontsTop = from?.position(STATE_FONTS_TOP)
            scroll.scrollTo(0, if (fontsTop != null) fontRows.getValue("app").top - fontsTop else from?.getInt(STATE_SCROLL) ?: y)
            row.scrollTo(x ?: selectedSwatchX(), 0)
        }
    }

    /** Position [key] of the screen that this one replaces; null = goes to the chosen option. */
    private fun Bundle.position(key: String): Int? = if (containsKey(key)) getInt(key) else null

    /** Position of the background row that keeps the chosen one in view, near the start. */
    private fun selectedSwatchX(): Int {
        val col = swatches[look.wallpaper] ?: return 0
        return (col.left - dp(24)).coerceAtLeast(0)
    }

    /** Marks the chosen background and updates only the preview (the screen isn't rebuilt). */
    private fun selectWallpaper(value: String) {
        look.wallpaper = value
        preview.applyLook(look)
        // "From background" theme: the app colors follow the new background.
        if (look.themeMode == Theme.MODE_WALLPAPER && reapplyTheme()) recolor()
        for ((key, sw) in swatches) sw.mark(key == value)
        showDefault(LookPart.WALLPAPER)
        if (focusList == null) syncLockScreen() // the lock screen follows the default background
        builtState = screenState() // the screen already shows the change
    }

    /** Changes the font of the app names, which only shows in the preview (the screen isn't rebuilt). */
    private fun changeLabelFont(id: String) {
        look.labelFont = id
        refreshPreview()
        showDefault(LookPart.LABEL_FONT)
        builtState = screenState() // the screen already shows the change
    }

    /** The app font is in the theme of the screen: shows it in every text, with the fonts still under the finger. */
    private fun changeAppFont(id: String) {
        prefs.appFont = id
        openAgain(Bundle().apply {
            // The texts above may change height, so the position is the one of the fonts.
            putInt(STATE_FONTS_TOP, fontRows.getValue("app").top - scroll.scrollY)
            putInt(STATE_WALLPAPERS, wallpaperRow!!.scrollX)
            for ((key, row) in fontRows) putInt(STATE_FONTS + key, row.scrollX)
        })
    }

    /**
     * Opens this screen again on top of itself, at [positions], for a new app font: on some phones
     * (Samsung) the font only changes in a new screen. The old one stays behind until the new one is
     * ready, without an animation, so nothing flickers (recreate() leaves the window empty for a moment).
     */
    private fun openAgain(positions: Bundle) {
        if (isFinishing) return // second tap before the new screen shows up
        startActivity(Intent(this, AppearanceActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION).putExtra(EXTRA_POSITIONS, positions))
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    /** Runs [action] when the next frame is ready; [skipFrame] doesn't draw that one, only the one after it. */
    private fun View.beforeNextDraw(skipFrame: Boolean = false, action: () -> Unit) {
        viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                viewTreeObserver.removeOnPreDrawListener(this)
                action()
                return !skipFrame
            }
        })
    }

    /** Applies the chosen theme to this screen right away, without closing it, and rebuilds the options. */
    private fun applyTheme() {
        reapplyTheme()
        build()
    }

    /** Swaps the theme colors of the screen as it is: much faster than building it again. */
    private fun recolor() {
        frameColors()
        recolors.forEach { it() }
        defaults.keys.forEach { showDefault(it) }
    }

    /** Colors of the views that stay when the options are rebuilt. */
    private fun frameColors() {
        scroll.setBackgroundColor(Ui.BG)
        previewBorder?.setStroke(dp(2), palette.line)
    }

    /** Sets the theme colors of this view with [colors], now and when the theme changes. */
    private fun <V : View> V.themed(colors: V.() -> Unit): V {
        colors()
        recolors += { colors() }
        return this
    }

    private fun themedText(s: CharSequence, sp: Float, bold: Boolean = false, color: () -> Int): TextView =
        Ui.text(this, s, sp, bold = bold).themed { setTextColor(color()) }

    /** Background of an option; the chosen one ([on]) is highlighted. */
    private fun View.tile(on: Boolean) { background = Ui.rounded(context, if (on) Ui.ACCENT else Ui.TILE, 16) }
    /** Text on [tile], and the smaller line below it. */
    private fun tileText(on: Boolean) = Ui.onColor(if (on) Ui.ACCENT else Ui.TILE)
    private fun tileSubtext(on: Boolean) = if (on) Palette.withAlpha(tileText(true), 220) else Ui.MUTED

    /** With the option on, takes the current background to the lock screen. */
    private fun syncLockScreen() {
        if (!prefs.lockScreenWallpaper || !Look.lockScreenSupported(this)) return
        Look.applyToLockScreen(this, prefs) { ok ->
            if (!ok) Toast.makeText(this, getString(R.string.could_not_set_lock_screen), Toast.LENGTH_LONG).show()
        }
    }

    /** "Also use on the lock screen": applies to the current background and to the next changes. */
    private fun lockScreenSwitch() = optionSwitch(R.string.lock_screen_too, prefs.lockScreenWallpaper, dp(12)) { on ->
        prefs.lockScreenWallpaper = on
        syncLockScreen()
    }

    /** "Surprise of the day": background, fonts and icons drawn every day. Turning it on draws right away. */
    private fun dailyShuffleSwitch() = optionSwitch(R.string.daily_shuffle, prefs.dailyShuffle, dp(16)) { on ->
        prefs.dailyShuffle = on
        if (on) {
            DailyShuffle.shuffleNow(this, prefs)
            // Read in the background now, so the new screen is built only once, with the drawn icons.
            IconPacks.sync(this, look.iconPack) {}
            surpriseDeadline = SystemClock.uptimeMillis() + SURPRISE_MAX_WAIT_MS
            scroll.removeCallbacks(showSurprise)
            scroll.postDelayed(showSurprise, SWITCH_SLIDE_MS)
        }
    }

    /** Until when to wait for the drawn icon pack. */
    private var surpriseDeadline = 0L
    /** Shows what was drawn. Opening a screen keeps the main thread busy, so first the switch finishes sliding. */
    private val showSurprise = object : Runnable {
        override fun run() {
            if (IconPacks.loading && SystemClock.uptimeMillis() < surpriseDeadline) scroll.postDelayed(this, 50)
            // Without the positions of the rows: they go to what was drawn.
            else openAgain(Bundle().apply { putInt(STATE_SCROLL, scroll.scrollY) })
        }
    }

    private fun optionSwitch(label: Int, on: Boolean, top: Int, onChange: (Boolean) -> Unit): View = Switch(this).apply {
        text = getString(label)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        isChecked = on
        setOnCheckedChangeListener { _, checked -> onChange(checked) }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = top }
    }.themed {
        setTextColor(Ui.TEXT)
        background = Ui.rounded(context, Ui.TILE, 16)
        Theme.tintSwitch(this, palette)
    }

    /** Updates the preview with the current choices (background, apps, size, style, names). */
    private fun refreshPreview() {
        preview.applyLook(look)
        val apps = Apps.allowed(this, focusList?.apps ?: prefs.allowedApps).ifEmpty { Apps.launchable(this).take(4) }
        preview.showApps(apps, look) {}
    }

    /** Thumbnail of the simple screen, proportional to the device screen size. */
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

        preview.actionButton.setImageResource(if (focusList == null) R.drawable.ic_lock else R.drawable.ic_close)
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

        fun add(label: String, choice: String) = row.addView(
            WallpaperSwatch(this, label, WallpaperSwatch.thumb(this, choice)).apply {
                swatches[choice] = this
                mark(look.wallpaper == choice)
                setOnClickListener { selectWallpaper(choice) }
            })
        // Photo already chosen (if any)
        val photo = if (focusList == null) Look.PHOTO else look.wallpaper.takeIf { Look.isPhoto(it) }
        if (photo != null && Look.hasPhoto(this, photo)) add(getString(R.string.your_photo), photo)
        // Choose a new photo
        row.addView(WallpaperSwatch(this, getString(R.string.choose_photo),
            WallpaperSwatch.plus(this).themed { setTextColor(Ui.TEXT); setBackgroundColor(Ui.TILE) }).apply {
            setOnClickListener { pickImage() }
        }.themed { mark(false) })
        // Built-in backgrounds
        Look.PRESETS.forEachIndexed { i, p -> add(getString(p.name), "preset:$i") }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
            wallpaperRow = this
        }
    }

    /** Reads the chosen icon pack in the background and updates the preview when it's done. */
    private fun syncIconPack() = IconPacks.sync(this, look.iconPack, focusList?.apps) { if (!isDestroyed) build() }

    private fun currentDownloadState(): String = IconPackDownloads.CATALOG.joinToString(",") {
        it.pkg + ":" + (IconPackDownloads.progress(it.pkg) != null) + ":" + IconPackDownloads.isDownloaded(this, it.pkg)
    }

    /** Download progressed: only swaps the text; started, finished or was deleted: rebuilds the list. */
    private fun onDownloadsChanged() {
        if (isDestroyed) return
        val state = currentDownloadState()
        if (state != downloadState) {
            packs = IconPacks.available(this)
            dropMissingPack()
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
            // It worked and the screen is still open: picks the downloaded pack right away.
            else if (!isDestroyed && look.iconPack == null) {
                look.iconPack = pack.pkg
                syncIconPack()
                build()
            }
        }
    }

    /**
     * "System default" + the installed or downloaded packs, one per row; below, the
     * open-source packs that can be downloaded (see [IconPackDownloads]).
     */
    private fun iconPackPicker(): View {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, 0)
        }
        downloadStatus.clear()
        downloadState = currentDownloadState()
        val current = look.iconPack

        /** List row: icon, name (and an optional smaller line) and an optional button on the right. */
        fun row(
            label: String, sub: String?, icon: android.graphics.drawable.Drawable?, selected: Boolean,
            onClick: () -> Unit, trailing: View? = null,
        ): TextView? {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                themed { tile(selected) }
                setPadding(dp(16), dp(12), dp(12), dp(12))
                contentDescription = listOfNotNull(label, sub, if (selected) getString(R.string.selected) else null).joinToString(", ")
                setOnClickListener { onClick() }
            }
            r.addView(ImageView(this).apply {
                if (icon != null) setImageDrawable(icon) else setImageResource(android.R.drawable.sym_def_app_icon)
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, dp(8), 0)
            }
            texts.addView(themedText(label, 17f, bold = selected) { tileText(selected) }.apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val subView = sub?.let {
                themedText(it, 13f) { tileSubtext(selected) }.also { t -> texts.addView(t) }
            }
            r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (trailing != null) r.addView(trailing)
            list.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) })
            return subView
        }

        fun choose(pkg: String?) {
            if (look.iconPack == pkg) return
            look.iconPack = pkg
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
                    themed { setColorFilter(if (selected) tileText(true) else Ui.MUTED) }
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
            list.addView(themedText(getString(R.string.icon_pack_get_more), 14f) { Ui.MUTED }.apply {
                setPadding(dp(4), dp(18), dp(4), 0)
            })
            for (d in offered) {
                val progress = IconPackDownloads.progress(d.pkg)
                val status = if (progress != null) progressText(d, progress)
                    else getString(R.string.icon_pack_download_size, size(d.bytes))
                val arrow = getDrawable(android.R.drawable.stat_sys_download)?.mutate()?.apply {
                    setTint(Ui.ACCENT)
                    recolors += { setTint(Ui.ACCENT) }
                }
                val subView = row(d.name, status + "\n" + d.credit, arrow, false, {
                    if (IconPackDownloads.progress(d.pkg) != null) IconPackDownloads.cancel(d.pkg)
                    else confirmDownload(d)
                })
                if (progress != null && subView != null) {
                    // The status line becomes just the progress (the credit is left out while downloading).
                    subView.text = status
                    downloadStatus[d.pkg] = subView
                }
            }
        }
        return list
    }

    /** Row with the fonts, each one written in itself. */
    private fun fontPicker(key: String, selected: String, onSelect: (String) -> Unit): View {
        val oldX = replaced.let { if (it != null) it.position(STATE_FONTS + key) else fontRows[key]?.scrollX }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        var chosen = Fonts.get(selected).id
        /** Marks each font as chosen or not, also when the theme colors change. */
        val marks = ArrayList<() -> Unit>()
        for (f in Fonts.ALL) {
            val name = getString(f.name)
            val face = Fonts.typeface(this, f.id) ?: Typeface.DEFAULT
            // Always in their own font, not in the app's.
            val sample = Ui.text(this, "Aa", 30f).apply { typeface = face; gravity = Gravity.CENTER }
            val label = oneLine(Ui.text(this, name, 13f), 13, 9).apply { typeface = face }
            val option = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(12), dp(8), dp(12))
                addView(sample)
                addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                setOnClickListener {
                    if (f.id == chosen) return@setOnClickListener
                    chosen = f.id
                    marks.forEach { it() }
                    onSelect(f.id)
                }
            }
            marks += {
                val on = f.id == chosen
                option.tile(on)
                option.contentDescription = name + if (on) ", " + getString(R.string.selected) else ""
                sample.setTextColor(tileText(on))
                label.setTextColor(if (on) tileText(true) else Ui.MUTED)
            }
            row.addView(option, LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        marks.forEach { it() }
        recolors += marks
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
            fontRows[key] = this
            // Same scroll position as before; the first time, keeps the chosen font in view.
            val i = Fonts.ALL.indexOf(Fonts.get(selected))
            val x = oldX ?: ((i - 1) * dp(104)).coerceAtLeast(0)
            beforeNextDraw { scrollTo(x, 0) }
        }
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
                themed { tile(on) }
                setPadding(dp(6), dp(14), dp(6), dp(14))
                contentDescription = "$title, $subtitle" + if (on) ", " + getString(R.string.selected) else ""
                setOnClickListener { onSelect(i) }
                addView(oneLine(themedText(title, 17f, bold = true) { tileText(on) }, 17, 11),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(oneLine(themedText(subtitle, 13f) { tileSubtext(on) }, 13, 9),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // MATCH_PARENT for the height: every tile in the row gets the height of the tallest.
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        return row
    }

    /** Text on a single line that shrinks to fit (with a large font or long names). */
    private fun oneLine(t: TextView, maxSp: Int, minSp: Int): TextView = t.apply {
        gravity = Gravity.CENTER
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
    }

    /** Title of a section. In a focus list, [part] also shows whether it follows the default look. */
    private fun section(title: String, part: LookPart? = null) {
        val row = LinearLayout(this).apply { setPadding(dp(4), dp(26), dp(4), 0) }
        row.addView(themedText(title.uppercase(), 13f, bold = true) { Ui.MUTED },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (part != null && focusLook != null) {
            val state = Ui.text(this, "", 14f)
            row.addView(state)
            defaults[part] = state
            showDefault(part)
        }
        content.addView(row)
    }

    /** "Default" while [part] follows the default look; after a change, the button to go back to it. */
    private fun showDefault(part: LookPart) {
        val view = defaults[part] ?: return
        val changed = part in focusLook!!.changes
        view.text = getString(if (changed) R.string.look_use_default else R.string.look_default)
        view.setTextColor(if (changed) Ui.ACCENT else Ui.MUTED)
        view.setOnClickListener {
            focusLook!!.reset(part)
            if (part == LookPart.ICON_PACK) syncIconPack()
            applyTheme() // the theme may follow the background
        }
        view.isClickable = changed
    }

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        // With full lock, allows the image picker only while it's open.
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
        if (requestCode == REQ_ORDER) {
            // onResume comes next and rebuilds the screen.
            data?.getStringArrayListExtra(OrderActivity.EXTRA_APPS)?.let { focusList = focusList?.copy(apps = it) }
            return
        }
        val uri = data?.data
        if (requestCode != REQ_IMAGE || resultCode != RESULT_OK || uri == null) return
        Toast.makeText(this, getString(R.string.applying_photo), Toast.LENGTH_SHORT).show()
        thread {
            val choice = if (focusList != null) Look.saveFocusPhoto(this, uri)
                else Look.PHOTO.takeIf { Look.saveWallpaper(this, uri) }
            choice?.let { Look.wallpaperPalette(this, it) } // ready before the screen asks for it
            runOnUiThread {
                if (choice != null) { look.wallpaper = choice; if (focusList == null) syncLockScreen() }
                else Toast.makeText(this, getString(R.string.could_not_use_image), Toast.LENGTH_LONG).show()
                applyTheme() // the theme may follow the background
            }
        }
    }

    companion object {
        /** Focus list to change ([Focus.pack]); also in the result. */
        const val EXTRA_LIST = "focus_list"
        private const val REQ_IMAGE = 1
        private const val REQ_ORDER = 2
        /** How long the switch takes to slide (Android's own animation). */
        private const val SWITCH_SLIDE_MS = 250L
        private const val SURPRISE_MAX_WAIT_MS = 1500L
        private const val STATE_SCROLL = "scroll_y"
        private const val EXTRA_POSITIONS = "positions"
        private const val STATE_FONTS_TOP = "fonts_top"
        private const val STATE_WALLPAPERS = "wallpapers_x"
        private const val STATE_FONTS = "fonts_x_"
    }
}
