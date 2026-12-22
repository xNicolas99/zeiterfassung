package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MigrationIntegrationTest {
    @Test fun v1RowsSurviveMigrationAndCannotBeUpdatedOrDeleted() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-migration-${UUID.randomUUID()}.db"
        val sample = Entry(1, "fixture", "NOTE", 10_000L, "UTC", 20_000L,
            "Manuell", "", false, """{"text":"Test"}""", "", "", 7, 1)
        val expected = sample.copy(hash = sample.digest())
        try {
            // Frozen version 1 fixture. Version 2 adds index_journal_id.
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                old.execSQL("""CREATE TABLE journal (
                    seq INTEGER NOT NULL, id TEXT NOT NULL, kind TEXT NOT NULL, at INTEGER NOT NULL,
                    zone TEXT NOT NULL, recorded INTEGER NOT NULL, source TEXT NOT NULL, reason TEXT NOT NULL,
                    deleted INTEGER NOT NULL, payload TEXT NOT NULL, previous TEXT NOT NULL, hash TEXT NOT NULL,
                    elapsed INTEGER NOT NULL, boot INTEGER NOT NULL, PRIMARY KEY(seq))""")
                old.execSQL("INSERT INTO journal VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any>(expected.seq, expected.id, expected.kind, expected.at, expected.zone,
                        expected.recorded, expected.source, expected.reason, 0, expected.payload,
                        expected.previous, expected.hash, expected.elapsed, expected.boot))
                old.version = 1
            }
            val migrated = JournalDb.open(context, name)
            try {
                assertEquals(listOf(expected), migrated.journal().read())
                val db = migrated.openHelper.writableDatabase
                assertEquals(2, db.version)
                db.query("SELECT name FROM sqlite_master WHERE type='index' AND name='index_journal_id'").use {
                    assertTrue(it.moveToFirst())
                }
                for (statement in listOf(
                    "UPDATE journal SET payload = '{}' WHERE seq = 1",
                    "DELETE FROM journal WHERE seq = 1"
                )) {
                    val error = runCatching { db.execSQL(statement) }.exceptionOrNull()
                    assertTrue(error is SQLiteConstraintException)
                }
                Ledger(migrated, context).put("NOTE", 30_000L)
                val result = migrated.journal().read()
                assertEquals(2, result.size)
                assertEquals(expected, result.first())
                assertTrue(verifyChain(result))
            } finally {
                migrated.close()
            }
            val reopened = JournalDb.open(context, name)
            try {
                val rows = reopened.journal().read()
                assertEquals(2, rows.size)
                assertTrue(verifyChain(rows))
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
