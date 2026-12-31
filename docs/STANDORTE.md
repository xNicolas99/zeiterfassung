# Arbeitsorte und Standortdaten

## Einrichtung auf dem Gerät

1. Unter **Optionen → Arbeitsorte & Import** einen Arbeitsort mit Bezeichnung und Radius anlegen. Vorgabe sind 125 Meter. Koordinaten lassen sich ohne Netz und ohne Standortrecht eintragen. Unternehmen und Art des Orts sind optional.
2. Für den aktuellen Standort den genauen Standort erlauben. Für die automatische Erkennung und für die optionale private Spur zusätzlich den Hintergrundzugriff erlauben. Ab Android 11 erfolgt dieser Schritt in den App-Berechtigungen über **Standort → Immer zulassen**. WorkLog fordert die Freigabe erst nach Betätigung der jeweiligen Schaltfläche an.
3. **Arbeitsorte automatisch erkennen** aktivieren. Benachrichtigungen erlauben und Hinweise für Ankunft und Verlassen einzeln einstellen. Unter HyperOS gegebenenfalls den automatischen Start und die Hintergrundausführung erlauben. Die Bezeichnungen hängen von der installierten Version ab.
4. Den Eintrag zur letzten Registrierung prüfen. Nach dem Einschalten des Gerätestandorts erneuert WorkLog die Registrierung selbst, meist innerhalb weniger Sekunden. Bleibt das Signal von Android aus, prüft WorkLog etwa alle 15 Minuten nach, solange der Standort ausgeschaltet war. Energiesparmodus und HyperOS können das verzögern. Nach einem Neustart von Google Play-Diensten oder verweigerter Freigabe die Ursache beheben und **Registrierung erneuern** wählen. WorkLog stößt die Registrierung auch beim Öffnen, nach dem Gerätestart und nach einer Aktualisierung an. Besuche während der Unterbrechung lassen sich nicht nachholen.

## Fehlersuche mit dem Diagnoseprotokoll

1. **Optionen → Diagnoseprotokoll** öffnen und das lokale Protokoll einschalten. **Standort einmal testen** fragt bei bereits erteilter Berechtigung einen aktuellen Messwert ab. Ein erfolgreicher Test im Vordergrund allein belegt keine funktionierende Hintergrundüberwachung.
2. Unter **Arbeitsorte & Import** mindestens einen aktiven Arbeitsort einrichten, die Erkennung einschalten und **Registrierung erneuern** wählen. Bei blockierten Benachrichtigungen auch den Android-Kanal „Ankunft und Abfahrt“ prüfen.
3. Das Gebiet betreten, mehrere Minuten bleiben und verlassen. Zurück im Protokoll **Standort** auswählen und **Aktualisieren** antippen. Die Meldungen unterscheiden fehlende Berechtigungen, Probleme mit Google Play-Diensten, ungenaue, doppelte oder verspätete Signale und den Versand eines Hinweises an Android. Ein an Android übergebener Hinweis ist keine Garantie für eine sichtbare Meldung. Signale, die das Gerät nie liefert, kann WorkLog nicht nachträglich protokollieren.
4. Bei Bedarf **Auswahl als TXT speichern**. Der Export enthält alle Meldungen des gewählten Bereichs, auch eingeklappte. Er ist unverschlüsselt. Zeitpunkte in der Datei sind in UTC angegeben, die Anzeige verwendet Ortszeit. Vor dem Teilen prüfen. Das Protokoll anschließend abschalten. Vorhandene Exportdateien bei Bedarf separat löschen.

## Was ein Ereignis aussagt

Die Google Play-Dienste unterstützen bis zu 100 aktive Geofences pro App und Gerätenutzer. Darüber hinaus lassen sich Orte mit inaktiver Erkennung speichern. Die Aktivierung ist freiwillig. Ohne Google Play-Dienste bleiben manuelle Zeiten, Arbeitsorte und der lokale Dateiimport nutzbar.

Die Erkennung nutzt den Geofencing-Dienst mit einer Verweildauer von zwei Minuten und einem Signal beim Verlassen. Das verringert Meldungen bei kurzem Vorbeifahren. Die erste Meldung kann deutlich nach dem Betreten eintreffen. WorkLog zieht die Verweildauer nicht pauschal ab. Es zeigt Messzeit und Empfang getrennt an. Fehlt die Messung, ist nur die Empfangszeit verfügbar. Alle Besuchszeiten sind Schätzungen.

