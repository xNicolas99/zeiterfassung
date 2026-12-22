# Releases und In-App-Updates

## Vertrag ab erster produktiver APK
- Release applicationId: `io.github.xnicolas99.zeiterfassung`.
- Jede produktive APK verwendet dieselbe langfristige Release-Signatur (nicht den Debug-Key). VersionCode strikt monoton, versionName semantisch, Git-Tag `v<versionName>`. Keine bestehende Version überschreiben.
- GitHub Releases (öffentlich, solange der Eigentümer das Repository öffentlich betreibt): https://github.com/xNicolas99/zeiterfassung/releases
- Stabile Releases enthalten genau die universelle signierte APK `WorkLog.apk`, `WorkLog.apk.sha256`, sowie `update.json`.
- Vor Release: vollständiger Check, Migrations- und Backup/Restore-Tests; Paket-ID, Version, Signatur und Prüfsumme gegenüber Metadaten verifizieren. APKs niemals in Git einchecken.

Beispiel für update.json (nur Schema, keine echten Release-Daten):
```json
{
  "schemaVersion": 1,
  "applicationId": "io.github.xnicolas99.zeiterfassung",
  "versionCode": 1,
  "versionName": "0.1.0",
  "apkAsset": "WorkLog.apk",
  "sha256": "<64 lowercase hex characters>",
  "sizeBytes": 12345678
}
```

## In-App-Updater (noch zu implementieren)
- Optional konfigurierbare Hintergrundprüfung (Standard einmal täglich per WorkManager; kein exaktes Timing versprechen), zusätzlich manuell unter Einstellungen; optional nur WLAN für Downloads.
- Abfrage `https://api.github.com/repos/xNicolas99/zeiterfassung/releases/latest`, ETag/If-None-Match, sinnvoller Timeout und Backoff; öffentliche API ohne Token. 404 bei erstem Release, Rate Limit/403/429, offline und fehlerhafte Metadaten ohne Absturz behandeln.
- Nur veröffentlichte stabile Releases, passende Assets des fest zugeordneten Repositorys und HTTPS akzeptieren. Metadaten prüfen; VersionCode, nicht lexikografische Tags, mit installiertem Build vergleichen.
- Release Notes anzeigen und neue Version per Benachrichtigung anbieten. Optional automatischer Download; Installation ausschließlich nach Nutzerentscheidung mit Android PackageInstaller und notwendiger Freigabe für Installationen aus dieser Quelle.
- APK in privatem temporären App-Speicher ablegen, maximal erlaubte Größe prüfen, SHA-256 überprüfen, Paket-ID, tatsächlich enthaltenen versionCode und signierendes Zertifikat bzw. gültige Signaturidentität gegen installierte App prüfen. Androids eigene Signaturprüfung bleibt verbindlich. Downgrades, falsche Signaturen, unvollständige Downloads und nicht passende Pakete ablehnen.
- Vor Installation vollständige lokale Sicherung prüfen/erstellen; Datenbankmigrationen ohne Datenverlust. Keine Deinstallation, keine stillen Installationen erzwingen, keine Root-/Accessibility-Umgehung.
- Keine GitHub-Zugangstokens in APK oder Repository. Sollte der Quellcode später privat werden, einen getrennten öffentlichen Release-Feed oder einen bewusst authentifizierten sicheren Update-Kanal vorsehen; niemals ein fest eingebautes Zugangstoken.
- Tests: neuere/gleiche/ältere Version, fehlende Assets, kaputte Prüfsumme, fremdes Zertifikat/falsche Paket-ID, Download-Abbruch, offline, verweigerte Installation, Update unter HyperOS.

## Release-Pipeline
Aktiver manueller Check-Workflow ist vorbereitet. Die Release-Pipeline ist erst nach Implementierung der App und Bereitstellung eines echten Signaturschlüssels zu aktivieren. Dann auf explizit angelegten v-Tags aus main auslösen, nie für PRs oder ungeprüfte Branches.

- Keystore sicher offline generieren und verschlüsselt sichern. Nur in geschützten GitHub Actions Secrets hinterlegen: ANDROID_KEYSTORE_B64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD. Öffentlicher SHA-256-Zertifikatfingerabdruck als Repository/Environment-Variable ANDROID_SIGNING_CERT_SHA256.
- CI: JDK/SDK/Gradle-Grundlage, Wrapper-Validierung, Tests/Lint, assembleRelease (unsigned), zipalign, apksigner mit Secrets nur im Signierschritt; apksigner verify, Versions-/Paketprüfung mittels SDK-Werkzeugen und monotone VersionCode-Prüfung gegen vorherigen Release. update.json und SHA-256 aus tatsächlicher APK erstellen.
- GitHub Release erst nach allen erfolgreichen Prüfungen mit genau diesen drei Assets erstellen; GitHub-Token nur für Release-Job mit contents:write. Keine Secrets ausgeben, temporäre Schlüsseldatei sicher löschen.
- Regelmäßige Test-Builds in Codex Cloud; GitHub Runner nur auf manuelle Anforderung oder offizielle Release-Tags. Niemals einen öffentlichen Workflow für ungeprüften fremden Code mit Signatursecrets ausführen.

Referenzen: [GitHub Releases API](https://docs.github.com/en/rest/releases/releases#get-the-latest-release), [Android App Signing](https://developer.android.com/studio/publish/app-signing), [PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller).
