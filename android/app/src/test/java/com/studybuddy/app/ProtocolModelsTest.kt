package com.studybuddy.app

import com.studybuddy.app.protocol.EncryptedWireFrame
import com.studybuddy.app.protocol.StudyStatePayload
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolModelsTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun encryptedWireFrameAlwaysIncludesVersionAndTypeDefaults() {
        val wire = EncryptedWireFrame(
            senderId = "android-1",
            sessionId = "sess-1",
            counter = 1L,
            ts = 1765630000000L,
            nonce = "AAECAwQFBgcICQoL",
            ciphertext = "dGVzdA=="
        )
        val encoded = json.encodeToString(wire)
        assertTrue("Expected v:1 in $encoded", encoded.contains("\"v\":1"))
        assertTrue("Expected type:ENC in $encoded", encoded.contains("\"type\":\"ENC\""))
    }

    @Test
    fun studyStatePayloadIncludesZeroDefaultCounts() {
        val state = StudyStatePayload(
            active = true,
            profileId = "normal",
            profileName = "Normal Study",
            remainingMinutes = 50,
            blockedCountPhone = 0,
            updatedAt = 1765630000000L
        )
        val encoded = json.encodeToString(state)
        assertTrue(encoded.contains("\"blockedCountPc\":0"))
    }
}
