package com.modosimples.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.modosimples.launcher.Ui.dp
import java.io.File
import kotlin.math.max

/** Backgrounds, tile styles and sizes of the simple screen. */
object Look {

    // ---------- Backgrounds ----------

    /**
     * Built-in background: simple gradient ([colors]) or drawn in code ([art]).
     * [theme] = app colors in the "From background" theme. It's REQUIRED (no default value): a new
     * background without its own theme doesn't compile.
     * [light] = light (pastel) background: the dark overlay on top is stronger, so the
     * clock and the white names stay readable.
     * The position in the list is saved in the preferences ("preset:N"): only append at the end.
     */
    class Preset(
        val name: Int, // R.string.wp_*
        val theme: Palette,
        val colors: IntArray = intArrayOf(),
        val art: ArtWallpaper.Art? = null,
        val light: Boolean = false,
    )

    private fun c(v: Long) = v.toInt()
    private fun blob(x: Float, y: Float, r: Float, color: Long) = ArtWallpaper.Blob(x, y, r, c(color))

    val PRESETS = listOf(
        Preset(R.string.wp_black, theme = Palette.DARK, colors = intArrayOf(c(0xFF000000), c(0xFF000000))),
        Preset(R.string.wp_midnight, theme = Palette.of(0xFF0B1A20, 0xFF16303A, 0xFFFFFFFF, 0xFF9DB6C0, 0xFF5CC8E6, light = false), colors = intArrayOf(c(0xFF0F2027), c(0xFF203A43), c(0xFF2C5364))),
        Preset(R.string.wp_ocean, theme = Palette.of(0xFF0C1440, 0xFF18245E, 0xFFFFFFFF, 0xFFA4B4E0, 0xFF26D0CE, light = false), colors = intArrayOf(c(0xFF1A2980), c(0xFF26D0CE))),
        Preset(R.string.wp_amethyst, theme = Palette.of(0xFF1C0F26, 0xFF2E1A3C, 0xFFFFFFFF, 0xFFBBA6CC, 0xFFB57EDC, light = false), colors = intArrayOf(c(0xFF41295A), c(0xFF2F0743))),
        Preset(R.string.wp_sunset, theme = Palette.of(0xFF24121F, 0xFF3A1E33, 0xFFFFFFFF, 0xFFD9B0B8, 0xFFFF7E5F, light = false), colors = intArrayOf(c(0xFFFF7E5F), c(0xFF6A3093))),
        Preset(R.string.wp_forest, theme = Palette.of(0xFF0C1E20, 0xFF173234, 0xFFFFFFFF, 0xFFA3C4B4, 0xFF71B280, light = false), colors = intArrayOf(c(0xFF134E5E), c(0xFF71B280))),
        Preset(R.string.wp_graphite, theme = Palette.of(0xFF161718, 0xFF2A2C2E, 0xFFFFFFFF, 0xFFA8AAAD, 0xFFB0B6BE, light = false), colors = intArrayOf(c(0xFF232526), c(0xFF414345))),
        // ---- "Aesthetic": drawn in code (ArtWallpaper) ----
        Preset(R.string.wp_peach, theme = Palette.of(0xFFFFF4EE, 0xFFFFFFFF, 0xFF3A2420, 0xFF8A6A62, 0xFFD9644A, light = true), light = true, art = ArtWallpaper.Art.Mesh(c(0xFFFFD9C7), c(0xFFF6B8B8), listOf(
            blob(0.1f, 0.12f, 0.55f, 0xFFFFC3A0), blob(0.95f, 0.3f, 0.5f, 0xFFF7A8C4),
            blob(0.2f, 0.75f, 0.55f, 0xFFC9B6F2), blob(0.9f, 0.95f, 0.45f, 0xFFFFE3B8),
        ))),
        Preset(R.string.wp_lavender, theme = Palette.of(0xFFF5F0FD, 0xFFFFFFFF, 0xFF2A2140, 0xFF746A8C, 0xFF7B5CD6, light = true), light = true, art = ArtWallpaper.Art.Mesh(c(0xFFD9C8F5), c(0xFFB9C9F2), listOf(
            blob(0.0f, 0.05f, 0.55f, 0xFFF2C4E3), blob(1.0f, 0.35f, 0.55f, 0xFFA7C7F2),
            blob(0.15f, 0.7f, 0.5f, 0xFFC4B0F0), blob(0.85f, 1.0f, 0.5f, 0xFFF0D6F5),
        ))),
        Preset(R.string.wp_mint, theme = Palette.of(0xFFEEF9F4, 0xFFFFFFFF, 0xFF15332B, 0xFF5D7D74, 0xFF1F8A70, light = true), light = true, art = ArtWallpaper.Art.Mesh(c(0xFFC8EEDF), c(0xFFA9DCE6), listOf(
            blob(0.05f, 0.1f, 0.55f, 0xFFE5F5C8), blob(1.0f, 0.4f, 0.5f, 0xFF9AD6E8),
            blob(0.1f, 0.85f, 0.55f, 0xFFB8E6CF), blob(0.95f, 0.95f, 0.4f, 0xFFD5F0F5),
        ))),
        Preset(R.string.wp_cotton_candy, theme = Palette.of(0xFFFDF1F7, 0xFFFFFFFF, 0xFF33213A, 0xFF7E6A86, 0xFFD6457F, light = true), light = true, art = ArtWallpaper.Art.Mesh(c(0xFFFBD3E9), c(0xFFBBD6FB), listOf(
            blob(0.9f, 0.08f, 0.5f, 0xFFFFC1DC), blob(0.05f, 0.45f, 0.55f, 0xFFC7D8FF),
            blob(0.95f, 0.7f, 0.5f, 0xFFE2C6FF), blob(0.3f, 1.0f, 0.5f, 0xFFA8E0FF),
        ))),
        Preset(R.string.wp_aurora, theme = Palette.of(0xFF070B1E, 0xFF121A36, 0xFFFFFFFF, 0xFF9AA6C8, 0xFF1FC8A0, light = false), art = ArtWallpaper.Art.Mesh(c(0xFF070B1E), c(0xFF0B1026), listOf(
            blob(0.15f, 0.2f, 0.6f, 0xAA1FC8A0), blob(0.95f, 0.35f, 0.55f, 0x997B5CFF),
            blob(0.3f, 0.85f, 0.6f, 0x881E90FF), blob(1.0f, 1.0f, 0.45f, 0x66FF6FD8),
        ))),
        Preset(R.string.wp_terracotta, theme = Palette.of(0xFFF7EEE4, 0xFFFFFCF8, 0xFF3B2419, 0xFF866657, 0xFFB8573A, light = true), light = true, art = ArtWallpaper.Art.Boho(
            sky = intArrayOf(c(0xFFF3E6D6), c(0xFFE9D2BC)),
            sun = c(0xFFD98C6A),
            hills = intArrayOf(c(0xFFC9A184), c(0xFFB8735A), c(0xFF8E5A47)),
        )),
        Preset(R.string.wp_dunes, theme = Palette.of(0xFF1C1428, 0xFF2E2140, 0xFFFFFFFF, 0xFFC4A9C0, 0xFFF4A988, light = false), art = ArtWallpaper.Art.Dunes(
            sky = intArrayOf(c(0xFF2B1E3F), c(0xFF8A4F7D), c(0xFFF4A988)),
            layers = intArrayOf(c(0xFFE58C7A), c(0xFFB5617A), c(0xFF6E3B6E), c(0xFF35224A)),
        )),
    )

