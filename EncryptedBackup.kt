package com.aidigishop.smartdukaan.data.backup

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Base64
import net.sqlcipher.database.SQLiteDatabase
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backup and restore for the app database.
 *
 * Backup file (.sdbk) layout:
 *   [8 bytes magic][16 bytes salt][12 bytes IV][AES-256-GCM ciphertext + 16 byte tag]
 * The header is bound to the ciphertext as GCM AAD. The ciphertext is a SQLCipher database whose
 * key is derived from the password with PBKDF2. The password itself is never stored.
 *
 * Run these functions on a background thread: they do blocking file and database I/O.
 * The password array passed in is zeroed when the call returns.
 *
 * If the live database is encrypted, wire the key once (for example in Application.onCreate):
 *   EncryptedBackup.loadLiveKey = { ctx -> KeyVault.dbPassphrase(ctx) }
 *   EncryptedBackup.saveLiveKey = { ctx, key -> KeyVault.storePassphrase(ctx, key) }
 */
object EncryptedBackup {

    private const val DB_NAME = "aidigishop.db"
    private val REQUIRED_TABLES = setOf("products", "sales", "security", "customers")
    private const val MIN_PASSWORD_LENGTH = 10

    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 600_000
    private const val KEY_BYTES = 32
    private const val KEY_MATERIAL_BYTES = 2 * KEY_BYTES
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val BUFFER_BYTES = 64 * 1024

    private const val CHECKPOINT_ATTEMPTS = 5
    private const val CHECKPOINT_RETRY_MS = 200L

    private const val BACKUP_EXTENSION = ".sdbk"
    private const val SNAPSHOT_FILE = "backup-snapshot.db"
    private const val RESTORE_INPUT_FILE = "restore-input.sdbk"
    private const val RESTORE_SNAPSHOT_FILE = "restore-snapshot.db"
    private const val RESTORE_PLAIN_FILE = "restore-plain.db"
    private const val STAGING_SUFFIX = ".restoring"
    private const val PREVIOUS_SUFFIX = ".previous"

    private val MAGIC = "SMDKBK01".toByteArray(Charsets.US_ASCII)
    private val SALT_OFFSET = MAGIC.size
    private val IV_OFFSET = SALT_OFFSET + SALT_BYTES
    private val HEADER_BYTES = IV_OFFSET + IV_BYTES
    private val DB_SUFFIXES = listOf("", "-journal", "-wal", "-shm")
    private val random = SecureRandom()

    /** Background workers should stay away from the database while this is true. */
    @Volatile
    var restoreInProgress: Boolean = false
        private set

    /** Key of the live database, or null when the live database is plain SQLite. */
    @Volatile
    var loadLiveKey: ((Context) -> ByteArray?)? = null

    /** Stores the key of a restored database. Must be set when [loadLiveKey] is set. */
    @Volatile
    var saveLiveKey: ((Context, ByteArray) -> Unit)? = null

    /** Builds an encrypted backup in the app cache and returns it. The caller may delete it afterwards. */
    fun export(context: Context, password: CharArray): File {
        try {
            requirePassword(password)
            SQLiteDatabase.loadLibs(context.applicationContext)
            val source = context.getDatabasePath(DB_NAME)
            check(source.exists() && source.length() > 0) { "Database file nahi mili" }

            val salt = randomBytes(SALT_BYTES)
            val keys = deriveKeys(password, salt)
            val snapshot = File(context.cacheDir, SNAPSHOT_FILE)
            val backupDir = File(context.cacheDir, "backups").apply { mkdirs() }
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val output = File(backupDir, "SmartDukaan_backup_$timestamp$BACKUP_EXTENSION")
            return try {
                deleteDbFiles(snapshot)
                val liveTables = snapshotLiveDatabase(context, snapshot, keys.sqlKey)
                val snapshotTables = withSnapshot(snapshot, keys.sqlKey, readOnly = true) { verifyDatabase(it) }
                check(snapshotTables == liveTables) { "Snapshot ke tables live database se match nahi karte" }
                encryptToFile(snapshot, output, keys.aesKey, salt)
                output
            } catch (failure: Exception) {
                output.delete()
                throw failure
            } finally {
                deleteDbFiles(snapshot)
                keys.wipe()
            }
        } finally {
            password.fill('\u0000')
        }
    }

