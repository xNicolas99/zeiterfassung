# Codex Cloud vorbereiten

## Einmalige Einrichtung
1. In ChatGPT/Codex: Einstellungen → Codex Cloud → Environments → Create environment.
2. Repository `xNicolas99/zeiterfassung`, Branch `main` auswählen, Umgebung z. B. `Zeiterfassung Android` nennen. Sichtbarkeit der Umgebung: Only me.
3. Netzwerk: Package manager domains; bei Bedarf zusätzliche Hosts `dl.google.com`, `downloads.gradle.org`, `maven.google.com`, `api.github.com`, `github.com`, `release-assets.githubusercontent.com`. Nur erforderliche Ziele freigeben. Das Repository selbst im GitHub-Zugriff auswählen.
4. Folgenden Auftrag in den **Einrichtungsdialog**, nicht in den späteren Entwicklungschat, einfügen:

> Richte die wiederverwendbare Linux-Android-Entwicklungsumgebung für dieses Repository ein. Lies AGENTS.md und docs/CLOUD-SETUP.md. Installiere JDK 17, Android SDK API 37, Build-Tools 36.0.0, Platform-Tools und Gradle 9.6.1 mit scripts/setup-android.sh. Hole ggf. zunächst meine Zustimmung zu den Android SDK-Lizenzbedingungen ein. Nach Zustimmung: bash scripts/setup-android.sh --accept-licenses. Führe bash scripts/check-env.sh aus und prüfe GitHub-CLI-Zugriff sowie /dev/kvm, ohne Zugangsdaten offenzulegen. Hinterlege die Installation als Install script, und als Start skill die Anweisung, vor Android-Builds source scripts/android-env.sh auszuführen. Erstelle ausdrücklich noch keine App und keine APK. Melde tatsächliche Ergebnisse und fehlende Voraussetzungen. Speichere die getestete Umgebung für neue Aufgaben.

5. Prüfergebnis ansehen und Umgebung speichern/veröffentlichen. In einem neuen Cloud-Task diese Umgebung auswählen und erst dann den eigentlichen Produkt-Prompt übergeben.

## Toolchain
| Komponente | Baseline |
|---|---|
| JDK | 17 |
| Android SDK | API 37 |
| Build-Tools | 36.0.0 |
| Gradle | 9.6.1 |
| AGP | 9.4.x kompatibel |
| Android command line tools | 15859902 |

Download-Hashes sind aus den offiziellen [Android-Downloads](https://developer.android.com/studio) und [Gradle Release-Checksums](https://gradle.org/release-checksums/) übernommen. Referenz: [AGP-Kompatibilität](https://developer.android.com/build/releases/agp-9-4-0-release-notes). Die SDK-Installation benötigt Internet, Schreibzugriff auf ANDROID_HOME und ggf. apt/sudo. Keine SDK-Bezeichner in App und Toolchain auseinanderlaufen lassen. Versionsänderungen dokumentieren.

```bash
# Erst nach Zustimmung zu https://developer.android.com/studio/terms
bash scripts/setup-android.sh --accept-licenses
source scripts/android-env.sh
bash scripts/check-env.sh
# Nach Implementierung der App:
bash scripts/check-app.sh
```

Der Setup-Skript-Aufruf ist idempotent bei vollständiger vorheriger Installation. Ein Android-Emulator wird nicht automatisch installiert; prüfe KVM und Ressourcen separat. Tests auf einem physischen HyperOS-Gerät bleiben nötig. Der Basis-Check beweist weder das erfolgreiche Kompilieren der noch fehlenden App noch deren Funktionsfähigkeit.

Hinweis: Die Cloud-Umgebung ist eine separate ChatGPT-Konfiguration; diese Repository-Dateien allein erzeugen oder veröffentlichen sie nicht. [Offizielle Anleitung](https://learn.chatgpt.com/docs/environments/cloud-environments).

## Paketnamen für Android 17

Der SDK Manager 15859902 führt die Basisplattform als `platforms;android-37.0`. Der frühere Bezeichner `platforms;android-37` ist im verfügbaren Paketkatalog nicht vorhanden. Installation und Prüfung verwenden deshalb den vollständigen Paketnamen. Die API-Stufe für compileSdk und targetSdk bleibt 37. Ein symbolischer Link auf android.jar allein ist keine vollständig installierte Plattform.

In der vorbereiteten Cloud-Umgebung aus dem Repository-Stamm vor den Prüfungen `source /workspace/.worklog-android/activate.sh` laden, falls diese Aktivierungsdatei vorhanden ist. Sie verwendet die bereits installierte Toolchain und lädt `scripts/android-env.sh`. Ein erneutes Akzeptieren der Lizenzen ist dort nicht nötig.
