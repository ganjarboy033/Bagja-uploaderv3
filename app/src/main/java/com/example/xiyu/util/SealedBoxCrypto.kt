package com.example.xiyu.util

import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64

/**
 * Pure-Kotlin Libsodium-compatible crypto_box_seal implementation:
 * - X25519 (Curve25519 ECDH per RFC 7748)
 * - BLAKE2b-24 (24-byte nonce = BLAKE2b(epk || pk, outlen=24))
 * - HSalsa20 key derivation + XSalsa20-Poly1305 (NaCl secretbox)
 *
 * Produces standard Base64(ephemeralPublicKey[32] || poly1305Tag[16] || ciphertext[N])
 * required by GitHub Actions Secrets API without native JNI/.so binaries.
 */
object SealedBoxCrypto {

    private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24 = BigInteger.valueOf(121665)
    private val BASE_POINT = ByteArray(32).apply { this[0] = 9 }

    fun sealBase64(plainText: String, recipientPublicKeyBase64: String): String {
        val pk = Base64.getDecoder().decode(recipientPublicKeyBase64.trim())
        require(pk.size == 32) { "Public key GitHub harus tepat 32 byte (diterima ${pk.size} byte)." }
        val sealed = seal(plainText.toByteArray(Charsets.UTF_8), pk)
        return Base64.getEncoder().encodeToString(sealed)
    }

    fun seal(message: ByteArray, recipientPublicKey: ByteArray, rng: SecureRandom = SecureRandom()): ByteArray {
        require(recipientPublicKey.size == 32) { "Recipient public key must be 32 bytes" }
        val ephemeralPrivateKey = ByteArray(32).also { rng.nextBytes(it) }
        val ephemeralPublicKey = x25519ScalarBaseMult(ephemeralPrivateKey)
        val nonce = blake2b24(ephemeralPublicKey + recipientPublicKey)
        val sharedKey = cryptoBoxBeforeNm(recipientPublicKey, ephemeralPrivateKey)
        val box = cryptoSecretBoxEasy(message, nonce, sharedKey)
        return ephemeralPublicKey + box
    }

    fun openSealed(sealedBytes: ByteArray, recipientPublicKey: ByteArray, recipientPrivateKey: ByteArray): ByteArray {
        require(sealedBytes.size >= 48) { "Sealed box too short" }
        require(recipientPublicKey.size == 32 && recipientPrivateKey.size == 32) { "Keys must be 32 bytes" }
        val epk = sealedBytes.copyOfRange(0, 32)
        val box = sealedBytes.copyOfRange(32, sealedBytes.size)
        val nonce = blake2b24(epk + recipientPublicKey)
        val sharedKey = cryptoBoxBeforeNm(epk, recipientPrivateKey)
        return cryptoSecretBoxOpenEasy(box, nonce, sharedKey)
    }

    fun x25519ScalarBaseMult(scalar: ByteArray): ByteArray = x25519(scalar, BASE_POINT)

    fun x25519(kInput: ByteArray, uInput: ByteArray): ByteArray {
        require(kInput.size == 32 && uInput.size == 32)
        val kBytes = kInput.copyOf()
        kBytes[0] = (kBytes[0].toInt() and 248).toByte()
        kBytes[31] = (kBytes[31].toInt() and 127).toByte()
        kBytes[31] = (kBytes[31].toInt() or 64).toByte()
        val k = decodeLittleEndian(kBytes)

        val uBytes = uInput.copyOf()
        uBytes[31] = (uBytes[31].toInt() and 127).toByte()
        val u = decodeLittleEndian(uBytes).mod(P)

        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = u
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = if (k.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap != 0) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)

