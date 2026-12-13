package com.studybuddy.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "studybuddy_prefs")

@Serializable
data class StudyProfileConfig(
    val id: String,
    val name: String,
    val durationMinutes: Int,
    val autoDnd: Boolean,
    val autoDismissBlocked: Boolean,
    val blockAppOverlay: Boolean,
    val grayscaleReminder: Boolean
)

@Serializable
data class StudyScheduleConfig(
    val id: String = "weekday_evening",
    val label: String = "Weekdays 6:00 PM - 9:00 PM",
    val enabled: Boolean = false,
    val profileId: String = "normal",
    val daysOfWeek: List<Int> = listOf(2, 3, 4, 5, 6), // Calendar.MONDAY..FRIDAY
    val startHour: Int = 18,
    val startMinute: Int = 0,
    val endHour: Int = 21,
    val endMinute: Int = 0
)

data class StudyModeSnapshot(
    val active: Boolean = false,
    val profileId: String = "normal",
    val profileName: String = "Normal Study",
    val startedAt: Long? = null,
    val endsAt: Long? = null,
    val blockedCount: Int = 0,
    val previousInterruptionFilter: Int = -1,
    val autoDnd: Boolean = true,
    val autoDismissBlocked: Boolean = true,
    val blockAppOverlay: Boolean = true,
    val grayscaleReminder: Boolean = false,
    val repeatCallerBypassEnabled: Boolean = true,
    val blockInstagramReels: Boolean = true,
    val blockYoutubeShorts: Boolean = true,
    val blockSnapchatSpotlight: Boolean = true,
    val shortFormAlwaysOn: Boolean = true,
    val pcAppLockEnabled: Boolean = false,
    val tempUnlocks: Map<String, Long> = emptyMap(),
    val profiles: List<StudyProfileConfig> = defaultProfiles(),
    val schedule: StudyScheduleConfig = StudyScheduleConfig()
) {
    fun isTemporarilyUnlocked(packageName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = tempUnlocks[packageName] ?: return false
        return until > nowMs
    }
}

fun defaultProfiles(): List<StudyProfileConfig> = listOf(
    StudyProfileConfig(
        id = "exam",
        name = "Exam Mode",
        durationMinutes = 90,
        autoDnd = true,
        autoDismissBlocked = true,
        blockAppOverlay = true,
        grayscaleReminder = true
    ),
    StudyProfileConfig(
        id = "normal",
        name = "Normal Study",
        durationMinutes = 50,
        autoDnd = true,
        autoDismissBlocked = true,
        blockAppOverlay = true,
        grayscaleReminder = false
    ),
    StudyProfileConfig(
        id = "weekend",
        name = "Weekend Light",
        durationMinutes = 45,
        autoDnd = false,
        autoDismissBlocked = true,
        blockAppOverlay = false,
        grayscaleReminder = false
    )
)

