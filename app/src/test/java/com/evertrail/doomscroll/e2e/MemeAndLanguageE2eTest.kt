package com.evertrail.doomscroll.e2e

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.core.config.HttpGetResponse
import com.evertrail.doomscroll.core.config.HttpGetTransport
import com.evertrail.doomscroll.core.config.RemoteSyncResult
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.meme.MediaDownloadTransport
import com.evertrail.doomscroll.meme.MemeLanguage
import com.evertrail.doomscroll.meme.MemeLanguageDetector
import com.evertrail.doomscroll.meme.MemeLanguageVoter
import com.evertrail.doomscroll.meme.MilestoneTrigger
import com.evertrail.doomscroll.meme.RoastMeme
import com.evertrail.doomscroll.meme.RoastMemeCatalogFetcher
import com.evertrail.doomscroll.meme.RoastMemeCatalogStore
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import com.evertrail.doomscroll.meme.RoastMemeSelector
import com.evertrail.doomscroll.meme.RoastMilestoneEvaluator
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end test covering BrainPal-style Meme & Language Handling:
 * - On-device Unicode script + Romanized transliteration detection (qj.l)
 * - Caption voting -> auto-lock at >= 5 votes and >= 60% share (sj.m0)
 * - Deterministic Fisher-Yates non-repeating roast meme selection with {count} formatting (sj.x)
 * - Manual language override persistence and auto-detect reset
 * - HTTPS remote roast catalog v2 sync with ETag 304, validation, persistence, and reset (lj.a)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemeAndLanguageE2eTest {

    private lateinit var context: Context
    private lateinit var prefs: AppPreferences
    private lateinit var voter: MemeLanguageVoter
    private lateinit var store: RoastMemeCatalogStore
    private lateinit var selector: RoastMemeSelector

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = AppPreferences(context)
        prefs.roastShownCount = 0L
        prefs.remoteRoastCatalogUrl = ""
        prefs.remoteRoastCatalogEtag = null
        voter = MemeLanguageVoter(prefs)
        voter.clearLockAndVotes()
        store = RoastMemeCatalogStore(context, prefs)
        store.resetToBundled()
        selector = RoastMemeSelector(store, voter, prefs)
    }

    @Test
    fun captionDetectionAutoLockNonRepeatingShuffleAndManualOverride_workEndToEnd() {
        // 1. Verify native Unicode script & transliterated Latin detection
        assertThat(MemeLanguageDetector.detect("போதும் தம்பி break edu")).isEqualTo(MemeLanguage.TAMIL)
        assertThat(MemeLanguageDetector.detect("చాలు ఇంకా విశ్రాంతి")).isEqualTo(MemeLanguage.TELUGU)
        assertThat(MemeLanguageDetector.detect("ಸಾಕು ಇನ್ನ ವಿರಾಮ")).isEqualTo(MemeLanguage.KANNADA)
        assertThat(MemeLanguageDetector.detect("മതി മോനേ വിശ്രമിക്കൂ")).isEqualTo(MemeLanguage.MALAYALAM)
        assertThat(MemeLanguageDetector.detect("बस कर भाई बहुत हुआ")).isEqualTo(MemeLanguage.HINDI)
        assertThat(MemeLanguageDetector.detect("এবার ফোনটা রাখো")).isEqualTo(MemeLanguage.BANGLA)
        assertThat(MemeLanguageDetector.detect("كفى تمريرًا اليوم")).isEqualTo(MemeLanguage.ARABIC)

        assertThat(MemeLanguageDetector.detect("Semma scene nanba vera level!")).isEqualTo(MemeLanguage.TAMIL)
        assertThat(MemeLanguageDetector.detect("Enti babai chala bagundi")).isEqualTo(MemeLanguage.TELUGU)
        assertThat(MemeLanguageDetector.detect("Sakkath maga swalpa nodi")).isEqualTo(MemeLanguage.KANNADA)
        assertThat(MemeLanguageDetector.detect("Adipoli machane pwoli scene")).isEqualTo(MemeLanguage.MALAYALAM)
        assertThat(MemeLanguageDetector.detect("Bhai yaar kya baat hai")).isEqualTo(MemeLanguage.HINDI)
        assertThat(MemeLanguageDetector.detect("Random english caption without hints")).isNull()

        // 2. Auto-voting across captions locks Tamil once it hits >= 5 votes and >= 60% share
        voter.recordCaption("Bhai yaar kya scene hai") // 1 Hindi
        voter.recordCaption("Semma comedy nanba")      // 1 Tamil
        voter.recordCaption("Romba gethu thalaiva")    // 2 Tamil
        voter.recordCaption("Kalakkal paaru da")       // 3 Tamil
        voter.recordCaption("Vera level mokka")        // 4 Tamil
        assertThat(voter.state.value.isLocked).isFalse()

        voter.recordCaption("Enna macha sollu vaanga") // 5 Tamil / 6 total = 83% -> auto-locks Tamil!
        assertThat(voter.state.value.isLocked).isTrue()
        assertThat(voter.state.value.isManualOverride).isFalse()
        assertThat(voter.activeLanguage()).isEqualTo(MemeLanguage.TAMIL)

        // Subsequent captions in another language do not override the auto-lock
        repeat(10) { voter.recordCaption("Adipoli machane pwoli") }
        assertThat(voter.activeLanguage()).isEqualTo(MemeLanguage.TAMIL)

        // 3. Fisher-Yates selector serves Tamil memes without repeating in cycle 0
        val tamilPoolSize = store.current.poolFor(MemeLanguage.TAMIL).second.size
        assertThat(tamilPoolSize).isAtLeast(3)

        val cycle0Ids = mutableListOf<String>()
        for (i in 0 until tamilPoolSize) {
            val pick = selector.consumeNext(todayCount = 42)
            assertThat(pick.language).isEqualTo(MemeLanguage.TAMIL)
            assertThat(pick.cycleIndex).isEqualTo(0L)
            assertThat(pick.formattedCaption).isNotEmpty()
            assertThat(pick.formattedCaption).doesNotContain("{count}")
            cycle0Ids.add(pick.meme.id)
        }
        assertThat(cycle0Ids).containsNoDuplicates()

        // Next pick starts cycle 1
        val nextCyclePick = selector.consumeNext(todayCount = 43)
        assertThat(nextCyclePick.cycleIndex).isEqualTo(1L)
        assertThat(nextCyclePick.indexInCycle).isEqualTo(0)

        // 4. Manual override persists across voter re-creation and resets cleanly
        voter.selectLanguageManually(MemeLanguage.HINDI)
        val reloadedVoter = MemeLanguageVoter(prefs)
        assertThat(reloadedVoter.state.value.activeLanguage).isEqualTo(MemeLanguage.HINDI)
        assertThat(reloadedVoter.state.value.isManualOverride).isTrue()
        assertThat(reloadedVoter.state.value.isLocked).isTrue()

        val hindiPick = selector.peekNext(todayCount = 25)
        assertThat(hindiPick.language).isEqualTo(MemeLanguage.HINDI)
        assertThat(hindiPick.formattedCaption).isNotEmpty()

        reloadedVoter.clearLockAndVotes()
        assertThat(reloadedVoter.state.value.isLocked).isFalse()
        assertThat(reloadedVoter.state.value.isManualOverride).isFalse()
        assertThat(reloadedVoter.state.value.votes).isEmpty()
    }

    @Test
    fun remoteRoastCatalogSync_appliesV3Handles304RejectsInsecureAndResets() = runTest {
        // 1. Bundled v2 roast_gifs.json loads offline with all 13 language pools (530 memes)
        assertThat(store.current.version).isEqualTo(2)
        assertThat(store.current.totalMemeCount).isAtLeast(500)
        assertThat(store.current.pools.keys).containsAtLeastElementsIn(MemeLanguage.entries)

        val v3CatalogJson = """
            {
              "version": 3,
              "pools": {
                "english": [
                  {
                    "id": "en_v3_1",
                    "caption": "Remote v3 roast: {count} reels is wild!",
                    "url": "https://cdn.example.com/roasts/en_v3_1.webp",
                    "source": "cdn",
                    "w": 320,
                    "h": 240
                  }
                ],
                "hindi": [
                  {
                    "id": "hi_v3_1",
                    "caption": "Remote v3 Hindi: {count} reels bas kar bhai!",
                    "url": "https://cdn.example.com/roasts/hi_v3_1.webp"
                  }
                ]
              }
            }
        """.trimIndent()

        var capturedEtag: String? = null
        var nextResponse = HttpGetResponse(code = 200, body = v3CatalogJson, etag = "\"roast-v3\"")
        val fakeTransport = object : HttpGetTransport {
            override fun get(url: String, ifNoneMatch: String?, maxBytes: Int): HttpGetResponse {
                capturedEtag = ifNoneMatch
                return nextResponse
            }
        }
        val fetcher = RoastMemeCatalogFetcher(prefs, store, fakeTransport)

        // Blank URL skips safely
        assertThat(fetcher.sync()).isEqualTo(RemoteSyncResult.SkippedNoUrl)

        // Non-HTTPS URL rejected
        prefs.remoteRoastCatalogUrl = "http://insecure.example.com/roasts.json"
        assertThat(fetcher.sync()).isInstanceOf(RemoteSyncResult.Rejected::class.java)

        // Valid HTTPS URL updates to v3 and persists across store reload
        prefs.remoteRoastCatalogUrl = "https://cdn.example.com/doomscroll/roast_gifs.json"
        val updated = fetcher.sync()
        assertThat(updated).isEqualTo(RemoteSyncResult.Updated(version = 3))
        assertThat(store.current.version).isEqualTo(3)
        assertThat(prefs.remoteRoastCatalogEtag).isEqualTo("\"roast-v3\"")

        val reloadedStore = RoastMemeCatalogStore(context, prefs)
        assertThat(reloadedStore.current.version).isEqualTo(3)

        voter.selectLanguageManually(MemeLanguage.HINDI)
        val v3Pick = selector.peekNext(todayCount = 99)
        assertThat(v3Pick.meme.id).isEqualTo("hi_v3_1")
        assertThat(v3Pick.meme.url).isEqualTo("https://cdn.example.com/roasts/hi_v3_1.webp")
        assertThat(v3Pick.formattedCaption).isEqualTo("Remote v3 Hindi: 99 reels bas kar bhai!")

        // Missing pool in v3 falls back gracefully to English pool
        voter.selectLanguageManually(MemeLanguage.TURKISH)
        val fallbackPick = selector.peekNext(todayCount = 15)
        assertThat(fallbackPick.language).isEqualTo(MemeLanguage.ENGLISH)
        assertThat(fallbackPick.meme.id).isEqualTo("en_v3_1")

        // ETag 304 Not Modified preserves v3
        nextResponse = HttpGetResponse(code = 304, body = null, etag = "\"roast-v3\"")
        assertThat(fetcher.sync()).isEqualTo(RemoteSyncResult.NotModified)
        assertThat(capturedEtag).isEqualTo("\"roast-v3\"")
        assertThat(store.current.version).isEqualTo(3)

        // Malformed JSON or catalog with only insecure HTTP media URLs is rejected
        nextResponse = HttpGetResponse(
            code = 200,
            body = """{"version": 4, "pools": {"english": [{"id": "bad", "caption": "hi", "url": "http://bad.example/a.gif"}]}}""",
            etag = "\"bad\""
        )
        assertThat(fetcher.sync()).isInstanceOf(RemoteSyncResult.Rejected::class.java)
        assertThat(store.current.version).isEqualTo(3)

        // Reset restores bundled v2 cleanly
        val bundled = store.resetToBundled()
        assertThat(bundled.version).isEqualTo(2)
        assertThat(prefs.remoteRoastCatalogEtag).isNull()
    }

    @Test
    fun milestoneAutoPopAndAnimatedMediaCache_workEndToEnd() = runTest {
        // 1. Bundled roast_gifs.json provides real HTTPS animated WebP URLs for all 13 languages
        MemeLanguage.entries.forEach { lang ->
            val (_, pool) = store.current.poolFor(lang)
            assertThat(pool.first().url).startsWith("https://")
            assertThat(pool.first().url).endsWith(".webp")
        }

        // 2. Progressive persisted milestone cadence (10, 20, 30, 50, 70, 90...) + 9 PM Night Receipt
        val evaluator = RoastMilestoneEvaluator(prefs)
        evaluator.reset()
        val day1 = "2026-12-06"
        val day2 = "2026-12-07"

        assertThat(evaluator.peekPendingTrigger(0, day1, hourOfDay = 14)).isEqualTo(MilestoneTrigger.None)
        assertThat(evaluator.peekPendingTrigger(9, day1, hourOfDay = 14)).isEqualTo(MilestoneTrigger.None)
        assertThat(evaluator.peekPendingTrigger(10, day1, hourOfDay = 14))
            .isEqualTo(MilestoneTrigger.ShowRoastGif(10))
        evaluator.markCelebrated(10, isNightReceipt = false, dateKey = day1)

        // Simulating floating service stop/restart mid-day: persisted state prevents duplicate 10-reel pop-up!
        val restartedEvaluator = RoastMilestoneEvaluator(prefs)
        assertThat(restartedEvaluator.peekPendingTrigger(10, day1, hourOfDay = 14)).isEqualTo(MilestoneTrigger.None)
        assertThat(restartedEvaluator.peekPendingTrigger(19, day1, hourOfDay = 14)).isEqualTo(MilestoneTrigger.None)

        // 20 and 30 fire; 40 does NOT (progressive shifts to every 20 after 30 -> 50, 70, 90)
        assertThat(restartedEvaluator.peekPendingTrigger(20, day1, hourOfDay = 15))
            .isEqualTo(MilestoneTrigger.ShowRoastGif(20))
        restartedEvaluator.markCelebrated(20, isNightReceipt = false, dateKey = day1)

        assertThat(restartedEvaluator.peekPendingTrigger(30, day1, hourOfDay = 16))
            .isEqualTo(MilestoneTrigger.ShowRoastGif(30))
        restartedEvaluator.markCelebrated(30, isNightReceipt = false, dateKey = day1)

        assertThat(restartedEvaluator.peekPendingTrigger(40, day1, hourOfDay = 17))
            .isEqualTo(MilestoneTrigger.None)
        assertThat(restartedEvaluator.peekPendingTrigger(49, day1, hourOfDay = 17))
            .isEqualTo(MilestoneTrigger.None)

        // After 9 PM (hour 21), milestone 50 hijacks ONCE per day into ShowNightReceipt
        assertThat(restartedEvaluator.peekPendingTrigger(50, day1, hourOfDay = 21))
            .isEqualTo(MilestoneTrigger.ShowNightReceipt(50))
        restartedEvaluator.markCelebrated(50, isNightReceipt = true, dateKey = day1)

        // Same night at milestone 70 -> receipt already shown today, so serves normal ShowRoastGif
        assertThat(restartedEvaluator.peekPendingTrigger(60, day1, hourOfDay = 22))
            .isEqualTo(MilestoneTrigger.None)
        assertThat(restartedEvaluator.peekPendingTrigger(70, day1, hourOfDay = 22))
            .isEqualTo(MilestoneTrigger.ShowRoastGif(70))
        restartedEvaluator.markCelebrated(70, isNightReceipt = false, dateKey = day1)

        // Next calendar day resets both milestone and Night Receipt cleanly
        assertThat(restartedEvaluator.peekPendingTrigger(10, day2, hourOfDay = 21))
            .isEqualTo(MilestoneTrigger.ShowNightReceipt(10))

        // Peek -> Commit parity (mirrors sj.x.b -> 4000ms preload -> sj.x.a)
        val countBeforePeek = prefs.roastShownCount
        val peeked1 = selector.peekNext(todayCount = 10)
        val peeked2 = selector.peekNext(todayCount = 10)
        assertThat(peeked1.meme.id).isEqualTo(peeked2.meme.id)
        assertThat(prefs.roastShownCount).isEqualTo(countBeforePeek)
        selector.commitPeeked()
        assertThat(prefs.roastShownCount).isEqualTo(countBeforePeek + 1L)
        val nextAfterCommit = selector.peekNext(todayCount = 20)
        assertThat(nextAfterCommit.meme.id).isNotEqualTo(peeked1.meme.id)

        // 3. Remote HTTPS GIF/WebP downloads once and hits disk cache on repeat calls
        var downloadCalls = 0
        val fakeBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x24, 0x00, 0x00, 0x00)
        val cache = RoastMemeMediaCache(
            context = context,
            transport = object : MediaDownloadTransport {
                override fun download(url: String, maxBytes: Int): ByteArray {
                    downloadCalls++
                    return fakeBytes
                }
            }
        )
        cache.clearCache()

        val remoteMeme = RoastMeme(
            id = "remote_gif_1",
            caption = "{count} reels!",
            url = "https://cdn.example.com/roasts/shock.webp"
        )
        val firstFile = cache.resolveCachedFile(remoteMeme)
        assertThat(firstFile).isNotNull()
        assertThat(firstFile!!.readBytes()).isEqualTo(fakeBytes)
        assertThat(downloadCalls).isEqualTo(1)

        // Second lookup serves directly from disk cache without hitting network
        val secondFile = cache.resolveCachedFile(remoteMeme)
        assertThat(secondFile).isEqualTo(firstFile)
        assertThat(downloadCalls).isEqualTo(1)

        // Non-HTTPS URL is never downloaded
        val insecureMeme = RoastMeme(id = "bad", caption = "no", url = "http://bad.example/a.gif")
        assertThat(cache.resolveCachedFile(insecureMeme)).isNull()
        assertThat(downloadCalls).isEqualTo(1)
    }
}
