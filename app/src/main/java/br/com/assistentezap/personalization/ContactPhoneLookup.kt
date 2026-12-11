package br.com.assistentezap.personalization

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import br.com.assistentezap.nlu.Normalizer

/** Abre a conversa pelo telefone do contato (TD-10, rota 2). Só contatos individuais; requer READ_CONTACTS. */
class ContactPhoneLookup(private val context: Context) {

    fun phoneFor(name: String): String? = runCatching {
        val key = Normalizer.key(name)
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (Normalizer.key(c.getString(0).orEmpty()) == key) return@runCatching normalize(c.getString(1).orEmpty())
            }
            null
        }
    }.getOrNull()

    companion object {
    /** Dígitos com DDI. Números brasileiros sem DDI (10–11 dígitos) recebem 55 (suposição documentada). */
    fun normalize(raw: String): String? {
        val digits = raw.filter { it.isDigit() }.trimStart('0')
        return when {
            raw.trim().startsWith("+") && digits.length >= 10 -> digits
            digits.length in 10..11 -> "55$digits"
            digits.length >= 12 -> digits
            else -> null
        }
    }
    }

    /** Dispara o link do WhatsApp; true se a activity abriu. */
    fun open(name: String, start: (Intent) -> Boolean): Boolean {
        val phone = phoneFor(name) ?: return false
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$phone")).setPackage("com.whatsapp")
        return start(i)
    }
}
