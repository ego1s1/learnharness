package dev.learnharness.android.persistence

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.learnharness.core.ports.CURRENT_CHAT_VERSION
import kotlinx.coroutines.runBlocking
import learnharness.contracts.ChatKind
import learnharness.contracts.Phase3
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The session-list read over Room: newest activity first, one row per chat,
 * message counts assembled from the part table.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomChatListTest {
    private lateinit var db: LearnharnessDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            LearnharnessDatabase::class.java,
        ).allowMainThreadQueries().build()
        db.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun summariesAreNewestFirstWithMessageCounts() = runBlocking {
        val dao = db.chatDao()
        dao.insertRecord(record("chat_old", "Old", "2026-01-01T00:00:00.000Z", ChatKind.TEACH))
        dao.insertRecord(record("chat_new", "New", "2026-03-01T00:00:00.000Z", ChatKind.PRACTICE))
        dao.insertRecord(record("chat_mid", "Mid", "2026-02-01T00:00:00.000Z", ChatKind.TEACH))
        // chat_new has two messages; the first spans two parts.
        dao.insertMessageParts(
            listOf(
                part("chat_new", seq = 0, partNo = 0),
                part("chat_new", seq = 0, partNo = 1),
                part("chat_new", seq = 1, partNo = 0),
                part("chat_mid", seq = 0, partNo = 0),
            ),
        )

        val listed = RoomChatStore(db).listChats()

        assertEquals(listOf("chat_new", "chat_mid", "chat_old"), listed.map { it.id })
        assertEquals(2, listed[0].messageCount)
        assertEquals(1, listed[1].messageCount)
        assertEquals(0, listed[2].messageCount)
        assertEquals(ChatKind.PRACTICE, listed[0].kind)
        assertEquals(Phase3.PROBE, listed[0].phase)
    }

    @Test
    fun recordsStampedNewerThanThisBuildAreSkipped() = runBlocking {
        val dao = db.chatDao()
        dao.insertRecord(record("chat_ok", "Readable", "2026-01-01T00:00:00.000Z", ChatKind.TEACH))
        dao.insertRecord(
            record(
                "chat_future",
                "From a newer build",
                "2026-02-01T00:00:00.000Z",
                ChatKind.TEACH,
                version = CURRENT_CHAT_VERSION + 1,
            ),
        )

        assertEquals(listOf("chat_ok"), RoomChatStore(db).listChats().map { it.id })
    }

    private fun record(id: String, title: String, updatedAt: String, kind: ChatKind, version: Int = 2) =
        ChatRecordEntity(
            id = id,
            title = title,
            createdAt = updatedAt,
            updatedAt = updatedAt,
            kind = kind.wire,
            version = version,
            settingsJson = null,
            treeJson = null,
            resumeJson = null,
        )

    private fun part(chatId: String, seq: Int, partNo: Int) = ChatMessagePartEntity(
        chatId = chatId,
        seq = seq,
        partNo = partNo,
        messageId = "msg_$seq",
        text = "{\"id\":\"msg_$seq\"}",
    )
}
