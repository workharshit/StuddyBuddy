package com.studybuddy.app.data.repo

import com.studybuddy.app.data.db.AllowedAppEntity
import com.studybuddy.app.data.db.AllowedContactEntity
import com.studybuddy.app.data.db.BlockedAppEntity
import com.studybuddy.app.data.db.ForwardedLogEntity
import com.studybuddy.app.data.db.StudyBuddyDatabase
import com.studybuddy.app.data.prefs.StudyPreferences

class StudyBuddyRepository(
    private val db: StudyBuddyDatabase,
    val prefs: StudyPreferences
) {
    val allowedContacts = db.allowedContactDao().observeAll()
    val allowedApps = db.allowedAppDao().observeAll()
    val blockedApps = db.blockedAppDao().observeAll()
    val forwardedLogs = db.forwardedLogDao().observeRecent()

    suspend fun seedDefaultsIfNeeded() {
        if (db.allowedAppDao().getAll().isEmpty()) {
            db.allowedAppDao().insertAllIgnore(
                listOf(
                    AllowedAppEntity("com.whatsapp", "WhatsApp", "whatsapp"),
                    AllowedAppEntity("com.whatsapp.w4b", "WhatsApp Business", "whatsapp"),
                    AllowedAppEntity("com.google.android.dialer", "Phone (Google)", "dialer"),
                    AllowedAppEntity("com.android.dialer", "Phone", "dialer"),
                    AllowedAppEntity("com.samsung.android.dialer", "Phone (Samsung)", "dialer"),
                    AllowedAppEntity("com.google.android.apps.messaging", "Messages (Google)", "sms"),
                    AllowedAppEntity("com.android.mms", "Messages", "sms"),
                    AllowedAppEntity("com.samsung.android.messaging", "Messages (Samsung)", "sms")
                )
            )
        }
        if (db.blockedAppDao().getAll().isEmpty()) {
            db.blockedAppDao().insertAllIgnore(
                listOf(
                    BlockedAppEntity("com.instagram.android", "Instagram"),
                    BlockedAppEntity("com.google.android.youtube", "YouTube"),
                    BlockedAppEntity("com.zhiliaoapp.musically", "TikTok"),
                    BlockedAppEntity("com.twitter.android", "X (Twitter)"),
                    BlockedAppEntity("com.reddit.frontpage", "Reddit")
                )
            )
        }
    }

    suspend fun upsertContact(contact: AllowedContactEntity) =
        db.allowedContactDao().upsert(contact)

    suspend fun removeContact(normalizedKey: String) =
        db.allowedContactDao().deleteByKey(normalizedKey)

    suspend fun getAllowedContactsSnapshot() = db.allowedContactDao().getAll()

    suspend fun addAllowedApp(app: AllowedAppEntity) = db.allowedAppDao().upsert(app)

    suspend fun removeAllowedApp(packageName: String) = db.allowedAppDao().delete(packageName)

    suspend fun getAllowedAppsSnapshot() = db.allowedAppDao().getAll()

    suspend fun addBlockedApp(app: BlockedAppEntity) = db.blockedAppDao().upsert(app)

    suspend fun removeBlockedApp(packageName: String) = db.blockedAppDao().delete(packageName)

    suspend fun getBlockedAppsSnapshot() = db.blockedAppDao().getAll()

    suspend fun logEvent(entry: ForwardedLogEntity) = db.forwardedLogDao().insert(entry)

    suspend fun clearLogs() = db.forwardedLogDao().clearAll()

    suspend fun recordCallAndCheckRepeatBypass(
        normalizedNumber: String,
        displayName: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val windowMs = 3 * 60 * 1000L
        db.callAttemptDao().pruneOlderThan(nowMs - windowMs * 4)
        val prior = db.callAttemptDao().findRecentForNumber(normalizedNumber, nowMs - windowMs)
        db.callAttemptDao().insert(
            com.studybuddy.app.data.db.CallAttemptEntity(
                normalizedNumber = normalizedNumber,
                displayName = displayName,
                timestamp = nowMs
            )
        )
        return prior.isNotEmpty()
    }
}
