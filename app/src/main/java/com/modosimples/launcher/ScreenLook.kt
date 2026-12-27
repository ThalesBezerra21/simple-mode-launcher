package com.modosimples.launcher

/**
 * How the simple screen looks, and the theme of the app's other screens. [Prefs] has the default one; a focus list may change any part of it
 * ([FocusLook]). The home screen, the preview and the Appearance screen only know this interface.
 */
interface ScreenLook {
    /** "preset:N" (built-in background) or a photo (see [Look.isPhoto]). */
    var wallpaper: String
    /** Theme of the app's screens: [Theme.MODE_DARK], _LIGHT, _SYSTEM or _WALLPAPER (colors of [wallpaper]). */
    var themeMode: Int
    /** 0 = small (3 per row), 1 = medium (2 per row), 2 = large (list). */
    var iconSize: Int
    /** 0 = app colors, 1 = glass, 2 = dark, 3 = no background (icon only). */
    var tileStyle: Int
    /** Show the name below (or next to) each app. */
    var showLabels: Boolean
    /** Font of the app names and the clock (id from [Fonts.ALL]). */
    var labelFont: String
    /** Icon pack (package name), or null for the system icons. */
    var iconPack: String?
}

/** The parts of [ScreenLook]; [key] is the name in the saved focus list. */
enum class LookPart(val key: String) {
    WALLPAPER("wallpaper"),
    THEME("theme"),
    ICON_SIZE("iconSize"),
    TILE_STYLE("tileStyle"),
    SHOW_LABELS("showLabels"),
    LABEL_FONT("labelFont"),
    ICON_PACK("iconPack"),
}

/**
 * Look of a focus list: only the parts it changes are kept, the others follow [base] (the default
 * look). The exception is the theme: unless changed, it takes the colors of the list's background.
 */
class FocusLook(private val base: ScreenLook, changes: Map<LookPart, String>) : ScreenLook {

    private val own = LinkedHashMap(changes)
    val changes: Map<LookPart, String> get() = own.toMap()

    fun reset(part: LookPart) { own.remove(part) }

    override var wallpaper: String
        get() = own[LookPart.WALLPAPER] ?: base.wallpaper
        set(v) { own[LookPart.WALLPAPER] = v }
    override var themeMode: Int
        get() = own[LookPart.THEME]?.toIntOrNull() ?: Theme.MODE_WALLPAPER
        set(v) { if (v == Theme.MODE_WALLPAPER) reset(LookPart.THEME) else own[LookPart.THEME] = v.toString() }
    override var iconSize: Int
        get() = own[LookPart.ICON_SIZE]?.toIntOrNull() ?: base.iconSize
        set(v) { own[LookPart.ICON_SIZE] = v.toString() }
    override var tileStyle: Int
        get() = own[LookPart.TILE_STYLE]?.toIntOrNull() ?: base.tileStyle
        set(v) { own[LookPart.TILE_STYLE] = v.toString() }
    override var showLabels: Boolean
        get() = own[LookPart.SHOW_LABELS]?.toBoolean() ?: base.showLabels
        set(v) { own[LookPart.SHOW_LABELS] = v.toString() }
    override var labelFont: String
        get() = own[LookPart.LABEL_FONT] ?: base.labelFont
        set(v) { own[LookPart.LABEL_FONT] = v }
    /** Empty = the system icons, even if the default look has a pack. */
    override var iconPack: String?
        get() = own[LookPart.ICON_PACK].let { if (it == null) base.iconPack else it.ifEmpty { null } }
        set(v) { own[LookPart.ICON_PACK] = v.orEmpty() }
}
