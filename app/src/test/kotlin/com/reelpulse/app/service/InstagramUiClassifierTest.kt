package com.reelpulse.app.service

import com.reelpulse.app.domain.model.ReelSurfaceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramUiClassifierTest {

    @Test
    fun outsideInstagram_returnsOutsideInstagram() {
        val result = InstagramUiClassifier.classify("com.android.launcher", emptyList())
        assertEquals(ReelScreenClassification.OutsideInstagram, result)
    }

    @Test
    fun storiesScreen_isNeverMisclassifiedAsReels() {
        val nodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080),
            node(viewId = "com.instagram.android:id/reel_viewer_progress_bar", depth = 2),
            node(className = "androidx.viewpager2.widget.ViewPager2", isScrollable = true, bottom = 2400, right = 1080, depth = 3),
        )
        val result = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, nodes)
        assertEquals(ReelScreenClassification.OtherInstagramScreen, result)
    }

    @Test
    fun reelsTabScreen_deepHierarchyWithInvisibleFeedTab_classifiesAndIgnoresVolatileCounters() {
        val nodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            // Off-screen cached Home Feed + Stories tray (invisible)
            node(viewId = "com.instagram.android:id/reels_tray_container", isVisibleToUser = false, depth = 20),
            node(viewId = "com.instagram.android:id/row_feed_button_like", isVisibleToUser = false, depth = 22),
            // Visible Reels Tab at depth 15..33 (mirrors Instagram v456.1)
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2176, right = 1080, depth = 15),
            node(viewId = "com.instagram.android:id/clips_viewer_view_pager", className = "androidx.viewpager.widget.ViewPager", isScrollable = true, bottom = 2176, right = 1080, depth = 20),
            node(viewId = "com.instagram.android:id/clips_media_component", contentDesc = "Reel by apronmotive. Double tap to play or pause.", bottom = 2176, right = 1080, depth = 24),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "apronmotive", contentDesc = "apronmotive", depth = 33),
            node(viewId = "", contentDesc = "Caption text for reel one", inCaptionSubtree = true, depth = 33),
            node(viewId = "com.instagram.android:id/like_count", text = "Like number is 163934", contentDesc = "Like number is 163934", depth = 29),
            node(viewId = "com.instagram.android:id/clips_tab", contentDesc = "Reels", isSelected = true, depth = 12),
        )
        val result = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, nodes)
        assertTrue(result is ReelScreenClassification.InReelsViewer)
        val reels = result as ReelScreenClassification.InReelsViewer
        assertEquals(ReelSurfaceType.REELS_TAB, reels.surfaceType)

        // Volatile like counter ticking up must NOT alter fingerprint or reset dwell timer
        val tickedNodes = nodes.map {
            if (it.viewId.contains("like_count")) it.copy(text = "Like number is 163935", contentDesc = "Like number is 163935") else it
        }
        val tickedResult = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, tickedNodes) as ReelScreenClassification.InReelsViewer
        assertEquals(reels.fingerprint, tickedResult.fingerprint)

        // Different creator/caption produces different fingerprint
        val nextReelNodes = nodes.map {
            when {
                it.viewId.contains("clips_author") -> it.copy(text = "creator_two", contentDesc = "creator_two")
                it.inCaptionSubtree -> it.copy(contentDesc = "Caption text for reel two")
                else -> it
            }
        }
        val nextReel = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, nextReelNodes) as ReelScreenClassification.InReelsViewer
        assertNotEquals(reels.fingerprint, nextReel.fingerprint)
    }

    @Test
    fun dmSharedReel_withoutTabBar_classifiesAsDmShared() {
        val nodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080),
            node(viewId = "com.instagram.android:id/clips_video_container", bottom = 2400, right = 1080, depth = 28),
            node(viewId = "com.instagram.android:id/clips_audio_attribution", contentDesc = "Original audio by artist", depth = 31),
        )
        val result = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, nodes)
        assertTrue(result is ReelScreenClassification.InReelsViewer)
        assertEquals(ReelSurfaceType.DM_SHARED, (result as ReelScreenClassification.InReelsViewer).surfaceType)
    }

    @Test
    fun midSwipeViewPagerWithTwoVisibleMediaPages_isolatesCenteredDominantReel() {
        val settledNodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2176, right = 1080, depth = 15),
            node(viewId = "com.instagram.android:id/clips_media_component", contentDesc = "Reel by creator_new", top = 120, bottom = 2176, right = 1080, mediaPageIndex = 1, depth = 24),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "creator_new", contentDesc = "creator_new", mediaPageIndex = 1, inAuthorSubtree = true, depth = 33),
            node(viewId = "", contentDesc = "New reel caption", inCaptionSubtree = true, mediaPageIndex = 1, depth = 33),
        )
        val settled = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, settledNodes) as ReelScreenClassification.InReelsViewer

        // Simulate mid-swipe ViewPager state where previous exiting Reel overlaps top 500px
        val midSwipeNodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2176, right = 1080, depth = 15),
            node(viewId = "com.instagram.android:id/clips_media_component", contentDesc = "Reel by creator_old", top = -1500, bottom = 520, right = 1080, mediaPageIndex = 0, depth = 24),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "creator_old", contentDesc = "creator_old", mediaPageIndex = 0, inAuthorSubtree = true, depth = 33),
            node(viewId = "", contentDesc = "Old exiting caption", inCaptionSubtree = true, mediaPageIndex = 0, depth = 33),
            node(viewId = "com.instagram.android:id/clips_media_component", contentDesc = "Reel by creator_new", top = 520, bottom = 2392, right = 1080, mediaPageIndex = 1, depth = 24),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "creator_new", contentDesc = "creator_new", mediaPageIndex = 1, inAuthorSubtree = true, depth = 33),
            node(viewId = "", contentDesc = "New reel caption", inCaptionSubtree = true, mediaPageIndex = 1, depth = 33),
        )
        val midSwipe = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, midSwipeNodes) as ReelScreenClassification.InReelsViewer
        assertEquals(settled.fingerprint, midSwipe.fingerprint)
    }

    @Test
    fun musicReelsAndTextlessSameCreatorReels_produceDistinctFingerprints() {
        val songANodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2176, right = 1080, depth = 15),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "shaliinified", inAuthorSubtree = true, depth = 33),
            node(viewId = "", contentDesc = "Artist A · Track One", inAuthorSubtree = true, depth = 32),
        )
        val songBNodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2176, right = 1080, depth = 15),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "shaliinified", inAuthorSubtree = true, depth = 33),
            node(viewId = "", contentDesc = "Artist B · Track Two", inAuthorSubtree = true, depth = 32),
        )
        val a = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, songANodes) as ReelScreenClassification.InReelsViewer
        val b = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, songBNodes) as ReelScreenClassification.InReelsViewer
        assertNotEquals(a.fingerprint, b.fingerprint)

        val silentReel1 = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2176, right = 1080, depth = 15),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "same_creator", inAuthorSubtree = true, depth = 33),
            node(viewId = "com.instagram.android:id/comment_count", contentDesc = "Comment number is 120", depth = 29),
        )
        val silentReel2 = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2176, right = 1080, depth = 15),
            node(viewId = "com.instagram.android:id/clips_author_username", text = "same_creator", inAuthorSubtree = true, depth = 33),
            node(viewId = "com.instagram.android:id/comment_count", contentDesc = "Comment number is 890", depth = 29),
        )
        val s1 = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, silentReel1) as ReelScreenClassification.InReelsViewer
        val s2 = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, silentReel2) as ReelScreenClassification.InReelsViewer
        assertNotEquals(s1.fingerprint, s2.fingerprint)
    }

    @Test
    fun dmChatScreenWithRecyclerViewAndAudioButtons_isNeverMisclassifiedAsReels() {
        val chatNodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/direct_thread_header", bottom = 288, right = 1080, depth = 5),
            node(viewId = "com.instagram.android:id/header_right_buttons", contentDesc = "Audio call", bottom = 288, right = 1056, depth = 7),
            node(viewId = "com.instagram.android:id/message_list", className = "androidx.recyclerview.widget.RecyclerView", isScrollable = true, top = 288, bottom = 2196, right = 1080, depth = 11),
            node(viewId = "", contentDesc = "Share this post", depth = 14),
            node(viewId = "com.instagram.android:id/row_thread_composer_container", top = 2196, bottom = 2344, right = 1080, depth = 9),
        )
        val result = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, chatNodes)
        assertEquals(ReelScreenClassification.OtherInstagramScreen, result)
    }

    @Test
    fun homeFeedRecyclerViewWithLikeAndCommentButtons_isNeverMisclassifiedAsReels() {
        val feedNodes = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2392, right = 1080, depth = 0),
            node(className = "androidx.recyclerview.widget.RecyclerView", isScrollable = true, bottom = 2176, right = 1080, depth = 8),
            node(viewId = "com.instagram.android:id/row_feed_button_like", contentDesc = "Like", depth = 12),
            node(viewId = "com.instagram.android:id/row_feed_button_comment", contentDesc = "Comment", depth = 12),
            node(viewId = "com.instagram.android:id/row_feed_button_share", contentDesc = "Share", depth = 12),
        )
        val result = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, feedNodes)
        assertEquals(ReelScreenClassification.OtherInstagramScreen, result)
    }

    @Test
    fun emptyTextReels_useStructuralAndScrollGenerationFallbackInsteadOfColliding() {
        val bareReel = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/root_clips_layout", bottom = 2200, right = 1080, depth = 5),
            node(viewId = "com.instagram.android:id/clips_video_container", className = "android.view.SurfaceView", bottom = 2200, right = 1080, depth = 8),
        )

        val r1 = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, bareReel, scrollGeneration = 1L)
        assertTrue(r1 is ReelScreenClassification.InReelsViewer)
        val first = r1 as ReelScreenClassification.InReelsViewer
        assertTrue(first.isFallbackFingerprint)

        // Same frame without scroll stays identical (no spurious duplicate)
        val r1Again = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, bareReel, scrollGeneration = 1L) as ReelScreenClassification.InReelsViewer
        assertEquals(first.fingerprint, r1Again.fingerprint)

        // Vertical scroll transition advances scrollGeneration and avoids collapsing to a constant hash
        val r2 = InstagramUiClassifier.classify(InstagramUiClassifier.INSTAGRAM_PACKAGE, bareReel, scrollGeneration = 2L) as ReelScreenClassification.InReelsViewer
        assertNotEquals(first.fingerprint, r2.fingerprint)
    }

    @Test
    fun heuristicFallback_detectsFullScreenPagerWithRightSideEngagementStack() {
        val abUpdatedReels = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080, depth = 0),
            node(className = "androidx.viewpager2.widget.ViewPager2", viewId = "com.instagram.android:id/new_ab_pager", isScrollable = true, top = 0, bottom = 2200, left = 0, right = 1080, depth = 4),
            node(className = "android.view.SurfaceView", top = 0, bottom = 2200, left = 0, right = 1080, depth = 6),
            node(contentDesc = "Like", top = 1200, bottom = 1320, left = 920, right = 1060, depth = 8),
            node(contentDesc = "Comment", top = 1400, bottom = 1520, left = 920, right = 1060, depth = 8),
            node(contentDesc = "Share", top = 1600, bottom = 1720, left = 920, right = 1060, depth = 8),
            node(contentDesc = "More options", top = 1800, bottom = 1920, left = 920, right = 1060, depth = 8),
        )

        val detailed = InstagramUiClassifier.classifyDetailed(InstagramUiClassifier.INSTAGRAM_PACKAGE, abUpdatedReels, scrollGeneration = 1L)
        assertTrue(detailed.isHeuristicMatch)
        assertTrue(detailed.classification is ReelScreenClassification.InReelsViewer)
        val viewer = detailed.classification as ReelScreenClassification.InReelsViewer
        assertTrue(viewer.isFallbackFingerprint)
        assertEquals(ReelSurfaceType.DM_SHARED, viewer.surfaceType)
    }

    @Test
    fun heuristicFallback_excludesTopStoryProgressStripEvenWithoutIds() {
        val storyWithIcons = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080, depth = 0),
            node(className = "android.widget.ProgressBar", contentDesc = "Story progress", top = 40, bottom = 52, left = 24, right = 1056, depth = 3),
            node(className = "androidx.viewpager2.widget.ViewPager2", isScrollable = true, top = 0, bottom = 2400, left = 0, right = 1080, depth = 4),
            node(contentDesc = "Like", top = 1200, bottom = 1320, left = 920, right = 1060, depth = 8),
            node(contentDesc = "Comment", top = 1400, bottom = 1520, left = 920, right = 1060, depth = 8),
            node(contentDesc = "Send", top = 1600, bottom = 1720, left = 920, right = 1060, depth = 8),
        )

        val result = InstagramUiClassifier.classifyDetailed(InstagramUiClassifier.INSTAGRAM_PACKAGE, storyWithIcons)
        assertEquals(ReelScreenClassification.OtherInstagramScreen, result.classification)
        assertEquals("excluded_story_progress_bar", result.reason)
    }

    @Test
    fun overlaySheetsAndHomeFeedTab_areExcludedFromReelsClassification() {
        val commentsOverReels = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/clips_viewer_view_pager", bottom = 2400, right = 1080, depth = 2),
            node(viewId = "com.instagram.android:id/clips_media_component", bottom = 2400, right = 1080, depth = 3),
            node(viewId = "com.instagram.android:id/comments_sheet", top = 800, bottom = 2400, right = 1080, depth = 4),
        )
        val commentsResult = InstagramUiClassifier.classifyDetailed(InstagramUiClassifier.INSTAGRAM_PACKAGE, commentsOverReels)
        assertEquals(ReelScreenClassification.OtherInstagramScreen, commentsResult.classification)
        assertEquals("excluded_overlay_sheet", commentsResult.reason)

        val inAppBrowser = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/clips_viewer_container", bottom = 2400, right = 1080, depth = 2),
            node(className = "android.webkit.WebView", top = 120, bottom = 2400, right = 1080, depth = 4),
        )
        val iabResult = InstagramUiClassifier.classifyDetailed(InstagramUiClassifier.INSTAGRAM_PACKAGE, inAppBrowser)
        assertEquals(ReelScreenClassification.OtherInstagramScreen, iabResult.classification)
        assertEquals("excluded_overlay_sheet", iabResult.reason)

        val homeFeedSelected = listOf(
            node(className = "android.widget.FrameLayout", bottom = 2400, right = 1080, depth = 0),
            node(viewId = "com.instagram.android:id/feed_tab", contentDesc = "Home", isSelected = true, top = 2250, bottom = 2400, right = 200, depth = 3),
            node(className = "androidx.recyclerview.widget.RecyclerView", isScrollable = true, bottom = 2250, right = 1080, depth = 3),
            node(contentDesc = "Like", top = 1200, bottom = 1320, left = 920, right = 1060, depth = 6),
            node(contentDesc = "Comment", top = 1400, bottom = 1520, left = 920, right = 1060, depth = 6),
            node(contentDesc = "Share", top = 1600, bottom = 1720, left = 920, right = 1060, depth = 6),
        )
        val feedResult = InstagramUiClassifier.classifyDetailed(InstagramUiClassifier.INSTAGRAM_PACKAGE, homeFeedSelected)
        assertEquals(ReelScreenClassification.OtherInstagramScreen, feedResult.classification)
        assertEquals("excluded_home_feed", feedResult.reason)
    }

    private fun node(
        className: String = "android.view.View",
        viewId: String = "",
        contentDesc: String = "",
        text: String = "",
        isScrollable: Boolean = false,
        isSelected: Boolean = false,
        isVisibleToUser: Boolean = true,
        inCaptionSubtree: Boolean = false,
        inAuthorSubtree: Boolean = false,
        mediaPageIndex: Int = -1,
        top: Int = 0,
        bottom: Int = 100,
        left: Int = 0,
        right: Int = 100,
        depth: Int = 1,
    ) = UiNodeSnapshot(
        className = className,
        viewId = viewId,
        contentDesc = contentDesc,
        text = text,
        isScrollable = isScrollable,
        isSelected = isSelected,
        isVisibleToUser = isVisibleToUser,
        inCaptionSubtree = inCaptionSubtree,
        inAuthorSubtree = inAuthorSubtree,
        mediaPageIndex = mediaPageIndex,
        boundsTop = top,
        boundsBottom = bottom,
        boundsLeft = left,
        boundsRight = right,
        depth = depth,
    )
}
