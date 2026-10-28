package app.sendu.people

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import app.sendu.data.Person
import java.util.Locale

/** Reads people with phone numbers from the phone's contacts. Read-only; nothing leaves the phone. */
class ContactsSource(private val context: Context) {

    fun hasPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Starred first, then alphabetical; filtered by name or number when [query] is set. One entry per number. */
    fun search(query: String, limit: Int = 60): List<Person> {
        if (!hasPermission()) return emptyList()
        val q = query.trim()
        val selection = if (q.isEmpty()) null else "${Phone.DISPLAY_NAME_PRIMARY} LIKE ? OR ${Phone.NUMBER} LIKE ?"
        val args = if (q.isEmpty()) null else arrayOf("%$q%", "%$q%")
        val country = countryIso()
        val out = LinkedHashMap<String, Person>()
        context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.NORMALIZED_NUMBER),
            selection, args,
            "${Phone.STARRED} DESC, ${Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC",
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                val name = c.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                val e164 = toE164(c.getString(2), c.getString(1), country) ?: continue
                out.putIfAbsent(e164, Person(name, e164))
            }
        }
        return out.values.toList()
    }

    private fun countryIso(): String {
        val tm = context.getSystemService(TelephonyManager::class.java)
        return listOfNotNull(tm?.simCountryIso, tm?.networkCountryIso, Locale.getDefault().country)
            .firstOrNull { it.isNotBlank() }?.uppercase() ?: "US"
    }

    companion object {
        /** Contacts already store an E.164 form for most numbers; otherwise format with the phone's country. */
        fun toE164(normalized: String?, raw: String?, countryIso: String): String? {
            normalized?.takeIf { it.startsWith("+") && it.length >= 8 }?.let { return it }
            val formatted = raw?.let { PhoneNumberUtils.formatNumberToE164(it, countryIso) }
            return formatted?.takeIf { it.startsWith("+") && it.length >= 8 }
        }
    }
}
