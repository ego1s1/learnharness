package dev.learnharness.android.persistence

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.learnharness.core.ports.ImageSnapshot
import dev.learnharness.core.ports.RawJson
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.MessageDigest
import java.util.Base64

/**
 * Room wiring checks on an in-memory database under Robolectric. The Keystore
 * adapter is not covered here: the Android Keystore needs a device/emulator,
 * and the attached Pixel is only used for a later install.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomPersistenceTest {
    private lateinit var db: LearnharnessDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            LearnharnessDatabase::class.java,
        ).allowMainThreadQueries().build()
        // The production open callback turns this on; the in-memory test
        // database bypasses it, and cascade deletes need it.
        db.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun settingsRoundTripKeepsExactTextAndProjection() = runBlocking {
        val store = RoomSettingsStore(db)
        val text = GoldenFixtures.settingsText()

        store.writeSettings(RawJson(text))

        val read = store.readSettings()
        assertNotNull(read)
        assertEquals(text, read!!.text)
        assertEquals(
            ContractJson.settingsFromJson(GoldenFixtures.settings()),
            ContractJson.settings(read.text),
        )
    }

    @Test
    fun settingsRefusesNonObjectText() = runBlocking {
        val store = RoomSettingsStore(db)
        val failure = runCatching { store.writeSettings(RawJson("[1,2,3]")) }
        assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
        assertEquals(null, store.readSettings())
    }

    @Test
    fun goldenChatRoundTripsThroughRoom() = runBlocking {
        val store = RoomChatStore(db)
        val source = ContractJson.chatRecordFromJson(GoldenFixtures.chat("chat_mv27rrra_feff23b6"))

        val created = store.createChat("golden teach", source.kind)
        store.saveMessages(created.id, source.messages)
        source.tree?.let { store.saveTree(created.id, it) }
        source.settings?.let { store.saveSettings(created.id, it) }
        source.turns.forEach { store.appendTurnUsage(created.id, it) }
        // Appending an already stored turn id must not duplicate it.
        store.appendTurnUsage(created.id, source.turns.first())

        val stored = store.getChat(created.id)
        assertNotNull(stored)
        stored!!
        assertEquals(source.messages, stored.messages)
        assertEquals(source.tree, stored.tree)
        assertEquals(source.settings, stored.settings)
        assertEquals(source.turns.size, stored.turns.size)
        assertEquals(source.kind, stored.kind)
        assertEquals(2, stored.version)

        val projected = ContractJson.chatRecord(stored)
        assertEquals(source.messages.size, projected.messages.size)
        assertEquals(source.kind, projected.effectiveKind())
        assertTrue(projected.isReadableByThisBuild())
        assertEquals(source.turns.size, projected.turns.size)
    }

    @Test
    fun largeImageSnapshotIsChunkedAndReassembled() = runBlocking {
        val store = RoomChatStore(db)
        val chat = store.createChat("images")
        val bytes = ByteArray(300_000) { index -> (index % 251).toByte() }
        val snapshotId = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
        val base64 = Base64.getEncoder().encodeToString(bytes)

        store.saveImageSnapshot(chat.id, snapshotId, ImageSnapshot("image/png", base64, 2, 3))

        val stored = store.getChat(chat.id)!!
        val image = stored.imageSnapshots.getValue(snapshotId)
        assertEquals("image/png", image.mimeType)
        assertEquals(base64, image.data)
        assertEquals(2, image.width)
        assertEquals(3, image.height)
    }

    @Test
    fun deleteChatCascadesChildren() = runBlocking {
        val store = RoomChatStore(db)
        val source = ContractJson.chatRecordFromJson(GoldenFixtures.chat("chat_mv293wv5_10656952"))
        val created = store.createChat("delete me", source.kind)
        store.saveMessages(created.id, source.messages)
        source.turns.forEach { store.appendTurnUsage(created.id, it) }

        assertTrue(store.deleteChat(created.id))
        assertEquals(null, store.getChat(created.id))
        assertEquals(0, db.chatDao().turns(created.id).size)
        assertEquals(0, db.chatDao().messageParts(created.id).size)
    }
}
