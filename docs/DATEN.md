# Persönliche Daten sichern und ausgeben

## Erste Sicherung und Gerätewechsel

1. Unter **Einstellungen → Sicherung** ein eigenes, langes Passwort zweimal eingeben. WorkLog verlangt mindestens zwölf Zeichen. Das Passwort unabhängig vom Telefon sicher aufbewahren. Es gibt keinen Rücksetzschlüssel.
2. **Sichern und Kopie speichern** legt zuerst eine geprüfte Version in der App an. Im Android-Dateidialog einen geschützten Speicherort außerhalb des App-Speichers auswählen. Der Dateiname enthält die Erstellungszeit und eine zufällige Kennung. Eine abgebrochene Auswahl lässt die lokale Version bestehen.
3. Die externe Datei mit der Endung `.wlb` und dem ersten Passwortfeld über **Sicherungsdatei prüfen** einlesen. Nur Datum und Anzahl in der Vorschau ansehen, wenn keine Übernahme gewünscht ist. WorkLog prüft die Sicherung einschließlich aller enthaltenen Anhänge.
4. Zum Umzug WorkLog auf dem Zielgerät starten und **vor dem ersten Eintrag** die externe Datei mit dem zugehörigen Passwort öffnen. Vorschau vergleichen und **Wiederherstellung bestätigen**. Anschließend Daten, Zeitzone, Berechtigungen und Hintergrundaufgaben prüfen. Gerätelokale Optionen einschließlich App-Schutz, Standortfreigaben, WebDAV und Sicherungsautomatik neu einrichten.

Die Wiederherstellung ist nur in eine leere Datenbank oder bei einem bytegetreu übereinstimmenden Anfang der Historie möglich. Bereits vorhandene abweichende oder jüngere Stände bleiben unverändert. Zwei unabhängig fortgeführte Geräte lassen sich so nicht zusammenführen. Angehängte Dateien werden vor dem Anhängen fehlender Journalzeilen privat zwischengespeichert und geprüft. Ein abgebrochener Vorgang kann unreferenzierte private Dateien hinterlassen. Die Datenbank übernimmt die Zeilen in einer Transaktion. Darstellung, ausgewählte Erinnerungsoptionen und Update-Präferenzen werden anschließend übernommen.

Nach der Bestätigung kannst du die Prüfung noch durch Verlassen des Bildschirms abbrechen. Sobald die Übernahme der Dateien beginnt, führt WorkLog die Übernahme von Journal und Einstellungen auch nach einer Bildschirmdrehung oder einem Seitenwechsel zu Ende. Unter **Sicherung** erscheint der Zeitpunkt der letzten Übernahme. Bei einem Prozessabbruch oder Speicherfehler können Teilschritte fehlen. In diesem Fall die Sicherung vor weiteren Buchungen erneut prüfen und bei kompatiblem Stand erneut übernehmen.

**Wichtig** Lokale Versionen liegen im privaten App-Verzeichnis. Beim Deinstallieren oder Löschen von App-Daten gehen sie verloren. Das gilt auch beim Wechsel von einer Test- zu einer Produktivinstallation. Externe Sicherung vorab prüfen und die alte Installation erst nach erfolgreicher Übernahme aufgeben.

## Tägliche Sicherung und WebDAV

**Für automatische Sicherungen speichern** schützt das Passwort mit einem Schlüssel aus dem Android Keystore. Die gespeicherte Passphrase dient der täglichen Automatik und der lokalen Sicherung unmittelbar vor einem Update. Eine Änderung gilt nur für neue automatische Versionen. Bei manuellen Sicherungen gilt die jeweils neu eingegebene Passphrase.

Nach Aktivierung plant WorkManager etwa alle 24 Stunden eine lokale Version. Android kann Ausführungen verschieben, besonders bei wenig Speicher oder Hintergrundbeschränkungen. Erst nach erfolgreicher lokaler Prüfung entfernt die App eigene ältere lokale Versionen außerhalb der Frist von 1 bis 3650 Tagen. Voreinstellung sind 30 Tage. Der Löschzeitpunkt beruht auf der Gerätezeit. Bei einer falschen Uhr die Frist vor der nächsten Sicherung prüfen.

