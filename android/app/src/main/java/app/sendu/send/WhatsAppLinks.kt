package app.sendu.send

import java.net.URLEncoder

/** WhatsApp's official click-to-chat link: opens that person's chat with the text typed, never sends. */
object WhatsAppLinks {
    fun chat(phoneE164: String, text: String): String {
        val digits = phoneE164.filter(Char::isDigit)
        require(digits.length in 7..15) { "not a phone number" }
        return "https://wa.me/$digits?text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    }

    /** "Riya, Aman and 2 more" for the live pill and confirmations. */
    fun names(names: List<String>, max: Int = 2): String = when {
        names.isEmpty() -> "Decide later"
        names.size <= max -> names.joinToString(" and ")
        else -> names.take(max).joinToString(", ") + " and ${names.size - max} more"
    }
}