Öffnest du WorkLog vor der ersten Ankunftsmeldung oder nach einer erkannten Abfahrt, fordert die App bei der Registrierung erneut eine Ankunft nach der Verweildauer an. Sie prüft jeden Ort einzeln. Nur bei einem bereits registrierten, unveränderten Ort mit einer offenen Ankunft aus den letzten 24 Stunden entfällt diese erste Meldung. Seit der Ankunft darf es weder einen Geräteneustart noch eine erkannte Unterbrechung gegeben haben. Spätere Ankünfte und Abfahrten bleiben aktiviert.

Für den Hinweis **Abweichende Ankunft** vergleicht WorkLog den ersten Arbeitsbeginn des Kalendertags mit der frühesten Ankunft oder dem frühesten importierten Besuch an diesem Tag zwischen dem vorherigen Feierabend und dem Ende des ersten Abschnitts. Eine erneute Ankunft um 09:55 Uhr verdeckt daher eine Ankunft um 08:00 Uhr vor Arbeitsbeginn um 10:00 Uhr nicht. Besuche während der vorherigen Nachtschicht bleiben außen vor.

Bei einem bestätigten Arbeitsbeginn am erkannten Ort übernimmt WorkLog die Arbeitsart aus dem Profil nur bei eindeutiger Übereinstimmung von Ort und Unternehmen. Andernfalls gilt „Arbeit“. Das verhindert beispielsweise, dass eine bestätigte Ankunft im Büro als Homeoffice gebucht wird.

Zeitnahe Duplikate werden ignoriert. Eine erneute Ankunft nach einer Lücke beginnt einen eigenen Besuch. Für eine Feierabendfrage müssen der Aufenthalt und die laufende Schicht zum selben Arbeitsort passen. Veraltete Signale können verworfen werden. Bei fehlender Messung, unzureichender Genauigkeit, kurzen Wechseln oder deutlicher Verzögerung kennzeichnet die Zeitachse die Unsicherheit. Unklare Signale lösen keine direkte Buchungsaufforderung aus. Ein fehlendes Gegenereignis liefert keine Aufenthaltsdauer. Energiesparmodus, ein erzwungener App-Stopp, Funklöcher, eine geänderte Uhr oder Standortdienste können Lücken verursachen. Die letzte erfolgreiche Registrierung belegt keine lückenlose Messung.

Die Benachrichtigung bietet bei freigeschalteter App die erkannte Zeit, die aktuelle Uhrzeit und weitere Optionen. Unter **Standorte** kann der letzte noch passende Hinweis bis zu zwölf Stunden lang auch mit einem anderen Datum oder einer anderen Uhrzeit bestätigt, verschoben oder ignoriert werden. Bei aktivem App-Schutz ist vorheriges Entsperren erforderlich. Die Zeitachse zeigt die Überlappung eines Besuchs mit gebuchter Nettoarbeit. Auch bestätigte Pausen können die Differenz erklären. Buchungen entstehen nur durch ausdrückliche Bestätigung.

## Import

Dateien lokal im Android-Dateidialog auswählen. Unterstützt sind unkomprimierte UTF-8-Dateien bis 8 MiB. Größere Archive vorher lokal entpacken und nach Zeiträumen aufteilen. Die App verarbeitet folgende Varianten.

| Quelle | Gelesene Angaben |
| --- | --- |
| Google Timeline | Android `semanticSegments` und Array-Exporte mit `visit.topCandidate.placeLocation`, `timelinePath`, Zeitstempeln oder Minutenabstand zum Start. Auch `rawSignals.position` mit Zeit und Koordinaten. |
| Google Takeout | `locations` mit E7-Koordinaten und `timestampMs` oder `timestamp`. Auch `timelineObjects.placeVisit` mit Ort und Dauer. |
| GPX | `trkpt`, `rtept` und `wpt` mit `lat`, `lon` und `time`. Dateien mit DTD oder externen Entitäten werden abgewiesen. |
| GeoJSON | `Point` mit `time`, `timestamp`, `timestampMs` oder `startTime` und optional `endTime`. `LineString` und `MultiPoint` mit `coordTimes` oder `times`. |

Zeitstempel erfordern eine ISO-Zeit mit UTC-Bezug bzw. Offset oder Unix-Millisekunden. Die App nutzt den nächstgelegenen passenden Arbeitsort. Messungen mit größerer Ungenauigkeit als dem Radius werden für die Zuordnung verworfen. Einzelpunkte müssen einen Aufenthalt von mindestens zwei Minuten abdecken. Eine Messlücke über 30 Minuten oder eine GPX-Segmentgrenze trennt Aufenthalte. WorkLog verlängert die Dauer nicht über den letzten passenden Punkt hinaus.

