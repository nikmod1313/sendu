package app.sendu.crypto

import com.goterl.lazysodium.SodiumJava
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

@Serializable
private data class FileVector(val name: String, val keyHex: String, val ad: String, val plaintextLength: Int, val ciphertextB64: String)

@Serializable
private data class ManifestVector(val keyHex: String, val ciphertextB64: String)

@Serializable
private data class Vectors(val files: List<FileVector>, val manifest: ManifestVector)

/** Proves the Android implementation reads exactly what the web/TypeScript implementation writes. */
class SenduCryptoTest {
    private val crypto = SenduCrypto(SodiumJava())
    private val json = Json { ignoreUnknownKeys = true }
    private val vectors: Vectors = json.decodeFromString(
        javaClass.classLoader!!.getResource("test-vectors.json")!!.readText(),
    )

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun b64(s: String) = Base64.getDecoder().decode(s)
    private fun pattern(n: Int) = ByteArray(n) { i -> ((i * 31 + 7) and 0xff).toByte() }
    private fun adOf(id: String) = "sendu/v1/$id".toByteArray()

    @Test
    fun decryptsEverySharedVector() {
        for (v in vectors.files) {
            val ct = b64(v.ciphertextB64)
            assertEquals(v.name, SenduCrypto.ciphertextSize(v.plaintextLength.toLong()), ct.size.toLong())
            assertArrayEquals(v.name, pattern(v.plaintextLength), crypto.decryptBytes(ct, hex(v.keyHex), adOf(v.ad)))
        }
    }

    @Test
    fun decryptsSharedManifest() {
        val plain = crypto.decryptBytes(b64(vectors.manifest.ciphertextB64), hex(vectors.manifest.keyHex), Ad.manifest())
        val text = String(plain)
        assert(text.contains("\"memoryName\":\"Sat 26 Oct\"")) { text }
    }

    @Test
    fun roundTripsAllBoundarySizes() {
        val key = crypto.newKey()
        for (n in listOf(0, 1, 65535, 65536, 65537, 3 * 65536, 300_001)) {
            val ct = crypto.encryptBytes(pattern(n), key, Ad.original("x"))
            assertEquals(SenduCrypto.ciphertextSize(n.toLong()), ct.size.toLong())
            assertArrayEquals(pattern(n), crypto.decryptBytes(ct, key, Ad.original("x")))
        }
    }

    @Test
    fun anyFlippedByteFails() {
        val v = vectors.files.first { it.name == "multi-chunk" }
        val ct = b64(v.ciphertextB64)
        for (pos in listOf(0, 23, 24, 100, 65536 + 40, ct.size - 1)) {
            val bad = ct.copyOf().also { it[pos] = (it[pos].toInt() xor 1).toByte() }
            assertThrows(DecryptException::class.java) { crypto.decryptBytes(bad, hex(v.keyHex), adOf(v.ad)) }
        }
    }

    @Test
    fun truncationAndSwapsFail() {
        val v = vectors.files.first { it.name == "multi-chunk" }
        val ct = b64(v.ciphertextB64)
        assertThrows(DecryptException::class.java) {
            crypto.decryptBytes(ct.copyOf(24 + 2 * (65536 + 17)), hex(v.keyHex), adOf(v.ad))
        }
        assertThrows(DecryptException::class.java) { crypto.decryptBytes(ct, hex(v.keyHex), Ad.thumb("other")) }
        assertThrows(DecryptException::class.java) { crypto.decryptBytes(ct, crypto.newKey(), adOf(v.ad)) }
    }
}
