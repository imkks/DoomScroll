package com.evertrail.doomscroll.detector

import android.view.accessibility.AccessibilityNodeInfo

interface PlatformDetector {
    fun detect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        screenWidthPx: Int
    ): DetectionData
}
