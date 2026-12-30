package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class LineType(val label: String) {
    PART_STOCK("Stock Part"),
    PART_DIRECT_JOB("Direct-to-Job Part"),
    LABOR("Labor"),
    SHOP_SUPPLIES("Shop Supplies"),
    FEE("Other Fee"),
    ADJUSTMENT_RETURN("Return / Adjustment")
}

enum class PaymentMethod(val label: String) {
    CASH("Cash"),
    CARD("Card"),
    CHECK("Check"),
    OTHER("Other")
}

enum class ExpenseCategory(val label: String) {
    WAGES("Wages"),
    RENT("Rent"),
    UTILITIES("Utilities"),
    INSURANCE("Insurance"),
    SHOP_SUPPLIES("Shop Supplies"),
    OTHER("Other Operating")
}

enum class ReceiptLineDestination(val label: String) {
    STOCK("Stock Purchase"),
    DIRECT_TO_JOB("Direct to Job"),
    SPLIT("Split Stock & Job")
}

enum class CustomerTaxProfile(val label: String) {
    STANDARD("Standard Tax"),
    AGRICULTURAL("Ag Partial Exempt"),
    TAX_EXEMPT("Tax-Exempt / Resale"),
    CUSTOM("Custom Tax Rate")
}

@Entity(
    tableName = "customer_accounts",
    indices = [Index(value = ["name"])]
)
data class CustomerAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val taxProfile: String = CustomerTaxProfile.STANDARD.name,
    val customTaxRateBps: Int? = null, // used when taxProfile == CUSTOM
    val exemptionCertRef: String = "", // e.g., CDTFA-230-D certificate number
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isDemo: Boolean = false
)

@Entity(
    tableName = "inventory_items",
    indices = [
        Index(value = ["barcode"]),
        Index(value = ["partNumber"]),
        Index(value = ["name"])
    ]
)
data class InventoryItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val barcode: String = "", // preserved verbatim as text (leading zeroes intact)
    val partNumber: String = "",
    val binLocation: String = "",
    val vendor: String = "",
    val category: String = "",
    val notes: String = "",
    val quantityOnHand: Int = 0,
    val minStockAlert: Int = 2,
    val purchaseCostCents: Long = 0L,
    val targetMarginOverrideBps: Int? = null, // null inherits global default
    val actualSellingPriceCents: Long = 0L,
    val isPriceOverridden: Boolean = false,
    val lastCostUpdateMillis: Long = System.currentTimeMillis(),
    val isDemo: Boolean = false
)

@Entity(
    tableName = "stock_movements",
    indices = [Index(value = ["itemId"]), Index(value = ["timestampMillis"])]
)
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val itemId: Long,
    val itemNameSnapshot: String,
    val deltaQty: Int,
    val previousQty: Int,
    val newQty: Int,
    val unitCostCents: Long,
    val reason: String, // MANUAL_ADJUST, SALE_FINALIZED, CUSTOMER_RETURN, SUPPLIER_RECEIPT, SUPPLIER_RETURN, CSV_IMPORT
    val referenceCode: String = "",
    val note: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
    val isDemo: Boolean = false
)

@Entity(
    tableName = "job_invoices",
    indices = [
        Index(value = ["jobNumber"], unique = true),
        Index(value = ["invoiceNumber"], unique = true),
        Index(value = ["finalizedAtMillis"]),
        Index(value = ["customerAccountId", "createdAtMillis"]),
        Index(value = ["createdAtMillis"])
    ]
)
data class JobInvoiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val jobNumber: String,
    val invoiceNumber: String,
    val customerAccountId: Long? = null,
    val customerName: String,
    val customerPhone: String = "",
    val customerAddress: String = "",
    val equipmentMakeModel: String = "",
    val serialNumber: String = "",
    val requestedWork: String = "",
    val equipmentItemsJson: String = "",
    val repairDescription: String = "",
    val internalNotes: String = "", // Never shown on customer-facing documents
    val jobStatus: String = "OPEN", // OPEN, COMPLETED
    val invoiceState: String = "DRAFT", // DRAFT, FINALIZED, VOIDED
    val paymentStatus: String = "UNPAID", // UNPAID, PARTIAL, PAID
    val taxProfileType: String = CustomerTaxProfile.STANDARD.name,
    val taxProfileLabel: String = "Standard Tax",
    val taxExemptionCertRef: String = "",
    val taxRateBps: Int = 850,
    val subtotalCents: Long = 0L,
    val taxCents: Long = 0L,
    val totalCents: Long = 0L,
    val totalCostCents: Long = 0L, // Internal COGS snapshot only
    val amountPaidCents: Long = 0L,
    val finalizeTransactionId: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val finalizedAtMillis: Long? = null,
    val isDemo: Boolean = false
)

