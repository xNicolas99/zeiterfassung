# WorkLog · Private Zeiterfassung für Android

WorkLog führt ein persönliches Arbeitszeitkonto auf dem Gerät. Die Zeiterfassung braucht weder Anmeldung noch Netzwerk. Arbeitsbeginn, Pausen und Feierabend lassen sich direkt im Dashboard buchen. Projekte, Urlaub, Standorte, Berichte und verschlüsselte Sicherungen sind Teil derselben nativen Kotlin-App.

**WorkLog v1.0.0-rc.2** · Android 9 oder neuer · Versionscode 3 · Vorabversion

[**Test-APK herunterladen**](https://github.com/xNicolas99/zeiterfassung/releases/download/v1.0.0-rc.2/WorkLog-v1.0.0-rc.2.apk) · [Prüfsumme und Versionshinweise](https://github.com/xNicolas99/zeiterfassung/releases/tag/v1.0.0-rc.2)

Die Testfassung verwendet eine eigene Paket-ID und eine temporäre Testsignatur. Vor dem täglichen Einsatz insbesondere den [Prüfstand und die Grenzen](docs/STATUS.md) lesen. Bis zur Prüfung auf dem eigenen Gerät empfiehlt sich eine zusätzliche, unabhängige Aufzeichnung.

## Wechsel von RC1

RC1 und **WorkLog RC2** können parallel installiert bleiben. Beide verwalten getrennte Journale. In RC1 unter **Optionen → Sicherung & Wiederherstellung** ein eigenes Sicherungspasswort zweimal eingeben und **Sichern und Kopie speichern** wählen. Die Datei außerhalb der App ablegen. In der noch leeren RC2 zuerst dasselbe Passwort im ersten Feld eingeben, **Sicherungsdatei prüfen** und anschließend **Wiederherstellung bestätigen**. Auch eine offene Schicht wird mit ihrem Beginn übernommen. Vor der ersten neuen Buchung Zeiten und Saldo prüfen. Dann ausschließlich in RC2 weiterbuchen. Erinnerungen und Standorterkennung in RC1 bei Bedarf abschalten. Berechtigungen und Hintergrundzugriff in RC2 neu prüfen.

## Einrichtung

1. Die bereitgestellte **Test-APK** auf dem Telefon öffnen. Android benötigt gegebenenfalls die einmalige Freigabe zur Installation aus dieser Quelle. Installation bestätigen und diese Freigabe anschließend wieder entziehen. Alternativ per USB mit `adb install -r WorkLog-v1.0.0-rc.2.apk` installieren.
2. Unter **Heute → Einrichtung starten** die Arbeitswoche prüfen. Der Assistent bleibt unter **Optionen → Einrichtung & HyperOS** erreichbar. Bei einem Gerätewechsel zuerst die externe Sicherung in eine leere Installation einlesen.
3. **Optionen → Wochenstunden** öffnen. Beispielsweise `37,5` oder `37:30` eingeben, Montag bis Freitag aktivieren und das Gültigkeitsdatum wählen. Das ergibt je 7 Stunden und 30 Minuten. Für ungleich lange Tage die Einzelwerte einschalten. Das Wochensoll ist dann deren Summe. Die Voreinstellung beträgt 40 Stunden in Schleswig-Holstein.
4. Über **Optionen → Zeitkonto & Überträge** Kontobeginn und Anfangssaldo festlegen. Fehlt der Kontobeginn, gilt der erste Arbeitsbeginn, die erste manuelle Tagesart oder Kontobuchung, frühestens der jeweils älteste dieser Einträge. Bis dahin zeigt die App den heutigen Tag.
5. Die erste [verschlüsselte Sicherung](docs/DATEN.md) außerhalb des Telefons speichern, prüfen und das Passwort separat verwahren. Die aktuelle Test-App hat eine eigene ID mit `.preview`. Sie kann neben der späteren Produktiv-App installiert werden. Eine Aktualisierung über eine anders signierte Installation ist ausgeschlossen. Vor einem Wechsel eine externe Sicherung anlegen und die Übernahme prüfen.

### Arbeitsbeginn und Diagnose

**Heute → Arbeitsbeginn nachtragen** startet die Stempeluhr rückwirkend für Datum und Uhrzeit deiner Wahl. Mit **Arbeitsbeginn ändern** korrigierst du die laufende Schicht. Über **Optionen → Diagnoseprotokoll** kannst du freiwillig die Standortabfrage testen, technische Meldungen filtern und sie als Textdatei speichern. [Hinweise zur Fehlersuche](docs/STANDORTE.md).

### Soll, Ist und Haben

**Statistik → Woche** zeigt das Soll des gewählten Zeitraums. Ist umfasst ausschließlich die tatsächlich gebuchte Arbeitszeit abzüglich erfasster Pausen. Haben ist Ist plus anrechenbare Abwesenheiten und Feiertage. Die Differenz lautet Haben minus Soll. Auszahlungen und manuelle Überträge erscheinen getrennt im Konto.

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

Für eine lokale, nicht debuggierbare Test-APK mit der Endung `.preview` und dem lokalen Testschlüssel gelten diese zusätzlichen Schritte.

```bash
./gradlew :app:lintPreview :app:assemblePreview
bash scripts/check-preview.sh app/build/outputs/apk/preview/app-preview.apk v1.0.0-rc.2
```

Der [Workflow für Vorabversionen](.github/workflows/preview.yml) erstellt einen Entwurf mit dem Testschlüssel des GitHub-Runners. Vor einem Wechsel zwischen lokalen und veröffentlichten Testpaketen immer eine externe Datensicherung anlegen. Weitere Hinweise zu [Testsignatur und Umzug](docs/RELEASES.md).

Die Release-ID lautet `io.github.xnicolas99.zeiterfassung`. Der [produktive Workflow](.github/workflows/release.yml) bleibt bis zur Einrichtung und ausdrücklichen Freigabe gesperrt. Keine personenbezogenen Testdaten, APKs, Passwörter oder Signaturschlüssel in Git übernehmen.
