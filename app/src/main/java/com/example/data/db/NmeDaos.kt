package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerAccountDao {
    @Query("SELECT * FROM customer_accounts ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<CustomerAccountEntity>>

    @Query("SELECT * FROM customer_accounts ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<CustomerAccountEntity>

    @Query("SELECT * FROM customer_accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CustomerAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(account: CustomerAccountEntity): Long

    @Update
    suspend fun update(account: CustomerAccountEntity)

    @Delete
    suspend fun delete(account: CustomerAccountEntity)

    @Query("DELETE FROM customer_accounts WHERE isDemo = 1")
    suspend fun deleteDemo()

    @Query("DELETE FROM customer_accounts")
    suspend fun deleteAll()
}

@Dao
interface InventoryDao {
    @Query("SELECT * FROM inventory_items ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<InventoryItemEntity>>

    @Query("SELECT * FROM inventory_items ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<InventoryItemEntity>

    @Query("SELECT * FROM inventory_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): InventoryItemEntity?

    @Query("SELECT * FROM inventory_items WHERE barcode = :barcode AND barcode != '' LIMIT 1")
    suspend fun getByBarcode(barcode: String): InventoryItemEntity?

    @Query("SELECT * FROM inventory_items WHERE partNumber = :partNumber AND partNumber != '' LIMIT 1")
    suspend fun getByPartNumber(partNumber: String): InventoryItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: InventoryItemEntity): Long

    @Update
    suspend fun update(item: InventoryItemEntity)

    @Delete
    suspend fun delete(item: InventoryItemEntity)

    @Query("DELETE FROM inventory_items WHERE isDemo = 1")
    suspend fun deleteDemoItems()

    @Query("DELETE FROM inventory_items")
    suspend fun deleteAll()
}

@Dao
interface StockMovementDao {
    @Query("SELECT * FROM stock_movements ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements WHERE itemId = :itemId ORDER BY timestampMillis DESC")
    fun observeByItem(itemId: Long): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements ORDER BY timestampMillis DESC")
    suspend fun getAll(): List<StockMovementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(movement: StockMovementEntity): Long

    @Query("DELETE FROM stock_movements WHERE isDemo = 1")
    suspend fun deleteDemo()

    @Query("DELETE FROM stock_movements")
    suspend fun deleteAll()
}

@Dao
interface JobInvoiceDao {
    @Query("SELECT * FROM job_invoices ORDER BY createdAtMillis DESC")
    fun observeAllInvoices(): Flow<List<JobInvoiceEntity>>

    @Query("SELECT * FROM job_invoices ORDER BY createdAtMillis DESC")
    suspend fun getAllInvoices(): List<JobInvoiceEntity>

    @Query("SELECT * FROM job_invoices WHERE id = :id LIMIT 1")
    suspend fun getInvoiceById(id: Long): JobInvoiceEntity?

    @Query("SELECT * FROM job_invoices WHERE LOWER(invoiceNumber) = LOWER(:invoiceNumber) LIMIT 1")
    suspend fun getInvoiceByNumber(invoiceNumber: String): JobInvoiceEntity?

    @Query("SELECT * FROM job_invoices WHERE LOWER(jobNumber) = LOWER(:jobNumber) LIMIT 1")
    suspend fun getInvoiceByJobNumber(jobNumber: String): JobInvoiceEntity?

    @Query("SELECT * FROM job_invoices WHERE customerAccountId = :accountId ORDER BY createdAtMillis DESC")
    suspend fun getInvoicesForAccount(accountId: Long): List<JobInvoiceEntity>

    @Query("SELECT COUNT(*) FROM job_invoices WHERE customerAccountId = :accountId")
    suspend fun countInvoicesForAccount(accountId: Long): Int

    @Query("UPDATE job_invoices SET customerAccountId = :accountId WHERE id IN (:invoiceIds) AND (customerAccountId IS NULL OR customerAccountId != :accountId)")
    suspend fun linkInvoicesToAccountBatch(accountId: Long, invoiceIds: List<Long>): Int

    @Query("UPDATE job_invoices SET customerAccountId = NULL WHERE customerAccountId = :accountId")
    suspend fun unlinkAllInvoicesForAccount(accountId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInvoice(invoice: JobInvoiceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInvoices(invoices: List<JobInvoiceEntity>)

    @Update
    suspend fun updateInvoice(invoice: JobInvoiceEntity)

    @Delete
    suspend fun deleteInvoice(invoice: JobInvoiceEntity)

    @Query("DELETE FROM job_invoices WHERE isDemo = 1")
    suspend fun deleteDemoInvoices()

    @Query("DELETE FROM job_invoices")
    suspend fun deleteAllInvoices()

    // Line items
    @Query("SELECT * FROM invoice_line_items ORDER BY id ASC")
    fun observeAllLineItems(): Flow<List<InvoiceLineItemEntity>>

    @Query("SELECT * FROM invoice_line_items ORDER BY id ASC")
    suspend fun getAllLineItems(): List<InvoiceLineItemEntity>

    @Query("SELECT * FROM invoice_line_items WHERE invoiceId = :invoiceId ORDER BY id ASC")
    fun observeLineItemsForInvoice(invoiceId: Long): Flow<List<InvoiceLineItemEntity>>

    @Query("SELECT * FROM invoice_line_items WHERE invoiceId = :invoiceId ORDER BY id ASC")
    suspend fun getLineItemsForInvoice(invoiceId: Long): List<InvoiceLineItemEntity>

    @Query(
        """
        SELECT li.* FROM invoice_line_items li
        INNER JOIN job_invoices inv ON li.invoiceId = inv.id
        WHERE li.inventoryItemId = :inventoryItemId
          AND inv.invoiceState = 'DRAFT'
          AND inv.jobStatus != 'COMPLETED'
          AND inv.amountPaidCents = 0
        """
    )
    suspend fun getDraftLineItemsForInventoryItem(inventoryItemId: Long): List<InvoiceLineItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLineItem(line: InvoiceLineItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLineItems(lines: List<InvoiceLineItemEntity>)

    @Update
    suspend fun updateLineItem(line: InvoiceLineItemEntity)

    @Delete
    suspend fun deleteLineItem(line: InvoiceLineItemEntity)

    @Query("DELETE FROM invoice_line_items")
    suspend fun deleteAllLineItems()
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM payments ORDER BY paymentDateMillis DESC")
    fun observeAllPayments(): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments ORDER BY paymentDateMillis DESC")
    suspend fun getAllPayments(): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE invoiceId = :invoiceId ORDER BY paymentDateMillis DESC")
    suspend fun getPaymentsForInvoice(invoiceId: Long): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE transactionId = :txId LIMIT 1")
    suspend fun getByTransactionId(txId: String): PaymentEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPayment(payment: PaymentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayments(payments: List<PaymentEntity>)

    @Update
    suspend fun updatePayment(payment: PaymentEntity)

    @Query("DELETE FROM payments WHERE isDemo = 1")
    suspend fun deleteDemoPayments()

    @Query("DELETE FROM payments")
    suspend fun deleteAllPayments()
}

@Dao
interface SupplierReceiptDao {
    @Query("SELECT * FROM supplier_receipts ORDER BY createdAtMillis DESC")
    fun observeAllReceipts(): Flow<List<SupplierReceiptEntity>>

    @Query("SELECT * FROM supplier_receipts ORDER BY createdAtMillis DESC")
    suspend fun getAllReceipts(): List<SupplierReceiptEntity>

    @Query("SELECT * FROM supplier_receipts WHERE id = :id LIMIT 1")
    suspend fun getReceiptById(id: Long): SupplierReceiptEntity?

    @Query("SELECT * FROM supplier_receipts WHERE importHash = :hash AND importHash != '' AND status = 'POSTED' LIMIT 1")
    suspend fun findPostedByHash(hash: String): SupplierReceiptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReceipt(receipt: SupplierReceiptEntity): Long

    @Update
    suspend fun updateReceipt(receipt: SupplierReceiptEntity)

    @Delete
    suspend fun deleteReceipt(receipt: SupplierReceiptEntity)

    @Query("DELETE FROM supplier_receipts WHERE isDemo = 1")
    suspend fun deleteDemoReceipts()

    @Query("DELETE FROM supplier_receipts")
    suspend fun deleteAllReceipts()

    // Receipt lines
    @Query("SELECT * FROM supplier_receipt_lines ORDER BY id ASC")
    fun observeAllLines(): Flow<List<SupplierReceiptLineEntity>>

    @Query("SELECT * FROM supplier_receipt_lines ORDER BY id ASC")
    suspend fun getAllLines(): List<SupplierReceiptLineEntity>

    @Query("SELECT * FROM supplier_receipt_lines WHERE receiptId = :receiptId ORDER BY id ASC")
    suspend fun getLinesForReceipt(receiptId: Long): List<SupplierReceiptLineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLine(line: SupplierReceiptLineEntity): Long

    @Update
    suspend fun updateLine(line: SupplierReceiptLineEntity)

    @Delete
    suspend fun deleteLine(line: SupplierReceiptLineEntity)

    @Query("DELETE FROM supplier_receipt_lines WHERE receiptId = :receiptId")
    suspend fun deleteLinesForReceipt(receiptId: Long)

    @Query("DELETE FROM supplier_receipt_lines")
    suspend fun deleteAllLines()
}

@Dao
interface OperatingExpenseDao {
    @Query("SELECT * FROM operating_expenses ORDER BY expenseDateMillis DESC")
    fun observeAllExpenses(): Flow<List<OperatingExpenseEntity>>

    @Query("SELECT * FROM operating_expenses ORDER BY expenseDateMillis DESC")
    suspend fun getAllExpenses(): List<OperatingExpenseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpense(expense: OperatingExpenseEntity): Long

    @Delete
    suspend fun deleteExpense(expense: OperatingExpenseEntity)

    @Query("DELETE FROM operating_expenses WHERE isDemo = 1")
    suspend fun deleteDemoExpenses()

    @Query("DELETE FROM operating_expenses")
    suspend fun deleteAllExpenses()
}
