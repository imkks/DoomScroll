package com.evertrail.doomscroll.detector

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import java.util.Locale
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.roundToInt

data class NodeBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val centerX: Int,
    val centerY: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class ParsedNode(
    val text: String?,
    val contentDescription: String?,
    val bounds: NodeBounds,
    val viewId: String?,
    val className: String?,
    val isEnabled: Boolean,
    val isVisibleToUser: Boolean,
    val isSelected: Boolean
) {
    val primaryLabel: String
        get() = (text?.takeIf { it.isNotBlank() } ?: contentDescription.orEmpty()).trim()
}

data class ParsedTree(
    val byCenterX: Map<Int, List<ParsedNode>>,
    val byCenterY: Map<Int, List<ParsedNode>>,
    val allNodes: List<ParsedNode>,
    val maxObservedWidth: Int,
    val hasWatchPanelScrim: Boolean,
    val hasYoutubeReelRecycler: Boolean,
    val hasYoutubeOverlayPanel: Boolean
)

/**
 * Spatial accessibility tree parser mirroring ai.j1 in the decompiled codebase.
 * Groups nodes by X-center and Y-center to detect vertical short-form action button rails
 * on the right (>= 75% width) or left (<= 25% width) edge of the screen.
 */
class AccessibilityTreeParser(
    private val screenWidthPx: Int
) {
    fun parse(root: AccessibilityNodeInfo?, maxNodes: Int = 800): ParsedTree {
        if (root == null) {
            return ParsedTree(
                byCenterX = emptyMap(),
                byCenterY = emptyMap(),
                allNodes = emptyList(),
                maxObservedWidth = 0,
                hasWatchPanelScrim = false,
                hasYoutubeReelRecycler = false,
                hasYoutubeOverlayPanel = false
            )
        }

        val xMap = TreeMap<Int, MutableList<ParsedNode>>()
        val yMap = TreeMap<Int, MutableList<ParsedNode>>()
        val allNodes = ArrayList<ParsedNode>(128)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)

        var maxWidth = 0
        var hasScrim = false
        var hasReelRecycler = false
        var hasOverlayPanel = false
        val rect = Rect()
        var visited = 0

        while (queue.isNotEmpty() && visited < maxNodes) {
            val node = queue.poll() ?: continue
            visited++

            val viewId = node.viewIdResourceName
            if (viewId == "com.google.android.youtube:id/watch_panel_scrim") hasScrim = true
            if (viewId == "com.google.android.youtube:id/reel_recycler") hasReelRecycler = true
            if (viewId == "com.google.android.youtube:id/app_engagement_panel" ||
                viewId == "com.google.android.youtube:id/design_bottom_sheet"
            ) {
                hasOverlayPanel = true
            }

            node.getBoundsInScreen(rect)
            val centerX = ((rect.left + rect.right) / 2f).roundToInt()
            val centerY = ((rect.top + rect.bottom) / 2f).roundToInt()
            if (rect.right > maxWidth) maxWidth = rect.right

            val parsed = ParsedNode(
                text = node.text?.toString(),
                contentDescription = node.contentDescription?.toString(),
                bounds = NodeBounds(rect.left, rect.top, rect.right, rect.bottom, centerX, centerY),
                viewId = viewId,
                className = node.className?.toString(),
                isEnabled = node.isEnabled,
                isVisibleToUser = node.isVisibleToUser,
                isSelected = node.isSelected
            )

            allNodes.add(parsed)
            xMap.getOrPut(centerX) { mutableListOf() }.add(parsed)
            yMap.getOrPut(centerY) { mutableListOf() }.add(parsed)

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i)
                if (child != null) queue.add(child)
            }
        }

        val effectiveWidth = if (screenWidthPx > 0) minOf(maxWidth, screenWidthPx) else maxWidth

        return ParsedTree(
            byCenterX = mergeNearbyKeys(xMap, tolerancePx = 24),
            byCenterY = mergeNearbyKeys(yMap, tolerancePx = 24),
            allNodes = allNodes,
            maxObservedWidth = effectiveWidth,
            hasWatchPanelScrim = hasScrim,
            hasYoutubeReelRecycler = hasReelRecycler,
            hasYoutubeOverlayPanel = hasOverlayPanel
        )
    }

    /**
     * Checks whether a vertical rail of short-form action buttons exists along the
     * right (>= 75% screen width) or left (<= 25% screen width) edge.
     */
    fun hasVerticalActionRail(
        tree: ParsedTree,
        keywords: Set<String> = DetectionKeywords.ACTION_KEYWORDS,
        minDistinctMatches: Int = 2
    ): Boolean {
        val width = tree.maxObservedWidth
        if (width <= 0) return false

        val rightThreshold = width * 0.75
        val leftThreshold = width * 0.25

        for ((centerX, nodes) in tree.byCenterX) {
            if (centerX < rightThreshold && centerX > leftThreshold) continue

            val matched = HashSet<String>()
            for (node in nodes) {
                if (!node.isVisibleToUser) continue
                val label = node.primaryLabel.lowercase(Locale.ROOT)
                if (label.isEmpty()) continue

                val words = label.split(WHITESPACE_REGEX)
                val keywordMatch = keywords.firstOrNull { kw ->
                    label == kw || words.contains(kw) || label.contains(kw)
                }
                if (keywordMatch != null) {
                    matched.add(keywordMatch)
                    if (matched.size >= minDistinctMatches) return true
                }
            }
        }
        return false
    }

    private fun mergeNearbyKeys(
        sorted: TreeMap<Int, MutableList<ParsedNode>>,
        tolerancePx: Int
    ): Map<Int, List<ParsedNode>> {
        val merged = LinkedHashMap<Int, MutableList<ParsedNode>>()
        var anchorKey: Int? = null
        for ((key, nodes) in sorted) {
            val currentAnchor = anchorKey
            if (currentAnchor != null && abs(key - currentAnchor) <= tolerancePx) {
                merged.getValue(currentAnchor).addAll(nodes)
            } else {
                anchorKey = key
                merged[key] = nodes.toMutableList()
            }
        }
        return merged
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
