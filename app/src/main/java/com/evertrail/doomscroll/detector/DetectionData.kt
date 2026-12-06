package com.evertrail.doomscroll.detector

data class DetectionData(
    val isDetected: Boolean,
    val videoIdentifier: String? = null,
    val isPanelOpen: Boolean = false,
    val isAd: Boolean = false,
    val author: String? = null,
    val caption: String? = null,
    val logicalAppId: String? = null
) {
    companion object {
        val NOT_DETECTED = DetectionData(isDetected = false)
        val PANEL_OPEN = DetectionData(isDetected = false, isPanelOpen = true)
    }
}
