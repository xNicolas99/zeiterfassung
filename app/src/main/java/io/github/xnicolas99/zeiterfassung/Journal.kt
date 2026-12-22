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

// Uptime belongs to one device. These local anchors are neither exported nor
// part of an Entry, so restoring a journal does not change any original hashes.
private fun Context.clockBases() = getSharedPreferences("clock-bases", Context.MODE_PRIVATE)

private fun Context.bindTimers(entries: List<Entry>) {
    if (entries.isEmpty()) return
    // Persist before the Room commit. Interrupted writes can only leave an
    // unused anchor, never an imported timer running on the source's uptime.
    val anchor = JSONObject().put("wall",System.currentTimeMillis())
        .put("elapsed",SystemClock.elapsedRealtime())
        .put("boot",Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)).toString()
    val edit = clockBases().edit()
    entries.forEach { edit.putString(it.hash, anchor) }
    check(edit.commit()) { "Lokale Zeitbasis konnte nicht gespeichert werden." }
}

internal fun timersToBind(rows: List<Entry>, existingThrough: Long): List<Entry> {
    val clocks = rows.clocks()
    // Include all parts of an open shift in case a pause is later cancelled.
    val open = clocks.drop(clocks.indexOfLast { it.kind == "END" } + 1)
    val tasks = rows.active().filter { it.kind == "TASK" && it.num("end") == 0L }
    return (open + tasks).filter { it.seq > existingThrough }
}

internal fun Context.clockReading(last: Entry?): ClockReading {
    val restored = last?.let { clockBases().getString(it.hash, null) }?.let {
        val data = JSONObject(it)
        ClockBasis(data.getLong("wall"), data.getLong("elapsed"), data.getInt("boot"))
    }
    return clockReading(last, System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1), restored)
}

internal fun newClockChange(
    history: List<Entry>, kind: String, at: Long, source: String, place: String, company: String,
    placeId: String, reading: ClockReading, useTimer: Boolean?
): Change {
    val clocks = history.clocks()
    val last = clocks.lastOrNull()
    require(reading.seq == last?.takeUnless { it.kind == "END" }?.seq) {
        "Die Buchung hat sich geändert. Bitte erneut prüfen."
    }
    val chosen = reading.selected(useTimer)
    require(kind in clockKinds && at <= chosen) { "Uhrzeit ist ungültig." }
    require(last == null || last.at <= at) { "Zuletzt gebuchte Zeit liegt später. Systemzeit prüfen." }
    val starting = kind == "START"
    val active = if (starting) history.active() else emptyList()
    val assignment = if (starting) active.lastOrNull { it.kind == "PROFILE" }
        else clocks.lastOrNull { it.kind == "START" }
    val location = if (starting && place.isNotBlank()) place else assignment?.str("place").orEmpty()
    val employer = if (starting && (placeId.isNotBlank() || company.isNotBlank())) company
        else assignment?.str("company").orEmpty()
    val id = if (starting) placeId else assignment?.str("placeId").orEmpty()
    // A profile may refer to a different workplace than a confirmed geofence.
    // Profile selection stores a label and company, so ambiguous names are not enough.
    val useDefaultMode = starting && placeId.isNotBlank() && (
        assignment == null || place.isBlank() || assignment.str("place") != place || assignment.str("company") != company ||
            active.any { it.kind == "PLACE" && it.id != placeId &&
                it.str("name") == place && it.str("company") == company }
        )
    val data = JSONObject().put("place",location).put("company",employer)
        .put("mode",if (useDefaultMode) "Arbeit" else assignment?.str("mode").orEmpty().ifBlank { "Arbeit" })
    if (id.isNotBlank()) data.put("placeId",id)
    if (reading.deviates) {
        data.put("wallTime",reading.wall).put("timerTime",reading.timer)
        if (useTimer == true) data.put("timerOffset",reading.timer - reading.wall)
    }
    return Change(kind, at, data, source = source, reason = reading.reason(useTimer))
}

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
            row.requireValidText()
            appended += row.copy(hash = row.digest())
        }
        if (events.any { it.kind in clockKinds }) validateClocks(history + appended, history.size.toLong())
        if (events.any { it.kind in setOf("LEAVE","ENTITLEMENT","ABSENCE") }) validateVacation(history + appended)
        if (events.any { it.kind == "END" && it.deleted } && history.clocks().lastOrNull()?.kind == "END") {
            // Undoing a completed shift may reopen a previously imported clock.
            val reopened = (history + appended).clocks().lastOrNull()?.takeUnless { it.kind == "END" }
            if (reopened != null) context.bindTimers(listOf(reopened))
        }
        db.journal().append(appended)
        appended
    }

    suspend fun put(kind: String, at: Long = System.currentTimeMillis(), data: JSONObject = JSONObject(),
                    id: String = UUID.randomUUID().toString(), source: String = "Manuell",
                    reason: String = "", deleted: Boolean = false): Entry =
        write { listOf(Change(kind,at,data,id,source,reason,deleted)) }.single()

    suspend fun revise(changes: List<Change>) { write { changes } }

    suspend fun clock(kind: String, at: Long = System.currentTimeMillis(), source: String = "Live",
                      place: String = "", company: String = "", reading: ClockReading? = null,
                      useTimer: Boolean? = null, placeId: String = "") {
        write { history ->
            val check = reading ?: context.clockReading(history.clocks().lastOrNull()?.takeUnless { it.kind == "END" })
            val effective = reading?.selected(useTimer) ?: at
            listOf(newClockChange(history,kind,effective,source,place,company,placeId,check,useTimer))
        }
    }

    suspend fun workStart(at: Long, expectedStartSeq: Long?, reason: String) {
        write { listOf(workStartChange(it, at, expectedStartSeq, reason, System.currentTimeMillis())) }
    }

    suspend fun manualContinuation(at: Long, resumeAt: Long? = null, interruption: Boolean = false) {
        write { history ->
            require(at <= System.currentTimeMillis()) { "Zeitpunkt liegt in der Zukunft." }
            val start = history.clocks().lastOrNull { it.kind == "START" && it.at <= at }
                ?: throw IllegalArgumentException("Bitte zuerst den Arbeitsbeginn eintragen.")
            val data = JSONObject().put("place",start.str("place")).put("company",start.str("company"))
                .put("mode",if (interruption) "Arbeitsunterbrechung" else start.str("mode"))
            if (start.str("placeId").isNotBlank()) data.put("placeId",start.str("placeId"))
            if (resumeAt == null) listOf(Change("END",at,data)) else {
                require(resumeAt > at && resumeAt <= System.currentTimeMillis()) { "Zeitraum prüfen." }
                listOf(Change("PAUSE",at,data),Change("RESUME",resumeAt,data))
            }
        }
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
        rows.forEach { it.requireValidText(); JSONObject(it.payload); ZoneId.of(it.zone) }
        validateClocks(rows, rows.size.toLong())
        validateVacation(rows)
        context.bindTimers(timersToBind(rows, local.size.toLong()))
        db.journal().append(rows.drop(local.size))
    }
}