val QUICK_TAG_ALERT_BANNERS = listOf(
    "Call Before Repair",
    "Rush Job",
    "Waiting on Parts",
    "Warranty"
)

/**
 * Individual piece of equipment brought in on an invoice, with its own serial number,
 * dedicated "Work To Be Done" repair notes, optional printed tag alert banner,
 * and per-unit completion status.
 */
data class InvoiceEquipmentUnit(
    val makeModel: String = "",
    val serialNumber: String = "",
    val workToBeDone: String = "",
    val tagAlertBanner: String = "",
    val isCompleted: Boolean = false
)

/**
 * Lightweight pure-Kotlin JSON codec for [InvoiceEquipmentUnit] lists.
 * Implemented without `org.json` so both Android runtime and pure JVM unit tests run reliably.
 */
object EquipmentUnitsCodec {
    fun encode(units: List<InvoiceEquipmentUnit>): String {
        if (units.isEmpty()) return ""
        return buildString {
            append('[')
            units.forEachIndexed { idx, unit ->
                if (idx > 0) append(',')
                append("{\"makeModel\":")
                appendJsonString(unit.makeModel.trim())
                append(",\"serialNumber\":")
                appendJsonString(unit.serialNumber.trim())
                append(",\"workToBeDone\":")
                appendJsonString(unit.workToBeDone.trim())
                append(",\"tagAlertBanner\":")
                appendJsonString(unit.tagAlertBanner.trim())
                append(",\"isCompleted\":")
                append(if (unit.isCompleted) "true" else "false")
                append('}')
            }
            append(']')
        }
    }

    fun decode(raw: String): List<InvoiceEquipmentUnit> {
        val text = raw.trim()
        if (text.isEmpty() || !text.startsWith("[")) return emptyList()
        val result = mutableListOf<InvoiceEquipmentUnit>()
        var i = 1
        val len = text.length

        fun skipWs() {
            while (i < len && text[i].isWhitespace()) i++
        }

        fun readString(): String? {
            skipWs()
            if (i >= len || text[i] != '"') return null
            i++ // skip opening quote
            val sb = StringBuilder()
            while (i < len) {
                val c = text[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' && i < len -> {
                        when (val esc = text[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 <= len) {
                                    val hex = text.substring(i, i + 4)
                                    val code = hex.toIntOrNull(16)
                                    if (code != null) {
                                        sb.append(code.toChar())
                                        i += 4
                                    }
                                }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return null
        }

        fun readValueAsString(): String {
            skipWs()
            if (i >= len) return ""
            if (text[i] == '"') {
                return readString() ?: ""
            }
            val start = i
            while (i < len && text[i] != ',' && text[i] != '}' && !text[i].isWhitespace()) {
                i++
            }
            return text.substring(start, i)
        }

        while (i < len) {
            skipWs()
            if (i >= len || text[i] == ']') break
            if (text[i] == ',') {
                i++
                continue
            }
            if (text[i] != '{') break
            i++ // skip '{'
            var makeModel = ""
            var serialNumber = ""
            var workToBeDone = ""
            var tagAlertBanner = ""
            var isCompleted = false
            while (i < len) {
                skipWs()
                if (i >= len) break
                if (text[i] == '}') {
                    i++
                    break
                }
                if (text[i] == ',') {
                    i++
                    continue
                }
                val key = readString() ?: break
                skipWs()
                if (i >= len || text[i] != ':') break
                i++ // skip ':'
                val value = readValueAsString()
                when (key) {
                    "makeModel" -> makeModel = value
                    "serialNumber" -> serialNumber = value
                    "workToBeDone" -> workToBeDone = value
                    "tagAlertBanner" -> tagAlertBanner = value
                    "isCompleted" -> isCompleted = value.equals("true", ignoreCase = true)
                }
            }
            result += InvoiceEquipmentUnit(
                makeModel = makeModel,
                serialNumber = serialNumber,
                workToBeDone = workToBeDone,
                tagAlertBanner = tagAlertBanner,
                isCompleted = isCompleted
            )
        }
        return result
    }

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (c.code < 0x20) {
                        append("\\u")
                        append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        append(c)
                    }
                }
            }
        }
        append('"')
    }
}

