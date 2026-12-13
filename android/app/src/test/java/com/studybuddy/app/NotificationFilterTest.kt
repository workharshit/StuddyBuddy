package com.studybuddy.app

import com.studybuddy.app.data.db.AllowedAppEntity
import com.studybuddy.app.data.db.AllowedContactEntity
import com.studybuddy.app.data.db.BlockedAppEntity
import com.studybuddy.app.filter.FilterDecision
import com.studybuddy.app.filter.IncomingNotificationData
import com.studybuddy.app.filter.NotificationFilter
import com.studybuddy.app.filter.RepeatCallerTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFilterTest {
    private val allowedApps = listOf(
        AllowedAppEntity("com.whatsapp", "WhatsApp", "whatsapp"),
        AllowedAppEntity("com.google.android.dialer", "Phone", "dialer")
    )
    private val allowedContacts = listOf(
        AllowedContactEntity("num:9876543210", "Mom", "+91 98765 43210", isVip = true),
        AllowedContactEntity("name:family group", "Family Group", "", isVip = false)
    )
    private val blockedApps = listOf(
        BlockedAppEntity("com.instagram.android", "Instagram")
    )

    @Test
    fun forwardsWhitelistedVipWhatsAppAndIgnoresNoise() {
        val vipMsg = IncomingNotificationData(
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            title = "Mom",
            text = "Did you eat dinner?",
            sender = "Mom",
            timestamp = 1000L
        )
        val decision = NotificationFilter.evaluate(
            vipMsg, allowedApps, allowedContacts, blockedApps,
            studyModeActive = true, autoDismissBlocked = true, repeatCallerUrgent = false
        )
        assertTrue(decision is FilterDecision.Forward)
        assertTrue((decision as FilterDecision.Forward).urgent)

        val checkingNoise = vipMsg.copy(title = "WhatsApp", text = "Checking for new messages")
        assertEquals(
            FilterDecision.Ignore,
            NotificationFilter.evaluate(
                checkingNoise, allowedApps, allowedContacts, blockedApps,
                studyModeActive = true, autoDismissBlocked = true, repeatCallerUrgent = false
            )
        )

        val summaryNoise = vipMsg.copy(isGroupSummary = true, text = "5 messages from 2 chats")
        assertEquals(
            FilterDecision.Ignore,
            NotificationFilter.evaluate(
                summaryNoise, allowedApps, allowedContacts, blockedApps,
                studyModeActive = true, autoDismissBlocked = true, repeatCallerUrgent = false
            )
        )

        val nonFamilyMsg = vipMsg.copy(title = "Random Promo", sender = "Random Promo")
        assertEquals(
            FilterDecision.Ignore,
            NotificationFilter.evaluate(
                nonFamilyMsg, allowedApps, allowedContacts, blockedApps,
                studyModeActive = true, autoDismissBlocked = true, repeatCallerUrgent = false
            )
        )
    }

    @Test
    fun autoDismissesBlocklistedAppOnlyDuringStudyMode() {
        val ig = IncomingNotificationData(
            packageName = "com.instagram.android",
            appName = "Instagram",
            title = "reel_bot",
            text = "liked your photo",
            sender = "reel_bot",
            timestamp = 1000L
        )
        assertEquals(
            FilterDecision.BlockAndDismiss,
            NotificationFilter.evaluate(
                ig, allowedApps, allowedContacts, blockedApps,
                studyModeActive = true, autoDismissBlocked = true, repeatCallerUrgent = false
            )
        )
        assertEquals(
            FilterDecision.Ignore,
            NotificationFilter.evaluate(
                ig, allowedApps, allowedContacts, blockedApps,
                studyModeActive = false, autoDismissBlocked = true, repeatCallerUrgent = false
            )
        )
    }

    @Test
    fun triggersRepeatCallerBypassWithinThreeMinutes() {
        val tracker = RepeatCallerTracker(windowMs = 180_000L)
        assertFalse(tracker.recordAndCheckUrgent("+1 555-123-4567", nowMs = 10_000L))
        // Second call 90 seconds later -> urgent!
        assertTrue(tracker.recordAndCheckUrgent("5551234567", nowMs = 100_000L))

        val unknownCaller = IncomingNotificationData(
            packageName = "com.google.android.dialer",
            appName = "Phone",
            title = "+1 555-123-4567",
            text = "Incoming call",
            sender = "+1 555-123-4567",
            timestamp = 100_000L,
            isCallNotification = true
        )
        val decision = NotificationFilter.evaluate(
            unknownCaller, allowedApps, allowedContacts, blockedApps,
            studyModeActive = true, autoDismissBlocked = true, repeatCallerUrgent = true
        )
        assertTrue(decision is FilterDecision.Forward)
        assertTrue((decision as FilterDecision.Forward).urgent)
    }
}
