package com.jebil.ukilrtracker.util

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.jebil.ukilrtracker.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

object BackupManager {
    private const val DB_NAME = "indefi-db"
    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private val REQUIRED_TABLES = setOf("profiles", "absences", "trip_evidence")

    suspend fun backupDatabase(context: Context, destinationUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        val tempBackup = File(context.cacheDir, "indefi_backup_temp.db")
        try {
            val db = AppDatabase.getDatabase(context)
            if (tempBackup.exists()) {
                tempBackup.delete()
            }

            val escapedPath = tempBackup.absolutePath.replace("'", "''")
            var snapshotFile: File = tempBackup

            try {
                db.openHelper.writableDatabase.execSQL("VACUUM INTO '$escapedPath'")
                if (!tempBackup.exists() || tempBackup.length() == 0L) {
                    throw IOException("VACUUM INTO produced an empty backup file")
                }
            } catch (_: Exception) {
                if (tempBackup.exists()) tempBackup.delete()
                // PRAGMA wal_checkpoint returns rows, so execute via query() rather than execSQL()
                db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                    it.moveToFirst()
                }
                val dbFile = context.getDatabasePath(DB_NAME)
                if (!dbFile.exists()) {
                    return@withContext Result.failure(IOException("Database file not found"))
                }
                snapshotFile = dbFile
            }

            val outputStream = context.contentResolver.openOutputStream(destinationUri)
                ?: return@withContext Result.failure(IOException("Unable to open destination file for writing"))

            outputStream.use { output ->
                snapshotFile.inputStream().use { input ->
                    input.copyTo(output)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            if (tempBackup.exists()) {
                tempBackup.delete()
            }
        }
    }

    suspend fun restoreDatabase(context: Context, sourceUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        val stagingFile = File(context.cacheDir, "indefi_restore_staging.db")
        val rollbackFile = File(context.cacheDir, "indefi_restore_rollback.db")

        try {
            val inputStream = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext Result.failure(IOException("Unable to open selected backup file"))

            inputStream.use { input ->
                FileOutputStream(stagingFile).use { output ->
                    input.copyTo(output)
                }
            }

            validateBackupFile(stagingFile)

            val dbFile = context.getDatabasePath(DB_NAME)
            dbFile.parentFile?.mkdirs()

            if (dbFile.exists()) {
                runCatching {
                    val db = AppDatabase.getDatabase(context)
                    db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                        it.moveToFirst()
                    }
                }
                AppDatabase.closeDatabase()
                if (dbFile.exists()) {
                    dbFile.copyTo(rollbackFile, overwrite = true)
                }
            } else {
                AppDatabase.closeDatabase()
            }

            try {
                File(dbFile.path + "-wal").delete()
                File(dbFile.path + "-shm").delete()
                stagingFile.copyTo(dbFile, overwrite = true)
            } catch (swapError: Exception) {
                if (rollbackFile.exists()) {
                    runCatching { rollbackFile.copyTo(dbFile, overwrite = true) }
                }
                throw swapError
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            if (stagingFile.exists()) stagingFile.delete()
            if (rollbackFile.exists()) rollbackFile.delete()
        }
    }

    private fun validateBackupFile(file: File) {
        if (!file.exists() || file.length() < 100L) {
            throw IllegalArgumentException("Selected file is empty or not a valid SQLite backup.")
        }

        val header = ByteArray(SQLITE_HEADER.size)
        file.inputStream().use { input ->
            val bytesRead = input.read(header)
            if (bytesRead != SQLITE_HEADER.size || !header.contentEquals(SQLITE_HEADER)) {
                throw IllegalArgumentException("Selected file is not a valid SQLite database.")
            }
        }

        val validationDb = try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        } catch (e: Exception) {
            throw IllegalArgumentException("Unable to open backup database: ${e.message}", e)
        }

        try {
            validationDb.rawQuery("PRAGMA quick_check", null).use { cursor ->
                if (!cursor.moveToFirst() || !cursor.getString(0).equals("ok", ignoreCase = true)) {
                    throw IllegalArgumentException("Backup database failed integrity check.")
                }
            }

            val tables = mutableSetOf<String>()
            validationDb.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table'",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    tables.add(cursor.getString(0))
                }
            }

            if (!tables.containsAll(REQUIRED_TABLES)) {
                val missing = (REQUIRED_TABLES - tables).sorted().joinToString(", ")
                throw IllegalArgumentException("Backup is not a compatible Indefi database (missing tables: $missing).")
            }

            validationDb.rawQuery("PRAGMA user_version", null).use { cursor ->
                val version = if (cursor.moveToFirst()) cursor.getInt(0) else 0
                if (version < 12 || version > AppDatabase.DATABASE_VERSION) {
                    throw IllegalArgumentException(
                        "Unsupported backup schema version ($version). Expected 12..${AppDatabase.DATABASE_VERSION}."
                    )
                }
            }
        } finally {
            validationDb.close()
        }
    }
}
