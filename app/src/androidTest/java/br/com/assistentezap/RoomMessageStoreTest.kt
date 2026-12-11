package br.com.assistentezap

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.data.AppDatabase
import br.com.assistentezap.data.SecureStore
import br.com.assistentezap.notifications.RoomMessageStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMessageStoreTest {
    private lateinit var db: AppDatabase
    private var now = 1_000L
    private lateinit var store: RoomMessageStore

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        store = RoomMessageStore(db.messageCache(), SecureStore("assistentezap_test_key"), retentionMs = { 10_000 }, clock = { now })
    }
    @After fun tearDown() = db.close()

    private fun m(id: String, from: String, text: String) =
        IncomingMessage(id, "c-$from", from, false, null, MessageKind.TEXT, text, null, 1L, null, true)

    @Test fun roundTrip_readFlagSurvivesRepost_andTtlExpires() = runBlocking {
        store.ingest(listOf(m("1", "Maria", "oi"), m("2", "João", "olá")))
        assertEquals(listOf("oi", "olá"), store.pending().map { it.text })
        assertEquals(listOf("oi"), store.fromSender("Maria").map { it.text })
        store.markRead(listOf("1"))
        store.ingest(listOf(m("1", "Maria", "oi"))) // WhatsApp reposta: não pode "desler"
        assertEquals(listOf("olá"), store.pending().map { it.text })
        now += 20_000
        assertEquals(emptyList<String>(), store.pending().map { it.text })
    }
}
