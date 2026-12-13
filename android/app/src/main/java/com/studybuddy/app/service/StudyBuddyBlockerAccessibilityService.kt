package com.studybuddy.app.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.studybuddy.app.StudyBuddyApp
import com.studybuddy.app.data.db.ForwardedLogEntity
import com.studybuddy.app.filter.ShortVideoBlockConfig
import com.studybuddy.app.filter.ShortVideoDetector
import com.studybuddy.app.filter.ShortVideoPlatform
import com.studybuddy.app.filter.UiNodeSnapshot
import com.studybuddy.app.ui.FocusBlockOverlayActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class StudyBuddyBlockerAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lastBlockedLaunchAt = 0L
    private var lastShortScanAt = 0L
    private var lastShortBounceAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val app = applicationContext as? StudyBuddyApp ?: return

        // 1) Full-app blocklist check on window state changes
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            scope.launch {
                val snap = app.repository.prefs.getSnapshot()
                val shouldBlockApps = (snap.active && snap.blockAppOverlay) || snap.pcAppLockEnabled
                if (shouldBlockApps && !snap.isTemporarilyUnlocked(pkg)) {
                    val blocked = app.repository.getBlockedAppsSnapshot().any { it.packageName == pkg }
                    if (blocked) {
                        val now = System.currentTimeMillis()
                        if (now - lastBlockedLaunchAt >= 1_200L) {
                            lastBlockedLaunchAt = now
                            app.studyController.onNotificationBlocked()
                            val rem = if (snap.active) app.studyController.computeRemainingMinutes(snap) else 1
                            FocusBlockOverlayActivity.launch(this@StudyBuddyBlockerAccessibilityService, pkg, rem)
                        }
                        return@launch
                    }
                }
            }
        }

        // 2) Short-video feed/tab blocker (Instagram Reels, YouTube Shorts, Snapchat Spotlight)
        if (pkg !in ShortVideoDetector.SUPPORTED_PACKAGES) return

        val clickedNodes: List<UiNodeSnapshot> = if (
            event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED
        ) {
            val src = event.source
            if (src != null) {
                val collected = collectNodeSnapshots(src, maxNodes = 20)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    src.recycle()
                }
                collected
            } else {
                // Fallback to event text / contentDescription when source node is null
                val eventText = event.text.joinToString(" ") { it?.toString().orEmpty() }.trim()
                val eventDesc = event.contentDescription?.toString().orEmpty().trim()
                if (eventText.isNotEmpty() || eventDesc.isNotEmpty()) {
                    listOf(UiNodeSnapshot(text = eventText, contentDesc = eventDesc, isSelected = true))
                } else emptyList()
            }
        } else emptyList()

        val now = System.currentTimeMillis()
        if (clickedNodes.isEmpty() && now - lastShortScanAt < 150L) return
        lastShortScanAt = now

        val root = rootInActiveWindow
        val nodes = if (root != null) collectNodeSnapshots(root, maxNodes = 450) else emptyList()

        scope.launch {
            val snap = app.repository.prefs.getSnapshot()
            val shouldGuard = snap.active || snap.shortFormAlwaysOn
            if (!shouldGuard) return@launch
            if (snap.isTemporarilyUnlocked(pkg)) return@launch

            val config = ShortVideoBlockConfig(
                blockInstagramReels = snap.blockInstagramReels,
                blockYoutubeShorts = snap.blockYoutubeShorts,
                blockSnapchatSpotlight = snap.blockSnapchatSpotlight
            )
            val matched = (if (clickedNodes.isNotEmpty()) {
                ShortVideoDetector.detectFromClick(pkg, clickedNodes, config)
            } else null)
                ?: ShortVideoDetector.detect(pkg, nodes, config)
                ?: return@launch

            val hitNow = System.currentTimeMillis()
            if (hitNow - lastShortBounceAt < 750L) return@launch
            lastShortBounceAt = hitNow

            triggerShortVideoBlock(app, pkg, matched, config, snap.active)
        }
    }

    private suspend fun triggerShortVideoBlock(
        app: StudyBuddyApp,
        pkg: String,
        matched: ShortVideoPlatform,
        config: ShortVideoBlockConfig,
        studyActive: Boolean
    ) {
        app.studyController.onNotificationBlocked()
        app.repository.logEvent(
            ForwardedLogEntity(
                packageName = pkg,
                appName = matched.label,
                title = "${matched.label} Blocked",
                text = "Blocked short-video feed automatically",
                sender = matched.label,
                category = "blocked",
                timestamp = System.currentTimeMillis(),
                urgent = false,
                urgentReason = "Short-Video Blocker",
                status = "BLOCKED"
            )
        )

        val rem = if (studyActive) {
            app.studyController.computeRemainingMinutes(app.repository.prefs.getSnapshot())
        } else 1

        mainHandler.post {
            performGlobalAction(GLOBAL_ACTION_BACK)
            Toast.makeText(
                this@StudyBuddyBlockerAccessibilityService,
                "${matched.label} blocked",
                Toast.LENGTH_SHORT
            ).show()

            // Verify 320ms later: if BACK did not exit the Reels/Shorts/Spotlight view, cover with Focus overlay
            mainHandler.postDelayed({
                val checkRoot = rootInActiveWindow ?: return@postDelayed
                val checkPkg = checkRoot.packageName?.toString().orEmpty()
                if (checkPkg == pkg) {
                    val stillInShortFeed = ShortVideoDetector.detect(
                        checkPkg,
                        collectNodeSnapshots(checkRoot, maxNodes = 450),
                        config
                    ) != null
                    if (stillInShortFeed) {
                        FocusBlockOverlayActivity.launch(
                            this@StudyBuddyBlockerAccessibilityService,
                            matched.label,
                            rem
                        )
                    }
                }
            }, 320L)
        }
    }

    override fun onInterrupt() = Unit

    private fun collectNodeSnapshots(root: AccessibilityNodeInfo, maxNodes: Int): List<UiNodeSnapshot> {
        val result = ArrayList<UiNodeSnapshot>(minOf(maxNodes, 128))
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0

        while (queue.isNotEmpty() && visited < maxNodes) {
            val node = queue.removeFirst()
            visited++
            val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                node.stateDescription?.toString().orEmpty()
            } else ""
            result.add(
                UiNodeSnapshot(
                    viewId = node.viewIdResourceName.orEmpty(),
                    text = node.text?.toString().orEmpty(),
                    contentDesc = node.contentDescription?.toString().orEmpty(),
                    stateDesc = stateDesc,
                    isSelected = node.isSelected,
                    isChecked = node.isChecked,
                    isVisible = node.isVisibleToUser
                )
            )
            val count = node.childCount
            for (i in 0 until count) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
            if (node !== root && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }
        return result
    }
}