Für Nextcloud den vollständigen HTTPS-WebDAV-Pfad eines **bestehenden** Zielordners, den Kontonamen und ein separates App-Passwort eingeben. Den WebDAV-Pfad in den Nextcloud-Dateieinstellungen nachsehen. Keine Zugangsdaten in der Adresse eintragen. Das Speichern der Konfiguration testet die Verbindung noch nicht. **Neueste lokale Version hochladen** erlaubt einen manuellen Test. Tägliche Sicherungen übertragen anschließend die verschlüsselte Datei nach erfolgreicher lokaler Prüfung. Ohne Netzverbindung wartet der Upload, bis Android wieder eine meldet. Bei Netzwerkfehlern oder einem vorübergehend nicht verfügbaren Server versucht WorkLog es mit wachsendem Abstand erneut, zuerst nach etwa 30 Minuten. Lehnt der Server Zugang oder Ziel ab, folgt kein weiterer Versuch mit dieser Version. Eine neuere tägliche Version ersetzt einen noch ausstehenden Upload. Der Server sieht Name, Zeitpunkt und Größe. Netzwerkfehler verändern weder lokale Versionen noch das Journal. Die nächste automatische Sicherung enthält wieder den vollständigen aktuellen Stand.

- HTTPS mit Systemvertrauensspeicher, Basic-Authentifizierung und WebDAV PUT. Keine Weiterleitungen. Die Bedingung `If-None-Match: *` soll vorhandene Dateien vor Überschreiben schützen.
- Der Upload wertet den HTTP-Status aus. Für eine unabhängige Prüfung die Datei vom Server herunterladen und in WorkLog öffnen.
- Für die Wiederherstellung vom Server die Sicherungsdatei über Nextcloud herunterladen und im Android-Dateidialog auswählen. Es gibt keinen bidirektionalen Datenabgleich und keine automatische Löschung auf dem Server. Die dortige Aufbewahrung separat einrichten.
- Den Zugriff bei Verlust zusätzlich im Nextcloud-Konto widerrufen. Auf einem entsperrten kompromittierten Gerät kann auch der lokale Schutz versagen.

## Umfang und Format der Sicherung

Enthalten sind **sämtliche Journalfassungen**, die dazugehörigen Dateien einschließlich freiwillig aufbewahrter Standortimporte, Abschluss-PDFs und die genannten portablen Einstellungen. Temporäre erweiterte Standortspuren, Geräteschlüssel, Zugangsdaten, Berechtigungen, Gerätealarme und heruntergeladene App-Updates sind ausgeschlossen.

`WLOGBAK1` kennzeichnet Format 1. Es verwendet PBKDF2-HMAC-SHA256 mit 600 000 Iterationen und 16 zufälligen Salt-Bytes für einen eigenen AES-256-Schlüssel pro Datei. AES-GCM authentifiziert jeden Datenblock bis 64 KiB mit 128-Bit-Tag, dem gesamten Header als Zusatzdaten und einer Nonce aus acht zufälligen Bytes und einem aufsteigenden 32-Bit-Zähler. Ein eigener authentifizierter leerer Schlussblock und die Prüfung auf Dateiende erkennen Abbrüche sowie unerwartete Zusätze. Die Portabilität hängt ausschließlich von Datei und Passwort ab.

Die aktuelle Implementierung begrenzt das Format auf 500 000 Fassungen, 4 MiB JSON je Eintrag, insgesamt 64 MiB JSON und 8 GiB binäre Anhänge. Praktisch begrenzen auch Arbeitsspeicher, freier Speicherplatz sowie Androids Laufzeitbudget die Größe. Große Datenbestände auf dem Zielgerät testen. Beim Erstellen wird die temporäre Datei neu eingelesen und mit dem Journal verglichen. Passwort, Verschlüsselung, Hash-Kette und Inhaltsprüfsummen schützen vor verschiedenen Fehlern. Personen mit Passwort und vollständiger Kontrolle über die Quelldaten können neue, in sich stimmige Sicherungen erzeugen.

## Notizen, Anhänge und Ausgaben

