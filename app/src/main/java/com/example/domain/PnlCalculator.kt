package com.example.domain

import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.LineType
import com.example.data.db.OperatingExpenseEntity
import com.example.data.db.PaymentEntity
import com.example.data.db.PaymentMethod
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.TimeZone

enum class ReportPeriod(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    CUSTOM("Custom")
}

data class DateRangeBounds(
    val startMillis: Long,
    val endExclusiveMillis: Long,
    val displayLabel: String
)

data class TaxRateBreakdown(
    val profileLabel: String,
    val taxRateBps: Int,
    val invoiceCount: Int,
    val taxableSalesCents: Long,
    val nonTaxableSalesCents: Long,
    val taxDueCents: Long
)

data class BookkeeperInvoiceEntry(
    val invoice: JobInvoiceEntity,
    val lastPaymentDateMillis: Long,
    val periodPaymentCount: Int,
    val periodNetAmountCents: Long,       // net money exchanged on this invoice in this period (+ paid, - refunded)
    val periodCollectedCents: Long,       // total positive payments received in this period
    val periodRefundedCents: Long,        // total refunds paid out in this period (positive cents)
    val periodTaxableSalesCents: Long,    // period taxable sales share for bookkeeper report
    val periodNonTaxableSalesCents: Long, // period non-taxable sales share for bookkeeper report
    val periodTaxCents: Long,             // period sales tax share for bookkeeper report
    val hasPaymentInPeriod: Boolean,
    val hasRefundInPeriod: Boolean
) {
    val periodNetSalesCents: Long
        get() = periodTaxableSalesCents + periodNonTaxableSalesCents

    val activityLabel: String
        get() = when {
            hasPaymentInPeriod && hasRefundInPeriod -> "PAID & REFUNDED"
            hasRefundInPeriod -> "REFUND"
            invoice.paymentStatus == "PAID" -> "PAID"
            else -> "PARTIAL"
        }
}

data class PnlSummary(
    val period: ReportPeriod,
    val range: DateRangeBounds,
    val partsRevenueCents: Long,
    val laborRevenueCents: Long,
    val otherRevenueCents: Long,
    val totalSalesRevenueCents: Long, // excludes sales tax, net of returns/discounts
    val cogsCents: Long,              // historical cost of items sold, net of returns
    val grossProfitCents: Long,       // revenue - COGS
    val operatingExpensesCents: Long, // manually recorded overhead
    val netProfitLossCents: Long,     // gross profit - operating expenses
    val collectedSalesTaxCents: Long, // accrual sales tax liability for finalized period invoices
    val cashReceivedCents: Long,      // total payments across all methods by payment date
    val unpaidReceivablesCents: Long, // total outstanding across finalized invoices
    val finalizedInvoiceCount: Int,
    val unpaidInvoiceCount: Int,
    val partialInvoiceCount: Int,
    val expensesByCategory: Map<String, Long>,
    // Bookkeeper Cash Pull & Tax Breakdown fields
    val cashPaymentsCents: Long = 0L,      // net physical CASH collected in period (pull from drawer)
    val cashRefundsCents: Long = 0L,       // positive cents paid out as cash refunds
    val checkPaymentsCents: Long = 0L,     // net CHECK payments collected in period
    val cardPaymentsCents: Long = 0L,      // net CARD payments collected in period
    val otherPaymentsCents: Long = 0L,     // net OTHER payments collected in period
    val cashAndChecksPullCents: Long = 0L, // physical cash + checks to hand to bookkeeper
    val taxableSalesCents: Long = 0L,      // finalized taxable subtotal in period (accrual)
    val nonTaxableSalesCents: Long = 0L,   // finalized non-taxable subtotal (accrual)
    val taxBreakdown: List<TaxRateBreakdown> = emptyList(),
    val periodInvoices: List<JobInvoiceEntity> = emptyList(),
    val periodPayments: List<PaymentEntity> = emptyList(),
    // Bookkeeper Report (strictly invoices where money exchanged hands — payment or refund — during range)
    val bookkeeperInvoices: List<BookkeeperInvoiceEntry> = emptyList(),
    val bookkeeperTaxableSalesCents: Long = 0L,
    val bookkeeperNonTaxableSalesCents: Long = 0L,
    val bookkeeperSalesTaxCents: Long = 0L,
    val bookkeeperNetSalesCents: Long = 0L,
    val bookkeeperTaxBreakdown: List<TaxRateBreakdown> = emptyList()
)

