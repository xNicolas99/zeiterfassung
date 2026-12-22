# Anforderungsliste und Prüfung

## Nachprüfung von Pull Request 6

Der [Android-Check](https://github.com/xNicolas99/zeiterfassung/actions/runs/51084095228) für den [Entwicklungsstand `635e592`](https://github.com/xNicolas99/zeiterfassung/commit/635e592b721075e05171f1bdc33e695725ee0fb1) bestand alle 33 Tests auf dem Android-15-Emulator. Die folgenden Ausschnitte stammen aus dem Test der Jahresstatistik mit 320 dp Breite und synthetischen Daten.

- [Jahresstatistik bei 150 % Schriftgröße](images/jahresstatistik-150.png) zeigt „Haben / Soll“ über der Stundenangabe.
- [Monatsbalken bei 200 % Schriftgröße](images/monate-200.png) zeigt alle zwölf Monatsnamen, jeweils in einer Zeile.

Die Android-Tests prüfen die Anfragen an das Geofencing-SDK nach einer Abfahrt und während eines laufenden Besuchs. Für die tatsächliche Zustellung der Signale beim Öffnen kurz nach Ankunft steht die [Geräteprüfung](STANDORTE.md#prüfung-auf-einem-echten-gerät) aus. Alle 136 JVM-Tests bestanden in Europe/Berlin, UTC und America/New_York, darunter die [Fälle für mehrere Abschnitte](ALLTAG.md#hinweise-bei-mehreren-abschnitten).

## Version 1.0.1 · Versionscode 5

Die [Änderungsübersicht](1.0.1.md) ordnet die Korrekturen den 38 Befunden aus der Prüfung der Version 1.0.0 zu. Der [Wechsel von 1.0.0 auf 1.0.1](https://github.com/xNicolas99/zeiterfassung/actions/runs/51068901328) mit Live-Abruf, Download und Android-Bestätigung verlief auf dem Android-15-Emulator erfolgreich. Die Testschicht lief nach acht Sekunden Update-Pause weiter. Ältere Prüfstände beschreiben die damaligen Versionen.

## Version 1.0.0

Die [stabile Version 1.0.0](https://github.com/xNicolas99/zeiterfassung/releases/tag/v1.0.0) hat Versionscode 4. Die Abschnittsnummern entsprechen dem Entwicklungsauftrag.

- Der [Android-Check](https://github.com/xNicolas99/zeiterfassung/actions/runs/51036636826) lief mit 76 JVM-Tests und 14 bestandenen Android-Tests auf einem frischen Android-15-Emulator. Die Oberflächentests bedienten die Stempeluhr, öffneten das Wochenmodell und das Diagnoseprotokoll. Die Update-Seite zeigte eine synthetische Folgeversion. Die Test-APK verwendet dieselben App-Quellen wie v1.0.0 mit einer eigenen Paket-ID.
- Der [unsignierte Release-Build](https://github.com/xNicolas99/zeiterfassung/actions/runs/51036194280) stimmte nach dem Ausrichten bytegenau mit dem lokal gebauten Paket überein. Die drei veröffentlichten Dateien wurden ohne Anmeldung abgerufen. Der Update-Code akzeptierte Metadaten, Größe und Prüfsumme. Die öffentliche APK trägt die geprüfte dauerhafte Signatur.
- Ein echter Wechsel zwischen zwei stabilen Versionen über den Android-Installationsdialog und ein Test auf einem physischen HyperOS-Gerät stehen noch aus. Die folgenden älteren Prüfberichte beschreiben jeweils den damaligen Stand.

| Abschnitt | Umgesetzt | Prüfung und verbleibende Grenzen |
|---|---|---|
| 1–3 · Projekt und Technik | Native Kotlin-App, Compose Material 3, Hilt, Room, Flow, WorkManager, Standortdienste, Keystore, Android-PDF, Gradle-Wrapper | Debug, Android-Testpaket und unsignierter Release kompiliert. Keine physische Geräteabnahme. |
| 4 · Bedienung | Deutsche Oberfläche, fünf Hauptziele, Hell/Dunkel/System, Fortschritt, Schnellaktionen, Widget | Compose-Navigation und Bildschirmfotos im Emulator. Widget auf einem echten Launcher, TalkBack, große Schrift, Querformat und Tablets noch praktisch prüfen. |
| 5 · Zeiterfassung | Start, Pause, Weiter, Ende, nachträgliche Abschnitte, Unterbrechungen, Arbeitsarten, Unternehmen und Orte, Korrekturen und Storno | JVM-Tests für mehrere Abschnitte, mehrere Pausen, offene Tage, Sekunden, Mitternacht und Zeitwechsel. Arbeitsarten wie Bereitschaft zählen voll. Es gibt keine tarifliche Gewichtung. |
| 6 · Arbeitszeitkonto | Wochenstunden als Dezimalzahl oder Stunden und Minuten, auswählbare Tage und Einzelwerte, drei Sollmodelle mit Gültigkeit, Überträge, Auszahlungen und Freizeitausgleich | Teilzeit, volle Monate, Schaltjahr, 173:20, Wechsel und Jahresgrenze automatisiert geprüft. Ein gemeinsames Konto für alle Unternehmen. |
| 7 · Tätigkeiten | Projekte, Kunden, Kategorien, Timer, Zeit oder Dauer, Freitext, Tickets, Vorlagen und Auswertungen | Sechs JVM-Tests. Überschneidungen verändern das Arbeitskonto nicht. Stündliche Hinweise sind von WorkManager abhängig. |
| 8–11 · Orte und Import | Ort über Karte, Adresse, Position oder Koordinaten, Geofencing, Besuche, Bestätigung, optionale Spur, GeoJSON, GPX, Timeline und Takeout mit Vorschau und Originaloption | Zwölf JVM-Tests mit synthetischen Beispielen. [Unterstützte Formate und Grenzen](STANDORTE.md). Reale Dienste und Kartenaufruf offen. Maximal 100 aktive Geofences, Standortimport bis 8 MiB je Datei. Keine Garantie für Varianten neuer Google-Exporte. Keine garantierte Erkennung jeder Abweichung oder Lücke. |
| 9 · Erinnerungen | Getrennte Schalter, Benachrichtigungsaktionen, Standort-Rückfrage mit weiteren Aktionen in der App, Duplikatbegrenzung | Regeltests bestanden. Android kann verzögern oder Meldungen unterdrücken. Zeitfenster und Pausenhinweise sind einfache Regeln. |
| 12 · Integrität | Append-only-Journal, SHA-256-Verkettung, Korrekturhistorie, Prüfung, signiertes ZIP | Hash- und Änderungsfälle, Migration und unabhängiger ZIP-Prüfer getestet. [Grenzen lokaler Nachweise](DATENSCHUTZ.md). Export mit Android-Keystore-Signatur im Emulator geprüft. |
| 13 · Notizen | Tages- und Abschnittsnotizen, freiwillige Anhänge mit Importzeit und Prüfsumme, Antragszuordnung | Dateinamen und Auswahlregeln geprüft. 64 MiB je Anhang. Dateiauswahl und externe Betrachter auf dem Zielgerät prüfen. |
| 14–15 · Kalender und Urlaub | Tages-, Wochen-, Monats- und Jahresansichten, Tagesarten, Jahresanspruch, Zusatz, Übertrag, sechs Status, halbe Tage, jahresübergreifende Planung und Nachweis | Urlaubs- und Feiertagsregeln geprüft. Halbtage gelten einheitlich pro gewähltem Zeitraum. Keine automatische Statusumstellung, kein Verfall. Landesweite Feiertagsregeln ohne vollständige kommunale oder historische Sonderfälle. |
| 16 · Hinweise | Einstellbare Grenzen für lange Tage, fehlende Pausen, Ruhezeiten, offene Schichten, Konflikte und Standortdifferenz | Orientierungswerte ohne Rechtsprüfung. Amtliche Seiten waren durch die Netzwerkregel der Cloud gesperrt. Aktueller Quellenabgleich offen. |
| 17–18 · Auswertungen | Diagramme, getrennte Kontopositionen, versionierte Monats- und Jahresabschlüsse, native A4-Berichte, CSV, JSON, XLSX und signierte ZIPs | 41 synthetische Tageswerte formatübergreifend geprüft. Layoutprobe über Desktop-Skia. PDF-Erzeugung und Seitenformat im Emulator geprüft. Android-Druck auf einem Gerät prüfen. Karte im Bericht ist eine Koordinatenskizze. Anhänge sind wählbare ZIP-Dateien mit PDF-Verzeichnis. |
| 19 · Sicherungen | Manuelle und tägliche verschlüsselte Versionen, Wiederherstellung auf leerem oder passendem Stand, Keystore-Speicher für Automatik, optionaler HTTPS-WebDAV-Upload, App-Schutz | Fehlerfälle und Wiederherstellung in zwei getrennten Datenbanken geprüft. Reales Zweitgerät, Biometrie und Nextcloud-Server offen. Kein Zusammenführen divergierender Journale. Server-Download über einen Dateianbieter. [Umfang und Größenlimits](DATEN.md). |
| 20–21 · Gerät und Zeit | Geführte Einrichtung, Diagnose, Neustart-Empfänger, monotone laufende Uhr, UTC, Zone und Zeitwechselereignisse | Logiktests bestanden. Ein erzwungener Prozessabbruch, echter Reboot, Zeitzonenwechsel auf Reisen sowie HyperOS-Verhalten sind offen. Auswertungen verwenden die aktuelle Gerätezone. |
| 22–23 · Updates und Release | Stabile GitHub-Releases, manuell/täglich, WLAN und Downloadoptionen, Prüfsummen, Paket- und Signaturprüfung, Sicherung vor PackageInstaller, gesperrter Tag-Workflow | Sieben JVM-Tests für den Updater und lokale Workflow-Prüfungen. End-to-End-Upgrade und Freigabe der produktiven Signierumgebung stehen aus. Reproduzierbare Versionsvorgaben, keine nachgewiesene Bitidentität auf verschiedenen Rechnern. |
| 24 · Privatsphäre | Keine persönlichen Beispieldaten, keine Telemetrie, lokale Datenhaltung, kein Konto notwendig, getrennte Test-ID | Geheimnis- und Dateiprüfung vor Push. Die App-Datenbank ist nicht zusätzlich verschlüsselt. Automatische Updateabfrage standardmäßig aktiv. |
| 25–27 · Lieferung | Quellcode, Tests, APK-Build, Dokumentation und vorbereiteter Release-Prozess | Siehe Ergebnisse unten. Offene Prüfungen vor einer Freigabe auf einem separaten Testgerät durchführen. |

## Prüfstand für 1.0.0-rc.2

RC2 verwendet die Kennung `io.github.xnicolas99.zeiterfassung.preview` und Versionscode 3. RC1 mit Code 2 bleibt daneben installierbar. Der zukünftige Produktivbuild verwendet Code 4. Die beiden Testversionen und die produktive App haben getrennte Datenbestände. Die [Anleitung für den Wechsel](../README.md) beschreibt den Umzug mit einer verschlüsselten Sicherung.

- `bash scripts/check-app.sh` war erfolgreich. Alle 76 JVM-Tests bestanden. Es gab keine übersprungenen Tests. Debug-Lint meldete 0 Fehler und 63 Warnungen. Das Android-Testpaket wurde gebaut.
- Je fünf neue Tests betreffen die Korrektur des Arbeitsbeginns, die Begrenzung und Löschung des Diagnoseprotokolls sowie die automatische Update-Pause. Der Zeitraum 08:50:01 bis 08:50:06 ergab fünf Sekunden Pause, 3.595 Sekunden Nettozeit in einer Stunde und einen laufenden Arbeitsabschnitt. Die Wiederholung derselben Meldung erzeugte keine zweite Pause.
- Sieben weitere Tests liefen in der unten beschriebenen isolierten Robolectric-Umgebung mit API 35. Geprüft wurden der Abbruch des Beginn-Dialogs, das Ein- und Ausschalten der Diagnose mit Löschung, die Stempeluhr, das Wochenmodell, eine korrigierte Schicht samt Update-Pause in Room, die Migration und die verschlüsselte Übernahme einschließlich eines offenen Abschnitts in eine zweite Datenbank. Die Einrichtung von WorkManager in dieser Testkopie entspricht der unten dokumentierten Abweichung.
- Die Android-Systeminstallation einschließlich des tatsächlichen Bestätigungsdialogs, das Überleben eines realen Paketwechsels und Standortmeldungen im Hintergrund auf HyperOS sind weiterhin offen. Es war kein Testgerät mit ADB verbunden. Die automatische Pause gilt für künftige In-App-Updates der produktiven Ausgabe. Die Vorabversionen prüfen ausschließlich den stabilen Versionsstand.

## Prüfstand für 1.0.0-rc.1

Die Version für Android 9 und neuer trägt den Versionscode 2. Die Tests liefen lokal in der Cloud mit den unten aufgeführten Werkzeugversionen.

- `bash scripts/check-app.sh` lief erfolgreich. Alle 61 JVM-Tests bestanden. Es wurde kein Test übersprungen.
- Debug-APK, Android-Testpaket, Testfassung `preview` und unsignierte Release-APK wurden gebaut. Lint meldete für Debug, Preview und Release jeweils 0 Fehler und 55 Warnungen.
- `bash scripts/check-preview.sh` bestätigte die APK-Signatur, 16-KiB-Ausrichtung, Paket-ID mit der Endung `.debug`, Version, Startaktivität und die vier CPU-Architekturen. Der Prüfer wies einen stabilen Tag und die Debug-APK zurück. Die Testfassung ist nicht debuggierbar. Der lokale Testschlüssel unterscheidet sich vom temporären Schlüssel eines GitHub-Runners.
- Die Release-APK trägt die produktive Paket-ID und den Versionsnamen `1.0.0`. Die stabile Version ist nicht freigegeben. Die unten beschriebenen Einschränkungen der Gerätetests gelten weiter.

## Prüfergebnisse der Entwicklungsversion 0.1.0

Für den Quellstand `6af5650` liefen in der vorbereiteten Cloud JDK 17, Gradle 9.6.1, AGP 9.4.0, Build Tools 36.0.0 und Android-Plattform 37.0. Das Setup musste den im SDK-Katalog tatsächlich vorhandenen Paketnamen verwenden. Die Änderungen an Setup und Umgebungsprüfung sind in [CLOUD-SETUP.md](CLOUD-SETUP.md) erklärt.

| Befehl oder Prüfung | Ergebnis |
|---|---|
| `bash scripts/check-env.sh` | Werkzeuge vorhanden, kein KVM |
| `bash scripts/check-app.sh` | BUILD SUCCESSFUL in 2m 58s, 60 Tasks, JVM-Tests, Debug-Lint und Debug-APK |
| `./gradlew :app:assembleDebugAndroidTest :app:assembleDebug :app:assembleRelease :app:lintRelease` | BUILD SUCCESSFUL in 7m 30s, 133 Tasks |
| Lint, beide Varianten | Jeweils 0 Fehler und 55 Warnungen. Überwiegend Kotlin-Erweiterungen, neuere Paketversionen und Bedienung der Kartenansicht. |
| `apksigner verify --verbose` und `zipalign -c -P 16 4` | Debug-APK erfolgreich geprüft, eine Debug-Signatur v2, kein produktiver Schlüssel |
| `aapt2 dump badging` | Debug-ID mit .debug, Release-ID ohne Suffix, Version 0.1.0 (1), minSdk 28, targetSdk 37, universelle APK |
| APK SHA-256 des bereitgestellten Teststands | `f08a91829d0ae7d1e2e696f49a3f950c308a7cbd906a373af59c62abaae9c408` |
| Gradle-Wrapper-JAR | Offizielle SHA-256-Prüfsumme `497c8c2a7e5031f6aa847f88104aa80a93532ec32ee17bdb8d1d2f67a194a9c7` bestätigt |
| Workflow | YAML, Bash-Syntax, actionlint und zehn lokale synthetische Freigabefälle geprüft. Kein Release-Tag erstellt. |
| Archivprüfung | Synthetisches signiertes ZIP akzeptiert. Abweichender Schlüssel, geänderter Inhalt und zusätzliche Datei abgelehnt. |

### JVM-Tests aus den JUnit-XML-Dateien

| Testklasse | Tests | Fehler | Übersprungen |
|---|---:|---:|---:|
| GeographyTest | 12 | 0 | 0 |
| JournalTest | 10 | 0 | 0 |
| NoteTest | 2 | 0 | 0 |
| PortableBackupTest | 3 | 0 | 0 |
| ReminderRulesTest | 3 | 0 | 0 |
| ReportTest | 4 | 0 | 0 |
| TasksTest | 6 | 0 | 0 |
| UpdatePolicyTest | 7 | 0 | 0 |
| VacationRulesTest | 4 | 0 | 0 |
| WorkModelTest | 10 | 0 | 0 |
| **Gesamt** | 61 | 0 | 0 |

### Zusätzliche Integrationsprüfungen

In einer getrennten Arbeitskopie liefen Robolectric 4.18.1 und API 35 mit Legacy-Grafik und SQLite. Der Test für Schema 1 → 2 bewahrte die Zeile, belegte die Schreibsperren und prüfte eine weitere Buchung nach erneutem Öffnen. Die verschlüsselte Wiederherstellung in eine zweite Datenbank akzeptierte einen passenden Anfang und verweigerte einen abweichenden Stand. Im Compose-Test führte die Navigation von Heute über Kalender und Statistik zum Arbeitszeitmodell. Die Eingabe von 37,5 Stunden ergab 07:30 am Tag und 162:30 im Monatsmittel. Diese Prüfungen sind zusätzlich zu den JVM-Tests oben gezählt.

CSV, JSON und XLSX der Berichtsfunktionen wurden mit unabhängigen Lesern verglichen. Alle 41 Tageswerte stimmten überein, einschließlich 28.800 Nettosekunden und 1.800 Pausensekunden am Testtag. Die Rendererprüfung erfolgte mit denselben Zeichenbefehlen über eine separate Desktop-Skia-Testanbindung. Vier A4-Seiten mit einer langen Notiz wurden visuell geprüft. Diese Probe ersetzt keinen Test des Android-PDF-Dokuments.

### Zusätzlicher Test mit Hauptaktivität

In der isolierten Testkopie bestanden zwei weitere Robolectric-Tests. Der erste wiederholte die Eingabe von 37,5 Wochenstunden mit der Hauptaktivität. Der zweite buchte Arbeitsbeginn, Pause, Weiterarbeit und Feierabend, erstellte die Aktivität erneut und prüfte die vier Ereignisse sowie die Hash-Kette. Nach dem ersten Versuch wurde die Synchronisation des Tests verbessert, damit er den Abschluss der vorherigen Buchung abwartet. Der Testcode ist mit `31835a9` aktualisiert. Der erneute Gradle-Lauf für Android-Testpaket, Debug-APK, Unit-Tests und Debug-Lint war erfolgreich.

Das Robolectric-Testmanifest enthielt den Android-Startup-Eintrag für WorkManager nicht. Für die beiden zusätzlichen Tests wurde WorkManager nur in dieser Kopie über Configuration.Provider initialisiert. Die zusammengeführten Debug- und Release-Manifeste der tatsächlichen App enthalten den regulären WorkManagerInitializer. Die fünf Robolectric-Ergebnisse sind daher ergänzende JVM-Prüfungen.

### Android und Hardware

Der AVD WorkLog30 (Android 11, x86_64) lief ohne KVM im Softwaremodus. Der Android-Systemprozess startete mehrfach neu. ADB meldete beim Installationsversuch `Can't find service: package`, beim Instrumentierungsversuch `Can't connect to activity manager`. Die Android-Test-APK wurde gebaut, aber **keine instrumentierten Tests auf dem Emulator erfolgreich ausgeführt**. Es gab keinen Test auf einem physischen Xiaomi. Vor einem produktiven Release sind insbesondere Installation, Lebenszyklus, Widget, GPS und Energiesparen, System-Dateiauswahl, Android-PDF, Keystore, Wiederherstellung auf einem neuen Gerät und ein reguläres signiertes Update zu prüfen.
