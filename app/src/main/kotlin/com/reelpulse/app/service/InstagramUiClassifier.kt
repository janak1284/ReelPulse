package com.reelpulse.app.service

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.reelpulse.app.domain.model.ReelSurfaceType
import java.security.MessageDigest
import kotlin.math.abs

/**
 * Lightweight, testable node snapshot extracted from Android's AccessibilityNodeInfo
 * under strict depth, visibility, and node-count caps so CPU stays minimal.
 */
data class UiNodeSnapshot(
    val className: String,
    val viewId: String,
    val contentDesc: String,
    val text: String,
    val isScrollable: Boolean,
    val isSelected: Boolean,
    val isVisibleToUser: Boolean = true,
    val inCaptionSubtree: Boolean = false,
    val inAuthorSubtree: Boolean = false,
    val mediaPageIndex: Int = -1,
    val boundsTop: Int,
    val boundsBottom: Int,
    val boundsLeft: Int,
    val boundsRight: Int,
    val depth: Int,
)

sealed interface ReelScreenClassification {
    data object OutsideInstagram : ReelScreenClassification
    data object OtherInstagramScreen : ReelScreenClassification
    data class InReelsViewer(
        val fingerprint: String,
        val surfaceType: ReelSurfaceType,
        val isFallbackFingerprint: Boolean = false,
    ) : ReelScreenClassification
}

data class ClassificationResult(
    val classification: ReelScreenClassification,
    val reason: String,
    val isHeuristicMatch: Boolean = false,
)

object InstagramUiClassifier {

    const val INSTAGRAM_PACKAGE = "com.instagram.android"
    private const val MAX_DEPTH = 48
    private const val MAX_NODES = 420
    private const val MAX_QUEUE = 650

    private val CLIPS_VIEWER_IDS = listOf(
        "root_clips_layout",
        "clips_viewer_container",
        "clips_viewer_view_pager",
        "clips_item_overlay_component",
        "clips_ufi_component",
    )

    private val LARGE_MEDIA_CONTAINER_IDS = listOf(
        "clips_media_component",
        "clips_video_container",
    )

    private val DM_CHAT_EXCLUDE_IDS = listOf(
        "direct_thread_header",
        "thread_fragment_container",
        "message_list",
        "row_thread_composer_container",
        "direct_inbox",
        "inbox_refreshable_thread_list",
    )

    private val STORY_EXCLUDE_IDS = listOf(
        "reel_viewer_progress_bar",
        "story_progress",
        "stories_tray",
        "reel_viewer_header",
    )

    private val HOME_FEED_EXCLUDE_IDS = listOf(
        "row_feed_button_like",
        "row_feed_button_comment",
        "row_feed_button_share",
        "feed_recycler_view",
        "sticky_header_list",
        "main_feed_action_bar",
        "row_feed_photo_profile_header",
        "title_logo",
    )

    private val OVERLAY_SHEET_EXCLUDE_IDS = listOf(
        "comments_sheet",
        "comment_composer",
        "layout_comment_thread",
        "comment_list_view",
        "direct_share_sheet",
        "sharesheet",
        "share_sheet",
        "bottom_sheet_container",
        "iab_browser",
        "in_app_browser",
        "browser_webview",
        "clips_comment_composer",
    )

    private val VOLATILE_ID_HINTS = listOf(
        "like_count",
        "repost_count",
        "ufi_text_component",
        "countdown_timer",
        "inline_follow_button",
    )

    private val SECONDARY_FALLBACK_IDS = listOf(
        "comment_count",
        "save_count",
    )

    private val ENGAGEMENT_ACTION_HINTS = listOf(
        "like",
        "comment",
        "share",
        "send",
        "remix",
        "save",
        "bookmark",
        "audio",
        "music",
        "more",
        "options",
        "repost",
        "clips",
    )

    private data class TraversalFrame(
        val node: AccessibilityNodeInfo,
        val depth: Int,
        val inCaption: Boolean,
        val inAuthor: Boolean,
        val mediaPageIdx: Int,
    )

