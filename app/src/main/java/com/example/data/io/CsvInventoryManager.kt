package com.example.data.io

import com.example.data.db.InventoryItemEntity
import com.example.data.db.NmeDatabase
import com.example.data.db.StockMovementEntity
import com.example.domain.MoneyFormat
import com.example.domain.PnlSummary
import androidx.room.withTransaction

enum class CsvDuplicateResolution(val label: String) {
    SKIP_DUPLICATES("Skip Duplicates"),
    UPDATE_EXISTING("Update Existing"),
    IMPORT_AS_NEW("Import as New (Clear Duplicate Barcode)")
}

data class CsvPreviewRow(
    val rowNumber: Int,
    val item: InventoryItemEntity,
    val duplicateOf: InventoryItemEntity?,
    val validationErrors: List<String>
)

data class CsvImportPreview(
    val rows: List<CsvPreviewRow>,
    val validCount: Int,
    val duplicateCount: Int,
    val errorCount: Int
)

/**
 * Full inventory CSV import/export with documented column mapping.
 * Strictly retains barcode and part numbers as verbatim text (preserving leading zeroes).
 */
object CsvInventoryManager {

    val DOCUMENTED_HEADERS = listOf(
        "name",
        "barcode",
        "part_number",
        "bin_location",
        "vendor",
        "category",
        "qty_on_hand",
        "min_stock_alert",
        "purchase_cost",
        "target_margin_override",
        "actual_selling_price",
        "notes"
    )

    fun exportInventoryToCsv(items: List<InventoryItemEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(DOCUMENTED_HEADERS.joinToString(","))
        for (item in items) {
            val cols = listOf(
                escapeCsv(item.name),
                escapeCsv(item.barcode), // preserved as text with leading zeroes
                escapeCsv(item.partNumber),
                escapeCsv(item.binLocation),
                escapeCsv(item.vendor),
                escapeCsv(item.category),
                item.quantityOnHand.toString(),
                item.minStockAlert.toString(),
                MoneyFormat.centsToPlainDecimal(item.purchaseCostCents),
                item.targetMarginOverrideBps?.let { MoneyFormat.bpsToPlainPercent(it) } ?: "",
                MoneyFormat.centsToPlainDecimal(item.actualSellingPriceCents),
                escapeCsv(item.notes)
            )
            sb.appendLine(cols.joinToString(","))
        }
        return sb.toString()
    }

    fun previewInventoryCsv(
        csvContent: String,
        existingItems: List<InventoryItemEntity>
    ): CsvImportPreview {
        val lines = parseCsvLines(csvContent)
        if (lines.isEmpty()) {
            return CsvImportPreview(emptyList(), 0, 0, 0)
        }
        val headerRow = lines.first().map { it.trim().lowercase() }
        val colIndex = headerRow.withIndex().associate { (i, h) -> h to i }

        val byBarcode = existingItems.filter { it.barcode.isNotBlank() }.associateBy { it.barcode }
        val byPartNum = existingItems.filter { it.partNumber.isNotBlank() }.associateBy { it.partNumber.lowercase() }

        val previewRows = mutableListOf<CsvPreviewRow>()
        for (r in 1 until lines.size) {
            val cols = lines[r]
            if (cols.all { it.isBlank() }) continue

            fun getCol(vararg names: String): String {
                for (n in names) {
                    val idx = colIndex[n]
                    if (idx != null && idx < cols.size) return cols[idx].trim()
                }
                return ""
            }

            val errors = mutableListOf<String>()
            val name = getCol("name", "item_name", "description")
            if (name.isBlank()) errors.add("Missing item name")

            val barcode = getCol("barcode", "sku", "upc")
            val partNumber = getCol("part_number", "part_no", "part#")
            val bin = getCol("bin_location", "bin", "location")
            val vendor = getCol("vendor", "supplier")
            val category = getCol("category")
            val notes = getCol("notes")

            val qtyStr = getCol("qty_on_hand", "qty", "quantity")
            val qty = qtyStr.ifBlank { "0" }.toIntOrNull()
            if (qty == null || qty < 0) errors.add("Invalid quantity: $qtyStr")

            val minStr = getCol("min_stock_alert", "min_stock", "reorder_point")
            val minAlert = minStr.ifBlank { "2" }.toIntOrNull()?.coerceAtLeast(0) ?: 2

            val costStr = getCol("purchase_cost", "cost", "unit_cost")
            val costCents = if (costStr.isBlank()) 0L else MoneyFormat.parseDollarsToCents(costStr)
            if (costCents == null || costCents < 0L) errors.add("Invalid purchase cost: $costStr")

            val marginStr = getCol("target_margin_override", "target_margin")
            val marginBps = if (marginStr.isBlank()) null else MoneyFormat.parsePercentToBps(marginStr)
            if (marginStr.isNotBlank() && (marginBps == null || marginBps !in 0 until 10000)) {
                errors.add("Margin must be >=0% and <100%: $marginStr")
            }

            val sellStr = getCol("actual_selling_price", "selling_price", "price")
            val sellCents = if (sellStr.isBlank()) 0L else MoneyFormat.parseDollarsToCents(sellStr)
            if (sellCents == null || sellCents < 0L) errors.add("Invalid selling price: $sellStr")

            val duplicate = (if (barcode.isNotBlank()) byBarcode[barcode] else null)
                ?: (if (partNumber.isNotBlank()) byPartNum[partNumber.lowercase()] else null)

            previewRows.add(
                CsvPreviewRow(
                    rowNumber = r + 1,
                    item = InventoryItemEntity(
                        name = name,
                        barcode = barcode,
                        partNumber = partNumber,
                        binLocation = bin,
                        vendor = vendor,
                        category = category,
                        notes = notes,
                        quantityOnHand = qty ?: 0,
                        minStockAlert = minAlert,
                        purchaseCostCents = costCents ?: 0L,
                        targetMarginOverrideBps = marginBps,
                        actualSellingPriceCents = sellCents ?: 0L,
                        isPriceOverridden = sellCents != null && sellCents > 0L
                    ),
                    duplicateOf = duplicate,
                    validationErrors = errors
                )
            )
        }

        return CsvImportPreview(
            rows = previewRows,
            validCount = previewRows.count { it.validationErrors.isEmpty() },
            duplicateCount = previewRows.count { it.duplicateOf != null },
            errorCount = previewRows.count { it.validationErrors.isNotEmpty() }
        )
    }

