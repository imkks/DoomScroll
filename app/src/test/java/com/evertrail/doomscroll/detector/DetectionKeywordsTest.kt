package com.evertrail.doomscroll.detector

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DetectionKeywordsTest {

    @Test
    fun adLabels_detectedAcrossDelimiters() {
        assertThat(DetectionKeywords.containsAdLabel("Sponsored")).isTrue()
        assertThat(DetectionKeywords.containsAdLabel("BrandName · Sponsored")).isTrue()
        assertThat(DetectionKeywords.containsAdLabel("Creator • Paid partnership")).isTrue()
        assertThat(DetectionKeywords.containsAdLabel("Just a normal caption")).isFalse()
    }

    @Test
    fun adCtas_detectedCaseInsensitively() {
        assertThat(DetectionKeywords.isAdCta("Shop Now")).isTrue()
        assertThat(DetectionKeywords.isAdCta("  INSTALL NOW  ")).isTrue()
        assertThat(DetectionKeywords.isAdCta("Watch my vlog")).isFalse()
    }
}
