package com.evertrail.doomscroll.detector

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.counter.AudioState
import com.evertrail.doomscroll.counter.AudioStateProvider
import com.evertrail.doomscroll.counter.ReelEventRecorder
import com.evertrail.doomscroll.counter.ReelsScrollManager
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DetectorStabilityTest {

    private class MemoryRecorder : ReelEventRecorder {
        var count = 0
        override suspend fun recordReelEvent(appId: String, eventTimestampMs: Long, initialDwellMs: Long): Long {
            count += 1
            return count.toLong()
        }

        override suspend fun updateReelDuration(
            eventId: Long,
            appId: String,
            eventTimestampMs: Long,
            previousDwellMs: Long,
            finalDwellMs: Long
        ) = Unit

        override suspend fun getTodayTotalCount(nowMs: Long): Int = count
    }

    private class FakeAccessibilityNode(
        private val nodeViewId: String? = null,
        private val nodeText: CharSequence? = null,
        private val nodeDesc: CharSequence? = null,
        private val nodeClassName: CharSequence = "android.widget.TextView",
        private val visible: Boolean = true,
        private val bounds: Rect = Rect(0, 300, 900, 420),
        private val nodeChildren: List<FakeAccessibilityNode> = emptyList()
    ) : AccessibilityNodeInfo() {
        override fun getViewIdResourceName(): String? = nodeViewId
        override fun getText(): CharSequence? = nodeText
        override fun getContentDescription(): CharSequence? = nodeDesc
        override fun getClassName(): CharSequence = nodeClassName
        override fun isVisibleToUser(): Boolean = visible
        override fun getChildCount(): Int = nodeChildren.size
        override fun getChild(index: Int): AccessibilityNodeInfo? = nodeChildren.getOrNull(index)
        override fun getBoundsInScreen(outBounds: Rect) {
            outBounds.set(bounds)
        }

        override fun findAccessibilityNodeInfosByViewId(viewId: String): MutableList<AccessibilityNodeInfo> {
            val result = ArrayList<AccessibilityNodeInfo>()
            collectByViewId(viewId, result)
            return result
        }

        private fun collectByViewId(viewId: String, out: MutableList<AccessibilityNodeInfo>) {
            if (nodeViewId == viewId) {
                out.add(this)
            }
            for (child in nodeChildren) {
                child.collectByViewId(viewId, out)
            }
        }
    }

    private fun makeNode(
        viewId: String? = null,
        text: String? = null,
        desc: String? = null,
        className: String = "android.widget.TextView",
        visible: Boolean = true,
        bounds: Rect = Rect(0, 300, 900, 420),
        vararg children: FakeAccessibilityNode
    ): FakeAccessibilityNode = FakeAccessibilityNode(
        nodeViewId = viewId,
        nodeText = text,
        nodeDesc = desc,
        nodeClassName = className,
        visible = visible,
        bounds = bounds,
        nodeChildren = children.toList()
    )

    @Test
    fun instagram_sameReelMuteToggleAndCaptionMoreExpansion_countOnlyOnce() = runTest {
        var now = 1_000L
        val detector = InstagramReelsDetector(
            stabilizer = InstagramTwoFieldStabilizer(clockMs = { now })
        )
        val recorder = MemoryRecorder()
        val manager = ReelsScrollManager(
            recorder = recorder,
            audioStateProvider = object : AudioStateProvider {
                override fun currentAudioState() = AudioState.SOUND_ON
            },
            scope = this,
            clockMs = { testScheduler.currentTime }
        )

        val frame1 = makeNode(
            children = arrayOf(
                makeNode(viewId = "com.instagram.android:id/clips_viewer_view_pager"),
                makeNode(
                    viewId = "com.instagram.android:id/clips_video_container",
                    desc = "Reel by creator_one. Double tap to play or pause. Audio is muted."
                ),
                makeNode(
                    viewId = "com.instagram.android:id/clips_caption_component",
                    children = arrayOf(
                        makeNode(desc = "Check out this cool build trick... more"),
                        makeNode(desc = "12.3K likes")
                    )
                )
            )
        )
        val d1 = detector.detect(frame1, TargetApps.INSTAGRAM, 1080)
        assertThat(d1.videoIdentifier).isNotNull()
        manager.onReelSeen(d1.videoIdentifier!!, TargetApps.INSTAGRAM)
        advanceTimeBy(800L)
        runCurrent()
        assertThat(recorder.count).isEqualTo(1)

        // Frame 2 (> 1000ms later): user unmutes, expands "... more", and late "Sponsored" badge appears
        now = 2_500L
        val frame2 = makeNode(
            children = arrayOf(
                makeNode(viewId = "com.instagram.android:id/clips_viewer_view_pager"),
                makeNode(
                    viewId = "com.instagram.android:id/clips_video_container",
                    desc = "Sponsored Reel by creator_one, 12.4K likes. Sound on."
                ),
                makeNode(
                    viewId = "com.instagram.android:id/clips_caption_component",
                    children = arrayOf(
                        makeNode(desc = "Check out this cool build trick that took 5 hours to finish"),
                        makeNode(desc = "Sponsored")
                    )
                )
            )
        )
        val d2 = detector.detect(frame2, TargetApps.INSTAGRAM, 1080)
        assertThat(d2.isAd).isTrue()
        assertThat(d2.videoIdentifier).isEqualTo(d1.videoIdentifier)

        manager.onReelSeen(d2.videoIdentifier!!, TargetApps.INSTAGRAM)
        advanceTimeBy(1_500L)
        runCurrent()
        assertThat(recorder.count).isEqualTo(1)
    }

    @Test
    fun youtubeShorts_skipsInvisibleRecycledNodesSubtitlesTimersAndAdPrefixFlip() {
        val detector = YouTubeShortsDetector()

        val root1 = makeNode(
            children = arrayOf(
                makeNode(
                    viewId = "com.google.android.youtube:id/reel_recycler",
                    children = arrayOf(
                        // Offscreen next recycled Short -> invisible, must be ignored
                        makeNode(
                            visible = false,
                            children = arrayOf(
                                makeNode(visible = false, text = "@next_recycled_creator"),
                                makeNode(visible = false, text = "Next preloaded short title longer than 20 chars")
                            )
                        ),
                        // Current visible Short
                        makeNode(text = "@active_creator", bounds = Rect(20, 1400, 400, 1460)),
                        makeNode(
                            text = "How coffee beans are roasted in small batches",
                            bounds = Rect(20, 1500, 900, 1600)
                        ),
                        makeNode(
                            viewId = "com.google.android.youtube:id/subtitle_window_identifier",
                            text = "first live subtitle line over twenty characters",
                            bounds = Rect(20, 900, 950, 980)
                        ),
                        makeNode(text = "0:05 / 0:30", bounds = Rect(20, 1800, 500, 1840))
                    )
                )
            )
        )
        val d1 = detector.detect(root1, TargetApps.YOUTUBE, 1080)

        val root2 = makeNode(
            children = arrayOf(
                makeNode(
                    viewId = "com.google.android.youtube:id/reel_recycler",
                    children = arrayOf(
                        makeNode(text = "@active_creator", bounds = Rect(20, 1400, 400, 1460)),
                        makeNode(
                            text = "How coffee beans are roasted in small batches... more",
                            bounds = Rect(20, 1500, 900, 1600)
                        ),
                        makeNode(
                            viewId = "com.google.android.youtube:id/subtitle_window_identifier",
                            text = "second live subtitle line that changed two seconds later",
                            bounds = Rect(20, 900, 950, 980)
                        ),
                        makeNode(text = "0:14 / 0:30", bounds = Rect(20, 1800, 500, 1840)),
                        makeNode(text = "Shop Now", bounds = Rect(20, 1620, 400, 1700))
                    )
                )
            )
        )
        val d2 = detector.detect(root2, TargetApps.YOUTUBE, 1080)

        assertThat(d1.videoIdentifier).isEqualTo("yt_ch_active_creator_How coffee beans are r")
        assertThat(d2.isAd).isTrue()
        assertThat(d2.videoIdentifier).isEqualTo(d1.videoIdentifier)
    }

    @Test
    fun tiktok_ignoresTruncationExpansionAndLateAdLabelFlip() {
        val tiktok = TikTokDetector()
        val f1 = makeNode(
            children = arrayOf(
                makeNode(viewId = "com.zhiliaoapp.musically:id/view_rootview"),
                makeNode(viewId = "com.zhiliaoapp.musically:id/title", text = "@dancecreator"),
                makeNode(viewId = "com.zhiliaoapp.musically:id/desc", text = "Try this weekend workout challenge... more")
            )
        )
        val f2 = makeNode(
            children = arrayOf(
                makeNode(viewId = "com.zhiliaoapp.musically:id/view_rootview"),
                makeNode(viewId = "com.zhiliaoapp.musically:id/title", text = "@dancecreator"),
                makeNode(viewId = "com.zhiliaoapp.musically:id/desc", text = "Try this weekend workout challenge · Sponsored")
            )
        )
        val d1 = tiktok.detect(f1, TargetApps.TIKTOK_MUSICAL, 1080)
        val d2 = tiktok.detect(f2, TargetApps.TIKTOK_MUSICAL, 1080)
        assertThat(d1.isDetected).isTrue()
        assertThat(d2.isAd).isTrue()
        assertThat(d2.videoIdentifier).isEqualTo(d1.videoIdentifier)
    }

    @Test
    fun facebookAndSnapchat_ignoreChangingTimersMetricsAndAdFlips() {
        val fb = FacebookReelsDetector()
        val sc = SnapchatSpotlightDetector()

        fun buildRail(rightAction1: String, rightAction2: String) = arrayOf(
            makeNode(text = rightAction1, bounds = Rect(950, 1000, 1050, 1080)),
            makeNode(text = rightAction2, bounds = Rect(950, 1150, 1050, 1230))
        )

        val fb1 = makeNode(
            children = buildRail("Likes", "Comment") + arrayOf(
                makeNode(text = "0:03 / 0:25", bounds = Rect(40, 1600, 300, 1650)),
                makeNode(text = "12.3K likes", bounds = Rect(40, 1660, 300, 1710)),
                makeNode(text = "Chef Marcus Kitchen", bounds = Rect(40, 1450, 600, 1520)),
                makeNode(text = "Crispy garlic potatoes", bounds = Rect(40, 1530, 800, 1590))
            )
        )
        val fb2 = makeNode(
            children = buildRail("Likes", "Comment") + arrayOf(
                makeNode(text = "0:11 / 0:25", bounds = Rect(40, 1600, 300, 1650)),
                makeNode(text = "12.4K likes", bounds = Rect(40, 1660, 300, 1710)),
                makeNode(text = "Sponsored", bounds = Rect(40, 1400, 300, 1440)),
                makeNode(text = "Chef Marcus Kitchen", bounds = Rect(40, 1450, 600, 1520)),
                makeNode(text = "Crispy garlic potatoes... more", bounds = Rect(40, 1530, 800, 1590))
            )
        )
        val fbRes1 = fb.detect(fb1, TargetApps.FACEBOOK, 1080)
        val fbRes2 = fb.detect(fb2, TargetApps.FACEBOOK, 1080)
        assertThat(fbRes1.isDetected).isTrue()
        assertThat(fbRes2.isAd).isTrue()
        assertThat(fbRes2.videoIdentifier).isEqualTo(fbRes1.videoIdentifier)

        val sc1 = makeNode(
            children = arrayOf(
                makeNode(viewId = "com.snapchat.android:id/spotlight_container"),
                makeNode(text = "0:04", bounds = Rect(40, 1600, 200, 1650)),
                makeNode(text = "45.6K", bounds = Rect(40, 1660, 200, 1710)),
                makeNode(text = "128 comments", bounds = Rect(40, 1720, 300, 1770)),
                makeNode(text = "SkateParkDaily", bounds = Rect(40, 1500, 500, 1560))
            )
        )
        val sc2 = makeNode(
            children = arrayOf(
                makeNode(viewId = "com.snapchat.android:id/spotlight_container"),
                makeNode(text = "0:14", bounds = Rect(40, 1600, 200, 1650)),
                makeNode(text = "45.7K", bounds = Rect(40, 1660, 200, 1710)),
                makeNode(text = "129 comments", bounds = Rect(40, 1720, 300, 1770)),
                makeNode(text = "Install Now", bounds = Rect(40, 1780, 300, 1830)),
                makeNode(text = "SkateParkDaily", bounds = Rect(40, 1500, 500, 1560))
            )
        )
        val scRes1 = sc.detect(sc1, TargetApps.SNAPCHAT, 1080)
        val scRes2 = sc.detect(sc2, TargetApps.SNAPCHAT, 1080)
        assertThat(scRes1.videoIdentifier).isEqualTo("sc_SkateParkDaily")
        assertThat(scRes2.isAd).isTrue()
        assertThat(scRes2.videoIdentifier).isEqualTo(scRes1.videoIdentifier)
    }

    @Test
    fun browserReels_ignoresChangingPlayerTimeoutsAndBanners() {
        val browser = BrowserReelsDetector()
        val page1 = makeNode(
            children = arrayOf(
                makeNode(
                    viewId = "com.android.chrome:id/url_bar",
                    text = "instagram.com/reels",
                    bounds = Rect(0, 60, 900, 150)
                ),
                makeNode(
                    text = "Mountain sunrise timelapse above the clouds",
                    bounds = Rect(40, 1500, 900, 1600)
                ),
                makeNode(
                    text = "12 seconds of 45 seconds total duration slider",
                    className = "android.widget.SeekBar",
                    bounds = Rect(40, 1700, 950, 1760)
                )
            )
        )
        val page2 = makeNode(
            children = arrayOf(
                makeNode(
                    viewId = "com.android.chrome:id/url_bar",
                    text = "instagram.com/reels",
                    bounds = Rect(0, 60, 900, 150)
                ),
                makeNode(
                    text = "Mountain sunrise timelapse above the clouds... more",
                    bounds = Rect(40, 1500, 900, 1600)
                ),
                makeNode(
                    text = "Tap to unmute audio banner",
                    bounds = Rect(40, 1300, 900, 1360)
                ),
                makeNode(
                    text = "29 seconds of 45 seconds total duration slider",
                    className = "android.widget.SeekBar",
                    bounds = Rect(40, 1700, 950, 1760)
                )
            )
        )

        val d1 = browser.detect(page1, TargetApps.CHROME, 1080)
        val d2 = browser.detect(page2, TargetApps.CHROME, 1080)
        assertThat(d1.isDetected).isTrue()
        assertThat(d2.videoIdentifier).isEqualTo(d1.videoIdentifier)
    }
}