    fun presetDrawable(index: Int): Drawable {
        val p = PRESETS[index.coerceIn(PRESETS.indices)]
        return p.art?.let { ArtWallpaper(it) } ?: GradientDrawable(GradientDrawable.Orientation.TL_BR, p.colors)
    }

    /**
     * Palettes of the last photos, by [wallpaperKey]: the default one, the focus list's and the one
     * being edited. Read and written on any thread: lock it.
     */
    private val photoPalettes = object : LinkedHashMap<String, Palette>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Palette>) = size > 3
    }

    /** Palette of the "From background" theme: the built-in background's, or generated from the photo. */
    fun wallpaperPalette(ctx: Context, choice: String): Palette {
        if (!hasPhoto(ctx, choice)) return PRESETS[presetIndex(choice)].theme
        val key = wallpaperKey(ctx, choice)
        synchronized(photoPalettes) { photoPalettes[key] }?.let { return it }
        // The colors come from the thumbnail: no need to read the whole photo.
        val bmp = wallpaperThumb(ctx, choice) ?: return PRESETS[presetIndex(choice)].theme
        return Palette.fromBitmap(bmp).also { synchronized(photoPalettes) { photoPalettes[key] = it } }
    }

    /** The photo of the default background. */
    const val PHOTO = "image"
    /** Photo of a focus list: followed by the file name. */
    private const val FOCUS_PHOTO = "photo:"

    private fun presetIndex(choice: String) =
        (choice.removePrefix("preset:").toIntOrNull() ?: 1).coerceIn(PRESETS.indices)

    private fun wallpaperFile(ctx: Context) = File(ctx.filesDir, "wallpaper.jpg")
    private fun focusPhotos(ctx: Context) = File(ctx.filesDir, "focus_wallpapers")

    /** File of the photo of [choice], or null for a built-in background. */
    private fun photoFile(ctx: Context, choice: String): File? = when {
        choice == PHOTO -> wallpaperFile(ctx)
        choice.startsWith(FOCUS_PHOTO) -> File(focusPhotos(ctx), choice.removePrefix(FOCUS_PHOTO))
        else -> null
    }

    fun isPhoto(choice: String) = choice == PHOTO || choice.startsWith(FOCUS_PHOTO)

    private class Photo(val stamp: Long, val bitmap: Bitmap)
    /**
     * Full-size photos kept in memory: only the ones the home screen may show (the default
     * background and the one of the focus list in use). Other photos (a list being edited) are
     * decoded when asked and not kept, so they never push out the ones of the home screen.
     */
    private val photos = HashMap<String, Photo>()
    /** Thumbnails of the pickers (about 150 KB each), by choice. */
    private val thumbs = object : LinkedHashMap<String, Photo>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Photo>) = size > 6
    }

    /** Photo of [choice] (resized), or null if it's a built-in background or the file is gone. */
    fun wallpaperBitmap(ctx: Context, choice: String): Bitmap? {
        val f = photoFile(ctx, choice) ?: return null
        val stamp = f.lastModified() // 0 if it doesn't exist
        if (stamp == 0L) return null
        photos[choice]?.takeIf { it.stamp == stamp }?.let { return it.bitmap }
        val bmp = Perf.section("Look.decodeWallpaper") { BitmapFactory.decodeFile(f.path) } ?: return null
        val prefs = Prefs(ctx)
        val homeChoices = setOf(prefs.wallpaper, prefs.activeLook.wallpaper)
        photos.keys.retainAll(homeChoices)
        if (choice in homeChoices) photos[choice] = Photo(stamp, bmp)
        return bmp
    }

    /** Decodes the thumbnails, one at a time, off the main thread. */
    private val thumbLoader = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "thumbs").apply { isDaemon = true }
    }

    /** There's a saved photo for [choice] (false for a built-in background). */
    fun hasPhoto(ctx: Context, choice: String) = photoFile(ctx, choice)?.exists() == true

    /** Thumbnail of [choice] already in memory, or null. */
    private fun cachedThumb(choice: String, stamp: Long): Bitmap? =
        synchronized(thumbs) { thumbs[choice]?.takeIf { it.stamp == stamp }?.bitmap }

    /** Small version of the photo of [choice] for a thumbnail, or null if it's a built-in background or the file is gone. */
    @BackgroundThread
    private fun wallpaperThumb(ctx: Context, choice: String): Bitmap? {
        val f = photoFile(ctx, choice) ?: return null
        val stamp = f.lastModified()
        if (stamp == 0L) return null
        cachedThumb(choice, stamp)?.let { return it }
        val bmp = Perf.section("Look.decodeThumb") {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            val target = ctx.dp(THUMB_HEIGHT_DP)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        synchronized(thumbs) { thumbs[choice] = Photo(stamp, bmp) }
        return bmp
    }

    /**
     * Shows a thumbnail of the background [choice] in [image]. A photo already in memory shows
     * right away; otherwise it's decoded in the background and shows when ready (the tile color until then).
     */
    fun setThumb(image: ImageView, choice: String) {
        val ctx = image.context.applicationContext
        val f = photoFile(ctx, choice)
        if (f == null) { image.setImageDrawable(presetDrawable(presetIndex(choice))); return }
        image.tag = choice
        cachedThumb(choice, f.lastModified())?.let { image.setImageBitmap(it); return }
        image.setImageDrawable(android.graphics.drawable.ColorDrawable(Ui.TILE))
        thumbLoader.execute {
            val bmp = wallpaperThumb(ctx, choice) ?: return@execute
            image.post { if (image.tag == choice) image.setImageBitmap(bmp) }
        }
    }

    /** Height of the largest background thumbnail ([WallpaperSwatch]). */
    const val THUMB_HEIGHT_DP = 104

    /** Saves a photo for a focus list and returns its choice value, or null if it didn't work. */
    @BackgroundThread
    fun saveFocusPhoto(ctx: Context, uri: Uri): String? {
        val dir = focusPhotos(ctx).apply { mkdirs() }
        // A new name each time: the list keeps the old photo until the change is saved.
        val file = File(dir, java.util.UUID.randomUUID().toString() + ".jpg")
        return if (saveWallpaper(ctx, uri, file)) FOCUS_PHOTO + file.name else null
    }

    /** Deletes the photos that no focus list uses anymore. */
    fun cleanFocusPhotos(ctx: Context, prefs: Prefs) {
        val used = Focus.lists(prefs).mapNotNull { it.look[LookPart.WALLPAPER]?.removePrefix(FOCUS_PHOTO) }
        focusPhotos(ctx).listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    /** Copies the chosen photo to the app's storage, scaled down to the screen size. */
    fun saveWallpaper(ctx: Context, uri: Uri, to: File = wallpaperFile(ctx)): Boolean = try {
        val dm = ctx.resources.displayMetrics
        val target = max(dm.widthPixels, dm.heightPixels)
        val bmp: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            val src = android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)
            android.graphics.ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val longest = max(info.size.width, info.size.height)
                if (longest > target) {
                    val s = target.toFloat() / longest
                    decoder.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
                }
                decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
            ctx.contentResolver.openInputStream(uri)!!.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }!!
        }
        to.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        true
    } catch (e: Exception) {
        false
    }

    /** Identifies the background [choice]: changes when the choice or the saved photo changes. */
    fun wallpaperKey(ctx: Context, choice: String): String =
        photoFile(ctx, choice)?.let { choice + "|" + it.lastModified() } ?: choice

    /** Shows the background [choice] in [image]. Returns true if it's a photo. */
    fun setBackground(image: ImageView, choice: String): Boolean {
        val bmp = wallpaperBitmap(image.context, choice)
        if (bmp != null) image.setImageBitmap(bmp) else image.setImageDrawable(presetDrawable(presetIndex(choice)))
        return bmp != null
    }

    /** Applies the background [choice] to an ImageView and adjusts the dark overlay on top. */
    fun applyWallpaper(choice: String, image: ImageView, scrim: View) {
        scrim.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, when {
            // Darkens more at the top (clock) and at the bottom, so the text stays readable.
            setBackground(image, choice) -> intArrayOf(Color.argb(150, 0, 0, 0), Color.argb(60, 0, 0, 0), Color.argb(110, 0, 0, 0))
            PRESETS[presetIndex(choice)].light -> intArrayOf(Color.argb(120, 0, 0, 0), Color.argb(45, 0, 0, 0), Color.argb(80, 0, 0, 0))
            else -> intArrayOf(Color.argb(70, 0, 0, 0), Color.TRANSPARENT, Color.argb(40, 0, 0, 0))
        })
    }

    // ---------- Lock screen ----------

    /** One apply at a time, in the order of the taps (switching backgrounds fast doesn't mix them up). */
    private val lockExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Does the device let this app change the lock screen wallpaper? */
    fun lockScreenSupported(ctx: Context): Boolean {
        val wm = android.app.WallpaperManager.getInstance(ctx)
        return wm.isWallpaperSupported && wm.isSetWallpaperAllowed
    }

    /**
     * Puts the chosen background (without the dark overlay) on the lock screen, in the background.
     * [onDone] runs on the main thread with true if it worked.
     */
    fun applyToLockScreen(ctx: Context, prefs: Prefs, onDone: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val choice = prefs.wallpaper
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        lockExecutor.execute {
            val ok = try {
                val bmp = renderFullScreen(app, choice)
                android.app.WallpaperManager.getInstance(app)
                    .setBitmap(bmp, null, true, android.app.WallpaperManager.FLAG_LOCK) != 0
            } catch (e: Exception) {
                false
            }
            main.post { onDone(ok) }
        }
    }

    /** The background [choice] drawn at the real screen size (photo cropped to the center). */
    private fun renderFullScreen(ctx: Context, choice: String): Bitmap {
        val dm = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(dm)
        val w = minOf(dm.widthPixels, dm.heightPixels)
        val h = max(dm.widthPixels, dm.heightPixels)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val photo = if (choice == "image") wallpaperFile(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) } else null
        if (photo != null) {
            val s = max(w.toFloat() / photo.width, h.toFloat() / photo.height)
            canvas.translate((w - photo.width * s) / 2f, (h - photo.height * s) / 2f)
            canvas.scale(s, s)
            canvas.drawBitmap(photo, 0f, 0f, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        } else {
            val idx = (choice.removePrefix("preset:").toIntOrNull() ?: 1).coerceIn(PRESETS.indices)
            presetDrawable(idx).apply { setBounds(0, 0, w, h) }.draw(canvas)
        }
        return out
    }

    // ---------- App colors ----------

    /** The style uses the icon color (only "app colors" paints the tile background with it). */
    fun usesAppColor(size: Int, style: Int) = size != SIZE_MINI && style == STYLE_COLOR

    /** Tile color of [app] (kept per icon pack and app). */
    fun appColorFor(app: AppEntry, icon: Drawable): Int = appColor("${IconPacks.generation}|${app.key}", icon)

    private val colorCache = HashMap<String, Int>()

    /** Dominant color of the icon, adjusted to look good as the tile background. */
    fun appColor(pkg: String, icon: Drawable): Int = colorCache.getOrPut(pkg) {
        val size = 32
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        icon.draw(Canvas(bmp))
        val px = IntArray(size * size).also { bmp.getPixels(it, 0, size, 0, 0, size, size) }

        // Groups the pixels by hue (12 bands) and picks the most "colorful" band.
        val weight = FloatArray(12)
        val sums = Array(12) { FloatArray(3) }
        val hsv = FloatArray(3)
        for (c in px) {
            if (Color.alpha(c) < 200) continue
            Color.colorToHSV(c, hsv)
            if (hsv[1] < 0.2f || hsv[2] < 0.2f) continue
            val b = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
            val w = hsv[1] * hsv[2]
            weight[b] += w
            sums[b][0] += Color.red(c) * w; sums[b][1] += Color.green(c) * w; sums[b][2] += Color.blue(c) * w
        }
        val best = weight.indices.maxByOrNull { weight[it] }!!
        if (weight[best] < 3f) return@getOrPut Color.rgb(70, 74, 86) // colorless icon: bluish gray
        val w = weight[best]
        val avg = Color.rgb((sums[best][0] / w).toInt(), (sums[best][1] / w).toInt(), (sums[best][2] / w).toInt())
        Color.colorToHSV(avg, hsv)
        hsv[1] = hsv[1].coerceIn(0.45f, 0.75f)
        hsv[2] = 0.62f
        Color.HSVToColor(hsv)
    }

    private fun shade(color: Int, factor: Float): Int {
        val hsv = FloatArray(3).also { Color.colorToHSV(color, it) }
        hsv[2] = (hsv[2] * factor).coerceIn(0f, 1f)
        return Color.HSVToColor(hsv)
    }

    // ---------- Tiles ----------

    const val SIZE_SMALL = 0
    const val SIZE_MEDIUM = 1
    const val SIZE_LARGE = 2
    const val SIZE_MINI = 3 // list of all apps in normal mode

    const val STYLE_COLOR = 0
    const val STYLE_GLASS = 1
    const val STYLE_DARK = 2
    const val STYLE_NONE = 3 // no square: icon only

    fun columns(size: Int) = when (size) {
        SIZE_SMALL -> 3
        SIZE_LARGE -> 1
        SIZE_MINI -> 4
        else -> 2
    }

    private fun tileBackground(ctx: Context, style: Int, color: Int): Drawable {
        val radius = ctx.dp(28).toFloat()
        val shape = when (style) {
            STYLE_GLASS -> GradientDrawable().apply {
                setColor(Color.argb(60, 255, 255, 255))
                setStroke(ctx.dp(1), Color.argb(50, 255, 255, 255))
            }
            STYLE_DARK -> GradientDrawable().apply { setColor(Color.argb(235, 28, 28, 30)) }
            else -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(shade(color, 1.25f), shade(color, 0.8f))
            )
        }
        shape.cornerRadius = radius
        return RippleDrawable(ColorStateList.valueOf(Color.argb(70, 255, 255, 255)), shape, null)
    }

    private val defaultBold: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.BOLD) }

    /** Creates an app tile at the chosen size and style. [font] = font of the name (null = the system one); [image] shows the icon. */
    fun tile(
        ctx: Context, app: AppEntry, icon: Drawable, size: Int, style: Int, showLabel: Boolean = true,
        font: Typeface? = null, image: ImageView = ImageView(ctx),
    ): View {
        val horizontal = size == SIZE_LARGE && showLabel
        val layout = LinearLayout(ctx).apply {
            orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (horizontal) Gravity.CENTER_VERTICAL else Gravity.CENTER
            contentDescription = app.label
            isClickable = true
        }
        val iconPx = ctx.dp(when (size) { SIZE_SMALL -> 60; SIZE_MEDIUM -> 84; SIZE_LARGE -> 76; else -> 54 })
        val textSp = when (size) { SIZE_SMALL -> 16f; SIZE_MEDIUM -> 21f; SIZE_LARGE -> 28f; else -> 13f }

        if (size != SIZE_MINI && style == STYLE_NONE) {
            // No square: just a light glow on tap, the size of the tile.
            layout.background = RippleDrawable(
                ColorStateList.valueOf(Color.argb(50, 255, 255, 255)),
                null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = ctx.dp(28).toFloat() }
            )
            layout.setPadding(ctx.dp(4), ctx.dp(12), ctx.dp(4), ctx.dp(10))
        } else if (size != SIZE_MINI) {
            // Glass and dark don't use the icon color: not worth computing it.
            layout.background = tileBackground(ctx, style, if (style == STYLE_COLOR) appColorFor(app, icon) else 0)
            layout.elevation = ctx.dp(3).toFloat()
            when (size) {
                SIZE_SMALL -> layout.setPadding(ctx.dp(8), ctx.dp(18), ctx.dp(8), ctx.dp(14))
                SIZE_MEDIUM -> layout.setPadding(ctx.dp(12), ctx.dp(24), ctx.dp(12), ctx.dp(20))
                else -> layout.setPadding(ctx.dp(20), ctx.dp(18), ctx.dp(20), ctx.dp(18))
            }
        } else {
            layout.setPadding(ctx.dp(4), ctx.dp(10), ctx.dp(4), ctx.dp(10))
        }

        layout.addView(image.apply {
            setImageDrawable(icon)
            elevation = ctx.dp(2).toFloat()
        }, LinearLayout.LayoutParams(iconPx, iconPx))

        if (!showLabel) return layout.also { addPressEffect(it) }

        layout.addView(TextView(ctx).apply {
            text = app.label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            val style = if (size == SIZE_MINI) Typeface.NORMAL else Typeface.BOLD
            typeface = font?.let { Typeface.create(it, style) }
                ?: if (size == SIZE_MINI) Typeface.DEFAULT else defaultBold
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setShadowLayer(ctx.dp(3).toFloat(), 0f, ctx.dp(1).toFloat(), Color.argb(120, 0, 0, 0))
            if (horizontal) {
                setPadding(ctx.dp(20), 0, 0, 0)
            } else {
                gravity = Gravity.CENTER
                setPadding(0, ctx.dp(if (size == SIZE_MINI) 6 else 12), 0, 0)
            }
        }, if (horizontal) LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        else LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        addPressEffect(layout)
        return layout
    }

    /** Slight "press in" on tap. */
    private fun addPressEffect(layout: View) {
        layout.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }
}