- **Notizen** verknüpft Freitext mit einem Tag oder Arbeitsabschnitt. Änderungen und Stornos bleiben in der Historie. Anhänge können einem Arbeitstag oder unter **Urlaub** einem Antrag zugeordnet werden. Pro Import sind bis 64 MiB für gängige Bildformate, PDF, Text und ausgewählte Office-Formate vorgesehen. Nur zulässige eigene Dateien wählen. Ein falsch zugeordneter Anhang lässt sich **stornieren** und am richtigen Tag erneut hinzufügen. Er verschwindet aus Listen und neuen Berichten. Die Datei bleibt im App-Speicher, im Journal und in Sicherungen erhalten.
- Vor dem Öffnen und Kopieren eines Anhangs prüft WorkLog seinen SHA-256-Wert. Beim Öffnen erhält die ausgewählte App eine Lesefreigabe und kann Daten behalten. Prüfsummen sagen nichts über die Sicherheit eines fremden Dokuments aus.
- **Export** bietet einen Tag, eine Woche ab Montag, Monat, Jahr, freien Bereich und alle Daten. PDF und JSON verwenden die gewählte Kalenderansicht in der aktuellen Gerätezeitzone. Tagessummen basieren auf den unveränderten Zeitbuchungen. Die Urlaubsausgabe zeigt auch bei kürzerer Auswahl die jeweiligen Jahreskontingente. Eine optionale Arbeitgeberangabe beschriftet das Dokument und hat keine Filterwirkung.
- **Monatsabschluss** und **Jahresabschluss** legen vor der Ausgabe jeweils eine unveränderliche private PDF-Kopie mit eigenem SHA-256-Wert und Journalbezug an. Unter **Abschlussstände** kann jede Version wieder ausgegeben werden. Ein Fehler beim externen Schreiben kann den bereits gespeicherten internen Stand bestehen lassen. Der Zeitkontostand berücksichtigt den eingerichteten Kontobeginn und nur Tage bis heute. Die Tagestabelle umfasst den gewählten Zeitraum einschließlich geplanter Tage.
- CSV mit Semikolon und Excel im XLSX-Format enthalten Tageswerte mit Dauern in Sekunden. Dahinter stehen dieselben Dauern als Dezimalstunden, zum Beispiel 1,5 für 1:30. Im CSV sind sie auf zwei Stellen gerundet, in Excel steht der ungerundete Wert. Für genaue Summen im CSV die Sekunden verwenden. Das JSON dokumentiert UTC-Zeitpunkte in Millisekunden. Die detaillierte Ausgabe enthält auch Notizen und frühere Fassungen betroffener Einträge. Deren Zeitstempel können außerhalb des gewählten Zeitraums liegen.
- Arbeitsbezogene Standortmessungen und eine Koordinatenskizze im PDF sind optional. Ortsnamen in manuellen Buchungen oder Freitext bleiben sichtbar. Die Skizze enthält keine Hintergrundkarte. Private Standortimporte und erweiterte Standortspuren werden von Ausgaben ausgeschlossen. Im signierten ZIP sind nur ausgewählte Anhänge als separate Originaldateien enthalten. Das PDF führt sie mit Prüfsummen auf.
- Alle Exporte sind **unverschlüsselt**. Für eine Geräteübernahme eine vollständige verschlüsselte Sicherungsdatei verwenden.

## Signiertes ZIP unabhängig prüfen

Das ZIP enthält PDF, JSON, CSV, ggf. gewählte Anhänge sowie `manifest.json`, `manifest.sig` und `public.der`. Die App signiert die unveränderten Manifestbytes mit SHA-256 und ECDSA über P-256 im Android Keystore. Der dazugehörige öffentliche Schlüssel liegt als DER-kodierter SubjectPublicKeyInfo vor. Ein Gerätewechsel oder eine Neuinstallation kann einen neuen Schlüssel erzeugen.

Unter **Export → Signiertes Archiv** den angezeigten SHA-256-Fingerabdruck unabhängig vom Archiv bewahren. Mit Python ab 3.8 und OpenSSL im Repository ausführen.

```bash
python3 scripts/verify-export.py /pfad/zur/ausgabe.zip --key "$VERTRAUENSWUERDIGER_FINGERABDRUCK"
```

Der Prüfer kontrolliert Signatur, exakte Dateiliste und die SHA-256-Werte der unkomprimierten Dateien ohne die Anhänge zu extrahieren. Ohne `--key` wird nur die innere Konsistenz bestätigt. Das Archiv enthält wegen Datensparsamkeit keine vollständige Journalreplik. Der im Bericht enthaltene Kettenkopf lässt sich mit dem passenden vollständigen Stand vergleichen. Eine Signatur bestätigt für sich weder Identität noch Ereigniszeit, Vollständigkeit oder die rechtliche Beweiskraft der erfassten Angaben.