    fun extractSnapshots(root: AccessibilityNodeInfo?): List<UiNodeSnapshot> {
        if (root == null) return emptyList()
        val result = ArrayList<UiNodeSnapshot>(128)
        val queue = ArrayDeque<TraversalFrame>()
        queue.addLast(TraversalFrame(root, 0, inCaption = false, inAuthor = false, mediaPageIdx = -1))
        val rect = Rect()
        var nextMediaPageIdx = 0

        while (queue.isNotEmpty() && result.size < MAX_NODES) {
            val frame = queue.removeFirst()
            val node = frame.node
            val viewId = node.viewIdResourceName.orEmpty().lowercase()
            val inCaption = frame.inCaption || viewId.contains("clips_caption")
            val inAuthor = frame.inAuthor || viewId.contains("clips_author_info") || viewId.contains("clips_author")
            val mediaPageIdx = if (viewId.contains("clips_media_component")) {
                nextMediaPageIdx++
            } else {
                frame.mediaPageIdx
            }
            node.getBoundsInScreen(rect)

            result.add(
                UiNodeSnapshot(
                    className = node.className?.toString().orEmpty(),
                    viewId = viewId,
                    contentDesc = node.contentDescription?.toString().orEmpty(),
                    text = node.text?.toString().orEmpty(),
                    isScrollable = node.isScrollable,
                    isSelected = node.isSelected,
                    isVisibleToUser = node.isVisibleToUser,
                    inCaptionSubtree = inCaption,
                    inAuthorSubtree = inAuthor,
                    mediaPageIndex = mediaPageIdx,
                    boundsTop = rect.top,
                    boundsBottom = rect.bottom,
                    boundsLeft = rect.left,
                    boundsRight = rect.right,
                    depth = frame.depth,
                )
            )
            if (frame.depth < MAX_DEPTH) {
                val childCount = node.childCount
                for (i in 0 until childCount) {
                    if (queue.size >= MAX_QUEUE) break
                    val child = node.getChild(i) ?: continue
                    if (!child.isVisibleToUser) {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            @Suppress("DEPRECATION")
                            child.recycle()
                        }
                        continue
                    }
                    queue.addLast(
                        TraversalFrame(
                            node = child,
                            depth = frame.depth + 1,
                            inCaption = inCaption,
                            inAuthor = inAuthor,
                            mediaPageIdx = mediaPageIdx,
                        )
                    )
                }
            }
            if (node !== root && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            while (queue.isNotEmpty()) {
                val frame = queue.removeFirst()
                if (frame.node !== root) {
                    @Suppress("DEPRECATION")
                    frame.node.recycle()
                }
            }
        }
        return result
    }

    fun classify(
        packageName: String?,
        nodes: List<UiNodeSnapshot>,
        scrollGeneration: Long = 0L,
    ): ReelScreenClassification =
        classifyDetailed(packageName, nodes, scrollGeneration).classification

