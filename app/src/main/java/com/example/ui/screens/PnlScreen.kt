package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.ExpenseCategory
import com.example.data.db.OperatingExpenseEntity
import com.example.domain.MoneyFormat
import com.example.domain.PnlSummary
import com.example.domain.ReportPeriod
import com.example.ui.components.NmeChoiceGrid
import com.example.ui.components.NmeDialogSectionCard
import com.example.ui.components.NmeModalDialog
import com.example.ui.CloudSyncViewModel
import com.example.ui.ShopViewModel
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionCard
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.RusticBrown

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PnlScreen(
    viewModel: ShopViewModel,
    cloudSyncViewModel: CloudSyncViewModel,
    summary: PnlSummary,
    expenses: List<OperatingExpenseEntity>,
    modifier: Modifier = Modifier
) {
    var showAddExpense by remember { mutableStateOf(false) }
    var expenseToDelete by remember { mutableStateOf<OperatingExpenseEntity?>(null) }
    var showCustomDatePicker by remember { mutableStateOf(false) }

    val customRangeMillis by viewModel.customRangeMillis.collectAsStateWithLifecycle()
    val isCloudSyncing by cloudSyncViewModel.isSyncing.collectAsStateWithLifecycle()

    val exportPnlCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportPnlCsvToUri(uri)
        }
    }

    val exportSalesCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportSalesLedgerCsvToUri(uri)
        }
    }

    val periodExpenses = remember(expenses, summary.range) {
        expenses.filter {
            it.expenseDateMillis >= summary.range.startMillis &&
                it.expenseDateMillis < summary.range.endExclusiveMillis
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Quick Print Sales Report Action
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Profit & Loss", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                Text("Tax due, bookkeeper cash pull & paid/refunded invoices", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = { viewModel.generateAndPreviewSalesReportPdf() },
                    modifier = Modifier.testTag("pnl_header_print_sales_button")
                ) {
                    Icon(Icons.Filled.Print, contentDescription = "Print Sales and Bookkeeper PDF", tint = ForestGreen)
                }
                IconButton(
                    onClick = { exportSalesCsvLauncher.launch("NME_Sales_${summary.period.name}.csv") },
                    modifier = Modifier.testTag("pnl_header_export_sales_csv")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = "Export Sales CSV", tint = ForestGreen)
                }
            }
        }

        // Period Selector (Daily / Weekly / Monthly / Custom) + Date Navigation
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ReportPeriod.entries.forEach { period ->
                        FilterChip(
                            selected = summary.period == period,
                            onClick = {
                                if (period == ReportPeriod.CUSTOM) {
                                    showCustomDatePicker = true
                                } else {
                                    viewModel.setReportPeriod(period)
                                }
                            },
                            label = {
                                Text(
                                    period.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("pnl_period_${period.name.lowercase()}")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { viewModel.shiftReportDate(-1) },
                        modifier = Modifier.testTag("pnl_prev_period")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous period")
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = summary.range.displayLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "${summary.bookkeeperInvoices.size} paid/refunded invoice(s) • ${summary.periodPayments.size} transaction(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                    IconButton(
                        onClick = { viewModel.shiftReportDate(+1) },
                        modifier = Modifier.testTag("pnl_next_period")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next period")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showCustomDatePicker = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pnl_pick_custom_dates")
                    ) {
                        Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Custom Dates", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { viewModel.resetReportToToday() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Current Period", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Required Sales Tax Due (End-of-Week / Custom Period Liability Breakdown)
        RequiredSalesTaxCard(summary = summary)

        // Bookkeeper Cash Pull (Drawer Cash + Checks vs. Card/Electronic)
        BookkeeperCashPullCard(summary = summary)

        // Print Sales & Bookkeeper PDF, CSV Exports, and Desktop Cloud Sync Report
        SalesReportActionsCard(
            summary = summary,
            isCloudSyncing = isCloudSyncing,
            onPrintSalesAndBookkeeperPdf = { viewModel.generateAndPreviewSalesReportPdf() },
            onPrintPnlPdf = { viewModel.generateAndPreviewPnlPdf() },
            onExportSalesCsv = { exportSalesCsvLauncher.launch("NME_Sales_${summary.period.name}.csv") },
            onExportPnlCsv = { exportPnlCsvLauncher.launch("NME_PnL_${summary.period.name}.csv") },
            onPublishToDesktopCloud = {
                cloudSyncViewModel.publishBookkeeperReport(summary) { msg ->
                    viewModel.emitMessage(msg)
                }
            }
        )

        // Hero Net Profit / Loss Card with explicit +/- sign and trend icon
        val isPositiveNet = summary.netProfitLossCents >= 0L
        Surface(
            color = if (isPositiveNet) ForestGreen else DangerCrimson,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("pnl_net_profit_card")
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isPositiveNet) "NET PROFIT" else "NET LOSS",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Icon(
                        imageVector = if (isPositiveNet) Icons.Filled.TrendingUp else Icons.Filled.TrendingDown,
                        contentDescription = if (isPositiveNet) "Positive net profit" else "Negative net loss",
                        tint = Color.White
                    )
                }
                Text(
                    text = MoneyFormat.centsToSignedDollars(summary.netProfitLossCents),
                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = NmeMonoFont),
                    color = Color.White
                )
                Text(
                    text = "Gross Profit (${MoneyFormat.centsToSignedDollars(summary.grossProfitCents)}) minus Recorded Operating Expenses (${MoneyFormat.centsToDollars(summary.operatingExpensesCents)}). Only as complete as recorded expenses.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }

        // 2x2 Key Metrics Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile(
                label = "Sales Revenue",
                value = MoneyFormat.centsToDollars(summary.totalSalesRevenueCents),
                subtitle = "Excludes sales tax",
                accentColor = ForestGreen,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "COGS",
                value = MoneyFormat.centsToDollars(summary.cogsCents),
                subtitle = "Historical sold cost",
                accentColor = RusticBrown,
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile(
                label = "Gross Profit",
                value = MoneyFormat.centsToSignedDollars(summary.grossProfitCents),
                subtitle = "Revenue − COGS",
                accentColor = if (summary.grossProfitCents >= 0L) ProfitPine else DangerCrimson,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Operating Exp.",
                value = MoneyFormat.centsToDollars(summary.operatingExpensesCents),
                subtitle = "${periodExpenses.size} entry(s)",
                accentColor = AmberAlert,
                modifier = Modifier.weight(1f)
            )
        }

        // Revenue Breakdown (Parts, Labor, Other Sales)
        SectionCard(
            title = "Revenue Breakdown",
            subtitle = "Finalized sales net of returns & discounts"
        ) {
            val totalForBar = summary.totalSalesRevenueCents.coerceAtLeast(1L)
            RevenueBreakdownRow("Parts & Equipment", summary.partsRevenueCents, totalForBar, ForestGreen)
            Spacer(Modifier.height(10.dp))
            RevenueBreakdownRow("Labor", summary.laborRevenueCents, totalForBar, RusticBrown)
            Spacer(Modifier.height(10.dp))
            RevenueBreakdownRow("Shop Supplies & Fees", summary.otherRevenueCents, totalForBar, ProfitPine)
        }

        // Receivables, Cash Received & Collected Sales Tax (Tracked Separately!)
        SectionCard(
            title = "Cash, Receivables & Sales Tax",
            subtitle = "Tracked separately from accrual sales revenue"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PnlLineItem("Cash Received (by Payment Date)", MoneyFormat.centsToDollars(summary.cashReceivedCents), ProfitPine)
                HorizontalDivider()
                PnlLineItem(
                    "Open Unpaid Receivables (${summary.unpaidInvoiceCount} unpaid, ${summary.partialInvoiceCount} partial)",
                    MoneyFormat.centsToDollars(summary.unpaidReceivablesCents),
                    if (summary.unpaidReceivablesCents > 0L) AmberAlert else ProfitPine
                )
                HorizontalDivider()
                PnlLineItem(
                    "Collected Sales Tax (Liability — Never Revenue)",
                    MoneyFormat.centsToDollars(summary.collectedSalesTaxCents),
                    MaterialTheme.colorScheme.secondary
                )
            }
        }

        // Finalized Sales Ledger in Selected Period
        FinalizedSalesLedgerCard(summary = summary)

        // Operating Expenses Card + Manual Entry
        SectionCard(
            title = "Operating Expenses",
            subtitle = "Wages, rent, utilities, insurance, shop overhead (supplier stock is inventory, not immediate expense)"
        ) {
            Button(
                onClick = { showAddExpense = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pnl_add_expense_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Record Operating Expense")
            }
            Spacer(Modifier.height(10.dp))

            if (periodExpenses.isEmpty()) {
                Text(
                    "No operating expenses recorded for ${summary.range.displayLabel}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                periodExpenses.forEachIndexed { idx, exp ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = runCatching { ExpenseCategory.valueOf(exp.category).label }.getOrDefault(exp.category),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = MoneyFormat.formatDate(exp.expenseDateMillis) +
                                    if (exp.note.isNotBlank()) " • ${exp.note}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "-${MoneyFormat.centsToDollars(exp.amountCents)}",
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = NmeMonoFont, fontWeight = FontWeight.Bold),
                                color = DangerCrimson,
                                maxLines = 1,
                                softWrap = false
                            )
                            IconButton(onClick = { expenseToDelete = exp }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete expense", tint = DangerCrimson)
                            }
                        }
                    }
                    if (idx < periodExpenses.lastIndex) HorizontalDivider()
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showAddExpense) {
        AddOperatingExpenseDialog(
            defaultDateMillis = summary.range.startMillis.coerceAtMost(System.currentTimeMillis()),
            onSave = { category, amountCents, note ->
                viewModel.addOperatingExpense(
                    category = category.name,
                    amountCents = amountCents,
                    note = note,
                    dateMillis = System.currentTimeMillis()
                )
                showAddExpense = false
            },
            onDismiss = { showAddExpense = false }
        )
    }

    if (expenseToDelete != null) {
        val exp = expenseToDelete!!
        ConfirmationDialog(
            title = "Delete Operating Expense?",
            message = "Remove ${MoneyFormat.centsToDollars(exp.amountCents)} (${exp.category}) from P&L?",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                viewModel.deleteOperatingExpense(exp)
                expenseToDelete = null
            },
            onDismiss = { expenseToDelete = null }
        )
    }

    if (showCustomDatePicker) {
        CustomTimeframePickerDialog(
            initialStartLocalMillis = customRangeMillis.first,
            initialEndInclusiveLocalMillis = customRangeMillis.second,
            onApplyRange = { startLocal, endLocal ->
                viewModel.setCustomReportRange(startLocal, endLocal)
                showCustomDatePicker = false
            },
            onDismiss = { showCustomDatePicker = false }
        )
    }
}

