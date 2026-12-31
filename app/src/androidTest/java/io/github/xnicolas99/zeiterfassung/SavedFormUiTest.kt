package io.github.xnicolas99.zeiterfassung

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every form keeps its input when Android rebuilds the page or ends the process. Nothing is written to the journal. */
@RunWith(AndroidJUnit4::class)
class SavedFormUiTest {
    @get:Rule val ui = createComposeRule()
    private val state = ProcessRestart(ui)
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val date = LocalDate.of(2026, 3, 4)

    private fun entry(kind: String, data: JSONObject = JSONObject(), seq: Long = 1, at: Long = date.ms() + 8 * 3_600_000L,
                      source: String = "Test") =
        Entry(seq, "synthetic-$seq", kind, at, "UTC", at, source, "", false, data.toString(), "", "", 0, 0)

    private fun show(vararg rows: Entry, content: @Composable (List<Entry>) -> Unit) = state.setContent {
        MaterialTheme { Column(Modifier.verticalScroll(rememberScrollState())) { content(rows.toList()) } }
    }

    private fun open(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun fill(label: String, text: String) =
        ui.onNodeWithText(label).performScrollTo().performTextReplacement(text)
    private fun choose(current: String, next: String) {
        open(current)
        ui.onNode(hasText(next) and hasAnyAncestor(isPopup())).performClick()
    }
    private fun toggle(label: String) = ui.onNode(hasText(label) and isToggleable()).performScrollTo()

    /** The input is there before and after the restart. */
    private fun keeps(vararg fields: Pair<String, String>, more: () -> Unit = {}) {
        fun check() {
            fields.forEach { (label, text) -> ui.onNodeWithText(label).assertTextContains(text) }
            more()
        }
        check()
        state.restart()
        check()
    }

    @Test fun savedLimitsStayVisibleAfterRestoration() {
        show(entry("LIMITS", JSONObject().put("max", 8).put("geo", false))) { LimitsPage(it) }
        keeps("Arbeitstag in Stunden" to "8") { toggle("Abweichende Ankunft").assertIsOff() }
        fill("Ruhe in Stunden", "9")
        toggle("Lange Arbeitstage").performClick()
        keeps("Ruhe in Stunden" to "9") { toggle("Lange Arbeitstage").assertIsOff() }
    }

    @Test fun clockCorrectionStaysOpenAfterRestoration() {
        show(entry("START")) { TimelinePage(it, date, {}, {}) }
        open("Korrigieren")
        ui.pickDate("Datum  ·  04.03.2026", date.minusDays(1))
        fill("Änderungsgrund (optional)", "Beispiel")
        keeps("Änderungsgrund (optional)" to "Beispiel") { ui.onNodeWithText("Datum  ·  03.03.2026").assertExists() }
    }

    @Test fun vacationEditStaysOpenAfterRestoration() {
        show(entry("LEAVE", JSONObject().put("date", "2026-03-04").put("until", "2026-03-06")
            .put("end", LocalDate.of(2026, 3, 6).ms()).put("state", leaveStates.first()))) { VacationPage(it, date, {}, {}) }
        open("Status, Antrag und Anhänge")
        open("Zeitraum oder Status ändern")
        fill("Notiz zum Antrag", "Beispielantrag")
        keeps("Notiz zum Antrag" to "Beispielantrag")
    }

    @Test fun vacationPlanAndEntitlementSurviveRestoration() {
        show { VacationPage(it, date, {}, {}) }
        open("Urlaub planen")
        fill("Notiz zum Antrag", "Beispielantrag")
        toggle("Pro Arbeitstag einen halben Tag").performClick()
        open("Anspruch und Übertrag ändern")
        fill("Übernommene Tage", "3")
        keeps("Notiz zum Antrag" to "Beispielantrag", "Übernommene Tage" to "3") {
            toggle("Pro Arbeitstag einen halben Tag").assertIsOn()
        }
    }

    @Test fun dayTypeDraftSurvivesRestoration() {
        show { CalendarPage(it, date, {}, {}, "Tag", {}) }
        choose("Arbeitstag", "Krankheit")
        toggle("Tagessoll anrechnen").assertIsOn().performClick()
        keeps { toggle("Tagessoll anrechnen").assertIsOff() }
        ui.onNodeWithText("Krankheit").assertExists()
    }

    @Test fun manualEntrySurvivesRestoration() {
        show { ManualPage(it, date) {} }
        choose("Arbeitsabschnitt", "Offener Beginn")
        ui.pickHour("Beginn  ·  08:00", 6)
        fill("Unternehmen", "Beispiel GmbH")
        fill("Ort", "Beispielort")
        keeps("Unternehmen" to "Beispiel GmbH", "Ort" to "Beispielort") {
            ui.onNodeWithText("Offener Beginn").assertExists()
            ui.onNodeWithText("Beginn  ·  06:00").assertExists()
        }
    }

    @Test fun weekModelSurvivesRestoration() {
        show(entry("MODEL", JSONObject().put("date", "2026-03-04").put("state", "SH").put("mode", workModels.first())
            .apply { weekdays.forEachIndexed { i, day -> put(day, standardHours[i]) } })) { ModelPage(it) }
        fill("Wochenstunden", "31")
        ui.onNodeWithContentDescription("Freitag").performScrollTo().performClick()
        open("SH")
        ui.onNode(hasText("BE") and hasAnyAncestor(isPopup())).performScrollTo().performClick()
        keeps("Wochenstunden" to "31") {
            ui.onNodeWithText("BE").assertExists()
            ui.onNodeWithText("31:00").assertExists()
        }
    }

    @Test fun profileSurvivesRestoration() {
        show(entry("PROFILE", JSONObject().put("company", "Alt GmbH").put("place", "Büro").put("mode", "Arbeit"))) { ProfilePage(it) {} }
        choose("Arbeit", "Homeoffice")
        fill("Ortsbezeichnung", "Zuhause")
        keeps("Ortsbezeichnung" to "Zuhause") {
            ui.onNodeWithText("Homeoffice").assertExists()
            ui.onNode(hasText("Unternehmen") and hasSetTextAction()).assertTextContains("Alt GmbH")
        }
    }

    @Test fun accountFormsSurviveRestoration() {
        show(entry("ACCOUNT", JSONObject().put("date", "2026-03-04"))) { AccountPage(it, date) }
        ui.pickDate("Kontobeginn  ·  04.03.2026", date.withDayOfMonth(1))
        choose("Übertrag", "Auszahlung")
        fill("Stunden (z. B. 4:30)", "2")
        fill("Begründung", "Beispiel")
        keeps("Stunden (z. B. 4:30)" to "2", "Begründung" to "Beispiel") {
            ui.onNodeWithText("Kontobeginn  ·  01.03.2026").assertExists()
            ui.onNodeWithText("−02:00").assertExists()
        }
    }

    @Test fun newTaskAndSelectedDaySurviveRestoration() {
        show { TasksPage(it, date) }
        ui.pickDate("Auswahl  ·  04.03.2026", date.minusDays(1))
        keeps { ui.onNodeWithText("Auswahl  ·  03.03.2026").assertExists() }
        open("Tätigkeit erfassen")
        fill("Projekt", "Beispielprojekt")
        fill("Beschreibung", "Beispieltext")
        toggle("Dauer in Minuten angeben").performClick()
        fill("Minuten", "90")
        fill("Name der Vorlage", "Beispielvorlage")
        keeps("Projekt" to "Beispielprojekt", "Beschreibung" to "Beispieltext", "Minuten" to "90",
            "Name der Vorlage" to "Beispielvorlage") { ui.onNodeWithText("Von  ·  03.03.2026").assertExists() }
        open("Abbrechen")
        ui.onNodeWithText("Auswahl  ·  03.03.2026").assertExists()
    }

    @Test fun taskEditSurvivesRestoration() {
        show(entry("TASK", JSONObject().put("project", "Alt").put("end", date.ms() + 9 * 3_600_000L))) { TasksPage(it, date) }
        open("Bearbeiten")
        fill("Kunde", "Beispielkunde")
        ui.pickHour("Ende  ·  ${(date.ms() + 9 * 3_600_000L).local().toLocalTime()}", 11)
        fill("Änderungsgrund (optional)", "Beispiel")
        keeps("Projekt" to "Alt", "Kunde" to "Beispielkunde", "Änderungsgrund (optional)" to "Beispiel") {
            ui.onNodeWithText("Ende  ·  ${LocalTime.of(11, 0)}").assertExists()
        }
    }

    @Test fun projectFormSurvivesRestoration() {
        show(entry("PROJECT", JSONObject().put("name", "Alt").put("company", "").put("client", ""))) { TasksPage(it, date) }
        open("Projekte und Kunden verwalten")
        open("Bearbeiten")
        fill("Projektname", "Neu")
        fill("Kunde", "Beispielkunde")
        keeps("Projektname" to "Neu", "Kunde" to "Beispielkunde") { ui.onNodeWithText("Änderung speichern").assertExists() }
    }

    @Test fun noteCorrectionSurvivesRestoration() {
        show(entry("NOTE", JSONObject().put("text", "Alt").put("date", date.toString()).put("section", ""))) { NotesPage(it, date) }
        open("Bearbeiten")
        fill("Tätigkeit, Ticket oder Besonderheit", "Neu")
        fill("Änderungsgrund (optional)", "Beispiel")
        keeps("Tätigkeit, Ticket oder Besonderheit" to "Neu", "Änderungsgrund (optional)" to "Beispiel") {
            ui.onNodeWithText("Notiz korrigieren").assertExists()
        }
    }

    private fun place(seq: Long = 1) = entry("PLACE", JSONObject().put("name", "Beispielort").put("lat", 0).put("lon", 0)
        .put("radius", 125).put("enabled", true), seq)

    @Test fun workplaceAndTraceFormsSurviveRestoration() {
        show(place()) { LocationPage(it) }
        open("Ändern")
        fill("Radius in Metern", "300")
        fill("Adresse suchen", "Beispielstraße 1")
        toggle("Diesen Ort bei der Erkennung verwenden").performClick()
        fill("Aufbewahrung in Tagen (1–90)", "14")
        keeps("Bezeichnung" to "Beispielort", "Radius in Metern" to "300", "Adresse suchen" to "Beispielstraße 1",
            "Aufbewahrung in Tagen (1–90)" to "14") {
            ui.onNodeWithText("Arbeitsort bearbeiten").assertExists()
            toggle("Diesen Ort bei der Erkennung verwenden").assertIsOff()
        }
    }

    @Test fun arrivalTimeSurvivesRestoration() {
        val options = prefs(app)
        val before = options.getBoolean("geofencing", false)
        options.edit().putBoolean("geofencing", true).commit()
        try {
            val now = System.currentTimeMillis()
            show(place(), entry("GEO", JSONObject().put("placeId", "synthetic-1").put("place", "Beispielort")
                .put("event", "ENTER"), 2, now - 1000, "Geofence")) { LocationPage(it) }
            open("Andere Uhrzeit eintragen")
            fill("Uhrzeit (HH:mm oder HH:mm:ss)", "07:15")
            keeps("Uhrzeit (HH:mm oder HH:mm:ss)" to "07:15")
        } finally {
            options.edit().putBoolean("geofencing", before).commit()
        }
    }

    @Test fun importSelectionSurvivesRestoration() {
        val file = File(attachments(app), "synthetic-import.json")
        try {
            val points = (0L..2).flatMap { day ->
                val at = date.plusDays(day).ms()
                listOf(at, at + 600_000).map { """{"timestampMs":"$it","latitudeE7":0,"longitudeE7":0,"accuracy":5}""" }
            }
            file.writeText("""{"locations":[${points.joinToString()}]}""")
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.attachments", file)
            val picker = object : ActivityResultRegistryOwner {
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
                    ) {
                        dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
                    }
                }
            }
            show(place()) { rows ->
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { ImportPage(workplaces(rows), rows) }
            }
            fun visit(day: Long) = ui.onNode(hasText(stamp(date.plusDays(day).ms()), substring = true) and isToggleable()).performScrollTo()
            fun awaitPreview() = ui.waitUntil(10_000L) {
                ui.onAllNodesWithText("3 neue Aufenthalte · 0 bereits vorhanden").fetchSemanticsNodes().isNotEmpty()
            }
            open("Standortdatei auswählen")
            awaitPreview()
            visit(1).performClick()
            toggle("Unveränderte Originaldatei mit SHA-256 aufbewahren").performClick()
            state.restart()
            awaitPreview()
            visit(0).assertIsOff()
            visit(1).assertIsOn()
            toggle("Unveränderte Originaldatei mit SHA-256 aufbewahren").assertIsOn()
            ui.onNodeWithText("1 Aufenthalte importieren").assertExists()

            // Another file must never inherit the ticks. The user has to choose again.
            file.writeText("""{"locations":[${points.drop(2).joinToString()}]}""")
            state.restart()
            ui.waitUntil(10_000L) {
                ui.onAllNodesWithText("2 neue Aufenthalte · 0 bereits vorhanden").fetchSemanticsNodes().isNotEmpty()
            }
            visit(1).assertIsOff()
            visit(2).assertIsOff()
            toggle("Unveränderte Originaldatei mit SHA-256 aufbewahren").assertIsOff()
        } finally {
            file.delete()
        }
    }

    @Test fun exportFormSurvivesRestoration() {
        show { ExportPage(it, date) }
        open(ReportKind.ARCHIVE.title)
        open(PeriodChoice.CUSTOM.title)
        ui.pickDate("Bis einschließlich  ·  04.03.2026", date.plusDays(5))
        fill("Name (optional)", "Beispielname")
        fill("Arbeitgeber (optional)", "Beispiel GmbH")
        toggle("Arbeitsbezogene Standortereignisse").performClick()
        toggle("Koordinatenskizze im PDF").performClick()
        keeps("Name (optional)" to "Beispielname", "Arbeitgeber (optional)" to "Beispiel GmbH") {
            ui.onNodeWithText("04.03.2026 – 09.03.2026").assertExists()
            ui.onNodeWithText(ReportKind.ARCHIVE.title).assertIsSelected()
            toggle("Koordinatenskizze im PDF").assertIsOn()
        }
    }

    @Test fun backupFormsSurviveRestorationWithoutSecrets() {
        show { BackupPage(it) }
        fill("Lokale Aufbewahrung in Tagen", "45")
        fill("HTTPS-Adresse des WebDAV-Ordners", "https://example.org/dav")
        fill("Benutzername", "beispiel")
        fill("Sicherungspasswort", "Synthetisches Passwort")
        fill("App-Passwort des Servers", "Synthetisches Passwort")
        keeps("Lokale Aufbewahrung in Tagen" to "45", "HTTPS-Adresse des WebDAV-Ordners" to "https://example.org/dav",
            "Benutzername" to "beispiel")
        // Passwords never go into the state that Android keeps outside the app.
        for (label in listOf("Sicherungspasswort", "App-Passwort des Servers"))
            ui.onNodeWithText(label).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test fun newWorkStartSurvivesRestoration() {
        state.setContent { WorkLogScreen(emptyList(), null) {} }
        val today = LocalDate.now()
        open("Arbeitsbeginn nachtragen")
        ui.pickDate("Datum  ·  ${today.format(germanDate)}", today.minusDays(1))
        keeps { ui.onNodeWithText("Datum  ·  ${today.minusDays(1).format(germanDate)}").assertExists() }
    }

    @Test fun workStartCorrectionSurvivesRestoration() {
        show(entry("START")) { WorkStartDialog(it.single(), rememberWriter()) {} }
        ui.onNodeWithText("Änderungsgrund (optional)").performTextReplacement("Beispiel")
        keeps("Änderungsgrund (optional)" to "Beispiel")
    }

    /** Room delivers the journal after the first frame. No page may start from an empty list. */
    @Test fun pagesWaitForTheJournal() {
        var rows by mutableStateOf<List<Entry>?>(null)
        state.setContent { WorkLogApp(rows, Intent().putExtra("page", "Hinweise")) {} }
        ui.onNodeWithContentDescription("Journal wird geladen").assertExists()
        ui.onNodeWithText("Arbeitstag in Stunden").assertDoesNotExist()
        rows = listOf(entry("LIMITS", JSONObject().put("max", 8)))
        keeps("Arbeitstag in Stunden" to "8")
        ui.onNodeWithContentDescription("Journal wird geladen").assertDoesNotExist()
        rows = null
        state.restart()
        rows = listOf(entry("LIMITS", JSONObject().put("max", 8)))
        ui.onNodeWithText("Arbeitstag in Stunden").assertTextContains("8")
    }
}
