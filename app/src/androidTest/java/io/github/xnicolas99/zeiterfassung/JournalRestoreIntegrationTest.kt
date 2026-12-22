package io.github.xnicolas99.zeiterfassung

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class JournalRestoreIntegrationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun emojiBoundariesSurviveRoomAndVerifiedBackup() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context,JournalDb::class.java).build()
        val dir = File(context.cacheDir,"test-${UUID.randomUUID()}")
        val password = "Synthetische Prüfdatei".toCharArray()
        try {
            check(dir.mkdir())
            val data = "Testinhalt".toByteArray()
            val hash = data.inputStream().use { it.reportDigest() }
            File(dir,hash).writeBytes(data)
            val store = Ledger(db,context)
            val emoji = "\uD83D\uDCC4"
            for (length in listOf(178,179)) {
                val prefix = "a".repeat(length)
                val name = displayFilename(prefix + emoji + ".pdf")
                val file = store.put("FILE",1L,JSONObject().put("sha256",hash)
                    .put("name",name).put("mime","application/pdf"))
                val stored = store.rows().last()
                assertEquals(file,stored)
                assertEquals(if (length == 178) prefix + emoji else prefix,stored.str("name"))
                assertEquals("application/pdf",stored.str("mime"))
            }
            val body = ("N".repeat(15_999) + emoji).limitUtf16(16_000)
            store.put("NOTE",2L,JSONObject().put("text",body))
            assertEquals(body,store.rows().last().str("text"))
            val intact = store.rows()
            val refused = runCatching { store.put("NOTE",3L,reason="a\uD83Db") }
            assertTrue(refused.exceptionOrNull() is IllegalArgumentException)
            assertEquals(intact,store.rows())
            store.shift(10_000L,20_000L)
            val records = store.rows()
            assertTrue(verifyChain(records))
            val out = ByteArrayOutputStream()
            PortableBackup.write(out,password,Snapshot(records,JSONObject()),dir)
            assertEquals(records,PortableBackup.read(out.toByteArray().inputStream(),password).rows)
        } finally {
            password.fill('\u0000')
            db.close()
            dir.deleteRecursively()
        }
    }

    @Test fun cancellingAfterRoomCommitStillRestoresPreferencesAndReschedules() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context,JournalDb::class.java).build()
        val name = "restore-test-${UUID.randomUUID()}"
        val options = context.getSharedPreferences(name,Context.MODE_PRIVATE)
        val dir = File(context.cacheDir,name)
        try {
            val stage = File(dir,"stage").apply { check(mkdirs()) }
            val target = File(dir,"target").apply { check(mkdirs()) }
            val bytes = "Synthetisches Dokument".toByteArray()
            val hash = bytes.inputStream().use { it.reportDigest() }
            File(stage,hash).writeBytes(bytes)
            val file = Entry(1,"file","FILE",0,"UTC",0,"Test","",false,
                JSONObject().put("sha256",hash).toString(),"","",0,1)
            val rows = listOf(file.copy(hash=file.digest()))
            val settings = ReminderHours(5,16).save(JSONObject().put("theme","Dunkel")
                .put("reminder:START",true).put("lock",true))
            val data = Snapshot(rows,settings)
            val store = Ledger(db,context)
            val inserted = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            var scheduled = false
            val job = launch(Dispatchers.IO) {
                commitRestore(data,options,installData = {
                    restoreFiles(rows,emptyList(),stage,target,File(dir,"quarantine"))
                    store.restore(rows)
                    // Stop at the boundary between Room and SharedPreferences.
                    inserted.complete(Unit)
                    resume.await()
                    currentCoroutineContext().ensureActive()
                },reschedule = { scheduled = true })
            }
            try {
                withTimeout(30_000) { inserted.await() }
                job.cancel()
            } finally {
                resume.complete(Unit)
            }
            job.join()
            assertTrue(job.isCancelled)
            assertArrayEquals(bytes,File(target,hash).readBytes())
            assertEquals(rows,store.rows())
            assertEquals("Dunkel",options.getString("theme",null))
            assertEquals(5,options.getInt("noticeStart",-1))
            assertEquals(16,options.getInt("noticeEnd",-1))
            assertTrue(options.getBoolean("reminder:START",false))
            assertFalse(options.contains("lock"))
            assertTrue(options.getLong("lastRestore",0) > 0)
            assertTrue(scheduled)
        } finally {
            db.close()
            context.deleteSharedPreferences(name)
            dir.deleteRecursively()
        }
    }

    @Test fun alreadyCancelledConfirmationPublishesNothing() = runBlocking {
        val name = "restore-test-${UUID.randomUUID()}"
        val options = context.getSharedPreferences(name,Context.MODE_PRIVATE)
        try {
            val job = launch {
                cancel()
                commitRestore(Snapshot(emptyList(),JSONObject()),options,
                    installData = { fail("Unexpected mutation") },
                    reschedule = { fail("Unexpected rescheduling") })
            }
            job.join()
            assertTrue(job.isCancelled)
            assertTrue(options.all.isEmpty())
        } finally {
            context.deleteSharedPreferences(name)
        }
        Unit
    }
}
