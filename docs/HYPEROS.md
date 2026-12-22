# Einrichtung auf Xiaomi und HyperOS

Die Menünamen hängen von ROM, Android-Version, Region und Sprache ab. Die App prüft Android-Berechtigungen, Standortdienst, Benachrichtigungen und die Ausnahme von der Akkuoptimierung. Sie kann Herstelleroptionen wie den Autostart nicht zuverlässig auslesen. Ein echter Test am Zielgerät steht aus.

## Schrittweise prüfen

1. **Manuelle Zeiterfassung** ohne zusätzliche Rechte ausprobieren. Beginn, Pause, Weiterarbeit und Ende buchen. Unter Zeitachse die Zeiten prüfen. Nach einem Neustart kontrollieren, ob eine vorher offene Schicht noch korrekt angezeigt wird.
2. **Optionen → Einrichtung & HyperOS** öffnen und bei Bedarf Benachrichtigungen erlauben. In der App-Info auch die einzelnen Benachrichtigungskanäle prüfen. Unter **Optionen → Erinnerungen** nur gewünschte Hinweise aktivieren. Bei aktiver App-Sperre öffnen Schnellaktionen die App oder sind ausgeblendet.
3. Für **Standorte** präzisen Standort bei Nutzung erlauben und den Systemstandort aktivieren. Nur wenn Hintergrundfunktionen erwünscht sind, in der Android-App-Info zusätzlich **Immer zulassen** wählen. Android kann hierfür einen getrennten Schritt verlangen. Ohne passende Google Play-Dienste sind Geofences und Fused Location möglicherweise nicht verfügbar.
4. In den Systemeinstellungen unter **Apps → Berechtigungen → Hintergrund-Autostart** WorkLog bei Bedarf zulassen. Je nach Version liegt die Einstellung in der Sicherheits-App. Unter **App-Info → Akku** bei Bedarf **Keine Beschränkungen** wählen. Das kann den Energieverbrauch erhöhen. Auch bei dieser Einstellung kann das System Hintergrundaufträge verschieben.
5. Einen realen Arbeitsort mit geeignetem Radius einrichten, die Erkennung einschalten und den Registrierungsstatus in der App prüfen. Bei Ankunft mindestens einige Minuten im Bereich bleiben. Meldung und Zeitpunkt mit der tatsächlichen Ankunft vergleichen. GPS-Abweichungen in Gebäuden oder bei schlechtem Empfang berücksichtigen. Keine unpassenden Meldungen bestätigen.
6. Nach einem Neustart das Gerät entsperren. Bei ausbleibenden Meldungen die App erneut öffnen, Standortfreigaben, Systemzeit, Zeitzone, Energiesparmodus, Hintergrunddaten und den letzten Registrierungsstatus prüfen. Ein erzwungener App-Stopp kann Systemzustellungen bis zum nächsten Öffnen unterbinden.
7. Tägliche Sicherungen über mehrere Tage anhand der vorhandenen Versionen prüfen. Für WebDAV zusätzlich die Dateien auf dem Server kontrollieren. Für die spätere Produktivversion muss die Installation aus dieser Quelle bei Bedarf separat freigegeben werden. Ein Update erfordert immer eine Android-Bestätigung.

## Wenn etwas fehlt

Standortdaten können fehlen, verspätet sein oder eine falsche Genauigkeit haben. Wenn eine Meldung nicht eingetroffen ist, lässt sich daraus weder Abwesenheit noch Anwesenheit ableiten. Die private Spur erkennt Lücken zwischen bekannten Messungen. Für Zeiträume vor der ersten oder nach der letzten Messung gibt es keine garantierte Vollständigkeitsprüfung. Bei einem vergessenen Eintrag unter **Kalender → Zeit nachtragen** die tatsächlich bekannte Zeit eintragen. Im Zweifel die Unsicherheit als Notiz dokumentieren.
