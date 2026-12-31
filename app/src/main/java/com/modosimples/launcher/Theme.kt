package com.modosimples.launcher

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsetsController
import android.widget.CompoundButton
import android.widget.Switch

/**
 * Colors of the app's screens (settings, PIN, app picker...).
 * The simple screen keeps showing the chosen background; the theme applies to the rest.
 *
 * [light] = light theme: dark icons in the system bars and controls for a light background.
 */
class Palette(
    val bg: Int,
    val surface: Int,
    val text: Int,
    val muted: Int,
    val accent: Int,
    val light: Boolean,
) {
    /** Text on [accent] (highlighted buttons). */
    val onAccent: Int = if (luminance(accent) > 0.6) Color.rgb(20, 20, 22) else Color.WHITE
    val danger: Int = if (light) Color.rgb(196, 43, 28) else Color.rgb(255, 90, 80)
    /** Background of a dangerous action (e.g. "Uninstall"). */
    val dangerSurface: Int = if (light) Color.rgb(250, 218, 214) else Color.rgb(90, 28, 26)
    /** Thin borders and dividers. */
    val line: Int = withAlpha(text, if (light) 40 else 60)
    /** Touch glow. */
    val ripple: Int = if (light) Color.argb(40, 0, 0, 0) else Color.argb(60, 255, 255, 255)
    /** Soft highlight (e.g. the item that was just moved). */
    val accentSoft: Int = blend(surface, accent, if (light) 0.22f else 0.35f)

    override fun equals(other: Any?) = other is Palette && other.bg == bg && other.surface == surface &&
        other.text == text && other.muted == muted && other.accent == accent && other.light == light

    override fun hashCode() = intArrayOf(bg, surface, text, muted, accent, if (light) 1 else 0).contentHashCode()

    companion object {
        /** The app's original look: black. */
        val DARK = Palette(
            bg = Color.BLACK, surface = Color.rgb(28, 28, 30), text = Color.WHITE,
            muted = Color.rgb(160, 160, 166), accent = Color.rgb(76, 141, 255), light = false,
        )
        val LIGHT = Palette(
            bg = Color.rgb(242, 242, 247), surface = Color.WHITE, text = Color.rgb(18, 18, 20),
            muted = Color.rgb(100, 100, 108), accent = Color.rgb(0, 102, 230), light = true,
        )

        /** Shortcut to write the background palettes with 0xAARRGGBB colors. */
        fun of(bg: Long, surface: Long, text: Long, muted: Long, accent: Long, light: Boolean) =
            Palette(bg.toInt(), surface.toInt(), text.toInt(), muted.toInt(), accent.toInt(), light)

        /** Palette generated from a color (used for the user's photo). */
        fun fromSeed(seed: Int, light: Boolean): Palette {
            val hsv = FloatArray(3).also { Color.colorToHSV(seed, it) }
            val h = hsv[0]
            val s = hsv[1]
            fun hsv(sat: Float, v: Float) = Color.HSVToColor(floatArrayOf(h, sat.coerceIn(0f, 1f), v))
            return if (light) Palette(
                bg = hsv(minOf(s, 0.10f), 0.97f), surface = hsv(minOf(s, 0.05f), 1f),
                text = hsv(minOf(s, 0.30f), 0.12f), muted = hsv(minOf(s, 0.18f), 0.42f),
                accent = hsv(maxOf(s, 0.55f).coerceAtMost(0.80f), 0.58f), light = true,
            ) else Palette(
                bg = hsv(minOf(s, 0.45f), 0.09f), surface = hsv(minOf(s, 0.35f), 0.17f),
                text = Color.WHITE, muted = hsv(minOf(s, 0.12f), 0.72f),
                accent = hsv(maxOf(s, 0.50f).coerceAtMost(0.70f), 0.92f), light = false,
            )
        }

        fun luminance(c: Int): Double =
            (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0

        fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

        fun blend(a: Int, b: Int, t: Float) = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
        )

        /** Dominant color and whether the image is light, to build the photo palette. */
        fun fromBitmap(src: Bitmap): Palette {
            val size = 48
            val bmp = Bitmap.createScaledBitmap(src, size, size, true)
            val px = IntArray(size * size).also { bmp.getPixels(it, 0, size, 0, 0, size, size) }
            val weight = FloatArray(12)
            val sums = Array(12) { FloatArray(3) }
            val hsv = FloatArray(3)
            var lum = 0.0
            for (c in px) {
                lum += luminance(c)
                Color.colorToHSV(c, hsv)
                if (hsv[1] < 0.15f || hsv[2] < 0.15f) continue
                val b = (hsv[0] / 30f).toInt().coerceIn(0, 11)
                val w = hsv[1] * hsv[2]
                weight[b] += w
                sums[b][0] += Color.red(c) * w; sums[b][1] += Color.green(c) * w; sums[b][2] += Color.blue(c) * w
            }
            val light = lum / px.size > 0.62
            val best = weight.indices.maxByOrNull { weight[it] }!!
            if (weight[best] < 2f) return if (light) LIGHT else DARK // colorless photo: black and white
            val w = weight[best]
            val seed = Color.rgb((sums[best][0] / w).toInt(), (sums[best][1] / w).toInt(), (sums[best][2] / w).toInt())
            return fromSeed(seed, light)
        }
    }
}

