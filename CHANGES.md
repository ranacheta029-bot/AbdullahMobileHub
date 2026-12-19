# AiDigiShop - final build (versionName 1.0.1, versionCode 2)

## Get the APK from GitHub
1. Extract the zip and upload its contents to the ROOT of your GitHub repository (the `.github` folder must be at the root).
2. Push. GitHub Actions runs "Android build and unit tests" (unit tests, then the debug APK).
3. Open the run, go to Artifacts, download `AiDigiShop-debug-apk` and install it.
4. If an older build is installed and the install fails with a signature conflict, take an Encrypted Backup from the old app, then uninstall it (uninstall deletes app data).

## Build
- ReceiptPrinter.kt: correct import (`android.graphics.pdf.PdfDocument`); StaticLayout uses TextPaint. The receipt page height grows with the bill.
- app/build.gradle.kts: `testImplementation("junit:junit:4.13.2")`.
- AndroidManifest.xml: `<queries>` for WhatsApp (Android 11+); unused RECORD_AUDIO removed.
- CI workflow: uploads the debug APK as an artifact; `workflow_dispatch` added.
- Undeclared `restockable` on the returns screen is declared; Urdu label map placeholders are escaped as literal text.
- Database version 21: nullable `sales.customerId` (migration 20 -> 21).

## Money and data
- Double-tap protection (ActionGuard) on every action that writes to the database: sales, khata entries, customers, purchases, purchase orders, installments and payments, supplier payments, returns, offline orders and status changes, custom registers, salary settle and advances, expenses, mobile loads, repairs, used phones, cash entries, cash day close and reopen, settings, PIN changes, backup export and restore, Drive share, factory erase. Read-only refresh and reload are not blocked.
- Errors inside those actions show a message instead of crashing the app.
- Purchase: stock quantity and weighted cost are read inside the transaction.
- Employee advance and salary settle read the latest employee row inside the transaction.

## Udhaar return
- Cash sale return: Cash OUT entry; khata untouched.
- Bank / wallet sale return: OUT entry on the sale's own channel; khata untouched.
- Udhaar (credit) sale return: no cash or bank entry. Only the customer's khata balance goes down by the returned amount (khata entry of type RETURN; the history shows a minus). Resellable items go back to stock.
- New udhaar sales store the customer on the sale. Older udhaar sales are linked through the khata UDHAAR entry created at the same moment.
- The return button is protected by the double-tap guard and by a database check, so one sale can be returned only once.
- Returns screen: UDHAAR with the customer name, and RETURNED after a return.

## Security
- PIN login attempts run one at a time (Mutex), so rapid taps cannot bypass the 3-attempt lockout.
- Co-owner gets the owner-PIN approval prompt for discounts above Rs 500.
- Owner biometric login is bound to an Android Keystore key, invalidated when biometric enrollment changes. Enabling needs a confirmation checkbox. Limitation: a fingerprint enrolled before enabling can still unlock the owner account, because Android cannot tell whose finger it is. Keep only the owner's biometrics enrolled on this phone.
- Factory erase also removes restore leftovers and the biometric key.

## Reliability
- The daily local backup is checked with `PRAGMA integrity_check` before it replaces the previous copy.
- Background workers skip their run while an encrypted restore is in progress.
- Drive share of the encrypted backup sets ClipData so the receiving app can read it.
- Opening SMS does not crash on a phone without an SMS app.
- XLSX: invalid XML characters removed and sheet names sanitized. PDF export no longer truncates long lines.
- Wallpaper is decoded at reduced size.

## Known limits
- targetSdk stays 34 so the APK builds as it is. Google Play requires a newer target SDK for store uploads; do that as a separate, device-tested step.
- Rotating the phone during an encrypted restore, and a lost Keystore key at startup, are not handled (clear app data to recover from the second).
- The build was not run on GitHub from the authoring environment; static checks were run on the code instead.
