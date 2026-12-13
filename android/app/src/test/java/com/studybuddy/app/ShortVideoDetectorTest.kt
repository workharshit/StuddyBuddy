package com.studybuddy.app

import com.studybuddy.app.data.prefs.StudyModeSnapshot
import com.studybuddy.app.filter.ShortVideoBlockConfig
import com.studybuddy.app.filter.ShortVideoDetector
import com.studybuddy.app.filter.ShortVideoPlatform
import com.studybuddy.app.filter.UiNodeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortVideoDetectorTest {
    private val allEnabled = ShortVideoBlockConfig(
        blockInstagramReels = true,
        blockYoutubeShorts = true,
        blockSnapchatSpotlight = true
    )

    @Test
    fun detectsInstagramReelsButAllowsDms() {
        val dmNodes = listOf(
            UiNodeSnapshot(viewId = "com.instagram.android:id/direct_thread_header", isVisible = true),
            UiNodeSnapshot(contentDesc = "Reels", isSelected = false, isVisible = true)
        )
        assertNull(ShortVideoDetector.detect("com.instagram.android", dmNodes, allEnabled))

        val reelsTabSelected = listOf(
            UiNodeSnapshot(viewId = "com.instagram.android:id/clips_tab", contentDesc = "Reels", isSelected = true)
        )
        assertEquals(
            ShortVideoPlatform.INSTAGRAM_REELS,
            ShortVideoDetector.detect("com.instagram.android", reelsTabSelected, allEnabled)
        )

        val reelsViewer = listOf(
            UiNodeSnapshot(viewId = "com.instagram.android:id/clips_viewer_view_pager")
        )
        assertEquals(
            ShortVideoPlatform.INSTAGRAM_REELS,
            ShortVideoDetector.detect("com.instagram.android", reelsViewer, allEnabled)
        )
    }

    @Test
    fun detectsYoutubeShortsButAllowsRegularLectures() {
        val regularVideo = listOf(
            UiNodeSnapshot(viewId = "com.google.android.youtube:id/watch_player", text = "Linear Algebra Lecture"),
            UiNodeSnapshot(contentDesc = "Shorts", isSelected = false)
        )
        assertNull(ShortVideoDetector.detect("com.google.android.youtube", regularVideo, allEnabled))

        val shortsPlayer = listOf(
            UiNodeSnapshot(viewId = "com.google.android.youtube:id/reel_watch_fragment_root")
        )
        assertEquals(
            ShortVideoPlatform.YOUTUBE_SHORTS,
            ShortVideoDetector.detect("com.google.android.youtube", shortsPlayer, allEnabled)
        )
    }

    @Test
    fun detectsSnapchatSpotlightWhenActive() {
        val spotlight = listOf(
            UiNodeSnapshot(viewId = "com.snapchat.android:id/spotlight_feed_container", isSelected = true)
        )
        assertEquals(
            ShortVideoPlatform.SNAPCHAT_SPOTLIGHT,
            ShortVideoDetector.detect("com.snapchat.android", spotlight, allEnabled)
        )
    }

    @Test
    fun detectsTabClicksImmediatelyAndHonorsTimedUnlocks() {
        val reelsTap = UiNodeSnapshot(contentDesc = "Reels, tab", isSelected = false)
        assertEquals(
            ShortVideoPlatform.INSTAGRAM_REELS,
            ShortVideoDetector.detectFromClick("com.instagram.android", reelsTap, allEnabled)
        )

        val shortsTap = UiNodeSnapshot(contentDesc = "Shorts", isSelected = false)
        assertEquals(
            ShortVideoPlatform.YOUTUBE_SHORTS,
            ShortVideoDetector.detectFromClick("com.google.android.youtube", shortsTap, allEnabled)
        )

        val snap = StudyModeSnapshot(
            tempUnlocks = mapOf("com.instagram.android" to 2_000_000L)
        )
        assertTrue(snap.isTemporarilyUnlocked("com.instagram.android", nowMs = 1_500_000L))
        assertFalse(snap.isTemporarilyUnlocked("com.instagram.android", nowMs = 2_000_001L))

        val checkedTab = listOf(
            UiNodeSnapshot(contentDesc = "Shorts", isChecked = true)
        )
        assertEquals(
            ShortVideoPlatform.YOUTUBE_SHORTS,
            ShortVideoDetector.detect("com.google.android.youtube", checkedTab, allEnabled)
        )

        val clickTree = listOf(
            UiNodeSnapshot(viewId = ""),
            UiNodeSnapshot(contentDesc = "Reels")
        )
        assertEquals(
            ShortVideoPlatform.INSTAGRAM_REELS,
            ShortVideoDetector.detectFromClick("com.instagram.android", clickTree, allEnabled)
        )
    }
}
