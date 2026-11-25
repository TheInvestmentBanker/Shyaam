package com.example.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.dao.AssistanceRecordDao
import com.example.data.local.dao.AssistanceRequestDao
import com.example.data.local.dao.AuditEventDao
import com.example.data.local.dao.ContactConsentDao
import com.example.data.local.dao.ContactRequestDao
import com.example.data.local.dao.NotificationDao
import com.example.data.local.dao.UserDao
import com.example.data.local.dao.UserReportDao
import com.example.data.local.entities.AssistanceRecordEntity
import com.example.data.local.entities.AssistanceRequestEntity
import com.example.data.local.entities.AuditEventEntity
import com.example.data.local.entities.ContactConsentEntity
import com.example.data.local.entities.ContactRequestEntity
import com.example.data.local.entities.NotificationEntity
import com.example.data.local.entities.UserEntity
import com.example.data.local.entities.UserReportEntity

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        UserEntity::class,
        AssistanceRequestEntity::class,
        ContactRequestEntity::class,
        ContactConsentEntity::class,
        AssistanceRecordEntity::class,
        NotificationEntity::class,
        UserReportEntity::class,
        AuditEventEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun assistanceRequestDao(): AssistanceRequestDao
    abstract fun contactRequestDao(): ContactRequestDao
    abstract fun contactConsentDao(): ContactConsentDao
    abstract fun assistanceRecordDao(): AssistanceRecordDao
    abstract fun notificationDao(): NotificationDao
    abstract fun userReportDao(): UserReportDao
    abstract fun auditEventDao(): AuditEventDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN amountConfirmedSoFar REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN publicVisibility TEXT NOT NULL DEFAULT 'FIRST_NAME_ONLY'")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN urgencyTier TEXT NOT NULL DEFAULT 'NORMAL'")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN urgencyScore REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN boostUsed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN boostActive INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN boostActiveUntil INTEGER")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN imageCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN moderationStatus TEXT NOT NULL DEFAULT 'PENDING_REVIEW'")
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN moderationNote TEXT")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "shyaam_database.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
