package app.sendu.send

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WhatsAppLinksTest {
    @Test
    fun buildsClickToChatWithEncodedText() {
        val url = WhatsAppLinks.chat("+91 98765-43210", "Goa trip — 4 photos: https://x.dev/m/abc#k=Zz_-&v=1")
        assertEquals(
            "https://wa.me/919876543210?text=Goa%20trip%20%E2%80%94%204%20photos%3A%20https%3A%2F%2Fx.dev%2Fm%2Fabc%23k%3DZz_-%26v%3D1",
            url,
        )
    }

    @Test
    fun keepsTheKeyFragmentIntactAfterDecoding() {
        val link = "https://sendu.dev/m/AbC_-123#k=a+b/c_-&v=1"
        val encoded = WhatsAppLinks.chat("+14155550123", link).substringAfter("text=")
        assertEquals(link, java.net.URLDecoder.decode(encoded, "UTF-8"))
    }

    @Test
    fun rejectsNonNumbers() {
        assertThrows(IllegalArgumentException::class.java) { WhatsAppLinks.chat("+12", "x") }
    }

    @Test
    fun summarisesNames() {
        assertEquals("Decide later", WhatsAppLinks.names(emptyList()))
        assertEquals("Riya and Aman", WhatsAppLinks.names(listOf("Riya", "Aman")))
        assertEquals("Riya, Aman and 2 more", WhatsAppLinks.names(listOf("Riya", "Aman", "Maa", "Papa")))
    }
}
