package app.sendu.crypto

import com.goterl.lazysodium.Sodium
import com.goterl.lazysodium.interfaces.SecretStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

class DecryptException(message: String) : Exception(message)

/** Associated data per file, identical to shared/src/index.ts `adFor`. Prevents swapping one file for another. */
object Ad {
    fun original(itemId: String) = "sendu/v1/$itemId/original".toByteArray()
    fun thumb(itemId: String) = "sendu/v1/$itemId/thumb".toByteArray()
    fun manifest() = "sendu/v1/manifest".toByteArray()
}

/**
 * Sendu file format v1 (see shared/CRYPTO.md): libsodium secretstream xchacha20poly1305,
 * 64 KiB plaintext chunks, fresh header per file. Streams, so large videos never sit in memory.
 */
class SenduCrypto(private val sodium: Sodium) {

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { sodium.randombytes_buf(it, it.size) }

    /** Encrypts all of [input] into [output]. Returns the plaintext length. */
    fun encrypt(input: InputStream, output: OutputStream, key: ByteArray, ad: ByteArray): Long {
        require(key.size == KEY_BYTES)
        val state = SecretStream.State()
        val header = ByteArray(HEADER_BYTES)
        check(sodium.crypto_secretstream_xchacha20poly1305_init_push(state, header, key) == 0) { "init_push failed" }
        output.write(header)

        var cur = ByteArray(CHUNK_SIZE)
        var next = ByteArray(CHUNK_SIZE)
        val cipher = ByteArray(CHUNK_SIZE + ABYTES)
        var curLen = readUpTo(input, cur)
        var total = 0L
        while (true) {
            // Read ahead so the last chunk can carry TAG_FINAL, even when the file is an exact multiple of 64 KiB.
            val nextLen = if (curLen == CHUNK_SIZE) readUpTo(input, next) else 0
            val final = nextLen == 0
            val rc = sodium.crypto_secretstream_xchacha20poly1305_push(
                state, cipher, null, cur, curLen.toLong(), ad, ad.size.toLong(), if (final) TAG_FINAL else TAG_MESSAGE,
            )
            check(rc == 0) { "push failed" }
            output.write(cipher, 0, curLen + ABYTES)
            total += curLen
            if (final) return total
            val t = cur; cur = next; next = t
            curLen = nextLen
        }
    }

    /** Decrypts [input] into [output]; throws [DecryptException] on tampering or truncation. */
    fun decrypt(input: InputStream, output: OutputStream, key: ByteArray, ad: ByteArray) {
        val header = ByteArray(HEADER_BYTES)
        if (readUpTo(input, header) != HEADER_BYTES) throw DecryptException("truncated: no header")
        val state = SecretStream.State()
        if (sodium.crypto_secretstream_xchacha20poly1305_init_pull(state, header, key) != 0) throw DecryptException("bad header")

        val cipher = ByteArray(CHUNK_SIZE + ABYTES)
        val plain = ByteArray(CHUNK_SIZE)
        val tag = ByteArray(1)
        val plainLen = LongArray(1)
        var sawFinal = false
        while (true) {
            val n = readUpTo(input, cipher)
            if (n == 0) break
            if (sawFinal) throw DecryptException("data after final chunk")
            if (n < ABYTES) throw DecryptException("chunk too short")
            val rc = sodium.crypto_secretstream_xchacha20poly1305_pull(
                state, plain, plainLen, tag, cipher, n.toLong(), ad, ad.size.toLong(),
            )
            if (rc != 0) throw DecryptException("authentication failed")
            when (tag[0]) {
                TAG_FINAL -> sawFinal = true
                TAG_MESSAGE -> Unit
                else -> throw DecryptException("unexpected tag")
            }
            output.write(plain, 0, plainLen[0].toInt())
        }
        if (!sawFinal) throw DecryptException("truncated: missing final chunk")
    }

    fun encryptBytes(plain: ByteArray, key: ByteArray, ad: ByteArray): ByteArray =
        ByteArrayOutputStream(ciphertextSize(plain.size.toLong()).toInt()).also {
            encrypt(ByteArrayInputStream(plain), it, key, ad)
        }.toByteArray()

    fun decryptBytes(cipher: ByteArray, key: ByteArray, ad: ByteArray): ByteArray =
        ByteArrayOutputStream().also { decrypt(ByteArrayInputStream(cipher), it, key, ad) }.toByteArray()

    companion object {
        const val CHUNK_SIZE = 64 * 1024
        const val HEADER_BYTES = 24
        const val ABYTES = 17
        const val KEY_BYTES = 32
        const val TAG_MESSAGE: Byte = 0
        const val TAG_FINAL: Byte = 3

        fun ciphertextSize(plainLen: Long): Long {
            val chunks = maxOf(1L, (plainLen + CHUNK_SIZE - 1) / CHUNK_SIZE)
            return HEADER_BYTES + plainLen + chunks * ABYTES
        }

        private fun readUpTo(input: InputStream, buf: ByteArray): Int {
            var off = 0
            while (off < buf.size) {
                val r = input.read(buf, off, buf.size - off)
                if (r < 0) break
                off += r
            }
            return off
        }
    }
}