    /** Writes the encrypted backup to the document the user picked (SAF Uri). */
    fun exportToFile(context: Context, uri: Uri, password: CharArray) {
        val backup = export(context, password)
        try {
            val sink = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("Backup file write ke liye open nahi hui")
            sink.use { output ->
                backup.inputStream().use { input -> input.copyTo(output) }
            }
        } finally {
            backup.delete()
        }
    }

    /**
     * Restores the backup the user picked. The live database is replaced only after the file is decrypted,
     * the SQLCipher key is accepted, integrity_check passes and the required tables exist.
     * Restart the app after a successful restore.
     */
    fun restore(context: Context, uri: Uri, password: CharArray) {
        try {
            requirePassword(password)
            val encryptedLive = loadLiveKey != null
            check(!encryptedLive || saveLiveKey != null) { "saveLiveKey set karna zaroori hai" }
            SQLiteDatabase.loadLibs(context.applicationContext)

            val input = File(context.cacheDir, RESTORE_INPUT_FILE)
            val snapshot = File(context.cacheDir, RESTORE_SNAPSHOT_FILE)
            val plain = File(context.cacheDir, RESTORE_PLAIN_FILE)
            restoreInProgress = true
            try {
                deleteDbFiles(snapshot)
                deleteDbFiles(plain)
                copyUriToFile(context, uri, input)
                val header = readHeader(input)
                val keys = deriveKeys(password, header.copyOfRange(SALT_OFFSET, IV_OFFSET))
                try {
                    try {
                        decryptToFile(input, snapshot, keys.aesKey, header)
                    } catch (failure: AEADBadTagException) {
                        throw IOException("Password galat hai ya backup file corrupt hai", failure)
                    }
                    val tables = withSnapshot(snapshot, keys.sqlKey, readOnly = true) { verifyDatabase(it) }
                    check(tables.containsAll(REQUIRED_TABLES)) { "Ye AiDigiShop/SmartDukaan database backup nahi lagta" }
                    if (encryptedLive) {
                        installLiveDatabase(context, snapshot, keys.sqlKey)
                    } else {
                        convertToPlain(snapshot, keys.sqlKey, plain, tables)
                        installLiveDatabase(context, plain, null)
                    }
                } finally {
                    keys.wipe()
                }
            } finally {
                input.delete()
                deleteDbFiles(snapshot)
                deleteDbFiles(plain)
                restoreInProgress = false
            }
        } finally {
            password.fill('\u0000')
        }
    }

    /** Encrypted snapshot of the live database, written with sqlcipher_export. Returns the live table names. */
    private fun snapshotLiveDatabase(context: Context, snapshot: File, sqlKey: ByteArray): Set<String> {
        val live = openLiveDatabase(context, readOnly = false)
        return try {
            checkpointWal(live)
            val tables = readTableNames(live)
            check(tables.containsAll(REQUIRED_TABLES)) { "Live database me zaroori tables nahi mili" }
            val attachKey = String(sqlKey, Charsets.ISO_8859_1)
            exportTo(live, snapshot.path, "KEY '$attachKey'", readUserVersion(live))
            tables
        } finally {
            live.close()
        }
    }

    /** Replaces the live database with [newDb]. Old files stay as ".previous" until everything has succeeded. */
    private fun installLiveDatabase(context: Context, newDb: File, storeKey: ByteArray?) {
        val live = context.getDatabasePath(DB_NAME)
        live.parentFile?.mkdirs()
        val staged = File(live.path + STAGING_SUFFIX)
        val previous = File(live.path + PREVIOUS_SUFFIX)
        deleteDbFiles(staged)
        deleteDbFiles(previous)
        var oldMoved = false
        try {
            newDb.copyTo(staged, overwrite = true)
            moveDbFiles(live, previous)
            oldMoved = true
            check(staged.renameTo(live)) { "Naya database install nahi ho saka" }
            if (storeKey != null) saveLiveKey?.invoke(context, storeKey)
        } catch (failure: Exception) {
            if (oldMoved) {
                deleteDbFiles(live)
                moveDbFiles(previous, live)
            }
            throw failure
        } finally {
            deleteDbFiles(staged)
        }
        deleteDbFiles(previous)
    }

