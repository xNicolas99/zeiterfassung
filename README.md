# WorkLog · Private Zeiterfassung für Android

WorkLog führt ein persönliches Arbeitszeitkonto auf dem Gerät. Die Zeiterfassung braucht weder Anmeldung noch Netzwerk. Arbeitsbeginn, Pausen und Feierabend lassen sich direkt im Dashboard buchen. Projekte, Urlaub, Standorte, Berichte und verschlüsselte Sicherungen sind Teil derselben nativen Kotlin-App.

**WorkLog v1.0.2** · Android 9 oder neuer · Versionscode 6

[**Stabile APK herunterladen**](https://github.com/xNicolas99/zeiterfassung/releases/download/v1.0.2/WorkLog.apk) · [SHA-256](https://github.com/xNicolas99/zeiterfassung/releases/download/v1.0.2/WorkLog.apk.sha256) · [Versionshinweise](https://github.com/xNicolas99/zeiterfassung/releases/tag/v1.0.2)

Unter **Optionen → Updates → Auf Updates prüfen** sucht die App nach einer neueren stabilen Version. Die tägliche Prüfung ist standardmäßig aktiv. Android fragt vor der Installation nach. Vor dem täglichen Einsatz bitte den [Prüfstand und die Grenzen](docs/STATUS.md) lesen.

## Update von 1.0.0 oder 1.0.1

Die stabile App installiert das Update über **Optionen → Updates → Auf Updates prüfen → Update herunterladen**. Vor dem Installieren unter **Optionen → Sicherung & Wiederherstellung** das Passwort zweimal eingeben und **Für automatische Sicherungen speichern** wählen. Eine getrennte externe Sicherung ist empfehlenswert. **Installation vorbereiten** antippen, gegebenenfalls WorkLog als Installationsquelle zulassen und die Android-Rückfrage bestätigen. Bestehende Daten bleiben auf dem Gerät.

[Änderungen in 1.0.2](docs/1.0.2.md) · [Änderungen in 1.0.1](docs/1.0.1.md) · [Ablauf bei laufender Arbeit](docs/RELEASES.md)

## Wechsel von RC1 oder RC2

Die Vorabversionen zeigen neue stabile Ausgaben an. Wegen der unterschiedlichen Paket-IDs erfolgt der erste Wechsel per Sicherung. Ein Zwischenschritt über RC2 entfällt.

1. In der bisher genutzten App unter **Optionen → Sicherung & Wiederherstellung** ein eigenes Sicherungspasswort zweimal eingeben. **Sichern und Kopie speichern** wählen und die Datei außerhalb der App ablegen.
2. **WorkLog.apk** neben der Vorabversion installieren. In der noch leeren stabilen App das Sicherungspasswort ins erste Feld eingeben. **Sicherungsdatei prüfen** wählen, die Datei öffnen und die Vorschau kontrollieren. Dann **Wiederherstellung bestätigen**.
3. Vor der ersten neuen Buchung Zeiten, Saldo und eine eventuell laufende Schicht prüfen. Erst danach die Vorabversion bei Bedarf entfernen. Ausschließlich in der stabilen App weiterbuchen und Berechtigungen, Erinnerungen sowie Hintergrundzugriff prüfen.

## Einrichtung

1. **WorkLog.apk** auf dem Telefon öffnen. Android benötigt gegebenenfalls die einmalige Freigabe zur Installation aus dieser Quelle. Installation bestätigen und diese Freigabe anschließend wieder entziehen. Alternativ per USB mit `adb install -r WorkLog.apk` installieren.
2. Unter **Heute → Einrichtung starten** die Arbeitswoche prüfen. Der Assistent bleibt unter **Optionen → Einrichtung & HyperOS** erreichbar. Bei einem Gerätewechsel zuerst die externe Sicherung in eine leere Installation einlesen.
3. **Optionen → Wochenstunden** öffnen. Beispielsweise `37,5` oder `37:30` eingeben, Montag bis Freitag aktivieren und das Gültigkeitsdatum wählen. Das ergibt je 7 Stunden und 30 Minuten. Für ungleich lange Tage die Einzelwerte einschalten. Das Wochensoll ist dann deren Summe. Die Voreinstellung beträgt 40 Stunden in Schleswig-Holstein.
4. Über **Optionen → Zeitkonto & Überträge** Kontobeginn und Anfangssaldo festlegen. Fehlt der Kontobeginn, gilt der erste Arbeitsbeginn, die erste manuelle Tagesart oder Kontobuchung, frühestens der jeweils älteste dieser Einträge. Bis dahin zeigt die App den heutigen Tag.
5. Die erste [verschlüsselte Sicherung](docs/DATEN.md) außerhalb des Telefons speichern, prüfen und das Passwort separat verwahren.

### Arbeitsbeginn und Diagnose

**Heute → Arbeitsbeginn nachtragen** startet die Stempeluhr rückwirkend für Datum und Uhrzeit deiner Wahl. Mit **Arbeitsbeginn ändern** korrigierst du die laufende Schicht. Über **Optionen → Diagnoseprotokoll** kannst du freiwillig die Standortabfrage testen, technische Meldungen filtern und sie als Textdatei speichern. [Hinweise zur Fehlersuche](docs/STANDORTE.md).

### Soll, Ist und Haben

Unter **Statistik → Gesamter Zeitraum** gelten Soll, Ist, Anrechnung und Differenz für den ganzen gewählten Tag, die Woche, den Monat oder das Jahr. Dazu zählen auch Tage vor dem Kontobeginn und zukünftige Tage. Ist umfasst die gebuchte Arbeitszeit abzüglich der Pausen. Haben ist Ist plus anrechenbare Abwesenheiten und Feiertage. Die Differenz lautet Haben minus Soll.

Das **Überstundenkonto** weist die tatsächlich berücksichtigten Tage separat aus. Die Kontobewegung im ausgewählten Zeitraum beginnt frühestens am Kontobeginn und endet spätestens heute. Dieselben Grenzen gelten für Auszahlungen, Überträge, Korrekturen und Freizeitausgleich. Der ausgewiesene Freizeitausgleich ist bereits in Haben minus Soll enthalten. Der Kontostand schließt auch die früheren Kontobewegungen seit dem Kontobeginn ein.

Bei 37,5 Wochenstunden an fünf gleich langen Tagen ergeben 30 Stunden Arbeit und ein voll angerechneter Urlaubstag 37:30 Stunden Haben. Damit ist das Soll erfüllt, während Ist bei 30 Stunden bleibt. Ein Feiertag während des Urlaubs wird nur einmal angerechnet. Beim laufenden Kontostand werden die vollständigen Sollzeiten bis einschließlich heute berücksichtigt.

## Handbuch

- [Buchungen, Widget, Erinnerungen und Urlaub](docs/ALLTAG.md)
- [HyperOS, Berechtigungen und Fehlersuche](docs/HYPEROS.md)
- [Geofencing, Karte und Importformate](docs/STANDORTE.md)
- [Sicherung, Wiederherstellung, Nextcloud, Anhänge und Berichte](docs/DATEN.md)
- [Datenschutz, Warnhinweise und Nachweisgrenzen](docs/DATENSCHUTZ.md)
- [Architektur, Datenbankschema und Zeitberechnung](docs/ARCHITEKTUR.md)
- [Anforderungen und Prüfstand](docs/STATUS.md)
- [Signierung, Updates und Release-Prozess](docs/RELEASES.md)

## Entwicklung

Benötigt werden JDK 17, Android SDK Platform 37.0, Build Tools 36.0.0 und Gradle 9.6.1. Siehe [Cloud-Einrichtung](docs/CLOUD-SETUP.md) und [Projektvorgaben](AGENTS.md). Auf einer neuen Linux-x86_64-Umgebung nach Zustimmung zu den SDK-Lizenzen einmalig `bash scripts/setup-android.sh --accept-licenses` aufrufen. In der vorbereiteten Cloud aus dem Repository-Verzeichnis die Aktivierungsdatei laden.

```bash
if test -f /workspace/.worklog-android/activate.sh; then
  source /workspace/.worklog-android/activate.sh
fi
source scripts/android-env.sh
bash scripts/check-env.sh
bash scripts/check-app.sh
./gradlew :app:assembleDebugAndroidTest
# Mit verbundenem, getrenntem Android-Testgerät
./gradlew :app:connectedDebugAndroidTest
```

Der lokale Check führt JVM-Tests, Android Lint und Debug-Build aus. Ausgabe unter `app/build/outputs/apk/debug/app-debug.apk`. Für den schreibenden UI-Test nur auf einem frischen, entbehrlichen Emulator `-Pandroid.testInstrumentationRunnerArguments.worklogUi=yes` ergänzen. Der Test lässt synthetische Buchungen im Testjournal stehen. Die übrigen Datenbanktests verwenden isolierte Testdatenbanken.

Für einen Oberflächentest ohne angeschlossenes Telefon im [manuellen Android-Check](https://github.com/xNicolas99/zeiterfassung/actions/workflows/android-check.yml) **Run workflow** öffnen, `main` wählen und **Test the Android UI** aktivieren. Das Artefakt **WorkLog-UI** enthält das Testprotokoll und Bildschirmfotos vom Android-15-Emulator. [Voraussetzungen und Ausweichbetrieb auf GitHub](docs/CLOUD-SETUP.md#android-oberflächentests).

Für eine lokale, nicht debuggierbare Test-APK mit der Endung `.preview` und dem lokalen Testschlüssel gelten diese zusätzlichen Schritte.

```bash
./gradlew :app:lintPreview :app:assemblePreview
bash scripts/check-preview.sh app/build/outputs/apk/preview/app-preview.apk v1.0.2-rc.2
```

Der [Workflow für Vorabversionen](.github/workflows/preview.yml) erstellt einen Entwurf mit dem Testschlüssel des GitHub-Runners. Vor einem Wechsel zwischen lokalen und veröffentlichten Testpaketen immer eine externe Datensicherung anlegen. Weitere Hinweise zu [Testsignatur und Umzug](docs/RELEASES.md).

Die Release-ID lautet `io.github.xnicolas99.zeiterfassung`. Die Versionen 1.0.0 bis 1.0.2 verwenden dasselbe dauerhafte Signaturzertifikat. Nach der [einmaligen Einrichtung durch den Eigentümer](docs/RELEASES.md#einmalige-freigabe-der-release-pipeline) signiert und veröffentlicht der [Release-Workflow](.github/workflows/release.yml) künftige freigegebene stabile Tags automatisch. Keine personenbezogenen Testdaten, APKs, Passwörter oder Signaturschlüssel in Git übernehmen.