object PnlCalculator {

    fun calculateTaxCents(taxableSubtotalCents: Long, taxRateBps: Int): Long {
        if (taxableSubtotalCents <= 0L || taxRateBps <= 0) return 0L
        return BigDecimal.valueOf(taxableSubtotalCents)
            .multiply(BigDecimal.valueOf(taxRateBps.toLong()))
            .divide(BigDecimal.valueOf(10000), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    /**
     * Local timezone consistent day/week/month/custom boundaries.
     */
    fun computeRange(
        period: ReportPeriod,
        anchorMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): DateRangeBounds {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = anchorMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return when (period) {
            ReportPeriod.DAILY -> {
                val start = cal.timeInMillis
                cal.add(Calendar.DAY_OF_YEAR, 1)
                val end = cal.timeInMillis
                DateRangeBounds(start, end, MoneyFormat.formatDate(start))
            }
            ReportPeriod.WEEKLY -> {
                cal.firstDayOfWeek = Calendar.MONDAY
                cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                val start = cal.timeInMillis
                cal.add(Calendar.DAY_OF_YEAR, 7)
                val end = cal.timeInMillis
                val endInclusive = end - 1L
                DateRangeBounds(
                    start,
                    end,
                    "${MoneyFormat.formatDate(start)} – ${MoneyFormat.formatDate(endInclusive)}"
                )
            }
            ReportPeriod.MONTHLY -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                val start = cal.timeInMillis
                cal.add(Calendar.MONTH, 1)
                val end = cal.timeInMillis
                val monthLabel = java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.US)
                    .apply { this.timeZone = timeZone }
                    .format(java.util.Date(start))
                DateRangeBounds(start, end, monthLabel)
            }
            ReportPeriod.CUSTOM -> {
                val endInclusive = cal.timeInMillis
                cal.add(Calendar.DAY_OF_YEAR, -6)
                computeCustomRange(cal.timeInMillis, endInclusive, timeZone)
            }
        }
    }

    /**
     * Builds an inclusive local-timezone range [startDay 00:00, endDay+1 00:00) for any custom timeframe.
     */
    fun computeCustomRange(
        startDayMillis: Long,
        endDayInclusiveMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): DateRangeBounds {
        val low = minOf(startDayMillis, endDayInclusiveMillis)
        val high = maxOf(startDayMillis, endDayInclusiveMillis)

        val startCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = low
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = high
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        val start = startCal.timeInMillis
        val endExclusive = endCal.timeInMillis
        val endInclusive = endExclusive - 1L
        val startStr = MoneyFormat.formatDate(start)
        val endStr = MoneyFormat.formatDate(endInclusive)
        val label = if (startStr == endStr) startStr else "$startStr – $endStr"
        return DateRangeBounds(start, endExclusive, label)
    }

