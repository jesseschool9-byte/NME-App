package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceEquipmentUnit
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.NmeDatabase
import com.example.data.db.completedEquipmentCount
import com.example.data.db.resolvedEquipmentUnits
import com.example.data.db.toggleEquipmentUnitCompleted
import com.example.data.db.OperatingExpenseEntity
import com.example.data.db.PaymentEntity
import com.example.data.db.PaymentMethod
import com.example.data.db.StockMovementEntity
import com.example.data.db.SupplierReceiptEntity
import com.example.data.db.SupplierReceiptLineEntity
import com.example.data.io.BackupRestoreManager
import com.example.data.io.BackupSummary
import com.example.data.io.CsvDuplicateResolution
import com.example.data.io.CsvImportPreview
import com.example.data.io.CsvInventoryManager
import com.example.data.io.EquipmentTagFormat
import com.example.data.io.EquipmentTagQrGenerator
import com.example.data.io.ParsedReceiptDraft
import com.example.data.io.PdfInvoiceGenerator
import com.example.data.io.ReceiptOcrParser
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.ShopSettings
import com.example.data.repo.FinalizeInvoiceResult
import com.example.data.repo.InsufficientStockResolution
import com.example.data.repo.PostReceiptResult
import com.example.data.repo.ShopRepository
import com.example.data.repo.StockShortage
import com.example.domain.PnlCalculator
import com.example.domain.PnlSummary
import com.example.domain.ReportPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PendingShortagePrompt(
    val invoiceId: Long,
    val shortages: List<StockShortage>,
    val noChargeReason: String? = null
)

data class PendingDuplicateReceiptPrompt(
    val receipt: SupplierReceiptEntity,
    val lines: List<SupplierReceiptLineEntity>,
    val existingRef: String
)

class ShopViewModel(application: Application) : AndroidViewModel(application) {

    private val db = NmeDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    val localDatabase: NmeDatabase get() = db
    val localSettingsStore: SettingsStore get() = settingsStore
    val repository = ShopRepository(db, settingsStore)

