package com.evertrail.doomscroll.e2e

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.blocking.BlockDecision
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.blocking.MediaSilencer
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.detector.BrowserReelsDetector
import com.evertrail.doomscroll.detector.TargetApps
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end tests covering:
 * - Mobile web browser short-form URL classification (Chrome/Brave/Edge/Firefox/Samsung)
 * - Zero false positives on normal browsing & standard YouTube long-form watch URLs
 * - Unified quota enforcement when user tries to bypass native Instagram/YouTube limits in a browser
 * - MediaSilencer exclusive audio-focus acquire/release lifecycle for YouTube anti-PiP protection
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowserReelsAndPipGuardE2eTest {

    private lateinit var context: Context
    private lateinit var db: AntiScrollDatabase
    private lateinit var reelsRepository: ReelsRepository
    private lateinit var blockingRepository: BlockingRepository
    private lateinit var blockEngine: BlockEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AntiScrollDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        reelsRepository = ReelsRepository(
            database = db,
            reelsEventDao = db.reelsEventDao(),
            dailySplitDao = db.dailySplitDao(),
            hourlySplitDao = db.hourlySplitDao()
        )
        blockingRepository = BlockingRepository(db.blockingConfigDao())
        blockEngine = BlockEngine(
            blockingRepository = blockingRepository,
            reelsRepository = reelsRepository,
            reelsEventDao = db.reelsEventDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun browserShortFormMatcher_detectsWebReelsAndIgnoresNormalBrowsing() {
        // Must detect short-form feeds across mobile/desktop variants
        val igReels = BrowserReelsDetector.matchShortFormUrl("https://www.instagram.com/reels/C8abc123/?hl=en")
        assertThat(igReels).isNotNull()
        assertThat(igReels!!.logicalAppId).isEqualTo(TargetApps.INSTAGRAM)

        val igSingleReel = BrowserReelsDetector.matchShortFormUrl("m.instagram.com/reel/XYZ987")
        assertThat(igSingleReel!!.logicalAppId).isEqualTo(TargetApps.INSTAGRAM)

        val ytShorts = BrowserReelsDetector.matchShortFormUrl("https://m.youtube.com/shorts/abc12345?feature=share")
        assertThat(ytShorts).isNotNull()
        assertThat(ytShorts!!.logicalAppId).isEqualTo(TargetApps.YOUTUBE)

        val tiktok = BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/@creator/video/7281928")
        assertThat(tiktok).isNotNull()
        assertThat(tiktok!!.logicalAppId).isEqualTo(TargetApps.TIKTOK_MUSICAL)

        val fbReel = BrowserReelsDetector.matchShortFormUrl("https://m.facebook.com/reel/123456789")
        assertThat(fbReel).isNotNull()
        assertThat(fbReel!!.logicalAppId).isEqualTo(TargetApps.FACEBOOK)

        val snap = BrowserReelsDetector.matchShortFormUrl("https://www.snapchat.com/spotlight/W7_EDlXWTBi")
        assertThat(snap).isNotNull()
        assertThat(snap!!.logicalAppId).isEqualTo(TargetApps.SNAPCHAT)

        // Must NOT trigger on normal YouTube videos, DMs, login pages, or normal sites
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ")).isNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.youtube.com/")).isNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.instagram.com/direct/inbox/")).isNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.tiktok.com/login")).isNull()
        assertThat(BrowserReelsDetector.matchShortFormUrl("https://www.google.com/search?q=youtube+shorts")).isNull()

        // Remote extra pattern support works dynamically
        val custom = BrowserReelsDetector.matchShortFormUrl(
            rawUrl = "https://mojapp.in/feed/123",
            extraPatterns = listOf("mojapp.in/feed")
        )
        assertThat(custom).isNotNull()

        // Verify per-browser edit-guards, Firefox Compose tag, and YouTube variant packages
        assertThat(BrowserReelsDetector.BROWSER_CONFIGS[TargetApps.CHROME]?.editGuardViewId)
            .isEqualTo("com.android.chrome:id/url_action_container")
        assertThat(BrowserReelsDetector.BROWSER_CONFIGS[TargetApps.FIREFOX]?.urlBarViewIds)
            .contains("ADDRESSBAR_URL_BOX")
        assertThat(TargetApps.YOUTUBE_PACKAGES).contains("app.revanced.android.youtube")
        assertThat(TargetApps.BROWSER_PACKAGES).contains(TargetApps.ZOHO_ULAA)
    }

    @Test
    fun browserWebReels_shareUnifiedQuotaAndTriggerBlockWithMediaSilencer() = runTest {
        val now = 1_760_600_000_000L
        blockingRepository.updateConfig {
            it.copy(
                isBlockEnabled = true,
                reelsAllowedCount = 5,
                blockStartTimestamp = now - 60_000L,
                blockStartReelCount = 0
            )
        }

        // User watches 3 native YouTube Shorts, then switches to Chrome m.youtube.com/shorts for 2 more
        repeat(3) { i ->
            reelsRepository.recordReelEvent(
                appId = TargetApps.YOUTUBE,
                eventTimestampMs = now + i * 1_000L,
                initialDwellMs = 3_000L
            )
        }

        val webMatch = BrowserReelsDetector.matchShortFormUrl("https://m.youtube.com/shorts/sneaky1")!!
        repeat(2) { i ->
            reelsRepository.recordReelEvent(
                appId = webMatch.logicalAppId,
                eventTimestampMs = now + (3 + i) * 1_000L,
                initialDwellMs = 3_000L
            )
        }

        // Unified quota hits 5/5 -> blocks the browser bypass immediately!
        val enforcement = blockEngine.checkAndEnforce(now + 10_000L)
        assertThat(enforcement.decision).isEqualTo(BlockDecision.SHOW_REELS_EXHAUSTED)

        // MediaSilencer acquires and releases exclusive audio focus cleanly
        val silencer = MediaSilencer()
        silencer.silenceAndHoldFocus(context)
        silencer.releaseFocus(context)
    }
}
