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
    version = 6,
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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN moderatedAt INTEGER")
                db.execSQL("ALTER TABLE contact_requests ADD COLUMN institutionName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contact_requests ADD COLUMN beneficiaryPublicLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contact_requests ADD COLUMN category TEXT NOT NULL DEFAULT 'OTHER'")
                db.execSQL("ALTER TABLE assistance_records ADD COLUMN institutionName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE assistance_records ADD COLUMN beneficiaryPublicLabel TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contact_requests ADD COLUMN availableChannelsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contact_consents ADD COLUMN assistanceRequestId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contact_consents ADD COLUMN helperId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contact_consents ADD COLUMN sharedWhatsappNumber TEXT")
                db.execSQL("ALTER TABLE contact_consents ADD COLUMN sharedWhatsappUrl TEXT")
                db.execSQL("ALTER TABLE contact_consents ADD COLUMN sharedEmail TEXT")
                db.execSQL("ALTER TABLE contact_consents ADD COLUMN sharedInstagramUrl TEXT")
                db.execSQL("ALTER TABLE contact_consents ADD COLUMN sharedFacebookUrl TEXT")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assistance_requests ADD COLUMN helperBillVisibility INTEGER NOT NULL DEFAULT 0")
                // Deduplicate any legacy synthetic/UUID rows sharing the same contactRequestId, keeping authoritative UUIDs first
                db.execSQL(
                    """
                    DELETE FROM contact_consents
                    WHERE rowid NOT IN (
                        SELECT rowid FROM (
                            SELECT rowid, contactRequestId,
                                   CASE WHEN id LIKE 'consent-%' THEN 1 ELSE 0 END AS is_synthetic
                            FROM contact_consents
                        ) ranked
                        WHERE rowid = (
                            SELECT r2.rowid FROM (
                                SELECT rowid, contactRequestId,
                                       CASE WHEN id LIKE 'consent-%' THEN 1 ELSE 0 END AS is_synthetic,
                                       grantedAt
                                FROM contact_consents
                            ) r2
                            WHERE r2.contactRequestId = ranked.contactRequestId
                            ORDER BY r2.is_synthetic ASC, r2.grantedAt DESC, r2.rowid DESC
                            LIMIT 1
                        )
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_contact_consents_contactRequestId ON contact_consents (contactRequestId)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "shyaam_database.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigration(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
