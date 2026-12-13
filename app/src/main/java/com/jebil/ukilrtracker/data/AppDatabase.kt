package com.jebil.ukilrtracker.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.jebil.ukilrtracker.data.dao.*
import com.jebil.ukilrtracker.data.entity.*

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Profile::class, Absence::class, TripEvidence::class],
    version = AppDatabase.DATABASE_VERSION,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun absenceDao(): AbsenceDao
    abstract fun tripEvidenceDao(): TripEvidenceDao

    companion object {
        const val DATABASE_VERSION = 14

        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trip_evidence ADD COLUMN imagePath TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trip_evidence ADD COLUMN purpose TEXT DEFAULT NULL")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            val current = INSTANCE
            if (current != null && current.isOpen) {
                return current
            }
            return synchronized(this) {
                val instance = INSTANCE
                if (instance != null && instance.isOpen) {
                    instance
                } else {
                    val newInstance = Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "indefi-db"
                    )
                    .addMigrations(MIGRATION_12_13, MIGRATION_13_14)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    INSTANCE = newInstance
                    newInstance
                }
            }
        }

        @Synchronized
        fun closeDatabase() {
            INSTANCE?.let { db ->
                if (db.isOpen) {
                    db.close()
                }
            }
            INSTANCE = null
        }
    }
}
