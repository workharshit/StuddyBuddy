package com.studybuddy.app.service

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.studybuddy.app.data.db.BlockedAppEntity
import com.studybuddy.app.data.prefs.StudyModeSnapshot
import com.studybuddy.app.data.prefs.StudyProfileConfig
import com.studybuddy.app.data.prefs.StudyScheduleConfig
import com.studybuddy.app.data.repo.StudyBuddyRepository
import com.studybuddy.app.protocol.P2PClient
import com.studybuddy.app.protocol.PhoneAppRulePayload
import com.studybuddy.app.protocol.PhoneControlStatePayload
import com.studybuddy.app.protocol.ShortVideoRulesPayload
import com.studybuddy.app.protocol.StudyStatePayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.ceil
import kotlin.math.max

class StudyModeController(
    private val context: Context,
    private val repository: StudyBuddyRepository,
    private val p2pClient: P2PClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var timerJob: Job? = null

    suspend fun startSession(profileId: String, customMinutes: Int? = null) {
        val snap = repository.prefs.getSnapshot()
        val profile = snap.profiles.find { it.id == profileId } ?: snap.profiles.first()
        val mins = (customMinutes ?: profile.durationMinutes).coerceIn(1, 480)
        val now = System.currentTimeMillis()
        val endsAt = now + mins * 60_000L

        val prevFilter = if (notificationManager.isNotificationPolicyAccessGranted) {
            notificationManager.currentInterruptionFilter
        } else {
            -1
        }

        if (profile.autoDnd && notificationManager.isNotificationPolicyAccessGranted) {
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        }

        repository.prefs.setSessionActive(
            active = true,
            profile = profile,
            startedAt = now,
            endsAt = endsAt,
            prevFilter = prevFilter
        )

        startCountdownTimer(endsAt)
        syncStateToPc()
    }

    suspend fun stopSession() {
        timerJob?.cancel()
        val snap = repository.prefs.getSnapshot()
        val profile = snap.profiles.find { it.id == snap.profileId } ?: snap.profiles.first()

        if (snap.autoDnd &&
            snap.previousInterruptionFilter != -1 &&
            notificationManager.isNotificationPolicyAccessGranted
        ) {
            notificationManager.setInterruptionFilter(snap.previousInterruptionFilter)
        }

        repository.prefs.setSessionActive(
            active = false,
            profile = profile,
            startedAt = null,
            endsAt = null,
            prevFilter = -1
        )
        syncStateToPc()
    }

    suspend fun restoreOrExpireSessionOnStartup() {
        val snap = repository.prefs.getSnapshot()
        if (!snap.active || snap.endsAt == null) return
        if (System.currentTimeMillis() >= snap.endsAt) {
            stopSession()
        } else {
            startCountdownTimer(snap.endsAt)
        }
    }

    suspend fun applyRemoteState(remote: StudyStatePayload) {
        val snap = repository.prefs.getSnapshot()
        if (remote.active && !snap.active) {
            startSession(remote.profileId, max(1, remote.remainingMinutes))
        } else if (!remote.active && snap.active) {
            stopSession()
        }
    }

    suspend fun onNotificationBlocked() {
        repository.prefs.incrementBlockedCount()
        syncStateToPc()
    }

    suspend fun syncStateToPc() {
        val snap = repository.prefs.getSnapshot()
        val remMins = computeRemainingMinutes(snap)
        p2pClient.sendStudyState(
            StudyStatePayload(
                active = snap.active,
                profileId = snap.profileId,
                profileName = snap.profileName,
                startedAt = snap.startedAt,
                endsAt = snap.endsAt,
                remainingMinutes = remMins,
                blockedCountPhone = snap.blockedCount,
                blockedCountPc = 0,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun syncPhoneControlToPc() {
        val snap = repository.prefs.getSnapshot()
        val blockedList = repository.getBlockedAppsSnapshot()
        val blockedMap = blockedList.associateBy { it.packageName }

        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val installed = pm.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                pkg to info.loadLabel(pm).toString()
            }
            .distinctBy { it.first }
            .toMap()

        val allPkgs = (blockedMap.keys + installed.keys).distinct()
        val now = System.currentTimeMillis()
        val rules = allPkgs.map { pkg ->
            val name = blockedMap[pkg]?.appName ?: installed[pkg] ?: pkg
            val unlockUntil = snap.tempUnlocks[pkg]?.takeIf { it > now }
            PhoneAppRulePayload(
                packageName = pkg,
                appName = name,
                blocked = pkg in blockedMap,
                tempUnlockUntil = unlockUntil
            )
        }.sortedWith(compareByDescending<PhoneAppRulePayload> { it.blocked }.thenBy { it.appName.lowercase() })

        p2pClient.sendPhoneControlState(
            PhoneControlStatePayload(
                apps = rules,
                shortVideo = ShortVideoRulesPayload(
                    blockInstagramReels = snap.blockInstagramReels,
                    blockYoutubeShorts = snap.blockYoutubeShorts,
                    blockSnapchatSpotlight = snap.blockSnapchatSpotlight,
                    shortFormAlwaysOn = snap.shortFormAlwaysOn
                ),
                updatedAt = now
            )
        )
    }

    suspend fun applyRemoteShortVideoRules(rules: ShortVideoRulesPayload) {
        repository.prefs.updateSettings(
            blockInstagramReels = rules.blockInstagramReels,
            blockYoutubeShorts = rules.blockYoutubeShorts,
            blockSnapchatSpotlight = rules.blockSnapchatSpotlight,
            shortFormAlwaysOn = rules.shortFormAlwaysOn
        )
        syncPhoneControlToPc()
    }

    suspend fun applyRemoteAppBlocked(packageName: String, appName: String, blocked: Boolean) {
        if (blocked) {
            repository.addBlockedApp(BlockedAppEntity(packageName, appName))
            repository.prefs.setTempAppUnlock(packageName, null)
            repository.prefs.updateSettings(pcAppLockEnabled = true)
        } else {
            repository.removeBlockedApp(packageName)
            repository.prefs.setTempAppUnlock(packageName, null)
        }
        syncPhoneControlToPc()
    }

    suspend fun applyRemoteTempUnlock(packageName: String, durationMinutes: Int) {
        val existing = repository.getBlockedAppsSnapshot().find { it.packageName == packageName }
        if (existing == null) {
            val label = runCatching {
                val ai = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(ai).toString()
            }.getOrDefault(packageName)
            repository.addBlockedApp(BlockedAppEntity(packageName, label))
        }
        // Enable enforcement so when the timed unlock expires, the app locks immediately
        repository.prefs.updateSettings(pcAppLockEnabled = true)

        if (durationMinutes <= 0) {
            repository.prefs.setTempAppUnlock(packageName, null)
        } else {
            val expiresAt = System.currentTimeMillis() + durationMinutes.coerceIn(1, 240) * 60_000L
            repository.prefs.setTempAppUnlock(packageName, expiresAt)
        }
        syncPhoneControlToPc()
    }

    fun computeRemainingMinutes(snap: StudyModeSnapshot): Int {
        if (!snap.active || snap.endsAt == null) return 0
        val diff = snap.endsAt - System.currentTimeMillis()
        if (diff <= 0L) return 0
        return max(1, ceil(diff / 60_000.0).toInt())
    }

    suspend fun rescheduleDailyAlarms() {
        val snap = repository.prefs.getSnapshot()
        scheduleAlarmForConfig(snap.schedule)
    }

    fun scheduleAlarmForConfig(schedule: StudyScheduleConfig) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val startIntent = Intent(context, StudyScheduleReceiver::class.java).apply {
            action = StudyScheduleReceiver.ACTION_START_SCHEDULED
            putExtra(StudyScheduleReceiver.EXTRA_PROFILE_ID, schedule.profileId)
        }
        val startPi = PendingIntent.getBroadcast(
            context,
            401,
            startIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(context, StudyScheduleReceiver::class.java).apply {
            action = StudyScheduleReceiver.ACTION_END_SCHEDULED
        }
        val endPi = PendingIntent.getBroadcast(
            context,
            402,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        alarmManager.cancel(startPi)
        alarmManager.cancel(endPi)
        if (!schedule.enabled || schedule.daysOfWeek.isEmpty()) return

        val nextStart = nextTriggerMillis(schedule.daysOfWeek, schedule.startHour, schedule.startMinute)
        val nextEnd = nextTriggerMillis(schedule.daysOfWeek, schedule.endHour, schedule.endMinute)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextStart, startPi)
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextEnd, endPi)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextStart, startPi)
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextEnd, endPi)
        }
    }

    private fun startCountdownTimer(endsAt: Long) {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                val remaining = endsAt - System.currentTimeMillis()
                if (remaining <= 0L) {
                    stopSession()
                    break
                }
                delay(minOf(remaining, 15_000L))
            }
        }
    }

    private fun nextTriggerMillis(daysOfWeek: List<Int>, hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        for (offset in 0..7) {
            val candidate = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, offset)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (candidate.get(Calendar.DAY_OF_WEEK) in daysOfWeek &&
                candidate.timeInMillis > now.timeInMillis
            ) {
                return candidate.timeInMillis
            }
        }
        return now.timeInMillis + 24 * 60 * 60_000L
    }
}
