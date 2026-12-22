# Datenschutz, Integrität und arbeitszeitbezogene Hinweise

## Welche Daten das Telefon verlassen

Arbeitszeiten, Arbeitsmodelle, Tätigkeiten, Urlaub, Notizen und Anhänge werden lokal geführt. Es gibt kein WorkLog-Konto, keine Werbe- oder Analyseintegration und keine automatische Erfassung von Arbeitgeberdaten. Standorterkennung und erweiterte Aufzeichnung sind anfangs aus. Die Android-Sicherung ist deaktiviert, zusätzliche Regeln schließen die privaten Verzeichnisse von Systemübertragungen aus.

| Funktion | Externe Verarbeitung |
|---|---|
| Update-Prüfung | Standardmäßig täglich über WorkManager sowie manuell. GitHub erhält die technische HTTPS-Anfrage, IP-Adresse und ggf. den zwischengespeicherten ETag. Abschaltbar unter Optionen → Updates. Kein Upload des Journals. |
| Karte | Erst beim Öffnen werden Kartenbereiche bei OpenFreeMap angefragt. Die Anfrage kann Rückschlüsse auf den betrachteten Bereich erlauben. |
| Adresse und Geofencing | Die Android-Adresssuche kann externe Anbieter aufrufen. Google Play-Dienste verarbeiten die aktiv registrierten Geofence-Koordinaten und Radien sowie Standortanfragen. Keine Abfrage der Google-Maps-Zeitachse. |
| Nextcloud/WebDAV | Nur nach eigener Konfiguration. Der Server erhält die verschlüsselte Sicherungsdatei, Dateinamen und Übertragungsmetadaten. |
| Dateiauswahl und Dokumentbetrachter | Ausgewählte Android-Dokumentanbieter können Cloudanbieter sein. Freigegebene externe Apps können die übergebenen Dokumente kopieren. |

Wer lokal bleiben möchte, deaktiviert die Update-Prüfung und verwendet weder Onlinekarte, Adresssuche, Standortdienste noch WebDAV. Die Zeiterfassung benötigt keine dieser Funktionen. Benachrichtigungen, Hintergrundstandort und die Installationsfreigabe sind getrennte Entscheidungen. WorkLog nutzt weder Root noch eine Bedienungshilfe zum Installieren.

## Technisches Diagnoseprotokoll

Das Protokoll ist standardmäßig ausgeschaltet. Es enthält ausschließlich Zeitstempel und fest vorgegebene Ereignistypen. Es speichert keine Koordinaten, Ortsnamen, Buchungsinhalte, Passwörter oder rohen Fehlermeldungen. Auch technische Zeitstempel können Rückschlüsse auf den Tagesablauf zulassen. Das Protokoll ist vom Arbeitsjournal, von der privaten Spur und von den Sicherungen getrennt. Es löscht Einträge ab sieben Tagen beim nächsten Start, Lesen oder Schreiben und behält höchstens 150 Meldungen. Beim Ausschalten werden alle lokalen Diagnoseeinträge gelöscht.

Der freiwillige Standorttest nutzt Google Play-Dienste und speichert nur den technischen Status. Die manuell exportierte unverschlüsselte Textdatei enthält zusätzlich App-Version und Android-API. Es gibt keinen automatischen Versand. Kopien der Datei bleiben auch nach dem Löschen des lokalen Protokolls erhalten.

## Schutz und Nachweis

Das Journal und die Anhänge liegen in der Android-App-Sandbox. Sie verwenden die Speicherabsicherung des Geräts, keine zusätzliche SQLCipher-Verschlüsselung. Der optionale App-Schutz erfordert die Systemauthentifizierung und sperrt Schnellbuchungen außerhalb der App. Biometrie und Geräte-PIN hängen von Android-Version und Einrichtung ab. Lokale Debug-Builds erlauben den Zugriff über autorisiertes USB-Debugging. Bei den veröffentlichten Vorabversionen ist das Debugging abgeschaltet. Private Produktivdaten gehören erst nach Abnahme in eine passend signierte, nicht debuggable Ausgabe.

Storno oder Änderung entfernt frühere Fassungen nicht. Das gilt auch für Standortereignisse, Anhänge und versehentlich eingegebene Freitexte. Nur eigene zulässige Daten eintragen. Private Standortspuren werden separat befristet gespeichert. Ein bewusst aufbewahrtes Original eines Imports kann auch private Bewegungen enthalten und ist Teil der vollständigen Sicherung. Berichte und signierte ZIP-Dateien sind unverschlüsselt. Empfänger und Auswahl vor der Weitergabe prüfen. Weitere Hinweise zu [Standortdaten](STANDORTE.md) und [Sicherungen](DATEN.md).

Die Hash-Kette kann geänderte Felder, fehlende mittlere Zeilen und eine geänderte Reihenfolge erkennen. Sie kann weder das Abschneiden am Ende noch das Ersetzen der gesamten Historie ohne externen Vergleich sicher feststellen. Die lokale Uhr ist keine unabhängige Zeitquelle. Ein externer, separat verwahrter Stand und ein zuvor geprüfter Schlüsselfingerabdruck verbessern die Nachvollziehbarkeit. Ein kompromittiertes Gerät oder eine geänderte App kann den Schutz unterlaufen. Das Journal ist weder absolut manipulationssicher noch automatisch ein rechtsverbindlicher Nachweis.

## Orientierung zum Arbeitszeitgesetz

Die App prüft konfigurierbare Auffälligkeiten, keine arbeitsrechtliche Zulässigkeit. Voreinstellungen sind mehr als zehn Stunden tatsächliche Arbeit, weniger als 30 Minuten Pause bei mehr als sechs Stunden, weniger als 45 Minuten bei mehr als neun Stunden und eine Ruhezeit unter elf Stunden. Die Hinweise ändern keine Zeitwerte. Die Zehnstundenschwelle ist keine allgemeine Erlaubnis für tägliche Zehnstundenschichten.

Maßgeblich sind insbesondere [§ 3 ArbZG](https://www.gesetze-im-internet.de/arbzg/__3.html), [§ 4 ArbZG](https://www.gesetze-im-internet.de/arbzg/__4.html) und [§ 5 ArbZG](https://www.gesetze-im-internet.de/arbzg/__5.html). **Die aktuelle amtliche Fassung konnte aus der eingeschränkten Cloud-Umgebung nicht abgerufen werden. Der Quellenabgleich ist offen.** Ausgleichszeiträume der regelmäßigen Achtstundengrenze, Mindestlänge und genaue Lage einzelner Pausen, geteilte Nachtarbeit, Tarif- und Branchenregeln, Sonderfälle und Ausnahmen werden nicht vollständig geprüft. Regionale Feiertage innerhalb eines Bundeslands und historische Sonderregelungen erfordern gegebenenfalls manuelle Ergänzungen.
