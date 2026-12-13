package com.studybuddy.app.protocol

import kotlinx.serialization.Serializable

enum class ConnectionStatus {
    CONNECTED,
    SEARCHING,
    DISCONNECTED
}

@Serializable
data class PairingQrPayload(
    val pcIp: String,
    val port: Int,
    val pcPublicKey: String,
    val oneTimePairingToken: String,
    val deviceId: String,
    val deviceName: String
)

@Serializable
data class ForwardedNotificationPayload(
    val id: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val sender: String,
    val category: String,
    val timestamp: Long,
    val urgent: Boolean,
    val urgentReason: String? = null
)

@Serializable
data class StudyStatePayload(
    val active: Boolean,
    val profileId: String,
    val profileName: String,
    val startedAt: Long? = null,
    val endsAt: Long? = null,
    val remainingMinutes: Int,
    val blockedCountPhone: Int,
    val blockedCountPc: Int = 0,
    val updatedAt: Long
)

@Serializable
data class PhoneAppRulePayload(
    val packageName: String,
    val appName: String,
    val blocked: Boolean,
    val tempUnlockUntil: Long? = null
)

@Serializable
data class ShortVideoRulesPayload(
    val blockInstagramReels: Boolean,
    val blockYoutubeShorts: Boolean,
    val blockSnapchatSpotlight: Boolean,
    val shortFormAlwaysOn: Boolean
)

@Serializable
data class PhoneControlStatePayload(
    val apps: List<PhoneAppRulePayload>,
    val shortVideo: ShortVideoRulesPayload,
    val updatedAt: Long
)

@Serializable
data class EncryptedWireFrame(
    val v: Int = 1,
    val type: String = "ENC",
    val senderId: String,
    val sessionId: String,
    val counter: Long,
    val ts: Long,
    val nonce: String,
    val ciphertext: String
)
