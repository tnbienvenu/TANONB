package ci.optimum.razrmessages.telephony

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone as ContactPhone
import ci.optimum.razrmessages.core.TextSearch
import ci.optimum.razrmessages.data.Contact
import java.util.concurrent.ConcurrentHashMap

/** Lecture seule, et seulement si READ_CONTACTS est accordée. */
class ContactResolver(private val context: Context) {
    private val names = ConcurrentHashMap<String, String>()

    fun clear() = names.clear()

    fun name(address: String): String {
        if (!Role.granted(context, Manifest.permission.READ_CONTACTS)) return address
        return names.getOrPut(address) {
            runCatching {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
                context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: address
        }
    }

    fun search(query: String): List<Contact> {
        if (!Role.granted(context, Manifest.permission.READ_CONTACTS)) return emptyList()
        val result = mutableListOf<Contact>()
        context.contentResolver.query(
            ContactPhone.CONTENT_URI,
            arrayOf(ContactPhone.DISPLAY_NAME, ContactPhone.NUMBER, ContactPhone.TYPE, ContactPhone.LABEL),
            null, null, "${ContactPhone.DISPLAY_NAME} ASC",
        )?.use { c ->
            while (c.moveToNext() && result.size < 30) {
                val name = c.getString(0) ?: continue
                val number = c.getString(1) ?: continue
                if (TextSearch.matches(query, name, number)) {
                    val type = ContactPhone.getTypeLabel(context.resources, c.getInt(2), c.getString(3)).toString()
                    result += Contact(name, number, type)
                }
            }
        }
        return result.distinctBy { it.name to ci.optimum.razrmessages.core.Phone.normalize(it.number) }
    }
}
