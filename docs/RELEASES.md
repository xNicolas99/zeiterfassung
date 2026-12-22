# Releases und In-App-Updates

## Installation und Aktualisierung

Die produktive Paket-ID ist dauerhaft `io.github.xnicolas99.zeiterfassung`. Eine Test-APK (RC1 mit `.debug`, RC2 mit `.preview`) installiert sich daneben und hat einen eigenen Datenbestand. Sie kann den öffentlichen Versionsstand abrufen. Android akzeptiert sie nicht als Update der produktiven App. Für den Umzug von der Testversion zuerst eine verschlüsselte Sicherung exportieren und in der leeren produktiven App wiederherstellen.

Unter **Optionen → Updates** stehen der installierte Stand, die manuelle Prüfung und bei einer neueren Version die Versionshinweise. Die tägliche Prüfung ist anfangs an, der automatische Download aus und die WLAN-Beschränkung an. WorkManager führt die erste planmäßige Prüfung frühestens nach einem Tag und bei bestehender Verbindung aus. Energiesparen, ein erzwungener App-Stopp und HyperOS können Hintergrundaktionen verschieben. Die Benachrichtigung lässt sich unter **Erinnerungen** separat ausschalten.

1. Unter **Sicherung** ein sicheres Passwort speichern und eine externe Sicherung erstellen. Passwort getrennt aufbewahren. Vor jeder Installation legt WorkLog zusätzlich eine geprüfte verschlüsselte lokale Version an. Bei fehlendem Passwort, unzureichendem Speicher oder fehlgeschlagener Sicherung erfolgt keine Installation.
2. Unter **Updates** prüfen und gegebenenfalls herunterladen. Ein abgebrochener Download kann wiederholt werden. Der Abbruch unterdrückt weitere automatische Versuche für dieselbe Prüfsumme.
3. **Installation vorbereiten** antippen. Falls Android danach fragt, die Installation aus dieser Quelle erlauben. Zurück in WorkLog erneut auf die Schaltfläche tippen und den Systemdialog bestätigen. Die Freigabe lässt sich danach wieder entziehen. Eine abgebrochene Installation ist kein Grund für eine Deinstallation.
4. App öffnen, Versionsnummer, letzte Buchungen, Saldo und Geofences kontrollieren. Die App verwendet ausschließlich nichtdestruktive Datenbankmigrationen.

## Eine Schicht während eines Updates

Die automatische Update-Pause gilt für ein **in WorkLog gestartetes Update der produktiven App**. Bei Download, Prüfung und Sicherung läuft die Arbeitszeit weiter. Direkt vor dem Android-Dialog merkt sich WorkLog bei laufender Arbeit den Zeitpunkt und den letzten Buchungsstand im privaten Gerätespeicher. Android meldet den genauen Zeitpunkt des Bestätigungstipps nicht zuverlässig. Die Dialogzeit kann daher zur Pause zählen.

Nach dem Paketwechsel prüft die App beim Start, beim Systemereignis und bei einer Erfolgsmeldung die Zielversion und den von Android gemeldeten Installationszeitpunkt. Sie trägt die Pause und die Fortsetzung gemeinsam im Journal nach. Eine Verzögerung bis zum nächsten Öffnen zählt dadurch nicht zur Pause. Eine bereits laufende Pause bleibt offen. Ein Abbruch oder eine fehlgeschlagene Installation erzeugt keine Pausenbuchung.

Beispiel für die **Zeitachse** bei einer laufenden Schicht von 08:00 bis 09:00 Uhr

| Zeitpunkt | Ereignis |
| --- | --- |
| 08:50:01 | Update-Pause beginnt |
| 08:50:06 | Update-Pause endet |

Das ergibt fünf Sekunden Pause, 59 Minuten und 55 Sekunden Nettoarbeit und weiterhin einen einzigen Arbeitsabschnitt. Die Übersicht zeigt Stunden und Minuten. Die Zeitachse enthält auch die Sekunden.

Schon vor dem Installationsdialog vergleicht WorkLog die Gerätezeit mit dem Timer der laufenden Schicht. Weichen beide um mehr als eine Minute voneinander ab, setzt WorkLog die Zeitbasis der Schicht nicht durch eine Update-Pause zurück. Auch ein von einer früheren App-Version vorgemerkter Installationszeitraum wird nach dem Update erneut geprüft.

