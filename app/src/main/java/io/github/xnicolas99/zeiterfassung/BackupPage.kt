package io.github.xnicolas99.zeiterfassung

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream

@Composable
private fun SecretField(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
    )
}

@Composable
fun BackupPage(rows: List<Entry>) {
    val context = LocalContext.current
    val options = prefs(context)
    val vault = remember { BackupVault(context) }
    val scope = rememberCoroutineScope()
    var versions by remember { mutableStateOf(emptyList<File>()) }
    var pass by remember { mutableStateOf("") }
    var repeatPass by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(vault.configured) }
    var cloud by remember { mutableStateOf(vault.cloud) }
    var daily by remember { mutableStateOf(options.getBoolean("dailyBackup", false)) }
    var days by remember { mutableStateOf(options.getInt("backupDays", 30).toString()) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf(options.getString("backupResult", "").orEmpty()) }
    var selected by remember { mutableStateOf<File?>(null) }
    var source by remember { mutableStateOf<(() -> InputStream)?>(null) }
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    val valid = pass.trim().length >= 12 && pass == repeatPass

    suspend fun refresh() {
        versions = withContext(Dispatchers.IO) { backupVersions(context) }
        saved = vault.configured
        cloud = vault.cloud
    }
    LaunchedEffect(Unit) { refresh() }

    fun runAction(failure: String, action: suspend () -> String) {
        if (busy) return
        busy = true
        result = "In Arbeit …"
        scope.launch {
            try {
                result = action()
                context.tell(result)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                diagnose(context, DiagnosticEvent.BACKUP_FAILED)
                result = failure
                context.tell(result)
            } finally {
                busy = false
                refresh()
            }
        }
    }

    fun inspect(input: () -> InputStream) {
        preview = null
        source = input
        runAction("Datei oder Passwort ungültig. Integrität nicht bestätigt.") {
            preview = inspectBackup(context, input, pass.toCharArray())
            "Sicherung erfolgreich geprüft. Vorschau unten beachten."
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri?.scheme == "content") inspect { checkNotNull(context.contentResolver.openInputStream(uri)) }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val file = selected
        if (uri != null && file != null) {
            runAction("Kopie konnte nicht geprüft werden. Die lokale Version bleibt erhalten.") {
                copyVersion(context, file, uri)
                "Kopie gespeichert und geprüft"
            }
        }
    }

    Panel("Verschlüsselte Sicherung") {
        Text("${rows.size} Protokolleinträge und alle Anhänge. Das Passwort wird auch auf einem neuen Gerät benötigt. Getrennt und sicher aufbewahren.")
        SecretField("Sicherungspasswort", pass) { pass = it; preview = null }
        SecretField("Für neue Sicherung wiederholen", repeatPass) { repeatPass = it }
        if (pass.isNotEmpty() && !valid) Text("Für neue Sicherungen mindestens 12 Zeichen und identische Eingaben. Zum Prüfen genügt das erste Feld.")
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (result.isNotEmpty()) Text(result, style = MaterialTheme.typography.bodyMedium)
        Button(
            enabled = valid && !busy, modifier = Modifier.fillMaxWidth(),
            onClick = {
                runAction("Sicherung fehlgeschlagen. Speicher, Anhänge und Integrität prüfen.") {
                    val file = createVersion(context, pass.toCharArray())
                    selected = file
                    save.launch(file.name)
                    "Lokale Version geprüft. Kopie außerhalb der App speichern."
                }
            }
        ) { Text("Sichern und Kopie speichern") }
        Action("Sicherungsdatei prüfen") {
            if (pass.isBlank()) context.tell("Sicherungspasswort eingeben")
            else if (!busy) open.launch(arrayOf("*/*"))
        }
        preview?.let { info ->
            Text("Stand vom ${stamp(info.created)} · ${info.records} Einträge · ${info.files} Anhänge")
            if (info.compatible) {
                Text("Ergänzt das vorhandene Protokoll und übernimmt Darstellung sowie Erinnerungen.")
                Action("Wiederherstellung bestätigen") {
                    runAction("Wiederherstellung fehlgeschlagen. Speicherplatz und Datenstand prüfen.") {
                        inspectBackup(context, checkNotNull(source), pass.toCharArray(), info)
                        preview = null
                        pass = ""
                        repeatPass = ""
                        "Wiederhergestellt. Einstellungen beim nächsten Start prüfen."
                    }
                }
            } else Text("Dieser Stand ist älter oder weicht ab. Wiederherstellung nur auf einem leeren Gerät oder bei identischem Vorlauf möglich.")
        }
    }

    Panel("Automatik und App-Updates") {
        Text(if (saved) "Auf diesem Gerät ist ein Passwort im Android Keystore geschützt. Änderungen gelten nur für neue Sicherungen." else "Für tägliche Sicherungen und vor App-Updates ist ein lokal geschütztes Passwort nötig.")
        Action("Für automatische Sicherungen speichern") {
            if (!valid) context.tell("Passwort und Wiederholung prüfen")
            else runAction("Keystore nicht verfügbar") {
                val secret = pass
                withContext(Dispatchers.IO) { vault.remember(secret) }
                pass = ""
                repeatPass = ""
                "Passwort auf diesem Gerät geschützt"
            }
        }
        if (saved) {
            Toggle("Täglich lokal sichern", daily) {
                daily = it
                options.edit().putBoolean("dailyBackup", it).apply()
                scheduleBackup(context)
            }
            Action("Gespeichertes Passwort entfernen") {
                daily = false
                options.edit().putBoolean("dailyBackup", false).apply()
                scheduleBackup(context)
                vault.forgetPassphrase()
                saved = false
            }
        }
        Field("Lokale Aufbewahrung in Tagen", days) { days = it.filter(Char::isDigit).take(4) }
        Action("Frist übernehmen") {
            val value = days.toIntOrNull() ?: 0
            if (value in 1..3650) {
                options.edit().putInt("backupDays", value).apply()
                context.tell("Bei der nächsten erfolgreichen Sicherung werden ältere lokale Versionen entfernt.")
            } else context.tell("1 bis 3650 Tage eingeben")
        }
    }

    Panel("Nextcloud und WebDAV") {
        Text("Optionaler HTTPS-Upload der täglichen Version in einen bestehenden Ordner. Sicherungen am Server separat verwalten. Zur Wiederherstellung zuerst die Datei herunterladen.")
        if (cloud) {
            Text("WebDAV ist eingerichtet.")
            Action("Neueste lokale Version hochladen") {
                val file = versions.firstOrNull()
                if (file == null) context.tell("Zuerst lokal sichern")
                else runAction("Upload fehlgeschlagen. Ziel, Verbindung und vorhandene Version prüfen.") {
                    withContext(Dispatchers.IO) { vault.upload(file) }
                    "Verschlüsselte Datei hochgeladen"
                }
            }
            Action("WebDAV trennen und Zugang entfernen") { vault.forgetDav(); cloud = false }
        } else {
            Field("HTTPS-Adresse des WebDAV-Ordners", server) { server = it }
            Field("Benutzername", user) { user = it }
            SecretField("App-Passwort des Servers", token) { token = it }
            Action("Zugang geschützt speichern") {
                runAction("HTTPS-Ordner, Zugang und Keystore prüfen") {
                    val config = Triple(server.trim(), user.trim(), token)
                    withContext(Dispatchers.IO) { vault.configure(config.first, config.second, config.third) }
                    token = ""
                    user = ""
                    server = ""
                    "WebDAV eingerichtet"
                }
            }
        }
    }

    Panel("Lokale Versionen · ${versions.size}") {
        Text("Beim Deinstallieren gehen lokale Dateien verloren. Eine externe Kopie schützt bei Geräteverlust.")
        var count by remember { mutableIntStateOf(5) }
        versions.take(count).forEach { file ->
            Text("${stamp(file.lastModified())} · ${file.length() / 1024 + 1} KB")
            Action("Kopie speichern") {
                if (!busy) { selected = file; save.launch(file.name) }
            }
            Action("Prüfen und wiederherstellen") {
                if (pass.isEmpty()) context.tell("Sicherungspasswort eingeben")
                else if (!busy) inspect { file.inputStream() }
            }
        }
        if (versions.size > count) Action("Ältere Versionen zeigen") { count += 10 }
    }
}
