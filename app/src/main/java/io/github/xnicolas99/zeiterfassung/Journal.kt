package io.github.xnicolas99.zeiterfassung

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.*
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Entity(tableName = "journal", indices = [Index("id")])
data class Entry(
    @PrimaryKey val seq: Long,
    val id: String, val kind: String, val at: Long, val zone: String,
    val recorded: Long, val source: String, val reason: String, val deleted: Boolean,
    val payload: String, val previous: String, val hash: String, val elapsed: Long, val boot: Int
) {
    // Parse once on demand. No mutation of the committed string or of this projection.
    @delegate:Ignore private val fields by lazy { JSONObject(payload) }
    fun str(key: String) = fields.optString(key, "")
    fun num(key: String) = fields.optLong(key, 0)
    fun flag(key: String, fallback: Boolean = false) = fields.optBoolean(key, fallback)
    fun amount(key: String, fallback: Double = 0.0) = fields.optDouble(key, fallback)
}

fun Entry.json(): JSONObject = JSONObject().put("seq",seq).put("id",id).put("kind",kind)
    .put("at",at).put("zone",zone).put("recorded",recorded).put("source",source)
    .put("reason",reason).put("deleted",deleted).put("payload",payload)
    .put("previous",previous).put("hash",hash).put("elapsed",elapsed).put("boot",boot)

fun parseEntry(obj: JSONObject): Entry = with(obj) {
    Entry(getLong("seq"),getString("id"),getString("kind"),getLong("at"),getString("zone"),
        getLong("recorded"),getString("source"),getString("reason"),getBoolean("deleted"),
        getString("payload"),getString("previous"),getString("hash"),getLong("elapsed"),getInt("boot"))
}

private const val HEX = "0123456789abcdef"
internal fun ByteArray.asHex() = buildString {
    for (b in this@asHex) { append(HEX[b.toInt() shr 4 and 15]); append(HEX[b.toInt() and 15]) }
}

// Canonical v1 encoding, independent of JSON library serialization order and device locale.
fun Entry.digest(): String {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use { out ->
        fun string(s: String) { val data = s.toByteArray(); out.writeInt(data.size); out.write(data) }
        string("WorkLog/1"); out.writeLong(seq); string(previous); string(id); string(kind)
        out.writeLong(at); string(zone); out.writeLong(recorded); string(source); string(reason)
        out.writeBoolean(deleted); string(payload); out.writeLong(elapsed); out.writeInt(boot)
    }
    return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()).asHex()
}

fun verifyChain(rows: List<Entry>): Boolean = rows.withIndex().all { (i, e) ->
    e.seq == i + 1L && e.previous == rows.getOrNull(i - 1)?.hash.orEmpty() && e.hash == e.digest()
}

fun List<Entry>.active(): List<Entry> {
    val seen = hashSetOf<String>()
    return asReversed().filter { seen.add(it.id) && !it.deleted }.asReversed()
}

@Dao
interface JournalDao {
    @Query("SELECT * FROM journal ORDER BY seq") fun watch(): Flow<List<Entry>>
    @Query("SELECT * FROM journal ORDER BY seq") suspend fun read(): List<Entry>
    @Insert suspend fun append(rows: List<Entry>)
}

@Database(entities = [Entry::class], version = 2, exportSchema = true)
abstract class JournalDb : RoomDatabase() {
    abstract fun journal(): JournalDao
    companion object {
        val upgrade = object : Migration(1,2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_journal_id ON journal(id)")
            }
        }
        fun open(context: Context, name: String = "worklog.db") =
            Room.databaseBuilder(context, JournalDb::class.java, name)
                .addMigrations(upgrade)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TRIGGER IF NOT EXISTS deny_replace BEFORE INSERT ON journal " +
                            "WHEN EXISTS(SELECT 1 FROM journal WHERE seq = NEW.seq) " +
                            "BEGIN SELECT RAISE(ABORT, 'Append only'); END")
                        for (action in listOf("UPDATE","DELETE")) {
                            db.execSQL("CREATE TRIGGER IF NOT EXISTS deny_$action BEFORE $action ON journal " +
                                "BEGIN SELECT RAISE(ABORT, 'Append only'); END")
                        }
                    }
                }).build()
    }
}

@Module
@InstallIn(SingletonComponent::class)
object Storage {
    @Singleton @Provides fun database(@ApplicationContext context: Context) = JournalDb.open(context)
}

fun ledger(context: Context) = (context.applicationContext as WorkLog).store
fun prefs(context: Context) = context.getSharedPreferences("worklog", Context.MODE_PRIVATE)
fun attachments(context: Context) = File(context.filesDir, "attachments").apply { mkdirs() }