    val settings: StateFlow<ShopSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ShopSettings())

    val customerAccounts: StateFlow<List<CustomerAccountEntity>> = repository.customerAccountsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val inventory: StateFlow<List<InventoryItemEntity>> = repository.inventoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val stockMovements: StateFlow<List<StockMovementEntity>> = repository.stockMovementsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val invoices: StateFlow<List<JobInvoiceEntity>> = repository.invoicesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allLineItems: StateFlow<List<InvoiceLineItemEntity>> = repository.allLineItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val payments: StateFlow<List<PaymentEntity>> = repository.paymentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val supplierReceipts: StateFlow<List<SupplierReceiptEntity>> = repository.supplierReceiptsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val supplierReceiptLines: StateFlow<List<SupplierReceiptLineEntity>> = repository.supplierReceiptLinesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val expenses: StateFlow<List<OperatingExpenseEntity>> = repository.expensesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // P&L & Bookkeeper Filter state (defaults to Weekly for end-of-week tax & cash pull)
    private val _reportPeriod = MutableStateFlow(ReportPeriod.WEEKLY)
    val reportPeriod: StateFlow<ReportPeriod> = _reportPeriod.asStateFlow()

    private val _reportAnchorMillis = MutableStateFlow(System.currentTimeMillis())
    val reportAnchorMillis: StateFlow<Long> = _reportAnchorMillis.asStateFlow()

    private val _customRangeMillis = MutableStateFlow(
        PnlCalculator.computeRange(ReportPeriod.WEEKLY, System.currentTimeMillis()).let {
            it.startMillis to (it.endExclusiveMillis - 1L)
        }
    )
    val customRangeMillis: StateFlow<Pair<Long, Long>> = _customRangeMillis.asStateFlow()

    val pnlSummary: StateFlow<PnlSummary> = combine(
        _reportPeriod,
        _reportAnchorMillis,
        _customRangeMillis,
        invoices,
        allLineItems,
        payments,
        expenses
    ) { arr ->
        val period = arr[0] as ReportPeriod
        val anchor = arr[1] as Long
        @Suppress("UNCHECKED_CAST")
        val customBounds = arr[2] as Pair<Long, Long>
        @Suppress("UNCHECKED_CAST")
        val invList = arr[3] as List<JobInvoiceEntity>
        @Suppress("UNCHECKED_CAST")
        val lineList = arr[4] as List<InvoiceLineItemEntity>
        @Suppress("UNCHECKED_CAST")
        val payList = arr[5] as List<PaymentEntity>
        @Suppress("UNCHECKED_CAST")
        val expList = arr[6] as List<OperatingExpenseEntity>

        val range = if (period == ReportPeriod.CUSTOM) {
            PnlCalculator.computeCustomRange(customBounds.first, customBounds.second)
        } else {
            PnlCalculator.computeRange(period, anchor)
        }
        PnlCalculator.computePnl(period, range, invList, lineList, payList, expList)
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        PnlCalculator.computePnl(
            ReportPeriod.WEEKLY,
            PnlCalculator.computeRange(ReportPeriod.WEEKLY, System.currentTimeMillis()),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList()
        )
    )

    // Active modal / transient prompts
    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val _previewPdfFile = MutableStateFlow<Pair<File, String>?>(null)
    val previewPdfFile: StateFlow<Pair<File, String>?> = _previewPdfFile.asStateFlow()

    private val _pendingShortage = MutableStateFlow<PendingShortagePrompt?>(null)
    val pendingShortage: StateFlow<PendingShortagePrompt?> = _pendingShortage.asStateFlow()

    private val _pendingDuplicateReceipt = MutableStateFlow<PendingDuplicateReceiptPrompt?>(null)
    val pendingDuplicateReceipt: StateFlow<PendingDuplicateReceiptPrompt?> = _pendingDuplicateReceipt.asStateFlow()

    private val _csvPreview = MutableStateFlow<CsvImportPreview?>(null)
    val csvPreview: StateFlow<CsvImportPreview?> = _csvPreview.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _pendingScannedInvoiceId = MutableStateFlow<Long?>(null)
    val pendingScannedInvoiceId: StateFlow<Long?> = _pendingScannedInvoiceId.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureInitialDemoSeeded()
        }
    }

    fun emitMessage(msg: String) {
        _snackbarMessages.tryEmit(msg)
    }

    // region Settings & Demo

    fun saveSettings(updated: ShopSettings) {
        viewModelScope.launch {
            settingsStore.saveSettings(updated)
            emitMessage("Settings saved.")
        }
    }

    fun clearDemoAndGoLive() {
        viewModelScope.launch {
            repository.clearDemoDataAndGoLive()
            emitMessage("Demo records cleared. Live shop mode active.")
        }
    }

    fun reloadDemoData() {
        viewModelScope.launch {
            repository.reloadDemoData()
            emitMessage("Sample demo records reloaded.")
        }
    }

    // endregion

    // region Inventory Actions

    fun saveInventoryItem(item: InventoryItemEntity, onSaved: (Long) -> Unit = {}) {
        viewModelScope.launch {
            repository.saveInventoryItemWithDraftSync(item)
                .onSuccess { (id, updatedDraftCount) ->
                    val syncNote = when (updatedDraftCount) {
                        0 -> ""
                        1 -> " (updated 1 draft invoice)"
                        else -> " (updated $updatedDraftCount draft invoices)"
                    }
                    emitMessage("Saved \"${item.name}\"$syncNote.")
                    onSaved(id)
                }
                .onFailure { err ->
                    emitMessage(err.message ?: "Unable to save inventory item.")
                }
        }
    }

    fun adjustStock(itemId: Long, delta: Int, note: String = "") {
        viewModelScope.launch {
            repository.adjustStock(itemId, delta, note = note)
                .onSuccess { updated ->
                    val sign = if (delta > 0) "+$delta" else "$delta"
                    emitMessage("${updated.name}: $sign (On hand: ${updated.quantityOnHand})")
                }
                .onFailure { err ->
                    emitMessage(err.message ?: "Unable to adjust stock.")
                }
        }
    }

    fun deleteInventoryItem(item: InventoryItemEntity) {
        viewModelScope.launch {
            repository.deleteInventoryItem(item)
            emitMessage("Deleted \"${item.name}\".")
        }
    }

    // endregion

    // region Customer Accounts

    fun saveCustomerAccount(
        account: CustomerAccountEntity,
        invoiceIdsToLink: List<Long> = emptyList(),
        onSaved: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.saveCustomerAccount(account)
                .onSuccess { id ->
                    var linked = 0
                    if (invoiceIdsToLink.isNotEmpty()) {
                        linked = repository.linkInvoicesToAccount(id, invoiceIdsToLink).getOrDefault(0)
                    }
                    val suffix = when {
                        linked == 1 -> " and linked 1 invoice."
                        linked > 1 -> " and linked $linked invoices."
                        else -> "."
                    }
                    emitMessage("Saved customer account \"${account.name}\"$suffix")
                    onSaved(id)
                }
                .onFailure { emitMessage(it.message ?: "Unable to save customer account.") }
        }
    }

    fun linkInvoicesToAccount(
        accountId: Long,
        invoiceIds: List<Long>,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.linkInvoicesToAccount(accountId, invoiceIds)
                .onSuccess { count ->
                    emitMessage(
                        when (count) {
                            0 -> "Selected invoices were already linked to this account."
                            1 -> "Attached 1 invoice to customer account."
                            else -> "Attached $count invoices to customer account."
                        }
                    )
                    onDone()
                }
                .onFailure { emitMessage(it.message ?: "Unable to attach invoices to account.") }
        }
    }

    fun unlinkInvoiceFromAccount(invoiceId: Long) {
        viewModelScope.launch {
            repository.unlinkInvoiceFromAccount(invoiceId)
                .onSuccess { emitMessage("Detached invoice from customer account.") }
                .onFailure { emitMessage(it.message ?: "Unable to detach invoice.") }
        }
    }

    fun createPreviousAccountInvoice(
        accountId: Long,
        customInvoiceNumber: String,
        invoiceDateMillis: Long,
        description: String,
        equipmentSummary: String,
        totalCents: Long,
        amountPaidCents: Long,
        paymentMethod: PaymentMethod,
        notes: String,
        onCreated: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.createPreviousAccountInvoice(
                accountId = accountId,
                customInvoiceNumber = customInvoiceNumber,
                invoiceDateMillis = invoiceDateMillis,
                description = description,
                equipmentSummary = equipmentSummary,
                totalCents = totalCents,
                amountPaidCents = amountPaidCents,
                paymentMethod = paymentMethod,
                notes = notes
            )
                .onSuccess { id ->
                    emitMessage("Added previous invoice to customer account.")
                    onCreated(id)
                }
                .onFailure { emitMessage(it.message ?: "Unable to add previous invoice.") }
        }
    }

    fun deleteCustomerAccount(account: CustomerAccountEntity) {
        viewModelScope.launch {
            repository.deleteCustomerAccount(account)
            emitMessage("Deleted customer account \"${account.name}\".")
        }
    }

    // endregion

    // region Job & Invoice Actions

    fun createNewDraftJob(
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
        equipmentUnits: List<InvoiceEquipmentUnit> = emptyList(),
        onCreated: (Long) -> Unit
    ) {
        viewModelScope.launch {
            val id = repository.createNewDraftJob(
                customerName = customerName,
                customerPhone = customerPhone,
                customerAddress = customerAddress,
                equipmentMakeModel = equipmentMakeModel,
                serialNumber = serialNumber,
                requestedWork = requestedWork,
                repairDescription = repairDescription,
                internalNotes = internalNotes,
                customerAccountId = customerAccountId,
                taxProfile = taxProfile,
                customTaxRateBps = customTaxRateBps,
                taxExemptionCertRef = taxExemptionCertRef,
                saveAsCustomerAccount = saveAsCustomerAccount,
                equipmentUnits = equipmentUnits
            )
            val count = equipmentUnits.size.coerceAtLeast(1)
            emitMessage(
                if (count > 1) "Created new job draft ($count pieces of equipment)."
                else "Created new job draft."
            )
            onCreated(id)
        }
    }

    fun updateInvoiceTaxProfile(
        invoiceId: Long,
        taxProfile: CustomerTaxProfile,
        customTaxRateBps: Int? = null,
        taxExemptionCertRef: String = ""
    ) {
        viewModelScope.launch {
            repository.updateInvoiceTaxProfile(invoiceId, taxProfile, customTaxRateBps, taxExemptionCertRef)
                .onSuccess { emitMessage("Updated invoice tax profile.") }
                .onFailure { emitMessage(it.message ?: "Unable to update tax profile.") }
        }
    }

    fun updateJobDetails(invoice: JobInvoiceEntity) {
        viewModelScope.launch {
            repository.updateJobDetails(invoice)
            emitMessage("Job details updated.")
        }
    }

    fun toggleEquipmentUnitCompleted(invoice: JobInvoiceEntity, unitIndex: Int) {
        viewModelScope.launch {
            val updated = invoice.toggleEquipmentUnitCompleted(unitIndex)
            val units = updated.resolvedEquipmentUnits()
            if (unitIndex !in units.indices) return@launch
            repository.updateJobDetails(updated)
            val unit = units[unitIndex]
            val unitName = unit.makeModel.ifBlank { "Unit #${unitIndex + 1}" }
            val doneCount = updated.completedEquipmentCount()
            val progress = if (units.size > 1) " ($doneCount/${units.size} done)" else ""
            emitMessage(
                if (unit.isCompleted) {
                    "Marked \"$unitName\" done$progress."
                } else {
                    "Marked \"$unitName\" not done$progress."
                }
            )
        }
    }

    fun deleteDraftInvoice(invoice: JobInvoiceEntity, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteDraftInvoice(invoice)
                .onSuccess {
                    emitMessage("Draft ${invoice.invoiceNumber} deleted.")
                    onDeleted()
                }
                .onFailure { emitMessage(it.message ?: "Unable to delete invoice.") }
        }
    }

    fun addInvoiceLine(line: InvoiceLineItemEntity) {
        viewModelScope.launch {
            repository.addInvoiceLine(line)
                .onSuccess { emitMessage("Added line: ${line.description}") }
                .onFailure { emitMessage(it.message ?: "Unable to add line item.") }
        }
    }

    fun updateInvoiceLine(line: InvoiceLineItemEntity) {
        viewModelScope.launch {
            repository.updateInvoiceLine(line)
                .onSuccess { emitMessage("Updated line: ${line.description}") }
                .onFailure { emitMessage(it.message ?: "Unable to update line.") }
        }
    }

    fun removeInvoiceLine(line: InvoiceLineItemEntity) {
        viewModelScope.launch {
            repository.removeInvoiceLine(line)
                .onSuccess { emitMessage("Removed line item.") }
                .onFailure { emitMessage(it.message ?: "Unable to remove line.") }
        }
    }

    fun finalizeInvoice(invoiceId: Long, resolution: InsufficientStockResolution? = null) {
        viewModelScope.launch {
            when (val result = repository.finalizeInvoice(invoiceId, resolution)) {
                is FinalizeInvoiceResult.Success -> {
                    _pendingShortage.value = null
                    emitMessage("Invoice finalized. Stock and COGS updated once.")
                }
                is FinalizeInvoiceResult.AlreadyFinalized -> {
                    _pendingShortage.value = null
                    emitMessage("Invoice was already finalized (duplicate posting blocked).")
                }
                is FinalizeInvoiceResult.InsufficientStock -> {
                    _pendingShortage.value = PendingShortagePrompt(invoiceId, result.shortages)
                }
                is FinalizeInvoiceResult.Error -> {
                    emitMessage(result.message)
                }
            }
        }
    }

    fun finalizeNoChargeInvoice(
        invoiceId: Long,
        reason: String,
        resolution: InsufficientStockResolution? = null
    ) {
        viewModelScope.launch {
            when (val result = repository.finalizeNoChargeInvoice(invoiceId, reason, resolution)) {
                is FinalizeInvoiceResult.Success -> {
                    _pendingShortage.value = null
                    emitMessage("Invoice finalized as No Charge ($0.00).")
                }
                is FinalizeInvoiceResult.AlreadyFinalized -> {
                    _pendingShortage.value = null
                    emitMessage("Invoice was already finalized (duplicate posting blocked).")
                }
                is FinalizeInvoiceResult.InsufficientStock -> {
                    _pendingShortage.value = PendingShortagePrompt(
                        invoiceId = invoiceId,
                        shortages = result.shortages,
                        noChargeReason = reason
                    )
                }
                is FinalizeInvoiceResult.Error -> {
                    emitMessage(result.message)
                }
            }
        }
    }

    fun dismissShortagePrompt() {
        _pendingShortage.value = null
    }

    fun recordPayment(
        invoiceId: Long,
        amountCents: Long,
        method: PaymentMethod,
        isRefund: Boolean,
        referenceNote: String
    ) {
        viewModelScope.launch {
            repository.recordPayment(
                invoiceId = invoiceId,
                amountCents = amountCents,
                method = method,
                isRefund = isRefund,
                referenceNote = referenceNote
            ).onSuccess {
                emitMessage(if (isRefund) "Refund recorded." else "Payment recorded.")
            }.onFailure {
                emitMessage(it.message ?: "Unable to record payment.")
            }
        }
    }

    fun voidPayment(payment: PaymentEntity) {
        viewModelScope.launch {
            repository.voidPayment(payment)
                .onSuccess { emitMessage("Payment voided.") }
                .onFailure { emitMessage(it.message ?: "Unable to void payment.") }
        }
    }

    fun recordCustomerReturnOrAdjustment(
        invoiceId: Long,
        description: String,
        returnQty: Int,
        unitRefundCents: Long,
        unitCostReversalCents: Long,
        inventoryItemId: Long?,
        restockInventory: Boolean,
        isTaxable: Boolean
    ) {
        viewModelScope.launch {
            repository.recordCustomerReturnOrAdjustment(
                invoiceId = invoiceId,
                description = description,
                returnQuantity = returnQty,
                unitRefundPriceCents = unitRefundCents,
                unitCostReversalCents = unitCostReversalCents,
                inventoryItemId = inventoryItemId,
                restockInventory = restockInventory,
                isTaxable = isTaxable
            ).onSuccess {
                emitMessage("Documented adjustment/return posted.")
            }.onFailure {
                emitMessage(it.message ?: "Unable to post adjustment.")
            }
        }
    }

    fun voidFinalizedInvoice(invoiceId: Long, restockParts: Boolean) {
        viewModelScope.launch {
            repository.voidFinalizedInvoice(invoiceId, restockParts)
                .onSuccess { emitMessage("Invoice marked VOIDED. History preserved.") }
                .onFailure { emitMessage(it.message ?: "Unable to void invoice.") }
        }
    }

    fun createStandaloneCustomerRefund(
        customerName: String,
        customerPhone: String,
        customerAddress: String,
        itemDescription: String,
        serialNumber: String,
        reasonNote: String,
        refundSubtotalCents: Long,
        includeTax: Boolean,
        taxProfile: CustomerTaxProfile,
        customTaxRateBps: Int?,
        taxExemptionCertRef: String,
        customerAccountId: Long?,
        issuePayoutNow: Boolean,
        refundMethod: PaymentMethod,
        payoutReferenceNote: String,
        restockInventoryItemId: Long?,
        unitCostReversalCents: Long,
        internalNotes: String,
        onCreated: (Long) -> Unit
    ) {
        viewModelScope.launch {
            repository.createStandaloneCustomerRefund(
                customerName = customerName,
                customerPhone = customerPhone,
                customerAddress = customerAddress,
                itemDescription = itemDescription,
                serialNumber = serialNumber,
                reasonNote = reasonNote,
                refundSubtotalCents = refundSubtotalCents,
                includeTax = includeTax,
                taxProfile = taxProfile,
                customTaxRateBps = customTaxRateBps,
                taxExemptionCertRef = taxExemptionCertRef,
                customerAccountId = customerAccountId,
                issuePayoutNow = issuePayoutNow,
                refundMethod = refundMethod,
                payoutReferenceNote = payoutReferenceNote,
                restockInventoryItemId = restockInventoryItemId,
                unitCostReversalCents = unitCostReversalCents,
                internalNotes = internalNotes
            ).onSuccess { id ->
                emitMessage(
                    if (issuePayoutNow) "Customer refund recorded and payout posted."
                    else "Customer refund credit recorded (payout pending)."
                )
                onCreated(id)
            }.onFailure { err ->
                emitMessage(err.message ?: "Unable to record customer refund.")
            }
        }
    }

    fun generateAndPreviewInvoicePdf(invoice: JobInvoiceEntity, isPaymentReceipt: Boolean) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val lines = allLineItems.value.filter { it.invoiceId == invoice.id }
                val invPayments = payments.value.filter { it.invoiceId == invoice.id }
                val pdfFile = withContext(Dispatchers.IO) {
                    PdfInvoiceGenerator.generateCustomerInvoicePdf(
                        context = getApplication(),
                        settings = settings.value,
                        invoice = invoice,
                        lines = lines,
                        payments = invPayments,
                        isPaymentReceipt = isPaymentReceipt
                    )
                }
                val isRefundDoc = invoice.totalCents < 0L
                val title = when {
                    isRefundDoc -> "Refund Receipt ${invoice.invoiceNumber}"
                    isPaymentReceipt -> "Receipt ${invoice.invoiceNumber}"
                    else -> "Invoice ${invoice.invoiceNumber}"
                }
                _previewPdfFile.value = pdfFile to title
            } catch (e: Exception) {
                emitMessage("PDF error: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun generateAndPreviewPnlPdf() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val summary = pnlSummary.value
                val pdfFile = withContext(Dispatchers.IO) {
                    PdfInvoiceGenerator.generatePnlSummaryPdf(
                        context = getApplication(),
                        settings = settings.value,
                        summary = summary
                    )
                }
                _previewPdfFile.value = pdfFile to "P&L ${summary.range.displayLabel}"
            } catch (e: Exception) {
                emitMessage("PDF error: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun generateAndPreviewSalesReportPdf() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val summary = pnlSummary.value
                val invMap = invoices.value.associateBy { it.id }
                val pdfFile = withContext(Dispatchers.IO) {
                    PdfInvoiceGenerator.generateSalesAndBookkeeperPdf(
                        context = getApplication(),
                        settings = settings.value,
                        summary = summary,
                        invoicesById = invMap
                    )
                }
                _previewPdfFile.value = pdfFile to "Sales & Bookkeeper ${summary.range.displayLabel}"
            } catch (e: Exception) {
                emitMessage("PDF error: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun generateAndPreviewEquipmentTagPdf(
        invoice: JobInvoiceEntity,
        format: EquipmentTagFormat,
        tagBannerNote: String = "",
        unitIndex: Int? = 0,
        unitIndices: List<Int>? = null
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val units = invoice.resolvedEquipmentUnits()
                val targetIndices = EquipmentTagQrGenerator.resolveTargetUnitIndices(
                    totalUnits = units.size,
                    unitIndices = unitIndices,
                    unitIndex = unitIndex
                )
                val pdfFile = withContext(Dispatchers.IO) {
                    EquipmentTagQrGenerator.generateEquipmentTagPdf(
                        context = getApplication(),
                        settings = settings.value,
                        invoice = invoice,
                        format = format,
                        tagBannerNote = tagBannerNote,
                        unitIndex = unitIndex,
                        unitIndices = targetIndices
                    )
                }
                val tagTitle = when {
                    targetIndices.size == units.size && units.size > 1 ->
                        "All ${units.size} Equipment Tags • ${invoice.jobNumber} (${invoice.invoiceNumber})"
                    targetIndices.size > 1 ->
                        "${targetIndices.size} of ${units.size} Equipment Tags • ${invoice.jobNumber} (${invoice.invoiceNumber})"
                    units.size > 1 ->
                        "Tag ${targetIndices.first() + 1} of ${units.size} • ${invoice.jobNumber} (${invoice.invoiceNumber})"
                    else -> "Equipment Tag ${invoice.jobNumber} (${invoice.invoiceNumber})"
                }
                _previewPdfFile.value = pdfFile to tagTitle
            } catch (e: Exception) {
                emitMessage("Tag PDF error: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun openInvoiceFromQrScan(rawScan: String): Boolean {
        val match = EquipmentTagQrGenerator.findMatchingInvoice(rawScan, invoices.value)
        return if (match != null) {
            _pendingScannedInvoiceId.value = match.id
            emitMessage("Opened ${match.invoiceNumber} (${match.customerName.ifBlank { match.jobNumber }}).")
            true
        } else {
            emitMessage("No invoice matched tag \"${rawScan.take(32)}\".")
            false
        }
    }

    fun consumePendingScannedInvoiceId() {
        _pendingScannedInvoiceId.value = null
    }

    fun dismissPdfPreview() {
        _previewPdfFile.value = null
    }

    // endregion

    // region Supplier Receipts

    fun scanReceiptUri(uri: Uri, displayName: String, onParsed: (ParsedReceiptDraft) -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val parsed = ReceiptOcrParser.importAndScanUri(getApplication(), uri, displayName)
                onParsed(parsed)
                emitMessage("On-device OCR complete. Review every line before posting.")
            } catch (e: Exception) {
                emitMessage("Could not read receipt (${e.message}). Enter lines manually.")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun postSupplierReceipt(
        receipt: SupplierReceiptEntity,
        lines: List<SupplierReceiptLineEntity>,
        allowDuplicateOverride: Boolean = false,
        onPosted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            when (val res = repository.postSupplierReceipt(receipt, lines, allowDuplicateOverride)) {
                is PostReceiptResult.Success -> {
                    _pendingDuplicateReceipt.value = null
                    emitMessage("Receipt posted: ${res.stockLinesPosted} stock line(s), ${res.directJobLinesPosted} direct-to-job line(s).")
                    onPosted()
                }
                is PostReceiptResult.DuplicateDetected -> {
                    _pendingDuplicateReceipt.value = PendingDuplicateReceiptPrompt(receipt, lines, res.existingReceiptRef)
                }
                is PostReceiptResult.Error -> {
                    emitMessage(res.message)
                }
            }
        }
    }

    fun dismissDuplicateReceiptPrompt() {
        _pendingDuplicateReceipt.value = null
    }

    fun recordSupplierReturn(
        receiptId: Long,
        inventoryItemId: Long?,
        returnQty: Int,
        creditCents: Long,
        note: String
    ) {
        viewModelScope.launch {
            repository.recordSupplierReturn(receiptId, inventoryItemId, returnQty, creditCents, note)
                .onSuccess { emitMessage("Supplier return/credit recorded.") }
                .onFailure { emitMessage(it.message ?: "Unable to record supplier return.") }
        }
    }

    // endregion

    // region Profit & Loss & Expenses

    fun setReportPeriod(period: ReportPeriod) {
        _reportPeriod.value = period
    }

    fun setCustomReportRange(startMillis: Long, endInclusiveMillis: Long) {
        _customRangeMillis.value = startMillis to endInclusiveMillis
        _reportPeriod.value = ReportPeriod.CUSTOM
    }

    fun shiftReportDate(direction: Int) {
        if (_reportPeriod.value == ReportPeriod.CUSTOM) {
            val (s, e) = _customRangeMillis.value
            val spanDays = (((e - s) / 86_400_000L) + 1L).coerceAtLeast(1L)
            val shiftMs = spanDays * 86_400_000L * direction
            _customRangeMillis.value = (s + shiftMs) to (e + shiftMs)
        } else {
            _reportAnchorMillis.value = PnlCalculator.shiftAnchor(
                _reportPeriod.value,
                _reportAnchorMillis.value,
                direction
            )
        }
    }

    fun resetReportToToday() {
        val now = System.currentTimeMillis()
        _reportAnchorMillis.value = now
        if (_reportPeriod.value == ReportPeriod.CUSTOM) {
            val week = PnlCalculator.computeRange(ReportPeriod.WEEKLY, now)
            _customRangeMillis.value = week.startMillis to (week.endExclusiveMillis - 1L)
        }
    }

    fun addOperatingExpense(category: String, amountCents: Long, note: String, dateMillis: Long = System.currentTimeMillis()) {
        viewModelScope.launch {
            repository.addOperatingExpense(category, amountCents, note, dateMillis)
                .onSuccess { emitMessage("Operating expense added.") }
                .onFailure { emitMessage(it.message ?: "Unable to add expense.") }
        }
    }

    fun deleteOperatingExpense(expense: OperatingExpenseEntity) {
        viewModelScope.launch {
            repository.deleteOperatingExpense(expense)
            emitMessage("Expense deleted.")
        }
    }

    // endregion

    // region CSV & Full ZIP Backup/Restore

    fun exportInventoryCsvToUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val csv = CsvInventoryManager.exportInventoryToCsv(inventory.value)
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                }
                emitMessage("Exported ${inventory.value.size} inventory items to CSV.")
            } catch (e: Exception) {
                emitMessage("CSV export failed: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportPnlCsvToUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val csv = CsvInventoryManager.exportPnlToCsv(pnlSummary.value)
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                }
                emitMessage("Exported P&L & Bookkeeper summary CSV.")
            } catch (e: Exception) {
                emitMessage("P&L CSV export failed: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportSalesLedgerCsvToUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val csv = CsvInventoryManager.exportSalesLedgerToCsv(pnlSummary.value)
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                }
                emitMessage("Exported ${pnlSummary.value.bookkeeperInvoices.size} paid/refunded bookkeeper invoice(s) to CSV.")
            } catch (e: Exception) {
                emitMessage("Sales CSV export failed: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun previewCsvFromUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                }
                val preview = CsvInventoryManager.previewInventoryCsv(text, inventory.value)
                _csvPreview.value = preview
            } catch (e: Exception) {
                emitMessage("Failed to read CSV: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun confirmCsvImport(resolution: CsvDuplicateResolution) {
        val preview = _csvPreview.value ?: return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val count = CsvInventoryManager.applyImportPreview(db, preview, resolution)
                _csvPreview.value = null
                emitMessage("Imported $count inventory item(s) from CSV.")
            } catch (e: Exception) {
                emitMessage("CSV import error: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun dismissCsvPreview() {
        _csvPreview.value = null
    }

    fun exportFullBackupToUri(uri: Uri, onComplete: (BackupSummary) -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val summary = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        BackupRestoreManager.exportFullBackupZip(getApplication(), db, settingsStore, out)
                    } ?: throw IllegalStateException("Could not open backup destination.")
                }
                emitMessage("Full backup saved (${summary.inventoryCount} items, ${summary.invoiceCount} invoices, ${summary.attachmentFileCount} receipts).")
                onComplete(summary)
            } catch (e: Exception) {
                emitMessage("Backup export failed: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun restoreFullBackupFromUri(uri: Uri, onComplete: (BackupSummary) -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val summary = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        BackupRestoreManager.restoreFullBackupZip(getApplication(), db, settingsStore, input)
                    } ?: throw IllegalStateException("Could not open backup file.")
                }
                emitMessage("Restored ${summary.inventoryCount} items, ${summary.invoiceCount} invoices, ${summary.attachmentFileCount} receipt files.")
                onComplete(summary)
            } catch (e: Exception) {
                emitMessage("Backup restore failed: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    // endregion
}