    fun shiftAnchor(
        period: ReportPeriod,
        anchorMillis: Long,
        direction: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = anchorMillis }
        when (period) {
            ReportPeriod.DAILY -> cal.add(Calendar.DAY_OF_YEAR, direction)
            ReportPeriod.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, direction)
            ReportPeriod.MONTHLY -> cal.add(Calendar.MONTH, direction)
            ReportPeriod.CUSTOM -> cal.add(Calendar.WEEK_OF_YEAR, direction)
        }
        return cal.timeInMillis
    }

    /**
     * Accrual-style P&L + Bookkeeper Tax Due & Cash Pull calculator.
     * Finalized invoices (by finalizedAtMillis) drive revenue, COGS, and required sales tax due.
     * Non-voided payments (by paymentDateMillis) drive Cash Drawer Pull, Checks, Card, and Other receipts.
     */
    fun computePnl(
        period: ReportPeriod,
        range: DateRangeBounds,
        invoices: List<JobInvoiceEntity>,
        allLineItems: List<InvoiceLineItemEntity>,
        payments: List<PaymentEntity>,
        expenses: List<OperatingExpenseEntity>
    ): PnlSummary {
        val periodFinalizedInvoices = invoices.filter { inv ->
            inv.invoiceState == "FINALIZED" &&
                inv.finalizedAtMillis != null &&
                inv.finalizedAtMillis >= range.startMillis &&
                inv.finalizedAtMillis < range.endExclusiveMillis
        }.sortedBy { it.finalizedAtMillis ?: it.createdAtMillis }

        // Payments & refunds tracked by paymentDateMillis (excluding voided or $0 records)
        val periodPayments = payments.filter { p ->
            !p.isVoided &&
                p.amountCents != 0L &&
                p.paymentDateMillis >= range.startMillis &&
                p.paymentDateMillis < range.endExclusiveMillis
        }.sortedBy { it.paymentDateMillis }

        val invoicesById = HashMap<Long, JobInvoiceEntity>(invoices.size * 2 + 1).apply {
            for (inv in invoices) put(inv.id, inv)
        }
        val paymentsByInvoiceId = linkedMapOf<Long, MutableList<PaymentEntity>>()
        for (p in periodPayments) {
            paymentsByInvoiceId.getOrPut(p.invoiceId) { ArrayList() }.add(p)
        }

        val relevantInvoiceIds = HashSet<Long>((periodFinalizedInvoices.size + paymentsByInvoiceId.size) * 2 + 1).apply {
            for (inv in periodFinalizedInvoices) add(inv.id)
            for (invId in paymentsByInvoiceId.keys) add(invId)
        }
        val linesByInvoice = HashMap<Long, MutableList<InvoiceLineItemEntity>>(relevantInvoiceIds.size * 2 + 1)
        if (relevantInvoiceIds.isNotEmpty()) {
            for (line in allLineItems) {
                if (line.invoiceId in relevantInvoiceIds) {
                    linesByInvoice.getOrPut(line.invoiceId) { ArrayList() }.add(line)
                }
            }
        }

        var partsRev = 0L
        var laborRev = 0L
        var otherRev = 0L
        var totalCogs = 0L
        var collectedTax = 0L
        var totalTaxableSales = 0L
        var totalNonTaxableSales = 0L

        data class TaxBucket(
            val label: String,
            val rateBps: Int,
            var count: Int = 0,
            var taxableCents: Long = 0L,
            var nonTaxableCents: Long = 0L,
            var taxDueCents: Long = 0L
        )
        val taxBuckets = linkedMapOf<Pair<String, Int>, TaxBucket>()

        for (inv in periodFinalizedInvoices) {
            val lines = linesByInvoice[inv.id].orEmpty()
            var invTaxable = 0L
            var invNonTaxable = 0L
            for (line in lines) {
                val lineRev = line.unitPriceCents * line.quantity
                val lineCost = line.unitCostSnapshotCents * line.quantity
                if (line.isTaxable && inv.taxRateBps > 0) {
                    invTaxable += lineRev
                } else {
                    invNonTaxable += lineRev
                }
                when (line.lineType) {
                    LineType.PART_STOCK.name, LineType.PART_DIRECT_JOB.name -> {
                        partsRev += lineRev
                        totalCogs += lineCost
                    }
                    LineType.LABOR.name -> {
                        laborRev += lineRev
                    }
                    LineType.SHOP_SUPPLIES.name, LineType.FEE.name -> {
                        otherRev += lineRev
                        totalCogs += lineCost
                    }
                    LineType.ADJUSTMENT_RETURN.name -> {
                        if (line.inventoryItemId != null || line.unitCostSnapshotCents != 0L) {
                            partsRev += lineRev
                            totalCogs += lineCost
                        } else {
                            otherRev += lineRev
                        }
                    }
                }
            }
            collectedTax += inv.taxCents
            totalTaxableSales += invTaxable
            totalNonTaxableSales += invNonTaxable

            val bucketKey = inv.taxProfileLabel.ifBlank { "Standard Tax" } to inv.taxRateBps
            val bucket = taxBuckets.getOrPut(bucketKey) {
                TaxBucket(bucketKey.first, bucketKey.second)
            }
            bucket.count += 1
            bucket.taxableCents += invTaxable
            bucket.nonTaxableCents += invNonTaxable
            bucket.taxDueCents += inv.taxCents
        }

        val taxBreakdown = taxBuckets.values
            .sortedByDescending { it.rateBps }
            .map {
                TaxRateBreakdown(
                    profileLabel = it.label,
                    taxRateBps = it.rateBps,
                    invoiceCount = it.count,
                    taxableSalesCents = it.taxableCents,
                    nonTaxableSalesCents = it.nonTaxableCents,
                    taxDueCents = it.taxDueCents
                )
            }

        val totalRevenue = partsRev + laborRev + otherRev
        val grossProfit = totalRevenue - totalCogs

        val periodExpenses = expenses.filter {
            it.expenseDateMillis >= range.startMillis && it.expenseDateMillis < range.endExclusiveMillis
        }
        val totalOperatingExpenses = periodExpenses.sumOf { it.amountCents }
        val expensesByCategory = periodExpenses
            .groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }

        val netProfitLoss = grossProfit - totalOperatingExpenses

        var cashPay = 0L
        var cashRefunds = 0L
        var checkPay = 0L
        var cardPay = 0L
        var otherPay = 0L

        for (p in periodPayments) {
            when (p.method) {
                PaymentMethod.CASH.name -> {
                    cashPay += p.amountCents
                    if (p.isRefund || p.amountCents < 0L) {
                        cashRefunds += kotlin.math.abs(p.amountCents)
                    }
                }
                PaymentMethod.CHECK.name -> checkPay += p.amountCents
                PaymentMethod.CARD.name -> cardPay += p.amountCents
                else -> otherPay += p.amountCents
            }
        }
        val cashReceived = cashPay + checkPay + cardPay + otherPay
        val cashAndChecksPull = cashPay + checkPay

        // Bookkeeper Report: ONLY invoices where money actually exchanged hands during this range
        // (either customer paying the invoice OR shop giving the customer a refund).
        val bookkeeperEntries = ArrayList<BookkeeperInvoiceEntry>(paymentsByInvoiceId.size)
        val bookkeeperTaxBuckets = linkedMapOf<Pair<String, Int>, TaxBucket>()
        var bookkeeperTaxable = 0L
        var bookkeeperNonTaxable = 0L
        var bookkeeperSalesTax = 0L

        for ((invId, invPayments) in paymentsByInvoiceId) {
            val inv = invoicesById[invId] ?: continue
            var periodNet = 0L
            var periodCollected = 0L
            var periodRefunded = 0L
            var hasPayment = false
            var hasRefund = false
            var lastPayDate = Long.MIN_VALUE
            for (p in invPayments) {
                periodNet += p.amountCents
                if (p.isRefund || p.amountCents < 0L) {
                    hasRefund = true
                    periodRefunded += kotlin.math.abs(p.amountCents)
                } else if (p.amountCents > 0L) {
                    hasPayment = true
                    periodCollected += p.amountCents
                }
                if (p.paymentDateMillis > lastPayDate) {
                    lastPayDate = p.paymentDateMillis
                }
            }
            val lines = linesByInvoice[inv.id].orEmpty()
            val allocated = allocateBookkeeperAmounts(inv, lines, periodNet)
            bookkeeperTaxable += allocated.taxableCents
            bookkeeperNonTaxable += allocated.nonTaxableCents
            bookkeeperSalesTax += allocated.taxCents

            val bucketKey = inv.taxProfileLabel.ifBlank { "Standard Tax" } to inv.taxRateBps
            val bucket = bookkeeperTaxBuckets.getOrPut(bucketKey) {
                TaxBucket(bucketKey.first, bucketKey.second)
            }
            bucket.count += 1
            bucket.taxableCents += allocated.taxableCents
            bucket.nonTaxableCents += allocated.nonTaxableCents
            bucket.taxDueCents += allocated.taxCents

            bookkeeperEntries.add(
                BookkeeperInvoiceEntry(
                    invoice = inv,
                    lastPaymentDateMillis = if (lastPayDate == Long.MIN_VALUE) range.startMillis else lastPayDate,
                    periodPaymentCount = invPayments.size,
                    periodNetAmountCents = periodNet,
                    periodCollectedCents = periodCollected,
                    periodRefundedCents = periodRefunded,
                    periodTaxableSalesCents = allocated.taxableCents,
                    periodNonTaxableSalesCents = allocated.nonTaxableCents,
                    periodTaxCents = allocated.taxCents,
                    hasPaymentInPeriod = hasPayment,
                    hasRefundInPeriod = hasRefund
                )
            )
        }
        bookkeeperEntries.sortWith(
            compareBy<BookkeeperInvoiceEntry> { it.lastPaymentDateMillis }
                .thenBy { it.invoice.invoiceNumber }
        )
        val bookkeeperTaxBreakdown = bookkeeperTaxBuckets.values
            .sortedByDescending { it.rateBps }
            .map {
                TaxRateBreakdown(
                    profileLabel = it.label,
                    taxRateBps = it.rateBps,
                    invoiceCount = it.count,
                    taxableSalesCents = it.taxableCents,
                    nonTaxableSalesCents = it.nonTaxableCents,
                    taxDueCents = it.taxDueCents
                )
            }
        val bookkeeperNetSales = bookkeeperTaxable + bookkeeperNonTaxable

        // Open receivables across all finalized (non-voided) positive-total invoices
        val activeFinalized = invoices.filter { it.invoiceState == "FINALIZED" && it.totalCents > 0L }
        var totalReceivables = 0L
        var unpaidCount = 0
        var partialCount = 0
        for (inv in activeFinalized) {
            val balance = maxOf(0L, inv.totalCents - inv.amountPaidCents)
            totalReceivables += balance
            if (balance > 0L) {
                if (inv.amountPaidCents <= 0L) unpaidCount++ else partialCount++
            }
        }

        return PnlSummary(
            period = period,
            range = range,
            partsRevenueCents = partsRev,
            laborRevenueCents = laborRev,
            otherRevenueCents = otherRev,
            totalSalesRevenueCents = totalRevenue,
            cogsCents = totalCogs,
            grossProfitCents = grossProfit,
            operatingExpensesCents = totalOperatingExpenses,
            netProfitLossCents = netProfitLoss,
            collectedSalesTaxCents = collectedTax,
            cashReceivedCents = cashReceived,
            unpaidReceivablesCents = totalReceivables,
            finalizedInvoiceCount = periodFinalizedInvoices.size,
            unpaidInvoiceCount = unpaidCount,
            partialInvoiceCount = partialCount,
            expensesByCategory = expensesByCategory,
            cashPaymentsCents = cashPay,
            cashRefundsCents = cashRefunds,
            checkPaymentsCents = checkPay,
            cardPaymentsCents = cardPay,
            otherPaymentsCents = otherPay,
            cashAndChecksPullCents = cashAndChecksPull,
            taxableSalesCents = totalTaxableSales,
            nonTaxableSalesCents = totalNonTaxableSales,
            taxBreakdown = taxBreakdown,
            periodInvoices = periodFinalizedInvoices,
            periodPayments = periodPayments,
            bookkeeperInvoices = bookkeeperEntries,
            bookkeeperTaxableSalesCents = bookkeeperTaxable,
            bookkeeperNonTaxableSalesCents = bookkeeperNonTaxable,
            bookkeeperSalesTaxCents = bookkeeperSalesTax,
            bookkeeperNetSalesCents = bookkeeperNetSales,
            bookkeeperTaxBreakdown = bookkeeperTaxBreakdown
        )
    }

    private data class AllocatedBookkeeperAmounts(
        val taxableCents: Long,
        val nonTaxableCents: Long,
        val taxCents: Long
    )

    private fun scaleCents(baseCents: Long, numerator: Long, denominator: Long): Long {
        if (baseCents == 0L || numerator == 0L || denominator == 0L) return 0L
        return BigDecimal.valueOf(baseCents)
            .multiply(BigDecimal.valueOf(numerator))
            .divide(BigDecimal.valueOf(denominator), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    private fun allocateProportional(
        targetTotalCents: Long,
        baseTaxableCents: Long,
        baseNonTaxableCents: Long,
        baseTaxCents: Long,
        baseTotalCents: Long
    ): AllocatedBookkeeperAmounts {
        if (targetTotalCents == 0L) return AllocatedBookkeeperAmounts(0L, 0L, 0L)
        if (baseTotalCents != 0L && targetTotalCents == baseTotalCents) {
            return AllocatedBookkeeperAmounts(baseTaxableCents, baseNonTaxableCents, baseTaxCents)
        }
        if (baseTotalCents == 0L) {
            return AllocatedBookkeeperAmounts(0L, targetTotalCents, 0L)
        }
        val tax = scaleCents(baseTaxCents, targetTotalCents, baseTotalCents)
        return when {
            baseTaxableCents == 0L -> AllocatedBookkeeperAmounts(
                taxableCents = 0L,
                nonTaxableCents = targetTotalCents - tax,
                taxCents = tax
            )
            baseNonTaxableCents == 0L -> AllocatedBookkeeperAmounts(
                taxableCents = targetTotalCents - tax,
                nonTaxableCents = 0L,
                taxCents = tax
            )
            else -> {
                val taxable = scaleCents(baseTaxableCents, targetTotalCents, baseTotalCents)
                val nonTaxable = targetTotalCents - tax - taxable
                AllocatedBookkeeperAmounts(taxable, nonTaxable, tax)
            }
        }
    }

    private fun allocateBookkeeperAmounts(
        inv: JobInvoiceEntity,
        lines: List<InvoiceLineItemEntity>,
        periodNetAmountCents: Long
    ): AllocatedBookkeeperAmounts {
        if (periodNetAmountCents == 0L) return AllocatedBookkeeperAmounts(0L, 0L, 0L)

        var invTaxable = 0L
        var invNonTaxable = 0L
        var returnTaxable = 0L
        var returnNonTaxable = 0L
        if (lines.isNotEmpty()) {
            for (line in lines) {
                val lineRev = line.unitPriceCents * line.quantity
                val lineIsTaxable = line.isTaxable && inv.taxRateBps > 0
                if (lineIsTaxable) invTaxable += lineRev else invNonTaxable += lineRev
                if (line.lineType == LineType.ADJUSTMENT_RETURN.name && lineRev < 0L) {
                    if (lineIsTaxable) returnTaxable += lineRev else returnNonTaxable += lineRev
                }
            }
        } else {
            if (inv.taxRateBps > 0 && inv.taxCents != 0L) {
                invTaxable = inv.subtotalCents
                invNonTaxable = 0L
            } else {
                invTaxable = 0L
                invNonTaxable = inv.subtotalCents
            }
        }

        val invTax = inv.taxCents
        val invTotal = inv.totalCents

        // Exact match with invoice total (full payment on sale OR full payout on standalone refund)
        if (invTotal != 0L && periodNetAmountCents == invTotal) {
            return AllocatedBookkeeperAmounts(invTaxable, invNonTaxable, invTax)
        }

        // Net refund paid out against a positive or zero-total invoice (e.g., post-sale return/refund)
        if (periodNetAmountCents < 0L && invTotal >= 0L) {
            val returnTax = if (returnTaxable < 0L && inv.taxRateBps > 0) {
                -calculateTaxCents(-returnTaxable, inv.taxRateBps)
            } else {
                0L
            }
            val returnTotal = returnTaxable + returnNonTaxable + returnTax
            if (returnTotal < 0L) {
                return allocateProportional(
                    targetTotalCents = periodNetAmountCents,
                    baseTaxableCents = returnTaxable,
                    baseNonTaxableCents = returnNonTaxable,
                    baseTaxCents = returnTax,
                    baseTotalCents = returnTotal
                )
            }
            if (invTotal > 0L) {
                return allocateProportional(
                    targetTotalCents = periodNetAmountCents,
                    baseTaxableCents = invTaxable,
                    baseNonTaxableCents = invNonTaxable,
                    baseTaxCents = invTax,
                    baseTotalCents = invTotal
                )
            }
            if (inv.taxRateBps > 0) {
                val subtotal = scaleCents(periodNetAmountCents, 10000L, 10000L + inv.taxRateBps.toLong())
                val tax = periodNetAmountCents - subtotal
                return AllocatedBookkeeperAmounts(subtotal, 0L, tax)
            }
            return AllocatedBookkeeperAmounts(0L, periodNetAmountCents, 0L)
        }

        // Partial payment on positive invoice, partial payout on refund invoice, or overpayment
        if (invTotal != 0L) {
            return allocateProportional(
                targetTotalCents = periodNetAmountCents,
                baseTaxableCents = invTaxable,
                baseNonTaxableCents = invNonTaxable,
                baseTaxCents = invTax,
                baseTotalCents = invTotal
            )
        }

        return if (inv.taxRateBps > 0) {
            val subtotal = scaleCents(periodNetAmountCents, 10000L, 10000L + inv.taxRateBps.toLong())
            val tax = periodNetAmountCents - subtotal
            AllocatedBookkeeperAmounts(subtotal, 0L, tax)
        } else {
            AllocatedBookkeeperAmounts(0L, periodNetAmountCents, 0L)
        }
    }
}