data class Change(
    val kind: String, val at: Long = System.currentTimeMillis(), val data: JSONObject = JSONObject(),
    val id: String = UUID.randomUUID().toString(), val source: String = "Manuell",
    val reason: String = "", val deleted: Boolean = false, val expected: Long? = null
)

@Singleton
class Ledger @Inject constructor(private val db: JournalDb, @param:ApplicationContext private val context: Context) {
    val flow get() = db.journal().watch()
    suspend fun rows() = db.journal().read()
    private fun boot() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    private suspend fun write(block: (List<Entry>) -> List<Change>): List<Entry> = db.withTransaction {
        val history = rows()
        check(verifyChain(history)) { "Integritätsfehler im Protokoll. Bitte Sicherung prüfen." }
        val events = block(history)
        val now = System.currentTimeMillis()
        val monotone = SystemClock.elapsedRealtime()
        val boot = boot()
        val appended = mutableListOf<Entry>()
        val byId = history.associateBy { it.id }
        require(events.distinctBy { it.id }.size == events.size) { "Doppelte Buchung." }
        for (c in events) {
            val previous = appended.lastOrNull() ?: history.lastOrNull()
            val old = byId[c.id]
            require(c.expected == null || c.expected == old?.seq) { "Eintrag wurde bereits geändert." }
            require(old == null || old.kind == c.kind) { "Kennung ist bereits vergeben." }
            val row = Entry((previous?.seq ?: 0) + 1, c.id, c.kind, c.at, ZoneId.systemDefault().id,
                now,c.source,c.reason,c.deleted,c.data.toString(),previous?.hash.orEmpty(),"",monotone,boot)
            appended += row.copy(hash = row.digest())
        }
        if (events.any { it.kind in clockKinds }) validateClocks(history + appended)
        if (events.any { it.kind in setOf("LEAVE","ENTITLEMENT","ABSENCE") }) validateVacation(history + appended)
        db.journal().append(appended)
        appended
    }

    suspend fun put(kind: String, at: Long = System.currentTimeMillis(), data: JSONObject = JSONObject(),
                    id: String = UUID.randomUUID().toString(), source: String = "Manuell",
                    reason: String = "", deleted: Boolean = false): Entry =
        write { listOf(Change(kind,at,data,id,source,reason,deleted)) }.single()

    suspend fun revise(changes: List<Change>) { write { changes } }

    suspend fun clock(kind: String, at: Long = System.currentTimeMillis(), source: String = "Live",
                      place: String = "", company: String = "") {
        write { history ->
            require(kind in clockKinds && at <= System.currentTimeMillis()) { "Uhrzeit ist ungültig." }
            val profile = history.active().lastOrNull { it.kind == "PROFILE" }
            val last = history.clocks().lastOrNull()
            require(last == null || last.at <= at) { "Zuletzt gebuchte Zeit liegt später. Systemzeit prüfen." }
            val data = JSONObject().put("place",place.ifBlank { profile?.str("place").orEmpty() })
                .put("company",company.ifBlank { profile?.str("company").orEmpty() })
                .put("mode",profile?.str("mode").orEmpty().ifBlank { "Arbeit" })
            listOf(Change(kind,at,data,source=source))
        }
    }

    suspend fun workStart(at: Long, expectedStartSeq: Long?, reason: String) {
        write { listOf(workStartChange(it, at, expectedStartSeq, reason, System.currentTimeMillis())) }
    }

    // Both halves of the break belong to one transaction. No open pause can survive a crash.
    internal suspend fun updatePause(window: InstallWindow, installedAt: Long) {
        write { rows -> updatePauseChanges(rows, window, installedAt) }
    }

    suspend fun shift(start: Long, end: Long, place: String = "", company: String = "",
                      mode: String = "Arbeit", source: String = "Manuell") {
        require(end > start && end <= System.currentTimeMillis()) { "Ende muss nach Beginn und in der Vergangenheit liegen." }
        val data = JSONObject().put("place",place).put("company",company).put("mode",mode)
        revise(listOf(Change("START",start,data,source=source),Change("END",end,data,source=source)))
    }

    suspend fun restore(rows: List<Entry>) = db.withTransaction {
        val local = rows()
        require(verifyChain(rows) && rows.take(local.size) == local) {
            "Abweichender Datenstand oder beschädigtes Archiv. Bestehende Daten bleiben unverändert."
        }
        rows.forEach { JSONObject(it.payload); ZoneId.of(it.zone) }
        validateClocks(rows)
        validateVacation(rows)
        db.journal().append(rows.drop(local.size))
    }
}
