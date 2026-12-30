package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.PaymentMethod
import com.example.data.db.isNoChargeInvoice
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.NmeModalDialog
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.AmberAlertContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DangerCrimsonContainer
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.ProfitPineContainer

internal fun invoiceMatchesAccountIdentity(
    invoice: JobInvoiceEntity,
    accountName: String,
    accountPhone: String
): Boolean {
    val acctName = accountName.trim()
    val invName = invoice.customerName.trim()
    val nameMatch = acctName.length >= 2 && invName.isNotEmpty() && (
        invName.equals(acctName, ignoreCase = true) ||
            invName.contains(acctName, ignoreCase = true) ||
            acctName.contains(invName, ignoreCase = true)
        )
    if (nameMatch) return true
    val acctDigits = accountPhone.filter { it.isDigit() }
    if (acctDigits.length < 7) return false
    val invDigits = invoice.customerPhone.filter { it.isDigit() }
    return invDigits.length >= 7 && acctDigits.takeLast(7) == invDigits.takeLast(7)
}

private enum class PreviousInvoicePayMode(val label: String) {
    PAID("Paid in Full"),
    UNPAID("Unpaid Balance"),
    PARTIAL("Partial Payment")
}

private enum class AccountInvoiceStatusFilter(val label: String) {
    ALL("All"),
    UNPAID("Unpaid"),
    PAID("Paid"),
    DRAFT("Drafts"),
    PRIOR("Prior")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountInvoicesDialog(
    account: CustomerAccountEntity,
    allInvoices: List<JobInvoiceEntity>,
    settings: ShopSettings,
    onOpenInvoice: (Long) -> Unit,
    onLinkInvoices: (accountId: Long, invoiceIds: List<Long>) -> Unit,
    onUnlinkInvoice: (invoiceId: Long) -> Unit,
    onCreatePreviousInvoice: (
        accountId: Long,
        customInvoiceNumber: String,
        invoiceDateMillis: Long,
        description: String,
        equipmentSummary: String,
        totalCents: Long,
        amountPaidCents: Long,
        paymentMethod: PaymentMethod,
        notes: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var showPreviousInvoiceDialog by remember { mutableStateOf(false) }
    var showLinkExistingDialog by remember { mutableStateOf(false) }
    var invoiceToDetach by remember { mutableStateOf<JobInvoiceEntity?>(null) }

    var searchQuery by remember(account.id) { mutableStateOf("") }
    var selectedYear by remember(account.id) { mutableStateOf<Int?>(null) } // null = All Years
    var statusFilter by remember(account.id) { mutableStateOf(AccountInvoiceStatusFilter.ALL) }

    // Single-pass extraction of this account's invoices + year counts (fast even with 1,000+ invoices)
    val accountData = remember(allInvoices, account.id) {
        val attached = ArrayList<JobInvoiceEntity>()
        val unlinked = ArrayList<JobInvoiceEntity>()
        val yearCounts = HashMap<Int, Int>()
        var suggestedMatches = 0

        for (inv in allInvoices) {
            if (inv.customerAccountId == account.id) {
                attached.add(inv)
                val yr = MoneyFormat.extractYear(inv.createdAtMillis)
                yearCounts[yr] = (yearCounts[yr] ?: 0) + 1
            } else if (inv.customerAccountId == null) {
                unlinked.add(inv)
                if (invoiceMatchesAccountIdentity(inv, account.name, account.phone)) {
                    suggestedMatches++
                }
            }
        }
        attached.sortByDescending { it.createdAtMillis }
        val sortedYears = yearCounts.entries
            .sortedByDescending { it.key }
            .map { it.key to it.value }
        QuadAccountInvoiceData(
            attached = attached,
            unlinked = unlinked,
            yearCounts = sortedYears,
            suggestedMatchCount = suggestedMatches
        )
    }

    val attachedInvoices = accountData.attached
    val yearCounts = accountData.yearCounts

    // If selectedYear no longer has any invoices (e.g., last one was detached), reset cleanly to All Years
    val effectiveYear = if (selectedYear != null && yearCounts.any { it.first == selectedYear }) {
        selectedYear
    } else {
        null
    }

    val filteredSummary = remember(attachedInvoices, searchQuery, effectiveYear, statusFilter) {
        val q = searchQuery.trim()
        val list = ArrayList<JobInvoiceEntity>(attachedInvoices.size)
        var billedCents = 0L
        var openCents = 0L

        for (inv in attachedInvoices) {
            if (effectiveYear != null && MoneyFormat.extractYear(inv.createdAtMillis) != effectiveYear) {
                continue
            }
            val matchesStatus = when (statusFilter) {
                AccountInvoiceStatusFilter.ALL -> true
                AccountInvoiceStatusFilter.UNPAID ->
                    inv.invoiceState == "FINALIZED" && inv.totalCents > 0L && inv.paymentStatus != "PAID"
                AccountInvoiceStatusFilter.PAID ->
                    inv.paymentStatus == "PAID" && inv.invoiceState != "VOIDED"
                AccountInvoiceStatusFilter.DRAFT ->
                    inv.invoiceState == "DRAFT"
                AccountInvoiceStatusFilter.PRIOR ->
                    inv.finalizeTransactionId?.startsWith("PREV-") == true
            }
            if (!matchesStatus) continue

            if (q.isNotEmpty()) {
                val matchesText = inv.invoiceNumber.contains(q, ignoreCase = true) ||
                    inv.jobNumber.contains(q, ignoreCase = true) ||
                    inv.equipmentMakeModel.contains(q, ignoreCase = true) ||
                    inv.serialNumber.contains(q, ignoreCase = true) ||
                    inv.requestedWork.contains(q, ignoreCase = true) ||
                    inv.equipmentItemsJson.contains(q, ignoreCase = true)
                if (!matchesText) continue
            }

            list.add(inv)
            if (inv.invoiceState == "FINALIZED") {
                billedCents += inv.totalCents
                if (inv.totalCents > 0L) {
                    openCents += maxOf(0L, inv.totalCents - inv.amountPaidCents)
                }
            }
        }
        FilteredAccountInvoiceSummary(
            invoices = list,
            totalBilledCents = billedCents,
            openBalanceCents = openCents
        )
    }

    val resolvedTaxBps = settings.resolveAccountTaxRateBps(account)

    val subtitleText = listOf(account.phone, account.address)
        .filter { it.isNotBlank() }
        .joinToString(" • ")
        .ifBlank { null }

    NmeModalDialog(
        title = account.name,
        subtitle = subtitleText,
        headerBadge = {
            CustomerTaxProfileBadge(
                taxProfileType = account.taxProfile,
                taxRateBps = resolvedTaxBps
            )
        },
        onDismiss = onDismiss,
        fillHeightFraction = 0.92f,
        maxWidth = 660.dp,
        closeButtonTestTag = "account_invoices_close_button",
        bodyPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        footer = {
            Text(
                text = if (filteredSummary.invoices.isNotEmpty()) "Tap any invoice to open it" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Back", maxLines = 1)
            }
        }
    ) {

                // Summary Strip (adapts live to year/status/search filters)
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (effectiveYear != null) "$effectiveYear Invoices" else "Attached Invoices",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Text(
                                text = if (filteredSummary.invoices.size == attachedInvoices.size) {
                                    when (attachedInvoices.size) {
                                        0 -> "None yet"
                                        1 -> "1 Invoice"
                                        else -> "${attachedInvoices.size} Invoices"
                                    }
                                } else {
                                    "${filteredSummary.invoices.size} of ${attachedInvoices.size}"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Total Billed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Text(
                                text = MoneyFormat.centsToDollars(filteredSummary.totalBilledCents),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "Open Balance",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Text(
                                text = MoneyFormat.centsToDollars(filteredSummary.openBalanceCents),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (filteredSummary.openBalanceCents > 0L) DangerCrimson else ProfitPine
                            )
                        }
                    }
                }

                // Primary Actions: Add Previous Invoice / Link Existing Invoices
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showPreviousInvoiceDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("account_add_previous_invoice_button")
                    ) {
                        Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Previous Invoice", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { showLinkExistingDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("account_link_existing_invoices_button")
                    ) {
                        Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (accountData.suggestedMatchCount > 0) {
                                "Link (${accountData.suggestedMatchCount})"
                            } else {
                                "Link Existing"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Search, Year, & Status Filters (makes navigating 300-600+ invoices effortless!)
                if (attachedInvoices.isNotEmpty()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                "Search invoice #, job #, equipment...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("account_invoices_search_input")
                    )

                    if (yearCounts.size > 1) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item(key = "year_all") {
                                FilterChip(
                                    selected = effectiveYear == null,
                                    onClick = { selectedYear = null },
                                    label = { Text("All Years (${attachedInvoices.size})") },
                                    modifier = Modifier.testTag("account_year_chip_all")
                                )
                            }
                            items(yearCounts, key = { "year_${it.first}" }) { (year, count) ->
                                FilterChip(
                                    selected = effectiveYear == year,
                                    onClick = { selectedYear = year },
                                    label = { Text("$year ($count)") },
                                    modifier = Modifier.testTag("account_year_chip_$year")
                                )
                            }
                        }
                    }

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(AccountInvoiceStatusFilter.entries, key = { it.name }) { filter ->
                            FilterChip(
                                selected = statusFilter == filter,
                                onClick = { statusFilter = filter },
                                label = { Text(filter.label) },
                                modifier = Modifier.testTag("account_status_chip_${filter.name.lowercase()}")
                            )
                        }
                    }
                }

