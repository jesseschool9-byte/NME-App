package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.MoneyFormat
import com.example.domain.PnlCalculator
import com.example.domain.PnlSummary
import com.example.domain.ReportPeriod
import com.example.ui.components.SectionCard
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.RusticBrown
import java.util.Calendar
import java.util.TimeZone

/**
 * Highlights the required sales tax to remit for the selected period (Weekly, Daily, Monthly, or Custom),
 * broken down by Tehama County standard rate (8.5%), CA Agricultural partial exempt (3.5%), and exempt/custom rates.
 */
@Composable
fun RequiredSalesTaxCard(
    summary: PnlSummary,
    modifier: Modifier = Modifier
) {
    SectionCard(
        title = "Required Sales Tax to Pay",
        subtitle = "Tax on paid & refunded invoices for ${summary.range.displayLabel} (unpaid excluded)",
        modifier = modifier.testTag("pnl_tax_due_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                color = RusticBrown.copy(alpha = 0.12f),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, RusticBrown.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountBalance,
                            contentDescription = null,
                            tint = RusticBrown,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "TOTAL TAX DUE",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = RusticBrown
                            )
                            Text(
                                text = "${summary.bookkeeperInvoices.size} paid/refunded invoice(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = MoneyFormat.centsToDollars(summary.bookkeeperSalesTaxCents),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = NmeMonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = RusticBrown,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TaxBaseMiniTile(
                    label = "Taxable Sales",
                    amount = MoneyFormat.centsToDollars(summary.bookkeeperTaxableSalesCents),
                    modifier = Modifier.weight(1f)
                )
                TaxBaseMiniTile(
                    label = "Non-Taxable / Labor",
                    amount = MoneyFormat.centsToDollars(summary.bookkeeperNonTaxableSalesCents),
                    modifier = Modifier.weight(1f)
                )
            }

            if (summary.bookkeeperTaxBreakdown.isEmpty()) {
                Text(
                    text = "No paid or refunded invoices in this timeframe yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                HorizontalDivider()
                Text(
                    text = "Tax Breakdown by Rate",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                summary.bookkeeperTaxBreakdown.forEachIndexed { idx, bucket ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${bucket.profileLabel} (${MoneyFormat.bpsToPercentText(bucket.taxRateBps)})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${bucket.invoiceCount} inv • Taxable: ${MoneyFormat.centsToDollars(bucket.taxableSalesCents)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = MoneyFormat.centsToDollars(bucket.taxDueCents),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = NmeMonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = ForestGreen,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (idx < summary.bookkeeperTaxBreakdown.lastIndex) HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun TaxBaseMiniTile(
    label: String,
    amount: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = amount,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = NmeMonoFont,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Highlights the physical cash to pull from the register/drawer for the bookkeeper,
 * plus checks collected and bank-settled card/electronic payments.
 */
@Composable
fun BookkeeperCashPullCard(
    summary: PnlSummary,
    modifier: Modifier = Modifier
) {
    SectionCard(
        title = "Bookkeeper Cash Pull",
        subtitle = "Payments recorded during ${summary.range.displayLabel}",
        modifier = modifier.testTag("pnl_cash_pull_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                color = ForestGreen,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Payments,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "CASH TO PULL FROM DRAWER",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                            Text(
                                text = "Net physical cash collected",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.80f)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = MoneyFormat.centsToDollars(summary.cashPaymentsCents),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = NmeMonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (summary.cashRefundsCents > 0L) {
                Text(
                    text = "Includes -${MoneyFormat.centsToDollars(summary.cashRefundsCents)} paid out in cash refunds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberAlert,
                    fontWeight = FontWeight.Medium
                )
            }

            CashPullRow(
                label = "Checks to Hand to Bookkeeper",
                amount = MoneyFormat.centsToDollars(summary.checkPaymentsCents),
                amountColor = ForestGreen
            )
            HorizontalDivider()
            CashPullRow(
                label = "Total Cash + Checks Drop",
                amount = MoneyFormat.centsToDollars(summary.cashAndChecksPullCents),
                amountColor = ProfitPine,
                bold = true
            )
            HorizontalDivider()
            CashPullRow(
                label = "Card & Electronic (Bank Settled)",
                amount = MoneyFormat.centsToDollars(summary.cardPaymentsCents + summary.otherPaymentsCents),
                amountColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            CashPullRow(
                label = "Total Payments Collected (${summary.periodPayments.size})",
                amount = MoneyFormat.centsToDollars(summary.cashReceivedCents),
                amountColor = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun CashPullRow(
    label: String,
    amount: String,
    amountColor: Color,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = amount,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = NmeMonoFont,
                fontWeight = FontWeight.Bold
            ),
            color = amountColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Print, CSV export, and Desktop Cloud publish actions for the selected timeframe.
 */
@Composable
fun SalesReportActionsCard(
    summary: PnlSummary,
    isCloudSyncing: Boolean,
    onPrintSalesAndBookkeeperPdf: () -> Unit,
    onPrintPnlPdf: () -> Unit,
    onExportSalesCsv: () -> Unit,
    onExportPnlCsv: () -> Unit,
    onPublishToDesktopCloud: () -> Unit,
    modifier: Modifier = Modifier
) {
    SectionCard(
        title = "Print, Export & Desktop Sync",
        subtitle = "Print US Letter sales & bookkeeper reports for ${summary.range.displayLabel} or sync to desktop",
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPrintSalesAndBookkeeperPdf,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ForestGreen,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pnl_print_sales_report_button")
            ) {
                Icon(Icons.Filled.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Print Sales & Bookkeeper PDF",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPrintPnlPdf,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pnl_print_pdf_button")
                ) {
                    Icon(Icons.Filled.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("P&L PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onExportSalesCsv,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pnl_export_sales_csv_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sales CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onExportPnlCsv,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pnl_export_csv_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("P&L CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onPublishToDesktopCloud,
                    enabled = !isCloudSyncing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RusticBrown,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pnl_publish_cloud_report_button")
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Report", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * On-screen ledger of invoices where money exchanged hands (customer payment or refund)
 * during the selected period so the shop can verify exactly what will print on the Bookkeeper Report.
 */
@Composable
fun FinalizedSalesLedgerCard(
    summary: PnlSummary,
    modifier: Modifier = Modifier
) {
    val entries = summary.bookkeeperInvoices
    var expanded by remember(summary.range.displayLabel) { mutableStateOf(entries.size <= 5) }

    SectionCard(
        title = "Bookkeeper Invoices in Period (${entries.size})",
        subtitle = "Only invoices with payments or refunds in this period (unpaid invoices excluded)",
        modifier = modifier.testTag("pnl_sales_ledger_card")
    ) {
        if (entries.isEmpty()) {
            Text(
                text = "No paid or refunded invoices for ${summary.range.displayLabel}. Unpaid invoices stay off the bookkeeper report until money exchanges hands.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val visibleEntries = if (expanded) entries else entries.take(3)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleEntries.forEachIndexed { idx, entry ->
                    val inv = entry.invoice
                    val isNetRefund = entry.periodNetAmountCents < 0L || (entry.hasRefundInPeriod && !entry.hasPaymentInPeriod)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                    contentDescription = null,
                                    tint = if (isNetRefund) DangerCrimson else ForestGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${inv.invoiceNumber} • ${inv.customerName.ifBlank { "Walk-In" }}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${MoneyFormat.formatDate(entry.lastPaymentDateMillis)} • ${entry.activityLabel} • Tax ${MoneyFormat.bpsToPercentText(inv.taxRateBps)} (${MoneyFormat.centsToDollars(entry.periodTaxCents)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = MoneyFormat.centsToDollars(entry.periodNetAmountCents),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = NmeMonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (isNetRefund) DangerCrimson else ForestGreen,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (idx < visibleEntries.lastIndex) HorizontalDivider()
                }

                if (entries.size > 3) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            if (expanded) "Show Fewer Invoices" else "Show All ${entries.size} Invoices"
                        )
                    }
                }
            }
        }
    }
}

/**
 * Custom timeframe DateRangePickerDialog with quick presets and safe UTC -> Local calendar conversion.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomTimeframePickerDialog(
    initialStartLocalMillis: Long,
    initialEndInclusiveLocalMillis: Long,
    onApplyRange: (startLocalMillis: Long, endInclusiveLocalMillis: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val pickerState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = localMillisToUtcMidnight(initialStartLocalMillis),
        initialSelectedEndDateMillis = localMillisToUtcMidnight(initialEndInclusiveLocalMillis)
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    val utcStart = pickerState.selectedStartDateMillis
                    val utcEnd = pickerState.selectedEndDateMillis ?: utcStart
                    if (utcStart != null && utcEnd != null) {
                        onApplyRange(
                            utcMidnightToLocalMidnight(utcStart),
                            utcMidnightToLocalMidnight(utcEnd)
                        )
                    }
                },
                enabled = pickerState.selectedStartDateMillis != null,
                modifier = Modifier.testTag("custom_range_apply_button")
            ) {
                Text("Apply Dates")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Quick presets for 1-tap end-of-week / bookkeeper printing
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.DateRange,
                        contentDescription = null,
                        tint = ForestGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Quick Bookkeeper Presets",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            val now = System.currentTimeMillis()
                            val thisWeek = PnlCalculator.computeRange(ReportPeriod.WEEKLY, now)
                            onApplyRange(thisWeek.startMillis, thisWeek.endExclusiveMillis - 1L)
                        },
                        label = { Text("This Week", maxLines = 1) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            val lastWeekAnchor = PnlCalculator.shiftAnchor(
                                ReportPeriod.WEEKLY,
                                System.currentTimeMillis(),
                                -1
                            )
                            val lastWeek = PnlCalculator.computeRange(ReportPeriod.WEEKLY, lastWeekAnchor)
                            onApplyRange(lastWeek.startMillis, lastWeek.endExclusiveMillis - 1L)
                        },
                        label = { Text("Last Week", maxLines = 1) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            val now = System.currentTimeMillis()
                            val start = now - 29L * 86_400_000L
                            onApplyRange(start, now)
                        },
                        label = { Text("Last 30 Days", maxLines = 1) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            val thisMonth = PnlCalculator.computeRange(ReportPeriod.MONTHLY, System.currentTimeMillis())
                            onApplyRange(thisMonth.startMillis, thisMonth.endExclusiveMillis - 1L)
                        },
                        label = { Text("This Month", maxLines = 1) }
                    )
                }
            }
            HorizontalDivider()
            DateRangePicker(
                state = pickerState,
                title = {
                    Text(
                        text = "Select Report Date Range",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp)
                    )
                },
                showModeToggle = true,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}

private fun utcMidnightToLocalMidnight(utcMillis: Long): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = utcMillis
    }
    return Calendar.getInstance(TimeZone.getDefault()).apply {
        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun localMillisToUtcMidnight(localMillis: Long): Long {
    val localCal = Calendar.getInstance(TimeZone.getDefault()).apply {
        timeInMillis = localMillis
    }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        set(Calendar.YEAR, localCal.get(Calendar.YEAR))
        set(Calendar.MONTH, localCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, localCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
