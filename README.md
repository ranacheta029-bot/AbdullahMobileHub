# AiDigiShop — Offline Shop Management

AiDigiShop is an Android-first, offline-first single-shop POS and management app. It stores customer records, Khata, sales, stock, staff and business records locally in a SQLCipher-encrypted Room database. It is not a marketplace and does not require customer accounts or multi-device sync.

## Project configuration

- Package: `com.aidigishop.app`
- Kotlin 1.9.24, Jetpack Compose + Material 3
- Android Gradle Plugin 8.5.2, KSP 1.9.24-1.0.20
- JDK 17, Gradle 8.7, Android SDK 34
- Min SDK 26, target SDK 34
- Room 2.6.1, SQLCipher 4.5.4
- Database schema version: 20

Open the folder containing `settings.gradle.kts` in Android Studio. The GitHub Actions workflow `.github/workflows/android.yml` runs `:app:testDebugUnitTest` and `:app:assembleDebug`.

## The 11 requested code features

1. **Atomic restore:** decrypt and validate into a staging file; retain the old DB as rollback until the new DB and wrapped key are committed; startup recovery checks an interrupted-restore marker.
2. **PIN lengths:** Owner chooses 6/8 digits; Employee chooses 4/6 digits. Owner can update both from Settings.
3. **Owner biometric:** BiometricPrompt is enabled from Owner Settings; Employees use PIN. Android cannot identify which person's enrolled biometric was used, so only the Owner's biometrics should be enrolled on this phone.
4. **Recovery lock:** three wrong PIN attempts lock login for 60 seconds.
5. **Import/export crash guards:** null input/output streams are checked in encrypted backup and CSV/XLSX/PDF export paths.
6. **Scan-to-sale cart:** camera barcode scan adds products to a multi-item cart; repeat scans increase quantity; stock is checked before and during save.
7. **Urdu + RTL:** English/Urdu switch, RTL layout, localized UI text.
8. **Voice search:** Urdu/English voice query for customer, product and Khata; customer result can open the full Khata. Offline recognition depends on Android's speech engine/language pack.
9. **Payment QR:** JazzCash, Easypaisa and IBAN details can be entered and encoded in an informational QR. It is not a provider-issued or verified payment QR.
10. **Wallpaper picker:** select, persist, preview/apply and remove an image from the gallery/document picker.
11. **Manual encrypted Drive backup:** create password-encrypted backup and open Android Sharesheet; owner selects Google Drive and confirms upload. No OAuth or automatic upload is claimed.

## Offline and security policy

- The app has no INTERNET permission. Normal shop operation stays offline.
- Manual backup can be shared to Google Drive through the external Android Sharesheet; Drive performs the upload after the user chooses it.
- Money is stored as `Long` paisa (`Rs 1 = 100 paisa`).
- Database encryption uses SQLCipher AES-256; the database key is wrapped by Android Keystore.
- PINs use PBKDF2-HMAC-SHA256 with random salt.
- Employee module permissions are configured by Owner. Settings, Backup and Cash Close remain unavailable to Employees.
- Payment QR only carries the supplied text details. It does not verify a recipient or payment.
- The biometric API cannot distinguish individual enrolled users. Do not enroll employee biometrics on the Owner's phone while Owner biometric login is enabled.

## Verification status

The environment used to edit this project did not contain Gradle or the Android SDK. Kotlin syntax/parser checks, manifest/resource XML parsing, isolated PIN checks, a SQLite migration simulation, stock-quantity guard simulation and restore-marker file simulations passed. A full Android Gradle build, Room/KSP generated-code validation, emulator run and physical-device testing have **not** been performed here.

Do not treat this source as production-certified until GitHub Actions/Android Studio build passes and the device-specific flows are tested: biometric, camera scan, Urdu layout, voice recognition, gallery access, encrypted restore rollback and Drive Sharesheet upload.

### Bilingual receipts
Sale receipts now include Urdu and English labels/messages and the required developer credit `Software Developed by Abu Huraira`. Mobile purchase and repair receipt templates are included for later screen integration. Printing uses Android's system print service; direct Bluetooth ESC/POS support is not included.
