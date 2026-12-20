package com.aidigishop.app

import android.content.Context
import android.database.Cursor
import androidx.work.WorkManager
import net.sqlcipher.database.SQLiteDatabase
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Portable, password-encrypted backup. Password is never stored by the app. */
object EncryptedBackup {
    private val MAGIC = "AIDIGI01".toByteArray(Charsets.US_ASCII)

    /** Restore chal raha ho to background workers DB ko na chhuyen (see LocalBackupWorker). */
    @Volatile var restoreInProgress = false
    private const val ITERATIONS = 250_000

    fun export(context: Context, db: AppDatabase, uri: Uri, password: CharArray) {
        require(password.size >= 10) { "Backup password kam az kam 10 characters ka ho" }
val cursor: Cursor = db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)", emptyArray())
try { if (cursor.moveToFirst() && cursor.getInt(0) != 0) error("Database busy hai; thori dair baad backup karein") } finally { cursor.close() }
        val databaseFile = context.getDatabasePath("aidigishop.db")
        require(databaseFile.exists() && databaseFile.length() > 0) { "Database file nahi mili" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derive(password, salt), GCMParameterSpec(128, iv))
        try {
            val opened = context.contentResolver.openOutputStream(uri, "w") ?: error("Backup file write ke liye open nahi hui")
            opened.use { raw ->
                val header = DataOutputStream(BufferedOutputStream(raw))
                header.write(MAGIC); header.write(salt); header.write(iv); header.flush()
                val encrypted = CipherOutputStream(header, cipher)
                encrypted.use { out ->
                    val dbKey=KeyVault.dbPassphrase(context)
                    try { out.write(dbKey) } finally { dbKey.fill(0) }
                    FileInputStream(databaseFile).use { input -> input.copyTo(out) }
                }
            }
        } finally { password.fill('\u0000') }
    }


    /** Creates a portable encrypted file in app cache for Android Sharesheet (e.g. Google Drive). */
    fun exportToFile(context: Context, db: AppDatabase, destination: File, password: CharArray) {
        require(password.size >= 10) { "Backup password kam az kam 10 characters ka ho" }
    val cursor: Cursor = db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)", emptyArray())
