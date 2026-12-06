package com.evertrail.doomscroll.e2e

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.evertrail.doomscroll.core.config.DetectorRulesStore
import com.evertrail.doomscroll.core.config.HttpGetResponse
import com.evertrail.doomscroll.core.config.HttpGetTransport
import com.evertrail.doomscroll.core.config.RemoteDetectorConfigFetcher
import com.evertrail.doomscroll.core.config.RemoteSyncResult
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import com.evertrail.doomscroll.detector.DetectionKeywords
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end test covering online read-only Remote Detector Rules sync:
 * - Loads bundled assets/detector_rules.json (v1) offline by default
 * - Fetches v2 JSON over HTTPS with ETag -> persists to filesDir & hot-updates live StateFlow
 * - New v2 ad CTA & Instagram view IDs take effect immediately without restarting detectors
 * - Subsequent sync sends If-None-Match ETag and handles HTTP 304 Not Modified cleanly
 * - Rejects non-HTTPS URLs and malformed JSON while keeping v2 rules intact
 * - Resets cleanly back to bundled v1 defaults.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemoteDetectorConfigE2eTest {

    private lateinit var context: Context
    private lateinit var prefs: AppPreferences
    private lateinit var store: DetectorRulesStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = AppPreferences(context)
        store = DetectorRulesStore(context, prefs)
        store.resetToBundled()
    }

    @Test
    fun remoteRulesSync_bootstrapsHotUpdatesHandles304RejectsBadPayloadsAndResets() = runTest {
        // 1. Offline bootstrap loads bundled v1 asset
        assertThat(store.current.version).isEqualTo(1)
        assertThat(store.current.instagram.clipsPagerIds)
            .contains("com.instagram.android:id/clips_viewer_view_pager")
        assertThat(DetectionKeywords.isAdCta("claim deal now", store.current.keywords)).isFalse()

        // 2. Remote HTTPS returns v2 JSON adding a new IG pager ID and new ad CTA
        val v2Json = """
            {
              "version": 2,
              "updatedAt": "2026-12-07",
              "instagram": {
                "clipsPagerIds": [
                  "com.instagram.android:id/clips_viewer_view_pager",
                  "com.instagram.android:id/clips_viewer_view_pager_v2"
                ],
                "videoContainerIds": [
                  "com.instagram.android:id/clips_video_container"
                ],
                "captionComponentIds": [
                  "com.instagram.android:id/clips_caption_component"
                ],
                "panelOpenIds": [
                  "com.instagram.android:id/layout_comment_thread_edittext"
                ]
              },
              "youtube": {
                "reelContainerIds": ["com.google.android.youtube:id/reel_player_page_content"],
                "panelOpenIds": ["com.google.android.youtube:id/app_engagement_panel"],
                "watchPanelScrimIds": ["com.google.android.youtube:id/watch_panel_scrim"],
                "chromeExact": ["shorts"],
                "chromeContains": [" seconds of "],
                "chromePrefixes": ["subscribe"]
              },
              "tiktok": {
                "rootViewSuffix": ":id/view_rootview",
                "titleSuffix": ":id/title",
                "descSuffix": ":id/desc"
              },
              "snapchat": {
                "spotlightContainerIds": ["com.snapchat.android:id/spotlight_container"],
                "chromeLabels": ["spotlight"]
              },
              "facebook": {
                "actionKeywords": ["reactions", "comment", "share"]
              },
              "keywords": {
                "actionKeywords": ["like", "comment", "share"],
                "adLabels": ["sponsored", "ad", "promoted"],
                "adCtaLabels": ["shop now", "claim deal now"]
              }
            }
        """.trimIndent()

        var capturedEtagHeader: String? = null
        var nextResponse = HttpGetResponse(code = 200, body = v2Json, etag = "\"v2-etag\"")

        val fakeTransport = object : HttpGetTransport {
            override fun get(url: String, ifNoneMatch: String?, maxBytes: Int): HttpGetResponse {
                capturedEtagHeader = ifNoneMatch
                return nextResponse
            }
        }

        val fetcher = RemoteDetectorConfigFetcher(prefs, store, fakeTransport)

        // Blank URL -> safely skips without network call
        assertThat(fetcher.sync()).isEqualTo(RemoteSyncResult.SkippedNoUrl)

        // Non-HTTPS URL -> rejected
        prefs.remoteRulesUrl = "http://insecure.example.com/rules.json"
        assertThat(fetcher.sync()).isInstanceOf(RemoteSyncResult.Rejected::class.java)

        // Valid HTTPS URL -> applies v2 rules live
        prefs.remoteRulesUrl = "https://raw.githubusercontent.com/example/doomscroll/main/detector_rules.json"
        val updateResult = fetcher.sync(nowMs = 1_760_500_000_000L)
        assertThat(updateResult).isEqualTo(RemoteSyncResult.Updated(version = 2))
        assertThat(store.current.version).isEqualTo(2)
        assertThat(store.current.instagram.clipsPagerIds)
            .contains("com.instagram.android:id/clips_viewer_view_pager_v2")
        assertThat(DetectionKeywords.isAdCta("claim deal now", store.current.keywords)).isTrue()
        assertThat(prefs.remoteRulesEtag).isEqualTo("\"v2-etag\"")

        // 3. Re-creating store from disk loads cached v2 automatically (offline persistence)
        val reloadedStore = DetectorRulesStore(context, prefs)
        assertThat(reloadedStore.current.version).isEqualTo(2)

        // 4. Subsequent sync sends If-None-Match ETag and handles HTTP 304 Not Modified
        nextResponse = HttpGetResponse(code = 304, body = null, etag = "\"v2-etag\"")
        val notModified = fetcher.sync(nowMs = 1_760_550_000_000L)
        assertThat(capturedEtagHeader).isEqualTo("\"v2-etag\"")
        assertThat(notModified).isEqualTo(RemoteSyncResult.NotModified)
        assertThat(store.current.version).isEqualTo(2)

        // 5. Malformed remote JSON is rejected without clobbering v2
        nextResponse = HttpGetResponse(code = 200, body = "{not-valid-json", etag = "\"bad\"")
        val rejected = fetcher.sync()
        assertThat(rejected).isInstanceOf(RemoteSyncResult.Rejected::class.java)
        assertThat(store.current.version).isEqualTo(2)

        // 6. Reset to bundled reverts cleanly back to v1
        val bundled = store.resetToBundled()
        assertThat(bundled.version).isEqualTo(1)
        assertThat(prefs.remoteRulesEtag).isNull()
    }
}
