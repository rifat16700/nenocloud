package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferMatchQueryTest {

    private val harness = SyncHarness()
    private val files = harness.database.fileDao()

    @After
    fun tearDown() = harness.close()

    private fun stored(
        id: String,
        name: String,
        size: Long,
        hash: String?,
        folderId: String? = null,
        messageId: Long? = 1L,
        trashedAt: Long? = null,
        chatId: Long? = TEST_CHAT
    ) = FileEntity(
        id = id,
        folderId = folderId,
        name = name,
        sizeBytes = size,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = hash,
        chatId = chatId,
        messageId = messageId,
        remoteFileId = null,
        remoteUniqueId = null,
        backupState = BackupState.BACKED_UP,
        trashedAt = trashedAt,
        createdAt = 1L,
        modifiedAt = 1L,
        addedAt = 1L
    )

    @Test
    fun `matches by name and size case-insensitively`() = runBlocking {
        files.upsert(stored("a", "IMG_1.JPG", 100, "h1"))
        files.upsert(stored("b", "other.jpg", 200, "h2"))

        assertEquals(
            listOf("a"),
            files.transferMatches("img_1.jpg", 100, null, TEST_CHAT).map { it.id }
        )
        assertEquals(
            emptyList<String>(),
            files.transferMatches("img_1.jpg", 101, null, TEST_CHAT).map { it.id }
        )
    }

    @Test
    fun `matches by content hash when the name differs`() = runBlocking {
        files.upsert(stored("b", "renamed.jpg", 200, "h2"))

        assertEquals(
            listOf("b"),
            files.transferMatches("nomatch.jpg", 1, "h2", TEST_CHAT).map { it.id }
        )
    }

    @Test
    fun `ignores rows without a remote copy or in the trash`() = runBlocking {
        files.upsert(stored("c", "local.jpg", 300, "h3", messageId = null))
        files.upsert(stored("d", "trashed.jpg", 400, "h4", trashedAt = 123L))

        assertEquals(
            emptyList<String>(),
            files.transferMatches("local.jpg", 300, "h3", TEST_CHAT).map { it.id }
        )
        assertEquals(
            emptyList<String>(),
            files.transferMatches("trashed.jpg", 400, "h4", TEST_CHAT).map { it.id }
        )
    }

    @Test
    fun `ignores other storage channels`() = runBlocking {
        files.upsert(stored("e", "elsewhere.jpg", 500, "h5", chatId = TEST_CHAT + 1))

        assertEquals(
            emptyList<String>(),
            files.transferMatches("elsewhere.jpg", 500, "h5", TEST_CHAT).map { it.id }
        )
    }
}