            val daPlusCb = da.add(cb).mod(P)
            x3 = daPlusCb.multiply(daPlusCb).mod(P)
            val daMinusCb = da.subtract(cb).mod(P)
            z3 = u.multiply(daMinusCb.multiply(daMinusCb).mod(P)).mod(P)

            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e).mod(P)).mod(P)).mod(P)
        }

        if (swap != 0) {
            x2 = x3
            z2 = z3
        }

        val res = x2.multiply(z2.modPow(P.subtract(BigInteger.TWO), P)).mod(P)
        return encodeLittleEndian32(res)
    }

    private fun decodeLittleEndian(bytes: ByteArray): BigInteger {
        val bigEndian = bytes.reversedArray()
        return BigInteger(1, bigEndian)
    }

    private fun encodeLittleEndian32(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(32)
        var outIdx = 0
        for (i in raw.indices.reversed()) {
            if (outIdx >= 32) break
            out[outIdx++] = raw[i]
        }
        return out
    }

    private fun cryptoBoxBeforeNm(publicKey: ByteArray, secretKey: ByteArray): ByteArray {
        val shared = x25519(secretKey, publicKey)
        return hSalsa20(shared, ByteArray(16))
    }

    private fun cryptoSecretBoxEasy(message: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray {
        require(nonce24.size == 24 && key32.size == 32)
        val subKey = hSalsa20(key32, nonce24.copyOfRange(0, 16))
        val nonceTail = nonce24.copyOfRange(16, 24)

        val ciphertext = ByteArray(message.size)
        val block0 = salsa20Block(subKey, nonceTail, 0L)
        val polyKey = block0.copyOfRange(0, 32)

        // Bytes 32..63 of block 0 encrypt the first up to 32 bytes of message
        val firstChunk = minOf(32, message.size)
        for (i in 0 until firstChunk) {
            ciphertext[i] = (message[i].toInt() xor block0[32 + i].toInt()).toByte()
        }

        var offset = firstChunk
        var counter = 1L
        while (offset < message.size) {
            val block = salsa20Block(subKey, nonceTail, counter++)
            val take = minOf(64, message.size - offset)
            for (i in 0 until take) {
                ciphertext[offset + i] = (message[offset + i].toInt() xor block[i].toInt()).toByte()
            }
            offset += take
        }

        val mac = poly1305Mac(ciphertext, polyKey)
        return mac + ciphertext
    }

    private fun cryptoSecretBoxOpenEasy(box: ByteArray, nonce24: ByteArray, key32: ByteArray): ByteArray {
        require(box.size >= 16 && nonce24.size == 24 && key32.size == 32)
        val mac = box.copyOfRange(0, 16)
        val ciphertext = box.copyOfRange(16, box.size)
        val subKey = hSalsa20(key32, nonce24.copyOfRange(0, 16))
        val nonceTail = nonce24.copyOfRange(16, 24)

        val block0 = salsa20Block(subKey, nonceTail, 0L)
        val polyKey = block0.copyOfRange(0, 32)
        val expectedMac = poly1305Mac(ciphertext, polyKey)
        var diff = 0
        for (i in 0 until 16) {
            diff = diff or (mac[i].toInt() xor expectedMac[i].toInt())
        }
        if (diff != 0) throw SecurityException("Poly1305 MAC verification failed")

        val plain = ByteArray(ciphertext.size)
        val firstChunk = minOf(32, ciphertext.size)
        for (i in 0 until firstChunk) {
            plain[i] = (ciphertext[i].toInt() xor block0[32 + i].toInt()).toByte()
        }
        var offset = firstChunk
        var counter = 1L
        while (offset < ciphertext.size) {
            val block = salsa20Block(subKey, nonceTail, counter++)
            val take = minOf(64, ciphertext.size - offset)
            for (i in 0 until take) {
                plain[offset + i] = (ciphertext[offset + i].toInt() xor block[i].toInt()).toByte()
            }
            offset += take
        }
        return plain
    }

    // Salsa20 / HSalsa20 constants ("expand 32-byte k")
    private val SIGMA = intArrayOf(0x61707865, 0x3320646e, 0x79622d32, 0x6b206574)

    private fun hSalsa20(key32: ByteArray, in16: ByteArray): ByteArray {
        val x = IntArray(16)
        x[0] = SIGMA[0]
        x[1] = le32(key32, 0)
        x[2] = le32(key32, 4)
        x[3] = le32(key32, 8)
        x[4] = le32(key32, 12)
        x[5] = SIGMA[1]
        x[6] = le32(in16, 0)
        x[7] = le32(in16, 4)
        x[8] = le32(in16, 8)
        x[9] = le32(in16, 12)
        x[10] = SIGMA[2]
        x[11] = le32(key32, 16)
        x[12] = le32(key32, 20)
        x[13] = le32(key32, 24)
        x[14] = le32(key32, 28)
        x[15] = SIGMA[3]

        salsa20Rounds(x)

        val out = ByteArray(32)
        storeLe32(out, 0, x[0])
        storeLe32(out, 4, x[5])
        storeLe32(out, 8, x[10])
        storeLe32(out, 12, x[15])
        storeLe32(out, 16, x[6])
        storeLe32(out, 20, x[7])
        storeLe32(out, 24, x[8])
        storeLe32(out, 28, x[9])
        return out
    }

    private fun salsa20Block(key32: ByteArray, nonce8: ByteArray, counter: Long): ByteArray {
        val x = IntArray(16)
        x[0] = SIGMA[0]
        x[1] = le32(key32, 0)
        x[2] = le32(key32, 4)
        x[3] = le32(key32, 8)
        x[4] = le32(key32, 12)
        x[5] = SIGMA[1]
        x[6] = le32(nonce8, 0)
        x[7] = le32(nonce8, 4)
        x[8] = (counter and 0xffffffffL).toInt()
        x[9] = ((counter ushr 32) and 0xffffffffL).toInt()
        x[10] = SIGMA[2]
        x[11] = le32(key32, 16)
        x[12] = le32(key32, 20)
        x[13] = le32(key32, 24)
        x[14] = le32(key32, 28)
        x[15] = SIGMA[3]

        val orig = x.copyOf()
        salsa20Rounds(x)

        val out = ByteArray(64)
        for (i in 0 until 16) {
            storeLe32(out, i * 4, x[i] + orig[i])
        }
        return out
    }

    private fun salsa20Rounds(x: IntArray) {
        fun qr(a: Int, b: Int, c: Int, d: Int) {
            x[b] = x[b] xor ((x[a] + x[d]) rol 7)
            x[c] = x[c] xor ((x[b] + x[a]) rol 9)
            x[d] = x[d] xor ((x[c] + x[b]) rol 13)
            x[a] = x[a] xor ((x[d] + x[c]) rol 18)
        }
        repeat(10) {
            qr(0, 4, 8, 12)
            qr(5, 9, 13, 1)
            qr(10, 14, 2, 6)
            qr(15, 3, 7, 11)
            qr(0, 1, 2, 3)
            qr(5, 6, 7, 4)
            qr(10, 11, 8, 9)
            qr(15, 12, 13, 14)
        }
    }

    private infix fun Int.rol(bits: Int): Int = (this shl bits) or (this ushr (32 - bits))

    private fun le32(src: ByteArray, offset: Int): Int {
        return (src[offset].toInt() and 0xff) or
            ((src[offset + 1].toInt() and 0xff) shl 8) or
            ((src[offset + 2].toInt() and 0xff) shl 16) or
            ((src[offset + 3].toInt() and 0xff) shl 24)
    }

    private fun storeLe32(dst: ByteArray, offset: Int, v: Int) {
        dst[offset] = (v and 0xff).toByte()
        dst[offset + 1] = ((v ushr 8) and 0xff).toByte()
        dst[offset + 2] = ((v ushr 16) and 0xff).toByte()
        dst[offset + 3] = ((v ushr 24) and 0xff).toByte()
    }

    private val POLY_P = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5))

    private fun poly1305Mac(msg: ByteArray, key32: ByteArray): ByteArray {
        val rBytes = key32.copyOfRange(0, 16)
        rBytes[3] = (rBytes[3].toInt() and 15).toByte()
        rBytes[7] = (rBytes[7].toInt() and 15).toByte()
        rBytes[11] = (rBytes[11].toInt() and 15).toByte()
        rBytes[15] = (rBytes[15].toInt() and 15).toByte()
        rBytes[4] = (rBytes[4].toInt() and 252).toByte()
        rBytes[8] = (rBytes[8].toInt() and 252).toByte()
        rBytes[12] = (rBytes[12].toInt() and 252).toByte()

        val r = decodeLittleEndian(rBytes)
        val s = decodeLittleEndian(key32.copyOfRange(16, 32))

        var acc = BigInteger.ZERO
        var offset = 0
        while (offset < msg.size) {
            val take = minOf(16, msg.size - offset)
            val block = ByteArray(take + 1)
            System.arraycopy(msg, offset, block, 0, take)
            block[take] = 1
            val n = decodeLittleEndian(block)
            acc = acc.add(n).multiply(r).mod(POLY_P)
            offset += take
        }

        acc = acc.add(s)
        val tagFull = encodeLittleEndian32(acc)
        return tagFull.copyOfRange(0, 16)
    }

    // BLAKE2b (RFC 7693) producing 24-byte digest
    private val BLAKE2B_IV = longArrayOf(
        0x6a09e667f3bcc908L, -0x4498517a7b3558c5L, 0x3c6ef372fe94f82bL, -0x5ab00ac5a0e2c90fL,
        0x510e527fade682d1L, -0x64fa9773d4c193e1L, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L
    )

    private val BLAKE2B_SIGMA = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3)
    )

    fun blake2b24(input: ByteArray): ByteArray = blake2b(input, 24)

    fun blake2b(input: ByteArray, outLen: Int): ByteArray {
        val h = BLAKE2B_IV.copyOf()
        h[0] = h[0] xor (0x01010000L or outLen.toLong())

        var offset = 0
        var totalCompressed = 0L
        while (input.size - offset > 128) {
            totalCompressed += 128L
            compressBlake2b(h, input, offset, totalCompressed, isLast = false)
            offset += 128
        }

        val lastBlock = ByteArray(128)
        val rem = input.size - offset
        if (rem > 0) {
            System.arraycopy(input, offset, lastBlock, 0, rem)
        }
        totalCompressed += rem.toLong()
        compressBlake2b(h, lastBlock, 0, totalCompressed, isLast = true)

        val out = ByteArray(outLen)
        for (i in 0 until outLen) {
            out[i] = ((h[i / 8] ushr ((i % 8) * 8)) and 0xffL).toByte()
        }
        return out
    }

    private fun compressBlake2b(h: LongArray, block: ByteArray, offset: Int, t0: Long, isLast: Boolean) {
        val m = LongArray(16)
        for (i in 0 until 16) {
            val base = offset + i * 8
            var v = 0L
            for (b in 0 until 8) {
                v = v or ((block[base + b].toLong() and 0xffL) shl (b * 8))
            }
            m[i] = v
        }

        val v = LongArray(16)
        for (i in 0 until 8) v[i] = h[i]
        for (i in 0 until 8) v[i + 8] = BLAKE2B_IV[i]
        v[12] = v[12] xor t0
        if (isLast) v[14] = v[14] xor -1L

        fun g(a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
            v[a] = v[a] + v[b] + x
            v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
            v[c] = v[c] + v[d]
            v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
            v[a] = v[a] + v[b] + y
            v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
            v[c] = v[c] + v[d]
            v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
        }

        for (r in 0 until 12) {
            val s = BLAKE2B_SIGMA[r]
            g(0, 4, 8, 12, m[s[0]], m[s[1]])
            g(1, 5, 9, 13, m[s[2]], m[s[3]])
            g(2, 6, 10, 14, m[s[4]], m[s[5]])
            g(3, 7, 11, 15, m[s[6]], m[s[7]])
            g(0, 5, 10, 15, m[s[8]], m[s[9]])
            g(1, 6, 11, 12, m[s[10]], m[s[11]])
            g(2, 7, 8, 13, m[s[12]], m[s[13]])
            g(3, 4, 9, 14, m[s[14]], m[s[15]])
        }

        for (i in 0 until 8) {
            h[i] = h[i] xor v[i] xor v[i + 8]
        }
    }
}
