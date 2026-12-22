package io.github.xnicolas99.zeiterfassung

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class RecoveryIntegrationTest {
    @Test fun recoverOnEmptyDatabaseAndRejectDivergence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val password = "Fiktive Prüfdatei 123".toCharArray()
        val out = ByteArrayOutputStream()
        val original = Room.inMemoryDatabaseBuilder(context, JournalDb::class.java).build()
        val recovery = Room.inMemoryDatabaseBuilder(context, JournalDb::class.java).build()
        try {
            val source = Ledger(original, context)
            source.shift(1_000_000L, 2_000_000L)
            source.clock("START", 3_000_000L)
            val snapshot = Snapshot(source.rows(), JSONObject())
            PortableBackup.write(out, password, snapshot, context.cacheDir)
            val read = PortableBackup.read(out.toByteArray().inputStream(), password)
            val target = Ledger(recovery, context)
            target.restore(read.rows.take(1))
            target.restore(read.rows)
            assertEquals(snapshot.rows, target.rows())
            assertEquals("WORK", status(target.rows()))
            target.clock("END", 4_000_000L)
            assertEquals("OFF", status(target.rows()))
            assertEquals("WORK", status(source.rows()))
            assertTrue(verifyChain(target.rows()))
            val advanced = target.rows()
            assertTrue(runCatching { target.restore(read.rows) }.isFailure)
            assertEquals(advanced, target.rows())
        } finally {
            original.close()
            recovery.close()
            password.fill('\u0000')
        }
    }
}
