package com.studybuddy.app.service

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.studybuddy.app.StudyBuddyApp
import com.studybuddy.app.data.db.ForwardedLogEntity
import com.studybuddy.app.filter.FilterDecision
import com.studybuddy.app.filter.IncomingNotificationData
import com.studybuddy.app.filter.NotificationFilter
import com.studybuddy.app.protocol.ForwardedNotificationPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

class StudyBuddyNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return

        val app = applicationContext as? StudyBuddyApp ?: return
        val notif = sbn.notification ?: return
        val extras = notif.extras

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val plainText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
        val text = (bigText ?: plainText).ifBlank { subText }

        val isGroupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isOngoing = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val lowerCombined = "$title $text".lowercase()
        val isCall = notif.category == Notification.CATEGORY_CALL ||
            lowerCombined.contains("incoming call") ||
            lowerCombined.contains("calling")
        val isMissedCall = notif.category == Notification.CATEGORY_MISSED_CALL ||
            lowerCombined.contains("missed call")

        val sender = convTitle.ifBlank { title }
        val appLabel = resolveAppName(sbn.packageName)

        val incoming = IncomingNotificationData(
            packageName = sbn.packageName,
            appName = appLabel,
            title = title,
            text = text,
            sender = sender,
            timestamp = sbn.postTime,
            isGroupSummary = isGroupSummary,
            isOngoing = isOngoing,
            isCallNotification = isCall,
            isMissedCall = isMissedCall
        )

        scope.launch {
            val allowedApps = app.repository.getAllowedAppsSnapshot()
            val allowedContacts = app.repository.getAllowedContactsSnapshot()
            val blockedApps = app.repository.getBlockedAppsSnapshot()
            val studySnap = app.repository.prefs.getSnapshot()

            val repeatUrgent = if ((isCall || isMissedCall) &&
                !isMissedCall &&
                studySnap.repeatCallerBypassEnabled &&
                sender.isNotBlank()
            ) {
                app.repeatCallerTracker.recordAndCheckUrgent(sender, sbn.postTime)
            } else {
                false
            }

            when (
                val decision = NotificationFilter.evaluate(
                    notif = incoming,
                    allowedApps = allowedApps,
                    allowedContacts = allowedContacts,
                    blockedApps = blockedApps,
                    studyModeActive = studySnap.active,
                    autoDismissBlocked = studySnap.autoDismissBlocked,
                    repeatCallerUrgent = repeatUrgent
                )
            ) {
                is FilterDecision.BlockAndDismiss -> {
                    runCatching { cancelNotification(sbn.key) }
                    app.studyController.onNotificationBlocked()
                    app.repository.logEvent(
                        ForwardedLogEntity(
                            packageName = incoming.packageName,
                            appName = incoming.appName,
                            title = incoming.title,
                            text = incoming.text,
                            sender = incoming.sender,
                            category = "blocked",
                            timestamp = incoming.timestamp,
                            urgent = false,
                            urgentReason = "Blocked during Study Mode",
                            status = "BLOCKED"
                        )
                    )
                }

                is FilterDecision.Forward -> {
                    val payload = ForwardedNotificationPayload(
                        id = UUID.randomUUID().toString(),
                        packageName = incoming.packageName,
                        appName = incoming.appName,
                        title = incoming.title,
                        text = incoming.text,
                        sender = incoming.sender,
                        category = decision.category,
                        timestamp = incoming.timestamp,
                        urgent = decision.urgent,
                        urgentReason = decision.urgentReason
                    )
                    app.p2pClient.sendNotification(payload)
                    app.repository.logEvent(
                        ForwardedLogEntity(
                            packageName = payload.packageName,
                            appName = payload.appName,
                            title = payload.title,
                            text = payload.text,
                            sender = payload.sender,
                            category = payload.category,
                            timestamp = payload.timestamp,
                            urgent = payload.urgent,
                            urgentReason = payload.urgentReason,
                            status = "FORWARDED"
                        )
                    )
                }

                FilterDecision.Ignore -> Unit
            }
        }
    }

    private fun resolveAppName(pkg: String): String {
        return runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
    }
}
