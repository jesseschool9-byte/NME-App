package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoneyOff
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceEquipmentUnit
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.LineType
import com.example.data.db.PaymentEntity
import com.example.data.db.completedEquipmentCount
import com.example.data.db.equipmentCount
import com.example.data.db.isNoChargeInvoice
import com.example.data.db.resolvedEquipmentUnits
import com.example.data.db.withEquipmentUnits
import com.example.data.io.PdfInvoiceGenerator
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.ui.ShopViewModel
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.EmptyShopState
import com.example.ui.components.JobStatusPill
import com.example.ui.components.MetricTile
import com.example.ui.components.PaymentStatusPill
import com.example.ui.components.ScannerMode
import com.example.ui.components.SectionCard
import com.example.ui.components.SmartScannerDialog
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.AmberAlertContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.ProfitPineContainer

private enum class InvoiceFilter(val label: String) {
    ALL("All"),
    OPEN("Open Jobs"),
    UNPAID("Unpaid / Partial"),
    PAID("Paid"),
    NO_CHARGE("No Charge"),
    REFUNDS("Refunds"),
    DRAFT("Drafts")
}

@Composable
fun InvoicesScreen(
    viewModel: ShopViewModel,
    settings: ShopSettings,
    customerAccounts: List<CustomerAccountEntity>,
    invoices: List<JobInvoiceEntity>,
    allLineItems: List<InvoiceLineItemEntity>,
    payments: List<PaymentEntity>,
    inventory: List<InventoryItemEntity>,
    modifier: Modifier = Modifier
) {
    var selectedInvoiceId by remember { mutableStateOf<Long?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(InvoiceFilter.ALL) }
    var showNewJobDialog by remember { mutableStateOf(false) }
    var showStandaloneRefundDialog by remember { mutableStateOf(false) }
    var showAccountsDialog by remember { mutableStateOf(false) }
    var showTagScannerDialog by remember { mutableStateOf(false) }

    val pendingScannedId by viewModel.pendingScannedInvoiceId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingScannedId) {
        if (pendingScannedId != null) {
            selectedInvoiceId = pendingScannedId
            viewModel.consumePendingScannedInvoiceId()
        }
    }

    val selectedInvoice = remember(invoices, selectedInvoiceId) {
        invoices.firstOrNull { it.id == selectedInvoiceId }
    }
    val selectedInvoiceLines = remember(allLineItems, selectedInvoice?.id) {
        val targetId = selectedInvoice?.id ?: return@remember emptyList()
        allLineItems.filter { it.invoiceId == targetId }
    }
    val selectedInvoicePayments = remember(payments, selectedInvoice?.id) {
        val targetId = selectedInvoice?.id ?: return@remember emptyList()
        payments.filter { it.invoiceId == targetId }
    }

    val filteredInvoices = remember(invoices, searchQuery, activeFilter) {
        val q = searchQuery.trim()
        invoices.filter { inv ->
            val matchesFilter = when (activeFilter) {
                InvoiceFilter.ALL -> true
                InvoiceFilter.OPEN -> inv.jobStatus == "OPEN" && inv.invoiceState != "VOIDED"
                InvoiceFilter.UNPAID -> inv.invoiceState == "FINALIZED" && inv.totalCents > 0L && inv.paymentStatus != "PAID"
                InvoiceFilter.PAID -> inv.paymentStatus == "PAID" && inv.invoiceState != "VOIDED" && inv.totalCents > 0L
                InvoiceFilter.NO_CHARGE -> inv.isNoChargeInvoice()
                InvoiceFilter.REFUNDS -> inv.totalCents < 0L && inv.invoiceState != "VOIDED"
                InvoiceFilter.DRAFT -> inv.invoiceState == "DRAFT"
            }
            val matchesSearch = q.isEmpty() ||
                inv.customerName.contains(q, ignoreCase = true) ||
                inv.jobNumber.contains(q, ignoreCase = true) ||
                inv.invoiceNumber.contains(q, ignoreCase = true) ||
                inv.equipmentMakeModel.contains(q, ignoreCase = true) ||
                inv.serialNumber.contains(q, ignoreCase = true) ||
                inv.equipmentItemsJson.contains(q, ignoreCase = true) ||
                MoneyFormat.formatDate(inv.createdAtMillis).contains(q, ignoreCase = true) ||
                (inv.finalizedAtMillis?.let { MoneyFormat.formatDate(it).contains(q, ignoreCase = true) } == true)
            matchesFilter && matchesSearch
        }
    }

    val openJobsCount = remember(invoices) { invoices.count { it.jobStatus == "OPEN" && it.invoiceState != "VOIDED" } }
    val unpaidReceivables = remember(invoices) {
        invoices.filter { it.invoiceState == "FINALIZED" && it.totalCents > 0L }
            .sumOf { maxOf(0L, it.totalCents - it.amountPaidCents) }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 840.dp

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                InvoiceListPane(
                    invoices = filteredInvoices,
                    selectedId = selectedInvoiceId,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    activeFilter = activeFilter,
                    onFilterChange = { activeFilter = it },
                    openJobsCount = openJobsCount,
                    unpaidReceivablesCents = unpaidReceivables,
                    accountsCount = customerAccounts.size,
                    onManageAccounts = { showAccountsDialog = true },
                    onScanEquipmentTag = { showTagScannerDialog = true },
                    onNewJob = { showNewJobDialog = true },
                    onCustomerRefund = { showStandaloneRefundDialog = true },
                    onSelectInvoice = { selectedInvoiceId = it.id },
                    modifier = Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                )
                HorizontalDivider(modifier = Modifier.width(1.dp).fillMaxHeight())
                if (selectedInvoice != null) {
                    InvoiceDetailPane(
                        invoice = selectedInvoice,
                        lines = selectedInvoiceLines,
                        payments = selectedInvoicePayments,
                        inventory = inventory,
                        customerAccounts = customerAccounts,
                        settings = settings,
                        viewModel = viewModel,
                        showBackButton = false,
                        onBack = { selectedInvoiceId = null },
                        modifier = Modifier
                            .weight(0.56f)
                            .fillMaxHeight()
                    )
                } else {
                    EmptyShopState(
                        icon = Icons.Filled.Receipt,
                        title = "Select a Job or Invoice",
                        message = "Choose a job from the list, tap New Job to check in equipment, or tap Refund to record money back for a prior sale.",
                        actionLabel = "New Job",
                        onAction = { showNewJobDialog = true }
                    )
                }
            }
        } else {
            if (selectedInvoice != null) {
                BackHandler { selectedInvoiceId = null }
                InvoiceDetailPane(
                    invoice = selectedInvoice,
                    lines = selectedInvoiceLines,
                    payments = selectedInvoicePayments,
                    inventory = inventory,
                    customerAccounts = customerAccounts,
                    settings = settings,
                    viewModel = viewModel,
                    showBackButton = true,
                    onBack = { selectedInvoiceId = null },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                InvoiceListPane(
                    invoices = filteredInvoices,
                    selectedId = null,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    activeFilter = activeFilter,
                    onFilterChange = { activeFilter = it },
                    openJobsCount = openJobsCount,
                    unpaidReceivablesCents = unpaidReceivables,
                    accountsCount = customerAccounts.size,
                    onManageAccounts = { showAccountsDialog = true },
                    onScanEquipmentTag = { showTagScannerDialog = true },
                    onNewJob = { showNewJobDialog = true },
                    onCustomerRefund = { showStandaloneRefundDialog = true },
                    onSelectInvoice = { selectedInvoiceId = it.id },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (showNewJobDialog) {
        NewJobDialog(
            customerAccounts = customerAccounts,
            settings = settings,
            onCreate = { name, phone, addr, equip, serial, req, rep, notes, acctId, profile, customBps, certRef, saveAcct, units ->
                showNewJobDialog = false
                viewModel.createNewDraftJob(
                    customerName = name,
                    customerPhone = phone,
                    customerAddress = addr,
                    equipmentMakeModel = equip,
                    serialNumber = serial,
                    requestedWork = req,
                    repairDescription = rep,
                    internalNotes = notes,
                    customerAccountId = acctId,
                    taxProfile = profile,
                    customTaxRateBps = customBps,
                    taxExemptionCertRef = certRef,
                    saveAsCustomerAccount = saveAcct,
                    equipmentUnits = units
                ) { createdId ->
                    selectedInvoiceId = createdId
                }
            },
            onDismiss = { showNewJobDialog = false }
        )
    }

    if (showAccountsDialog) {
        CustomerAccountsManagerDialog(
            accounts = customerAccounts,
            invoices = invoices,
            settings = settings,
            onSaveAccount = { acct, invoiceIdsToLink ->
                viewModel.saveCustomerAccount(acct, invoiceIdsToLink)
            },
            onDeleteAccount = { viewModel.deleteCustomerAccount(it) },
            onOpenInvoice = { invId ->
                selectedInvoiceId = invId
                showAccountsDialog = false
            },
            onLinkInvoices = { acctId, invIds ->
                viewModel.linkInvoicesToAccount(acctId, invIds)
            },
            onUnlinkInvoice = { invId ->
                viewModel.unlinkInvoiceFromAccount(invId)
            },
            onCreatePreviousInvoice = { acctId, customInv, dateMs, desc, equip, totalCents, paidCents, method, notes ->
                viewModel.createPreviousAccountInvoice(
                    accountId = acctId,
                    customInvoiceNumber = customInv,
                    invoiceDateMillis = dateMs,
                    description = desc,
                    equipmentSummary = equip,
                    totalCents = totalCents,
                    amountPaidCents = paidCents,
                    paymentMethod = method,
                    notes = notes
                )
            },
            onDismiss = { showAccountsDialog = false }
        )
    }

    if (showStandaloneRefundDialog) {
        StandaloneRefundDialog(
            customerAccounts = customerAccounts,
            inventory = inventory,
            settings = settings,
            onCreateRefund = { name, phone, addr, itemDesc, serial, reason, subtotalCents, includeTax, profile, customBps, certRef, acctId, payoutNow, method, payoutRef, restockItemId, costRevCents, notes ->
                showStandaloneRefundDialog = false
                viewModel.createStandaloneCustomerRefund(
                    customerName = name,
                    customerPhone = phone,
                    customerAddress = addr,
                    itemDescription = itemDesc,
                    serialNumber = serial,
                    reasonNote = reason,
                    refundSubtotalCents = subtotalCents,
                    includeTax = includeTax,
                    taxProfile = profile,
                    customTaxRateBps = customBps,
                    taxExemptionCertRef = certRef,
                    customerAccountId = acctId,
                    issuePayoutNow = payoutNow,
                    refundMethod = method,
                    payoutReferenceNote = payoutRef,
                    restockInventoryItemId = restockItemId,
                    unitCostReversalCents = costRevCents,
                    internalNotes = notes
                ) { createdId ->
                    selectedInvoiceId = createdId
                }
            },
            onDismiss = { showStandaloneRefundDialog = false }
        )
    }

    if (showTagScannerDialog) {
        SmartScannerDialog(
            initialMode = ScannerMode.BARCODE,
            targetFieldLabel = "Equipment Tag QR / Invoice # / Job #",
            onResultConfirmed = { scannedValue, _ ->
                showTagScannerDialog = false
                viewModel.openInvoiceFromQrScan(scannedValue)
            },
            onDismiss = { showTagScannerDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun InvoiceListPane(
    invoices: List<JobInvoiceEntity>,
    selectedId: Long?,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    activeFilter: InvoiceFilter,
    onFilterChange: (InvoiceFilter) -> Unit,
    openJobsCount: Int,
    unpaidReceivablesCents: Long,
    accountsCount: Int,
    onManageAccounts: () -> Unit,
    onScanEquipmentTag: () -> Unit,
    onNewJob: () -> Unit,
    onCustomerRefund: () -> Unit,
    onSelectInvoice: (JobInvoiceEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 88.dp)
        ) {
            // Darker upper overview panel that scrolls smoothly off the top of the screen
            item(key = "invoices_header_overview") {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Invoices & Receipts",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        "Check-in, parts, labor, refunds & QR tags",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = onManageAccounts,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.testTag("manage_accounts_button")
                                ) {
                                    Icon(Icons.Filled.People, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Accts ($accountsCount)", maxLines = 1, softWrap = false)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onNewJob,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("new_job_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("New Job", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onCustomerRefund,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        contentColor = DangerCrimson
                                    ),
                                    border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("customer_refund_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Refund", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedButton(
                                onClick = onScanEquipmentTag,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("scan_equipment_tag_button")
                            ) {
                                Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan Tag / Invoice QR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricTile(
                                label = "Open Jobs",
                                value = openJobsCount.toString(),
                                accentColor = ForestGreen,
                                modifier = Modifier.weight(1f)
                            )
                            MetricTile(
                                label = "Unpaid Balance",
                                value = MoneyFormat.centsToDollars(unpaidReceivablesCents),
                                accentColor = if (unpaidReceivablesCents > 0L) AmberAlert else ProfitPine,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Darker sticky search & category bar pinned cleanly above scrolling invoice cards
            stickyHeader(key = "invoices_search_and_filters") {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = onSearchChange,
                                placeholder = {
                                    Text(
                                        text = "Search customer, invoice, equip...",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { onSearchChange("") }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = MaterialTheme.shapes.medium,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("invoice_search_input")
                            )

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(InvoiceFilter.entries) { filter ->
                                    val isSelectedFilter = activeFilter == filter
                                    FilterChip(
                                        selected = isSelectedFilter,
                                        onClick = { onFilterChange(filter) },
                                        label = { Text(filter.label, maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            labelColor = MaterialTheme.colorScheme.onSurface,
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelectedFilter,
                                            borderColor = MaterialTheme.colorScheme.outline
                                        )
                                    )
                                }
                            }
                        }
                        HorizontalDivider(
                            thickness = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        )
                    }
                }
            }

            if (invoices.isEmpty()) {
                item(key = "invoices_empty") {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        EmptyShopState(
                            icon = Icons.Filled.Build,
                            title = "No matching jobs",
                            message = "Create a new repair job to start tracking parts, labor, and customer invoices.",
                            actionLabel = "Create First Job",
                            onAction = onNewJob
                        )
                    }
                }
            } else {
                items(
                    items = invoices,
                    key = { it.id },
                    contentType = { "invoice_card" }
                ) { inv ->
                    val isSelected = inv.id == selectedId
                    val isRefundRecord = inv.totalCents < 0L
                    val balance = maxOf(0L, inv.totalCents - inv.amountPaidCents)
                    val refundTotal = if (isRefundRecord) kotlin.math.abs(inv.totalCents) else 0L
                    val refundGiven = if (isRefundRecord) kotlin.math.abs(minOf(0L, inv.amountPaidCents)) else 0L
                    val refundRemaining = if (isRefundRecord) maxOf(0L, refundTotal - refundGiven) else 0L
                    Surface(
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = when {
                                isSelected -> MaterialTheme.colorScheme.primary
                                isRefundRecord && inv.invoiceState != "VOIDED" -> DangerCrimson.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                            }
                        ),
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                            .fillMaxWidth()
                            .testTag("invoice_card_${inv.invoiceNumber}")
                            .clickable { onSelectInvoice(inv) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${inv.invoiceNumber}  •  ${inv.jobNumber}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = NmeMonoFont),
                                    color = if (isRefundRecord) DangerCrimson else MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = MoneyFormat.centsToDollars(inv.totalCents),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = NmeMonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (isRefundRecord) DangerCrimson else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Text(
                                text = inv.customerName.ifBlank { "Walk-In Customer" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (inv.equipmentMakeModel.isNotBlank()) {
                                Text(
                                    text = inv.equipmentMakeModel + if (inv.serialNumber.isNotBlank()) " • S/N ${inv.serialNumber}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CalendarToday,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = buildString {
                                        append("Created ${MoneyFormat.formatDate(inv.createdAtMillis)}")
                                        inv.finalizedAtMillis?.let { finMillis ->
                                            append("  •  Finished ${MoneyFormat.formatDate(finMillis)}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FlowRow(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (!isRefundRecord) {
                                        JobStatusPill(inv.jobStatus)
                                    }
                                    PaymentStatusPill(
                                        status = inv.paymentStatus,
                                        invoiceState = inv.invoiceState,
                                        isRefundCredit = isRefundRecord,
                                        isNoCharge = inv.isNoChargeInvoice()
                                    )
                                    val equipCount = inv.equipmentCount()
                                    val equipDoneCount = inv.completedEquipmentCount()
                                    if (!isRefundRecord && equipCount > 1) {
                                        val allDone = equipDoneCount == equipCount
                                        val someDone = equipDoneCount > 0 && !allDone
                                        Surface(
                                            color = when {
                                                allDone -> ProfitPineContainer
                                                someDone -> AmberAlertContainer
                                                else -> ForestGreen.copy(alpha = 0.14f)
                                            },
                                            shape = MaterialTheme.shapes.small
                                        ) {
                                            Text(
                                                text = "$equipDoneCount/$equipCount Done",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = NmeMonoFont),
                                                fontWeight = FontWeight.Bold,
                                                color = when {
                                                    allDone -> ProfitPine
                                                    someDone -> AmberAlert
                                                    else -> ForestGreen
                                                },
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    } else if (!isRefundRecord && equipCount == 1 && equipDoneCount == 1 && inv.jobStatus == "OPEN") {
                                        Surface(
                                            color = ProfitPineContainer,
                                            shape = MaterialTheme.shapes.small
                                        ) {
                                            Text(
                                                text = "Equip Done",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = NmeMonoFont),
                                                fontWeight = FontWeight.Bold,
                                                color = ProfitPine,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    if (inv.taxProfileType != CustomerTaxProfile.STANDARD.name) {
                                        CustomerTaxProfileBadge(inv.taxProfileType, inv.taxRateBps)
                                    }
                                }
                                if (isRefundRecord && inv.invoiceState != "VOIDED") {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (refundRemaining > 0L) {
                                            "Owed ${MoneyFormat.centsToDollars(refundRemaining)}"
                                        } else {
                                            "Given ${MoneyFormat.centsToDollars(refundGiven)}"
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = NmeMonoFont),
                                        color = if (refundRemaining > 0L) AmberAlert else DangerCrimson,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                } else if (balance > 0L && inv.invoiceState != "VOIDED") {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Due ${MoneyFormat.centsToDollars(balance)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = NmeMonoFont),
                                        color = AmberAlert,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = onNewJob,
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("New Job", fontWeight = FontWeight.SemiBold) },
            containerColor = ForestGreen,
            contentColor = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("invoices_quick_new_job_fab")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InvoiceDetailPane(
    invoice: JobInvoiceEntity,
    lines: List<InvoiceLineItemEntity>,
    payments: List<PaymentEntity>,
    inventory: List<InventoryItemEntity>,
    customerAccounts: List<CustomerAccountEntity>,
    settings: ShopSettings,
    viewModel: ShopViewModel,
    showBackButton: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDraft = invoice.invoiceState == "DRAFT"
    val isFinalized = invoice.invoiceState == "FINALIZED"
    val isVoided = invoice.invoiceState == "VOIDED"
    val isRefundRecord = invoice.totalCents < 0L
    val isNoCharge = invoice.isNoChargeInvoice()
    val linkedAccount = remember(customerAccounts, invoice.customerAccountId) {
        invoice.customerAccountId?.let { id -> customerAccounts.firstOrNull { it.id == id } }
    }
    val breakdown = remember(invoice, lines) {
        PdfInvoiceGenerator.computeInvoiceDisplayBreakdown(invoice, lines)
    }
    val balanceDue = maxOf(0L, invoice.totalCents - invoice.amountPaidCents)
    val refundTotalCents = if (isRefundRecord) kotlin.math.abs(invoice.totalCents) else 0L
    val refundGivenCents = if (isRefundRecord) kotlin.math.abs(minOf(0L, invoice.amountPaidCents)) else 0L
    val refundRemainingCents = if (isRefundRecord) maxOf(0L, refundTotalCents - refundGivenCents) else 0L

    val equipmentUnits = remember(
        invoice.equipmentItemsJson,
        invoice.equipmentMakeModel,
        invoice.serialNumber,
        invoice.requestedWork
    ) {
        invoice.resolvedEquipmentUnits()
    }

    var showAddPart by remember { mutableStateOf(false) }
    var scannedPartQuery by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    var showAddLabor by remember { mutableStateOf(false) }
    var lineToEdit by remember(invoice.id) { mutableStateOf<InvoiceLineItemEntity?>(null) }
    var showPaymentDialog by remember { mutableStateOf(false) }
    var showNoChargeDialog by remember { mutableStateOf(false) }
    var showReturnDialog by remember { mutableStateOf(false) }
    var showDeleteDraftConfirm by remember { mutableStateOf(false) }
    var showVoidInvoiceConfirm by remember { mutableStateOf(false) }
    var showTaxOverrideDialog by remember { mutableStateOf(false) }
    var showLinkAccountDialog by remember { mutableStateOf(false) }
    var showEquipmentTagDialog by remember { mutableStateOf(false) }
    var tagDialogInitialUnitIndex by remember { mutableStateOf(0) }
    var tagDialogInitialSelectedIndices by remember { mutableStateOf<List<Int>?>(null) }
    var unitEditorState by remember { mutableStateOf<Pair<Int?, InvoiceEquipmentUnit>?>(null) }
    var paymentToVoid by remember { mutableStateOf<PaymentEntity?>(null) }

    var editingHeader by remember(invoice.id) { mutableStateOf(false) }
    var custName by remember(invoice.id, invoice.customerName) { mutableStateOf(invoice.customerName) }
    var custPhone by remember(invoice.id, invoice.customerPhone) { mutableStateOf(invoice.customerPhone) }
    var custAddress by remember(invoice.id, invoice.customerAddress) { mutableStateOf(invoice.customerAddress) }
    var editUnits by remember(invoice.id, equipmentUnits) { mutableStateOf(equipmentUnits) }
    var repairDesc by remember(invoice.id, invoice.repairDescription) { mutableStateOf(invoice.repairDescription) }
    var internalNotes by remember(invoice.id, invoice.internalNotes) { mutableStateOf(invoice.internalNotes) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Block: Back + Title on Row 1, Status Pills cleanly on Row 2 (zero clipping!)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBackButton) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("invoice_detail_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to invoices")
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${invoice.invoiceNumber} • ${invoice.jobNumber}",
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = NmeMonoFont),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "Created ${MoneyFormat.formatDate(invoice.createdAtMillis)}" +
                            (invoice.finalizedAtMillis?.let { " • Finished ${MoneyFormat.formatDate(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!isRefundRecord) {
                    JobStatusPill(invoice.jobStatus)
                }
                PaymentStatusPill(
                    status = invoice.paymentStatus,
                    invoiceState = invoice.invoiceState,
                    isRefundCredit = isRefundRecord,
                    isNoCharge = isNoCharge
                )
                if (invoice.taxProfileType != CustomerTaxProfile.STANDARD.name) {
                    CustomerTaxProfileBadge(invoice.taxProfileType, invoice.taxRateBps)
                }
            }
        }

        // Running Invoice Totals Banner (or Customer Refund / No Charge Banner)
        Surface(
            color = if (isRefundRecord) Color(0xFF7F1D1D) else ForestGreen,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            when {
                                isRefundRecord -> "CUSTOMER REFUND"
                                isNoCharge -> "NO CHARGE INVOICE"
                                else -> "RUNNING TOTAL"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isRefundRecord) Color(0xFFFECACA) else Color(0xFFD7E5DC),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            MoneyFormat.centsToDollars(invoice.totalCents),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = NmeMonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End
                    ) {
                        if (isRefundRecord) {
                            Text(
                                if (refundRemainingCents > 0L) "REFUND OWED" else "GIVEN TO CUSTOMER",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFFECACA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                MoneyFormat.centsToDollars(
                                    if (refundRemainingCents > 0L) refundRemainingCents else refundGivenCents
                                ),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (refundRemainingCents > 0L) Color(0xFFFDE68A) else Color(0xFFBBF7D0),
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                "Paid Back ${MoneyFormat.centsToDollars(refundGivenCents)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFECACA),
                                maxLines = 1,
                                softWrap = false
                            )
                        } else if (isNoCharge) {
                            Text(
                                "STATUS",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFD7E5DC),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "NO CHARGE",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color(0xFFBBF7D0),
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                "$0.00 Due",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD7E5DC),
                                maxLines = 1,
                                softWrap = false
                            )
                        } else {
                            Text(
                                "BALANCE DUE",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFD7E5DC),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                MoneyFormat.centsToDollars(balanceDue),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (balanceDue > 0L) Color(0xFFFDE68A) else Color(0xFFBBF7D0),
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                "Paid ${MoneyFormat.centsToDollars(invoice.amountPaidCents)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD7E5DC),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                Text(
                    buildString {
                        if (isRefundRecord) {
                            append("Item Credit ${MoneyFormat.centsToDollars(breakdown.itemsSubtotalCents)}")
                            append(" + Tax Refund ${MoneyFormat.centsToDollars(breakdown.taxCents)} (${invoice.taxProfileLabel} ${MoneyFormat.bpsToPercentText(invoice.taxRateBps)})")
                        } else {
                            append("Subtotal ${MoneyFormat.centsToDollars(breakdown.itemsSubtotalCents)}")
                            append(" + Tax ${MoneyFormat.centsToDollars(breakdown.taxCents)} (${invoice.taxProfileLabel} ${MoneyFormat.bpsToPercentText(invoice.taxRateBps)})")
                            if (breakdown.laborLines.isNotEmpty()) {
                                append(" + Labor ${MoneyFormat.centsToDollars(breakdown.laborTotalCents)}")
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isRefundRecord) Color(0xFFFECACA) else Color(0xFFD7E5DC)
                )
            }
        }

        // Sales Tax Profile & Per-Invoice Override Strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Sales Tax: ${invoice.taxProfileLabel}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        CustomerTaxProfileBadge(invoice.taxProfileType, invoice.taxRateBps)
                    }
                    if (invoice.taxExemptionCertRef.isNotBlank()) {
                        Text(
                            "Exemption Cert: ${invoice.taxExemptionCertRef}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = NmeMonoFont),
                            color = ProfitPine
                        )
                    } else if (!isDraft) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Filled.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                "Tax rate snapshot locked on finalization",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            "Parts & fees taxable • Labor tax-exempt by default",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (isDraft) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { showTaxOverrideDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("change_invoice_tax_button")
                    ) {
                        Icon(Icons.Filled.Percent, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Change", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Quick Action Row: Print / Preview PDF / Finalize / Payment or Refund
        val hasRefundPayments = payments.any { !it.isVoided && (it.isRefund || it.amountCents < 0L) }
        val isRefundDraft = isDraft && (isRefundRecord || (lines.isEmpty() && hasRefundPayments))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isDraft) {
                Button(
                    onClick = { viewModel.finalizeInvoice(invoice.id) },
                    colors = if (isRefundDraft) {
                        ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("finalize_invoice_button")
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            isRefundDraft -> "Finalize Refund"
                            lines.isNotEmpty() && invoice.totalCents == 0L -> "Finalize No Charge"
                            else -> "Finalize Sale"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else if (isFinalized && !isNoCharge) {
                Button(
                    onClick = { showPaymentDialog = true },
                    colors = if (isRefundRecord) {
                        ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("record_payment_button")
                ) {
                    Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isRefundRecord) "Issue Refund" else "Payment",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    viewModel.generateAndPreviewInvoicePdf(
                        invoice = invoice,
                        isPaymentReceipt = isRefundRecord
                    )
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("preview_invoice_pdf_button")
            ) {
                Icon(Icons.Filled.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isRefundRecord) "Refund Receipt" else "Invoice PDF",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Equipment QR Tag Label, No Charge ($0.00) & Payment Receipt Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    tagDialogInitialUnitIndex = 0
                    tagDialogInitialSelectedIndices = equipmentUnits.indices.toList()
                    showEquipmentTagDialog = true
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("print_equipment_tag_button")
            ) {
                Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (equipmentUnits.size > 1) "Equipment QR Tags (${equipmentUnits.size})" else "Equipment QR Tag",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isDraft && !isRefundDraft) {
                OutlinedButton(
                    onClick = { showNoChargeDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("no_charge_invoice_button")
                ) {
                    Icon(Icons.Filled.MoneyOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("No Charge ($0.00)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (isFinalized && !isRefundRecord && invoice.amountPaidCents != 0L) {
                OutlinedButton(
                    onClick = { viewModel.generateAndPreviewInvoicePdf(invoice, isPaymentReceipt = true) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("preview_receipt_pdf_button")
                ) {
                    Icon(Icons.Filled.Receipt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Receipt PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Customer & Equipment Card
        SectionCard(
            title = "Customer & Equipment",
            subtitle = if (editingHeader) "Edit customer, equipment units, or notes and tap Save" else null
        ) {
            if (!editingHeader) {
                Text(invoice.customerName.ifBlank { "Walk-In Customer" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (invoice.customerPhone.isNotBlank()) Text("Phone: ${invoice.customerPhone}", style = MaterialTheme.typography.bodyMedium)
                if (invoice.customerAddress.isNotBlank()) Text("Address: ${invoice.customerAddress}", style = MaterialTheme.typography.bodySmall)

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (linkedAccount != null) ProfitPineContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Filled.People,
                                contentDescription = null,
                                tint = if (linkedAccount != null) ProfitPine else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (linkedAccount != null) {
                                    "Account: ${linkedAccount.name}"
                                } else {
                                    "No Customer Account Linked"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (linkedAccount != null) ProfitPine else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (customerAccounts.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { showLinkAccountDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("invoice_link_account_button")
                        ) {
                            Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (linkedAccount != null) "Change" else "Link Account",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))

                val completedEquipCount = equipmentUnits.count { it.isCompleted }
                val allEquipCompleted = equipmentUnits.isNotEmpty() && completedEquipCount == equipmentUnits.size

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Equipment Brought In",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                color = ForestGreen.copy(alpha = 0.14f),
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    text = if (equipmentUnits.size == 1) "1 Piece Total" else "${equipmentUnits.size} Pieces Total",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = NmeMonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = ForestGreen,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                        .testTag("invoice_equipment_total_badge")
                                )
                            }
                            if (!isRefundRecord) {
                                Surface(
                                    color = when {
                                        allEquipCompleted -> ProfitPineContainer
                                        completedEquipCount > 0 -> AmberAlertContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = when {
                                            allEquipCompleted && equipmentUnits.size > 1 -> "All ${equipmentUnits.size} Done"
                                            allEquipCompleted -> "Done"
                                            else -> "$completedEquipCount of ${equipmentUnits.size} Done"
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = NmeMonoFont,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = when {
                                            allEquipCompleted -> ProfitPine
                                            completedEquipCount > 0 -> AmberAlert
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                            .testTag("invoice_equipment_completed_badge")
                                    )
                                }
                            }
                        }
                    }
                    if (!isVoided) {
                        OutlinedButton(
                            onClick = { unitEditorState = null to InvoiceEquipmentUnit() },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("invoice_add_equipment_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Equip", maxLines = 1, softWrap = false)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    equipmentUnits.forEachIndexed { idx, unit ->
                        val unitNum = idx + 1
                        val totalCount = equipmentUnits.size
                        val isDone = unit.isCompleted
                        Surface(
                            color = if (isDone) ProfitPineContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(
                                width = if (isDone) 1.5.dp else 1.dp,
                                color = if (isDone) ProfitPine.copy(alpha = 0.75f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("equipment_unit_card_$unitNum")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FlowRow(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Surface(
                                            color = if (isDone) ProfitPine else ForestGreen,
                                            shape = MaterialTheme.shapes.extraSmall
                                        ) {
                                            Text(
                                                text = "UNIT $unitNum OF $totalCount",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = NmeMonoFont,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = Color.White,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (!isRefundRecord) {
                                            Surface(
                                                color = if (isDone) ProfitPineContainer else AmberAlertContainer,
                                                shape = MaterialTheme.shapes.extraSmall,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isDone) ProfitPine.copy(alpha = 0.6f) else AmberAlert.copy(alpha = 0.5f)
                                                )
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                                        .testTag("equipment_unit_status_badge_$unitNum")
                                                ) {
                                                    if (isDone) {
                                                        Icon(
                                                            imageVector = Icons.Filled.CheckCircle,
                                                            contentDescription = null,
                                                            tint = ProfitPine,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                    }
                                                    Text(
                                                        text = if (isDone) "DONE" else "NOT DONE",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontFamily = NmeMonoFont,
                                                            fontWeight = FontWeight.Bold
                                                        ),
                                                        color = if (isDone) ProfitPine else AmberAlert,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (!isVoided) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { unitEditorState = idx to unit },
                                                modifier = Modifier.testTag("edit_equipment_unit_$unitNum")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Edit,
                                                    contentDescription = "Edit equipment unit $unitNum",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (totalCount > 1) {
                                                IconButton(
                                                    onClick = {
                                                        val updated = equipmentUnits.filterIndexed { i, _ -> i != idx }
                                                        viewModel.updateJobDetails(invoice.withEquipmentUnits(updated))
                                                    },
                                                    modifier = Modifier.testTag("delete_equipment_unit_$unitNum")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Delete,
                                                        contentDescription = "Remove equipment unit $unitNum",
                                                        tint = DangerCrimson
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = unit.makeModel.ifBlank { "Equipment #$unitNum" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (unit.tagAlertBanner.isNotBlank()) {
                                    Surface(
                                        color = AmberAlert.copy(alpha = 0.16f),
                                        shape = MaterialTheme.shapes.extraSmall,
                                        border = BorderStroke(1.dp, AmberAlert.copy(alpha = 0.65f))
                                    ) {
                                        Text(
                                            text = "TAG ALERT: ${unit.tagAlertBanner.trim().uppercase()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = AmberAlert,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                                .testTag("equipment_unit_alert_badge_$unitNum")
                                        )
                                    }
                                }

                                if (unit.serialNumber.isNotBlank()) {
                                    Text(
                                        text = "Serial #: ${unit.serialNumber}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "Work To Be Done: ${unit.workToBeDone.ifBlank { "No notes yet — tap Edit to add repair instructions" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (unit.workToBeDone.isNotBlank()) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!isVoided && !isRefundRecord) {
                                        if (isDone) {
                                            OutlinedButton(
                                                onClick = { viewModel.toggleEquipmentUnitCompleted(invoice, idx) },
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ProfitPine),
                                                border = BorderStroke(1.dp, ProfitPine.copy(alpha = 0.7f)),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("toggle_equipment_done_$unitNum")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(5.dp))
                                                Text("Mark Open", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        } else {
                                            Button(
                                                onClick = { viewModel.toggleEquipmentUnitCompleted(invoice, idx) },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = ProfitPine,
                                                    contentColor = Color.White
                                                ),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("toggle_equipment_done_$unitNum")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(5.dp))
                                                Text("Mark Done", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            tagDialogInitialUnitIndex = idx
                                            tagDialogInitialSelectedIndices = listOf(idx)
                                            showEquipmentTagDialog = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("print_unit_tag_button_$unitNum")
                                    ) {
                                        Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = "Print Tag",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (invoice.repairDescription.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Overall Work Performed: ${invoice.repairDescription}", style = MaterialTheme.typography.bodySmall)
                }
                if (invoice.internalNotes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Shop-Only Notes (hidden on PDF & tags): ${invoice.internalNotes}",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberAlert
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            editUnits = equipmentUnits
                            editingHeader = true
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Edit Job Info", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!isVoided) {
                        OutlinedButton(
                            onClick = {
                                val nextStatus = if (invoice.jobStatus == "OPEN") "COMPLETED" else "OPEN"
                                viewModel.updateJobDetails(invoice.copy(jobStatus = nextStatus))
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (invoice.jobStatus == "OPEN") "Mark Done" else "Reopen Job",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = custName, onValueChange = { custName = it }, label = { Text("Customer Name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = custPhone, onValueChange = { custPhone = it }, label = { Text("Phone") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = custAddress, onValueChange = { custAddress = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Equipment Units (${editUnits.size} Total)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedButton(
                            onClick = { editUnits = editUnits + InvoiceEquipmentUnit() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Unit")
                        }
                    }

                    editUnits.forEachIndexed { idx, unit ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Unit #${idx + 1} of ${editUnits.size}",
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = NmeMonoFont),
                                        fontWeight = FontWeight.Bold,
                                        color = ForestGreen
                                    )
                                    if (editUnits.size > 1) {
                                        IconButton(
                                            onClick = { editUnits = editUnits.filterIndexed { i, _ -> i != idx } }
                                        ) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Remove unit ${idx + 1}", tint = DangerCrimson)
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = unit.makeModel,
                                    onValueChange = { updated ->
                                        editUnits = editUnits.mapIndexed { i, u -> if (i == idx) u.copy(makeModel = updated) else u }
                                    },
                                    label = { Text("Equipment Make/Model") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = unit.serialNumber,
                                    onValueChange = { updated ->
                                        editUnits = editUnits.mapIndexed { i, u -> if (i == idx) u.copy(serialNumber = updated) else u }
                                    },
                                    label = { Text("Serial Number") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = unit.workToBeDone,
                                    onValueChange = { updated ->
                                        editUnits = editUnits.mapIndexed { i, u -> if (i == idx) u.copy(workToBeDone = updated) else u }
                                    },
                                    label = { Text("Work To Be Done (Unit #${idx + 1})") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                EquipmentAlertBannerPicker(
                                    value = unit.tagAlertBanner,
                                    onValueChange = { updated ->
                                        editUnits = editUnits.mapIndexed { i, u -> if (i == idx) u.copy(tagAlertBanner = updated) else u }
                                    },
                                    testTagPrefix = "edit_job_equipment_alert_$idx"
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (unit.isCompleted) "Status: Done" else "Status: Not Done",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (unit.isCompleted) ProfitPine else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Switch(
                                        checked = unit.isCompleted,
                                        onCheckedChange = { checked ->
                                            editUnits = editUnits.mapIndexed { i, u -> if (i == idx) u.copy(isCompleted = checked) else u }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(value = repairDesc, onValueChange = { repairDesc = it }, label = { Text("Overall Repair Description") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = internalNotes, onValueChange = { internalNotes = it }, label = { Text("Internal Shop Notes (Never Printed)") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editingHeader = false }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        Button(
                            onClick = {
                                viewModel.updateJobDetails(
                                    invoice.copy(
                                        customerName = custName.trim(),
                                        customerPhone = custPhone.trim(),
                                        customerAddress = custAddress.trim(),
                                        repairDescription = repairDesc.trim(),
                                        internalNotes = internalNotes.trim()
                                    ).withEquipmentUnits(editUnits)
                                )
                                editingHeader = false
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Save") }
                    }
                }
            }
        }

        // Line Items & Totals Card (Parts & Fees above Subtotal/Tax; Labor cleanly below Subtotal & Tax)
        SectionCard(
            title = "Parts, Fees & Totals",
            subtitle = if (isDraft) "Parts & fees are listed above Subtotal & Tax • Labor appears below Tax" else "Finalized invoice breakdown (use Return / Adjustment for corrections)"
        ) {
            if (isDraft) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scannedPartQuery = ""
                            showAddPart = true
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("invoice_add_part_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Part", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { showAddLabor = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("invoice_add_labor_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Labor / Refund", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (breakdown.itemLines.isEmpty()) {
                Text(
                    if (breakdown.laborLines.isNotEmpty()) {
                        "No parts or fees — labor is listed below Subtotal & Tax."
                    } else {
                        "No line items added yet."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                breakdown.itemLines.forEachIndexed { idx, line ->
                    val lineTotal = line.unitPriceCents * line.quantity
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isDraft) {
                                    Modifier.clickable { lineToEdit = line }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = line.description + if (line.isBackorder) " [BACKORDER]" else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (line.lineType == LineType.ADJUSTMENT_RETURN.name) DangerCrimson else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = buildString {
                                        append("Qty ${line.quantity} × ${MoneyFormat.centsToDollars(line.unitPriceCents)}")
                                        append(" • ")
                                        append(if (line.isTaxable) "Taxable" else "Tax-Exempt")
                                        if (line.partNumber.isNotBlank()) append(" • #${line.partNumber}")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (line.unitCostSnapshotCents != 0L) {
                                    Text(
                                        text = "Shop-only cost snapshot: ${MoneyFormat.centsToDollars(line.unitCostSnapshotCents)} ea",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = MoneyFormat.centsToDollars(lineTotal),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (line.lineType == LineType.ADJUSTMENT_RETURN.name) DangerCrimson else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (isDraft) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.updateInvoiceLine(line.copy(isTaxable = !line.isTaxable)) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(if (line.isTaxable) "Taxable" else "Exempt", maxLines = 1, softWrap = false)
                                }
                                Spacer(Modifier.width(6.dp))
                                OutlinedButton(
                                    onClick = { lineToEdit = line },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("edit_line_button_${line.id}")
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Edit", maxLines = 1, softWrap = false)
                                }
                                IconButton(onClick = { viewModel.removeInvoiceLine(line) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove line", tint = DangerCrimson)
                                }
                            }
                        }
                    }
                    if (idx < breakdown.itemLines.lastIndex) HorizontalDivider()
                }
            }

            // Structured Totals Breakdown: Subtotal -> Tax -> Labor -> Invoice Total
            if (lines.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("invoice_totals_breakdown_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Subtotal (Parts & Fees)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                MoneyFormat.centsToDollars(breakdown.itemsSubtotalCents),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Tax (${invoice.taxProfileLabel} ${MoneyFormat.bpsToPercentText(invoice.taxRateBps)})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                MoneyFormat.centsToDollars(breakdown.taxCents),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        // Labor listed cleanly below Subtotal and Tax
                        if (breakdown.laborLines.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                            breakdown.laborLines.forEach { laborLine ->
                                val laborAmt = laborLine.unitPriceCents * laborLine.quantity
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (isDraft) {
                                                Modifier.clickable { lineToEdit = laborLine }
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Labor — ${laborLine.description.ifBlank { "Shop Repair Labor" }}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = buildString {
                                                if (laborLine.quantity != 1) {
                                                    append("Qty ${laborLine.quantity} × ${MoneyFormat.centsToDollars(laborLine.unitPriceCents)} • ")
                                                }
                                                append(if (laborLine.isTaxable) "Taxable labor" else "Non-taxable labor (below tax)")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            MoneyFormat.centsToDollars(laborAmt),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontFamily = NmeMonoFont,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        if (isDraft) {
                                            IconButton(
                                                onClick = { lineToEdit = laborLine },
                                                modifier = Modifier.testTag("edit_line_button_${laborLine.id}")
                                            ) {
                                                Icon(
                                                    Icons.Filled.Edit,
                                                    contentDescription = "Edit labor charge",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            IconButton(onClick = { viewModel.removeInvoiceLine(laborLine) }) {
                                                Icon(
                                                    Icons.Filled.Delete,
                                                    contentDescription = "Remove labor charge",
                                                    tint = DangerCrimson
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Invoice Total",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = ForestGreen
                            )
                            Text(
                                MoneyFormat.centsToDollars(breakdown.totalCents),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = NmeMonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = ForestGreen,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Internal Profit Note (Shop-Only, never printed!)
                Spacer(Modifier.height(10.dp))
                val internalProfit = invoice.subtotalCents - invoice.totalCostCents
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Shop-Only Internal Check (never printed): Cost ${MoneyFormat.centsToDollars(invoice.totalCostCents)} • Gross Profit ${MoneyFormat.centsToSignedDollars(internalProfit)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // Payments History Card (Recorded separately from sales)
        SectionCard(
            title = "Payments & Refunds",
            subtitle = "Recorded separately by payment date • Never double-posts sales"
        ) {
            if (!isVoided) {
                OutlinedButton(
                    onClick = { showPaymentDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Record Payment or Refund")
                }
                Spacer(Modifier.height(8.dp))
            }

            if (payments.isEmpty()) {
                Text(
                    "No payments recorded yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                payments.forEach { pay ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = (if (pay.isRefund) "REFUND • " else "") + pay.method +
                                    (if (pay.isVoided) " [VOIDED]" else ""),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (pay.isVoided) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = MoneyFormat.formatDateTime(pay.paymentDateMillis) +
                                    if (pay.referenceNote.isNotBlank()) " • ${pay.referenceNote}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = MoneyFormat.centsToSignedDollars(pay.amountCents),
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = NmeMonoFont),
                                color = if (pay.isVoided) MaterialTheme.colorScheme.onSurfaceVariant else if (pay.amountCents >= 0L) ProfitPine else DangerCrimson,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (!pay.isVoided) {
                                IconButton(onClick = { paymentToVoid = pay }) {
                                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Void payment", tint = DangerCrimson)
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }

        // Documented Corrections / Void / Delete Draft Safeguards
        SectionCard(title = "Corrections & Safeguards") {
            if (isDraft) {
                OutlinedButton(
                    onClick = { showDeleteDraftConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerCrimson),
                    border = BorderStroke(1.dp, DangerCrimson),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete Draft Job")
                }
            } else if (isFinalized) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showReturnDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("invoice_return_adjustment_button")
                    ) {
                        Text("Return / Adjust", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { showVoidInvoiceConfirm = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerCrimson),
                        border = BorderStroke(1.dp, DangerCrimson),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("invoice_void_button")
                    ) {
                        Text("Void Invoice", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Text(
                    "This invoice is VOIDED and preserved for audit history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DangerCrimson
                )
            }
        }
    }

    // Sub-dialogs
    if (showAddPart) {
        AddPartToInvoiceDialog(
            inventory = inventory,
            settings = settings,
            initialSearch = scannedPartQuery,
            onOpenScanner = {
                showAddPart = false
                showScanner = true
            },
            onAddPart = { item, qty, unitPriceCents, isTaxable ->
                viewModel.addInvoiceLine(
                    InvoiceLineItemEntity(
                        invoiceId = invoice.id,
                        lineType = LineType.PART_STOCK.name,
                        inventoryItemId = item.id,
                        description = item.name,
                        partNumber = item.partNumber.ifBlank { item.barcode },
                        quantity = qty,
                        unitPriceCents = unitPriceCents,
                        unitCostSnapshotCents = item.purchaseCostCents,
                        isTaxable = isTaxable
                    )
                )
                showAddPart = false
            },
            onDismiss = { showAddPart = false }
        )
    }

    if (lineToEdit != null) {
        val editingLine = lineToEdit!!
        EditInvoiceLineDialog(
            line = editingLine,
            inventory = inventory,
            settings = settings,
            onSave = { updatedLine ->
                viewModel.updateInvoiceLine(updatedLine)
                lineToEdit = null
            },
            onDismiss = { lineToEdit = null }
        )
    }

    if (showScanner) {
        SmartScannerDialog(
            initialMode = ScannerMode.BARCODE,
            targetFieldLabel = "Part Barcode or SKU",
            onResultConfirmed = { value, _ ->
                showScanner = false
                val exact = inventory.firstOrNull { it.barcode == value || it.partNumber.equals(value, ignoreCase = true) }
                if (exact != null) {
                    viewModel.addInvoiceLine(
                        InvoiceLineItemEntity(
                            invoiceId = invoice.id,
                            lineType = LineType.PART_STOCK.name,
                            inventoryItemId = exact.id,
                            description = exact.name,
                            partNumber = exact.partNumber.ifBlank { exact.barcode },
                            quantity = 1,
                            unitPriceCents = exact.actualSellingPriceCents,
                            unitCostSnapshotCents = exact.purchaseCostCents,
                            isTaxable = settings.taxPartsByDefault
                        )
                    )
                } else {
                    scannedPartQuery = value
                    showAddPart = true
                    viewModel.emitMessage("No exact barcode match for \"$value\". Pick from list.")
                }
            },
            onDismiss = { showScanner = false }
        )
    }

    if (showAddLabor) {
        AddLaborOrFeeDialog(
            settings = settings,
            onAddLine = { type, desc, cents, taxable ->
                viewModel.addInvoiceLine(
                    InvoiceLineItemEntity(
                        invoiceId = invoice.id,
                        lineType = type.name,
                        description = desc,
                        quantity = if (type == LineType.ADJUSTMENT_RETURN) -1 else 1,
                        unitPriceCents = cents,
                        unitCostSnapshotCents = 0L,
                        isTaxable = taxable
                    )
                )
                showAddLabor = false
            },
            onDismiss = { showAddLabor = false }
        )
    }

    if (showPaymentDialog) {
        RecordPaymentDialog(
            invoice = invoice,
            onSubmit = { amount, method, isRefund, note ->
                viewModel.recordPayment(invoice.id, amount, method, isRefund, note)
                showPaymentDialog = false
            },
            onDismiss = { showPaymentDialog = false }
        )
    }

    if (showNoChargeDialog) {
        NoChargeInvoiceDialog(
            invoice = invoice,
            lineCount = lines.size,
            onConfirm = { reason ->
                showNoChargeDialog = false
                viewModel.finalizeNoChargeInvoice(invoice.id, reason)
            },
            onDismiss = { showNoChargeDialog = false }
        )
    }

    if (showReturnDialog) {
        ReturnOrAdjustmentDialog(
            lines = lines,
            onSubmit = { desc, qty, refundCents, costRev, itemId, restock, taxable ->
                viewModel.recordCustomerReturnOrAdjustment(
                    invoiceId = invoice.id,
                    description = desc,
                    returnQty = qty,
                    unitRefundCents = refundCents,
                    unitCostReversalCents = costRev,
                    inventoryItemId = itemId,
                    restockInventory = restock,
                    isTaxable = taxable
                )
                showReturnDialog = false
            },
            onDismiss = { showReturnDialog = false }
        )
    }

    if (showDeleteDraftConfirm) {
        ConfirmationDialog(
            title = "Delete Draft Job?",
            message = "Delete draft ${invoice.invoiceNumber}? This draft has not affected stock or financial reports.",
            confirmLabel = "Delete Draft",
            isDestructive = true,
            onConfirm = {
                showDeleteDraftConfirm = false
                viewModel.deleteDraftInvoice(invoice) { onBack() }
            },
            onDismiss = { showDeleteDraftConfirm = false }
        )
    }

    if (showVoidInvoiceConfirm) {
        ConfirmationDialog(
            title = "Void Finalized Invoice?",
            message = "Voiding ${invoice.invoiceNumber} preserves the record in history, excludes it from active P&L revenue/COGS, and restocks deducted inventory parts.",
            confirmLabel = "Void & Restock",
            isDestructive = true,
            onConfirm = {
                showVoidInvoiceConfirm = false
                viewModel.voidFinalizedInvoice(invoice.id, restockParts = true)
            },
            onDismiss = { showVoidInvoiceConfirm = false }
        )
    }

    if (showTaxOverrideDialog) {
        InvoiceTaxProfileOverrideDialog(
            invoice = invoice,
            settings = settings,
            onSave = { profile, customBps, certRef ->
                showTaxOverrideDialog = false
                viewModel.updateInvoiceTaxProfile(
                    invoiceId = invoice.id,
                    taxProfile = profile,
                    customTaxRateBps = customBps,
                    taxExemptionCertRef = certRef
                )
            },
            onDismiss = { showTaxOverrideDialog = false }
        )
    }

    if (paymentToVoid != null) {
        val pay = paymentToVoid!!
        ConfirmationDialog(
            title = "Void Payment Record?",
            message = "Void ${MoneyFormat.centsToDollars(pay.amountCents)} (${pay.method})? The record stays in history marked VOIDED.",
            confirmLabel = "Void Payment",
            isDestructive = true,
            onConfirm = {
                viewModel.voidPayment(pay)
                paymentToVoid = null
            },
            onDismiss = { paymentToVoid = null }
        )
    }

    if (unitEditorState != null) {
        val (editIdx, initialUnit) = unitEditorState!!
        val isEditing = editIdx != null
        val unitNumber = if (isEditing) editIdx + 1 else equipmentUnits.size + 1
        val totalAfterSave = if (isEditing) equipmentUnits.size else equipmentUnits.size + 1
        EquipmentUnitEditorDialog(
            unitNumber = unitNumber,
            totalAfterSave = totalAfterSave,
            initialUnit = initialUnit,
            isEditing = isEditing,
            onSave = { savedUnit ->
                val updatedUnits = if (isEditing) {
                    equipmentUnits.mapIndexed { i, u -> if (i == editIdx) savedUnit else u }
                } else {
                    // If the existing single unit was completely empty, replace it cleanly; otherwise append.
                    if (equipmentUnits.size == 1 &&
                        equipmentUnits.first().makeModel.isBlank() &&
                        equipmentUnits.first().serialNumber.isBlank() &&
                        equipmentUnits.first().workToBeDone.isBlank() &&
                        equipmentUnits.first().tagAlertBanner.isBlank()
                    ) {
                        listOf(savedUnit)
                    } else {
                        equipmentUnits + savedUnit
                    }
                }
                viewModel.updateJobDetails(invoice.withEquipmentUnits(updatedUnits))
                unitEditorState = null
            },
            onDismiss = { unitEditorState = null }
        )
    }

    if (showLinkAccountDialog) {
        LinkInvoiceToAccountDialog(
            invoice = invoice,
            accounts = customerAccounts,
            settings = settings,
            onSelectAccount = { acctId ->
                showLinkAccountDialog = false
                viewModel.linkInvoicesToAccount(acctId, listOf(invoice.id))
            },
            onUnlinkAccount = {
                showLinkAccountDialog = false
                viewModel.unlinkInvoiceFromAccount(invoice.id)
            },
            onDismiss = { showLinkAccountDialog = false }
        )
    }

    if (showEquipmentTagDialog) {
        val localContext = androidx.compose.ui.platform.LocalContext.current
        EquipmentTagDialog(
            invoice = invoice,
            initialUnitIndex = tagDialogInitialUnitIndex,
            initialSelectedIndices = tagDialogInitialSelectedIndices,
            onPrintTagsDirectly = { format, unitIndices ->
                showEquipmentTagDialog = false
                com.example.data.io.EquipmentTagQrGenerator.printEquipmentTagDirectly(
                    context = localContext,
                    settings = settings,
                    invoice = invoice,
                    format = format,
                    unitIndices = unitIndices
                )
            },
            onPreviewTagPdf = { format, unitIndices ->
                showEquipmentTagDialog = false
                viewModel.generateAndPreviewEquipmentTagPdf(
                    invoice = invoice,
                    format = format,
                    unitIndices = unitIndices
                )
            },
            onDismiss = { showEquipmentTagDialog = false }
        )
    }
}