/**
 * Resolves all pieces of equipment on this invoice.
 * Falls back cleanly to legacy single-equipment columns for older invoices and backups.
 */
fun JobInvoiceEntity.resolvedEquipmentUnits(): List<InvoiceEquipmentUnit> {
    if (equipmentItemsJson.isNotBlank()) {
        val parsed = EquipmentUnitsCodec.decode(equipmentItemsJson)
        if (parsed.isNotEmpty()) return parsed
    }
    return listOf(
        InvoiceEquipmentUnit(
            makeModel = equipmentMakeModel,
            serialNumber = serialNumber,
            workToBeDone = requestedWork,
            isCompleted = jobStatus == "COMPLETED"
        )
    )
}

/** Total count of pieces of equipment brought in on this invoice. */
fun JobInvoiceEntity.equipmentCount(): Int = resolvedEquipmentUnits().size

/** Number of individual pieces of equipment marked done on this invoice. */
fun JobInvoiceEntity.completedEquipmentCount(): Int = resolvedEquipmentUnits().count { it.isCompleted }

/** True when a finalized invoice closed out at $0.00 with no payment or refund exchanged. */
fun JobInvoiceEntity.isNoChargeInvoice(): Boolean =
    invoiceState == "FINALIZED" && totalCents == 0L && amountPaidCents == 0L

/** Returns a copy of this invoice with the completion status of the equipment unit at [unitIndex] toggled. */
fun JobInvoiceEntity.toggleEquipmentUnitCompleted(unitIndex: Int): JobInvoiceEntity {
    val units = resolvedEquipmentUnits()
    if (unitIndex !in units.indices) return this
    val updated = units.mapIndexed { idx, unit ->
        if (idx == unitIndex) unit.copy(isCompleted = !unit.isCompleted) else unit
    }
    return withEquipmentUnits(updated)
}

/**
 * Returns a copy of this invoice storing [units] in [JobInvoiceEntity.equipmentItemsJson]
 * while keeping legacy summary columns (`equipmentMakeModel`, `serialNumber`, `requestedWork`)
 * synchronized for search, CSV exports, and backwards compatibility.
 */
fun JobInvoiceEntity.withEquipmentUnits(units: List<InvoiceEquipmentUnit>): JobInvoiceEntity {
    val cleaned = units.map {
        InvoiceEquipmentUnit(
            makeModel = it.makeModel.trim(),
            serialNumber = it.serialNumber.trim(),
            workToBeDone = it.workToBeDone.trim(),
            tagAlertBanner = it.tagAlertBanner.trim(),
            isCompleted = it.isCompleted
        )
    }.ifEmpty {
        listOf(InvoiceEquipmentUnit())
    }
    val first = cleaned.first()
    val summaryMakeModel = if (cleaned.size == 1) {
        first.makeModel
    } else {
        val primary = first.makeModel.ifBlank { "Equipment #1" }
        "$primary (+${cleaned.size - 1} more)"
    }
    val summarySerial = if (cleaned.size == 1) {
        first.serialNumber
    } else {
        cleaned.mapNotNull { it.serialNumber.takeIf { s -> s.isNotBlank() } }.joinToString(", ")
    }
    val summaryWork = if (cleaned.size == 1) {
        first.workToBeDone
    } else {
        cleaned.mapIndexedNotNull { idx, unit ->
            unit.workToBeDone.takeIf { it.isNotBlank() }?.let { "Unit #${idx + 1}: $it" }
        }.joinToString(" | ")
    }
    return copy(
        equipmentMakeModel = summaryMakeModel,
        serialNumber = summarySerial,
        requestedWork = summaryWork,
        equipmentItemsJson = EquipmentUnitsCodec.encode(cleaned)
    )
}

