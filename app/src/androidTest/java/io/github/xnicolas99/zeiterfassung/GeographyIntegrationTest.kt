package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class GeographyIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun noLocationWithoutPermissionAndTraceExpiresIndependently() = runBlocking {
        val name = "test-${UUID.randomUUID()}"
        val folder = File(context.cacheDir, name).apply { mkdirs() }
        val isolated = object : ContextWrapper(context) {
            override fun checkSelfPermission(permission: String) = PackageManager.PERMISSION_DENIED
            override fun getNoBackupFilesDir() = folder
            override fun getSharedPreferences(prefsName: String?, mode: Int): SharedPreferences =
                context.getSharedPreferences(name, Context.MODE_PRIVATE)
        }
        try {
            assertFalse(isolated.canLocate(true))
            assertNull(currentFix(isolated, true))
            val now = System.currentTimeMillis()
            prefs(isolated).edit().putBoolean("privateTrack", true).putInt("trackDays", 1).apply()
            assertTrue(PrivateTrace.samples(isolated, PointFix(0.0,0.0,now-90_000_000)).isEmpty())
            val current = PointFix(0.0,0.0,now,25.0)
            assertEquals(listOf(current), PrivateTrace.samples(isolated,current))
            assertEquals(listOf(current), PrivateTrace.samples(isolated))
            prefs(isolated).edit().putBoolean("privateTrack",false).apply()
            assertTrue(PrivateTrace.samples(isolated).isEmpty())
            assertTrue(folder.listFiles().orEmpty().isEmpty())
        } finally {
            context.deleteSharedPreferences(name)
            folder.delete()
        }
        Unit
    }

    @Test fun androidTimelineAndTasksRemainIndependentOfAttendance() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context,JournalDb::class.java).build()
        try {
            val store = Ledger(database,context)
            store.put("PLACE",data = JSONObject().put("name","Testbereich")
                .put("lat",0.0).put("lon",0.0).put("radius",125))
            val sample = """{"semanticSegments":[{"startTime":"2025-01-01T10:00:00Z",
                    "endTime":"2025-01-01T11:00:00Z","visit":{"topCandidate":{
                    "placeLocation":{"latLng":"0.0°, 0.0°"}}}}]}"""
            val visit = LocationImport(workplaces(store.rows()),System.currentTimeMillis()).read(sample).visits.single()
            store.put("GEO",visit.fix.time,JSONObject().put("event","VISIT").put("end",visit.end),
                id = visit.key,source = "Import")
            store.revise(listOf(taskChange(JSONObject().put("project","Beispiel"),visit.fix.time,visit.end,
                System.currentTimeMillis())))
            assertTrue(verifyChain(store.rows()))
            assertEquals("OFF",status(store.rows()))
            val date = visit.fix.time.local().toLocalDate()
            assertEquals(0L,day(store.rows(),date).net)
            assertEquals(1,presence(store.rows(),date).size)
        } finally {
            database.close()
        }
    }
}