/** Which theme the app uses and how to apply it to the windows. */
object Theme {
    const val MODE_DARK = 0
    const val MODE_LIGHT = 1
    const val MODE_SYSTEM = 2
    const val MODE_WALLPAPER = 3

    /** Palette in use now (read by [Ui]). */
    var current: Palette = Palette.DARK
        private set

    /** Recomputes [current] from [look] (the one in use, by default) and returns the palette. */
    fun refresh(ctx: Context, look: ScreenLook = Prefs(ctx).activeLook): Palette {
        current = when (look.themeMode) {
            MODE_LIGHT -> Palette.LIGHT
            MODE_SYSTEM -> if (systemIsDark(ctx)) Palette.DARK else Palette.LIGHT
            MODE_WALLPAPER -> Look.wallpaperPalette(ctx, look.wallpaper)
            else -> Palette.DARK
        }
        return current
    }

    private fun systemIsDark(ctx: Context) =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Window background and color of the system bar icons. */
    fun applyWindow(activity: Activity, p: Palette = current) {
        val w = activity.window
        w.setBackgroundDrawable(ColorDrawable(p.bg))
        @Suppress("DEPRECATION")
        run {
            w.statusBarColor = p.bg
            w.navigationBarColor = p.bg
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            // decorView first: creates the window decor (in onCreate it doesn't exist yet).
            w.decorView.windowInsetsController?.setSystemBarsAppearance(if (p.light) bars else 0, bars)
        } else {
            @Suppress("DEPRECATION")
            val flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility =
                if (p.light) w.decorView.systemUiVisibility or flags else w.decorView.systemUiVisibility and flags.inv()
        }
    }

    /** Checkboxes and switches with the theme colors. */
    fun tint(button: CompoundButton, p: Palette = current) {
        button.buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(p.accent, p.muted)
        )
    }

    /**
     * Switch with the theme colors. In the light theme the Switch track is very translucent,
     * so a white thumb on it looked off: there the on thumb uses the accent,
     * and the off one is gray so it doesn't vanish on the white background.
     */
    fun tintSwitch(sw: Switch, p: Palette = current) {
        val checked = intArrayOf(android.R.attr.state_checked)
        sw.thumbTintList = ColorStateList(
            arrayOf(checked, intArrayOf()),
            intArrayOf(
                if (p.light) p.accent else Color.WHITE,
                if (p.light) Palette.blend(p.surface, p.text, 0.3f) else Color.WHITE,
            )
        )
        sw.trackTintList = ColorStateList(
            arrayOf(checked, intArrayOf()),
            intArrayOf(p.accent, Palette.withAlpha(p.muted, 110))
        )
    }
}

/**
 * Base of the screens with the app theme. Applies the theme before building the screen and,
 * when coming back to it, rebuilds the screen if the theme changed while it was in the background.
 */
abstract class ThemedActivity : Activity() {
    protected var palette: Palette = Palette.DARK
        private set
    /** Font the screen was built with; if it changes, the screen is rebuilt. */
    private var font: String = Fonts.DEFAULT

    /** Look whose theme this screen uses. Called before onCreate builds anything. */
    protected open fun themeLook(): ScreenLook = Prefs(this).activeLook

    override fun onCreate(savedInstanceState: Bundle?) {
        DailyShuffle.applyIfDue(this)
        palette = Theme.refresh(this, themeLook())
        setTheme(baseTheme())
        font = Prefs(this).appFont
        Fonts.applyTo(theme, font)
        super.onCreate(savedInstanceState)
        Theme.applyWindow(this, palette)
    }

    /** Android base theme (text fields, checkboxes, dialogs), light or dark. */
    private fun baseTheme() = if (palette.light) R.style.AppTheme_Light else R.style.AppTheme

    override fun onResume() {
        super.onResume()
        DailyShuffle.applyIfDue(this)
        if (Theme.refresh(this, themeLook()) != palette || Prefs(this).appFont != font) recreate()
    }

    /**
     * Applies the current theme without recreating the screen (for whoever rebuilds their own views, without flicker).
     * Returns true if the theme changed.
     */
    protected fun reapplyTheme(): Boolean {
        val p = Theme.refresh(this, themeLook())
        if (p == palette) return false
        palette = p
        Theme.applyWindow(this, p)
        return true
    }

    /**
     * Puts the current app font in the theme without recreating the screen, which would flicker. The
     * views created from now on have it; whoever calls this updates the ones already on the screen.
     */
    protected fun reapplyFont() {
        font = Prefs(this).appFont
        // From scratch: the default font has no style that would undo the one of the previous font.
        val fresh = resources.newTheme()
        fresh.applyStyle(baseTheme(), true)
        Fonts.applyTo(fresh, font)
        theme.setTo(fresh)
    }

    /** The "Back to simple mode" and focus mode notifications need this permission on Android 13+. */
    protected fun askNotificationPermission() {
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
}