@Entity(
    tableName = "invoice_line_items",
    foreignKeys = [
        ForeignKey(
            entity = JobInvoiceEntity::class,
            parentColumns = ["id"],
            childColumns = ["invoiceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["invoiceId"]), Index(value = ["inventoryItemId"])]
)
data class InvoiceLineItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val invoiceId: Long,
    val lineType: String, // LineType.name
    val inventoryItemId: Long? = null,
    val supplierReceiptId: Long? = null,
    val description: String,
    val partNumber: String = "",
    val quantity: Int = 1,
    val unitPriceCents: Long = 0L,
    val unitCostSnapshotCents: Long = 0L, // Internal only; never shown on customer PDF
    val isTaxable: Boolean = true,
    val isBackorder: Boolean = false,
    val stockDeducted: Boolean = false
)

@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(
            entity = JobInvoiceEntity::class,
            parentColumns = ["id"],
            childColumns = ["invoiceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["invoiceId"]),
        Index(value = ["transactionId"], unique = true),
        Index(value = ["paymentDateMillis"])
    ]
)
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val invoiceId: Long,
    val transactionId: String,
    val amountCents: Long, // positive = payment, negative = refund
    val method: String, // PaymentMethod.name
    val isRefund: Boolean = false,
    val isVoided: Boolean = false,
    val referenceNote: String = "",
    val paymentDateMillis: Long = System.currentTimeMillis(),
    val isDemo: Boolean = false
)

@Entity(
    tableName = "supplier_receipts",
    indices = [Index(value = ["importHash"])]
)
data class SupplierReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val supplierName: String,
    val receiptDateMillis: Long = System.currentTimeMillis(),
    val receiptReference: String = "",
    val imageLocalPath: String = "",
    val sourceFileName: String = "",
    val subtotalCents: Long = 0L,
    val freightCents: Long = 0L,
    val discountCents: Long = 0L,
    val receiptReportedTotalCents: Long = 0L,
    val importHash: String = "",
    val status: String = "DRAFT_REVIEW", // DRAFT_REVIEW, POSTED, RETURN_ADJUSTED
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isDemo: Boolean = false
)

@Entity(
    tableName = "supplier_receipt_lines",
    foreignKeys = [
        ForeignKey(
            entity = SupplierReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["receiptId"])]
)
data class SupplierReceiptLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val receiptId: Long,
    val rawOcrText: String = "",
    val partSku: String = "",
    val description: String = "",
    val quantity: Int = 1,
    val unitCostCents: Long = 0L,
    val destination: String = ReceiptLineDestination.STOCK.name,
    val stockQty: Int = 1,
    val jobQty: Int = 0,
    val targetInvoiceId: Long? = null,
    val matchedInventoryItemId: Long? = null,
    val calculatedRetailCents: Long = 0L,
    val overrideRetailCents: Long? = null,
    val isUncertain: Boolean = false,
    val isPosted: Boolean = false
)

@Entity(
    tableName = "operating_expenses",
    indices = [Index(value = ["expenseDateMillis"])]
)
data class OperatingExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val expenseDateMillis: Long = System.currentTimeMillis(),
    val category: String = ExpenseCategory.SHOP_SUPPLIES.name,
    val amountCents: Long = 0L,
    val note: String = "",
    val isDemo: Boolean = false
)
