package com.evertrail.doomscroll.meme

import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import java.util.Random
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deterministic Fisher-Yates shuffle selector mirroring sj.x / qj.o in the decompiled APK.
 * Exhausts every meme in the active language pool before any meme repeats.
 */
@Singleton
class RoastMemeSelector @Inject constructor(
    private val catalogStore: RoastMemeCatalogStore,
    private val languageVoter: MemeLanguageVoter,
    private val appPreferences: AppPreferences
) {
    private val lock = Any()

    fun peekNext(
        todayCount: Int,
        languageOverride: MemeLanguage? = null
    ): RoastMemePick {
        synchronized(lock) {
            return pickForShownCount(
                shownCount = appPreferences.roastShownCount.coerceAtLeast(0L),
                todayCount = todayCount,
                languageOverride = languageOverride
            )
        }
    }

    fun consumeNext(
        todayCount: Int,
        languageOverride: MemeLanguage? = null
    ): RoastMemePick {
        synchronized(lock) {
            val currentCount = appPreferences.roastShownCount.coerceAtLeast(0L)
            val pick = pickForShownCount(
                shownCount = currentCount,
                todayCount = todayCount,
                languageOverride = languageOverride
            )
            appPreferences.roastShownCount = currentCount + 1L
            return pick
        }
    }

    /**
     * Commits a previously peeked meme after its animated WebP successfully decoded
     * within the preload timeout (mirrors `sj.x.b()` -> preload -> `sj.x.a()`).
     */
    fun commitPeeked() {
        synchronized(lock) {
            appPreferences.roastShownCount = appPreferences.roastShownCount.coerceAtLeast(0L) + 1L
        }
    }

    private fun pickForShownCount(
        shownCount: Long,
        todayCount: Int,
        languageOverride: MemeLanguage?
    ): RoastMemePick {
        val targetLang = languageOverride ?: languageVoter.activeLanguage()
        val (resolvedLang, pool) = catalogStore.current.poolFor(targetLang)
        val size = pool.size.coerceAtLeast(1)
        val cycleIndex = shownCount / size
        val indexInCycle = (shownCount % size).toInt()

        val shuffled = fisherYatesShuffle(pool, resolvedLang.code, cycleIndex)
        val chosen = shuffled[indexInCycle]

        return RoastMemePick(
            language = resolvedLang,
            meme = chosen,
            formattedCaption = chosen.formatCaption(todayCount),
            cycleIndex = cycleIndex,
            indexInCycle = indexInCycle
        )
    }

    private fun fisherYatesShuffle(
        pool: List<RoastMeme>,
        languageCode: String,
        cycleIndex: Long
    ): List<RoastMeme> {
        val list = pool.toMutableList()
        val seed = (BASE_SHUFFLE_SEED xor languageCode.hashCode().toLong()) * 31L + cycleIndex
        val rng = Random(seed)
        for (i in list.lastIndex downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
        return list
    }

    companion object {
        private const val BASE_SHUFFLE_SEED = 0x444F4F4D5343524CL // "DOOMSCRL"
    }
}
