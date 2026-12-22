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

[WorkLog v1.0.0](https://github.com/xNicolas99/zeiterfassung/releases/tag/v1.0.0) verwendet den dauerhaften Signaturschlüssel. Der SHA-256-Fingerabdruck des **Zertifikats** lautet `10b3573fc8693d447990ad21c5febf3d5ae41128f50b822c1b22f63bc60e6c58`. Für alle Folgeversionen diesen Schlüssel beibehalten. Die Versionsnummer muss über 1.0.0 liegen und der Versionscode größer als 4 sein.

Die erste stabile APK wurde außerhalb von GitHub signiert. Der [temporäre Veröffentlichungsjob](https://github.com/xNicolas99/zeiterfassung/actions/runs/51037301502) erhielt nur die öffentlichen Dateiunterschiede zum bytegleichen unsignierten Build. Vor der Freigabe wurden die rekonstruierten Dateien aus dem Entwurf gegen die lokalen Originale geprüft. Der private Schlüssel blieb außerhalb von GitHub.

**Noch einzurichten** ist die geschützte Signierumgebung für kommende Veröffentlichungen. Die [Release-Pipeline](../.github/workflows/release.yml) bleibt ohne die Repository-Variable `WORKLOG_RELEASE_ENABLED=true` inaktiv. Eine Release-Freigabe erfolgt gesondert durch den Eigentümer.

1. Für WorkLog den bestehenden Keystore prüfen. Nur bei einem eigenständigen neuen Produkt auf einem vertrauenswürdigen Offline-Rechner außerhalb des Repositorys einen privaten Keystore erzeugen. Das folgende Beispiel lässt Passwörter interaktiv abfragen.
   ```bash
   umask 077
   keytool -genkeypair -storetype PKCS12 -keystore WorkLog.p12 \
     -alias worklog -keyalg RSA -keysize 4096 -validity 15000
   keytool -list -v -keystore WorkLog.p12 -alias worklog
   ```
   Bei PKCS12 wird üblicherweise dasselbe Passwort für Schlüssel und Speicher genutzt. Der Zertifikatsinhalt ist öffentlich, daher keine privaten Namen oder Adressen eintragen. Das Zertifikat und seinen öffentlichen SHA-256-Fingerabdruck getrennt prüfen. Verschlüsselte Sicherungskopien des Keystores offline auf getrennten Medien aufbewahren, Zugangsdaten gesondert sichern und eine Wiederherstellung testen. Bei Schlüsselverlust sind reguläre Updates gefährdet.
2. In GitHub `main`, Tags `v*` sowie Änderungen an Workflows und Buildskripten schützen. Für die Umgebung `release` vertrauenswürdige Prüfer und eine Beschränkung auf geschützte Versionstags einrichten. Keine Signatur-Secrets an PRs, ungeprüfte Branches oder Forks geben.
3. Die vier **Environment Secrets** aus einem vertrauenswürdigen Terminal setzen. Der folgende Aufruf liest den Keystore direkt in die Eingabe der GitHub CLI. Die übrigen Werte werden interaktiv eingegeben. Base64 ist keine Verschlüsselung.
   ```bash
   export GH_REPO=xNicolas99/zeiterfassung
   base64 < WorkLog.p12 | tr -d '\n' | gh secret set ANDROID_KEYSTORE_B64 --env release
   gh secret set ANDROID_KEYSTORE_PASSWORD --env release
   gh secret set ANDROID_KEY_ALIAS --env release
   gh secret set ANDROID_KEY_PASSWORD --env release
   ```
   Zusätzlich den unabhängig verifizierten öffentlichen SHA-256-Zertifikatfingerabdruck als Umgebungsvariable `ANDROID_SIGNING_CERT_SHA256` eintragen. Erst nach fachlicher Freigabe die Repository-Variable `WORKLOG_RELEASE_ENABLED` aktivieren.
4. Vor jeder Veröffentlichung in `app/build.gradle.kts` eine neue semantische Versionsnummer und einen strikt höheren `versionCode` eintragen. Geprüfte Änderungen in `main` übernehmen. Tests, Lint, Migration, Backup und Wiederherstellung sowie Installation auf einem geeigneten Testgerät einschließlich HyperOS überprüfen.
5. Nur nach ausdrücklicher Freigabe einen passenden, geschützten Tag am geprüften Commit anlegen. Der Workflow läuft beim Push eines solchen Tags oder manuell über `workflow_dispatch` **mit dem bestehenden Tag als Ref**. Der Build prüft Tag und Abstammung aus `main`, validiert den Gradle-Wrapper und führt die Projektprüfungen und den unsignierten Release-Build aus.
6. Erst nach der Genehmigung in der Umgebung `release` signiert ein getrennter Runner ohne Repository-Checkout die ausgerichtete APK. Er prüft Signatur und Metadaten und erzeugt die beiden Begleitdateien. Nur der letzte Job erhält `contents: write`. Er überprüft den Commit, vergleicht den Versionscode mit allen früheren stabilen Manifesten und veröffentlicht den Entwurf mit automatisch erzeugten Versionshinweisen nach Prüfung der Assetliste. Fehlgeschlagene Entwürfe müssen geprüft werden. Keine bestehende Veröffentlichung überschreiben.

Der manuelle [Android-Check](../.github/workflows/android-check.yml) ist vom Release getrennt. Reguläre Tests und Test-APKs entstehen lokal bzw. in Codex Cloud. Die Pipeline allein beweist weder einen erfolgreichen produktiven Signaturvorgang noch einen erfolgreichen Gerätewechsel. Die Versionen der Werkzeuge sind festgelegt. Eine bitgenaue Reproduzierbarkeit signierter APKs auf unterschiedlichen Runnern ist nicht nachgewiesen.

## Prüfplan

- `UpdatePolicyTest` prüft u. a. fehlende und doppelte Assets, fremde URLs, unvollständige Downloads, abweichende Bytes, Abbruch, abweichende Paket- und Signaturidentitäten sowie ungültige Versionsdaten.
- `UpdateIntegrationTest` prüft auf Android die Ablehnung der eigenen APK als vorgetäuschtes Upgrade und den Aufbau des Widgets.
- Vor dem ersten Folgeupdate mit einem getrennten Testkanal prüfen, ob ein echtes signiertes Folgepaket über den Systemdialog installierbar ist, ob verweigerte Berechtigungen und Abbruch die Ausgangsversion erhalten und ob Daten, Sicherungen und Geofences nach dem Upgrade verfügbar sind. Der Produktivkanal darf keine Testschlüssel akzeptieren.

Weitere Informationen bieten die [GitHub Releases API](https://docs.github.com/en/rest/releases/releases#get-the-latest-release), die [Android-Signaturanleitung](https://developer.android.com/build/publish/app-signing) und [PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller).
