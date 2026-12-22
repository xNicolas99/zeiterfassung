# Architektur und Datenbank

## Vom Tippen zum Tageswert

WorkLog ist eine Android-Anwendung mit einem App-Modul. Compose und Material 3 stellen die fünf Hauptbereiche dar. Die Oberfläche verwendet Kotlin-Zustand, Lifecycle, Coroutines und Flow. Hilt erzeugt eine gemeinsame Room-Datenbank und ein Ledger pro Anwendungsprozess. Oberfläche, Widget, Benachrichtigungsaktionen und Hintergrunddienste nutzen denselben Schreibweg.

1. Beim Tippen hält die App den Ereigniszeitpunkt fest. Ein manueller Nachtrag hat einen eigenen, meist früheren Zeitpunkt.
2. `Journal.kt` liest in einer Room-Transaktion den aktuellen Stand. Es prüft die bestehende Hash-Kette, erwartete Versionsnummern und die vorgeschlagenen Änderungen. Zusammengehörige Buchungen wie Beginn und Ende eines nachgetragenen Abschnitts werden gemeinsam angefügt oder vollständig abgelehnt.
3. Das DAO hat ausschließlich Lese- und Einfügeoperationen. SQLite-Trigger verweigern Änderungen, Löschungen und das Ersetzen von Sequenznummern. Über den Flow erhält die Oberfläche alle Zeilen in Reihenfolge. Eine Projektion nimmt je logischer Kennung die jüngste Fassung und lässt stornierte Einträge aus. Die ursprünglichen Fassungen bleiben abrufbar.
4. `Accounting.kt` wertet Arbeitsereignisse zeitlich sortiert aus. Ausgeschaltet → Arbeitsbeginn → Arbeit → Pausenbeginn → Pause → Weiterarbeit. Ein Arbeitsende ist sowohl bei Arbeit als auch bei Pause möglich. Ein unzulässiger Übergang führt zu einer Ablehnung. Das Verlassen der App beendet keine Schicht. Nach einem Neustart genügt die gespeicherte Folge, um den Buchungszustand wiederherzustellen.
5. Die Dateien `Tasks.kt`, `VacationRules.kt`, `Geo*.kt` und `Report*.kt` trennen Tätigkeiten, Urlaub, Standortbeobachtungen und Exporte. WorkManager übernimmt zeitversetzte Aufträge wie Erinnerungen, Geofence-Registrierung, Updates und Sicherungen. Für die reine Uhr ist kein Dauerdienst erforderlich.

## Schema

Die private Datei `worklog.db` verwendet Schema 2. Die [Room-Schemadatei](../app/schemas/io.github.xnicolas99.zeiterfassung.JournalDb/2.json) ist eingecheckt. Die einzige fachliche Tabelle heißt `journal`.

| Feld | Inhalt |
|---|---|
| `seq` | Ganzzahliger Primärschlüssel, beginnt bei 1. Bestimmt die Reihenfolge der Speicherung. |
| `id`, `kind` | Logische Kennung mit nicht eindeutigem Index und unveränderliche Ereignisart. Korrekturen nutzen dieselbe Kennung. |
| `at`, `zone` | Wirksamer Zeitpunkt in Unix-Millisekunden und Gerätezeitzone bei der Erfassung. |
| `recorded`, `elapsed`, `boot` | Speicherzeit in Unix-Millisekunden, monotone Millisekunden seit Boot, Android-Bootzähler oder −1. |
| `source`, `reason`, `deleted` | Herkunft, Begründung und Stornokennzeichen. |
| `payload` | Unveränderter JSON-Text der Fassung. Kalendereinträge enthalten zusätzlich lokale ISO-Daten, z. B. Gültigkeitsbeginn und Urlaubsende. |
| `previous`, `hash` | Voriger SHA-256-Wert oder anfangs leer und eigener SHA-256-Wert als kleine Hex-Zeichen. |

Für den Hash beginnt die Eingabe mit dem Text `WorkLog/1`. Es folgen seq, previous, id, kind, at, zone, recorded, source, reason, deleted, payload, elapsed und boot. Texte sind UTF-8 mit vorangestellter 32-Bit-Bytelänge, Zahlen 64 Bit außer boot mit 32 Bit. Die Bytefolge entspricht DataOutputStream, einschließlich eines Bytes für den Wahrheitswert. Damit hängt das Prüfen des gespeicherten Textes nicht von einer erneuten JSON-Serialisierung ab.

