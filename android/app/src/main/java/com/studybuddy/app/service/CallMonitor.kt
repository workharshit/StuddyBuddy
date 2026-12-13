package com.studybuddy.app.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.studybuddy.app.data.db.ForwardedLogEntity
import com.studybuddy.app.data.repo.StudyBuddyRepository
import com.studybuddy.app.filter.ContactMatcher
import com.studybuddy.app.filter.RepeatCallerTracker
import com.studybuddy.app.protocol.ForwardedNotificationPayload
import com.studybuddy.app.protocol.P2PClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Monitors incoming and missed calls via TelephonyCallback (API 31+) or PhoneStateListener (API 26-30),
 * checks allowed contacts + 3-minute repeat-caller bypass, and forwards directly to PC.
 */
class CallMonitor(
    private val context: Context,
    private val repository: StudyBuddyRepository,
    private val repeatCallerTracker: RepeatCallerTracker,
    private val p2pClient: P2PClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager

    private var registered = false
    private var wasRinging = false
    private var wasOffHook = false
    private var lastIncomingNumber: String? = null
    private var modernCallback: TelephonyCallback? = null
    @Suppress("DEPRECATION")
    private var legacyListener: PhoneStateListener? = null

    fun start() {
        if (registered) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    handleCallState(state, null)
                }
            }
            modernCallback = cb
            telephony.registerTelephonyCallback(context.mainExecutor, cb)
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    handleCallState(state, phoneNumber)
                }
            }
            legacyListener = listener
            @Suppress("DEPRECATION")
            telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
        }
        registered = true
    }

    fun stop() {
        if (!registered) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            modernCallback?.let { telephony.unregisterTelephonyCallback(it) }
            modernCallback = null
        } else {
            @Suppress("DEPRECATION")
            legacyListener?.let { telephony.listen(it, PhoneStateListener.LISTEN_NONE) }
            legacyListener = null
        }
        registered = false
    }

    private fun handleCallState(state: Int, phoneNumber: String?) {
        if (!phoneNumber.isNullOrBlank()) {
            lastIncomingNumber = phoneNumber
        }

        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                wasRinging = true
                wasOffHook = false
                scope.launch {
                    val number = lastIncomingNumber ?: queryLatestCallLogNumber() ?: ""
                    if (number.isNotBlank()) {
                        processCallEvent(number = number, isMissed = false)
                    }
                }
            }

            TelephonyManager.CALL_STATE_OFFHOOK -> {
                wasOffHook = true
            }

            TelephonyManager.CALL_STATE_IDLE -> {
                val missed = wasRinging && !wasOffHook
                wasRinging = false
                wasOffHook = false
                if (missed) {
                    scope.launch {
                        // Give CallLog ~800ms to flush the missed call entry
                        delay(800L)
                        val number = queryLatestMissedCallNumber() ?: lastIncomingNumber ?: ""
                        if (number.isNotBlank()) {
                            processCallEvent(number = number, isMissed = true)
                        }
                        lastIncomingNumber = null
                    }
                } else {
                    lastIncomingNumber = null
                }
            }
        }
    }

    private suspend fun processCallEvent(number: String, isMissed: Boolean) {
        val contacts = repository.getAllowedContactsSnapshot()
        val contactName = resolveDisplayNameFromDevice(number) ?: number
        val matched = ContactMatcher.findMatch(contacts, contactName, number)
        val snap = repository.prefs.getSnapshot()

        val isRepeatUrgent = if (!isMissed && snap.repeatCallerBypassEnabled) {
            val inMemory = repeatCallerTracker.recordAndCheckUrgent(number)
            val inDb = repository.recordCallAndCheckRepeatBypass(
                ContactMatcher.normalizeNumber(number).ifEmpty { number },
                contactName
            )
            inMemory || inDb
        } else {
            false
        }

        if (matched == null && !isRepeatUrgent) {
            return
        }

        val urgent = (matched?.isVip == true) || isRepeatUrgent || isMissed
        val reason = when {
            isRepeatUrgent -> "Repeat caller (2x in 3m)"
            matched?.isVip == true -> "VIP Caller"
            isMissed -> "Missed Family Call"
            else -> null
        }
        val category = if (isMissed) "missed_call" else "call"
        val title = if (isMissed) "Missed call: $contactName" else "Incoming call: $contactName"
        val body = if (number != contactName) number else "Phone call"

        val payload = ForwardedNotificationPayload(
            id = UUID.randomUUID().toString(),
            packageName = "com.android.dialer",
            appName = "Phone",
            title = title,
            text = body,
            sender = contactName,
            category = category,
            timestamp = System.currentTimeMillis(),
            urgent = urgent,
            urgentReason = reason
        )
        p2pClient.sendNotification(payload)
        repository.logEvent(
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

    private fun queryLatestMissedCallNumber(): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED
        ) return null

        return runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE),
                "${CallLog.Calls.TYPE} = ?",
                arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
                "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun queryLatestCallLogNumber(): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED
        ) return null

        return runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER),
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun resolveDisplayNameFromDevice(phoneNumber: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) return null

        return runCatching {
            val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI
                .buildUpon()
                .appendPath(phoneNumber)
                .build()
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
