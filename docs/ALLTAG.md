# WorkLog im Alltag

## Arbeit und Pausen buchen

Lege unter **Optionen → Wochenstunden** zuerst Arbeitswoche, Feiertagsregion und Gültigkeitsbeginn fest. Unter **Unternehmen & Arbeitsart** wählst du die Vorgabe für den nächsten Abschnitt. Für einen Wechsel während des Tages beendest du den bisherigen Abschnitt, passt die Vorgabe an und beginnst erneut.

1. Tippe auf **Heute → Arbeit beginnen**. Die Anzeige zeigt die Nettozeit des aktuellen Kalendertags.
2. Tippe für jede tatsächliche Unterbrechung auf **Pause beginnen** und bei Rückkehr auf **Pause beenden**. Es gibt keinen pauschalen Pausenabzug.
3. **Feierabend** schließt den Abschnitt auch bei laufender Pause. Bei einer geteilten Schicht kannst du danach am selben Tag wieder anfangen. Für eine Nachtschicht brauchst du um Mitternacht keine zusätzliche Buchung. Die Tagesstatistik teilt Stunden und Pausen an der Tagesgrenze auf.
4. Über **Kalender → Zeitachse & Korrekturen** kannst du den ausgewählten Tag prüfen. Falsch erfasste Buchungen lassen sich berichtigen. Die früheren Fassungen bleiben im Journal.

### Hinweise bei mehreren Abschnitten

Für die Hinweise zu langen Tagen und fehlenden Pausen zählt WorkLog mehrere Abschnitte zusammen, wenn zwischen Feierabend und dem nächsten Beginn weniger als die eingestellte Ruhezeit liegt. Das gilt auch bei einem Unternehmenswechsel und über Mitternacht. Unter **Optionen → Arbeitszeithinweise → Ruhe in Stunden** sind elf Stunden voreingestellt. Ab genau dieser Grenze beginnt für die Hinweise ein neuer Arbeitstag.

Die Lücke zählt für die Pausenprüfung mit. Im Journal, in der Tagesstatistik und im Zeitkonto bleiben die tatsächlichen Buchungen unverändert. Die Ruhezeit prüft WorkLog beim ersten Arbeitsbeginn des Kalendertags.

| Gebuchte Abschnitte | Hinweise mit den voreingestellten Grenzen |
|---|---|
| 08–14 Uhr und 14–20 Uhr | Langer Arbeitstag und fehlende Pause |
| 07–12 Uhr und 12:10–18 Uhr | Langer Arbeitstag und zu kurze Pause |
| 08–12 Uhr und 13–17 Uhr | Die Stunde dazwischen reicht als Pause aus. |

### Arbeitsbeginn vergessen oder falsch erfasst

- **Noch nicht eingestempelt** – Unter **Heute → Arbeitsbeginn nachtragen** das Datum und die tatsächliche Uhrzeit wählen und **Beginn speichern** antippen. Die Uhr läuft ab diesem Zeitpunkt. Für Nachtschichten lässt sich der Vortag wählen.
- **Schon eingestempelt** – Unter **Heute → Arbeitsbeginn ändern** den Beginn des laufenden Abschnitts korrigieren. Ein Änderungsgrund ist optional. Frühere Abschnitte und erfasste Pausen bleiben erhalten. Die neue Zeit darf weder in der Zukunft noch vor dem letzten Feierabend oder ab der ersten Pause liegen.
- **Schon ausgestempelt** – In der **Zeitachse** den passenden Tag und beim Arbeitsbeginn **Korrigieren** wählen. Einen ganz fehlenden abgeschlossenen Abschnitt über **Zeit nachtragen → Arbeitsabschnitt** mit Beginn und Ende erfassen.

Für den angezeigten Kontostand zählt schon das ganze Tagessoll. Daher kann die Anzeige morgens negativ sein. Den Stand ohne den heutigen Tag zeigen **Zeitkonto bis gestern** unter **Heute** und **Stand bis gestern** in der **Statistik**, sobald das Konto vor heute beginnt. Ein voller angerechneter Feiertag erfüllt das Soll, ohne die geleistete Arbeit zu erhöhen. Der Wochen- und Monatsfortschritt berücksichtigt auch Gutschriften. Ein historischer Anfangssaldo gehört unter **Optionen → Zeitkonto & Überträge** als Übertrag zum Kontobeginn. Freizeitausgleich ohne Zeitgutschrift im Kalender verringert den Saldo um das nach geleisteter Arbeit noch offene Soll. Dasselbe gilt für jede andere Tagesart ohne **Tagessoll anrechnen**. Bei Krankheit, Feiertag, Berufsschule und Arbeitsfrei ist die Anrechnung vorausgewählt. Bereits gespeicherte Tage behalten ihre bisherige Einstellung.

## Vom Startbildschirm aus buchen

Halte eine freie Stelle auf dem Android-Startbildschirm gedrückt. Wähle **Widgets → WorkLog** und ziehe das Widget auf eine freie Fläche. Die Namen der Menüs können je nach Launcher abweichen. Bei großen Systemschriften hilft ein breiteres Widget.

