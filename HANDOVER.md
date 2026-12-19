# AiDigiShop — Final Source Handover

**Date:** 19 December 2026  
**Package:** AiDigiShop Android source project  
**Package ID:** `com.aidigishop.app`

## 1. Honest status

The 11 requested features have code-level implementations in this source tree. This is a source-code handoff for GitHub/Android Studio, not a signed APK and not a claim of successful Android device testing.

**Important build limitation:** this work environment did not contain Gradle, the Android SDK, or `android.jar`. Therefore a real Gradle build, Room/KSP compilation, emulator run, and physical-device test could not be performed here. A GitHub Actions workflow was added at `.github/workflows/android.yml` to run the Android unit tests and build a debug APK after the project is pushed to GitHub.

## 2. Requested 11 features

| # | Feature | Code status | Implementation / remaining verification |
|---|---|---|---|
| 1 | Atomic Restore | Implemented in code | Restore decrypts to a temporary file, validates SQLCipher integrity and required AiDigiShop tables, stages the new DB, keeps the old DB as rollback, and commits the new wrapped key only after install. A restore marker is checked before Room opens the DB so an interrupted swap can recover. Needs Android fault-injection/device testing. |
| 2 | PIN lengths | Implemented in code | Owner selects 6 or 8 digits; Employee selects 4 or 6. Choices exist in first setup and Owner Settings. Owner can change either PIN from Settings. PINs are salted PBKDF2 hashes, not plaintext. Room migration 19→20 adds stored lengths. |
| 3 | Owner biometric only | Implemented with platform limitation | BiometricPrompt is enabled only from the Owner Settings screen and unlocks the Owner role. Employees have PIN login and cannot enable a biometric setting. **Android BiometricPrompt does not identify which enrolled person's fingerprint/face was used. Only the Owner's biometrics should be enrolled on this phone; if an employee biometric is enrolled, disable biometric login.** This limitation cannot be eliminated by the app API. |
| 4 | Recovery lock | Implemented in code | Three incorrect submitted PIN attempts cause a 60-second lock. Attempts and lock deadline are stored in the security row, so restarting the app does not clear the lock. |
| 5 | Import/export crash fix | Implemented in code | Null-safe input/output stream handling added to encrypted backup and report XLSX/PDF exporters. Errors are surfaced rather than force-unwrapping a null stream. Provider-specific testing remains. |
| 6 | Camera scan → auto sale cart | Implemented in code | Barcode scan adds a product to a multi-product cart. Repeated scans increment quantity; quantity controls are available; stock is checked when adding and again in the sale transaction. Cash and Khata cart sales save within a Room transaction. Camera/device testing remains. |
| 7 | Urdu + RTL | Implemented in code | English/Urdu setting toggles RTL layout. UI text is routed through the localization layer; almost all static UI labels and the principal dynamic labels have Urdu translations. User-entered customer/product names and some external/system messages naturally remain in their original language. Review Urdu wording on-device before release. |
| 8 | Voice search | Implemented in code | Voice search accepts Urdu-Pakistan or English-Pakistan based on the app language, prefers offline recognition, searches customers/products, shows Khata balance, and can open the selected customer's full Khata. Actual offline availability depends on the phone's installed speech-recognition engine/language pack. |
| 9 | Payment QR | Implemented in code | Owner Settings accepts JazzCash number, Easypaisa number and Pakistan IBAN, validates basic formats, and generates a QR containing the entered details. **This is an informational QR, not a provider-issued/verified merchant QR; scanning it does not itself confirm or execute a payment.** |
| 10 | Wallpaper picker | Implemented in code | Owner can select an image through Android's document picker, persist its URI permission, preview/apply it as the app wallpaper, and remove it. |
| 11 | Manual encrypted Drive backup | Implemented in code | A password-encrypted AES-GCM backup is created locally and shared through Android Sharesheet. Owner selects Google Drive and confirms the upload. No OAuth or automatic cloud upload is claimed; normal app use remains offline and the app has no INTERNET permission. |

## 3. Employee access

- Owner Settings contains per-module Employee permission switches.
- Employee Home hides sales, Khata and stock summaries when the corresponding permission is disabled.
- More Menu only lists modules enabled by Owner.
- Employee routes are checked before opening; Settings, Backup and Cash In/Out / Cash Close remain unavailable to Employees.
- Employee login is PIN-based. Biometric use has the Android enrolled-biometric limitation described in feature 3.

## 4. Important files changed/added

