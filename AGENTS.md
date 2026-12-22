# Coding-Agent instructions

## Scope and state
This repository contains preparation only until the owner supplies the application feature brief. Build a native Kotlin/Jetpack Compose Android app, not a PWA. Keep the product name WorkLog (repository: zeiterfassung). Permanent release application ID: `io.github.xnicolas99.zeiterfassung`; a debug applicationIdSuffix may be used for testing separately. Do not change the release ID once installed.

## Toolchain and quality
- Read docs/CLOUD-SETUP.md and docs/RELEASES.md before implementation.
- Baseline: JDK 17, Android API 37, build-tools 36.0.0, Gradle 9.6.1 (AGP 9.4 is compatible). Choose mutually compatible stable plugin/dependency versions; pin versions, never dynamic versions.
- Generate and commit a verified Gradle wrapper (including JAR, scripts and distributionSha256Sum); update it intentionally if a different compatible version is necessary.
- Use app module and Gradle Kotlin DSL. Use stable AndroidX dependencies and version catalog where appropriate.
- Run `bash scripts/check-env.sh` before builds. After project initialization `bash scripts/check-app.sh` must succeed (unit tests, lint, debug APK).
- Provide test results from actual command output. Do not claim emulator/device testing if unavailable. Check /dev/kvm and adb; Android instrumented tests are separate from JVM tests.
- Prioritize local-first persistence, accurate timestamping, multiple pauses/intervals, data integrity, migration tests and recoverable encrypted backup. Never infer actual work from GPS automatically. Do not destructively migrate production databases.
- Follow the user feature brief when it arrives. Prefer small verifiable tasks; leave unrelated files alone.

## Data and secrets
No actual work records, personal locations, real client/employer details, personal backups or credentials in the repository, logs, fixtures or public APK. Use synthetic fixtures only. No telemetry or hidden tracking. Never commit keystores, tokens or passwords.

## Releases and in-app update
Follow docs/RELEASES.md. Maintain monotonically increasing versionCode, semantic versionName and matching v-prefixed Git tag. A stable release must contain one signed universal APK, SHA-256 checksum and update.json. Reuse the same release signing identity. Never release debug-signed APKs as production updates. Do not publish a release or create a release tag unless requested by the owner. Never install silently or bypass Android permission/confirmation flows. Report any blockers.
