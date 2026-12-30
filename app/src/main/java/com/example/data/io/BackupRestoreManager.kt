package com.example.data.io

import android.content.Context
import androidx.room.withTransaction
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.NmeDatabase
import com.example.data.db.OperatingExpenseEntity
import com.example.data.db.PaymentEntity
import com.example.data.db.StockMovementEntity
import com.example.data.db.SupplierReceiptEntity
import com.example.data.db.SupplierReceiptLineEntity
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.ShopSettings
import com.example.domain.PricingMode
import com.example.domain.RoundingStrategy
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupSummary(
    val inventoryCount: Int,
    val invoiceCount: Int,
    val paymentCount: Int,
    val receiptCount: Int,
    val expenseCount: Int,
    val attachmentFileCount: Int,
    val exportedAtMillis: Long
)

/**
 * Full portable ZIP backup & restore including all database records, settings,
 * markup tiers, and retained supplier receipt images/PDFs.
 */
object BackupRestoreManager {

    private const val BACKUP_JSON_ENTRY = "nme_backup.json"
    private const val RECEIPTS_DIR_NAME = "receipts"

    suspend fun exportFullBackupZip(
        context: Context,
        db: NmeDatabase,
        settingsStore: SettingsStore,
        outputStream: OutputStream
    ): BackupSummary {
        val settings = settingsStore.currentSettings()
        val customerAccounts = db.customerAccountDao().getAll()
        val inventory = db.inventoryDao().getAll()
        val movements = db.stockMovementDao().getAll()
        val invoices = db.jobInvoiceDao().getAllInvoices()
        val lineItems = db.jobInvoiceDao().getAllLineItems()
        val payments = db.paymentDao().getAllPayments()
        val receipts = db.supplierReceiptDao().getAllReceipts()
        val receiptLines = db.supplierReceiptDao().getAllLines()
        val expenses = db.operatingExpenseDao().getAllExpenses()
        val now = System.currentTimeMillis()

        val root = JSONObject().apply {
            put("version", 2)
            put("exportedAtMillis", now)
            put("settings", serializeSettings(settings))
            put("customerAccounts", JSONArray().apply {
                customerAccounts.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("phone", c.phone)
                        put("address", c.address)
                        put("taxProfile", c.taxProfile)
                        put("customTaxRateBps", c.customTaxRateBps ?: JSONObject.NULL)
                        put("exemptionCertRef", c.exemptionCertRef)
                        put("notes", c.notes)
                        put("createdAtMillis", c.createdAtMillis)
                        put("isDemo", c.isDemo)
                    })
                }
            })
            put("inventory", JSONArray().apply {
                inventory.forEach { item ->
                    put(JSONObject().apply {
                        put("id", item.id)
                        put("name", item.name)
                        put("barcode", item.barcode)
                        put("partNumber", item.partNumber)
                        put("binLocation", item.binLocation)
                        put("vendor", item.vendor)
                        put("category", item.category)
                        put("notes", item.notes)
                        put("quantityOnHand", item.quantityOnHand)
                        put("minStockAlert", item.minStockAlert)
                        put("purchaseCostCents", item.purchaseCostCents)
                        if (item.targetMarginOverrideBps == null) put("targetMarginOverrideBps", JSONObject.NULL)
                        else put("targetMarginOverrideBps", item.targetMarginOverrideBps)
                        put("actualSellingPriceCents", item.actualSellingPriceCents)
                        put("isPriceOverridden", item.isPriceOverridden)
                        put("lastCostUpdateMillis", item.lastCostUpdateMillis)
                        put("isDemo", item.isDemo)
                    })
                }
            })
            put("stockMovements", JSONArray().apply {
                movements.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("itemId", m.itemId)
                        put("itemNameSnapshot", m.itemNameSnapshot)
                        put("deltaQty", m.deltaQty)
                        put("previousQty", m.previousQty)
                        put("newQty", m.newQty)
                        put("unitCostCents", m.unitCostCents)
                        put("reason", m.reason)
                        put("referenceCode", m.referenceCode)
                        put("note", m.note)
                        put("timestampMillis", m.timestampMillis)
                        put("isDemo", m.isDemo)
                    })
                }
            })
            put("invoices", JSONArray().apply {
                invoices.forEach { inv ->
                    put(JSONObject().apply {
                        put("id", inv.id)
                        put("jobNumber", inv.jobNumber)
                        put("invoiceNumber", inv.invoiceNumber)
                        put("customerAccountId", inv.customerAccountId ?: JSONObject.NULL)
                        put("customerName", inv.customerName)
                        put("customerPhone", inv.customerPhone)
                        put("customerAddress", inv.customerAddress)
                        put("equipmentMakeModel", inv.equipmentMakeModel)
                        put("serialNumber", inv.serialNumber)
                        put("requestedWork", inv.requestedWork)
                        put("equipmentItemsJson", inv.equipmentItemsJson)
                        put("repairDescription", inv.repairDescription)
                        put("internalNotes", inv.internalNotes)
                        put("jobStatus", inv.jobStatus)
                        put("invoiceState", inv.invoiceState)
                        put("paymentStatus", inv.paymentStatus)
                        put("taxProfileType", inv.taxProfileType)
                        put("taxProfileLabel", inv.taxProfileLabel)
                        put("taxExemptionCertRef", inv.taxExemptionCertRef)
                        put("taxRateBps", inv.taxRateBps)
                        put("subtotalCents", inv.subtotalCents)
                        put("taxCents", inv.taxCents)
                        put("totalCents", inv.totalCents)
                        put("totalCostCents", inv.totalCostCents)
                        put("amountPaidCents", inv.amountPaidCents)
                        put("finalizeTransactionId", inv.finalizeTransactionId ?: JSONObject.NULL)
                        put("createdAtMillis", inv.createdAtMillis)
                        put("finalizedAtMillis", inv.finalizedAtMillis ?: JSONObject.NULL)
                        put("isDemo", inv.isDemo)
                    })
                }
            })
            put("invoiceLines", JSONArray().apply {
                lineItems.forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id)
                        put("invoiceId", l.invoiceId)
                        put("lineType", l.lineType)
                        put("inventoryItemId", l.inventoryItemId ?: JSONObject.NULL)
                        put("supplierReceiptId", l.supplierReceiptId ?: JSONObject.NULL)
                        put("description", l.description)
                        put("partNumber", l.partNumber)
                        put("quantity", l.quantity)
                        put("unitPriceCents", l.unitPriceCents)
                        put("unitCostSnapshotCents", l.unitCostSnapshotCents)
                        put("isTaxable", l.isTaxable)
                        put("isBackorder", l.isBackorder)
                        put("stockDeducted", l.stockDeducted)
                    })
                }
            })
            put("payments", JSONArray().apply {
                payments.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("invoiceId", p.invoiceId)
                        put("transactionId", p.transactionId)
                        put("amountCents", p.amountCents)
                        put("method", p.method)
                        put("isRefund", p.isRefund)
                        put("isVoided", p.isVoided)
                        put("referenceNote", p.referenceNote)
                        put("paymentDateMillis", p.paymentDateMillis)
                        put("isDemo", p.isDemo)
                    })
                }
            })
            put("supplierReceipts", JSONArray().apply {
                receipts.forEach { r ->
                    put(JSONObject().apply {
                        put("id", r.id)
                        put("supplierName", r.supplierName)
                        put("receiptDateMillis", r.receiptDateMillis)
                        put("receiptReference", r.receiptReference)
                        put("imageFileName", if (r.imageLocalPath.isNotBlank()) File(r.imageLocalPath).name else "")
                        put("sourceFileName", r.sourceFileName)
                        put("subtotalCents", r.subtotalCents)
                        put("freightCents", r.freightCents)
                        put("discountCents", r.discountCents)
                        put("receiptReportedTotalCents", r.receiptReportedTotalCents)
                        put("importHash", r.importHash)
                        put("status", r.status)
                        put("notes", r.notes)
                        put("createdAtMillis", r.createdAtMillis)
                        put("isDemo", r.isDemo)
                    })
                }
            })
            put("supplierReceiptLines", JSONArray().apply {
                receiptLines.forEach { rl ->
                    put(JSONObject().apply {
                        put("id", rl.id)
                        put("receiptId", rl.receiptId)
                        put("rawOcrText", rl.rawOcrText)
                        put("partSku", rl.partSku)
                        put("description", rl.description)
                        put("quantity", rl.quantity)
                        put("unitCostCents", rl.unitCostCents)
                        put("destination", rl.destination)
                        put("stockQty", rl.stockQty)
                        put("jobQty", rl.jobQty)
                        put("targetInvoiceId", rl.targetInvoiceId ?: JSONObject.NULL)
                        put("matchedInventoryItemId", rl.matchedInventoryItemId ?: JSONObject.NULL)
                        put("calculatedRetailCents", rl.calculatedRetailCents)
                        put("overrideRetailCents", rl.overrideRetailCents ?: JSONObject.NULL)
                        put("isUncertain", rl.isUncertain)
                        put("isPosted", rl.isPosted)
                    })
                }
            })
            put("operatingExpenses", JSONArray().apply {
                expenses.forEach { e ->
                    put(JSONObject().apply {
                        put("id", e.id)
                        put("expenseDateMillis", e.expenseDateMillis)
                        put("category", e.category)
                        put("amountCents", e.amountCents)
                        put("note", e.note)
                        put("isDemo", e.isDemo)
                    })
                }
            })
        }

        var attachmentCount = 0
        ZipOutputStream(outputStream).use { zos ->
            zos.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
            zos.write(root.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            val receiptsDir = File(context.filesDir, RECEIPTS_DIR_NAME)
            if (receiptsDir.exists() && receiptsDir.isDirectory) {
                receiptsDir.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        zos.putNextEntry(ZipEntry("$RECEIPTS_DIR_NAME/${file.name}"))
                        file.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                        attachmentCount++
                    }
                }
            }
        }

        return BackupSummary(
            inventoryCount = inventory.size,
            invoiceCount = invoices.size,
            paymentCount = payments.size,
            receiptCount = receipts.size,
            expenseCount = expenses.size,
            attachmentFileCount = attachmentCount,
            exportedAtMillis = now
        )
    }

    suspend fun restoreFullBackupZip(
        context: Context,
        db: NmeDatabase,
        settingsStore: SettingsStore,
        inputStream: InputStream
    ): BackupSummary {
        var jsonText: String? = null
        val receiptsDir = File(context.filesDir, RECEIPTS_DIR_NAME).apply { mkdirs() }
        var restoredAttachments = 0

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory) {
                    if (name == BACKUP_JSON_ENTRY) {
                        jsonText = zis.bufferedReader(Charsets.UTF_8).readText()
                    } else if (name.startsWith("$RECEIPTS_DIR_NAME/")) {
                        val safeName = File(name).name
                        if (safeName.isNotBlank()) {
                            val outFile = File(receiptsDir, safeName)
                            outFile.outputStream().use { zis.copyTo(it) }
                            restoredAttachments++
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val rawJson = jsonText ?: throw IllegalArgumentException("Backup archive is missing $BACKUP_JSON_ENTRY.")
        val root = JSONObject(rawJson)
        val settings = deserializeSettings(root.getJSONObject("settings"))

        val custArr = root.optJSONArray("customerAccounts") ?: JSONArray()
        val invArr = root.optJSONArray("inventory") ?: JSONArray()
        val moveArr = root.optJSONArray("stockMovements") ?: JSONArray()
        val jobArr = root.optJSONArray("invoices") ?: JSONArray()
        val lineArr = root.optJSONArray("invoiceLines") ?: JSONArray()
        val payArr = root.optJSONArray("payments") ?: JSONArray()
        val recArr = root.optJSONArray("supplierReceipts") ?: JSONArray()
        val recLineArr = root.optJSONArray("supplierReceiptLines") ?: JSONArray()
        val expArr = root.optJSONArray("operatingExpenses") ?: JSONArray()

        db.withTransaction {
            db.paymentDao().deleteAllPayments()
            db.jobInvoiceDao().deleteAllLineItems()
            db.jobInvoiceDao().deleteAllInvoices()
            db.supplierReceiptDao().deleteAllLines()
            db.supplierReceiptDao().deleteAllReceipts()
            db.stockMovementDao().deleteAll()
            db.inventoryDao().deleteAll()
            db.operatingExpenseDao().deleteAllExpenses()
            db.customerAccountDao().deleteAll()

            for (i in 0 until custArr.length()) {
                val o = custArr.getJSONObject(i)
                db.customerAccountDao().insert(
                    CustomerAccountEntity(
                        id = o.getLong("id"),
                        name = o.getString("name"),
                        phone = o.optString("phone", ""),
                        address = o.optString("address", ""),
                        taxProfile = o.optString("taxProfile", CustomerTaxProfile.STANDARD.name),
                        customTaxRateBps = if (o.isNull("customTaxRateBps")) null else o.getInt("customTaxRateBps"),
                        exemptionCertRef = o.optString("exemptionCertRef", ""),
                        notes = o.optString("notes", ""),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        isDemo = o.optBoolean("isDemo", false)
                    )
                )
            }

            for (i in 0 until invArr.length()) {
                val o = invArr.getJSONObject(i)
                db.inventoryDao().insert(
                    InventoryItemEntity(
                        id = o.getLong("id"),
                        name = o.getString("name"),
                        barcode = o.optString("barcode", ""),
                        partNumber = o.optString("partNumber", ""),
                        binLocation = o.optString("binLocation", ""),
                        vendor = o.optString("vendor", ""),
                        category = o.optString("category", ""),
                        notes = o.optString("notes", ""),
                        quantityOnHand = o.optInt("quantityOnHand", 0),
                        minStockAlert = o.optInt("minStockAlert", 2),
                        purchaseCostCents = o.optLong("purchaseCostCents", 0L),
                        targetMarginOverrideBps = if (o.isNull("targetMarginOverrideBps")) null else o.getInt("targetMarginOverrideBps"),
                        actualSellingPriceCents = o.optLong("actualSellingPriceCents", 0L),
                        isPriceOverridden = o.optBoolean("isPriceOverridden", false),
                        lastCostUpdateMillis = o.optLong("lastCostUpdateMillis", System.currentTimeMillis()),
                        isDemo = o.optBoolean("isDemo", false)
                    )
                )
            }
            for (i in 0 until moveArr.length()) {
                val o = moveArr.getJSONObject(i)
                db.stockMovementDao().insert(
                    StockMovementEntity(
                        id = o.getLong("id"),
                        itemId = o.getLong("itemId"),
                        itemNameSnapshot = o.optString("itemNameSnapshot", ""),
                        deltaQty = o.getInt("deltaQty"),
                        previousQty = o.getInt("previousQty"),
                        newQty = o.getInt("newQty"),
                        unitCostCents = o.optLong("unitCostCents", 0L),
                        reason = o.optString("reason", "MANUAL_ADJUST"),
                        referenceCode = o.optString("referenceCode", ""),
                        note = o.optString("note", ""),
                        timestampMillis = o.optLong("timestampMillis", System.currentTimeMillis()),
                        isDemo = o.optBoolean("isDemo", false)
                    )
                )
            }
            val restoredInvoices = ArrayList<JobInvoiceEntity>(jobArr.length())
            for (i in 0 until jobArr.length()) {
                val o = jobArr.getJSONObject(i)
                restoredInvoices.add(
                    JobInvoiceEntity(
                        id = o.getLong("id"),
                        jobNumber = o.getString("jobNumber"),
                        invoiceNumber = o.getString("invoiceNumber"),
                        customerAccountId = if (o.isNull("customerAccountId")) null else o.getLong("customerAccountId"),
                        customerName = o.optString("customerName", ""),
                        customerPhone = o.optString("customerPhone", ""),
                        customerAddress = o.optString("customerAddress", ""),
                        equipmentMakeModel = o.optString("equipmentMakeModel", ""),
                        serialNumber = o.optString("serialNumber", ""),
                        requestedWork = o.optString("requestedWork", ""),
                        equipmentItemsJson = o.optString("equipmentItemsJson", ""),
                        repairDescription = o.optString("repairDescription", ""),
                        internalNotes = o.optString("internalNotes", ""),
                        jobStatus = o.optString("jobStatus", "OPEN"),
                        invoiceState = o.optString("invoiceState", "DRAFT"),
                        paymentStatus = o.optString("paymentStatus", "UNPAID"),
                        taxProfileType = o.optString("taxProfileType", CustomerTaxProfile.STANDARD.name),
                        taxProfileLabel = o.optString("taxProfileLabel", "Standard Tax"),
                        taxExemptionCertRef = o.optString("taxExemptionCertRef", ""),
                        taxRateBps = o.optInt("taxRateBps", 850),
                        subtotalCents = o.optLong("subtotalCents", 0L),
                        taxCents = o.optLong("taxCents", 0L),
                        totalCents = o.optLong("totalCents", 0L),
                        totalCostCents = o.optLong("totalCostCents", 0L),
                        amountPaidCents = o.optLong("amountPaidCents", 0L),
                        finalizeTransactionId = if (o.isNull("finalizeTransactionId")) null else o.getString("finalizeTransactionId"),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        finalizedAtMillis = if (o.isNull("finalizedAtMillis")) null else o.getLong("finalizedAtMillis"),
                        isDemo = o.optBoolean("isDemo", false)
                    )
                )
            }
            for (chunk in restoredInvoices.chunked(250)) {
                db.jobInvoiceDao().insertInvoices(chunk)
            }

            val restoredLines = ArrayList<InvoiceLineItemEntity>(lineArr.length())
            for (i in 0 until lineArr.length()) {
                val o = lineArr.getJSONObject(i)
                restoredLines.add(
                    InvoiceLineItemEntity(
                        id = o.getLong("id"),
                        invoiceId = o.getLong("invoiceId"),
                        lineType = o.getString("lineType"),
                        inventoryItemId = if (o.isNull("inventoryItemId")) null else o.getLong("inventoryItemId"),
                        supplierReceiptId = if (o.isNull("supplierReceiptId")) null else o.getLong("supplierReceiptId"),
                        description = o.optString("description", ""),
                        partNumber = o.optString("partNumber", ""),
                        quantity = o.optInt("quantity", 1),
                        unitPriceCents = o.optLong("unitPriceCents", 0L),
                        unitCostSnapshotCents = o.optLong("unitCostSnapshotCents", 0L),
                        isTaxable = o.optBoolean("isTaxable", true),
                        isBackorder = o.optBoolean("isBackorder", false),
                        stockDeducted = o.optBoolean("stockDeducted", false)
                    )
                )
            }
            for (chunk in restoredLines.chunked(250)) {
                db.jobInvoiceDao().insertLineItems(chunk)
            }

            val restoredPayments = ArrayList<PaymentEntity>(payArr.length())
            for (i in 0 until payArr.length()) {
                val o = payArr.getJSONObject(i)
                restoredPayments.add(
                    PaymentEntity(
                        id = o.getLong("id"),
                        invoiceId = o.getLong("invoiceId"),
                        transactionId = o.getString("transactionId"),
                        amountCents = o.getLong("amountCents"),
                        method = o.getString("method"),
                        isRefund = o.optBoolean("isRefund", false),
                        isVoided = o.optBoolean("isVoided", false),
                        referenceNote = o.optString("referenceNote", ""),
                        paymentDateMillis = o.optLong("paymentDateMillis", System.currentTimeMillis()),
                        isDemo = o.optBoolean("isDemo", false)
                    )
                )
            }
            for (chunk in restoredPayments.chunked(250)) {
                db.paymentDao().insertPayments(chunk)
            }
            for (i in 0 until recArr.length()) {
                val o = recArr.getJSONObject(i)
                val imgName = o.optString("imageFileName", "")
                val restoredPath = if (imgName.isNotBlank()) File(receiptsDir, imgName).absolutePath else ""
                db.supplierReceiptDao().insertReceipt(
                    SupplierReceiptEntity(
                        id = o.getLong("id"),
                        supplierName = o.optString("supplierName", ""),
                        receiptDateMillis = o.optLong("receiptDateMillis", System.currentTimeMillis()),
                        receiptReference = o.optString("receiptReference", ""),
                        imageLocalPath = restoredPath,
                        sourceFileName = o.optString("sourceFileName", ""),
                        subtotalCents = o.optLong("subtotalCents", 0L),
                        freightCents = o.optLong("freightCents", 0L),
                        discountCents = o.optLong("discountCents", 0L),
                        receiptReportedTotalCents = o.optLong("receiptReportedTotalCents", 0L),
                        importHash = o.optString("importHash", ""),
                        status = o.optString("status", "DRAFT_REVIEW"),
                        notes = o.optString("notes", ""),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        isDemo = o.optBoolean("isDemo", false)
                    )
                )
            }
            for (i in 0 until recLineArr.length()) {
                val o = recLineArr.getJSONObject(i)
                db.supplierReceiptDao().insertLine(
                    SupplierReceiptLineEntity(
                        id = o.getLong("id"),
                        receiptId = o.getLong("receiptId"),
                        rawOcrText = o.optString("rawOcrText", ""),
                        partSku = o.optString("partSku", ""),
                        description = o.optString("description", ""),
                        quantity = o.optInt("quantity", 1),
                        unitCostCents = o.optLong("unitCostCents", 0L),
                        destination = o.optString("destination", "STOCK"),
                        stockQty = o.optInt("stockQty", 1),
                        jobQty = o.optInt("jobQty", 0),
                        targetInvoiceId = if (o.isNull("targetInvoiceId")) null else o.getLong("targetInvoiceId"),
                        matchedInventoryItemId = if (o.isNull("matchedInventoryItemId")) null else o.getLong("matchedInventoryItemId"),
                        calculatedRetailCents = o.optLong("calculatedRetailCents", 0L),
                        overrideRetailCents = if (o.isNull("overrideRetailCents")) null else o.getLong("overrideRetailCents"),
                        isUncertain = o.optBoolean("isUncertain", false),
                        isPosted = o.optBoolean("isPosted", false)
                    )
                )
            }
            for (i in 0 until expArr.length()) {
                val o = expArr.getJSONObject(i)
                db.operatingExpenseDao().insertExpense(
                    OperatingExpenseEntity(
                        id = o.getLong("id"),
                        expenseDateMillis = o.optLong("expenseDateMillis", System.currentTimeMillis()),
                        category = o.optString("category", "OTHER"),
                        amountCents = o.getLong("amountCents"),
                        note = o.optString("note", ""),
                        isDemo = o.optBoolean("isDemo", false)
                    )
                )
            }
        }

        settingsStore.saveSettings(settings)

        return BackupSummary(
            inventoryCount = invArr.length(),
            invoiceCount = jobArr.length(),
            paymentCount = payArr.length(),
            receiptCount = recArr.length(),
            expenseCount = expArr.length(),
            attachmentFileCount = restoredAttachments,
            exportedAtMillis = root.optLong("exportedAtMillis", System.currentTimeMillis())
        )
    }

    private fun serializeSettings(s: ShopSettings): JSONObject = JSONObject().apply {
        put("businessName", s.businessName)
        put("businessPhone", s.businessPhone)
        put("businessEmail", s.businessEmail)
        put("businessAddress", s.businessAddress)
        put("invoiceFooterNote", s.invoiceFooterNote)
        put("pricingMode", s.pricingMode.name)
        put("defaultTargetMarginBps", s.defaultTargetMarginBps)
        put("roundingStrategy", s.roundingStrategy.name)
        put("markupTiersJson", SettingsStore.serializeTiers(s.markupTiers))
        put("defaultSalesTaxBps", s.defaultSalesTaxBps)
        put("defaultAgTaxBps", s.defaultAgTaxBps)
        put("taxPartsByDefault", s.taxPartsByDefault)
        put("taxLaborByDefault", s.taxLaborByDefault)
        put("taxFeesByDefault", s.taxFeesByDefault)
        put("nextJobSequence", s.nextJobSequence)
        put("nextInvoiceSequence", s.nextInvoiceSequence)
        put("isDemoMode", s.isDemoMode)
        put("demoSeededOnce", s.demoSeededOnce)
        put("demoConfigVersion", s.demoConfigVersion)
        put("darkThemeEnabled", s.darkThemeEnabled)
    }

    private fun deserializeSettings(o: JSONObject): ShopSettings = ShopSettings(
        businessName = o.optString("businessName", "North Main Equipment"),
        businessPhone = o.optString("businessPhone", ""),
        businessEmail = o.optString("businessEmail", ""),
        businessAddress = o.optString("businessAddress", ""),
        invoiceFooterNote = o.optString("invoiceFooterNote", ""),
        pricingMode = runCatching { PricingMode.valueOf(o.optString("pricingMode", "TIERED_MARKUP")) }
            .getOrDefault(PricingMode.TIERED_MARKUP),
        defaultTargetMarginBps = o.optInt("defaultTargetMarginBps", 4000),
        roundingStrategy = runCatching { RoundingStrategy.valueOf(o.optString("roundingStrategy", "EXACT_CENTS")) }
            .getOrDefault(RoundingStrategy.EXACT_CENTS),
        markupTiers = SettingsStore.deserializeTiers(o.optString("markupTiersJson", "")),
        defaultSalesTaxBps = o.optInt("defaultSalesTaxBps", 850),
        defaultAgTaxBps = o.optInt("defaultAgTaxBps", 350),
        taxPartsByDefault = o.optBoolean("taxPartsByDefault", true),
        taxLaborByDefault = o.optBoolean("taxLaborByDefault", false),
        taxFeesByDefault = o.optBoolean("taxFeesByDefault", true),
        nextJobSequence = o.optInt("nextJobSequence", 1005),
        nextInvoiceSequence = o.optInt("nextInvoiceSequence", 2005),
        isDemoMode = o.optBoolean("isDemoMode", false),
        demoSeededOnce = o.optBoolean("demoSeededOnce", true),
        demoConfigVersion = o.optInt("demoConfigVersion", SettingsStore.CURRENT_DEMO_CONFIG_VERSION),
        darkThemeEnabled = o.optBoolean("darkThemeEnabled", false)
    )
}