                // Virtualized Scrollable Invoice List (handles hundreds/thousands of rows smoothly)
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (attachedInvoices.isEmpty()) {
                        Surface(
                            color = AmberAlertContainer.copy(alpha = 0.45f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, AmberAlert.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Receipt,
                                    contentDescription = null,
                                    tint = AmberAlert,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "No Invoices Attached Yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Tap Previous Invoice to record a prior paper or pre-app invoice on this account, or tap Link Existing to attach invoices already in the app.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (filteredSummary.invoices.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "No matching invoices",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                TextButton(
                                    onClick = {
                                        searchQuery = ""
                                        selectedYear = null
                                        statusFilter = AccountInvoiceStatusFilter.ALL
                                    }
                                ) {
                                    Text("Reset Filters")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("account_invoices_list"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(
                                items = filteredSummary.invoices,
                                key = { it.id },
                                contentType = { "account_invoice" }
                            ) { inv ->
                                AccountInvoiceRowCard(
                                    inv = inv,
                                    accountName = account.name,
                                    onOpen = { onOpenInvoice(inv.id) },
                                    onRequestDetach = { invoiceToDetach = inv }
                                )
                            }
                        }
                    }
                }

    }

    if (showPreviousInvoiceDialog) {
        PreviousAccountInvoiceDialog(
            account = account,
            onSave = { customInvNum, dateMillis, desc, equip, totalCents, paidCents, method, notes, keepOpen ->
                onCreatePreviousInvoice(
                    account.id,
                    customInvNum,
                    dateMillis,
                    desc,
                    equip,
                    totalCents,
                    paidCents,
                    method,
                    notes
                )
                if (!keepOpen) {
                    showPreviousInvoiceDialog = false
                }
            },
            onDismiss = { showPreviousInvoiceDialog = false }
        )
    }

