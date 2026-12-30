package com.example.data.repo

import androidx.room.withTransaction
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceEquipmentUnit
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.LineType
import com.example.data.db.NmeDatabase
import com.example.data.db.withEquipmentUnits
import com.example.data.db.OperatingExpenseEntity
import com.example.data.db.PaymentEntity
import com.example.data.db.PaymentMethod
import com.example.data.db.ReceiptLineDestination
import com.example.data.db.StockMovementEntity
import com.example.data.db.SupplierReceiptEntity
import com.example.data.db.SupplierReceiptLineEntity
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.domain.PnlCalculator
import com.example.domain.PricingEngine
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.util.UUID

data class StockShortage(
    val lineId: Long,
    val itemId: Long,
    val itemName: String,
    val requestedQty: Int,
    val availableQty: Int
)

sealed interface FinalizeInvoiceResult {
    data object Success : FinalizeInvoiceResult
    data object AlreadyFinalized : FinalizeInvoiceResult
    data class InsufficientStock(val shortages: List<StockShortage>) : FinalizeInvoiceResult
    data class Error(val message: String) : FinalizeInvoiceResult
}

enum class InsufficientStockResolution {
    ALLOW_BACKORDER,
    CONVERT_TO_DIRECT_JOB
}

sealed interface PostReceiptResult {
    data class Success(val stockLinesPosted: Int, val directJobLinesPosted: Int) : PostReceiptResult
    data class DuplicateDetected(val existingReceiptRef: String) : PostReceiptResult
    data class Error(val message: String) : PostReceiptResult
}

