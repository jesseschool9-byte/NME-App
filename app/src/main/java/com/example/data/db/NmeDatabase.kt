package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CustomerAccountEntity::class,
        InventoryItemEntity::class,
        StockMovementEntity::class,
        JobInvoiceEntity::class,
        InvoiceLineItemEntity::class,
        PaymentEntity::class,
        SupplierReceiptEntity::class,
        SupplierReceiptLineEntity::class,
        OperatingExpenseEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class NmeDatabase : RoomDatabase() {
    abstract fun customerAccountDao(): CustomerAccountDao
    abstract fun inventoryDao(): InventoryDao
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun jobInvoiceDao(): JobInvoiceDao
    abstract fun paymentDao(): PaymentDao
    abstract fun supplierReceiptDao(): SupplierReceiptDao
    abstract fun operatingExpenseDao(): OperatingExpenseDao

    companion object {
        @Volatile
        private var INSTANCE: NmeDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_accounts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `phone` TEXT NOT NULL,
                        `address` TEXT NOT NULL,
                        `taxProfile` TEXT NOT NULL,
                        `customTaxRateBps` INTEGER,
                        `exemptionCertRef` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `isDemo` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_accounts_name` ON `customer_accounts` (`name`)")
                db.execSQL("ALTER TABLE `job_invoices` ADD COLUMN `customerAccountId` INTEGER")
                db.execSQL("ALTER TABLE `job_invoices` ADD COLUMN `taxProfileType` TEXT NOT NULL DEFAULT 'STANDARD'")
                db.execSQL("ALTER TABLE `job_invoices` ADD COLUMN `taxProfileLabel` TEXT NOT NULL DEFAULT 'Standard Tax'")
                db.execSQL("ALTER TABLE `job_invoices` ADD COLUMN `taxExemptionCertRef` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `job_invoices` ADD COLUMN `equipmentItemsJson` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_job_invoices_customerAccountId_createdAtMillis` ON `job_invoices` (`customerAccountId`, `createdAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_job_invoices_createdAtMillis` ON `job_invoices` (`createdAtMillis`)"
                )
            }
        }

        fun getInstance(context: Context): NmeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NmeDatabase::class.java,
                    "nme_shop_database.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