Bei unklarem Zeitablauf, zum Beispiel einem Zeitwechsel, einem Neustart, über 15 Minuten im Installationsdialog oder einer widersprüchlichen manuellen Buchung, nimmt WorkLog keinen geschätzten Abzug vor. Unter **Optionen → Updates** erscheint ein Hinweis. Über die Zeitachse kannst du die Buchungen prüfen und bei Bedarf korrigieren. Bei einer außerhalb der App angestoßenen APK-Installation fehlt der verlässliche Beginn für diese Funktion. Auch der einmalige Wechsel zwischen getrennten Testpaketen erfolgt per Sicherung.

## Vorabversionen

Ein bewusst gesetzter Tag wie `v1.0.0-rc.2` auf einem Commit aus `main` startet den [Test-Workflow](../.github/workflows/preview.yml). Alternativ lässt sich dieser manuell auf einem bestehenden RC-Tag starten. Der Tag muss zur Version der Variante `preview` passen. Der Workflow führt die JVM-Tests und Lint aus, baut eine universelle APK und prüft Signatur, Ausrichtung, Paket-ID, Versionsname, Startaktivität und die vier unterstützten CPU-Architekturen. Nur ein zweiter Job ohne Quellcode-Checkout schreibt den Entwurf auf GitHub. Der Entwurf enthält die Test-APK und die SHA-256-Datei. Der Workflow hat keinen Zugriff auf die produktive Signierumgebung.

Vor der manuellen Veröffentlichung beide Dateien aus dem Entwurf laden, den SHA-256-Wert vergleichen und die APK nochmals mit `bash scripts/check-preview.sh DATEI TAG` prüfen. Als Vorabversion veröffentlichen. Der stabile Update-Kanal ignoriert Vorabversionen.

Jeder neue Runner erzeugt einen temporären Testschlüssel. Bei einem Signaturwechsel kann Android ein vorhandenes Testpaket nicht aktualisieren. Vor dem Wechsel eine verschlüsselte Sicherung außerhalb der App speichern und prüfen. Erst nach geprüfter Sicherung gegebenenfalls das alte Testpaket entfernen, die neue App installieren und die Daten wiederherstellen. Der Wechsel zur produktiven Paket-ID ist ohne vorherige Deinstallation möglich.

## Öffentlicher Feed