@Composable
private fun RevenueBreakdownRow(
    label: String,
    amountCents: Long,
    totalCents: Long,
    barColor: Color
) {
    val fraction = (amountCents.toFloat() / totalCents.toFloat()).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                MoneyFormat.centsToDollars(amountCents),
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = NmeMonoFont, fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun PnlLineItem(label: String, amount: String, amountColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(
            text = amount,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = NmeMonoFont, fontWeight = FontWeight.Bold),
            color = amountColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun AddOperatingExpenseDialog(
    defaultDateMillis: Long,
    onSave: (ExpenseCategory, Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    var category by remember { mutableStateOf(ExpenseCategory.SHOP_SUPPLIES) }
    var amountText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    val cents = MoneyFormat.parseDollarsToCents(amountText) ?: 0L
    val categories = ExpenseCategory.entries

    NmeModalDialog(
        title = "Operating Expense",
        subtitle = "Record shop overhead or bill",
        maxWidth = 560.dp,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = { onSave(category, cents, note) },
                enabled = cents > 0L,
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("expense_save_button")
            ) {
                Text("Save Expense", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NmeDialogSectionCard(title = "Category") {
                NmeChoiceGrid(
                    options = categories.map { it.label to (category == it) },
                    testTags = categories.map { "expense_category_${it.name.lowercase()}" },
                    onSelect = { idx -> category = categories[idx] }
                )
            }
            NmeDialogSectionCard(title = "Expense Details") {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expense_amount_input")
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note / Payee", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expense_note_input")
                )
            }
        }
    }
}
