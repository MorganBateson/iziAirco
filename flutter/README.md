# iziAirco 0.6.0 — Flutter/Dart workspace (proof of concept)

Status: **proof of concept, not a release.** The Java Android app in the repository root (stable v0.5.3) is unchanged and remains the production app.

## Layout

| Path | Role |
| --- | --- |
| `packages/iziairco_core` | Pure Dart, brand-neutral, UI-independent core. No Flutter, no `dart:io`, no brand names (enforced by `test/architecture_test.dart`). |
| `packages/iziairco_platform` | Platform service contracts (host, verified capabilities, clock). Implementations live in the app or in tests. |
| `app` | Minimal shared Flutter UI for macOS, Windows and iOS. Temporary bundle ID `nl.iziairco.poc` (not final; see architecture study §12). |

One pub workspace (`pubspec.yaml`, `pubspec.lock` at this level). Brands will be described by declarative JSON profiles that the core validates (IZ-090); profiles can never bypass the core's safety policy (IZ-091).

## Toolchain (recorded for IZ-088)

- Flutter 3.50.3 stable, Dart 3.14.3 (`.flutter-version`). CI installs exactly this SDK from Google's release storage and verifies its SHA-256 (`tool/install_flutter.sh`).
- Lints: `lints` 6 (Dart packages) and `flutter_lints` 6 (app), strict casts/inference/raw types, `--fatal-infos`.
- No runtime dependencies besides Flutter and `material_ui` in the app; the core has none.

## Commands

```bash
cd flutter
flutter pub get --enforce-lockfile
dart analyze --fatal-infos .
(cd packages/iziairco_core && dart test)
(cd packages/iziairco_platform && dart test)
(cd app && flutter test)
# Builds (host OS required): macOS and iOS on a Mac with Xcode, Windows on Windows with Visual Studio.
(cd app && flutter build macos --release)
(cd app && flutter build ios --simulator --debug)
(cd app && flutter build windows --release)
```

CI: `.github/workflows/flutter-poc.yml` runs on pushes to `feature/0.6.0` that touch `flutter/`. Test builds are kept for 14 days as workflow artifacts; they are unsigned (macOS ad-hoc only).

## Opening an unsigned macOS test build

Unzip, then right-click `iziAirco.app` → **Open** → **Open** (first time only). If macOS still refuses: `xattr -dr com.apple.quarantine iziAirco.app`.

## Platform limitations (IZ-088)

- Linux was used only for analysis and tests; macOS, iOS and Windows are compiled in CI, not run there.
- The iOS Simulator does not prove local-network permission or multicast discovery on a real iPhone (multicast entitlement needed later).
- macOS App Sandbox network-client entitlement is not yet requested; it is added with the first network access (IZ-091/092).