Der Updater fragt [das letzte stabile GitHub-Release](https://api.github.com/repos/xNicolas99/zeiterfassung/releases/latest) ohne Token ab. GitHub und seine Downloadserver erhalten technisch notwendige Verbindungsdaten wie die IP-Adresse. Arbeitsdaten und Standortdaten werden nicht hochgeladen. Die App verwendet ETags, Verbindungs- und Lesefristen sowie begrenzte automatische Wiederholungen mit wachsendem Abstand. HTTP 404, Drosselung, Verbindungsprobleme und ungültige Daten werden in der App angezeigt. Bei einem privaten Repository ist ein eigener öffentlicher Feed oder ein gesondert abgesicherter Kanal nötig.

Nur fertig veröffentlichte Releases aus [xNicolas99/zeiterfassung](https://github.com/xNicolas99/zeiterfassung/releases) mit einem stabilen Tag `v<versionName>` und genau drei Assets sind vorgesehen.

| Datei | Inhalt |
|---|---|
| `WorkLog.apk` | universelle produktive APK mit der langfristigen Signatur |
| `WorkLog.apk.sha256` | SHA-256 im Format von `sha256sum` |
| `update.json` | Prüfwerte der tatsächlich signierten APK |

Beispiel für das Schema mit rein illustrativen Werten

```json
{
  "schemaVersion": 1,
  "applicationId": "io.github.xnicolas99.zeiterfassung",
  "versionCode": 1,
  "versionName": "0.1.0",
  "apkAsset": "WorkLog.apk",
  "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
  "sizeBytes": 12345678
}
```

Der Updater folgt für Release-Dateien nur HTTPS-Weiterleitungen auf ausgewählte GitHub-Downloadhosts. Er prüft die Dateigröße bis maximal 200 MiB, SHA-256, Paket-ID, `versionCode`, Versionsnamen und die exakte Menge der aktuellen Signaturzertifikate gegen die installierte App. Der numerische `versionCode` muss steigen. Eine Schlüsselrotation braucht vorab ein eigenes Migrationskonzept. Die zusätzliche Prüfsummendatei dient auch dem manuellen Vergleich. Die Prüfsumme allein belegt keine Herkunft. Android prüft die Signatur nochmals bei der Installation über PackageInstaller. Die APK liegt im privaten Cache und kann bei Speicherknappheit erneut heruntergeladen werden.

## Einmalige Freigabe der Release-Pipeline

[WorkLog 1.0.0](https://github.com/xNicolas99/zeiterfassung/releases/tag/v1.0.0) und [1.0.1](https://github.com/xNicolas99/zeiterfassung/releases/tag/v1.0.1) wurden außerhalb von GitHub mit demselben dauerhaften Schlüssel signiert. Der öffentliche SHA-256-Fingerabdruck des Zertifikats ist `10b3573fc8693d447990ad21c5febf3d5ae41128f50b822c1b22f63bc60e6c58`. Den Keystore `WorkLog.p12` und das Passwort getrennt sichern. Ein neuer Schlüssel wäre mit den installierten Apps nicht kompatibel.

### Einrichtung durch den Eigentümer

Auf einem vertrauenswürdigen Rechner mit Git, [GitHub CLI](https://cli.github.com/), Python 3 und JDK 17 mit `keytool` ausführen. Die bestehende PKCS12-Datei muss außerhalb des Projektordners liegen. Das Passwort wird nur im lokalen Terminal verdeckt abgefragt. Keine Passwörter oder Schlüssel an einen Chat, an ein Issue oder als Workflow-Eingaben senden.

1. Als `xNicolas99` mit Administratorrechten bei GitHub anmelden und den aktuellen Stand von `main` auschecken. Bei einem vorhandenen Checkout im Projektordner stattdessen `git switch main` und `git pull --ff-only` verwenden.

   ```bash
   gh auth login --hostname github.com --web
   gh repo clone xNicolas99/zeiterfassung
   cd zeiterfassung
   ```

2. Den [Workflow](../.github/workflows/release.yml) und das [Einrichtungsskript](../scripts/setup-signing.py) prüfen. Anschließend den Pfad zur bereits gesicherten Datei einsetzen. Unter Windows bei Bedarf `py -3` anstelle von `python3` verwenden.

   ```bash
   python3 scripts/setup-signing.py "/Pfad/zur/WorkLog.p12"
   ```

3. In [Environments → worklog-production](https://github.com/xNicolas99/zeiterfassung/settings/environments) die Tag-Beschränkung und die beiden Secret-Namen prüfen. In [Actions → Variables](https://github.com/xNicolas99/zeiterfassung/settings/variables/actions) muss `WORKLOG_AUTO_RELEASE_ENABLED` den Wert `true` haben. Die Einrichtung legt weder einen Tag noch eine neue App-Version an.

Das Skript prüft Konto, Repository, Workflow auf `main`, Schlüsselalias `worklog` und Fingerabdruck. Es aktiviert die Freigabepflicht für Workflows aller externen Fork-Beiträge. Unter [Actions → General](https://github.com/xNicolas99/zeiterfassung/settings/actions) gilt dann „Require approval for all external contributors“. Das betrifft externe Pull Requests. Die Freigabe einer stabilen Version erfolgt weiterhin durch den geschützten Tag.

Das Skript legt den aktiven GitHub-Regelsatz `WorkLog release tags` für `v*.*.*` an. Nur Repository-Administratoren können diese Tags erstellen, ändern oder löschen. Das gilt auch für passende RC-Tags. Die separate Umgebung `worklog-production` wird von den früheren Workflows auf den Tags bis 1.0.1 nicht verwendet. Sie akzeptiert ausschließlich Tags dieses Musters. Die GitHub CLI verschlüsselt `ANDROID_KEYSTORE_B64` und `ANDROID_KEYSTORE_PASSWORD` lokal für diese Umgebung. Das Skript setzt den Freigabeschalter zuletzt. Bei einem abweichenden gleichnamigen Tag-Regelsatz oder unzulässigen Umgebungsregeln stoppt das Skript. Bereits eingerichtete manuelle Genehmigungen bleiben wirksam.

Bei HTTP 403 braucht die angemeldete Identität die Rechte zum Verwalten der Actions-Einstellungen, Regelsätze, Umgebungen, Umgebungs-Secrets und Actions-Variablen. Ein normaler Git-Push reicht dafür nicht aus. Nach einer unterbrochenen Übertragung zuerst die Einstellungen prüfen. Nur wenn die Freigabe inaktiv ist und beide Secret-Werte ausdrücklich erneut geschrieben werden sollen, denselben Aufruf mit `--resume` wiederholen. GitHub zeigt die gespeicherten Werte später nicht an. Für eine Sperre `WORKLOG_AUTO_RELEASE_ENABLED` auf `false` setzen.

### Künftige Updates

1. In `app/build.gradle.kts` `versionName` und `versionCode` gegenüber **allen** stabilen Releases erhöhen. Auf 1.0.1 (5) kann beispielsweise 1.0.2 (6) folgen. Den [Android-Check](../.github/workflows/android-check.yml) einschließlich der Android-Tests ausführen und die geprüften Änderungen nach `main` übernehmen.
2. Erst zur Veröffentlichung als Eigentümer den passenden Tag `v<versionName>` auf dem geprüften Commit anlegen und zu GitHub pushen. Das ist die Freigabe für die automatische Signierung und Veröffentlichung. Branch-Pushes, Pull Requests und RC-Tags lösen den stabilen Workflow nicht aus. Bei einem vorübergehenden Fehler kann der Eigentümer den Workflow mit dem bestehenden stabilen Tag erneut starten.
3. Der [Release-Workflow](../.github/workflows/release.yml) prüft Tag, Commit, Zugehörigkeit zu `main`, Tests, Lint, Paket, ABI, Versionsname, numerischen Code und Release-Historie. Er bricht bereits vor der Signierung ab, wenn die Umgebung fehlt oder die Beschränkung auf ausgewählte Referenzen deaktiviert ist. Build und Vorprüfung laufen auf getrennten, frischen GitHub-Runnern ohne Signaturschlüssel. Nur der isolierte Signierjob erhält die beiden Secrets. Er führt keine Projektskripte aus und prüft vor der Signierung die Bytegleichheit mit der Vorprüfung. Das installierte Zertifikat, die Paket-ID und das Update-Manifest werden anhand der signierten APK verifiziert.
4. Nur der letzte Job darf Releases schreiben. Der Job vergleicht die APK, die Prüfsummendatei und das Manifest zuerst mit den separat vom Signierjob übergebenen SHA-256-Werten. Er prüft die drei hochgeladenen Dateien im Entwurf anhand von Name, Zustand, Größe und SHA-256. Anschließend veröffentlicht er die Version als jüngste stabile Ausgabe und vergleicht das öffentlich heruntergeladene Manifest. Ein vorhandener Entwurf mit demselben Tag blockiert einen neuen Lauf. Bei einem Fehler zuerst auf GitHub den Entwurf oder die bereits öffentliche Ausgabe prüfen. Eine bestehende Veröffentlichung niemals überschreiben.

Der manuelle Android-Check ist von der Produktion getrennt. Beim ersten echten Lauf mit einem neuen stabilen Tag in **Actions → Signed WorkLog release → build** den Schritt **Require existing stable tag on main** prüfen. Meldet GitHub für den Tag kein `GITHUB_REF_PROTECTED=true`, stoppt der Build vor der Signierung. Dann den aktiven Regelsatz und das Tag-Muster prüfen und die Schutzabfrage beibehalten. Erst ein erfolgreicher Lauf mit dem neuen Tag bestätigt die produktive Signierung. Die Installation auf dem Telefon erfordert weiterhin die Android-Bestätigung.

## Prüfplan

- Auf Linux mit Python 3, Bash, jq und GNU Coreutils führt `python3 -B -m unittest discover -s scripts/tests` die Tests der Einrichtung und der Release-Prüfungen ohne GitHub-Zugang aus.
- `UpdatePolicyTest` prüft u. a. fehlende und doppelte Assets, fremde URLs, unvollständige Downloads, abweichende Bytes, Abbruch, abweichende Paket- und Signaturidentitäten sowie ungültige Versionsdaten.
- `UpdateIntegrationTest` prüft auf Android die Ablehnung der eigenen APK als vorgetäuschtes Upgrade und den Aufbau des Widgets.
- Vor dem ersten Folgeupdate mit einem getrennten Testkanal prüfen, ob ein echtes signiertes Folgepaket über den Systemdialog installierbar ist, ob verweigerte Berechtigungen und Abbruch die Ausgangsversion erhalten und ob Daten, Sicherungen und Geofences nach dem Upgrade verfügbar sind. Der Produktivkanal darf keine Testschlüssel akzeptieren.

Weitere Informationen bieten die [GitHub Releases API](https://docs.github.com/en/rest/releases/releases#get-the-latest-release), die [Android-Signaturanleitung](https://developer.android.com/build/publish/app-signing) und [PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller).
