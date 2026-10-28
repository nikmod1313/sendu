package app.sendu.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.goterl.lazysodium.SodiumAndroid
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import android.util.Base64

/** Same vectors as the JVM test, but on the real native libsodium + Keystore of the device. */
@RunWith(AndroidJUnit4::class)
class DeviceCryptoTest {
    private val crypto = SenduCrypto(SodiumAndroid())
    private val vectors = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("test-vectors.json").bufferedReader().readText(),
    )

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun pattern(n: Int) = ByteArray(n) { i -> ((i * 31 + 7) and 0xff).toByte() }

    @Test
    fun decryptsSharedVectorsAndRejectsTampering() {
        val files = vectors.getJSONArray("files")
        for (i in 0 until files.length()) {
            val v = files.getJSONObject(i)
            val ct = Base64.decode(v.getString("ciphertextB64"), Base64.DEFAULT)
            val key = hex(v.getString("keyHex"))
            val ad = "sendu/v1/${v.getString("ad")}".toByteArray()
            assertArrayEquals(pattern(v.getInt("plaintextLength")), crypto.decryptBytes(ct, key, ad))
            val bad = ct.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
            assertThrows(DecryptException::class.java) { crypto.decryptBytes(bad, key, ad) }
        }
    }

    @Test
    fun keystoreWrapRoundTrips() {
        val keys = KeyWrapper()
        val k = crypto.newKey()
        val wrapped = keys.wrap(k)
        assertArrayEquals(k, keys.unwrap(wrapped))
        wrapped[wrapped.size - 1] = (wrapped[wrapped.size - 1].toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { keys.unwrap(wrapped) }
    }
}