class ShopRepository(
    val db: NmeDatabase,
    val settingsStore: SettingsStore
) {
    val settingsFlow: Flow<ShopSettings> = settingsStore.settingsFlow
    val customerAccountsFlow: Flow<List<CustomerAccountEntity>> = db.customerAccountDao().observeAll()
    val inventoryFlow: Flow<List<InventoryItemEntity>> = db.inventoryDao().observeAll()
    val stockMovementsFlow: Flow<List<StockMovementEntity>> = db.stockMovementDao().observeAll()
    val invoicesFlow: Flow<List<JobInvoiceEntity>> = db.jobInvoiceDao().observeAllInvoices()
    val allLineItemsFlow: Flow<List<InvoiceLineItemEntity>> = db.jobInvoiceDao().observeAllLineItems()
    val paymentsFlow: Flow<List<PaymentEntity>> = db.paymentDao().observeAllPayments()
    val supplierReceiptsFlow: Flow<List<SupplierReceiptEntity>> = db.supplierReceiptDao().observeAllReceipts()
    val supplierReceiptLinesFlow: Flow<List<SupplierReceiptLineEntity>> = db.supplierReceiptDao().observeAllLines()
    val expensesFlow: Flow<List<OperatingExpenseEntity>> = db.operatingExpenseDao().observeAllExpenses()

    suspend fun ensureInitialDemoSeeded() {
        val settings = settingsStore.currentSettings()
        val isDbEmpty = db.inventoryDao().getAll().isEmpty() && db.jobInvoiceDao().getAllInvoices().isEmpty()
        if (!settings.demoSeededOnce && isDbEmpty) {
            DemoDataSeeder.seedDemoRecords(db)
            settingsStore.saveSettings(
                settings.copy(
                    isDemoMode = true,
                    demoSeededOnce = true,
                    demoConfigVersion = SettingsStore.CURRENT_DEMO_CONFIG_VERSION
                )
            )
        } else if (settings.isDemoMode && settings.demoConfigVersion < SettingsStore.CURRENT_DEMO_CONFIG_VERSION) {
            // Seamlessly refresh untouched demo data to Tehama County 8.5%, Ag 3.5%, and Tiered Markup
            clearDemoDataInternal()
            DemoDataSeeder.seedDemoRecords(db)
            settingsStore.saveSettings(
                settings.copy(
                    pricingMode = com.example.domain.PricingMode.TIERED_MARKUP,
                    roundingStrategy = com.example.domain.RoundingStrategy.EXACT_CENTS,
                    defaultSalesTaxBps = 850,
                    defaultAgTaxBps = 350,
                    taxPartsByDefault = true,
                    taxLaborByDefault = false,
                    taxFeesByDefault = true,
                    isDemoMode = true,
                    demoSeededOnce = true,
                    demoConfigVersion = SettingsStore.CURRENT_DEMO_CONFIG_VERSION
                )
            )
        }
    }

    private suspend fun clearDemoDataInternal() {
        db.withTransaction {
            db.paymentDao().deleteDemoPayments()
            db.jobInvoiceDao().deleteDemoInvoices()
            db.supplierReceiptDao().deleteDemoReceipts()
            db.stockMovementDao().deleteDemo()
            db.inventoryDao().deleteDemoItems()
            db.operatingExpenseDao().deleteDemoExpenses()
            db.customerAccountDao().deleteDemo()
        }
    }

    suspend fun clearDemoDataAndGoLive() {
        clearDemoDataInternal()
        val current = settingsStore.currentSettings()
        settingsStore.saveSettings(
            current.copy(
                isDemoMode = false,
                demoConfigVersion = SettingsStore.CURRENT_DEMO_CONFIG_VERSION,
                businessPhone = if (current.businessPhone.contains("(Demo)")) "" else current.businessPhone,
                businessEmail = if (current.businessEmail.contains("demo")) "" else current.businessEmail,
                businessAddress = if (current.businessAddress.contains("(Demo)")) "" else current.businessAddress
            )
        )
    }

    suspend fun reloadDemoData() {
        clearDemoDataInternal()
        DemoDataSeeder.seedDemoRecords(db)
        val current = settingsStore.currentSettings()
        settingsStore.saveSettings(
            current.copy(
                isDemoMode = true,
                demoSeededOnce = true,
                demoConfigVersion = SettingsStore.CURRENT_DEMO_CONFIG_VERSION
            )
        )
    }

    // region Customer Account Operations

    suspend fun saveCustomerAccount(account: CustomerAccountEntity): Result<Long> {
        if (account.name.isBlank()) {
            return Result.failure(IllegalArgumentException("Customer account name is required."))
        }
        val customRate = account.customTaxRateBps
        if (customRate != null && customRate !in 0..5000) {
            return Result.failure(IllegalArgumentException("Custom tax rate must be between 0% and 50%."))
        }
        val id = db.customerAccountDao().insert(
            account.copy(
                name = account.name.trim(),
                phone = account.phone.trim(),
                address = account.address.trim(),
                exemptionCertRef = account.exemptionCertRef.trim(),
                notes = account.notes.trim()
            )
        )
        return Result.success(id)
    }

    suspend fun deleteCustomerAccount(account: CustomerAccountEntity) {
        db.withTransaction {
            db.jobInvoiceDao().unlinkAllInvoicesForAccount(account.id)
            db.customerAccountDao().delete(account)
        }
    }

    /**
     * Attaches one or more existing invoices to a saved Customer Account in SQLite-safe batches
     * without modifying locked financial totals or tax snapshots.
     */
    suspend fun linkInvoicesToAccount(accountId: Long, invoiceIds: List<Long>): Result<Int> {
        val uniqueIds = invoiceIds.distinct()
        if (uniqueIds.isEmpty()) return Result.success(0)
        return db.withTransaction {
            db.customerAccountDao().getById(accountId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Customer account not found."))
            var linkedCount = 0
            // Chunk well below SQLite's 999 bind-parameter limit so linking hundreds/thousands of invoices never fails
            for (chunk in uniqueIds.chunked(400)) {
                linkedCount += db.jobInvoiceDao().linkInvoicesToAccountBatch(accountId, chunk)
            }
            Result.success(linkedCount)
        }
    }

    /**
     * Detaches an invoice from its Customer Account while keeping all saved customer details
     * and financial history intact on the invoice.
     */
    suspend fun unlinkInvoiceFromAccount(invoiceId: Long): Result<Unit> {
        return db.withTransaction {
            val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Invoice not found."))
            if (invoice.customerAccountId != null) {
                db.jobInvoiceDao().updateInvoice(invoice.copy(customerAccountId = null))
            }
            Result.success(Unit)
        }
    }

    /**
     * Records a previous / historical customer invoice directly attached to a Customer Account
     * (e.g., paper invoices or pre-app customer balances) so accounts always carry their invoice history.
     *
     * Uses the historical invoice date for createdAtMillis/finalizedAtMillis and any initial payment,
     * and stores a single non-taxable summary line for the entered total so subsequent payments
     * never alter the historical invoice total.
     */
    suspend fun createPreviousAccountInvoice(
        accountId: Long,
        customInvoiceNumber: String = "",
        invoiceDateMillis: Long = System.currentTimeMillis(),
        description: String,
        equipmentSummary: String = "",
        totalCents: Long,
        amountPaidCents: Long = totalCents,
        paymentMethod: PaymentMethod = PaymentMethod.CASH,
        notes: String = ""
    ): Result<Long> {
        if (totalCents <= 0L) {
            return Result.failure(IllegalArgumentException("Enter an invoice total greater than $0.00."))
        }
        val cleanedDescription = description.trim()
        if (cleanedDescription.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter an equipment or service description."))
        }
        if (amountPaidCents < 0L || amountPaidCents > totalCents) {
            return Result.failure(IllegalArgumentException("Amount paid must be between $0.00 and the invoice total."))
        }

        val account = db.customerAccountDao().getById(accountId)
            ?: return Result.failure(IllegalArgumentException("Customer account not found."))

        val trimmedCustomInv = customInvoiceNumber.trim()
        if (trimmedCustomInv.isNotEmpty()) {
            val existingDup = db.jobInvoiceDao().getInvoiceByNumber(trimmedCustomInv)
            if (existingDup != null) {
                return Result.failure(
                    IllegalStateException("Invoice number \"$trimmedCustomInv\" already exists.")
                )
            }
        }

        val settings = settingsStore.currentSettings()
        val taxProfile = runCatching { CustomerTaxProfile.valueOf(account.taxProfile) }
            .getOrDefault(CustomerTaxProfile.STANDARD)
        val resolvedTaxRateBps = settings.resolveAccountTaxRateBps(account)
        val resolvedTaxLabel = settings.resolveTaxProfileLabel(taxProfile)

        var allocated = settingsStore.allocateNextJobAndInvoiceNumbers()
        while (
            db.jobInvoiceDao().getInvoiceByJobNumber(allocated.first) != null ||
            (trimmedCustomInv.isEmpty() && db.jobInvoiceDao().getInvoiceByNumber(allocated.second) != null)
        ) {
            allocated = settingsStore.allocateNextJobAndInvoiceNumbers()
        }
        val jobNum = allocated.first
        val finalInvoiceNumber = trimmedCustomInv.ifBlank { allocated.second }

        val equipName = equipmentSummary.trim().ifBlank { cleanedDescription }
        val unit = InvoiceEquipmentUnit(
            makeModel = equipName,
            serialNumber = "",
            workToBeDone = cleanedDescription,
            isCompleted = true
        )
        val internalNoteText = buildString {
            append("Previous customer invoice recorded on account ${account.name}.")
            if (notes.trim().isNotBlank()) {
                append(" ")
                append(notes.trim())
            }
        }

        return db.withTransaction {
            val baseInvoice = JobInvoiceEntity(
                jobNumber = jobNum,
                invoiceNumber = finalInvoiceNumber,
                customerAccountId = account.id,
                customerName = account.name,
                customerPhone = account.phone,
                customerAddress = account.address,
                equipmentMakeModel = equipName,
                serialNumber = "",
                requestedWork = cleanedDescription,
                repairDescription = cleanedDescription,
                internalNotes = internalNoteText,
                jobStatus = "COMPLETED",
                invoiceState = "FINALIZED",
                paymentStatus = "UNPAID",
                taxProfileType = taxProfile.name,
                taxProfileLabel = resolvedTaxLabel,
                taxExemptionCertRef = if (taxProfile != CustomerTaxProfile.STANDARD) account.exemptionCertRef else "",
                taxRateBps = resolvedTaxRateBps,
                createdAtMillis = invoiceDateMillis,
                finalizedAtMillis = invoiceDateMillis,
                finalizeTransactionId = "PREV-${UUID.randomUUID()}"
            ).withEquipmentUnits(listOf(unit))

            val invoiceId = db.jobInvoiceDao().insertInvoice(baseInvoice)
            db.jobInvoiceDao().insertLineItem(
                InvoiceLineItemEntity(
                    invoiceId = invoiceId,
                    lineType = LineType.FEE.name,
                    description = cleanedDescription,
                    quantity = 1,
                    unitPriceCents = totalCents,
                    unitCostSnapshotCents = 0L,
                    isTaxable = false,
                    stockDeducted = false
                )
            )

            if (amountPaidCents > 0L) {
                db.paymentDao().insertPayment(
                    PaymentEntity(
                        invoiceId = invoiceId,
                        transactionId = "PAY-${UUID.randomUUID()}",
                        amountCents = amountPaidCents,
                        method = paymentMethod.name,
                        isRefund = false,
                        referenceNote = if (amountPaidCents >= totalCents) {
                            "Previous invoice paid in full"
                        } else {
                            "Previous invoice partial payment"
                        },
                        paymentDateMillis = invoiceDateMillis
                    )
                )
            }

            recalculateInvoiceTotalsInternal(invoiceId)
            Result.success(invoiceId)
        }
    }

    // endregion

    // region Inventory Operations

    suspend fun findByBarcode(rawBarcode: String): InventoryItemEntity? {
        val normalized = MoneyFormat.normalizeBarcode(rawBarcode)
        if (normalized.isEmpty()) return null
        return db.inventoryDao().getByBarcode(normalized)
    }

    suspend fun saveInventoryItem(item: InventoryItemEntity): Result<Long> =
        saveInventoryItemWithDraftSync(item).map { it.first }

    /**
     * Saves an inventory item and, when updating an existing part, automatically propagates
     * updated name, part number/SKU, selling price, and shop cost snapshot to matching line items
     * on open, unpaid DRAFT invoices only (never touching finalized, completed, or paid invoices).
     *
     * Returns Pair(savedItemId, updatedDraftInvoiceCount).
     */
    suspend fun saveInventoryItemWithDraftSync(item: InventoryItemEntity): Result<Pair<Long, Int>> {
        val normalizedBarcode = MoneyFormat.normalizeBarcode(item.barcode)
        val trimmedName = item.name.trim()
        if (trimmedName.isBlank()) return Result.failure(IllegalArgumentException("Item name is required."))
        if (item.purchaseCostCents < 0L) return Result.failure(IllegalArgumentException("Cost cannot be negative."))
        if (item.actualSellingPriceCents < 0L) return Result.failure(IllegalArgumentException("Selling price cannot be negative."))
        if (item.quantityOnHand < 0) return Result.failure(IllegalArgumentException("Quantity on hand cannot be negative."))
        if (item.targetMarginOverrideBps != null && item.targetMarginOverrideBps !in 0 until 10000) {
            return Result.failure(IllegalArgumentException("Target margin must be >= 0% and < 100%."))
        }

        if (normalizedBarcode.isNotEmpty()) {
            val existing = db.inventoryDao().getByBarcode(normalizedBarcode)
            if (existing != null && existing.id != item.id) {
                return Result.failure(
                    IllegalStateException("Barcode \"$normalizedBarcode\" already belongs to \"${existing.name}\".")
                )
            }
        }

        val toSave = item.copy(
            name = trimmedName,
            barcode = normalizedBarcode,
            partNumber = item.partNumber.trim()
        )
        return db.withTransaction {
            val existing = if (toSave.id > 0L) db.inventoryDao().getById(toSave.id) else null
            val savedId = db.inventoryDao().insert(toSave)
            if (existing != null && existing.quantityOnHand != toSave.quantityOnHand) {
                db.stockMovementDao().insert(
                    StockMovementEntity(
                        itemId = savedId,
                        itemNameSnapshot = toSave.name,
                        deltaQty = toSave.quantityOnHand - existing.quantityOnHand,
                        previousQty = existing.quantityOnHand,
                        newQty = toSave.quantityOnHand,
                        unitCostCents = toSave.purchaseCostCents,
                        reason = "MANUAL_ADJUST",
                        note = "Edited item stock count"
                    )
                )
            } else if (existing == null && toSave.quantityOnHand > 0) {
                db.stockMovementDao().insert(
                    StockMovementEntity(
                        itemId = savedId,
                        itemNameSnapshot = toSave.name,
                        deltaQty = toSave.quantityOnHand,
                        previousQty = 0,
                        newQty = toSave.quantityOnHand,
                        unitCostCents = toSave.purchaseCostCents,
                        reason = "MANUAL_ADJUST",
                        note = "Initial item entry"
                    )
                )
            }
            val updatedDraftCount = if (existing != null) {
                syncDraftInvoiceLinesForInventoryItemInternal(toSave.copy(id = savedId))
            } else {
                0
            }
            Result.success(savedId to updatedDraftCount)
        }
    }

    /**
     * Propagates inventory item changes (name, part #, selling price, and cost snapshot) to
     * matching lines on open, unpaid DRAFT invoices only. Never modifies finalized, completed,
     * voided, or paid invoices.
     */
    private suspend fun syncDraftInvoiceLinesForInventoryItemInternal(item: InventoryItemEntity): Int {
        val draftLines = db.jobInvoiceDao().getDraftLineItemsForInventoryItem(item.id)
        if (draftLines.isEmpty()) return 0

        val resolvedPartNumber = item.partNumber.ifBlank { item.barcode }
        val affectedInvoiceIds = mutableSetOf<Long>()

        for (line in draftLines) {
            if (line.lineType == LineType.ADJUSTMENT_RETURN.name || line.quantity < 0) continue
            val updatedLine = line.copy(
                description = item.name,
                partNumber = resolvedPartNumber,
                unitPriceCents = item.actualSellingPriceCents,
                unitCostSnapshotCents = item.purchaseCostCents
            )
            if (updatedLine != line) {
                db.jobInvoiceDao().updateLineItem(updatedLine)
                affectedInvoiceIds.add(line.invoiceId)
            }
        }

        for (invoiceId in affectedInvoiceIds) {
            recalculateInvoiceTotalsInternal(invoiceId)
        }
        return affectedInvoiceIds.size
    }

    suspend fun adjustStock(
        itemId: Long,
        deltaQty: Int,
        reason: String = "MANUAL_ADJUST",
        note: String = ""
    ): Result<InventoryItemEntity> {
        if (deltaQty == 0) {
            val item = db.inventoryDao().getById(itemId)
                ?: return Result.failure(IllegalArgumentException("Item not found."))
            return Result.success(item)
        }
        return db.withTransaction {
            val item = db.inventoryDao().getById(itemId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Item not found."))
            val newQty = item.quantityOnHand + deltaQty
            if (newQty < 0) {
                return@withTransaction Result.failure(
                    IllegalStateException("Cannot reduce stock below 0 (current: ${item.quantityOnHand}).")
                )
            }
            val updated = item.copy(quantityOnHand = newQty)
            db.inventoryDao().update(updated)
            db.stockMovementDao().insert(
                StockMovementEntity(
                    itemId = item.id,
                    itemNameSnapshot = item.name,
                    deltaQty = deltaQty,
                    previousQty = item.quantityOnHand,
                    newQty = newQty,
                    unitCostCents = item.purchaseCostCents,
                    reason = reason,
                    note = note.ifBlank { if (deltaQty > 0) "Quick +$deltaQty stock adjustment" else "Quick $deltaQty stock adjustment" }
                )
            )
            Result.success(updated)
        }
    }

    suspend fun deleteInventoryItem(item: InventoryItemEntity) {
        db.inventoryDao().delete(item)
    }

    // endregion

    // region Job & Invoice Operations

    suspend fun createNewDraftJob(
        customerName: String,
        customerPhone: String,
        customerAddress: String,
        equipmentMakeModel: String,
        serialNumber: String,
        requestedWork: String,
        repairDescription: String,
        internalNotes: String,
        customerAccountId: Long? = null,
        taxProfile: CustomerTaxProfile = CustomerTaxProfile.STANDARD,
        customTaxRateBps: Int? = null,
        taxExemptionCertRef: String = "",
        saveAsCustomerAccount: Boolean = false,
        equipmentUnits: List<InvoiceEquipmentUnit> = emptyList()
    ): Long {
        val settings = settingsStore.currentSettings()
        val (jobNum, invNum) = settingsStore.allocateNextJobAndInvoiceNumbers()
        val resolvedTaxRateBps = settings.resolveTaxRateBps(taxProfile, customTaxRateBps)
        val resolvedLabel = settings.resolveTaxProfileLabel(taxProfile)
        val resolvedUnits = equipmentUnits.ifEmpty {
            listOf(
                InvoiceEquipmentUnit(
                    makeModel = equipmentMakeModel.trim(),
                    serialNumber = serialNumber.trim(),
                    workToBeDone = requestedWork.trim()
                )
            )
        }

        return db.withTransaction {
            val linkedAccountId = if (customerAccountId == null && saveAsCustomerAccount && customerName.isNotBlank()) {
                db.customerAccountDao().insert(
                    CustomerAccountEntity(
                        name = customerName.trim(),
                        phone = customerPhone.trim(),
                        address = customerAddress.trim(),
                        taxProfile = taxProfile.name,
                        customTaxRateBps = if (taxProfile == CustomerTaxProfile.CUSTOM) resolvedTaxRateBps else null,
                        exemptionCertRef = taxExemptionCertRef.trim()
                    )
                )
            } else {
                customerAccountId
            }

            val baseInvoice = JobInvoiceEntity(
                jobNumber = jobNum,
                invoiceNumber = invNum,
                customerAccountId = linkedAccountId,
                customerName = customerName.trim(),
                customerPhone = customerPhone.trim(),
                customerAddress = customerAddress.trim(),
                equipmentMakeModel = equipmentMakeModel.trim(),
                serialNumber = serialNumber.trim(),
                requestedWork = requestedWork.trim(),
                repairDescription = repairDescription.trim(),
                internalNotes = internalNotes.trim(),
                jobStatus = "OPEN",
                invoiceState = "DRAFT",
                paymentStatus = "UNPAID",
                taxProfileType = taxProfile.name,
                taxProfileLabel = resolvedLabel,
                taxExemptionCertRef = taxExemptionCertRef.trim(),
                taxRateBps = resolvedTaxRateBps,
                createdAtMillis = System.currentTimeMillis()
            ).withEquipmentUnits(resolvedUnits)

            db.jobInvoiceDao().insertInvoice(baseInvoice)
        }
    }

    suspend fun updateInvoiceTaxProfile(
        invoiceId: Long,
        taxProfile: CustomerTaxProfile,
        customTaxRateBps: Int? = null,
        taxExemptionCertRef: String = ""
    ): Result<Unit> {
        val settings = settingsStore.currentSettings()
        return db.withTransaction {
            val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Invoice not found."))
            if (invoice.invoiceState != "DRAFT") {
                return@withTransaction Result.failure(
                    IllegalStateException("Tax profile is locked after finalization to preserve financial history.")
                )
            }
            val resolvedRate = settings.resolveTaxRateBps(taxProfile, customTaxRateBps)
            val resolvedLabel = settings.resolveTaxProfileLabel(taxProfile)
            db.jobInvoiceDao().updateInvoice(
                invoice.copy(
                    taxProfileType = taxProfile.name,
                    taxProfileLabel = resolvedLabel,
                    taxRateBps = resolvedRate,
                    taxExemptionCertRef = taxExemptionCertRef.trim()
                )
            )
            recalculateInvoiceTotalsInternal(invoiceId)
            Result.success(Unit)
        }
    }

    suspend fun updateJobDetails(invoice: JobInvoiceEntity) {
        db.withTransaction {
            db.jobInvoiceDao().updateInvoice(invoice)
            recalculateInvoiceTotalsInternal(invoice.id)
        }
    }

    suspend fun deleteDraftInvoice(invoice: JobInvoiceEntity): Result<Unit> {
        if (invoice.invoiceState != "DRAFT") {
            return Result.failure(
                IllegalStateException("Finalized invoices cannot be deleted; use Void or Adjustment to preserve financial history.")
            )
        }
        db.jobInvoiceDao().deleteInvoice(invoice)
        return Result.success(Unit)
    }

    suspend fun addInvoiceLine(line: InvoiceLineItemEntity): Result<Long> {
        val invoice = db.jobInvoiceDao().getInvoiceById(line.invoiceId)
            ?: return Result.failure(IllegalArgumentException("Invoice not found."))
        if (invoice.invoiceState != "DRAFT" && line.lineType != LineType.ADJUSTMENT_RETURN.name) {
            return Result.failure(
                IllegalStateException("Finalized invoices require a documented Return or Adjustment.")
            )
        }
        return db.withTransaction {
            val id = db.jobInvoiceDao().insertLineItem(line)
            recalculateInvoiceTotalsInternal(line.invoiceId)
            Result.success(id)
        }
    }

    suspend fun updateInvoiceLine(line: InvoiceLineItemEntity): Result<Unit> {
        val cleanedDesc = line.description.trim()
        if (cleanedDesc.isBlank()) {
            return Result.failure(IllegalArgumentException("Line description is required."))
        }
        if (line.quantity == 0) {
            return Result.failure(IllegalArgumentException("Quantity cannot be zero."))
        }
        if (line.unitPriceCents < 0L) {
            return Result.failure(IllegalArgumentException("Unit price cannot be negative."))
        }
        val invoice = db.jobInvoiceDao().getInvoiceById(line.invoiceId)
            ?: return Result.failure(IllegalArgumentException("Invoice not found."))
        if (invoice.invoiceState != "DRAFT") {
            return Result.failure(IllegalStateException("Cannot edit lines after invoice is finalized."))
        }
        db.withTransaction {
            db.jobInvoiceDao().updateLineItem(
                line.copy(
                    description = cleanedDesc,
                    partNumber = line.partNumber.trim()
                )
            )
            recalculateInvoiceTotalsInternal(line.invoiceId)
        }
        return Result.success(Unit)
    }

    suspend fun removeInvoiceLine(line: InvoiceLineItemEntity): Result<Unit> {
        val invoice = db.jobInvoiceDao().getInvoiceById(line.invoiceId)
            ?: return Result.failure(IllegalArgumentException("Invoice not found."))
        if (invoice.invoiceState != "DRAFT") {
            return Result.failure(IllegalStateException("Cannot delete lines after invoice is finalized."))
        }
        db.withTransaction {
            db.jobInvoiceDao().deleteLineItem(line)
            recalculateInvoiceTotalsInternal(line.invoiceId)
        }
        return Result.success(Unit)
    }

    /**
     * Finalizes a draft invoice ONCE with transaction ID guard.
     * Deducts stock and snapshots COGS exactly once. Checks stock sufficiency first.
     */
    suspend fun finalizeInvoice(
        invoiceId: Long,
        shortageResolution: InsufficientStockResolution? = null,
        finalizedAtOverrideMillis: Long? = null
    ): FinalizeInvoiceResult {
        return db.withTransaction {
            val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)
                ?: return@withTransaction FinalizeInvoiceResult.Error("Invoice not found.")
            if (invoice.invoiceState == "FINALIZED" || !invoice.finalizeTransactionId.isNullOrBlank()) {
                return@withTransaction FinalizeInvoiceResult.AlreadyFinalized
            }
            if (invoice.invoiceState == "VOIDED") {
                return@withTransaction FinalizeInvoiceResult.Error("Voided invoice cannot be finalized.")
            }

            var lines = db.jobInvoiceDao().getLineItemsForInvoice(invoiceId)
            if (lines.isEmpty()) {
                val activePayments = db.paymentDao().getPaymentsForInvoice(invoiceId).filter { !it.isVoided }
                val refundPayments = activePayments.filter { it.isRefund || it.amountCents < 0L }
                val totalRefundAbsCents = refundPayments.sumOf { kotlin.math.abs(it.amountCents) }
                if (totalRefundAbsCents > 0L) {
                    val refundItemLabel = invoice.equipmentMakeModel.trim()
                        .ifBlank { invoice.requestedWork.trim() }
                        .ifBlank { "Customer Refund" }
                    db.jobInvoiceDao().insertLineItem(
                        InvoiceLineItemEntity(
                            invoiceId = invoiceId,
                            lineType = LineType.ADJUSTMENT_RETURN.name,
                            description = "Refund: $refundItemLabel",
                            partNumber = invoice.serialNumber.trim().take(14),
                            quantity = -1,
                            unitPriceCents = totalRefundAbsCents,
                            unitCostSnapshotCents = 0L,
                            isTaxable = false,
                            stockDeducted = false
                        )
                    )
                    lines = db.jobInvoiceDao().getLineItemsForInvoice(invoiceId)
                } else {
                    return@withTransaction FinalizeInvoiceResult.Error(
                        "Add at least one part, labor, fee, refund, or use No Charge ($0.00) before finalizing."
                    )
                }
            }

            val shortages = findStockShortagesInternal(lines)
            if (shortages.isNotEmpty() && shortageResolution == null) {
                return@withTransaction FinalizeInvoiceResult.InsufficientStock(shortages)
            }

            val shortageItemIds = shortages.map { it.itemId }.toSet()
            val now = finalizedAtOverrideMillis ?: System.currentTimeMillis()
            val txId = "FIN-${UUID.randomUUID()}"

            deductStockForFinalizedLinesInternal(
                invoice = invoice,
                lines = lines,
                shortageItemIds = shortageItemIds,
                shortageResolution = shortageResolution,
                now = now,
                saleNote = "Sold on ${invoice.invoiceNumber} (${invoice.customerName})"
            )

            db.jobInvoiceDao().updateInvoice(
                invoice.copy(
                    invoiceState = "FINALIZED",
                    jobStatus = "COMPLETED",
                    finalizeTransactionId = txId,
                    finalizedAtMillis = now
                )
            )
            recalculateInvoiceTotalsInternal(invoiceId)
            FinalizeInvoiceResult.Success
        }
    }

    /**
     * Finalizes a draft invoice as No Charge ($0.00).
     * - If the draft has no lines yet, records a $0.00 service line with the given reason.
     * - If parts/labor were already added, waives all customer line prices to $0.00 while still
     *   deducting stock and recording accurate COGS for parts used on the job.
     * - Never creates a payment entry, so $0.00 No Charge jobs stay off the weekly Bookkeeper Report.
     */
    suspend fun finalizeNoChargeInvoice(
        invoiceId: Long,
        reason: String = "No Charge Service",
        shortageResolution: InsufficientStockResolution? = null,
        finalizedAtOverrideMillis: Long? = null
    ): FinalizeInvoiceResult {
        return db.withTransaction {
            val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)
                ?: return@withTransaction FinalizeInvoiceResult.Error("Invoice not found.")
            if (invoice.invoiceState == "FINALIZED" || !invoice.finalizeTransactionId.isNullOrBlank()) {
                return@withTransaction FinalizeInvoiceResult.AlreadyFinalized
            }
            if (invoice.invoiceState == "VOIDED") {
                return@withTransaction FinalizeInvoiceResult.Error("Voided invoice cannot be finalized.")
            }

            val activePayments = db.paymentDao().getPaymentsForInvoice(invoiceId).filter { !it.isVoided }
            if (activePayments.any { it.amountCents != 0L }) {
                return@withTransaction FinalizeInvoiceResult.Error(
                    "Void existing payments before finalizing as No Charge ($0.00)."
                )
            }

            val existingLines = db.jobInvoiceDao().getLineItemsForInvoice(invoiceId)
            // Check stock shortages BEFORE mutating any rows so returning InsufficientStock leaves draft untouched.
            val shortages = findStockShortagesInternal(existingLines)
            if (shortages.isNotEmpty() && shortageResolution == null) {
                return@withTransaction FinalizeInvoiceResult.InsufficientStock(shortages)
            }

            val cleanedReason = reason.trim().ifBlank { "No Charge Service" }
            val linesToFinalize = if (existingLines.isEmpty()) {
                db.jobInvoiceDao().insertLineItem(
                    InvoiceLineItemEntity(
                        invoiceId = invoiceId,
                        lineType = LineType.LABOR.name,
                        description = cleanedReason,
                        quantity = 1,
                        unitPriceCents = 0L,
                        unitCostSnapshotCents = 0L,
                        isTaxable = false,
                        stockDeducted = false
                    )
                )
                db.jobInvoiceDao().getLineItemsForInvoice(invoiceId)
            } else {
                existingLines.map { line ->
                    if (line.unitPriceCents != 0L) {
                        val zeroed = line.copy(unitPriceCents = 0L)
                        db.jobInvoiceDao().updateLineItem(zeroed)
                        zeroed
                    } else {
                        line
                    }
                }
            }

            val shortageItemIds = shortages.map { it.itemId }.toSet()
            val now = finalizedAtOverrideMillis ?: System.currentTimeMillis()
            val txId = "NC-${UUID.randomUUID()}"

            deductStockForFinalizedLinesInternal(
                invoice = invoice,
                lines = linesToFinalize,
                shortageItemIds = shortageItemIds,
                shortageResolution = shortageResolution,
                now = now,
                saleNote = "No Charge ($cleanedReason) on ${invoice.invoiceNumber} (${invoice.customerName})"
            )

            val updatedRepairDescription = when {
                invoice.repairDescription.isBlank() -> "No Charge: $cleanedReason"
                invoice.repairDescription.contains("No Charge", ignoreCase = true) -> invoice.repairDescription
                else -> "${invoice.repairDescription.trim()} • No Charge: $cleanedReason"
            }

            db.jobInvoiceDao().updateInvoice(
                invoice.copy(
                    invoiceState = "FINALIZED",
                    jobStatus = "COMPLETED",
                    repairDescription = updatedRepairDescription,
                    finalizeTransactionId = txId,
                    finalizedAtMillis = now
                )
            )
            recalculateInvoiceTotalsInternal(invoiceId)
            FinalizeInvoiceResult.Success
        }
    }

    private suspend fun findStockShortagesInternal(lines: List<InvoiceLineItemEntity>): List<StockShortage> {
        val stockLines = lines.filter {
            it.lineType == LineType.PART_STOCK.name &&
                it.inventoryItemId != null &&
                !it.stockDeducted &&
                !it.isBackorder
        }
        val shortages = mutableListOf<StockShortage>()
        val requiredByItem = stockLines.groupBy { it.inventoryItemId!! }
            .mapValues { (_, list) -> list.sumOf { it.quantity } }

        for ((itemId, reqQty) in requiredByItem) {
            val item = db.inventoryDao().getById(itemId)
            val available = item?.quantityOnHand ?: 0
            if (reqQty > available) {
                val sampleLine = stockLines.first { it.inventoryItemId == itemId }
                shortages.add(
                    StockShortage(
                        lineId = sampleLine.id,
                        itemId = itemId,
                        itemName = item?.name ?: sampleLine.description,
                        requestedQty = reqQty,
                        availableQty = available
                    )
                )
            }
        }
        return shortages
    }

    private suspend fun deductStockForFinalizedLinesInternal(
        invoice: JobInvoiceEntity,
        lines: List<InvoiceLineItemEntity>,
        shortageItemIds: Set<Long>,
        shortageResolution: InsufficientStockResolution?,
        now: Long,
        saleNote: String
    ) {
        for (line in lines) {
            if (line.lineType == LineType.PART_STOCK.name && line.inventoryItemId != null && !line.stockDeducted) {
                val item = db.inventoryDao().getById(line.inventoryItemId)
                val costSnapshot = if (line.unitCostSnapshotCents > 0L) {
                    line.unitCostSnapshotCents
                } else {
                    item?.purchaseCostCents ?: 0L
                }

                if (line.inventoryItemId in shortageItemIds && shortageResolution != null) {
                    when (shortageResolution) {
                        InsufficientStockResolution.ALLOW_BACKORDER -> {
                            val available = item?.quantityOnHand ?: 0
                            val deduct = minOf(available, line.quantity)
                            if (item != null && deduct > 0) {
                                val newQty = item.quantityOnHand - deduct
                                db.inventoryDao().update(item.copy(quantityOnHand = newQty))
                                db.stockMovementDao().insert(
                                    StockMovementEntity(
                                        itemId = item.id,
                                        itemNameSnapshot = item.name,
                                        deltaQty = -deduct,
                                        previousQty = item.quantityOnHand,
                                        newQty = newQty,
                                        unitCostCents = costSnapshot,
                                        reason = "SALE_FINALIZED",
                                        referenceCode = invoice.invoiceNumber,
                                        note = "Partial deduction; remaining qty on backorder",
                                        timestampMillis = now
                                    )
                                )
                            }
                            db.jobInvoiceDao().updateLineItem(
                                line.copy(
                                    unitCostSnapshotCents = costSnapshot,
                                    isBackorder = true,
                                    stockDeducted = true
                                )
                            )
                        }
                        InsufficientStockResolution.CONVERT_TO_DIRECT_JOB -> {
                            db.jobInvoiceDao().updateLineItem(
                                line.copy(
                                    lineType = LineType.PART_DIRECT_JOB.name,
                                    unitCostSnapshotCents = costSnapshot,
                                    stockDeducted = true
                                )
                            )
                        }
                    }
                } else if (item != null && !line.isBackorder) {
                    val newQty = maxOf(0, item.quantityOnHand - line.quantity)
                    db.inventoryDao().update(item.copy(quantityOnHand = newQty))
                    db.stockMovementDao().insert(
                        StockMovementEntity(
                            itemId = item.id,
                            itemNameSnapshot = item.name,
                            deltaQty = -(item.quantityOnHand - newQty),
                            previousQty = item.quantityOnHand,
                            newQty = newQty,
                            unitCostCents = costSnapshot,
                            reason = "SALE_FINALIZED",
                            referenceCode = invoice.invoiceNumber,
                            note = saleNote,
                            timestampMillis = now
                        )
                    )
                    db.jobInvoiceDao().updateLineItem(
                        line.copy(
                            unitCostSnapshotCents = costSnapshot,
                            stockDeducted = true
                        )
                    )
                }
            }
        }
    }

    /**
     * Records a payment or refund separately from invoices; never posts the sale twice.
     */
    suspend fun recordPayment(
        invoiceId: Long,
        amountCents: Long,
        method: PaymentMethod,
        isRefund: Boolean = false,
        referenceNote: String = "",
        paymentDateMillis: Long = System.currentTimeMillis(),
        transactionId: String = "PAY-${UUID.randomUUID()}"
    ): Result<Long> {
        if (amountCents <= 0L) {
            return Result.failure(IllegalArgumentException("Amount must be greater than $0.00."))
        }
        // Prevent accidentally storing full credit card numbers (13-19 digits)
        val digitsOnly = referenceNote.filter { it.isDigit() }
        if (digitsOnly.length >= 13) {
            return Result.failure(
                IllegalArgumentException("Never store full payment card numbers. Enter only an auth code or check #.")
            )
        }

        return db.withTransaction {
            if (db.paymentDao().getByTransactionId(transactionId) != null) {
                return@withTransaction Result.failure(IllegalStateException("Duplicate payment transaction blocked."))
            }
            val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Invoice not found."))
            if (invoice.invoiceState == "VOIDED") {
                return@withTransaction Result.failure(IllegalStateException("Cannot record payment on a voided invoice."))
            }
            val signedAmount = if (isRefund) -amountCents else amountCents
            val id = db.paymentDao().insertPayment(
                PaymentEntity(
                    invoiceId = invoiceId,
                    transactionId = transactionId,
                    amountCents = signedAmount,
                    method = method.name,
                    isRefund = isRefund,
                    referenceNote = referenceNote.trim(),
                    paymentDateMillis = paymentDateMillis
                )
            )
            recalculateInvoiceTotalsInternal(invoiceId)
            Result.success(id)
        }
    }

    suspend fun voidPayment(payment: PaymentEntity): Result<Unit> {
        return db.withTransaction {
            db.paymentDao().updatePayment(payment.copy(isVoided = true))
            recalculateInvoiceTotalsInternal(payment.invoiceId)
            Result.success(Unit)
        }
    }

    /**
     * Documented post-finalization customer return or billing adjustment.
     * Preserves original lines and payments; adds a linked reversal line and restores stock if applicable.
     */
    suspend fun recordCustomerReturnOrAdjustment(
        invoiceId: Long,
        description: String,
        returnQuantity: Int,
        unitRefundPriceCents: Long,
        unitCostReversalCents: Long,
        inventoryItemId: Long?,
        restockInventory: Boolean,
        isTaxable: Boolean
    ): Result<Unit> {
        if (returnQuantity <= 0 || unitRefundPriceCents < 0L) {
            return Result.failure(IllegalArgumentException("Enter valid return quantity and refund amount."))
        }
        return db.withTransaction {
            val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Invoice not found."))
            if (invoice.invoiceState != "FINALIZED") {
                return@withTransaction Result.failure(IllegalStateException("Only finalized invoices use documented returns/adjustments."))
            }
            db.jobInvoiceDao().insertLineItem(
                InvoiceLineItemEntity(
                    invoiceId = invoiceId,
                    lineType = LineType.ADJUSTMENT_RETURN.name,
                    inventoryItemId = inventoryItemId,
                    description = "Return/Adj: ${description.trim()}",
                    quantity = -returnQuantity,
                    unitPriceCents = unitRefundPriceCents,
                    unitCostSnapshotCents = unitCostReversalCents,
                    isTaxable = isTaxable,
                    stockDeducted = restockInventory
                )
            )
            if (restockInventory && inventoryItemId != null) {
                val item = db.inventoryDao().getById(inventoryItemId)
                if (item != null) {
                    val newQty = item.quantityOnHand + returnQuantity
                    db.inventoryDao().update(item.copy(quantityOnHand = newQty))
                    db.stockMovementDao().insert(
                        StockMovementEntity(
                            itemId = item.id,
                            itemNameSnapshot = item.name,
                            deltaQty = returnQuantity,
                            previousQty = item.quantityOnHand,
                            newQty = newQty,
                            unitCostCents = unitCostReversalCents,
                            reason = "CUSTOMER_RETURN",
                            referenceCode = invoice.invoiceNumber,
                            note = "Customer return restocked from ${invoice.invoiceNumber}"
                        )
                    )
                }
            }
            recalculateInvoiceTotalsInternal(invoiceId)
            Result.success(Unit)
        }
    }

    suspend fun voidFinalizedInvoice(invoiceId: Long, restockParts: Boolean): Result<Unit> {
        return db.withTransaction {
            val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Invoice not found."))
            if (invoice.invoiceState == "VOIDED") {
                return@withTransaction Result.success(Unit)
            }
            val lines = db.jobInvoiceDao().getLineItemsForInvoice(invoiceId)
            if (restockParts && invoice.invoiceState == "FINALIZED") {
                for (line in lines) {
                    if (line.lineType == LineType.PART_STOCK.name &&
                        line.inventoryItemId != null &&
                        line.stockDeducted &&
                        line.quantity > 0
                    ) {
                        val item = db.inventoryDao().getById(line.inventoryItemId)
                        if (item != null) {
                            val newQty = item.quantityOnHand + line.quantity
                            db.inventoryDao().update(item.copy(quantityOnHand = newQty))
                            db.stockMovementDao().insert(
                                StockMovementEntity(
                                    itemId = item.id,
                                    itemNameSnapshot = item.name,
                                    deltaQty = line.quantity,
                                    previousQty = item.quantityOnHand,
                                    newQty = newQty,
                                    unitCostCents = line.unitCostSnapshotCents,
                                    reason = "CUSTOMER_RETURN",
                                    referenceCode = invoice.invoiceNumber,
                                    note = "Restocked due to voided invoice ${invoice.invoiceNumber}"
                                )
                            )
                        }
                    }
                }
            }
            db.jobInvoiceDao().updateInvoice(
                invoice.copy(
                    invoiceState = "VOIDED",
                    jobStatus = "COMPLETED"
                )
            )
            Result.success(Unit)
        }
    }

    /**
     * Creates a standalone finalized customer refund record for an item sold prior to
     * adopting this app (e.g., a chainsaw or power equipment with no prior app invoice).
     *
     * Posts a negative ADJUSTMENT_RETURN line so revenue, sales tax liability, and optional
     * inventory restock / COGS reversal adjust accurately, and optionally records the refund
     * payout immediately so the customer receipt and Bookkeeper Cash Drawer Pull reflect money
     * given back to the customer.
     */
    suspend fun createStandaloneCustomerRefund(
        customerName: String,
        customerPhone: String = "",
        customerAddress: String = "",
        itemDescription: String,
        serialNumber: String = "",
        reasonNote: String = "",
        refundSubtotalCents: Long,
        includeTax: Boolean = true,
        taxProfile: CustomerTaxProfile = CustomerTaxProfile.STANDARD,
        customTaxRateBps: Int? = null,
        taxExemptionCertRef: String = "",
        customerAccountId: Long? = null,
        issuePayoutNow: Boolean = true,
        refundMethod: PaymentMethod = PaymentMethod.CASH,
        payoutReferenceNote: String = "",
        restockInventoryItemId: Long? = null,
        unitCostReversalCents: Long = 0L,
        internalNotes: String = "",
        refundDateMillis: Long = System.currentTimeMillis()
    ): Result<Long> {
        if (refundSubtotalCents <= 0L) {
            return Result.failure(IllegalArgumentException("Refund amount must be greater than $0.00."))
        }
        val cleanedItem = itemDescription.trim()
        if (cleanedItem.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter the returned item or saw description."))
        }
        val digitsOnly = payoutReferenceNote.filter { it.isDigit() }
        if (digitsOnly.length >= 13) {
            return Result.failure(
                IllegalArgumentException("Never store full payment card numbers. Enter only an auth code or check #.")
            )
        }

        val settings = settingsStore.currentSettings()
        val (jobNum, invNum) = settingsStore.allocateNextJobAndInvoiceNumbers()
        val resolvedTaxProfile = if (includeTax) taxProfile else CustomerTaxProfile.TAX_EXEMPT
        val resolvedTaxRateBps = if (includeTax) {
            settings.resolveTaxRateBps(taxProfile, customTaxRateBps)
        } else {
            0
        }
        val resolvedLabel = if (includeTax) {
            settings.resolveTaxProfileLabel(taxProfile)
        } else {
            "No Tax Refunded"
        }
        val cleanedReason = reasonNote.trim()
        val unit = InvoiceEquipmentUnit(
            makeModel = cleanedItem,
            serialNumber = serialNumber.trim(),
            workToBeDone = cleanedReason.ifBlank { "Prior-sale customer refund" }
        )

        return db.withTransaction {
            val restockItem = restockInventoryItemId?.let { db.inventoryDao().getById(it) }
            val resolvedCostCents = when {
                unitCostReversalCents > 0L -> unitCostReversalCents
                restockItem != null -> restockItem.purchaseCostCents
                else -> 0L
            }

            val invoice = JobInvoiceEntity(
                jobNumber = jobNum,
                invoiceNumber = invNum,
                customerAccountId = customerAccountId,
                customerName = customerName.trim().ifBlank { "Walk-In Customer" },
                customerPhone = customerPhone.trim(),
                customerAddress = customerAddress.trim(),
                equipmentMakeModel = cleanedItem,
                serialNumber = serialNumber.trim(),
                requestedWork = cleanedReason.ifBlank { "Prior-sale customer refund" },
                repairDescription = cleanedReason.ifBlank { "Customer refund for prior sale" },
                internalNotes = internalNotes.trim(),
                jobStatus = "COMPLETED",
                invoiceState = "FINALIZED",
                paymentStatus = if (issuePayoutNow) "PAID" else "UNPAID",
                taxProfileType = resolvedTaxProfile.name,
                taxProfileLabel = resolvedLabel,
                taxExemptionCertRef = if (includeTax && taxProfile != CustomerTaxProfile.STANDARD) {
                    taxExemptionCertRef.trim()
                } else {
                    ""
                },
                taxRateBps = resolvedTaxRateBps,
                createdAtMillis = refundDateMillis,
                finalizedAtMillis = refundDateMillis,
                finalizeTransactionId = "REF-${UUID.randomUUID()}"
            ).withEquipmentUnits(listOf(unit))

            val invoiceId = db.jobInvoiceDao().insertInvoice(invoice)
            val isLineTaxable = includeTax && resolvedTaxRateBps > 0
            db.jobInvoiceDao().insertLineItem(
                InvoiceLineItemEntity(
                    invoiceId = invoiceId,
                    lineType = LineType.ADJUSTMENT_RETURN.name,
                    inventoryItemId = restockItem?.id,
                    description = "Refund: $cleanedItem",
                    partNumber = restockItem?.partNumber?.ifBlank { restockItem.barcode }
                        ?: serialNumber.trim().take(14),
                    quantity = -1,
                    unitPriceCents = refundSubtotalCents,
                    unitCostSnapshotCents = resolvedCostCents,
                    isTaxable = isLineTaxable,
                    stockDeducted = restockItem != null
                )
            )

            if (restockItem != null) {
                val newQty = restockItem.quantityOnHand + 1
                db.inventoryDao().update(restockItem.copy(quantityOnHand = newQty))
                db.stockMovementDao().insert(
                    StockMovementEntity(
                        itemId = restockItem.id,
                        itemNameSnapshot = restockItem.name,
                        deltaQty = 1,
                        previousQty = restockItem.quantityOnHand,
                        newQty = newQty,
                        unitCostCents = resolvedCostCents,
                        reason = "CUSTOMER_RETURN",
                        referenceCode = invNum,
                        note = "Returned & restocked from prior-sale refund $invNum"
                    )
                )
            }

            if (issuePayoutNow) {
                val taxRefundAbs = if (isLineTaxable) {
                    PnlCalculator.calculateTaxCents(refundSubtotalCents, resolvedTaxRateBps)
                } else {
                    0L
                }
                val totalRefundAbs = refundSubtotalCents + taxRefundAbs
                db.paymentDao().insertPayment(
                    PaymentEntity(
                        invoiceId = invoiceId,
                        transactionId = "PAY-${UUID.randomUUID()}",
                        amountCents = -totalRefundAbs,
                        method = refundMethod.name,
                        isRefund = true,
                        referenceNote = payoutReferenceNote.trim().ifBlank { "Prior-sale refund" },
                        paymentDateMillis = refundDateMillis
                    )
                )
            }

            recalculateInvoiceTotalsInternal(invoiceId)
            Result.success(invoiceId)
        }
    }

    private suspend fun recalculateInvoiceTotalsInternal(invoiceId: Long) {
        val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId) ?: return
        val lines = db.jobInvoiceDao().getLineItemsForInvoice(invoiceId)
        val payments = db.paymentDao().getPaymentsForInvoice(invoiceId)

        var subtotal = 0L
        var taxableSubtotal = 0L
        var totalCost = 0L
        for (line in lines) {
            val lineTotal = line.unitPriceCents * line.quantity
            subtotal += lineTotal
            if (line.isTaxable) {
                taxableSubtotal += lineTotal
            }
            totalCost += line.unitCostSnapshotCents * line.quantity
        }
        val taxCents = if (taxableSubtotal >= 0L) {
            PnlCalculator.calculateTaxCents(taxableSubtotal, invoice.taxRateBps)
        } else {
            -PnlCalculator.calculateTaxCents(-taxableSubtotal, invoice.taxRateBps)
        }
        val totalCents = subtotal + taxCents
        val netPaid = payments.filter { !it.isVoided }.sumOf { it.amountCents }

        val paymentStatus = when {
            totalCents < 0L -> when {
                netPaid <= totalCents -> "PAID"
                netPaid < 0L -> "PARTIAL"
                else -> "UNPAID"
            }
            totalCents == 0L -> "PAID"
            netPaid >= totalCents -> "PAID"
            netPaid > 0L -> "PARTIAL"
            else -> "UNPAID"
        }

        db.jobInvoiceDao().updateInvoice(
            invoice.copy(
                subtotalCents = subtotal,
                taxCents = taxCents,
                totalCents = totalCents,
                totalCostCents = totalCost,
                amountPaidCents = netPaid,
                paymentStatus = paymentStatus
            )
        )
    }

    // endregion

    // region Supplier Receipt Workflow

    fun computeReceiptHash(
        supplierName: String,
        receiptReference: String,
        receiptDateMillis: Long,
        reportedTotalCents: Long,
        lineCount: Int
    ): String {
        val dayKey = receiptDateMillis / 86_400_000L
        val payload = "${supplierName.trim().lowercase()}|${receiptReference.trim().lowercase()}|$dayKey|$reportedTotalCents|$lineCount"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    suspend fun saveDraftSupplierReceipt(
        receipt: SupplierReceiptEntity,
        lines: List<SupplierReceiptLineEntity>
    ): Long {
        return db.withTransaction {
            val hash = computeReceiptHash(
                receipt.supplierName,
                receipt.receiptReference,
                receipt.receiptDateMillis,
                receipt.receiptReportedTotalCents,
                lines.size
            )
            val recId = db.supplierReceiptDao().insertReceipt(receipt.copy(importHash = hash))
            db.supplierReceiptDao().deleteLinesForReceipt(recId)
            for (line in lines) {
                db.supplierReceiptDao().insertLine(line.copy(id = 0L, receiptId = recId))
            }
            recId
        }
    }

    /**
     * Posts a reviewed supplier receipt.
     * - Prevents duplicate posting via importHash
     * - Allocates freight and discounts proportionally to compute true landed unit cost
     * - Stock lines update inventory with weighted-average costing (NOT immediate P&L operating expense)
     * - Direct-to-job lines attach to selected invoice with calculated/overridden retail price & landed cost snapshot
     */
    suspend fun postSupplierReceipt(
        receipt: SupplierReceiptEntity,
        lines: List<SupplierReceiptLineEntity>,
        allowDuplicateOverride: Boolean = false
    ): PostReceiptResult {
        if (receipt.supplierName.isBlank()) {
            return PostReceiptResult.Error("Supplier name is required.")
        }
        if (lines.isEmpty()) {
            return PostReceiptResult.Error("Add at least one receipt line item.")
        }

        val settings = settingsStore.currentSettings()
        val hash = computeReceiptHash(
            receipt.supplierName,
            receipt.receiptReference,
            receipt.receiptDateMillis,
            receipt.receiptReportedTotalCents,
            lines.size
        )

        return db.withTransaction {
            if (!allowDuplicateOverride) {
                val duplicate = db.supplierReceiptDao().findPostedByHash(hash)
                if (duplicate != null && duplicate.id != receipt.id) {
                    return@withTransaction PostReceiptResult.DuplicateDetected(
                        duplicate.receiptReference.ifBlank { duplicate.supplierName }
                    )
                }
            }

            // Compute proportional freight & discount allocation across lines by base line cost
            val baseSubtotal = lines.sumOf { it.unitCostCents * it.quantity }.coerceAtLeast(1L)
            val netLandedAdjustment = receipt.freightCents - receipt.discountCents

            val savedReceiptId = db.supplierReceiptDao().insertReceipt(
                receipt.copy(
                    subtotalCents = lines.sumOf { it.unitCostCents * it.quantity },
                    importHash = hash,
                    status = "POSTED"
                )
            )
            db.supplierReceiptDao().deleteLinesForReceipt(savedReceiptId)

            var stockCount = 0
            var jobCount = 0

            for (line in lines) {
                val qty = maxOf(1, line.quantity)
                val lineBaseTotal = line.unitCostCents * qty
                val allocatedAdj = if (netLandedAdjustment == 0L) 0L else {
                    BigDecimal.valueOf(netLandedAdjustment)
                        .multiply(BigDecimal.valueOf(lineBaseTotal))
                        .divide(BigDecimal.valueOf(baseSubtotal), 0, RoundingMode.HALF_UP)
                        .longValueExact()
                }
                val landedUnitCost = maxOf(
                    0L,
                    BigDecimal.valueOf(lineBaseTotal + allocatedAdj)
                        .divide(BigDecimal.valueOf(qty.toLong()), 0, RoundingMode.HALF_UP)
                        .longValueExact()
                )

                val pricing = PricingEngine.evaluate(
                    costCents = landedUnitCost,
                    mode = settings.pricingMode,
                    targetMarginBps = settings.defaultTargetMarginBps,
                    tiers = settings.markupTiers,
                    rounding = settings.roundingStrategy
                )
                val finalRetailCents = line.overrideRetailCents ?: pricing.recommendedPriceCents

                val destination = runCatching { ReceiptLineDestination.valueOf(line.destination) }
                    .getOrDefault(ReceiptLineDestination.STOCK)
                val stockQty = when (destination) {
                    ReceiptLineDestination.STOCK -> qty
                    ReceiptLineDestination.DIRECT_TO_JOB -> 0
                    ReceiptLineDestination.SPLIT -> line.stockQty.coerceIn(0, qty)
                }
                val jobQty = when (destination) {
                    ReceiptLineDestination.STOCK -> 0
                    ReceiptLineDestination.DIRECT_TO_JOB -> qty
                    ReceiptLineDestination.SPLIT -> (qty - stockQty).coerceAtLeast(0)
                }

                var matchedItemId = line.matchedInventoryItemId
                if (stockQty > 0) {
                    val existingItem = matchedItemId?.let { db.inventoryDao().getById(it) }
                        ?: line.partSku.takeIf { it.isNotBlank() }?.let {
                            db.inventoryDao().getByBarcode(it) ?: db.inventoryDao().getByPartNumber(it)
                        }

                    if (existingItem != null) {
                        val weightedCost = PricingEngine.weightedAverageCostCents(
                            existingQty = existingItem.quantityOnHand,
                            existingUnitCostCents = existingItem.purchaseCostCents,
                            addedQty = stockQty,
                            addedLandedUnitCostCents = landedUnitCost
                        )
                        val updatedPricing = PricingEngine.evaluate(
                            costCents = weightedCost,
                            mode = settings.pricingMode,
                            targetMarginBps = existingItem.targetMarginOverrideBps ?: settings.defaultTargetMarginBps,
                            tiers = settings.markupTiers,
                            rounding = settings.roundingStrategy
                        )
                        val newSellPrice = when {
                            line.overrideRetailCents != null -> line.overrideRetailCents
                            existingItem.isPriceOverridden -> existingItem.actualSellingPriceCents
                            else -> updatedPricing.recommendedPriceCents
                        }
                        val newQty = existingItem.quantityOnHand + stockQty
                        val updatedExisting = existingItem.copy(
                            quantityOnHand = newQty,
                            purchaseCostCents = weightedCost,
                            actualSellingPriceCents = newSellPrice,
                            vendor = receipt.supplierName.ifBlank { existingItem.vendor },
                            lastCostUpdateMillis = receipt.receiptDateMillis
                        )
                        db.inventoryDao().update(updatedExisting)
                        syncDraftInvoiceLinesForInventoryItemInternal(updatedExisting)
                        matchedItemId = existingItem.id
                        db.stockMovementDao().insert(
                            StockMovementEntity(
                                itemId = existingItem.id,
                                itemNameSnapshot = existingItem.name,
                                deltaQty = stockQty,
                                previousQty = existingItem.quantityOnHand,
                                newQty = newQty,
                                unitCostCents = landedUnitCost,
                                reason = "SUPPLIER_RECEIPT",
                                referenceCode = receipt.receiptReference.ifBlank { "SR-$savedReceiptId" },
                                note = "Received from ${receipt.supplierName} (weighted avg cost updated)",
                                timestampMillis = receipt.receiptDateMillis
                            )
                        )
                    } else {
                        val newItemId = db.inventoryDao().insert(
                            InventoryItemEntity(
                                name = line.description.ifBlank { line.partSku.ifBlank { "Supplier Part" } },
                                barcode = "",
                                partNumber = line.partSku.trim(),
                                vendor = receipt.supplierName.trim(),
                                quantityOnHand = stockQty,
                                purchaseCostCents = landedUnitCost,
                                actualSellingPriceCents = finalRetailCents,
                                isPriceOverridden = line.overrideRetailCents != null,
                                lastCostUpdateMillis = receipt.receiptDateMillis,
                                notes = "Created from supplier receipt ${receipt.receiptReference}"
                            )
                        )
                        matchedItemId = newItemId
                        db.stockMovementDao().insert(
                            StockMovementEntity(
                                itemId = newItemId,
                                itemNameSnapshot = line.description.ifBlank { line.partSku },
                                deltaQty = stockQty,
                                previousQty = 0,
                                newQty = stockQty,
                                unitCostCents = landedUnitCost,
                                reason = "SUPPLIER_RECEIPT",
                                referenceCode = receipt.receiptReference.ifBlank { "SR-$savedReceiptId" },
                                note = "New stock from ${receipt.supplierName}",
                                timestampMillis = receipt.receiptDateMillis
                            )
                        )
                    }
                    stockCount++
                }

                if (jobQty > 0 && line.targetInvoiceId != null) {
                    val targetInv = db.jobInvoiceDao().getInvoiceById(line.targetInvoiceId)
                    if (targetInv != null && targetInv.invoiceState == "DRAFT") {
                        db.jobInvoiceDao().insertLineItem(
                            InvoiceLineItemEntity(
                                invoiceId = targetInv.id,
                                lineType = LineType.PART_DIRECT_JOB.name,
                                inventoryItemId = matchedItemId,
                                supplierReceiptId = savedReceiptId,
                                description = line.description.ifBlank { line.partSku },
                                partNumber = line.partSku,
                                quantity = jobQty,
                                unitPriceCents = finalRetailCents,
                                unitCostSnapshotCents = landedUnitCost,
                                isTaxable = settings.taxPartsByDefault,
                                stockDeducted = true // direct purchase, never deducted from inventory stock
                            )
                        )
                        recalculateInvoiceTotalsInternal(targetInv.id)
                        jobCount++
                    }
                }

                db.supplierReceiptDao().insertLine(
                    line.copy(
                        id = 0L,
                        receiptId = savedReceiptId,
                        stockQty = stockQty,
                        jobQty = jobQty,
                        matchedInventoryItemId = matchedItemId,
                        calculatedRetailCents = pricing.recommendedPriceCents,
                        isPosted = true
                    )
                )
            }

            PostReceiptResult.Success(stockCount, jobCount)
        }
    }

    suspend fun recordSupplierReturn(
        receiptId: Long,
        inventoryItemId: Long?,
        returnQty: Int,
        creditAmountCents: Long,
        note: String
    ): Result<Unit> {
        if (returnQty <= 0 || creditAmountCents < 0L) {
            return Result.failure(IllegalArgumentException("Enter a valid return quantity and credit amount."))
        }
        return db.withTransaction {
            val receipt = db.supplierReceiptDao().getReceiptById(receiptId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("Receipt not found."))
            if (inventoryItemId != null) {
                val item = db.inventoryDao().getById(inventoryItemId)
                if (item != null) {
                    if (item.quantityOnHand < returnQty) {
                        return@withTransaction Result.failure(
                            IllegalStateException("Cannot return $returnQty units; only ${item.quantityOnHand} on hand.")
                        )
                    }
                    val newQty = item.quantityOnHand - returnQty
                    db.inventoryDao().update(item.copy(quantityOnHand = newQty))
                    db.stockMovementDao().insert(
                        StockMovementEntity(
                            itemId = item.id,
                            itemNameSnapshot = item.name,
                            deltaQty = -returnQty,
                            previousQty = item.quantityOnHand,
                            newQty = newQty,
                            unitCostCents = creditAmountCents / returnQty,
                            reason = "SUPPLIER_RETURN",
                            referenceCode = receipt.receiptReference.ifBlank { "SR-${receipt.id}" },
                            note = note.ifBlank { "Supplier return/credit (${MoneyFormat.centsToDollars(creditAmountCents)})" }
                        )
                    )
                }
            }
            val updatedNotes = buildString {
                if (receipt.notes.isNotBlank()) appendLine(receipt.notes)
                append("Supplier Return/Credit: qty $returnQty, credit ${MoneyFormat.centsToDollars(creditAmountCents)}")
                if (note.isNotBlank()) append(" — $note")
            }
            db.supplierReceiptDao().updateReceipt(
                receipt.copy(
                    status = "RETURN_ADJUSTED",
                    notes = updatedNotes
                )
            )
            Result.success(Unit)
        }
    }

    // endregion

    // region Operating Expenses

    suspend fun addOperatingExpense(
        category: String,
        amountCents: Long,
        note: String,
        expenseDateMillis: Long = System.currentTimeMillis()
    ): Result<Long> {
        if (amountCents <= 0L) {
            return Result.failure(IllegalArgumentException("Expense amount must be greater than $0.00."))
        }
        val id = db.operatingExpenseDao().insertExpense(
            OperatingExpenseEntity(
                expenseDateMillis = expenseDateMillis,
                category = category,
                amountCents = amountCents,
                note = note.trim()
            )
        )
        return Result.success(id)
    }

    suspend fun deleteOperatingExpense(expense: OperatingExpenseEntity) {
        db.operatingExpenseDao().deleteExpense(expense)
    }

    // endregion
}
