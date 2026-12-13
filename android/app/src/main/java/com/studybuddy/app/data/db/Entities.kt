package com.studybuddy.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "allowed_contacts")
data class AllowedContactEntity(
    @PrimaryKey val normalizedKey: String,
    val displayName: String,
    val phoneNumber: String,
    val isVip: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "allowed_apps")
data class AllowedAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val category: String // "whatsapp", "dialer", "sms", "other"
)

@Entity(tableName = "blocked_apps")
data class BlockedAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val profileScope: String = "all" // "all", "exam", "normal", "weekend"
)

@Entity(tableName = "forwarded_logs")
data class ForwardedLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val sender: String,
    val category: String,
    val timestamp: Long,
    val urgent: Boolean,
    val urgentReason: String?,
    val status: String // "FORWARDED", "BLOCKED", "DROPPED_NOT_ALLOWED"
)

@Entity(tableName = "call_attempts")
data class CallAttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val normalizedNumber: String,
    val displayName: String,
    val timestamp: Long
)
