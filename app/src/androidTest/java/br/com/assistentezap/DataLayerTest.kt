package br.com.assistentezap

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.assistentezap.data.AliasEntity
import br.com.assistentezap.data.AppDatabase
import br.com.assistentezap.data.ContactEntity
import br.com.assistentezap.data.MessageCacheEntity
import br.com.assistentezap.data.SecureStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DataLayerTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun contactAndAlias_roundTrip() = runBlocking {
        val id = db.contacts().upsert(ContactEntity(displayName = "Ana", normalizedName = "ana", phoneticKey = null, whatsappChatKey = null))
        db.aliases().upsert(AliasEntity(alias = "Mainha", normalizedAlias = "mainha", contactId = id, source = "EXPLICIT", confidence = 1f, updatedAt = 1L))
        assertEquals(id, db.aliases().findByNormalized("mainha").single().contactId)
    }

    @Test
    fun messageCache_ttlRemovesExpired() = runBlocking {
        val dao = db.messageCache()
        dao.upsert(MessageCacheEntity("a", "c", "Maria", "TEXT", byteArrayOf(1), 1L, false, expiresAt = 100L))
        dao.upsert(MessageCacheEntity("b", "c", "Maria", "TEXT", byteArrayOf(2), 2L, false, expiresAt = 1000L))
        assertEquals(1, dao.deleteExpired(now = 500L))
        assertEquals(listOf("b"), dao.byChat("c", now = 500L, limit = 10).map { it.id })
    }

    @Test
    fun secureStore_encryptDecryptRoundTrip() {
        val store = SecureStore("assistentezap_test_key")
        val plain = "mensagem de teste".toByteArray()
        val blob = store.encrypt(plain)
        assertNotEquals(plain.toList(), blob.toList())
        assertArrayEquals(plain, store.decrypt(blob))
        assertNotEquals(blob.toList(), store.encrypt(plain).toList()) // IV aleatório
    }
}
