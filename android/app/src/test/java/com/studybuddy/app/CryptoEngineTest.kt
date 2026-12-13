package com.studybuddy.app

import com.studybuddy.app.crypto.CryptoEngine
import com.studybuddy.app.crypto.X25519
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.Base64

class CryptoEngineTest {
    @Test
    fun matchesSharedNodeJsProtocolVectors() {
        // Locate shared/protocol-vectors.json relative to android/app or android/
        val candidates = listOf(
            File("../shared/protocol-vectors.json"),
            File("../../shared/protocol-vectors.json")
        )
        val vectorFile = candidates.first { it.exists() }
        val root = Json.parseToJsonElement(vectorFile.readText()).jsonObject

        val alicePrivB64 = root["alicePrivateKeyB64"]!!.jsonPrimitive.content
        val alicePubB64 = root["alicePublicKeyB64"]!!.jsonPrimitive.content
        val bobPrivB64 = root["bobPrivateKeyB64"]!!.jsonPrimitive.content
        val bobPubB64 = root["bobPublicKeyB64"]!!.jsonPrimitive.content
        val expectedSharedB64 = root["sharedSecretB64"]!!.jsonPrimitive.content
        val expectedAesB64 = root["aesKeyB64"]!!.jsonPrimitive.content
        val expectedPairMacB64 = root["pairingMacKeyB64"]!!.jsonPrimitive.content

        val derivedAlicePub = Base64.getEncoder().encodeToString(
            X25519.publicFromPrivate(Base64.getDecoder().decode(alicePrivB64))
        )
        assertEquals(alicePubB64, derivedAlicePub)

        val sharedAB = Base64.getEncoder().encodeToString(
            X25519.computeSharedSecret(
                Base64.getDecoder().decode(alicePrivB64),
                Base64.getDecoder().decode(bobPubB64)
            )
        )
        assertEquals(expectedSharedB64, sharedAB)

        val keys = CryptoEngine.deriveKeysFromPair(bobPrivB64, alicePubB64)
        assertEquals(expectedAesB64, Base64.getEncoder().encodeToString(keys.aesKey))
        assertEquals(expectedPairMacB64, Base64.getEncoder().encodeToString(keys.pairingMacKey))

        val frameJson = root["frame"]!!.jsonObject
        val envelope = CryptoEngine.EncryptedEnvelope(
            v = 1,
            type = "ENC",
            senderId = frameJson["senderId"]!!.jsonPrimitive.content,
            sessionId = frameJson["sessionId"]!!.jsonPrimitive.content,
            counter = frameJson["counter"]!!.jsonPrimitive.long,
            ts = frameJson["ts"]!!.jsonPrimitive.long,
            nonce = frameJson["nonce"]!!.jsonPrimitive.content,
            ciphertext = frameJson["ciphertext"]!!.jsonPrimitive.content
        )

        val guard = CryptoEngine.ReplayGuard(envelope.sessionId, envelope.senderId)
        val decrypted = CryptoEngine.decrypt(
            frame = envelope,
            aesKey = keys.aesKey,
            replayGuard = guard,
            nowMs = envelope.ts + 2_000L
        )
        assertEquals(root["expectedPlaintext"]!!.jsonPrimitive.content, decrypted)
    }

    @Test
    fun rejectsReplayCounterAndStaleTimestampAndZeroKey() {
        val alice = X25519.generateKeyPair()
        val bob = X25519.generateKeyPair()
        val alicePrivB64 = Base64.getEncoder().encodeToString(alice.privateKey)
        val bobPubB64 = Base64.getEncoder().encodeToString(bob.publicKey)
        val keys = CryptoEngine.deriveKeysFromPair(alicePrivB64, bobPubB64)

        val now = 1_765_630_000_000L
        val guard = CryptoEngine.ReplayGuard("sess-a", "phone-1")
        val frame = CryptoEngine.encrypt(
            aesKey = keys.aesKey,
            senderId = "phone-1",
            sessionId = "sess-a",
            counter = 1L,
            plaintextJson = """{"type":"PING"}""",
            ts = now
        )
        assertEquals("""{"type":"PING"}""", CryptoEngine.decrypt(frame, keys.aesKey, guard, now))

        assertThrows(IllegalArgumentException::class.java) {
            CryptoEngine.decrypt(frame, keys.aesKey, guard, now + 100L)
        }

        val stale = CryptoEngine.encrypt(
            aesKey = keys.aesKey,
            senderId = "phone-1",
            sessionId = "sess-a",
            counter = 2L,
            plaintextJson = """{"type":"PING"}""",
            ts = now - 200_000L
        )
        assertThrows(IllegalArgumentException::class.java) {
            CryptoEngine.decrypt(stale, keys.aesKey, guard, now)
        }

        assertThrows(IllegalArgumentException::class.java) {
            X25519.computeSharedSecret(alice.privateKey, ByteArray(32))
        }
    }
}