    if (showLinkExistingDialog) {
        LinkExistingInvoicesDialog(
            account = account,
            unlinkedInvoices = accountData.unlinked,
            onAttach = { selectedIds ->
                onLinkInvoices(account.id, selectedIds)
                showLinkExistingDialog = false
            },
            onDismiss = { showLinkExistingDialog = false }
        )
    }

    if (invoiceToDetach != null) {
        val target = invoiceToDetach!!
        ConfirmationDialog(
            title = "Detach Invoice from Account?",
            message = "Unlink ${target.invoiceNumber} from \"${account.name}\"? The invoice itself will stay intact in Invoices & Receipts.",
            confirmLabel = "Detach",
            isDestructive = false,
            onConfirm = {
                onUnlinkInvoice(target.id)
                invoiceToDetach = null
            },
            onDismiss = { invoiceToDetach = null }
        )
    }
}

private data class QuadAccountInvoiceData(
    val attached: List<JobInvoiceEntity>,
    val unlinked: List<JobInvoiceEntity>,
    val yearCounts: List<Pair<Int, Int>>,
    val suggestedMatchCount: Int
)

private data class FilteredAccountInvoiceSummary(
    val invoices: List<JobInvoiceEntity>,
    val totalBilledCents: Long,
    val openBalanceCents: Long
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountInvoiceRowCard(
    inv: JobInvoiceEntity,
    accountName: String,
    onOpen: () -> Unit,
    onRequestDetach: () -> Unit
) {
    val isRefund = inv.totalCents < 0L
    val balanceDue = if (inv.invoiceState == "FINALIZED" && inv.totalCents > 0L) {
        maxOf(0L, inv.totalCents - inv.amountPaidCents)
    } else {
        0L
    }
    val (statusBg, statusFg, statusLabel) = when {
        inv.invoiceState == "VOIDED" -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "VOIDED"
        )
        inv.invoiceState == "DRAFT" -> Triple(
            AmberAlertContainer,
            AmberAlert,
            "DRAFT"
        )
        isRefund -> Triple(
            DangerCrimsonContainer,
            DangerCrimson,
            if (inv.paymentStatus == "PAID") "REFUNDED" else "REFUND DUE"
        )
        inv.isNoChargeInvoice() -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            "NO CHARGE"
        )
        inv.paymentStatus == "PAID" -> Triple(
            ProfitPineContainer,
            ProfitPine,
            "PAID"
        )
        inv.paymentStatus == "PARTIAL" -> Triple(
            AmberAlertContainer,
            AmberAlert,
            "PARTIAL"
        )
        else -> Triple(
            DangerCrimsonContainer,
            DangerCrimson,
            "UNPAID"
        )
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("account_invoice_row_${inv.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = inv.invoiceNumber,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = NmeMonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        color = statusBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = statusLabel,
                            color = statusFg,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = NmeMonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (inv.finalizeTransactionId?.startsWith("PREV-") == true) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "PRIOR",
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = inv.equipmentMakeModel.ifBlank { inv.requestedWork.ifBlank { "Shop Service" } },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append("Created ${MoneyFormat.formatDate(inv.createdAtMillis)}")
                        inv.finalizedAtMillis?.let { finMillis ->
                            append(" • Finished ${MoneyFormat.formatDate(finMillis)}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append("Total ")
                        append(MoneyFormat.centsToDollars(inv.totalCents))
                        if (balanceDue > 0L) {
                            append(" • Due ")
                            append(MoneyFormat.centsToDollars(balanceDue))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                    color = if (balanceDue > 0L) DangerCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onRequestDetach,
                modifier = Modifier.testTag("detach_account_invoice_${inv.id}")
            ) {
                Icon(
                    Icons.Filled.LinkOff,
                    contentDescription = "Detach ${inv.invoiceNumber} from $accountName",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreviousAccountInvoiceDialog(
    account: CustomerAccountEntity,
    onSave: (
        customInvoiceNumber: String,
        invoiceDateMillis: Long,
        description: String,
        equipmentSummary: String,
        totalCents: Long,
        amountPaidCents: Long,
        paymentMethod: PaymentMethod,
        notes: String,
        keepOpenForAnother: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var customInvoiceNumber by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(MoneyFormat.formatDateShort(System.currentTimeMillis())) }
    var description by remember { mutableStateOf("") }
    var totalText by remember { mutableStateOf("") }
    var payMode by remember { mutableStateOf(PreviousInvoicePayMode.PAID) }
    var partialPaidText by remember { mutableStateOf("") }
    var paymentMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var notes by remember { mutableStateOf("") }
    var addedInSessionCount by remember { mutableStateOf(0) }

    val parsedDateMillis = MoneyFormat.parseDateShort(dateText)
    val parsedTotalCents = MoneyFormat.parseDollarsToCents(totalText)
    val parsedPartialCents = MoneyFormat.parseDollarsToCents(partialPaidText)

    val resolvedPaidCents: Long? = when (payMode) {
        PreviousInvoicePayMode.PAID -> parsedTotalCents
        PreviousInvoicePayMode.UNPAID -> 0L
        PreviousInvoicePayMode.PARTIAL -> parsedPartialCents
    }

    val partialInvalid = payMode == PreviousInvoicePayMode.PARTIAL && (
        parsedPartialCents == null ||
            parsedTotalCents == null ||
            parsedPartialCents <= 0L ||
            parsedPartialCents >= parsedTotalCents
        )

    val canSave = parsedDateMillis != null &&
        description.isNotBlank() &&
        parsedTotalCents != null &&
        parsedTotalCents > 0L &&
        resolvedPaidCents != null &&
        !partialInvalid

    fun submit(keepOpen: Boolean) {
        val dateMs = parsedDateMillis ?: return
        val total = parsedTotalCents ?: return
        val paid = resolvedPaidCents ?: return
        onSave(
            customInvoiceNumber.trim(),
            dateMs,
            description.trim(),
            description.trim(),
            total,
            paid,
            paymentMethod,
            notes.trim(),
            keepOpen
        )
        if (keepOpen) {
            addedInSessionCount++
            customInvoiceNumber = ""
            description = ""
            totalText = ""
            partialPaidText = ""
            notes = ""
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .widthIn(max = 620.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Tinted Header Banner
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Add Previous Invoice",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (addedInSessionCount > 0) {
                                    "${account.name} • $addedInSessionCount added"
                                } else {
                                    "For ${account.name}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close add previous invoice",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = customInvoiceNumber,
                        onValueChange = { customInvoiceNumber = it },
                        label = { Text("Original Invoice #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("e.g. INV-1840 (blank = auto)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("previous_invoice_number_input")
                    )

                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { dateText = it },
                        label = { Text("Invoice Date *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("MM/DD/YYYY") },
                        singleLine = true,
                        isError = dateText.isNotBlank() && parsedDateMillis == null,
                        supportingText = {
                            if (parsedDateMillis != null) {
                                Text("Dated ${MoneyFormat.formatDate(parsedDateMillis)}")
                            } else {
                                Text("Format MM/DD/YYYY (e.g. 08/15/2025)")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("previous_invoice_date_input")
                    )

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Equipment / Service *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("e.g. Stihl MS 271 Carb Rebuild") },
                        maxLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("previous_invoice_description_input")
                    )

                    OutlinedTextField(
                        value = totalText,
                        onValueChange = { totalText = it },
                        label = { Text("Invoice Total ($) *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("0.00") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("previous_invoice_total_input")
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        text = "Payment Status",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val payModes = PreviousInvoicePayMode.entries
                    CompactChoiceGrid(
                        options = payModes.map { it.label to (payMode == it) },
                        testTags = payModes.map { "previous_invoice_paymode_${it.name.lowercase()}" },
                        onSelect = { idx -> payMode = payModes[idx] }
                    )

                    if (payMode == PreviousInvoicePayMode.PARTIAL) {
                        OutlinedTextField(
                            value = partialPaidText,
                            onValueChange = { partialPaidText = it },
                            label = { Text("Amount Paid ($) *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("0.00") },
                            singleLine = true,
                            isError = partialPaidText.isNotBlank() && partialInvalid,
                            supportingText = {
                                if (parsedTotalCents != null && parsedPartialCents != null && !partialInvalid) {
                                    val rem = parsedTotalCents - parsedPartialCents
                                    Text("Remaining balance due: ${MoneyFormat.centsToDollars(rem)}")
                                } else {
                                    Text("Must be greater than $0.00 and less than total")
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("previous_invoice_partial_paid_input")
                        )
                    }

                    if (payMode != PreviousInvoicePayMode.UNPAID) {
                        Text(
                            text = "Payment Method",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val methods = PaymentMethod.entries
                        CompactChoiceGrid(
                            options = methods.map { m ->
                                m.name.lowercase().replaceFirstChar { it.uppercase() } to (paymentMethod == m)
                            },
                            testTags = methods.map { "previous_invoice_method_${it.name.lowercase()}" },
                            onSelect = { idx -> paymentMethod = methods[idx] }
                        )
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Internal Notes", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("e.g. From paper invoice book") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Sticky Bottom Action Bar
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(if (addedInSessionCount > 0) "Done" else "Cancel", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { submit(keepOpen = true) },
                        enabled = canSave,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("previous_invoice_save_another_button")
                    ) {
                        Text("+ Another", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = { submit(keepOpen = false) },
                        enabled = canSave,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("previous_invoice_save_button")
                    ) {
                        Text("Save", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkExistingInvoicesDialog(
    account: CustomerAccountEntity,
    unlinkedInvoices: List<JobInvoiceEntity>,
    onAttach: (List<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }

    // Precompute matching IDs once for O(1) lookup across hundreds of invoices
    val matchedIds = remember(unlinkedInvoices, account.name, account.phone) {
        val set = HashSet<Long>()
        for (inv in unlinkedInvoices) {
            if (invoiceMatchesAccountIdentity(inv, account.name, account.phone)) {
                set.add(inv.id)
            }
        }
        set
    }

    var selectedIds by remember(matchedIds) {
        mutableStateOf<Set<Long>>(matchedIds.toSet())
    }

    val sortedFiltered = remember(unlinkedInvoices, search, matchedIds) {
        val q = search.trim()
        unlinkedInvoices
            .filter { inv ->
                if (q.isEmpty()) true
                else inv.invoiceNumber.contains(q, ignoreCase = true) ||
                    inv.customerName.contains(q, ignoreCase = true) ||
                    inv.customerPhone.contains(q, ignoreCase = true) ||
                    inv.equipmentMakeModel.contains(q, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<JobInvoiceEntity> { it.id in matchedIds }
                    .thenByDescending { it.createdAtMillis }
            )
    }

    NmeModalDialog(
        title = "Link Existing Invoices",
        subtitle = "Attach unlinked invoices to ${account.name}",
        headerIcon = Icons.Filled.Link,
        onDismiss = onDismiss,
        fillHeightFraction = 0.88f,
        maxWidth = 600.dp,
        bodyPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Text("Cancel", maxLines = 1)
            }
            Button(
                onClick = { onAttach(selectedIds.toList()) },
                enabled = selectedIds.isNotEmpty(),
                modifier = Modifier
                    .weight(1.2f)
                    .heightIn(min = 48.dp)
                    .testTag("confirm_link_invoices_button")
            ) {
                Text("Attach (${selectedIds.size})", maxLines = 1)
            }
        }
    ) {

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search invoice #, name, equipment") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (sortedFiltered.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (matchedIds.isNotEmpty()) {
                            TextButton(
                                onClick = { selectedIds = selectedIds + matchedIds }
                            ) {
                                Text("Select Matches (${matchedIds.size})")
                            }
                        }
                        TextButton(
                            onClick = { selectedIds = selectedIds + sortedFiltered.map { it.id } }
                        ) {
                            Text("Select Shown (${sortedFiltered.size})")
                        }
                        if (selectedIds.isNotEmpty()) {
                            TextButton(onClick = { selectedIds = emptySet() }) {
                                Text("Clear")
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (sortedFiltered.isEmpty()) {
                        Text(
                            text = if (unlinkedInvoices.isEmpty()) {
                                "All existing invoices are already attached to customer accounts. Use \"Previous Invoice\" to record a prior paper invoice."
                            } else {
                                "No unlinked invoices match \"$search\"."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(
                                items = sortedFiltered,
                                key = { it.id },
                                contentType = { "unlinked_invoice" }
                            ) { inv ->
                                val isMatch = inv.id in matchedIds
                                val checked = inv.id in selectedIds
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = if (checked) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(
                                        width = if (checked) 1.5.dp else 1.dp,
                                        color = if (checked) ForestGreen else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedIds = if (checked) selectedIds - inv.id else selectedIds + inv.id
                                        }
                                        .testTag("link_invoice_row_${inv.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                selectedIds = if (isChecked) selectedIds + inv.id else selectedIds - inv.id
                                            }
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = inv.invoiceNumber,
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontFamily = NmeMonoFont,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                )
                                                if (isMatch) {
                                                    Surface(
                                                        color = ProfitPineContainer,
                                                        shape = RoundedCornerShape(4.dp)
                                                    ) {
                                                        Text(
                                                            text = "MATCH",
                                                            color = ProfitPine,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontFamily = NmeMonoFont,
                                                                fontWeight = FontWeight.Bold
                                                            ),
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = inv.customerName.ifBlank { "Walk-In Customer" } +
                                                    if (inv.equipmentMakeModel.isNotBlank()) " • ${inv.equipmentMakeModel}" else "",
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${MoneyFormat.formatDate(inv.createdAtMillis)} • ${MoneyFormat.centsToDollars(inv.totalCents)}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = NmeMonoFont),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkInvoiceToAccountDialog(
    invoice: JobInvoiceEntity,
    accounts: List<CustomerAccountEntity>,
    settings: ShopSettings,
    onSelectAccount: (Long) -> Unit,
    onUnlinkAccount: () -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    val matchedAccountIds = remember(accounts, invoice.customerName, invoice.customerPhone) {
        val set = HashSet<Long>()
        for (acct in accounts) {
            if (invoiceMatchesAccountIdentity(invoice, acct.name, acct.phone)) {
                set.add(acct.id)
            }
        }
        set
    }
    val sortedFiltered = remember(accounts, search, matchedAccountIds, invoice.customerAccountId) {
        val q = search.trim()
        accounts
            .filter { acct ->
                if (q.isEmpty()) true
                else acct.name.contains(q, ignoreCase = true) || acct.phone.contains(q, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<CustomerAccountEntity> { it.id == invoice.customerAccountId }
                    .thenByDescending { it.id in matchedAccountIds }
                    .thenBy { it.name.lowercase() }
            )
    }

    NmeModalDialog(
        title = "Attach to Account",
        subtitle = "${invoice.invoiceNumber} • ${invoice.customerName.ifBlank { "Walk-In Customer" }}",
        headerIcon = Icons.Filled.Link,
        onDismiss = onDismiss,
        fillHeightFraction = 0.82f,
        maxWidth = 580.dp,
        bodyPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        footer = {
            if (invoice.customerAccountId != null) {
                OutlinedButton(
                    onClick = onUnlinkAccount,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("unlink_invoice_account_button")
                ) {
                    Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Detach", maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Text("Close", maxLines = 1)
            }
        }
    ) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Search saved accounts", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (search.isNotEmpty()) {
                    IconButton(onClick = { search = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (sortedFiltered.isEmpty()) {
                Text(
                    text = if (accounts.isEmpty()) {
                        "No saved customer accounts yet. Open Accounts on the Invoices screen to create one."
                    } else {
                        "No customer accounts match \"$search\"."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(
                        items = sortedFiltered,
                        key = { it.id },
                        contentType = { "account_pick" }
                    ) { acct ->
                        val isCurrent = acct.id == invoice.customerAccountId
                        val isMatch = !isCurrent && acct.id in matchedAccountIds
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) ForestGreen else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectAccount(acct.id) }
                                .testTag("pick_invoice_account_${acct.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = acct.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        CustomerTaxProfileBadge(
                                            taxProfileType = acct.taxProfile,
                                            taxRateBps = settings.resolveAccountTaxRateBps(acct)
                                        )
                                        if (isMatch) {
                                            Surface(
                                                color = ProfitPineContainer,
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = "MATCH",
                                                    color = ProfitPine,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = NmeMonoFont,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (acct.phone.isNotBlank()) {
                                        Text(
                                            text = acct.phone,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (isCurrent) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "Currently linked",
                                        tint = ForestGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