    suspend fun applyImportPreview(
        db: NmeDatabase,
        preview: CsvImportPreview,
        resolution: CsvDuplicateResolution
    ): Int {
        var applied = 0
        db.withTransaction {
            for (row in preview.rows) {
                if (row.validationErrors.isNotEmpty()) continue
                val existing = row.duplicateOf
                if (existing != null) {
                    when (resolution) {
                        CsvDuplicateResolution.SKIP_DUPLICATES -> continue
                        CsvDuplicateResolution.UPDATE_EXISTING -> {
                            val updated = row.item.copy(id = existing.id)
                            db.inventoryDao().update(updated)
                            if (updated.quantityOnHand != existing.quantityOnHand) {
                                db.stockMovementDao().insert(
                                    StockMovementEntity(
                                        itemId = existing.id,
                                        itemNameSnapshot = updated.name,
                                        deltaQty = updated.quantityOnHand - existing.quantityOnHand,
                                        previousQty = existing.quantityOnHand,
                                        newQty = updated.quantityOnHand,
                                        unitCostCents = updated.purchaseCostCents,
                                        reason = "CSV_IMPORT",
                                        note = "Updated via CSV import"
                                    )
                                )
                            }
                            applied++
                        }
                        CsvDuplicateResolution.IMPORT_AS_NEW -> {
                            // Clear duplicate barcode to preserve uniqueness invariant
                            val newItem = row.item.copy(
                                id = 0L,
                                barcode = if (existing.barcode.isNotBlank() && existing.barcode == row.item.barcode) "" else row.item.barcode
                            )
                            val newId = db.inventoryDao().insert(newItem)
                            if (newItem.quantityOnHand > 0) {
                                db.stockMovementDao().insert(
                                    StockMovementEntity(
                                        itemId = newId,
                                        itemNameSnapshot = newItem.name,
                                        deltaQty = newItem.quantityOnHand,
                                        previousQty = 0,
                                        newQty = newItem.quantityOnHand,
                                        unitCostCents = newItem.purchaseCostCents,
                                        reason = "CSV_IMPORT",
                                        note = "Imported as new item via CSV"
                                    )
                                )
                            }
                            applied++
                        }
                    }
                } else {
                    val newId = db.inventoryDao().insert(row.item.copy(id = 0L))
                    if (row.item.quantityOnHand > 0) {
                        db.stockMovementDao().insert(
                            StockMovementEntity(
                                itemId = newId,
                                itemNameSnapshot = row.item.name,
                                deltaQty = row.item.quantityOnHand,
                                previousQty = 0,
                                newQty = row.item.quantityOnHand,
                                unitCostCents = row.item.purchaseCostCents,
                                reason = "CSV_IMPORT",
                                note = "Imported via CSV"
                            )
                        )
                    }
                    applied++
                }
            }
        }
        return applied
    }

