package com.studybuddy.app.filter

import com.studybuddy.app.data.db.AllowedAppEntity
import com.studybuddy.app.data.db.AllowedContactEntity
import com.studybuddy.app.data.db.BlockedAppEntity

data class IncomingNotificationData(
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val sender: String,
    val timestamp: Long,
    val isGroupSummary: Boolean = false,
    val isOngoing: Boolean = false,
    val isCallNotification: Boolean = false,
    val isMissedCall: Boolean = false
)

sealed interface FilterDecision {
    data class Forward(
        val category: String,
        val urgent: Boolean,
        val urgentReason: String?
    ) : FilterDecision

    data object BlockAndDismiss : FilterDecision
    data object Ignore : FilterDecision
}

object NotificationFilter {
    private val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

    private val WHATSAPP_NOISE_TITLES = listOf(
        "whatsapp",
        "whatsapp business",
        "checking for new messages",
        "whatsapp web",
        "backup in progress",
        "restoring media"
    )

    private val WHATSAPP_NOISE_TEXTS = listOf(
        "checking for new messages",
        "whatsapp web is currently active",
        "tap for more info",
        "messages from"
    )

    fun evaluate(
        notif: IncomingNotificationData,
        allowedApps: List<AllowedAppEntity>,
        allowedContacts: List<AllowedContactEntity>,
        blockedApps: List<BlockedAppEntity>,
        studyModeActive: Boolean,
        autoDismissBlocked: Boolean,
        repeatCallerUrgent: Boolean
    ): FilterDecision {
        // 1) During Study Mode, auto-dismiss notifications from blocklisted apps
        if (studyModeActive && autoDismissBlocked &&
            blockedApps.any { it.packageName == notif.packageName }
        ) {
            return FilterDecision.BlockAndDismiss
        }

        // 2) Check repeat-caller bypass (even if caller/app isn't whitelisted)
        if ((notif.isCallNotification || notif.isMissedCall) && repeatCallerUrgent) {
            return FilterDecision.Forward(
                category = if (notif.isMissedCall) "missed_call" else "call",
                urgent = true,
                urgentReason = "Repeat caller (2x in 3m)"
            )
        }

        // 3) Check whether app is on the allowed apps list
        val allowedApp = allowedApps.find { it.packageName == notif.packageName }
            ?: return FilterDecision.Ignore

        val matchedContact = ContactMatcher.findMatch(
            allowedContacts = allowedContacts,
            title = notif.title,
            sender = notif.sender
        )

        // 4) WhatsApp & WhatsApp Business special rules
        if (notif.packageName in WHATSAPP_PACKAGES || allowedApp.category == "whatsapp") {
            if (notif.isGroupSummary) return FilterDecision.Ignore
            val lowerTitle = notif.title.trim().lowercase()
            val lowerText = notif.text.trim().lowercase()

            if (lowerTitle.isEmpty() && lowerText.isEmpty()) return FilterDecision.Ignore
            if (WHATSAPP_NOISE_TITLES.any { lowerTitle == it }) return FilterDecision.Ignore
            if (WHATSAPP_NOISE_TEXTS.any { lowerText.contains(it) }) return FilterDecision.Ignore
            if (Regex("^\\d+\\s+messages?\\s+from\\s+\\d+\\s+chats?$", RegexOption.IGNORE_CASE).matches(lowerText)) {
                return FilterDecision.Ignore
            }

            if (matchedContact != null) {
                val category = if (notif.isCallNotification || notif.isMissedCall) {
                    if (notif.isMissedCall) "missed_call" else "call"
                } else {
                    "whatsapp"
                }
                return FilterDecision.Forward(
                    category = category,
                    urgent = matchedContact.isVip,
                    urgentReason = if (matchedContact.isVip) "VIP Contact" else null
                )
            }
            return FilterDecision.Ignore
        }

        // 5) Calls (Dialer) & Missed Calls
        if (allowedApp.category == "dialer" || notif.isCallNotification || notif.isMissedCall) {
            if (matchedContact != null) {
                return FilterDecision.Forward(
                    category = if (notif.isMissedCall) "missed_call" else "call",
                    urgent = matchedContact.isVip || notif.isMissedCall,
                    urgentReason = when {
                        matchedContact.isVip -> "VIP Caller"
                        notif.isMissedCall -> "Missed Family Call"
                        else -> null
                    }
                )
            }
            return FilterDecision.Ignore
        }

        // 6) SMS & Other allowed apps -> require contact match
        if (matchedContact != null) {
            return FilterDecision.Forward(
                category = allowedApp.category,
                urgent = matchedContact.isVip,
                urgentReason = if (matchedContact.isVip) "VIP Contact" else null
            )
        }
        return FilterDecision.Ignore
    }
}