Die Migration 1 → 2 ergänzt den Index auf id ohne Umschreiben der Zeilen. Version 1 ist eine synthetisch geprüfte Vorgängerstruktur, keine früher veröffentlichte App. Es gibt keinen destruktiven Fallback. Ein Update mit unbekanntem Schema braucht zuerst eine neue, getestete Migration. Die normale Wiederherstellung hängt ausschließlich passende fehlende Fassungen an. Eine beschädigte oder divergierende Historie lässt sich in einer separaten leeren Installation aus einer externen Sicherung wiederherstellen.

Dokumente liegen nach SHA-256 benannt im privaten Verzeichnis `files/attachments`. FILE-Ereignisse ordnen sie Tag oder Antrag zu. Sicherungsversionen und die optionale kurzlebige private Spur liegen getrennt im nicht automatisch gesicherten App-Speicher. Lokale Optionen, Worker-Zustände und vom Keystore geschützte Zugangsdaten sind getrennt von den fachlichen Zeitdaten.

## Zeit, Gutschriften und Grenzen

- Arbeitsabschnitte werden an echten lokalen Tagesgrenzen geteilt. Für die Dauer zählen die Differenzen der UTC-Zeitpunkte, auch an 23- oder 25-Stunden-Tagen. Die Berechnung verwendet Millisekunden und liefert ganze Sekunden je Tag. Stunden und Minuten in der Anzeige werden abgeschnitten, nie auf einen Zeittakt gerundet. Abgeschnittene Sekunden bleiben in den Buchungen erhalten.
- Während einer offenen Buchung verwendet die Anzeige die Differenz der monotonen Uhr zum letzten Ereignis im selben Boot. Nach dem Neustart ist nur die Gerätezeit verfügbar. Zeit- und Zonenmeldungen werden bei bestehendem Journal festgehalten. Bei auffälliger Uhrdifferenz gibt es Hinweise. Bestätigte Buchungen werden nicht eigenmächtig korrigiert.
- Zeitzone für die Tagesaufteilung, manuelle Eingaben und Standardberichte ist die aktuelle Gerätezone. Nach einer Reise kann sich die Tageszuordnung ändern. Die ursprünglichen Zeitstempel und Zonen bleiben erhalten. Nicht eindeutige oder fehlende Ortszeiten bei der Zeitumstellung werden für neue manuelle Eingaben abgelehnt. Eine nachträgliche Auswahl des ersten oder zweiten Vorkommens ist nicht vorhanden.
- Im Kalender gilt das jeweils letzte ab diesem Datum wirksame Modell. Beim Monatsmittel ist das Soll die Wochenzeit × 52 / 12. Beim Festmodell zählt die angegebene Monatszeit. Beide verteilen volle Sekunden proportional zu den Sollzeiten der vorkommenden Wochentage. Die Differenz kumulierter ganzzahliger Anteile verhindert Rundungsdrift. Bei einem Modellwechsel mitten im Monat gilt tageweise das jeweilige Modell.
- Feiertage werden mit dem regulären Soll gutgeschrieben. Eine manuelle Tagesart hat danach Vorrang vor Urlaub. Tatsächliche Arbeit wird zusätzlich ausgewiesen. Nur genehmigter und genommener Urlaub wird angerechnet. Unverbrauchte Vorjahresansprüche bleiben im alten Jahr sichtbar. Übertrag und Korrektur erfolgen ausdrücklich. Es gibt kein automatisches Verfallsdatum.
- Das Konto summiert seit Kontobeginn pro Tag Ist plus Anrechnung minus Soll plus vorzeichenbehaftete Kontobuchungen. Freizeitausgleich ohne Anrechnung reduziert das Konto über das Tagessoll. Die Zuordnung zu verschiedenen Unternehmen trennt die statistischen Summen. Arbeitszeitmodell und Konto gelten für alle eigenen Beschäftigungen zusammen. Getrennte Vertragskonten sind nicht implementiert.
- Tätigkeiten und Geodaten fließen niemals direkt in die Arbeitszeit ein. Bei überlappenden Tätigkeiten zählt für die Gesamtdauer der Tätigkeiten die Vereinigungsmenge. Einzelne Kategorien können denselben Zeitraum betreffen.
- Das Journal wird derzeit vollständig gelesen und vor einem Schreibvorgang geprüft. Das ist bei langjähriger, sehr großer Historie ein möglicher Engpass. Listen, Importe und Berichte mit großen Datenmengen vorab auf einem Testgerät prüfen.