Die Vorschau zählt ungültige Datensätze, Einzelmessungen und neue Aufenthalte. Exakte Duplikate desselben Orts mit gleichem Beginn und Ende erscheinen nicht erneut zur Auswahl. Überlappende Besuche mit anderen Grenzen bitte prüfen. Nur die ausgewählten Aufenthalte gelangen ins Journal. Der zweite Schritt **Als mögliche Arbeitszeit prüfen** in der Zeitachse zeigt die Zeiten vor der Übernahme. Bei abweichenden Grenzen oder Pausen stattdessen die tatsächlichen Zeiten im Kalender eintragen.

Die App nutzt keine Google-Kontoanmeldung und liest keine internen Daten anderer Apps. Die Formate sind anhand synthetischer Beispiele getestet. Andere Varianten von Google-Exporten können ohne Treffer bleiben. Die freiwillige Originalablage übernimmt die unveränderten Dateibytes und einen SHA-256-Prüfwert. Der private Anhang bleibt im App-Speicher und in vollständigen verschlüsselten Sicherungen. Berichte und Exportarchive schließen ihn aus.

## Datenschutz und Karten

Beim Suchen einer Adresse erhält der Geocoding-Dienst des Geräts die eingegebene Adresse. Das Ergebnis vor dem Speichern kontrollieren. Für die Standortabfrage verwendet WorkLog den Fused Location Provider. Die automatische Erkennung übermittelt die gewählten Arbeitsbereiche an die örtlichen Google Play-Dienste. Deren Verfügbarkeit und Datenverarbeitung hängen von den Geräteeinstellungen und dem Anbieter ab.

Die interaktive Karte startet nur nach Auswahl der Onlineansicht. [MapLibre](https://maplibre.org/) lädt die Karte von [OpenFreeMap](https://openfreemap.org/). Der Anbieter erhält die IP-Adresse und Anfragen für den sichtbaren Kartenausschnitt. Kartendaten stammen von [OpenMapTiles](https://openmaptiles.org/) und [© OpenStreetMap-Mitwirkenden](https://www.openstreetmap.org/copyright). Karten können im SDK-Zwischenspeicher verbleiben. Der Dienst und das Netzwerk können zeitweise fehlen. Es findet kein vorsorglicher flächiger Kartendownload statt.

Die **private Spur** ist standardmäßig aus. Bei Aktivierung versucht WorkManager alle 15 bis 1440 Minuten eine einzelne, energiesparende Positionsabfrage. Das tatsächliche Intervall kann länger ausfallen. Das Gerät speichert die Messungen ausschließlich im lokalen App-Verzeichnis ohne Android-Sicherung. Die Zeitachse nennt Abstände von mehr als zwei Intervallen zwischen Messungen des Tages. Diese Punkte werden weder exportiert noch in WorkLog-Sicherungen übernommen. Beim nächsten Lesen oder Schreiben werden Messungen außerhalb der gewählten 1 bis 90 Tage verworfen. Ein gestoppter Prozess kann die Bereinigung verzögern. Ausschalten löscht die Spur. Bereits protokollierte arbeitsbezogene Standortereignisse und frühere Fassungen von Arbeitsorten bleiben wegen der Änderungshistorie erhalten.

## Prüfung auf einem echten Gerät

- Bei fehlender Berechtigung und deaktiviertem Standort die Diagnose prüfen. Danach den Standort gestatten und die Registrierung erneut kontrollieren.
- Einen Bereich betreten, mehrere Minuten bleiben und verlassen. Empfang, Messzeit und tatsächliche Abweichung vergleichen. Während der Prüfung keine Arbeitszeit bestätigen und das unveränderte Stundenkonto kontrollieren.
- Nach der erkannten Abfahrt denselben Ort erneut betreten. WorkLog innerhalb der ersten zwei Minuten öffnen, mehrere Minuten bleiben und im Diagnoseprotokoll nach der Ankunft sehen. WorkLog während des Aufenthalts erneut öffnen und auf doppelte Ankünfte prüfen. Beim Verlassen die Abfahrt prüfen. Bei einer laufenden, zum Ort passenden Schicht sollte auch die aktivierte Feierabendfrage erscheinen.
- Uhrzeit manuell ändern, Erinnerung verschieben und ignorieren. Eine Bestätigung auf ihre Herkunft im Journal prüfen.
- Nach Neustart, Entzug der Hintergrundberechtigung, im Energiesparmodus und nach Rückkehr aus dem Funkloch erneut prüfen.
- Die private Spur einschalten, Messlücken prüfen, einen Bericht ohne Standortfreigabe erstellen und die Spur wieder ausschalten. Diese Schritte benötigen reale Dienste und ersetzen keine Prüfung direkt unter HyperOS.
