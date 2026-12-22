# Zeiterfassung (WorkLog)

Native Android-Anwendung zur persönlichen Arbeitszeit-, Tätigkeits- und Urlaubsverwaltung. Local-first, offline nutzbar und unabhängig von fremden Zeiterfassungssystemen.

**Status:** Entwicklungsgrundlage; die eigentliche App entsteht erst mit dem nachfolgenden Entwicklungsauftrag. Es gibt noch keine APK.

## Entwicklung
- Cloud: [Anleitung zur Codex-Umgebung](docs/CLOUD-SETUP.md)
- Anweisungen für Coding-Agenten: [AGENTS.md](AGENTS.md)
- APK-Veröffentlichung und In-App-Updates: [docs/RELEASES.md](docs/RELEASES.md)
- Android-Toolchain: `bash scripts/setup-android.sh --accept-licenses` (nach Zustimmung zu den SDK-Lizenzen)
- Umgebungsdiagnose: `bash scripts/check-env.sh`
- Build und Tests (nach Erstellung des Android-Projekts): `bash scripts/check-app.sh`

## Datenschutz
Dieses Repository enthält ausschließlich Quellcode, generische Testdaten und technische Dokumentation. Keine echten Arbeitszeiten, Standortdaten, Namen von Arbeitgebern/Kunden, privaten Backups, Zugangsdaten oder Signaturschlüssel committen. Auch ein öffentliches Release enthält keine persönlichen Daten. 

Releases: https://github.com/xNicolas99/zeiterfassung/releases