    /** Converts the encrypted snapshot into a plain SQLite file, for apps whose live database is not encrypted. */
    private fun convertToPlain(snapshot: File, sqlKey: ByteArray, plain: File, expectedTables: Set<String>) {
        deleteDbFiles(plain)
        withSnapshot(snapshot, sqlKey, readOnly = false) { db ->
            exportTo(db, plain.path, "KEY ''", readUserVersion(db))
        }
        val plainTables = withPlainFile(plain.path) { verifyDatabase(it) }
        check(plainTables == expectedTables) { "Plain database ke tables backup se match nahi karte" }
    }

    /** Opens the live database with the app's key (byte route, same as the app) or as plain SQLite. */
    private fun openLiveDatabase(context: Context, readOnly: Boolean): SQLiteDatabase {
        val path = context.getDatabasePath(DB_NAME).path
        val flags = if (readOnly) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE
        val key: ByteArray? = loadLiveKey?.invoke(context)
        return try {
            if (key == null) {
                val noKey: String? = null
                SQLiteDatabase.openDatabase(path, noKey, null, flags)
            } else {
                SQLiteDatabase.openDatabase(path, key, null, flags, null, null)
            }
        } finally {
            key?.fill(0)
        }
    }

    /** Opens the encrypted snapshot. The key is converted to a String only here, at the openDatabase call. */
    private fun <T> withSnapshot(file: File, sqlKey: ByteArray, readOnly: Boolean, block: (SQLiteDatabase) -> T): T {
        val flags = if (readOnly) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE
        val db = SQLiteDatabase.openDatabase(file.path, String(sqlKey, Charsets.ISO_8859_1), null, flags)
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    /** Opens an unencrypted SQLite file through SQLCipher with no key. */
    private fun <T> withPlainFile(path: String, block: (SQLiteDatabase) -> T): T {
        val noKey: String? = null
        val db = SQLiteDatabase.openDatabase(path, noKey, null, SQLiteDatabase.OPEN_READONLY)
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    /** sqlcipher_export copies schema and data; user_version is set explicitly so Room migrations stay correct. */
    private fun exportTo(db: SQLiteDatabase, targetPath: String, keyClause: String, userVersion: Int) {
        db.execSQL("ATTACH DATABASE '${quote(targetPath)}' AS backup_target $keyClause")
        try {
            val cursor: Cursor = db.rawQuery("SELECT sqlcipher_export('backup_target')", emptyArray<String>())
            try {
                cursor.moveToFirst()
            } finally {
                cursor.close()
            }
            db.execSQL("PRAGMA backup_target.user_version = $userVersion")
        } finally {
            db.execSQL("DETACH DATABASE backup_target")
        }
    }

    /** Pushes the WAL into the main file. A busy checkpoint is retried a few times before giving up. */
    private fun checkpointWal(db: SQLiteDatabase) {
        repeat(CHECKPOINT_ATTEMPTS) {
            if (!isCheckpointBlocked(db)) return
            Thread.sleep(CHECKPOINT_RETRY_MS)
        }
        throw IOException("Database abhi busy hai; thodi der baad dobara try karein")
    }

    /** PRAGMA wal_checkpoint returns (busy, log, checkpointed). busy = 1 means a reader blocked it. */
    private fun isCheckpointBlocked(db: SQLiteDatabase): Boolean {
        val cursor: Cursor = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", emptyArray<String>())
        return try {
            cursor.moveToFirst() && cursor.getInt(0) != 0
        } finally {
            cursor.close()
        }
    }

    /** PRAGMA integrity_check must return exactly "ok". Then the user table names are returned. */
    private fun verifyDatabase(db: SQLiteDatabase): Set<String> {
        val integrity = readColumn(db, "PRAGMA integrity_check")
        check(integrity == listOf("ok")) { "Database integrity check fail: ${integrity.take(3)}" }
        return readTableNames(db)
    }

    private fun readTableNames(db: SQLiteDatabase): Set<String> =
        readColumn(db, "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").toSet()

    private fun readUserVersion(db: SQLiteDatabase): Int =
        readColumn(db, "PRAGMA user_version").firstOrNull()?.toIntOrNull() ?: 0

    private fun readColumn(db: SQLiteDatabase, sql: String): List<String> {
        val values = mutableListOf<String>()
        val cursor: Cursor = db.rawQuery(sql, emptyArray<String>())
        try {
            while (cursor.moveToNext()) {
                values.add(cursor.getString(0))
            }
        } finally {
            cursor.close()
        }
        return values
    }

    private fun copyUriToFile(context: Context, uri: Uri, target: File) {
        val source = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Selected backup file read nahi ho saki")
        source.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }

    /** Returns the 36-byte header (magic, salt, IV) after checking the magic bytes. */
    private fun readHeader(file: File): ByteArray {
        val header = ByteArray(HEADER_BYTES)
        try {
            DataInputStream(file.inputStream()).use { it.readFully(header) }
        } catch (tooShort: EOFException) {
            throw IOException("Backup file bahut chhoti hai ya corrupt hai", tooShort)
        }
        if (!header.copyOfRange(0, SALT_OFFSET).contentEquals(MAGIC)) {
            throw IOException("Ye SmartDukaan backup file nahi hai")
        }
        return header
    }

    private fun encryptToFile(plain: File, encrypted: File, aesKey: ByteArray, salt: ByteArray) {
        val iv = randomBytes(IV_BYTES)
        val header = MAGIC + salt + iv
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(header)
        plain.inputStream().use { source ->
            encrypted.outputStream().use { sink ->
                sink.write(header)
                val buffer = ByteArray(BUFFER_BYTES)
                var read = source.read(buffer)
                while (read != -1) {
                    val chunk = cipher.update(buffer, 0, read)
                    if (chunk != null) sink.write(chunk)
                    read = source.read(buffer)
                }
                sink.write(cipher.doFinal())
            }
        }
    }

    /** Throws AEADBadTagException when the password is wrong or the file was changed. */
    private fun decryptToFile(encrypted: File, plain: File, aesKey: ByteArray, header: ByteArray) {
        val iv = header.copyOfRange(IV_OFFSET, HEADER_BYTES)
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(header)
        DataInputStream(encrypted.inputStream()).use { source ->
            source.readFully(ByteArray(HEADER_BYTES))
            plain.outputStream().use { sink ->
                val buffer = ByteArray(BUFFER_BYTES)
                var read = source.read(buffer)
                while (read != -1) {
                    val chunk = cipher.update(buffer, 0, read)
                    if (chunk != null) sink.write(chunk)
                    read = source.read(buffer)
                }
                sink.write(cipher.doFinal())
            }
        }
    }

    /**
     * One PBKDF2 run gives the AES key (first 32 bytes) and the SQLCipher passphrase (last 32 bytes,
     * Base64-encoded to plain ASCII). ASCII keeps String(..., ISO-8859-1), UTF-8 and SQLCipher's
     * own conversion identical, so the same key always opens the same database.
     */
    private fun deriveKeys(password: CharArray, salt: ByteArray): DerivedKeys {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_MATERIAL_BYTES * 8)
        return try {
            val material: ByteArray = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
            val keys = DerivedKeys(
                aesKey = material.copyOfRange(0, KEY_BYTES),
                sqlKey = Base64.encode(material.copyOfRange(KEY_BYTES, KEY_MATERIAL_BYTES), Base64.NO_WRAP)
            )
            material.fill(0)
            keys
        } finally {
            spec.clearPassword()
        }
    }

    private class DerivedKeys(val aesKey: ByteArray, val sqlKey: ByteArray) {
        fun wipe() {
            aesKey.fill(0)
            sqlKey.fill(0)
        }
    }

    private fun randomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

    private fun requirePassword(password: CharArray) {
        require(password.size >= MIN_PASSWORD_LENGTH) {
            "Backup password kam az kam $MIN_PASSWORD_LENGTH characters ka ho"
        }
    }

    private fun quote(value: String): String = value.replace("'", "''")

    private fun deleteDbFiles(db: File) {
        for (suffix in DB_SUFFIXES) {
            File(db.path + suffix).delete()
        }
    }

    private fun moveDbFiles(from: File, to: File) {
        for (suffix in DB_SUFFIXES) {
            val source = File(from.path + suffix)
            if (source.exists()) source.renameTo(File(to.path + suffix))
        }
    }
}
