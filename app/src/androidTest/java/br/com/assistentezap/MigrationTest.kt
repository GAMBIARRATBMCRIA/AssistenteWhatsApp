package br.com.assistentezap

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.assistentezap.data.AppDatabase
import br.com.assistentezap.data.MIGRATION_1_2
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** v1 → v2 (memória fonética): preserva contatos/apelidos/correções existentes e cria as tabelas novas vazias. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun migrate1To2_keepsExistingData_andCreatesPhoneticTables() {
        helper.createDatabase(DB, 1).apply {
            execSQL("INSERT INTO contact (displayName, normalizedName, phoneticKey, whatsappChatKey) VALUES ('Maria Silva', 'maria silva', 'mrslf', NULL)")
            execSQL("INSERT INTO alias (alias, normalizedAlias, contactId, source, confidence, updatedAt) VALUES ('Mari', 'mari', 1, 'EXPLICIT', 1.0, 1)")
            execSQL("INSERT INTO correction (heard, meant, kind, createdAt) VALUES ('Mari', 'Maria Silva', 'ALIAS', 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(DB, 2, true, MIGRATION_1_2)
        for (t in listOf("contact", "alias", "correction")) db.query("SELECT COUNT(*) FROM $t").use { it.moveToFirst(); assertEquals(t, 1, it.getInt(0)) }
        for (t in listOf("phonetic_variant", "phonetic_event", "contact_usage")) db.query("SELECT COUNT(*) FROM $t").use { it.moveToFirst(); assertEquals(t, 0, it.getInt(0)) }
    }

    private companion object { const val DB = "migration-test" }
}
