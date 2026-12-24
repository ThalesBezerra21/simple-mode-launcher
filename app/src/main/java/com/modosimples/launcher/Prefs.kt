package com.modosimples.launcher

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.applicationContext.getSharedPreferences("modo_simples", Context.MODE_PRIVATE)

    /** Pacotes exibidos no modo simples, na ordem em que aparecem. */
    var allowedApps: List<String>
        get() = sp.getString(KEY_APPS, "")!!.split(',').filter { it.isNotBlank() }
        set(v) = sp.edit().putString(KEY_APPS, v.joinToString(",")).apply()

    /**
     * true = modo normal liberado; false = modo simples.
     * Gravado com commit() de propósito: a troca de modo não pode se perder se o processo morrer logo depois.
     */
    @set:android.annotation.SuppressLint("ApplySharedPref")
    var unlocked: Boolean
        get() = sp.getBoolean(KEY_UNLOCKED, false)
        set(v) {
            val old = unlocked
            if (old == v) return
            val now = System.currentTimeMillis()
            Stats.logModeChange(app, normal = v, at = now)
            sp.edit().putBoolean(KEY_UNLOCKED, v).putLong(KEY_MODE_SINCE, now).commit()
        }

    /** Desde quando o modo atual está ativo. */
    val modeSince: Long
        get() {
            if (!sp.contains(KEY_MODE_SINCE)) sp.edit().putLong(KEY_MODE_SINCE, System.currentTimeMillis()).apply()
            return sp.getLong(KEY_MODE_SINCE, 0)
        }

    /** Componente (pacote/classe) do launcher usado no modo normal, ou null para a lista própria. */
    var normalLauncher: String?
        get() = sp.getString(KEY_NORMAL_LAUNCHER, null)
        set(v) = sp.edit().putString(KEY_NORMAL_LAUNCHER, v).apply()

    var autoLockOnScreenOff: Boolean
        get() = sp.getBoolean(KEY_AUTOLOCK, true)
        set(v) = sp.edit().putBoolean(KEY_AUTOLOCK, v).apply()

    /** "Agora não" no pedido de acesso ao uso: não pergunta de novo antes desta hora. */
    var usagePromptSnoozedUntil: Long
        get() = sp.getLong(KEY_USAGE_PROMPT_SNOOZE, 0)
        set(v) = sp.edit().putLong(KEY_USAGE_PROMPT_SNOOZE, v).apply()

    // ---------- Aparência ----------

    /** "preset:N" (fundo pronto) ou "image" (foto escolhida). */
    var wallpaper: String
        get() = sp.getString(KEY_WALLPAPER, "preset:1")!!
        set(v) = sp.edit().putString(KEY_WALLPAPER, v).apply()

    /** Tema das telas do app: [Theme.MODE_DARK], _LIGHT, _SYSTEM ou _WALLPAPER (cores do fundo, o padrão). */
    var themeMode: Int
        get() = sp.getInt(KEY_THEME, Theme.MODE_WALLPAPER)
        set(v) = sp.edit().putInt(KEY_THEME, v).apply()

    /** Usar o fundo escolhido também na tela de bloqueio do aparelho. */
    var lockScreenWallpaper: Boolean
        get() = sp.getBoolean(KEY_LOCK_WALLPAPER, false)
        set(v) = sp.edit().putBoolean(KEY_LOCK_WALLPAPER, v).apply()

    /** 0 = pequeno (3 por linha), 1 = médio (2 por linha), 2 = grande (lista). */
    var iconSize: Int
        get() = sp.getInt(KEY_ICON_SIZE, 1)
        set(v) = sp.edit().putInt(KEY_ICON_SIZE, v).apply()

    /** 0 = cores do app, 1 = vidro, 2 = escuro, 3 = sem fundo (só o ícone). */
    var tileStyle: Int
        get() = sp.getInt(KEY_TILE_STYLE, 0)
        set(v) = sp.edit().putInt(KEY_TILE_STYLE, v).apply()

    /** Mostrar o nome embaixo (ou ao lado) de cada app na tela simples. */
    var showLabels: Boolean
        get() = sp.getBoolean(KEY_SHOW_LABELS, true)
        set(v) = sp.edit().putBoolean(KEY_SHOW_LABELS, v).apply()

    /** Pacote de ícones escolhido (nome do pacote), ou null para os ícones do sistema. */
    var iconPack: String?
        get() = sp.getString(KEY_ICON_PACK, null)
        set(v) = sp.edit().putString(KEY_ICON_PACK, v).apply()

    /** Fonte das telas do app (id de [Fonts.ALL]). */
    var appFont: String
        get() = sp.getString(KEY_APP_FONT, Fonts.DEFAULT)!!
        set(v) = sp.edit().putString(KEY_APP_FONT, v).apply()

    /** Fonte dos nomes dos apps e do relógio na tela simples (id de [Fonts.ALL]). */
    var labelFont: String
        get() = sp.getString(KEY_LABEL_FONT, Fonts.DEFAULT)!!
        set(v) = sp.edit().putString(KEY_LABEL_FONT, v).apply()

    /** Surpresa do dia: fundo, fontes e pacote de ícones sorteados uma vez por dia (ver [DailyShuffle]). */
    var dailyShuffle: Boolean
        get() = sp.getBoolean(KEY_DAILY_SHUFFLE, false)
        set(v) = sp.edit().putBoolean(KEY_DAILY_SHUFFLE, v).apply()

    /** Dia (época, no fuso local) do último sorteio da surpresa do dia. */
    var dailyShuffleDay: Long
        get() = sp.getLong(KEY_DAILY_SHUFFLE_DAY, -1)
        set(v) = sp.edit().putLong(KEY_DAILY_SHUFFLE_DAY, v).apply()

    /** Cópia de todas as preferências: comparar duas cópias diz se alguma coisa mudou. */
    fun snapshot(): Map<String, *> = sp.all

    // ---------- PIN ----------

    fun hasPin() = sp.contains(KEY_PIN_HASH)

    /** commit() de propósito: um PIN novo não pode se perder se o processo morrer logo depois. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, hash(pin, salt))
            .commit()
    }

    fun checkPin(pin: String): Boolean {
        val salt = Base64.decode(sp.getString(KEY_PIN_SALT, null) ?: return false, Base64.NO_WRAP)
        val expected = sp.getString(KEY_PIN_HASH, null) ?: return false
        return MessageDigest.isEqual(hash(pin, salt).toByteArray(), expected.toByteArray())
    }

    private fun hash(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(key, Base64.NO_WRAP)
    }

    // ---------- Proteção contra tentativas repetidas ----------

    /** Milissegundos restantes de bloqueio após muitas tentativas erradas (0 = liberado). */
    fun lockoutRemainingMs(): Long =
        (sp.getLong(KEY_LOCKOUT_UNTIL, 0) - System.currentTimeMillis()).coerceAtLeast(0)

    fun registerFailure() {
        val n = sp.getInt(KEY_FAILS, 0) + 1
        val edit = sp.edit().putInt(KEY_FAILS, n)
        if (n >= MAX_FREE_ATTEMPTS) {
            val wait = (30_000L shl (n - MAX_FREE_ATTEMPTS).coerceAtMost(5)).coerceAtMost(15 * 60_000L)
            edit.putLong(KEY_LOCKOUT_UNTIL, System.currentTimeMillis() + wait)
        }
        edit.apply()
    }

    fun resetFailures() = sp.edit().putInt(KEY_FAILS, 0).putLong(KEY_LOCKOUT_UNTIL, 0).apply()

    companion object {
        private const val KEY_APPS = "allowed_apps"
        private const val KEY_UNLOCKED = "unlocked"
        private const val KEY_MODE_SINCE = "mode_since"
        private const val KEY_NORMAL_LAUNCHER = "normal_launcher"
        private const val KEY_WALLPAPER = "wallpaper"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LOCK_WALLPAPER = "lock_screen_wallpaper"
        private const val KEY_ICON_SIZE = "icon_size"
        private const val KEY_TILE_STYLE = "tile_style"
        private const val KEY_SHOW_LABELS = "show_labels"
        private const val KEY_ICON_PACK = "icon_pack"
        private const val KEY_APP_FONT = "app_font"
        private const val KEY_LABEL_FONT = "label_font"
        private const val KEY_DAILY_SHUFFLE = "daily_shuffle"
        private const val KEY_DAILY_SHUFFLE_DAY = "daily_shuffle_day"
        private const val KEY_AUTOLOCK = "autolock_screen_off"
        private const val KEY_USAGE_PROMPT_SNOOZE = "usage_prompt_snooze"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_FAILS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        private const val MAX_FREE_ATTEMPTS = 5
    }
}
