package com.example.xiyu

import com.example.xiyu.data.model.FileEntry
import com.example.xiyu.util.SealedBoxCrypto
import com.example.xiyu.util.UploadGarbageFilter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64

class SealedBoxCryptoTest {

    @Test
    fun `x25519 matches RFC 7748 test vector`() {
        // RFC 7748 Section 5.2 first test vector
        val scalar = hexToBytes("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4")
        val uCoord = hexToBytes("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")
        val expected = hexToBytes("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552")

        val actual = SealedBoxCrypto.x25519(scalar, uCoord)
        assertArrayEquals(expected, actual)
    }

    @Test
    fun `sealedBox seal and openSealed roundtrip works for ASCII and UTF8 secrets`() {
        val rng = SecureRandom()
        val recipientPriv = ByteArray(32).also { rng.nextBytes(it) }
        val recipientPub = SealedBoxCrypto.x25519ScalarBaseMult(recipientPriv)

        val secretValues = listOf(
            "a",
            "ghp_super_secret_token_1234567890",
            "MIICXAIBAAKBgQC...multilinestring\nline2=val==\n🔐🚀⚡",
            "x".repeat(250)
        )

        secretValues.forEach { secret ->
            val plainBytes = secret.toByteArray(Charsets.UTF_8)
            val sealed = SealedBoxCrypto.seal(plainBytes, recipientPub, rng)
            assertEquals(plainBytes.size + 48, sealed.size)

            val decrypted = SealedBoxCrypto.openSealed(sealed, recipientPub, recipientPriv)
            assertArrayEquals(plainBytes, decrypted)
            assertEquals(secret, String(decrypted, Charsets.UTF_8))
        }
    }

    @Test
    fun `sealBase64 produces valid base64 with 48 byte overhead`() {
        val rng = SecureRandom()
        val recipientPriv = ByteArray(32).also { rng.nextBytes(it) }
        val recipientPub = SealedBoxCrypto.x25519ScalarBaseMult(recipientPriv)
        val pubB64 = Base64.getEncoder().encodeToString(recipientPub)

        val payload = "android_keystore_secret_value_2026"
        val sealedB64 = SealedBoxCrypto.sealBase64(payload, pubB64)
        val raw = Base64.getDecoder().decode(sealedB64)

        assertEquals(payload.toByteArray(Charsets.UTF_8).size + 48, raw.size)
        val decrypted = SealedBoxCrypto.openSealed(raw, recipientPub, recipientPriv)
        assertEquals(payload, String(decrypted, Charsets.UTF_8))
    }

    @Test(expected = SecurityException::class)
    fun `openSealed rejects tampered ciphertext`() {
        val rng = SecureRandom()
        val recipientPriv = ByteArray(32).also { rng.nextBytes(it) }
        val recipientPub = SealedBoxCrypto.x25519ScalarBaseMult(recipientPriv)

        val sealed = SealedBoxCrypto.seal("my-secret-value".toByteArray(), recipientPub, rng)
        sealed[sealed.lastIndex] = (sealed[sealed.lastIndex].toInt() xor 0x01).toByte()
        SealedBoxCrypto.openSealed(sealed, recipientPub, recipientPriv)
    }

    @Test
    fun `uploadGarbageFilter flags heavy build folders and oversized files`() {
        val entries = listOf(
            FileEntry("src/MainActivity.kt", "", size = 4096L),
            FileEntry("node_modules/lodash/index.js", "", size = 1024L),
            FileEntry("app/build/outputs/apk/app-debug.apk", "", size = 30L * 1024L * 1024L),
            FileEntry(".gradle/8.7/cache.bin", "", size = 55L * 1024L * 1024L),
            FileEntry(".git/objects/pack/pack.idx", "", size = 2048L),
            FileEntry("assets/big_model.bin", "", size = 26L * 1024L * 1024L)
        )

        val scan = UploadGarbageFilter.scanEntries(entries)
        assertEquals(6, scan.totalFiles)
        assertTrue(scan.garbagePaths.contains("node_modules/lodash/index.js"))
        assertTrue(scan.garbagePaths.contains("app/build/outputs/apk/app-debug.apk"))
        assertTrue(scan.garbagePaths.contains(".gradle/8.7/cache.bin"))
        assertTrue(scan.garbagePaths.contains(".git/objects/pack/pack.idx"))
        assertFalse(scan.garbagePaths.contains("src/MainActivity.kt"))
        assertFalse(scan.garbagePaths.contains("assets/big_model.bin"))
        assertTrue(scan.oversizedWarningPaths.contains("assets/big_model.bin"))
        assertTrue(scan.overLimitPaths.contains(".gradle/8.7/cache.bin"))
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
