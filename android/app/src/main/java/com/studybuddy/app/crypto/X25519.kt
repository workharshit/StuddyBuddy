package com.studybuddy.app.crypto

import java.security.SecureRandom

/**
 * Pure Kotlin implementation of RFC 7748 X25519 Diffie-Hellman over Curve25519.
 * Works identically across all Android API levels (minSdk 26+) with zero native dependencies.
 */
object X25519 {
    private val BASEPOINT = ByteArray(32).apply { this[0] = 9 }
    private val P_MINUS_2_A24 = longArrayOf(
        0xdb41L, 1L, 0L, 0L, 0L, 0L, 0L, 0L,
        0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L
    )

    data class KeyPair(
        val privateKey: ByteArray,
        val publicKey: ByteArray
    )

    fun generateKeyPair(random: SecureRandom = SecureRandom()): KeyPair {
        val priv = ByteArray(32)
        random.nextBytes(priv)
        clampScalar(priv)
        val pub = publicFromPrivate(priv)
        return KeyPair(priv, pub)
    }

    fun publicFromPrivate(privateKey: ByteArray): ByteArray {
        require(privateKey.size == 32) { "Private key must be 32 bytes" }
        return scalarMult(privateKey, BASEPOINT)
    }

    fun computeSharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray {
        require(privateKey.size == 32 && peerPublicKey.size == 32) {
            "X25519 keys must be 32 bytes"
        }
        val secret = scalarMult(privateKey, peerPublicKey)
        var nonZero = 0
        for (b in secret) {
            nonZero = nonZero or (b.toInt() and 0xFF)
        }
        require(nonZero != 0) { "Rejected low-order X25519 public key (all-zero shared secret)" }
        return secret
    }

    fun scalarMult(kInput: ByteArray, uInput: ByteArray): ByteArray {
        val k = kInput.copyOf()
        clampScalar(k)

        val u = decodeUCoordinate(uInput)
        val x1 = u.copyOf()
        val x2 = LongArray(16).apply { this[0] = 1L }
        val z2 = LongArray(16)
        val x3 = u.copyOf()
        val z3 = LongArray(16).apply { this[0] = 1L }

        val a = LongArray(16)
        val b = LongArray(16)
        val c = LongArray(16)
        val d = LongArray(16)
        val e = LongArray(16)
        val f = LongArray(16)

        var swap = 0
        for (t in 254 downTo 0) {
            val kt = ((k[t ushr 3].toInt() and 0xFF) ushr (t and 7)) and 1
            swap = swap xor kt
            cswap(swap, x2, x3)
            cswap(swap, z2, z3)
            swap = kt

            add(a, x2, z2)        // A = x_2 + z_2
            mul(c, a, a)          // AA = A^2 (stored in c temporarily)
            sub(b, x2, z2)        // B = x_2 - z_2
            mul(d, b, b)          // BB = B^2 (stored in d temporarily)
            sub(e, c, d)          // E = AA - BB

            val da = LongArray(16)
            val cb = LongArray(16)
            add(f, x3, z3)        // C = x_3 + z_3
            sub(da, x3, z3)       // D = x_3 - z_3
            mul(da, da, a)        // DA = D * A
            mul(cb, f, b)         // CB = C * B

            add(a, da, cb)
            mul(x3, a, a)         // x_3 = (DA + CB)^2

            sub(a, da, cb)
            mul(b, a, a)
            mul(z3, x1, b)        // z_3 = x_1 * (DA - CB)^2

            mul(x2, c, d)         // x_2 = AA * BB

            mul(a, e, P_MINUS_2_A24)
            add(a, a, c)          // AA + a24 * E
            mul(z2, e, a)         // z_2 = E * (AA + a24 * E)
        }
        cswap(swap, x2, x3)
        cswap(swap, z2, z3)

        val invZ2 = invert(z2)
        val outFe = LongArray(16)
        mul(outFe, x2, invZ2)
        return pack25519(outFe)
    }

    private fun clampScalar(k: ByteArray) {
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = (k[31].toInt() and 127).toByte()
        k[31] = (k[31].toInt() or 64).toByte()
    }

    private fun decodeUCoordinate(u: ByteArray): LongArray {
        val copy = u.copyOf()
        copy[31] = (copy[31].toInt() and 127).toByte()
        val out = LongArray(16)
        for (i in 0 until 16) {
            val lo = copy[2 * i].toInt() and 0xFF
            val hi = copy[2 * i + 1].toInt() and 0xFF
            out[i] = (lo or (hi shl 8)).toLong()
        }
        return out
    }

    private fun cswap(bit: Int, a: LongArray, b: LongArray) {
        val mask = -(bit.toLong())
        for (i in 0 until 16) {
            val t = mask and (a[i] xor b[i])
            a[i] = a[i] xor t
            b[i] = b[i] xor t
        }
    }

    private fun add(out: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) out[i] = a[i] + b[i]
    }

    private fun sub(out: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) out[i] = a[i] - b[i]
    }

    private fun carry25519(o: LongArray) {
        for (i in 0 until 16) {
            o[i] += 1L shl 16
            val c = o[i] shr 16
            val nextIdx = if (i < 15) i + 1 else 0
            val factor = if (i < 15) 1L else 38L
            o[nextIdx] += (c - 1L) * factor
            o[i] -= c shl 16
        }
    }

    private fun mul(out: LongArray, a: LongArray, b: LongArray) {
        val prod = LongArray(31)
        for (i in 0 until 16) {
            for (j in 0 until 16) {
                prod[i + j] += a[i] * b[j]
            }
        }
        for (i in 0 until 15) {
            prod[i] += 38L * prod[i + 16]
        }
        for (i in 0 until 16) {
            out[i] = prod[i]
        }
        carry25519(out)
        carry25519(out)
    }

    private fun invert(z: LongArray): LongArray {
        val c = z.copyOf()
        for (a in 253 downTo 0) {
            mul(c, c, c)
            if (a != 2 && a != 4) {
                mul(c, c, z)
            }
        }
        return c
    }

    private fun sel25519(p: LongArray, q: LongArray, b: Int) {
        cswap(b, p, q)
    }

    private fun pack25519(n: LongArray): ByteArray {
        val t = n.copyOf()
        val m = LongArray(16)
        carry25519(t)
        carry25519(t)
        carry25519(t)
        for (j in 0 until 2) {
            m[0] = t[0] - 0xffedL
            for (i in 1 until 15) {
                m[i] = t[i] - 0xffffL - ((m[i - 1] shr 16) and 1L)
                m[i - 1] = m[i - 1] and 0xffffL
            }
            m[15] = t[15] - 0x7fffL - ((m[14] shr 16) and 1L)
            val b = ((m[15] shr 16) and 1L).toInt()
            m[14] = m[14] and 0xffffL
            sel25519(t, m, 1 - b)
        }
        val out = ByteArray(32)
        for (i in 0 until 16) {
            out[2 * i] = (t[i] and 0xffL).toByte()
            out[2 * i + 1] = ((t[i] shr 8) and 0xffL).toByte()
        }
        return out
    }
}
