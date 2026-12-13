package com.jebil.ukilrtracker.util

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.jebil.ukilrtracker.data.AppDatabase
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.VisaType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class BackupManagerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppDatabase.closeDatabase()
        context.deleteDatabase("indefi-db")
    }

    @After
    fun tearDown() {
        AppDatabase.closeDatabase()
        context.deleteDatabase("indefi-db")
    }

    @Test
    fun `restoreDatabase rejects non-SQLite file without corrupting live database`(): Unit = runBlocking {
        val db = AppDatabase.getDatabase(context)
        db.profileDao().insertProfile(Profile(name = "Existing User", dateOfArrival = LocalDate.of(2022, 1, 1)))

        val badFile = File(context.cacheDir, "not_a_db.txt").apply {
            writeText("This is just plain text, not an SQLite backup.")
        }

        val result = BackupManager.restoreDatabase(context, Uri.fromFile(badFile))
        assertTrue(result.isFailure)

        val profiles = AppDatabase.getDatabase(context).profileDao().getAllProfiles().first()
        assertEquals(1, profiles.size)
        assertEquals("Existing User", profiles.first().name)
        badFile.delete()
    }

    @Test
    fun `restoreDatabase rejects SQLite database missing required Indefi tables`(): Unit = runBlocking {
        val db = AppDatabase.getDatabase(context)
        db.profileDao().insertProfile(Profile(name = "Existing User", dateOfArrival = LocalDate.of(2022, 1, 1)))

        val incompatibleDb = File(context.cacheDir, "other_app.db")
        if (incompatibleDb.exists()) incompatibleDb.delete()

        SQLiteDatabase.openOrCreateDatabase(incompatibleDb, null).use { sqlite ->
            sqlite.execSQL("CREATE TABLE unrelated (id INTEGER PRIMARY KEY, label TEXT)")
            sqlite.execSQL("INSERT INTO unrelated (label) VALUES ('hello')")
        }

        val result = BackupManager.restoreDatabase(context, Uri.fromFile(incompatibleDb))
        assertTrue(result.isFailure)

        val profiles = AppDatabase.getDatabase(context).profileDao().getAllProfiles().first()
        assertEquals(1, profiles.size)
        assertEquals("Existing User", profiles.first().name)
        incompatibleDb.delete()
    }

    @Test
    fun `backupDatabase keeps database open and restoreDatabase round-trips profiles`(): Unit = runBlocking {
        val db = AppDatabase.getDatabase(context)
        db.profileDao().insertProfile(
            Profile(
                name = "Alice Backup",
                dateOfArrival = LocalDate.of(2021, 3, 15),
                visaType = VisaType.SKILLED_WORKER
            )
        )

        val backupFile = File(context.cacheDir, "roundtrip_backup.db")
        if (backupFile.exists()) backupFile.delete()

        val backupResult = BackupManager.backupDatabase(context, Uri.fromFile(backupFile))
        assertTrue("Backup failed: ${backupResult.exceptionOrNull()}", backupResult.isSuccess)
        assertTrue(backupFile.exists() && backupFile.length() > 100L)

        // Verify live database stays open & writable immediately after backup
        db.profileDao().insertProfile(
            Profile(name = "Post Backup User", dateOfArrival = LocalDate.of(2024, 1, 1))
        )
        assertEquals(2, db.profileDao().getAllProfiles().first().size)

        // Restore should roll state back to the single snapshot profile
        val restoreResult = BackupManager.restoreDatabase(context, Uri.fromFile(backupFile))
        assertTrue("Restore failed: ${restoreResult.exceptionOrNull()}", restoreResult.isSuccess)

        val restoredProfiles = AppDatabase.getDatabase(context).profileDao().getAllProfiles().first()
        assertEquals(1, restoredProfiles.size)
        assertEquals("Alice Backup", restoredProfiles.first().name)
        assertEquals(VisaType.SKILLED_WORKER, restoredProfiles.first().visaType)
        backupFile.delete()
    }
}
