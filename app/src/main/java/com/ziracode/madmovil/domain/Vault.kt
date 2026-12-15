package com.ziracode.madmovil.domain

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Favourites sync vault, byte-compatible with the web (madmovil_web
 * src/lib/vault.ts): a 24-character secret code (Crockford base32, 120
 * bits) → HKDF-SHA256 → a Bearer token and an AES-GCM-256 key. The server
 * only ever sees the token and an opaque encrypted blob.
 */
object Vault {

    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val SECRET_LENGTH = 24
    private const val MASTER_BYTES = 15
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** Clear JSON limit, as the web: 12 KB of base64 ≈ 9 KB of plain text. */
    const val MAX_CLEAR_BYTES = 9000
    const val MAX_PAYLOAD_B64_CHARS = 12 * 1024

    private val random = SecureRandom()

    class Keys(val authToken: String, internal val encKey: ByteArray)

    class Sealed(val payload: String, val nonce: String)

    /** New random code: 15 bytes → 24 characters. */
    fun generateSecret(): String = encodeSecret(ByteArray(MASTER_BYTES).also(random::nextBytes))

    /** Groups of four for display: XXXX-XXXX-XXXX-XXXX-XXXX-XXXX. */
    fun format(secret: String): String = secret.chunked(4).joinToString("-")

    /**
     * Canonical code from what the user typed or pasted (also the web's
     * `#sync=` link): upper case, no spaces or dashes, O→0 and I/L→1.
     * Null if it is not a valid code.
     */
    fun normalize(input: String): String? {
        val fromLink = input.substringAfter("#sync=", input)
        val clean = buildString {
            for (ch in fromLink.uppercase()) {
                when (ch) {
                    ' ', '-', '\n', '\t', '\r' -> Unit
                    'O' -> append('0')
                    'I', 'L' -> append('1')
                    else -> append(ch)
                }
            }
        }
        return clean.takeIf { it.length == SECRET_LENGTH && it.all { ch -> ch in ALPHABET } }
    }

    fun deriveKeys(secret: String): Keys {
        val master = decodeSecret(secret)
        val auth = hkdf(master, "madmovil:favorites:v1:auth".toByteArray(Charsets.UTF_8), 32)
        val enc = hkdf(master, "madmovil:favorites:v1:enc".toByteArray(Charsets.UTF_8), 32)
        return Keys(Base64.encodeUrl(auth), enc)
    }

    /** AES-GCM with a fresh random 96-bit IV every time (never reuse a nonce). */
    fun seal(keys: Keys, json: String): Sealed = seal(keys, json, ByteArray(IV_BYTES).also(random::nextBytes))

    internal fun seal(keys: Keys, json: String, iv: ByteArray): Sealed {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keys.encKey, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val out = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        return Sealed(Base64.encode(out), Base64.encode(iv))
    }

    /** Throws [CorruptVault] if the blob was not sealed with these keys. */
    fun open(keys: Keys, payload: String, nonce: String): String = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.encKey, "AES"), GCMParameterSpec(TAG_BITS, Base64.decode(nonce)))
        String(cipher.doFinal(Base64.decode(payload)), Charsets.UTF_8)
    } catch (e: java.security.GeneralSecurityException) {
        throw CorruptVault(e)
    } catch (e: IllegalArgumentException) {
        throw CorruptVault(e)
    }

    class CorruptVault(cause: Throwable) : Exception(cause)

    internal fun decodeSecret(secret: String): ByteArray {
        require(secret.length == SECRET_LENGTH) { "invalid secret" }
        val out = ByteArray(MASTER_BYTES)
        var value = 0
        var bits = 0
        var pos = 0
        for (ch in secret) {
            val idx = ALPHABET.indexOf(ch)
            require(idx >= 0) { "invalid secret" }
            value = (value shl 5) or idx
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out[pos++] = ((value ushr bits) and 0xff).toByte()
            }
        }
        return out
    }

    private fun encodeSecret(bytes: ByteArray): String = buildString {
        var value = 0
        var bits = 0
        for (b in bytes) {
            value = (value shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                append(ALPHABET[(value ushr bits) and 31])
            }
        }
    }

    /** RFC 5869 with an empty salt (WebCrypto's `salt: new Uint8Array(0)`). */
    private fun hkdf(ikm: ByteArray, info: ByteArray, length: Int): ByteArray {
        val extract = Mac.getInstance("HmacSHA256")
        extract.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = extract.doFinal(ikm)
        val expand = Mac.getInstance("HmacSHA256")
        expand.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = java.io.ByteArrayOutputStream()
        var block = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            expand.update(block)
            expand.update(info)
            expand.update(counter.toByte())
            block = expand.doFinal()
            out.write(block)
            counter++
        }
        return out.toByteArray().copyOf(length)
    }
}

/** Base64 without android.util (JVM tests) nor java.util.Base64 (API 26). */
internal object Base64 {
    private const val STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** Standard, padded: what the web's btoa produces and the server validates. */
    fun encode(bytes: ByteArray): String = buildString {
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xff
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xff else -1
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xff else -1
            append(STD[b0 ushr 2])
            append(STD[((b0 and 3) shl 4) or ((if (b1 < 0) 0 else b1) ushr 4)])
            append(if (b1 < 0) '=' else STD[((b1 and 15) shl 2) or ((if (b2 < 0) 0 else b2) ushr 6)])
            append(if (b2 < 0) '=' else STD[b2 and 63])
            i += 3
        }
    }

    /** URL-safe without padding (the vault's Bearer token). */
    fun encodeUrl(bytes: ByteArray): String = encode(bytes).replace('+', '-').replace('/', '_').trimEnd('=')

    /** Accepts standard and URL-safe, with or without padding. */
    fun decode(text: String): ByteArray {
        val clean = text.trim().trimEnd('=').replace('-', '+').replace('_', '/')
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var value = 0
        var bits = 0
        for (ch in clean) {
            val idx = STD.indexOf(ch)
            require(idx >= 0) { "invalid base64" }
            value = (value shl 6) or idx
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((value ushr bits) and 0xff)
            }
        }
        return out.toByteArray()
    }
}
