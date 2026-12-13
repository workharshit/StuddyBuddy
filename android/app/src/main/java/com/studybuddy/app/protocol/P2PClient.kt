package com.studybuddy.app.protocol

import android.content.Context
import android.os.Build
import com.studybuddy.app.crypto.CryptoEngine
import com.studybuddy.app.crypto.KeyStoreManager
import com.studybuddy.app.crypto.PairedPcRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Local-LAN peer-to-peer WebSocket client.
 * - Pairs via QR payload or manual IP + 6-digit PIN.
 * - Reconnects automatically: tries mDNS (_focusbridge._tcp) first, then last known IP.
 * - Uses exponential backoff and encrypted heartbeats.
 */
class P2PClient(
    context: Context,
    private val keyStore: KeyStoreManager,
    private val mdnsDiscovery: MdnsDiscovery
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()

    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _pairedPcName = MutableStateFlow(keyStore.getPairedPc()?.pcDeviceName)
    val pairedPcName: StateFlow<String?> = _pairedPcName.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    var onRemoteStudyState: ((StudyStatePayload) -> Unit)? = null
    var onTestAlertReceived: ((String) -> Unit)? = null
    var onAuthenticated: (() -> Unit)? = null
    var onRemoteShortVideoRules: ((ShortVideoRulesPayload) -> Unit)? = null
    var onRemoteAppBlocked: ((packageName: String, appName: String, blocked: Boolean) -> Unit)? = null
    var onRemoteTempUnlock: ((packageName: String, durationMinutes: Int) -> Unit)? = null

    private var reconnectLoopJob: Job? = null
    private var heartbeatJob: Job? = null
    private var activeWs: WebSocket? = null
    private var activeSessionId: String? = null
    private var activeAesKey: ByteArray? = null
    private var outboundCounter = 0L
    private var inboundGuard: CryptoEngine.ReplayGuard? = null
    private var isAuthenticated = false

    private val deviceModelName: String
        get() = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    fun startAutoReconnect() {
        if (reconnectLoopJob?.isActive == true) return
        reconnectLoopJob = scope.launch {
            var backoffMs = 1_000L
            while (isActive) {
                val paired = keyStore.getPairedPc()
                if (paired == null) {
                    _connectionStatus.value = ConnectionStatus.DISCONNECTED
                    _pairedPcName.value = null
                    delay(2_000L)
                    continue
                }
                _pairedPcName.value = paired.pcDeviceName

                if (isAuthenticated && activeWs != null) {
                    delay(3_000L)
                    continue
                }

                _connectionStatus.value = ConnectionStatus.SEARCHING

                // 1) Try mDNS IPv4 discovery first, always keeping lastKnownIp as fallback
                val discovered = mdnsDiscovery.discoverOnce(paired.pcDeviceId, timeoutMs = 2_500L)
                val candidates = buildList {
                    if (discovered != null) add(discovered.host to discovered.port)
                    add(paired.lastKnownIp to paired.lastKnownPort)
                }.distinct()

                var connected = false
                for ((targetIp, targetPort) in candidates) {
                    val ok = runCatching {
                        connectAndAuthenticate(paired, targetIp, targetPort)
                    }.onFailure { err ->
                        _lastError.value = "Connect $targetIp:$targetPort failed: ${err.message ?: err.javaClass.simpleName}"
                    }.getOrDefault(false)
                    if (ok) {
                        if (targetIp != paired.lastKnownIp || targetPort != paired.lastKnownPort) {
                            keyStore.updateLastKnownEndpoint(targetIp, targetPort)
                        }
                        connected = true
                        break
                    }
                }

                if (connected) {
                    _lastError.value = null
                    backoffMs = 1_000L
                    // Wait until socket closes
                    while (isActive && isAuthenticated) {
                        delay(1_500L)
                    }
                } else {
                    _connectionStatus.value = ConnectionStatus.SEARCHING
                    delay(backoffMs)
                    backoffMs = min(backoffMs * 2, 30_000L)
                }
            }
        }
    }

    fun stop() {
        reconnectLoopJob?.cancel()
        heartbeatJob?.cancel()
        closeSocket()
        _connectionStatus.value = ConnectionStatus.DISCONNECTED
    }

    fun triggerImmediateReconnect() {
        reconnectLoopJob?.cancel()
        reconnectLoopJob = null
        closeSocket()
        startAutoReconnect()
    }

    suspend fun pairWithQr(payload: PairingQrPayload): Result<PairedPcRecord> = runCatching {
        val deviceId = keyStore.getOrCreateDeviceId()
        val (myPrivB64, myPubB64) = keyStore.getOrCreateKeyPair()

        val wsDeferred = CompletableDeferred<JsonObject>()
        val ws = openRawSocket(payload.pcIp, payload.port, wsDeferred)

        val req = buildJsonObject {
            put("type", "PAIR_QR_REQUEST")
            put("deviceId", deviceId)
            put("deviceName", deviceModelName)
            put("phonePublicKey", myPubB64)
            put("oneTimePairingToken", payload.oneTimePairingToken)
            put("ts", System.currentTimeMillis())
        }
        ws.send(req.toString())

        val resp = withTimeout(8_000L) { wsDeferred.await() }
        ws.close(1000, "Paired")

        val type = resp["type"]?.jsonPrimitive?.content
        if (type == "PAIR_ERROR") {
            error(resp["message"]?.jsonPrimitive?.content ?: "QR pairing failed")
        }
        require(type == "PAIR_ACCEPT") { "Unexpected response: $type" }

        val pcPub = resp["pcPublicKey"]!!.jsonPrimitive.content
        val pcId = resp["pcDeviceId"]!!.jsonPrimitive.content
        val pcName = resp["pcDeviceName"]!!.jsonPrimitive.content
        val proof = resp["proof"]!!.jsonPrimitive.content

        val keys = CryptoEngine.deriveKeysFromPair(myPrivB64, pcPub)
        val expectedProof = CryptoEngine.hmacSha256B64(
            keys.pairingMacKey,
            "${payload.oneTimePairingToken}|$deviceId"
        )
        require(CryptoEngine.constantTimeEqualsB64(expectedProof, proof)) {
            "PC pairing cryptographic proof failed"
        }

        val record = PairedPcRecord(
            pcDeviceId = pcId,
            pcDeviceName = pcName,
            pcPublicKeyB64 = pcPub,
            sharedAesKeyB64 = Base64.getEncoder().encodeToString(keys.aesKey),
            lastKnownIp = payload.pcIp,
            lastKnownPort = payload.port
        )
        keyStore.savePairedPc(record)
        _pairedPcName.value = pcName
        triggerImmediateReconnect()
        record
    }

    suspend fun pairManual(ip: String, port: Int, code6: String): Result<PairedPcRecord> = runCatching {
        require(code6.length == 6 && code6.all { it.isDigit() }) { "Enter a valid 6-digit code" }
        val deviceId = keyStore.getOrCreateDeviceId()
        val (myPrivB64, myPubB64) = keyStore.getOrCreateKeyPair()

        val incomingQueue = kotlinx.coroutines.channels.Channel<JsonObject>(8)
        val openDone = CompletableDeferred<Unit>()
        val request = Request.Builder().url("ws://$ip:$port").build()
        val ws = okHttp.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    openDone.complete(Unit)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching { json.decodeFromString<JsonObject>(text) }.getOrNull()?.let {
                        incomingQueue.trySend(it)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!openDone.isCompleted) openDone.completeExceptionally(t)
                }
            }
        )

        withTimeout(6_000L) { openDone.await() }
        ws.send(
            buildJsonObject {
                put("type", "PAIR_MANUAL_HELLO")
                put("deviceId", deviceId)
                put("deviceName", deviceModelName)
                put("phonePublicKey", myPubB64)
                put("ts", System.currentTimeMillis())
            }.toString()
        )

        val challenge = withTimeout(6_000L) { incomingQueue.receive() }
        val cType = challenge["type"]?.jsonPrimitive?.content
        if (cType == "PAIR_ERROR") {
            ws.close(1000, "Error")
            error(challenge["message"]?.jsonPrimitive?.content ?: "Manual pairing rejected")
        }
        require(cType == "PAIR_MANUAL_CHALLENGE") { "Unexpected response: $cType" }

        val pcId = challenge["pcDeviceId"]!!.jsonPrimitive.content
        val pcName = challenge["pcDeviceName"]!!.jsonPrimitive.content
        val pcPub = challenge["pcPublicKey"]!!.jsonPrimitive.content
        val nonce = challenge["challengeNonce"]!!.jsonPrimitive.content

        val keys = CryptoEngine.deriveKeysFromPair(myPrivB64, pcPub)
        val proof = CryptoEngine.hmacSha256B64(keys.pairingMacKey, "$code6|$nonce|$deviceId")

        ws.send(
            buildJsonObject {
                put("type", "PAIR_MANUAL_VERIFY")
                put("deviceId", deviceId)
                put("deviceName", deviceModelName)
                put("phonePublicKey", myPubB64)
                put("proof", proof)
                put("ts", System.currentTimeMillis())
            }.toString()
        )

        val accept = withTimeout(6_000L) { incomingQueue.receive() }
        ws.close(1000, "Done")
        val aType = accept["type"]?.jsonPrimitive?.content
        if (aType == "PAIR_ERROR") {
            error(accept["message"]?.jsonPrimitive?.content ?: "Incorrect 6-digit code")
        }
        require(aType == "PAIR_ACCEPT") { "Unexpected response: $aType" }

        val serverProof = accept["proof"]!!.jsonPrimitive.content
        val expectedServerProof = CryptoEngine.hmacSha256B64(keys.pairingMacKey, "$code6|$nonce|$pcId")
        require(CryptoEngine.constantTimeEqualsB64(expectedServerProof, serverProof)) {
            "Server proof mismatch"
        }

        val record = PairedPcRecord(
            pcDeviceId = pcId,
            pcDeviceName = pcName,
            pcPublicKeyB64 = pcPub,
            sharedAesKeyB64 = Base64.getEncoder().encodeToString(keys.aesKey),
            lastKnownIp = ip,
            lastKnownPort = port
        )
        keyStore.savePairedPc(record)
        _pairedPcName.value = pcName
        triggerImmediateReconnect()
        record
    }

    fun unpair() {
        sendEncryptedJson(
            buildJsonObject {
                put("type", "UNPAIR")
                put("reason", "Unpaired on Android")
            }.toString()
        )
        keyStore.clearPairedPc()
        _pairedPcName.value = null
        closeSocket()
        _connectionStatus.value = ConnectionStatus.DISCONNECTED
    }

    fun sendNotification(notification: ForwardedNotificationPayload): Boolean {
        val obj = buildJsonObject {
            put("type", "NOTIFICATION")
            put("notification", json.encodeToJsonElement(ForwardedNotificationPayload.serializer(), notification))
        }
        return sendEncryptedJson(obj.toString())
    }

    fun sendTestAlert(): Boolean {
        val obj = buildJsonObject {
            put("type", "TEST_ALERT")
            put("message", "Test alert from Android StudyBuddy (encrypted P2P OK!)")
            put("sentAt", System.currentTimeMillis())
        }
        return sendEncryptedJson(obj.toString())
    }

    fun sendStudyState(state: StudyStatePayload): Boolean {
        val obj = buildJsonObject {
            put("type", "STUDY_STATE")
            put("studyState", json.encodeToJsonElement(StudyStatePayload.serializer(), state))
        }
        return sendEncryptedJson(obj.toString())
    }

    fun sendPhoneControlState(state: PhoneControlStatePayload): Boolean {
        val obj = buildJsonObject {
            put("type", "PHONE_CONTROL_SYNC")
            put("state", json.encodeToJsonElement(PhoneControlStatePayload.serializer(), state))
        }
        return sendEncryptedJson(obj.toString())
    }

    @Synchronized
    private fun sendEncryptedJson(innerJson: String): Boolean {
        val ws = activeWs ?: return false
        val aesKey = activeAesKey ?: return false
        val sessionId = activeSessionId ?: return false
        if (!isAuthenticated) return false

        val deviceId = keyStore.getOrCreateDeviceId()
        val envelope = CryptoEngine.encrypt(
            aesKey = aesKey,
            senderId = deviceId,
            sessionId = sessionId,
            counter = ++outboundCounter,
            plaintextJson = innerJson
        )
        val wire = EncryptedWireFrame(
            v = envelope.v,
            type = envelope.type,
            senderId = envelope.senderId,
            sessionId = envelope.sessionId,
            counter = envelope.counter,
            ts = envelope.ts,
            nonce = envelope.nonce,
            ciphertext = envelope.ciphertext
        )
        return ws.send(json.encodeToString(wire))
    }

    private suspend fun connectAndAuthenticate(
        paired: PairedPcRecord,
        ip: String,
        port: Int
    ): Boolean {
        closeSocket()
        val deviceId = keyStore.getOrCreateDeviceId()
        val aesKey = Base64.getDecoder().decode(paired.sharedAesKeyB64)
        val clientNonce = CryptoEngine.randomHex(16)
        val authResult = CompletableDeferred<Boolean>()

        val request = Request.Builder().url("ws://$ip:$port").build()
        val ws = okHttp.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    activeWs = webSocket
                    webSocket.send(
                        buildJsonObject {
                            put("type", "AUTH_HELLO")
                            put("deviceId", deviceId)
                            put("clientNonce", clientNonce)
                            put("ts", System.currentTimeMillis())
                        }.toString()
                    )
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val root = json.decodeFromString<JsonObject>(text)
                        val msgType = root["type"]?.jsonPrimitive?.content
                        if (!isAuthenticated && msgType == "AUTH_CHALLENGE") {
                            val serverNonce = root["serverNonce"]!!.jsonPrimitive.content
                            val sessionId = root["sessionId"]!!.jsonPrimitive.content
                            val authTag = root["authTag"]!!.jsonPrimitive.content
                            val expectedTag = CryptoEngine.hmacSha256B64(
                                aesKey,
                                "PC-AUTH|$deviceId|$clientNonce|$serverNonce|$sessionId"
                            )
                            require(CryptoEngine.constantTimeEqualsB64(expectedTag, authTag)) {
                                "PC challenge authTag invalid"
                            }

                            activeSessionId = sessionId
                            activeAesKey = aesKey
                            outboundCounter = 0L
                            inboundGuard = CryptoEngine.ReplayGuard(sessionId, paired.pcDeviceId)

                            val verifyInner = buildJsonObject {
                                put("type", "AUTH_VERIFY")
                                put("clientNonce", clientNonce)
                                put("serverNonce", serverNonce)
                                put("deviceName", deviceModelName)
                            }.toString()
                            val enc = CryptoEngine.encrypt(
                                aesKey = aesKey,
                                senderId = deviceId,
                                sessionId = sessionId,
                                counter = ++outboundCounter,
                                plaintextJson = verifyInner
                            )
                            webSocket.send(
                                json.encodeToString(
                                    EncryptedWireFrame(
                                        senderId = enc.senderId,
                                        sessionId = enc.sessionId,
                                        counter = enc.counter,
                                        ts = enc.ts,
                                        nonce = enc.nonce,
                                        ciphertext = enc.ciphertext
                                    )
                                )
                            )
                            return
                        }

                        if (!isAuthenticated && msgType == "AUTH_ERROR") {
                            _lastError.value = root["message"]?.jsonPrimitive?.content ?: "Auth rejected"
                            if (!authResult.isCompleted) authResult.complete(false)
                            webSocket.close(1000, "Auth rejected")
                            return
                        }

                        if (msgType == "ENC") {
                            val frame = json.decodeFromString<EncryptedWireFrame>(text)
                            val env = CryptoEngine.EncryptedEnvelope(
                                v = frame.v,
                                type = frame.type,
                                senderId = frame.senderId,
                                sessionId = frame.sessionId,
                                counter = frame.counter,
                                ts = frame.ts,
                                nonce = frame.nonce,
                                ciphertext = frame.ciphertext
                            )
                            val innerText = CryptoEngine.decrypt(env, aesKey, inboundGuard)
                            val inner = json.decodeFromString<JsonObject>(innerText)
                            val innerType = inner["type"]?.jsonPrimitive?.content
                            when (innerType) {
                                "AUTH_OK" -> {
                                    isAuthenticated = true
                                    _connectionStatus.value = ConnectionStatus.CONNECTED
                                    startHeartbeatLoop()
                                    if (!authResult.isCompleted) authResult.complete(true)
                                    onAuthenticated?.invoke()
                                    inner["studyState"]?.let { elem ->
                                        runCatching {
                                            json.decodeFromString<StudyStatePayload>(elem.toString())
                                        }.getOrNull()?.let { onRemoteStudyState?.invoke(it) }
                                    }
                                }

                                "PING" -> {
                                    val sentAt = inner["sentAt"]?.jsonPrimitive?.long ?: 0L
                                    sendEncryptedJson(
                                        buildJsonObject {
                                            put("type", "PONG")
                                            put("sentAt", sentAt)
                                            put("repliedAt", System.currentTimeMillis())
                                        }.toString()
                                    )
                                }

                                "STUDY_STATE" -> {
                                    inner["studyState"]?.let { elem ->
                                        runCatching {
                                            json.decodeFromString<StudyStatePayload>(elem.toString())
                                        }.getOrNull()?.let { onRemoteStudyState?.invoke(it) }
                                    }
                                }

                                "TEST_ALERT" -> {
                                    val msg = inner["message"]?.jsonPrimitive?.content ?: "Test ping"
                                    onTestAlertReceived?.invoke(msg)
                                }

                                "SET_SHORT_VIDEO_RULES" -> {
                                    inner["rules"]?.let { elem ->
                                        runCatching {
                                            json.decodeFromString<ShortVideoRulesPayload>(elem.toString())
                                        }.getOrNull()?.let { onRemoteShortVideoRules?.invoke(it) }
                                    }
                                }

                                "SET_APP_BLOCKED" -> {
                                    val pkg = inner["packageName"]?.jsonPrimitive?.content
                                    val appName = inner["appName"]?.jsonPrimitive?.content ?: pkg
                                    val blocked = inner["blocked"]?.jsonPrimitive?.boolean
                                    if (pkg != null && appName != null && blocked != null) {
                                        onRemoteAppBlocked?.invoke(pkg, appName, blocked)
                                    }
                                }

                                "TEMP_APP_UNLOCK" -> {
                                    val pkg = inner["packageName"]?.jsonPrimitive?.content
                                    val mins = inner["durationMinutes"]?.jsonPrimitive?.int
                                    if (pkg != null && mins != null) {
                                        onRemoteTempUnlock?.invoke(pkg, mins)
                                    }
                                }

                                "UNPAIR" -> {
                                    keyStore.clearPairedPc()
                                    _pairedPcName.value = null
                                    closeSocket()
                                }
                            }
                        }
                    }.onFailure { err ->
                        _lastError.value = err.message ?: err.javaClass.simpleName
                        if (!authResult.isCompleted) authResult.complete(false)
                        closeSocket()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (activeWs == webSocket) {
                        isAuthenticated = false
                        activeWs = null
                        _connectionStatus.value =
                            if (keyStore.getPairedPc() != null) ConnectionStatus.SEARCHING
                            else ConnectionStatus.DISCONNECTED
                    }
                    if (!authResult.isCompleted) authResult.complete(false)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (activeWs == webSocket) {
                        isAuthenticated = false
                        activeWs = null
                        _connectionStatus.value =
                            if (keyStore.getPairedPc() != null) ConnectionStatus.SEARCHING
                            else ConnectionStatus.DISCONNECTED
                    }
                    if (!authResult.isCompleted) authResult.complete(false)
                }
            }
        )

        return withTimeout(7_000L) { authResult.await() }.also { ok ->
            if (!ok) ws.cancel()
        }
    }

    private suspend fun openRawSocket(
        ip: String,
        port: Int,
        firstMessage: CompletableDeferred<JsonObject>
    ): WebSocket {
        val openDone = CompletableDeferred<Unit>()
        val ws = okHttp.newWebSocket(
            Request.Builder().url("ws://$ip:$port").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    openDone.complete(Unit)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching { json.decodeFromString<JsonObject>(text) }
                        .onSuccess { if (!firstMessage.isCompleted) firstMessage.complete(it) }
                        .onFailure { if (!firstMessage.isCompleted) firstMessage.completeExceptionally(it) }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!openDone.isCompleted) openDone.completeExceptionally(t)
                    if (!firstMessage.isCompleted) firstMessage.completeExceptionally(t)
                }
            }
        )
        withTimeout(6_000L) { openDone.await() }
        return ws
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && isAuthenticated) {
                delay(15_000L)
                if (!sendEncryptedJson(
                        buildJsonObject {
                            put("type", "PING")
                            put("sentAt", System.currentTimeMillis())
                        }.toString()
                    )
                ) {
                    closeSocket()
                    break
                }
            }
        }
    }

    private fun closeSocket() {
        heartbeatJob?.cancel()
        isAuthenticated = false
        activeSessionId = null
        activeAesKey = null
        inboundGuard = null
        runCatching { activeWs?.close(1000, "Closing") }
        activeWs = null
    }
}