- Die obere Zeile öffnet die App. Darunter kannst du Arbeit beginnen, pausieren, mit **Weiter** fortsetzen oder Feierabend buchen.
- Bei laufender Arbeit bietet auch die Benachrichtigung **Pause**, **Weiter** bzw. **Feierabend** an. Android muss Benachrichtigungen zulassen.
- Bei aktivem App-Schutz entfallen direkte Buchungen über Widget und Schnellaktionen. Öffne und entsperre zuerst WorkLog.
- Der aktuelle Zustand stammt aus dem lokalen Journal. Er braucht weder eine laufende Internetverbindung noch einen dauerhaft aktiven Bildschirm. Bei einem widersprüchlichen oder abgelehnten Vorgang kontrolliere die Zeitachse, bevor du erneut buchst.

## Erinnerungen einrichten

Öffne **Optionen → Einrichtung & HyperOS**, prüfe die Berechtigungen und wähle anschließend **Erinnerungen**. Die Schnellaktionen bei laufender Arbeit und der Hinweis auf neue Versionen sind anfangs eingeschaltet. Weitere Hinweise kannst du einzeln aktivieren.

| Erinnerung | Auslöser |
|---|---|
| Beginn vergessen | Zwischen eingestelltem Beginn und Ende, wenn Soll offen ist und noch kein Abschnitt begonnen hat. Ausgenommen sind ausdrücklich arbeitsfreie Tage und Freizeitausgleich |
| Feierabend vergessen | Ab der eingestellten Endstunde bei offenem Abschnitt |
| Lange Pause | Ab einer Stunde Pause, einmal pro Pause |
| Tätigkeitsdokumentation | Pro neu erreichter voller Nettoarbeitsstunde des Tages, solange gearbeitet wird |
| Vortag unvollständig | Ab der gewählten Startstunde, wenn der Vortag noch offen ist |
| Tagessoll | Wenn Arbeit und Anrechnung das Soll bei laufendem Abschnitt erreichen |
| Auffällige Zeiten | Bei einem aktiven Hinweis aus **Arbeitszeithinweise** |
| Sicherung ausstehend | Im eingestellten Zeitfenster ab 24 Stunden seit der letzten Sicherung bzw. dem ersten Eintrag |
| Neue Version | Einmal je neuer Versionsnummer bei erfolgreicher [Update-Prüfung](RELEASES.md) |

Die Start- und Endstunden sind für Tagschichten gedacht. Bei Nachtschichten lassen sich diese beiden Erinnerungen abschalten. Die Standortmeldungen für Ankunft und Verlassen stehen separat unter **Arbeitsorte & Import**. Ein [Standortereignis](STANDORTE.md) erzeugt allein keine Arbeitsbuchung.

WorkManager prüft die zeitabhängigen Erinnerungen ungefähr alle 15 Minuten, sofern mindestens eine davon aktiv ist. Android kann Prüfungen verzögern. Nach einer längeren Unterbrechung erscheint für die Tätigkeiten nur der aktuelle Hinweis. Du kannst mehrere Stunden zusammen dokumentieren. Eine Tätigkeitszuordnung verändert die gebuchte Nettozeit nicht. Hinweise zu Ruhezeiten und Pausen dienen der Orientierung.

## Urlaub vom Antrag bis zum Nachweis

1. Wähle im Kalender den ersten Tag und **Urlaub planen**. Öffne auf der Urlaubsseite das gleichnamige Formular. Gleiche Anfangs- und Enddaten ergeben einen Tag. Das Enddatum zählt mit.
2. Prüfe den Bedarf pro Kalenderjahr. WorkLog nutzt das am jeweiligen Tag gültige Arbeitszeitmodell und lässt freie Wochentage sowie hinterlegte gesetzliche Feiertage aus. **Pro Arbeitstag einen halben Tag** gilt für den gesamten gewählten Zeitraum. Für unterschiedliche Anteile lege getrennte Zeiträume an.
3. Öffne nach dem Speichern den Zeitraum unter **Urlaubszeiträume**. Dort kannst du Anträge und Genehmigungen als eigene zulässige Dokumente zuordnen und den Status ändern. Der Verlauf zeigt frühere Fassungen und Änderungsgründe.
4. **Geplant** und **Beantragt** stehen in der Vorschau. **Genehmigt** und **Genommen** mindern den verfügbaren Anspruch und schreiben die entsprechende Sollzeit gut. Setze den Status nach dem Urlaub selbst auf **Genommen**. **Abgelehnt** und **Storniert** bleiben dokumentiert, verbrauchen aber keine Tage. Die App verschickt keine Anträge.
5. Bei einer Erkrankung im Urlaub korrigiere oder storniere zuerst den betroffenen Zeitraum. Erfasse gegebenenfalls getrennte Urlaubsabschnitte vor und nach der Erkrankung und trage die Krankheit im Kalender ein. WorkLog verhindert überlappende aktive Urlaube und weitere Tagesarten im selben Zeitraum.
6. Stelle über die Jahrespfeile und **Anspruch und Übertrag ändern** den vertraglichen Anspruch, zusätzliche Tage und den ausdrücklich vereinbarten Übertrag ein. Voreingestellt sind 24 Tage je Kalenderjahr. Das Vorjahr bleibt erhalten. Der Übertrag wird im Folgejahr manuell mit Begründung gebucht. Addiere beim Vergleich mehrerer Jahre einen übertragenen Rest nicht zweimal.
7. Wähle **Zum PDF-Export → Urlaubsnachweis**. Für ein Kalenderjahr wähle **Jahr**, für mehrere Jahre **Von – bis**. Kontrolliere den ausgewählten Zeitraum und den Speicherort. Hinweise zum Umgang mit Kopien und Sicherungen stehen in der [Datendokumentation](DATEN.md).