class StudyPreferences(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val ACTIVE = booleanPreferencesKey("study_active")
        val PROFILE_ID = stringPreferencesKey("study_profile_id")
        val PROFILE_NAME = stringPreferencesKey("study_profile_name")
        val STARTED_AT = longPreferencesKey("study_started_at")
        val ENDS_AT = longPreferencesKey("study_ends_at")
        val BLOCKED_COUNT = intPreferencesKey("study_blocked_count")
        val PREV_DND_FILTER = intPreferencesKey("prev_dnd_filter")
        val AUTO_DND = booleanPreferencesKey("auto_dnd")
        val AUTO_DISMISS = booleanPreferencesKey("auto_dismiss")
        val BLOCK_OVERLAY = booleanPreferencesKey("block_overlay")
        val GRAYSCALE_REMINDER = booleanPreferencesKey("grayscale_reminder")
        val REPEAT_CALLER_BYPASS = booleanPreferencesKey("repeat_caller_bypass")
        val BLOCK_IG_REELS = booleanPreferencesKey("block_ig_reels")
        val BLOCK_YT_SHORTS = booleanPreferencesKey("block_yt_shorts")
        val BLOCK_SNAP_SPOTLIGHT = booleanPreferencesKey("block_snap_spotlight")
        val SHORT_FORM_ALWAYS_ON = booleanPreferencesKey("short_form_always_on")
        val PC_APP_LOCK_ENABLED = booleanPreferencesKey("pc_app_lock_enabled")
        val TEMP_UNLOCKS_JSON = stringPreferencesKey("temp_unlocks_json")
        val PROFILES_JSON = stringPreferencesKey("profiles_json")
        val SCHEDULE_JSON = stringPreferencesKey("schedule_json")
    }

    val snapshotFlow: Flow<StudyModeSnapshot> = context.dataStore.data.map { prefs ->
        val profiles = prefs[Keys.PROFILES_JSON]?.let {
            runCatching { json.decodeFromString<List<StudyProfileConfig>>(it) }.getOrNull()
        } ?: defaultProfiles()
        val schedule = prefs[Keys.SCHEDULE_JSON]?.let {
            runCatching { json.decodeFromString<StudyScheduleConfig>(it) }.getOrNull()
        } ?: StudyScheduleConfig()
        val tempUnlocks = prefs[Keys.TEMP_UNLOCKS_JSON]?.let {
            runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull()
        } ?: emptyMap()

        StudyModeSnapshot(
            active = prefs[Keys.ACTIVE] ?: false,
            profileId = prefs[Keys.PROFILE_ID] ?: "normal",
            profileName = prefs[Keys.PROFILE_NAME] ?: "Normal Study",
            startedAt = prefs[Keys.STARTED_AT]?.takeIf { it > 0L },
            endsAt = prefs[Keys.ENDS_AT]?.takeIf { it > 0L },
            blockedCount = prefs[Keys.BLOCKED_COUNT] ?: 0,
            previousInterruptionFilter = prefs[Keys.PREV_DND_FILTER] ?: -1,
            autoDnd = prefs[Keys.AUTO_DND] ?: true,
            autoDismissBlocked = prefs[Keys.AUTO_DISMISS] ?: true,
            blockAppOverlay = prefs[Keys.BLOCK_OVERLAY] ?: true,
            grayscaleReminder = prefs[Keys.GRAYSCALE_REMINDER] ?: false,
            repeatCallerBypassEnabled = prefs[Keys.REPEAT_CALLER_BYPASS] ?: true,
            blockInstagramReels = prefs[Keys.BLOCK_IG_REELS] ?: true,
            blockYoutubeShorts = prefs[Keys.BLOCK_YT_SHORTS] ?: true,
            blockSnapchatSpotlight = prefs[Keys.BLOCK_SNAP_SPOTLIGHT] ?: true,
            shortFormAlwaysOn = prefs[Keys.SHORT_FORM_ALWAYS_ON] ?: true,
            pcAppLockEnabled = prefs[Keys.PC_APP_LOCK_ENABLED] ?: false,
            tempUnlocks = tempUnlocks,
            profiles = profiles,
            schedule = schedule
        )
    }

    suspend fun getSnapshot(): StudyModeSnapshot = snapshotFlow.first()

    suspend fun setSessionActive(
        active: Boolean,
        profile: StudyProfileConfig,
        startedAt: Long?,
        endsAt: Long?,
        prevFilter: Int
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE] = active
            prefs[Keys.PROFILE_ID] = profile.id
            prefs[Keys.PROFILE_NAME] = profile.name
            prefs[Keys.STARTED_AT] = startedAt ?: 0L
            prefs[Keys.ENDS_AT] = endsAt ?: 0L
            if (active) {
                prefs[Keys.BLOCKED_COUNT] = 0
                prefs[Keys.PREV_DND_FILTER] = prevFilter
                prefs[Keys.AUTO_DND] = profile.autoDnd
                prefs[Keys.AUTO_DISMISS] = profile.autoDismissBlocked
                prefs[Keys.BLOCK_OVERLAY] = profile.blockAppOverlay
                prefs[Keys.GRAYSCALE_REMINDER] = profile.grayscaleReminder
            }
        }
    }

    suspend fun incrementBlockedCount(): Int {
        var next = 0
        context.dataStore.edit { prefs ->
            next = (prefs[Keys.BLOCKED_COUNT] ?: 0) + 1
            prefs[Keys.BLOCKED_COUNT] = next
        }
        return next
    }

    suspend fun updateSettings(
        autoDnd: Boolean? = null,
        autoDismissBlocked: Boolean? = null,
        blockAppOverlay: Boolean? = null,
        grayscaleReminder: Boolean? = null,
        repeatCallerBypassEnabled: Boolean? = null,
        blockInstagramReels: Boolean? = null,
        blockYoutubeShorts: Boolean? = null,
        blockSnapchatSpotlight: Boolean? = null,
        shortFormAlwaysOn: Boolean? = null,
        pcAppLockEnabled: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            autoDnd?.let { prefs[Keys.AUTO_DND] = it }
            autoDismissBlocked?.let { prefs[Keys.AUTO_DISMISS] = it }
            blockAppOverlay?.let { prefs[Keys.BLOCK_OVERLAY] = it }
            grayscaleReminder?.let { prefs[Keys.GRAYSCALE_REMINDER] = it }
            repeatCallerBypassEnabled?.let { prefs[Keys.REPEAT_CALLER_BYPASS] = it }
            blockInstagramReels?.let { prefs[Keys.BLOCK_IG_REELS] = it }
            blockYoutubeShorts?.let { prefs[Keys.BLOCK_YT_SHORTS] = it }
            blockSnapchatSpotlight?.let { prefs[Keys.BLOCK_SNAP_SPOTLIGHT] = it }
            shortFormAlwaysOn?.let { prefs[Keys.SHORT_FORM_ALWAYS_ON] = it }
            pcAppLockEnabled?.let { prefs[Keys.PC_APP_LOCK_ENABLED] = it }
        }
    }

    suspend fun setTempAppUnlock(packageName: String, expiresAtMs: Long?) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.TEMP_UNLOCKS_JSON]?.let {
                runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull()
            }?.toMutableMap() ?: mutableMapOf()
            if (expiresAtMs == null || expiresAtMs <= System.currentTimeMillis()) {
                current.remove(packageName)
            } else {
                current[packageName] = expiresAtMs
            }
            prefs[Keys.TEMP_UNLOCKS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun pruneExpiredTempUnlocks(nowMs: Long = System.currentTimeMillis()): List<String> {
        val expired = mutableListOf<String>()
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.TEMP_UNLOCKS_JSON]?.let {
                runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull()
            }?.toMutableMap() ?: return@edit
            val iter = current.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.value <= nowMs) {
                    expired.add(entry.key)
                    iter.remove()
                }
            }
            if (expired.isNotEmpty()) {
                prefs[Keys.TEMP_UNLOCKS_JSON] = json.encodeToString(current)
            }
        }
        return expired
    }

    suspend fun saveProfile(profile: StudyProfileConfig) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.PROFILES_JSON]?.let {
                runCatching { json.decodeFromString<List<StudyProfileConfig>>(it) }.getOrNull()
            } ?: defaultProfiles()
            val updated = current.map { if (it.id == profile.id) profile else it }
            prefs[Keys.PROFILES_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun saveSchedule(schedule: StudyScheduleConfig) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SCHEDULE_JSON] = json.encodeToString(schedule)
        }
    }
}
