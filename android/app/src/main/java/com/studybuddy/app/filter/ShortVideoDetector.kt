package com.studybuddy.app.filter

data class UiNodeSnapshot(
    val viewId: String = "",
    val text: String = "",
    val contentDesc: String = "",
    val stateDesc: String = "",
    val isSelected: Boolean = false,
    val isChecked: Boolean = false,
    val isVisible: Boolean = true
)

data class ShortVideoBlockConfig(
    val blockInstagramReels: Boolean = true,
    val blockYoutubeShorts: Boolean = true,
    val blockSnapchatSpotlight: Boolean = true
)

enum class ShortVideoPlatform(val label: String, val packageName: String) {
    INSTAGRAM_REELS("Instagram Reels", "com.instagram.android"),
    YOUTUBE_SHORTS("YouTube Shorts", "com.google.android.youtube"),
    SNAPCHAT_SPOTLIGHT("Snapchat Spotlight", "com.snapchat.android")
}

object ShortVideoDetector {
    val SUPPORTED_PACKAGES = setOf(
        "com.instagram.android",
        "com.google.android.youtube",
        "com.snapchat.android"
    )

    private val IG_PLAYER_IDS = listOf(
        "clips_viewer",
        "clips_video",
        "clips_ufi",
        "clips_author",
        "clips_swipe",
        "clips_item",
        "clips_overlay",
        "clips_media",
        "clips_progress",
        "reels_viewer",
        "reel_viewer_root"
    )

    private val YT_SHORTS_PLAYER_IDS = listOf(
        "reel_watch",
        "reel_player",
        "reel_recycler",
        "reel_progress",
        "shorts_player",
        "shorts_video",
        "shorts_pivot",
        "shorts_container",
        "shorts_overlay",
        "shorts_like",
        "shorts_dislike",
        "shorts_comment"
    )

    private val SNAP_SPOTLIGHT_IDS = listOf(
        "spotlight_feed",
        "spotlight_view",
        "spotlight_player",
        "spotlight_container",
        "spotlight_page",
        "spotlight_snap"
    )

    fun detectFromClick(
        packageName: String,
        clickedNodes: List<UiNodeSnapshot>,
        config: ShortVideoBlockConfig
    ): ShortVideoPlatform? {
        for (node in clickedNodes) {
            val hit = detectSingleClickNode(packageName, node, config)
            if (hit != null) return hit
        }
        return null
    }

    fun detectFromClick(
        packageName: String,
        clickedNode: UiNodeSnapshot,
        config: ShortVideoBlockConfig
    ): ShortVideoPlatform? = detectSingleClickNode(packageName, clickedNode, config)

    private fun detectSingleClickNode(
        packageName: String,
        clickedNode: UiNodeSnapshot,
        config: ShortVideoBlockConfig
    ): ShortVideoPlatform? {
        val id = clickedNode.viewId.lowercase()
        val desc = clickedNode.contentDesc.trim().lowercase()
        val txt = clickedNode.text.trim().lowercase()

        return when (packageName) {
            "com.instagram.android" -> {
                if (!config.blockInstagramReels) return null
                if (id.contains("clips_tab") || id.contains("reels_tab") ||
                    desc == "reels" || desc.startsWith("reels,") || desc.startsWith("reels ") || txt == "reels"
                ) {
                    ShortVideoPlatform.INSTAGRAM_REELS
                } else null
            }

            "com.google.android.youtube" -> {
                if (!config.blockYoutubeShorts) return null
                if (id.contains("shorts_tab") || id.contains("pivot_bar_shorts") ||
                    desc == "shorts" || desc.startsWith("shorts,") || desc.startsWith("shorts ") || txt == "shorts"
                ) {
                    ShortVideoPlatform.YOUTUBE_SHORTS
                } else null
            }

            "com.snapchat.android" -> {
                if (!config.blockSnapchatSpotlight) return null
                if (id.contains("spotlight") || desc == "spotlight" ||
                    desc.startsWith("spotlight,") || desc.startsWith("spotlight ") || txt == "spotlight"
                ) {
                    ShortVideoPlatform.SNAPCHAT_SPOTLIGHT
                } else null
            }

            else -> null
        }
    }

    private fun isNodeActiveTab(node: UiNodeSnapshot): Boolean {
        val state = node.stateDesc.trim().lowercase()
        val desc = node.contentDesc.trim().lowercase()
        return node.isSelected ||
            node.isChecked ||
            state.contains("selected") ||
            state.contains("checked") ||
            desc.contains("selected")
    }

    fun detect(
        packageName: String,
        nodes: List<UiNodeSnapshot>,
        config: ShortVideoBlockConfig
    ): ShortVideoPlatform? {
        val visibleNodes = nodes.filter { it.isVisible }
        if (visibleNodes.isEmpty()) return null

        return when (packageName) {
            "com.instagram.android" -> {
                if (!config.blockInstagramReels) return null
                val matched = visibleNodes.any { node ->
                    val id = node.viewId.lowercase()
                    val desc = node.contentDesc.trim().lowercase()
                    val txt = node.text.trim().lowercase()
                    IG_PLAYER_IDS.any { id.contains(it) } ||
                        (isNodeActiveTab(node) && (
                            id.contains("clips_tab") ||
                                id.contains("reels_tab") ||
                                desc == "reels" ||
                                desc.startsWith("reels,") ||
                                desc.startsWith("reels ") ||
                                txt == "reels"
                            ))
                }
                if (matched) ShortVideoPlatform.INSTAGRAM_REELS else null
            }

            "com.google.android.youtube" -> {
                if (!config.blockYoutubeShorts) return null
                val matched = visibleNodes.any { node ->
                    val id = node.viewId.lowercase()
                    val desc = node.contentDesc.trim().lowercase()
                    val txt = node.text.trim().lowercase()
                    YT_SHORTS_PLAYER_IDS.any { id.contains(it) } ||
                        (isNodeActiveTab(node) && (
                            desc == "shorts" ||
                                desc.startsWith("shorts,") ||
                                desc.startsWith("shorts ") ||
                                txt == "shorts" ||
                                id.contains("shorts_tab") ||
                                id.contains("pivot_bar_shorts")
                            ))
                }
                if (matched) ShortVideoPlatform.YOUTUBE_SHORTS else null
            }

            "com.snapchat.android" -> {
                if (!config.blockSnapchatSpotlight) return null
                val matched = visibleNodes.any { node ->
                    val id = node.viewId.lowercase()
                    val desc = node.contentDesc.trim().lowercase()
                    val txt = node.text.trim().lowercase()
                    SNAP_SPOTLIGHT_IDS.any { id.contains(it) } ||
                        (isNodeActiveTab(node) && (
                            id.contains("spotlight") ||
                                desc == "spotlight" ||
                                desc.startsWith("spotlight,") ||
                                desc.startsWith("spotlight ") ||
                                txt == "spotlight"
                            ))
                }
                if (matched) ShortVideoPlatform.SNAPCHAT_SPOTLIGHT else null
            }

            else -> null
        }
    }
}
