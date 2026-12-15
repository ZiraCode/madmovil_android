package com.ziracode.madmovil.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The vault must open what the web sealed and vice versa. The vector was
 * produced with WebCrypto in Node running the exact steps of
 * madmovil_web src/lib/vault.ts (fixed code and IV).
 */
class VaultTest {

    private val secret = "7K3M9QX2C8VJ4RTW1N6PH5BD"
    private val webAuthToken = "34I2j9b1mzPSjCUELE3QVSAuXNLKvQ7M3qugD2V5Yik"
    private val webNonce = "AQIDBAUGBwgJCgsM"
    private val webPayload =
        "4zB1AowNx+y5/Wuyrv+qwoFLdscOh3dR4QCUT2EcKCLnZhlpiHxplAnMuthFOWMCVX93Tb2RKD/i33ubeMMARw6Q4qNSFBZlkcqCtqK8kajWNs/" +
            "UzdcQo9m5yYySgfJ0DE+MkWAVyfHEYthhOqpGAVCDZ2ygPhudE8gf0qoRXeDdIVeWdgTUvveOChSE12hu9yfkhQD6AzzrTtwd9u7c6l0cDYEi9aM7" +
            "hwH881BM9WzLFSDmfurX1kMJtMbZsZlKwgvRWeFnOycEkQbx4StTYqD602Wp2UsH63k4+S7bPAGDeTluFyyPo8RAFGwmbAEw7dnAo0EMGv7G72Qsa" +
            "em61/TXgCPcbIetd7sDGUCqmovIRCx/9o4I2l/rHzjXkbWTaoR5sMuY2KY0GzWD6LZFBHhE"
    private val webJson =
        """{"version":1,"exportedAt":"2026-12-13T10:00:00.000Z","favorites":[{"stopId":"72","name":"Cibeles-Casa de América",""" +
            """"alias":"Trabajo","lines":["5","150"],"savedAt":"2026-12-01T08:30:00.123Z"},{"stopId":"crtm:4_279","name":"Sol",""" +
            """"alias":null,"lines":[],"savedAt":"2026-11-20T19:00:00.000Z"}]}"""

    @Test
    fun derivesTheWebsToken() {
        assertEquals("PMdE36JiNyJjXA1NaJVt", Base64.encode(Vault.decodeSecret(secret)))
        assertEquals(webAuthToken, Vault.deriveKeys(secret).authToken)
    }

    @Test
    fun opensWhatTheWebSealedAndSealsTheSame() {
        val keys = Vault.deriveKeys(secret)
        val json = Vault.open(keys, webPayload, webNonce)
        assertEquals(webJson, json)
        assertEquals(2, Favorites.parseBackup(json).size)

        val sealed = Vault.seal(keys, webJson, Base64.decode(webNonce))
        assertEquals(webPayload, sealed.payload)
        assertEquals(webNonce, sealed.nonce)
    }

    @Test
    fun wrongCodeOrTamperedBlobIsCorrupt() {
        val other = Vault.deriveKeys(Vault.generateSecret())
        assertTrue(runCatching { Vault.open(other, webPayload, webNonce) }.exceptionOrNull() is Vault.CorruptVault)
        val tampered = "A" + webPayload.drop(1)
        val keys = Vault.deriveKeys(secret)
        assertTrue(runCatching { Vault.open(keys, tampered, webNonce) }.exceptionOrNull() is Vault.CorruptVault)
    }

    @Test
    fun randomSealsRoundTripWithFreshNonces() {
        val keys = Vault.deriveKeys(secret)
        val a = Vault.seal(keys, webJson)
        val b = Vault.seal(keys, webJson)
        assertFalse(a.nonce == b.nonce)
        assertEquals(webJson, Vault.open(keys, a.payload, a.nonce))
        assertEquals(12, Base64.decode(a.nonce).size)
    }

    @Test
    fun newCodesAreValidAndStable() {
        repeat(50) {
            val code = Vault.generateSecret()
            assertEquals(24, code.length)
            assertEquals(code, Vault.normalize(Vault.format(code)))
        }
    }

    @Test
    fun normalizeAcceptsWhatPeopleTypeAndTheWebLink() {
        assertEquals(secret, Vault.normalize("7k3m-9qx2-c8vj-4rtw-1n6p-h5bd"))
        assertEquals(secret, Vault.normalize(" 7K3M 9QX2 C8VJ 4RTW 1N6P H5BD\n"))
        assertEquals(secret, Vault.normalize("https://madmovil.es/favoritos#sync=7K3M-9QX2-C8VJ-4RTW-1N6P-H5BD"))
        // Crockford ambiguities: O→0, I/L→1.
        assertEquals("0000000000000000000000001".drop(1), Vault.normalize("OOOOOOOOOOOOOOOOOOOOOOOI".replace('I', 'L')))
        assertNull(Vault.normalize("7K3M9QX2C8VJ4RTW1N6PH5B"))
        assertNull(Vault.normalize("7K3M9QX2C8VJ4RTW1N6PH5BU"))
    }

    @Test
    fun base64MatchesBtoaAndUrlForm() {
        val bytes = byteArrayOf(-5, -1, 0, 1, 2)
        assertEquals("+/8AAQI=", Base64.encode(bytes))
        assertEquals("-_8AAQI", Base64.encodeUrl(bytes))
        assertArrayEquals(bytes, Base64.decode("-_8AAQI"))
        assertArrayEquals(bytes, Base64.decode("+/8AAQI="))
        assertEquals("", Base64.encode(ByteArray(0)))
    }

    @Test
    fun sameIgnoresOrderButNotContent() {
        val list = Favorites.parseBackup(webJson)
        assertTrue(Favorites.same(list, list.reversed()))
        assertFalse(Favorites.same(list, list.take(1)))
        assertFalse(Favorites.same(list, list.map { it.copy(lines = it.lines + "27") }))
        assertFalse(Favorites.same(list, list.map { it.copy(savedAt = "2026-12-13T00:00:00.000Z") }))
    }
}