- `app/src/main/java/com/aidigishop/app/Security.kt` — PIN lengths, change PIN, lockout.
- `app/src/main/java/com/aidigishop/app/Data.kt` — Room schema version 20, migration 19→20, quantity stock update, customer lookup.
- `app/src/main/java/com/aidigishop/app/EncryptedBackup.kt` — encrypted export, Sharesheet file export, staged/rollback restore and interrupted-restore recovery.
- `app/src/main/java/com/aidigishop/app/KeyVault.kt` — wrapped-key snapshot/restore for atomic DB recovery.
- `app/src/main/java/com/aidigishop/app/Exporters.kt` — null-safe report export streams.
- `app/src/main/java/com/aidigishop/app/Sale.kt` and `Logic.kt` — multi-product scan cart, quantity and stock checks.
- `app/src/main/java/com/aidigishop/app/MainActivity.kt` — Owner biometric login, PIN setup/lock, RTL provider, wallpaper background, employee route guard.
- `app/src/main/java/com/aidigishop/app/Features.kt` — Owner Settings, payment QR, wallpaper picker, Drive Sharesheet backup, voice search, employee permissions.
- `app/src/main/java/com/aidigishop/app/Localization.kt` — English/Urdu UI text and localization wrapper.
- `app/src/main/java/com/aidigishop/app/QrCode.kt` — shared QR rendering for repair and payment information.
- `app/src/main/res/xml/file_paths.xml` — restricted FileProvider cache path for encrypted backup sharing.
- `.github/workflows/android.yml` — GitHub Android build and unit-test workflow.

## 5. Checks actually performed here

- Kotlin compiler parser scan: no syntax/redeclaration diagnostics. This is **not** a full Android/Kotlin compile because Android/Compose/Room dependencies and SDK were unavailable.
- `AndroidManifest.xml` and `file_paths.xml`: XML parse passed.
- PIN hashing and PIN-length checks: isolated JVM check passed.
- Room migration 19→20: SQLite simulation passed.
- Quantity stock guard: SQLite simulation passed.
- Interrupted-restore marker scenarios: local file simulation passed.
- Import/export stream force-unwrap scan: passed for `EncryptedBackup.kt` and `Exporters.kt`.
- **Not performed:** Gradle build, KSP/Room generated-code validation, unit-test task, APK install, emulator test, physical Android test, biometric test, camera test, speech test, Drive upload test, or printer test.

## 6. Build on GitHub / Android Studio

The GitHub Actions workflow runs:

```bash
gradle :app:testDebugUnitTest :app:assembleDebug
```

Project settings:
- JDK 17
- Gradle 8.7
- Android SDK 34 / Build Tools 34.0.0
- Min SDK 26
- Kotlin 1.9.24, AGP 8.5.2, KSP 1.9.24-1.0.20

If GitHub Actions reports a compile error, fix that before treating the app as build-verified. Then install the generated debug APK on the target phone and test all 11 flows, especially biometric enrollment, scan cart, Urdu layout, voice recognition, restore rollback and Drive sharing.

## 7. Safety notes

- Do not enroll employee fingerprints/faces on the Owner's phone while Owner biometric login is enabled.
- Keep the encrypted backup password separately; the app does not store it.
- Payment QR is informational only. Verify the recipient and amount in the wallet/bank app before transferring money.
- Google Drive upload is user-confirmed through Sharesheet; no automatic upload is performed.
- Voice offline recognition depends on Android speech engine and installed language packs.
- No app is 100% hacker-proof. Protect the phone, Owner PIN, recovery code and backup password.

## Receipt update (2026-12-19)
- Added `ReceiptTemplates.kt` with bilingual Urdu + English sale, mobile-purchase, and mobile-repair receipt templates.
- Integrated the bilingual template into the existing Sale screen. The sale receipt includes shop details, receipt number, date/time, customer, items, total, payment type, cash received/change when applicable, configured promotion/footer, and the mandatory line `Software Developed by Abu Huraira`.
- Updated the Android system-print PDF layout to use `StaticLayout` for mixed Urdu/English text shaping and bidirectional rendering.
- Mobile-purchase and mobile-repair templates are reusable helpers only; they are not yet connected to transaction screens because the current project does not expose those complete workflows in the reviewed source.
- Printing continues through Android's system print dialog/installed print service. Direct Bluetooth ESC/POS printing is not implemented or claimed.
- Build/emulator verification was not run in this environment; run Gradle Sync and `./gradlew test` / `./gradlew assembleDebug` in Android Studio or CI before release.
