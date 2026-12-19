# AiDigiShop Verification Report

**Date:** 19 December 2026

## Passed checks in this environment

- Kotlin parser scan: no syntax/redeclaration diagnostics. This does not replace a Gradle compile.
- AndroidManifest.xml and FileProvider paths XML parse.
- Isolated JVM PIN hashing and owner/employee PIN-length checks.
- SQLite simulation of Room migration 19→20 and quantity stock guard.
- File simulation of interrupted restore before and after wrapped-key commit.
- Static scan confirms import/export code no longer force-unwraps content resolver input/output streams.
- GitHub Actions workflow YAML parsed.

## Not run / not verified

- `gradle :app:testDebugUnitTest :app:assembleDebug` (Gradle and Android SDK unavailable in this environment).
- Room/KSP generated schema compilation and migration validation against Android Room.
- APK installation, emulator testing or physical-device testing.
- Biometric, camera scan, voice recognition, gallery URI permission, payment QR scan, Drive Sharesheet upload and printer tests.

## Important platform caveats

- Android BiometricPrompt cannot identify which enrolled person's biometric authenticated. Only the Owner's biometric should be enrolled on the Owner's phone.
- Voice recognition offline mode is a preference; Android speech engine and installed language pack determine actual offline support.
- Payment QR is an informational QR containing user-entered details, not a provider-verified merchant payment QR.
- Google Drive backup is user-confirmed via Android Sharesheet, not OAuth-based automatic cloud backup.

## Receipt changes added in this revision
- Added bilingual Urdu/English receipt templates for sale, mobile purchase, and mobile repair.
- Connected the sale receipt template to the existing Sale screen.
- Added the mandatory developer credit text: `Software Developed by Abu Huraira`.
- Updated Android print rendering to use `StaticLayout` for mixed-script shaping.
- These receipt changes have not been compiled or tested on an Android device in this environment. Mobile-purchase and mobile-repair templates are not yet wired to dedicated transaction screens. Printing uses Android's system print service, not a direct Bluetooth ESC/POS implementation.