try { if (cursor.moveToFirst() && cursor.getInt(0) != 0) error("Database busy hai; thori dair baad backup karein") } finally { cursor.close() }
            if (cursor.moveToFirst() && cursor.getInt(0) != 0) error("Database busy hai; thori dair baad backup karein")
        }
        val databaseFile = context.getDatabasePath("aidigishop.db")
        require(databaseFile.exists() && databaseFile.length() > 0) { "Database file nahi mili" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derive(password, salt), GCMParameterSpec(128, iv))
        try {
            FileOutputStream(destination).use { raw ->
                val header = DataOutputStream(BufferedOutputStream(raw))
                header.write(MAGIC); header.write(salt); header.write(iv); header.flush()
                CipherOutputStream(header, cipher).use { out ->
                    val dbKey = KeyVault.dbPassphrase(context)
                    try { out.write(dbKey) } finally { dbKey.fill(0) }
                    FileInputStream(databaseFile).use { input -> input.copyTo(out) }
                }
            }
        } finally { password.fill('\u0000') }
    }

    /** Restores only after the encrypted payload authenticates and SQLCipher can open it. */
    fun restore(context: Context, uri: Uri, password: CharArray) {
        require(password.size >= 10) { "Backup password kam az kam 10 characters ka ho" }
        val temp = File(context.cacheDir, "aidigishop-restore.tmp")
        restoreInProgress = true
        var importedKey: ByteArray? = null
        try {
            val opened = context.contentResolver.openInputStream(uri) ?: error("Selected backup file read nahi ho saki")
            opened.use { raw ->
                val header = DataInputStream(BufferedInputStream(raw))
                val magic = ByteArray(MAGIC.size); header.readFully(magic)
                require(magic.contentEquals(MAGIC)) { "Ye AiDigiShop backup file nahi hai" }
                val salt = ByteArray(16); header.readFully(salt)
                val iv = ByteArray(12); header.readFully(iv)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, derive(password, salt), GCMParameterSpec(128, iv))
                CipherInputStream(header, cipher).use { decrypted ->
                    val key = ByteArray(32)
                    var offset = 0
                    while (offset < key.size) {
                        val n = decrypted.read(key, offset, key.size - offset)
                        require(n > 0) { "Backup incomplete ya password ghalat hai" }
                        offset += n
                    }
                    importedKey = key
                    FileOutputStream(temp).use { output -> decrypted.copyTo(output) }
                }
            }
            require(temp.exists() && temp.length() > 0) { "Backup database empty hai" }
            val key = importedKey ?: error("Backup key missing")
            SQLiteDatabase.loadLibs(context)
        val testDb = SQLiteDatabase.openDatabase(temp.absolutePath, String(key, Charsets.ISO_8859_1), null, SQLiteDatabase.OPEN_READONLY)
val testCursor: Cursor = testDb.rawQuery("SELECT name FROM sqlite_master LIMIT 1", null)
try { testCursor.moveToFirst() } finally { testCursor.close(); testDb.close() }
try { testCursor.moveToFirst() } finally { testCursor.close() }
            WorkManager.getInstance(context).cancelUniqueWork("aidigishop-local-encrypted-backup").result.get()
            WorkManager.getInstance(context).cancelUniqueWork("aidigishop-local-backup-first").result.get()
            WorkManager.getInstance(context).cancelUniqueWork("aidigishop-local-reminders").result.get()
            WorkManager.getInstance(context).cancelUniqueWork("aidigishop-local-reminders-first").result.get()
            AppDatabase.closeInstanceForRestore()
            val destination = context.getDatabasePath("aidigishop.db")
            val parent = destination.parentFile ?: error("Database directory missing")
            check(parent.exists() || parent.mkdirs()) { "Database directory create nahi hui" }
            val stage = File(parent, "aidigishop-restore-stage.db")
            val rollback = File(parent, "aidigishop-restore-rollback.db")
            val oldKey = KeyVault.dbPassphrase(context)
            val oldWrapped = KeyVault.snapshotWrapped(context)
            val marker = File(parent, "aidigishop-restore.marker")
            var oldMoved = false
            var newInstalled = false
            try {
                stage.delete(); rollback.delete()
                marker.writeText((destination.exists()).toString() + "\n" + (oldWrapped ?: ""), Charsets.UTF_8)
                temp.copyTo(stage, overwrite = true)
                // Stage file ko imported key se dobara open kar ke integrity verify karo.
                SQLiteDatabase.openDatabase(stage.absolutePath, String(key, Charsets.ISO_8859_1), null, SQLiteDatabase.OPEN_READONLY)
                try {
                    SQLiteDatabase.openDatabase(stage.absolutePath, String(key, Charsets.ISO_8859_1), null, SQLiteDatabase.OPEN_READONLY)
                        require(c.moveToFirst() && c.getString(0).equals("ok", true)) { "Backup database integrity check fail" }
                    val c1: Cursor = stagedDb.rawQuery("PRAGMA integrity_check", null)
try { require(c1.moveToFirst() && c1.getString(0).equals("ok", true)) { "Backup database integrity check fail" } } finally { c1.close() }
val tableNames = mutableSetOf<String>()
val c2: Cursor = stagedDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null)
try { while (c2.moveToNext()) tableNames += c2.getString(0) } finally { c2.close() }
                    }
                } finally { stagedDb.close() }
                // Purana DB safe copy/rename mein rahega jab tak naya file install + key store successful na ho.
                if (destination.exists()) {
                    check(destination.renameTo(rollback)) { "Purana database safe backup nahi ho saka" }
                    oldMoved = true
                }
                File(destination.path + "-wal").delete()
                File(destination.path + "-shm").delete()
                check(stage.renameTo(destination)) { "Naya database install nahi ho saka" }
                newInstalled = true
                KeyVault.storePassphrase(context, key)
                rollback.delete()
                marker.delete()
            } catch (failure: Throwable) {
                val keyRestored = runCatching { KeyVault.restoreWrapped(context, oldWrapped) }.isSuccess
                if (keyRestored) {
                    if (newInstalled) destination.delete()
                    if (oldMoved && rollback.exists()) {
                        check(rollback.renameTo(destination)) { "Restore failed aur purana database rollback bhi fail hua" }
                    }
                    marker.delete()
                }
                // Agar key rollback fail ho, marker + both DB files ko chhor do. Startup recovery
                // wrapped-key state dekh kar matching old/new database safely choose karegi.
                throw failure
            } finally {
                stage.delete(); if (destination.exists() && !marker.exists()) rollback.delete(); oldKey.fill(0)
            }
        } finally {
            temp.delete()
            importedKey?.fill(0)
            restoreInProgress = false
            password.fill('\u0000')
        }
    }

    /** Called before Room opens the database; recovers a restore interrupted by process death. */
    fun recoverInterruptedRestore(context: Context) {
        val parent = context.getDatabasePath("aidigishop.db").parentFile ?: return
        val marker = File(parent, "aidigishop-restore.marker")
        if (!marker.exists()) return
        try {
            val lines = marker.readLines(Charsets.UTF_8)
            val oldExisted = lines.firstOrNull()?.toBooleanStrictOrNull() ?: true
            val oldWrapped = lines.drop(1).joinToString("\n").ifBlank { null }
            val rollback = File(parent, "aidigishop-restore-rollback.db")
            val stage = File(parent, "aidigishop-restore-stage.db")
            val destination = context.getDatabasePath("aidigishop.db")
            val currentWrapped = KeyVault.snapshotWrapped(context)
            val newKeyWasCommitted = currentWrapped != oldWrapped
            if (!newKeyWasCommitted) {
                KeyVault.restoreWrapped(context, oldWrapped)
                if (rollback.exists()) {
                    destination.delete()
                    check(rollback.renameTo(destination)) { "Interrupted restore rollback failed" }
                } else if (!oldExisted) {
                    destination.delete()
                }
            } else {
                // New DB key is already committed; finish the successful swap.
                rollback.delete()
            }
            stage.delete()
            File(destination.path + "-wal").delete()
            File(destination.path + "-shm").delete()
            marker.delete()
        } catch (failure: Throwable) {
            throw IllegalStateException("Interrupted database restore recovery failed; database files were preserved", failure)
        }
    }

    private fun derive(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally { spec.clearPassword() }
    }
}