    fun exportPnlToCsv(summary: PnlSummary): String {
        val sb = StringBuilder()
        sb.appendLine("metric,period,date_range,amount_usd")
        fun row(metric: String, cents: Long) {
            sb.appendLine(
                "${escapeCsv(metric)},${summary.period.label},${escapeCsv(summary.range.displayLabel)},${MoneyFormat.centsToPlainDecimal(cents)}"
            )
        }
        row("Parts & Equipment Revenue", summary.partsRevenueCents)
        row("Labor Revenue", summary.laborRevenueCents)
        row("Shop Supplies & Fees Revenue", summary.otherRevenueCents)
        row("Total Sales Revenue (Excl. Tax)", summary.totalSalesRevenueCents)
        row("Cost of Goods Sold (COGS)", summary.cogsCents)
        row("Gross Profit", summary.grossProfitCents)
        row("Total Operating Expenses", summary.operatingExpensesCents)
        row("Net Profit / Loss", summary.netProfitLossCents)
        row("Bookkeeper Cash to Pull (CASH Net)", summary.cashPaymentsCents)
        row("Checks to Hand to Bookkeeper (CHECK Net)", summary.checkPaymentsCents)
        row("Total Cash + Checks Drop", summary.cashAndChecksPullCents)
        row("Card & Electronic Payments", summary.cardPaymentsCents + summary.otherPaymentsCents)
        row("Total Collected (All Methods)", summary.cashReceivedCents)
        row("Required Sales Tax Due (Liability)", summary.collectedSalesTaxCents)
        row("Taxable Sales (Parts/Fees)", summary.taxableSalesCents)
        row("Non-Taxable Sales (Labor/Exempt)", summary.nonTaxableSalesCents)
        summary.taxBreakdown.forEach { tb ->
            row("Tax Due - ${tb.profileLabel} (${MoneyFormat.bpsToPercentText(tb.taxRateBps)})", tb.taxDueCents)
        }
        row("Open Unpaid Receivables", summary.unpaidReceivablesCents)
        return sb.toString()
    }

    fun exportSalesLedgerToCsv(summary: PnlSummary): String {
        val sb = StringBuilder()
        sb.appendLine("activity_date,invoice_number,job_number,customer,equipment,tax_profile,tax_rate_pct,period_net_sales_usd,period_sales_tax_usd,period_exchanged_usd,invoice_total_usd,amount_paid_to_date_usd,balance_due_usd,activity_type,payment_status")
        for (entry in summary.bookkeeperInvoices) {
            val inv = entry.invoice
            val dateStr = MoneyFormat.formatDate(entry.lastPaymentDateMillis)
            val balance = if (inv.totalCents > 0L) maxOf(0L, inv.totalCents - inv.amountPaidCents) else 0L
            val cols = listOf(
                escapeCsv(dateStr),
                escapeCsv(inv.invoiceNumber),
                escapeCsv(inv.jobNumber),
                escapeCsv(inv.customerName),
                escapeCsv(inv.equipmentMakeModel),
                escapeCsv(inv.taxProfileLabel),
                MoneyFormat.bpsToPlainPercent(inv.taxRateBps),
                MoneyFormat.centsToPlainDecimal(entry.periodNetSalesCents),
                MoneyFormat.centsToPlainDecimal(entry.periodTaxCents),
                MoneyFormat.centsToPlainDecimal(entry.periodNetAmountCents),
                MoneyFormat.centsToPlainDecimal(inv.totalCents),
                MoneyFormat.centsToPlainDecimal(inv.amountPaidCents),
                MoneyFormat.centsToPlainDecimal(balance),
                entry.activityLabel,
                inv.paymentStatus
            )
            sb.appendLine(cols.joinToString(","))
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        return if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun parseCsvLines(content: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < content.length) {
            val ch = content[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < content.length && content[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.clear()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.clear()
                        rows.add(currentRow.toList())
                        currentRow.clear()
                    }
                    '\r' -> Unit
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow.toList())
        }
        return rows
    }
}
