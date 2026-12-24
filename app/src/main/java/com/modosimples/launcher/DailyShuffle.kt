package com.modosimples.launcher

import android.content.Context
import java.time.LocalDate
import kotlin.random.Random

/**
 * Surpresa do dia: com a opção ligada, uma vez por dia o app sorteia um fundo pronto,
 * uma fonte (a mesma para as telas do app e para os nomes) e um pacote de ícones
 * (entre os instalados/baixados e os ícones do sistema). Sempre diferente do de ontem
 * quando há mais de uma opção.
 *
 * Chamado ao abrir a tela inicial e as telas do app: o sorteio acontece na primeira
 * abertura de cada dia.
 */
object DailyShuffle {

    private fun today(): Long = LocalDate.now().toEpochDay()

    /** Sorteia de novo se a opção está ligada e ainda não houve sorteio hoje. Devolve true se mudou algo. */
    fun applyIfDue(ctx: Context, prefs: Prefs = Prefs(ctx)): Boolean {
        if (!prefs.dailyShuffle) return false
        val day = today()
        if (prefs.dailyShuffleDay == day) return false
        shuffle(ctx, prefs)
        prefs.dailyShuffleDay = day
        return true
    }

    /** Sorteia agora (ao ligar a opção, por exemplo) e marca o dia de hoje como feito. */
    fun shuffleNow(ctx: Context, prefs: Prefs = Prefs(ctx)) {
        shuffle(ctx, prefs)
        prefs.dailyShuffleDay = today()
    }

    private fun shuffle(ctx: Context, prefs: Prefs) {
        prefs.wallpaper = pick(Look.PRESETS.indices.map { "preset:$it" }, prefs.wallpaper)

        val font = pick(Fonts.ALL.map { it.id }, prefs.labelFont)
        prefs.labelFont = font
        prefs.appFont = font

        val packs: List<String?> = listOf<String?>(null) + IconPacks.available(ctx).map { it.pkg }
        prefs.iconPack = pick(packs, prefs.iconPack)

        if (prefs.lockScreenWallpaper && Look.lockScreenSupported(ctx)) Look.applyToLockScreen(ctx, prefs) {}
    }

    /** Um item ao acaso, evitando repetir [current] quando há outra opção. */
    private fun <T> pick(options: List<T>, current: T): T {
        val others = options.filter { it != current }
        return (others.ifEmpty { options }).random(Random)
    }
}