    fun classifyDetailed(
        packageName: String?,
        nodes: List<UiNodeSnapshot>,
        scrollGeneration: Long = 0L,
    ): ClassificationResult {
        if (packageName != INSTAGRAM_PACKAGE) {
            return ClassificationResult(
                classification = ReelScreenClassification.OutsideInstagram,
                reason = "pkg_not_instagram",
            )
        }
        if (nodes.isEmpty()) {
            return ClassificationResult(
                classification = ReelScreenClassification.OtherInstagramScreen,
                reason = "empty_tree",
            )
        }

        val root = nodes.first()
        val rootWidth = (root.boundsRight - root.boundsLeft).coerceAtLeast(1)
        val rootHeight = (root.boundsBottom - root.boundsTop).coerceAtLeast(1)
        val screenCenterY = (root.boundsTop + root.boundsBottom) / 2

        // Isolate the active centered Reel page when ViewPager temporarily keeps two visible siblings mid-swipe.
        val dominantMediaPage = nodes
            .filter { it.isVisibleToUser && it.viewId.contains("clips_media_component") && it.mediaPageIndex >= 0 }
            .maxByOrNull { page ->
                val visibleTop = maxOf(page.boundsTop, root.boundsTop)
                val visibleBottom = minOf(page.boundsBottom, root.boundsBottom)
                val overlap = (visibleBottom - visibleTop).coerceAtLeast(0)
                val centerDist = abs(((page.boundsTop + page.boundsBottom) / 2) - screenCenterY)
                (overlap.toLong() * 10_000L) - centerDist
            }
            ?.mediaPageIndex ?: -1

        var hasClipsId = false
        var hasFullScreenReelsMedia = false
        var hasFullScreenScrollablePager = false
        var hasDmChatId = false
        var hasStoryId = false
        var hasStoryProgressGeometry = false
        var hasHomeFeedId = false
        var hasOverlaySheet = false
        var feedTabSelected = false
        var reelsTabSelected = false
        var hasBottomTabBar = false
        var hasDistinctContentCue = false

        val primarySig = StringBuilder(256)
        val fallbackSig = StringBuilder(128)
        val structuralSig = StringBuilder(128)
        val rightEdgeEngagementYs = mutableListOf<Int>()
        var dominantChildCount = 0

        for (node in nodes) {
            if (!node.isVisibleToUser) continue

            val id = node.viewId
            val lowerDesc = node.contentDesc.lowercase()
            val lowerClass = node.className.lowercase()
            val nodeWidth = (node.boundsRight - node.boundsLeft).coerceAtLeast(0)
            val nodeHeight = (node.boundsBottom - node.boundsTop).coerceAtLeast(0)

            if (CLIPS_VIEWER_IDS.any { id.contains(it) }) {
                hasClipsId = true
            }
            if (LARGE_MEDIA_CONTAINER_IDS.any { id.contains(it) } && nodeHeight >= rootHeight * 0.50f) {
                hasFullScreenReelsMedia = true
            }
            if (DM_CHAT_EXCLUDE_IDS.any { id.contains(it) }) {
                hasDmChatId = true
            }
            if (STORY_EXCLUDE_IDS.any { id.contains(it) }) {
                hasStoryId = true
            }
            if (HOME_FEED_EXCLUDE_IDS.any { id.contains(it) }) {
                hasHomeFeedId = true
            }
            if (OVERLAY_SHEET_EXCLUDE_IDS.any { id.contains(it) } ||
                (lowerClass.contains("webview") && nodeHeight >= rootHeight * 0.45f)
            ) {
                hasOverlaySheet = true
            }
            if (id.contains("tab_bar") || id.contains("clips_tab")) {
                hasBottomTabBar = true
            }

            if ((lowerDesc == "reels" || id.contains("clips_tab")) && node.isSelected) {
                reelsTabSelected = true
            }
            if ((lowerDesc == "home" || id.contains("feed_tab")) && node.isSelected) {
                feedTabSelected = true
            }

            // Detect Stories progress strip geometry even if Instagram renames the resource ID
            val isTopThinStrip = node.boundsTop <= root.boundsTop + (rootHeight * 0.10f) &&
                nodeHeight in 1..(rootHeight * 0.03f).toInt().coerceAtLeast(24) &&
                nodeWidth >= rootWidth * 0.75f
            if (isTopThinStrip && (lowerDesc.contains("story") || lowerDesc.contains("progress") || lowerClass.contains("progressbar"))) {
                hasStoryProgressGeometry = true
            }

            // Candidate full-screen vertical scrollable media container for heuristic fallback
            val isPagerOrList = lowerClass.contains("viewpager") || lowerClass.contains("recyclerview")
            if (node.isScrollable && isPagerOrList &&
                nodeHeight >= rootHeight * 0.70f &&
                nodeWidth >= rootWidth * 0.85f
            ) {
                hasFullScreenScrollablePager = true
            }

            // Right-side vertical engagement stack detection for heuristic fallback
            val inRightRail = node.boundsLeft >= root.boundsLeft + (rootWidth * 0.72f) &&
                node.boundsTop >= root.boundsTop + (rootHeight * 0.28f) &&
                node.boundsBottom <= root.boundsBottom
            val looksLikeEngagementAction = ENGAGEMENT_ACTION_HINTS.any { hint ->
                lowerDesc.contains(hint) || id.contains(hint)
            }
            if (inRightRail && looksLikeEngagementAction && nodeHeight > 0 && nodeWidth > 0) {
                val centerY = (node.boundsTop + node.boundsBottom) / 2
                if (rightEdgeEngagementYs.none { abs(it - centerY) < 32 }) {
                    rightEdgeEngagementYs.add(centerY)
                }
            }

            // Skip sibling exiting/entering ViewPager pages outside the active centered Reel.
            if (dominantMediaPage >= 0 && node.mediaPageIndex >= 0 && node.mediaPageIndex != dominantMediaPage) {
                continue
            }

            val isVolatile = VOLATILE_ID_HINTS.any { id.contains(it) }
            if (isVolatile) continue

            dominantChildCount++

            // Capture structural geometry bucket (used only when content cues are missing/empty)
            if (nodeHeight >= rootHeight * 0.04f && structuralSig.length < 240) {
                val topBucket = (node.boundsTop - root.boundsTop) / 64
                val hBucket = nodeHeight / 64
                val wBucket = nodeWidth / 64
                if (id.isNotBlank() || lowerClass.contains("video") || lowerClass.contains("surface") || lowerClass.contains("texture") || lowerClass.contains("image")) {
                    structuralSig
                        .append(lowerClass.substringAfterLast('.'))
                        .append('@').append(topBucket)
                        .append('x').append(wBucket)
                        .append('x').append(hBucket)
                        .append('|')
                }
            }

            val isSecondaryFallback = SECONDARY_FALLBACK_IDS.any { id.contains(it) }
            if (isSecondaryFallback) {
                if (node.text.isNotBlank() || node.contentDesc.isNotBlank()) {
                    fallbackSig
                        .append(id).append(':')
                        .append(node.text.take(32)).append(':')
                        .append(node.contentDesc.take(32)).append('|')
                }
                continue
            }

            val isMusicCue = (node.inAuthorSubtree || id.contains("clips_audio")) &&
                (node.contentDesc.contains(" · ") || node.text.contains(" · ") || lowerDesc.contains("original audio"))

            val isIdentityCue =
                id.contains("clips_author") ||
                    id.contains("clips_media_component") ||
                    id.contains("clips_video_container") ||
                    id.contains("clips_audio") ||
                    node.inCaptionSubtree ||
                    isMusicCue ||
                    lowerDesc.startsWith("reel by ")

            if (isIdentityCue && (node.text.isNotBlank() || node.contentDesc.isNotBlank())) {
                if (node.inCaptionSubtree || isMusicCue || id.contains("clips_audio")) {
                    hasDistinctContentCue = true
                }
                val maxLen = if (node.inCaptionSubtree) 40 else 64
                primarySig
                    .append(id).append(':')
                    .append(node.text.take(maxLen)).append(':')
                    .append(node.contentDesc.take(maxLen)).append('|')
            }
        }

        // Pause dwell accumulation and prevent blocker back-loops while Comments/Share/In-App Browser overlays are open.
        if (hasOverlaySheet) {
            return ClassificationResult(ReelScreenClassification.OtherInstagramScreen, "excluded_overlay_sheet")
        }

        // Strict guards against DM threads/inboxes and Stories being misclassified as Reels.
        if ((hasDmChatId || hasStoryId || hasStoryProgressGeometry) && !hasFullScreenReelsMedia && !hasClipsId) {
            val reason = when {
                hasDmChatId -> "excluded_dm_chat"
                hasStoryId -> "excluded_story_id"
                else -> "excluded_story_progress_bar"
            }
            return ClassificationResult(ReelScreenClassification.OtherInstagramScreen, reason)
        }

        val matchesKnownViewIds = hasClipsId || hasFullScreenReelsMedia
        val matchesHeuristicFallback = !matchesKnownViewIds &&
            !hasHomeFeedId &&
            !feedTabSelected &&
            hasFullScreenScrollablePager &&
            rightEdgeEngagementYs.size >= 3

        if (!matchesKnownViewIds && !matchesHeuristicFallback) {
            val missReason = when {
                hasHomeFeedId || feedTabSelected -> "excluded_home_feed"
                hasFullScreenScrollablePager -> "pager_without_engagement_stack(${rightEdgeEngagementYs.size})"
                else -> "no_reels_signals"
            }
            return ClassificationResult(ReelScreenClassification.OtherInstagramScreen, missReason)
        }

        val surface = when {
            reelsTabSelected -> ReelSurfaceType.REELS_TAB
            !hasBottomTabBar -> ReelSurfaceType.DM_SHARED
            else -> ReelSurfaceType.EXPLORE_OR_FEED
        }

        // Append secondary & structural geometry cues when text/caption/music cues are absent or empty
        val needsFallbackSig = !hasDistinctContentCue || primarySig.isEmpty() || matchesHeuristicFallback
        if (needsFallbackSig) {
            if (fallbackSig.isNotEmpty()) {
                primarySig.append(fallbackSig)
            }
            if (structuralSig.isNotEmpty()) {
                primarySig.append("geo:").append(structuralSig)
            }
            primarySig.append("page:").append(dominantMediaPage).append(":n:").append(dominantChildCount).append('|')
            if (scrollGeneration > 0L) {
                primarySig.append("sgen:").append(scrollGeneration).append('|')
            }
        }

        val rawSig = primarySig.toString().ifBlank {
            "reels_empty_fallback|sgen:$scrollGeneration|n:$dominantChildCount|w:$rootWidth|h:$rootHeight"
        }

        val matchReason = when {
            matchesHeuristicFallback -> "heuristic_fullscreen_pager_stack(${rightEdgeEngagementYs.size})"
            hasDistinctContentCue -> "clips_id_content_cue"
            needsFallbackSig && scrollGeneration > 0L -> "clips_id_structural_scroll_gen($scrollGeneration)"
            else -> "clips_id_structural_fallback"
        }

        return ClassificationResult(
            classification = ReelScreenClassification.InReelsViewer(
                fingerprint = sha256Short(rawSig),
                surfaceType = surface,
                isFallbackFingerprint = needsFallbackSig,
            ),
            reason = matchReason,
            isHeuristicMatch = matchesHeuristicFallback,
        )
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
