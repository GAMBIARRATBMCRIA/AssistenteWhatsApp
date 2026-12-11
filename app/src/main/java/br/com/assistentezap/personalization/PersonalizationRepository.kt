package br.com.assistentezap.personalization

import android.content.Context
import android.provider.ContactsContract
import br.com.assistentezap.data.AliasEntity
import br.com.assistentezap.data.AppDatabase
import br.com.assistentezap.data.ContactEntity
import br.com.assistentezap.data.CorrectionEntity
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import br.com.assistentezap.nlu.Normalizer
import br.com.assistentezap.nlu.Phonetics

/** Léxico N1 (contatos + apelidos explícitos) em Room. Snapshot em memória atualizado por [refresh]. */
class PersonalizationRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : LexiconProvider, AliasWriter {

    @Volatile private var snapshot: List<LexiconEntry> = emptyList()

    override fun entries(): List<LexiconEntry> = snapshot

    suspend fun refresh() {
        val aliases = db.aliases().all().groupBy { it.contactId }
        snapshot = db.contacts().all().map { c ->
            LexiconEntry(c.id, c.displayName, aliases[c.id].orEmpty().map { it.alias })
        }
    }

    /** Importa nomes dos contatos do sistema (READ_CONTACTS). Não duplica por nome normalizado. */
    suspend fun importSystemContacts(): Int {
        var added = 0
        runCatching {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0)?.trim().orEmpty()
                    val key = Normalizer.key(name)
                    if (key.isEmpty() || db.contacts().findByNormalized(key).isNotEmpty()) continue
                    db.contacts().upsert(ContactEntity(displayName = name, normalizedName = key, phoneticKey = Phonetics.key(key), whatsappChatKey = null))
                    added++
                }
            }
        }.onFailure { Logger.w("Personalization", "importação de contatos falhou", it) }
        refresh()
        Logger.i("Personalization", "contatos importados: $added; total ${snapshot.size}")
        return added
    }

    override suspend fun saveAlias(alias: String, contactId: Long) {
        val key = Normalizer.key(alias)
        if (key.isEmpty()) return
        val now = clock()
        db.aliases().upsert(AliasEntity(alias = alias.trim(), normalizedAlias = key, contactId = contactId, source = "EXPLICIT", confidence = 1f, updatedAt = now))
        val name = snapshot.firstOrNull { it.contactId == contactId }?.displayName ?: contactId.toString()
        db.corrections().insert(CorrectionEntity(heard = alias.trim(), meant = name, kind = "ALIAS", createdAt = now))
        refresh()
    }
}

/** Une várias fontes de léxico (ex.: contatos reais + demonstração). */
class CompositeLexicon(private vararg val sources: LexiconProvider) : LexiconProvider {
    override fun entries(): List<LexiconEntry> = sources.flatMap { it.entries() }
}
