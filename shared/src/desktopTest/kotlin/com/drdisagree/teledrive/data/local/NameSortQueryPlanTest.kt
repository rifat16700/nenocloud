package com.drdisagree.teledrive.data.local

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test

class NameSortQueryPlanTest {

    private val file = File.createTempFile("plan", ".db").apply { delete() }
    private val database = Room.databaseBuilder<TeleDriveDatabase>(name = file.absolutePath)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    @After
    fun tearDown() {
        database.close()
        file.delete()
    }

    private fun plan(sql: String): List<String> = runBlocking {
        database.fileDao().byId("warmup")
        val rows = mutableListOf<String>()
        BundledSQLiteDriver().open(file.absolutePath).use { connection ->
            connection.prepare("EXPLAIN QUERY PLAN $sql").use { statement ->
                while (statement.step()) {
                    rows += statement.getText(3)
                }
            }
        }
        rows
    }

    @Test
    fun `chat scoped sorts do not need a temp b-tree`() {
        for (field in listOf(FileSortField.NAME, FileSortField.DATE_ADDED)) {
            for (direction in SortDirection.entries) {
                val query = FileQueryBuilder.build(
                    FileQuerySpec(
                        chatId = 7L,
                        sortField = field,
                        sortDirection = direction
                    )
                )
                val rows = plan(query.sql)
                rows.forEach { println("$field $direction -> $it") }
                assertFalse(
                    "$field $direction: ${rows.joinToString()}",
                    rows.any { it.contains("TEMP B-TREE", ignoreCase = true) }
                )
            }
        }
    }

}
