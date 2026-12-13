package com.studybuddy.app.ui

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.ContactsContract
import android.provider.Settings
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.studybuddy.app.StudyBuddyApp
import com.studybuddy.app.data.db.AllowedAppEntity
import com.studybuddy.app.data.db.AllowedContactEntity
import com.studybuddy.app.data.db.BlockedAppEntity
import com.studybuddy.app.data.prefs.StudyModeSnapshot
import com.studybuddy.app.data.prefs.StudyProfileConfig
import com.studybuddy.app.data.prefs.StudyScheduleConfig
import com.studybuddy.app.filter.ContactMatcher
import com.studybuddy.app.protocol.PairingQrPayload
import com.studybuddy.app.service.StudyBuddyBlockerAccessibilityService
import com.studybuddy.app.service.StudyBuddyNotificationListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class DeviceContactItem(
    val displayName: String,
    val phoneNumber: String,
    val normalizedKey: String
)

data class InstalledAppItem(
    val packageName: String,
    val appName: String
)

data class PermissionsHealth(
    val notificationListenerEnabled: Boolean = false,
    val dndPolicyGranted: Boolean = false,
    val usageStatsGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val contactsGranted: Boolean = false,
    val phoneAndCallLogGranted: Boolean = false,
    val cameraGranted: Boolean = false
)

class StudyBuddyViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as StudyBuddyApp
    private val repo = app.repository
    private val json = Json { ignoreUnknownKeys = true }

    val connectionStatus = app.p2pClient.connectionStatus
    val pairedPcName = app.p2pClient.pairedPcName
    val lastConnectionError = app.p2pClient.lastError
    val allowedContacts = repo.allowedContacts.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val allowedApps = repo.allowedApps.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val blockedApps = repo.blockedApps.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val forwardedLogs = repo.forwardedLogs.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val studyState = repo.prefs.snapshotFlow.stateIn(
        viewModelScope,
        SharingStarted.Lazily,
        StudyModeSnapshot()
    )

    private val _permissions = MutableStateFlow(PermissionsHealth())
    val permissions: StateFlow<PermissionsHealth> = _permissions.asStateFlow()

    private val _deviceContacts = MutableStateFlow<List<DeviceContactItem>>(emptyList())
    val deviceContacts: StateFlow<List<DeviceContactItem>> = _deviceContacts.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _pairingMessage = MutableStateFlow<String?>(null)
    val pairingMessage: StateFlow<String?> = _pairingMessage.asStateFlow()

    private val _pairingBusy = MutableStateFlow(false)
    val pairingBusy: StateFlow<Boolean> = _pairingBusy.asStateFlow()

    init {
        refreshPermissions()
    }

    fun refreshPermissions() {
        val ctx = app.applicationContext
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager

        val enabledListeners = Settings.Secure.getString(
            ctx.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        val listenerComp = ComponentName(ctx, StudyBuddyNotificationListener::class.java).flattenToString()

        val accEnabled = isAccessibilityServiceEnabled(ctx)
        val usageOk = hasUsageStatsPermission(ctx)
        val contactsOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        val phoneOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED
        val cameraOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        _permissions.value = PermissionsHealth(
            notificationListenerEnabled = enabledListeners.contains(listenerComp),
            dndPolicyGranted = nm.isNotificationPolicyAccessGranted,
            usageStatsGranted = usageOk,
            accessibilityEnabled = accEnabled,
            batteryOptimizationIgnored = pm.isIgnoringBatteryOptimizations(ctx.packageName),
            contactsGranted = contactsOk,
            phoneAndCallLogGranted = phoneOk,
            cameraGranted = cameraOk
        )
    }

    fun loadDeviceContacts() {
        val ctx = app.applicationContext
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        viewModelScope.launch(Dispatchers.IO) {
            val map = LinkedHashMap<String, DeviceContactItem>()
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)?.trim().orEmpty()
                    val num = cursor.getString(1)?.trim().orEmpty()
                    if (name.isBlank() && num.isBlank()) continue
                    val key = ContactMatcher.buildContactKey(name, num)
                    if (!map.containsKey(key)) {
                        map[key] = DeviceContactItem(name.ifBlank { num }, num, key)
                    }
                }
            }
            _deviceContacts.value = map.values.toList()
        }
    }

    fun loadInstalledApps() {
        val ctx = app.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val pm = ctx.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            val resolved = pm.queryIntentActivities(launcherIntent, 0)
            val apps = resolved
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == ctx.packageName) return@mapNotNull null
                    InstalledAppItem(
                        packageName = pkg,
                        appName = info.loadLabel(pm).toString()
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.appName.lowercase() }
            _installedApps.value = apps
        }
    }

    fun pairWithQrRaw(rawJson: String) {
        if (_pairingBusy.value) return
        viewModelScope.launch {
            _pairingBusy.value = true
            _pairingMessage.value = "Connecting to PC..."
            val res = runCatching {
                val payload = json.decodeFromString<PairingQrPayload>(rawJson)
                app.p2pClient.pairWithQr(payload).getOrThrow()
            }
            _pairingMessage.value = res.fold(
                onSuccess = { "Paired with ${it.pcDeviceName}!" },
                onFailure = { "QR pairing failed: ${it.message}" }
            )
            _pairingBusy.value = false
        }
    }

    fun pairManual(ip: String, portStr: String, code6: String) {
        if (_pairingBusy.value) return
        viewModelScope.launch {
            _pairingBusy.value = true
            _pairingMessage.value = "Verifying 6-digit code..."
            val port = portStr.toIntOrNull() ?: 8787
            val res = app.p2pClient.pairManual(ip.trim(), port, code6.trim())
            _pairingMessage.value = res.fold(
                onSuccess = { "Paired with ${it.pcDeviceName}!" },
                onFailure = { "Manual pairing failed: ${it.message}" }
            )
            _pairingBusy.value = false
        }
    }

    fun unpair() {
        app.p2pClient.unpair()
        _pairingMessage.value = "Unpaired locally."
    }

    fun reconnectNow() {
        app.p2pClient.triggerImmediateReconnect()
    }

    fun sendTestNotification(): Boolean = app.p2pClient.sendTestAlert()

    fun toggleContactAllowed(item: DeviceContactItem, currentlyAllowed: Boolean) {
        viewModelScope.launch {
            if (currentlyAllowed) {
                repo.removeContact(item.normalizedKey)
            } else {
                repo.upsertContact(
                    AllowedContactEntity(
                        normalizedKey = item.normalizedKey,
                        displayName = item.displayName,
                        phoneNumber = item.phoneNumber,
                        isVip = false
                    )
                )
            }
        }
    }

    fun addManualContactOrGroup(name: String, phone: String, isVip: Boolean) {
        if (name.isBlank() && phone.isBlank()) return
        viewModelScope.launch {
            val key = ContactMatcher.buildContactKey(name, phone)
            repo.upsertContact(
                AllowedContactEntity(
                    normalizedKey = key,
                    displayName = name.ifBlank { phone },
                    phoneNumber = phone,
                    isVip = isVip
                )
            )
        }
    }

    fun toggleContactVip(contact: AllowedContactEntity) {
        viewModelScope.launch {
            repo.upsertContact(contact.copy(isVip = !contact.isVip))
        }
    }

    fun removeContact(key: String) {
        viewModelScope.launch { repo.removeContact(key) }
    }

    fun toggleAllowedApp(appItem: InstalledAppItem, currentlyAllowed: Boolean) {
        viewModelScope.launch {
            if (currentlyAllowed) {
                repo.removeAllowedApp(appItem.packageName)
            } else {
                val cat = when {
                    appItem.packageName.contains("whatsapp") -> "whatsapp"
                    appItem.packageName.contains("dialer") -> "dialer"
                    appItem.packageName.contains("messaging") || appItem.packageName.contains("mms") -> "sms"
                    else -> "other"
                }
                repo.addAllowedApp(AllowedAppEntity(appItem.packageName, appItem.appName, cat))
            }
        }
    }

    fun toggleBlockedApp(appItem: InstalledAppItem, currentlyBlocked: Boolean) {
        viewModelScope.launch {
            if (currentlyBlocked) {
                repo.removeBlockedApp(appItem.packageName)
            } else {
                repo.addBlockedApp(BlockedAppEntity(appItem.packageName, appItem.appName))
            }
            app.studyController.syncPhoneControlToPc()
        }
    }

    fun startStudySession(profileId: String, minutes: Int? = null) {
        viewModelScope.launch { app.studyController.startSession(profileId, minutes) }
    }

    fun stopStudySession() {
        viewModelScope.launch { app.studyController.stopSession() }
    }

    fun updateStudySettings(
        autoDnd: Boolean? = null,
        autoDismissBlocked: Boolean? = null,
        blockAppOverlay: Boolean? = null,
        grayscaleReminder: Boolean? = null,
        repeatCallerBypassEnabled: Boolean? = null,
        blockInstagramReels: Boolean? = null,
        blockYoutubeShorts: Boolean? = null,
        blockSnapchatSpotlight: Boolean? = null,
        shortFormAlwaysOn: Boolean? = null
    ) {
        viewModelScope.launch {
            repo.prefs.updateSettings(
                autoDnd = autoDnd,
                autoDismissBlocked = autoDismissBlocked,
                blockAppOverlay = blockAppOverlay,
                grayscaleReminder = grayscaleReminder,
                repeatCallerBypassEnabled = repeatCallerBypassEnabled,
                blockInstagramReels = blockInstagramReels,
                blockYoutubeShorts = blockYoutubeShorts,
                blockSnapchatSpotlight = blockSnapchatSpotlight,
                shortFormAlwaysOn = shortFormAlwaysOn
            )
            app.studyController.syncPhoneControlToPc()
        }
    }

    fun saveProfile(profile: StudyProfileConfig) {
        viewModelScope.launch { repo.prefs.saveProfile(profile) }
    }

    fun saveSchedule(schedule: StudyScheduleConfig) {
        viewModelScope.launch {
            repo.prefs.saveSchedule(schedule)
            app.studyController.scheduleAlarmForConfig(schedule)
        }
    }

    fun clearLogs() {
        viewModelScope.launch { repo.clearLogs() }
    }

    private fun hasUsageStatsPermission(ctx: Context): Boolean {
        val appOps = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isAccessibilityServiceEnabled(ctx: Context): Boolean {
        val expected = ComponentName(ctx, StudyBuddyBlockerAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }
}
