package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Agriculture
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.PaymentMethod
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
import com.example.ui.theme.RusticBrown

@Composable
fun CustomerTaxProfileBadge(
    taxProfileType: String,
    taxRateBps: Int,
    modifier: Modifier = Modifier
) {
    val profile = runCatching { CustomerTaxProfile.valueOf(taxProfileType) }
        .getOrDefault(CustomerTaxProfile.STANDARD)
    val rateText = MoneyFormat.bpsToPercentText(taxRateBps)
    val (bg, fg, label) = when (profile) {
        CustomerTaxProfile.AGRICULTURAL -> Triple(Color(0xFFE6F2EC), ProfitPine, "AG TAX $rateText")
        CustomerTaxProfile.TAX_EXEMPT -> Triple(Color(0xFFF3ECE4), RusticBrown, "EXEMPT 0%")
        CustomerTaxProfile.CUSTOM -> Triple(Color(0xFFFEF3C7), AmberAlert, "TAX $rateText")
        CustomerTaxProfile.STANDARD -> Triple(Color(0xFFE7EDE9), ForestGreen, "STD $rateText")
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = NmeMonoFont,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

private data class AccountInvoiceRollup(
    val count: Int,
    val openBalanceCents: Long
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomerAccountsManagerDialog(
    accounts: List<CustomerAccountEntity>,
    invoices: List<JobInvoiceEntity>,
    settings: ShopSettings,
    onSaveAccount: (CustomerAccountEntity, List<Long>) -> Unit,
    onDeleteAccount: (CustomerAccountEntity) -> Unit,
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
    var search by remember { mutableStateOf("") }
    var editingAccount by remember { mutableStateOf<CustomerAccountEntity?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var accountToDelete by remember { mutableStateOf<CustomerAccountEntity?>(null) }
    var viewingAccountInvoicesId by remember { mutableStateOf<Long?>(null) }

    val rollupsByAccount = remember(invoices) {
        val map = HashMap<Long, AccountInvoiceRollup>()
        for (inv in invoices) {
            val acctId = inv.customerAccountId ?: continue
            val prev = map[acctId]
            val openAdd = if (inv.invoiceState == "FINALIZED" && inv.totalCents > 0L) {
                maxOf(0L, inv.totalCents - inv.amountPaidCents)
            } else {
                0L
            }
            if (prev == null) {
                map[acctId] = AccountInvoiceRollup(count = 1, openBalanceCents = openAdd)
            } else {
                map[acctId] = AccountInvoiceRollup(
                    count = prev.count + 1,
                    openBalanceCents = prev.openBalanceCents + openAdd
                )
            }
        }
        map
    }
    val unlinkedInvoices = remember(invoices) {
        invoices.filter { it.customerAccountId == null }.sortedByDescending { it.createdAtMillis }
    }

    val filtered = remember(accounts, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) accounts
        else accounts.filter {
            it.name.lowercase().contains(q) ||
                it.phone.lowercase().contains(q) ||
                it.exemptionCertRef.lowercase().contains(q) ||
                it.taxProfile.lowercase().contains(q)
        }
    }

    NmeModalDialog(
        title = "Customer Accounts",
        subtitle = "Std ${MoneyFormat.bpsToPercentText(settings.defaultSalesTaxBps)} • Ag ${MoneyFormat.bpsToPercentText(settings.defaultAgTaxBps)}",
        fillHeightFraction = 0.90f,
        closeButtonTestTag = "accounts_dialog_close_button",
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Done", maxLines = 1, softWrap = false)
            }
        }
    ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("Search account or cert #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("accounts_search_input")
                    )
                    Button(
                        onClick = {
                            editingAccount = null
                            isCreatingNew = true
                        },
                        modifier = Modifier.testTag("add_customer_account_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }

                if (filtered.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Filled.Agriculture,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Text("No saved customer accounts", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Save repeat ranchers, farms, and commercial accounts with their tax profile and attached invoice history.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = filtered,
                            key = { it.id },
                            contentType = { "customer_account" }
                        ) { acct ->
                            val resolvedBps = settings.resolveAccountTaxRateBps(acct)
                            val rollup = rollupsByAccount[acct.id]
                            val invoiceCount = rollup?.count ?: 0
                            val openBalanceCents = rollup?.openBalanceCents ?: 0L

                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewingAccountInvoicesId = acct.id }
                                    .testTag("customer_account_card_${acct.id}")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.SpaceBetween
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
                                                    acct.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                CustomerTaxProfileBadge(
                                                    taxProfileType = acct.taxProfile,
                                                    taxRateBps = resolvedBps
                                                )
                                            }
                                            if (acct.phone.isNotBlank() || acct.address.isNotBlank()) {
                                                Text(
                                                    listOf(acct.phone, acct.address).filter { it.isNotBlank() }.joinToString(" • "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (acct.exemptionCertRef.isNotBlank()) {
                                                Text(
                                                    "Exemption Cert: ${acct.exemptionCertRef}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = NmeMonoFont),
                                                    color = ProfitPine
                                                )
                                            }
                                            if (acct.notes.isNotBlank()) {
                                                Text(
                                                    acct.notes,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = {
                                                    editingAccount = acct
                                                    isCreatingNew = false
                                                },
                                                modifier = Modifier.testTag("edit_account_button_${acct.id}")
                                            ) {
                                                Icon(Icons.Filled.Edit, contentDescription = "Edit ${acct.name}")
                                            }
                                            IconButton(
                                                onClick = { accountToDelete = acct },
                                                modifier = Modifier.testTag("delete_account_button_${acct.id}")
                                            ) {
                                                Icon(
                                                    Icons.Filled.Delete,
                                                    contentDescription = "Delete ${acct.name}",
                                                    tint = DangerCrimson
                                                )
                                            }
                                        }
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
                                            Surface(
                                                color = if (invoiceCount > 0) ProfitPineContainer else AmberAlertContainer,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = when (invoiceCount) {
                                                        0 -> "No Invoices"
                                                        1 -> "1 Invoice"
                                                        else -> "$invoiceCount Invoices"
                                                    },
                                                    color = if (invoiceCount > 0) ProfitPine else AmberAlert,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = NmeMonoFont,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                )
                                            }
                                            if (openBalanceCents > 0L) {
                                                Surface(
                                                    color = DangerCrimsonContainer,
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = "${MoneyFormat.centsToDollars(openBalanceCents)} Due",
                                                        color = DangerCrimson,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontFamily = NmeMonoFont,
                                                            fontWeight = FontWeight.Bold
                                                        ),
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { viewingAccountInvoicesId = acct.id },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.testTag("account_invoices_button_${acct.id}")
                                        ) {
                                            Icon(Icons.Filled.Receipt, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (invoiceCount == 0) "Add / Link" else "Invoices",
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
    }

    val viewingAccount = viewingAccountInvoicesId?.let { id -> accounts.firstOrNull { it.id == id } }
    if (viewingAccount != null) {
        AccountInvoicesDialog(
            account = viewingAccount,
            allInvoices = invoices,
            settings = settings,
            onOpenInvoice = { invId ->
                viewingAccountInvoicesId = null
                onOpenInvoice(invId)
            },
            onLinkInvoices = onLinkInvoices,
            onUnlinkInvoice = onUnlinkInvoice,
            onCreatePreviousInvoice = onCreatePreviousInvoice,
            onDismiss = { viewingAccountInvoicesId = null }
        )
    }

    if (isCreatingNew || editingAccount != null) {
        CustomerAccountEditorDialog(
            existing = editingAccount,
            unlinkedInvoices = unlinkedInvoices,
            settings = settings,
            onSave = { saved, invoiceIdsToLink ->
                onSaveAccount(saved, invoiceIdsToLink)
                isCreatingNew = false
                editingAccount = null
            },
            onDismiss = {
                isCreatingNew = false
                editingAccount = null
            }
        )
    }

    if (accountToDelete != null) {
        val target = accountToDelete!!
        ConfirmationDialog(
            title = "Delete Customer Account?",
            message = "Remove \"${target.name}\" from saved accounts? Existing finalized invoices will keep their saved customer details and tax snapshot.",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                onDeleteAccount(target)
                accountToDelete = null
            },
            onDismiss = { accountToDelete = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomerAccountEditorDialog(
    existing: CustomerAccountEntity?,
    unlinkedInvoices: List<JobInvoiceEntity>,
    settings: ShopSettings,
    onSave: (CustomerAccountEntity, List<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    val initialProfile = remember(existing) {
        existing?.let { runCatching { CustomerTaxProfile.valueOf(it.taxProfile) }.getOrNull() }
            ?: CustomerTaxProfile.AGRICULTURAL
    }
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var phone by remember(existing) { mutableStateOf(existing?.phone ?: "") }
    var address by remember(existing) { mutableStateOf(existing?.address ?: "") }
    var taxProfile by remember(existing) { mutableStateOf(initialProfile) }
    var customRateText by remember(existing) {
        mutableStateOf(
            existing?.customTaxRateBps?.let { MoneyFormat.bpsToPlainPercent(it) }
                ?: MoneyFormat.bpsToPlainPercent(settings.defaultAgTaxBps)
        )
    }
    var certRef by remember(existing) { mutableStateOf(existing?.exemptionCertRef ?: "") }
    var notes by remember(existing) { mutableStateOf(existing?.notes ?: "") }
    var selectedInvoiceIds by remember(existing) { mutableStateOf<Set<Long>>(emptySet()) }
    var showAllUnlinked by remember(existing) { mutableStateOf(false) }

    val matchingUnlinked = remember(unlinkedInvoices, name, phone) {
        unlinkedInvoices.filter { invoiceMatchesAccountIdentity(it, name, phone) }
    }
    val visibleUnlinked = if (showAllUnlinked) {
        remember(unlinkedInvoices, name, phone) {
            unlinkedInvoices.sortedByDescending { invoiceMatchesAccountIdentity(it, name, phone) }
        }
    } else {
        matchingUnlinked
    }

    val customBps = MoneyFormat.parsePercentToBps(customRateText)
    val resolvedRateBps = settings.resolveTaxRateBps(taxProfile, customBps)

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
                                text = if (existing == null) "New Customer Account" else "Edit Customer Account",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Saved contact info & default tax rate",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close customer account editor",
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
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Account Details",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Customer / Account Name *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("account_editor_name_input")
                        )
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Phone Number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            label = { Text("Billing / Ranch Address", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Sales Tax Profile",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val taxProfiles = CustomerTaxProfile.entries
                        CompactChoiceGrid(
                            options = taxProfiles.map { profile ->
                                val label = when (profile) {
                                    CustomerTaxProfile.STANDARD -> "Standard ${MoneyFormat.bpsToPercentText(settings.defaultSalesTaxBps)}"
                                    CustomerTaxProfile.AGRICULTURAL -> "Ag ${MoneyFormat.bpsToPercentText(settings.defaultAgTaxBps)}"
                                    CustomerTaxProfile.TAX_EXEMPT -> "Exempt 0%"
                                    CustomerTaxProfile.CUSTOM -> "Custom %"
                                }
                                label to (taxProfile == profile)
                            },
                            testTags = taxProfiles.map { "account_tax_chip_${it.name.lowercase()}" },
                            onSelect = { idx -> taxProfile = taxProfiles[idx] }
                        )

                        if (taxProfile == CustomerTaxProfile.CUSTOM) {
                            OutlinedTextField(
                                value = customRateText,
                                onValueChange = { customRateText = it },
                                label = { Text("Custom Tax Rate (%)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("account_custom_tax_input")
                            )
                        }

                        if (taxProfile != CustomerTaxProfile.STANDARD) {
                            OutlinedTextField(
                                value = certRef,
                                onValueChange = { certRef = it },
                                label = { Text("Exemption Cert #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                placeholder = { Text("e.g. CDTFA-230-D") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("account_cert_ref_input")
                            )
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Resolved Rate: ${settings.resolveTaxProfileLabel(taxProfile)} — ${MoneyFormat.bpsToPercentText(resolvedRateBps)} (Labor stays tax-exempt by default)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Account Notes", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingText = { Text("Internal only") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (unlinkedInvoices.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (matchingUnlinked.isNotEmpty() && !showAllUnlinked) {
                                    "Matching Invoices (${matchingUnlinked.size})"
                                } else {
                                    "Attach Existing Invoices"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (unlinkedInvoices.size > matchingUnlinked.size) {
                                TextButton(
                                    onClick = { showAllUnlinked = !showAllUnlinked }
                                ) {
                                    Text(if (showAllUnlinked) "Matches Only" else "Show All (${unlinkedInvoices.size})")
                                }
                            }
                        }

                        if (visibleUnlinked.isEmpty()) {
                            Text(
                                text = "No unlinked invoices match this name or phone yet. Tap \"Show All\" to link existing invoices, or add previous invoices after saving.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                visibleUnlinked.take(8).forEach { inv ->
                                    val checked = inv.id in selectedInvoiceIds
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (checked) ForestGreen else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                        ),
                                        color = if (checked) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedInvoiceIds = if (checked) {
                                                    selectedInvoiceIds - inv.id
                                                } else {
                                                    selectedInvoiceIds + inv.id
                                                }
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 6.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = checked,
                                                onCheckedChange = { isChecked ->
                                                    selectedInvoiceIds = if (isChecked) {
                                                        selectedInvoiceIds + inv.id
                                                    } else {
                                                        selectedInvoiceIds - inv.id
                                                    }
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${inv.invoiceNumber} • ${inv.customerName.ifBlank { "Walk-In" }}",
                                                    style = MaterialTheme.typography.labelLarge,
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
                                if (visibleUnlinked.size > 8) {
                                    Text(
                                        text = "Showing first 8 of ${visibleUnlinked.size} unlinked invoices. Tap Invoices → Link Existing after saving to attach all in bulk.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Sticky Bottom Action Bar
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            val entity = (existing ?: CustomerAccountEntity(name = name.trim())).copy(
                                name = name.trim(),
                                phone = phone.trim(),
                                address = address.trim(),
                                taxProfile = taxProfile.name,
                                customTaxRateBps = if (taxProfile == CustomerTaxProfile.CUSTOM) {
                                    (customBps ?: settings.defaultSalesTaxBps).coerceIn(0, 5000)
                                } else null,
                                exemptionCertRef = if (taxProfile == CustomerTaxProfile.STANDARD) "" else certRef.trim(),
                                notes = notes.trim(),
                                isDemo = existing?.isDemo ?: false
                            )
                            onSave(entity, selectedInvoiceIds.toList())
                        },
                        enabled = name.isNotBlank() && (taxProfile != CustomerTaxProfile.CUSTOM || customBps != null),
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("account_editor_save_button")
                    ) {
                        Text(
                            text = if (selectedInvoiceIds.isNotEmpty()) {
                                "Save & Link (${selectedInvoiceIds.size})"
                            } else {
                                "Save Account"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun InvoiceTaxProfileOverrideDialog(
    invoice: JobInvoiceEntity,
    settings: ShopSettings,
    onSave: (
        taxProfile: CustomerTaxProfile,
        customTaxRateBps: Int?,
        taxExemptionCertRef: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val initialProfile = remember(invoice.id, invoice.taxProfileType) {
        runCatching { CustomerTaxProfile.valueOf(invoice.taxProfileType) }
            .getOrDefault(CustomerTaxProfile.STANDARD)
    }
    var selectedProfile by remember(invoice.id) { mutableStateOf(initialProfile) }
    var customRateText by remember(invoice.id) {
        mutableStateOf(MoneyFormat.bpsToPlainPercent(invoice.taxRateBps))
    }
    var certRef by remember(invoice.id) { mutableStateOf(invoice.taxExemptionCertRef) }

    val customBps = MoneyFormat.parsePercentToBps(customRateText)
    val resolvedRateBps = settings.resolveTaxRateBps(selectedProfile, customBps)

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
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .widthIn(max = 560.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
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
                                text = "Sales Tax Override",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${invoice.invoiceNumber} • Freezes on finalize",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close sales tax override",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val taxProfiles = CustomerTaxProfile.entries
                    CompactChoiceGrid(
                        options = taxProfiles.map { profile ->
                            val label = when (profile) {
                                CustomerTaxProfile.STANDARD -> "Standard ${MoneyFormat.bpsToPercentText(settings.defaultSalesTaxBps)}"
                                CustomerTaxProfile.AGRICULTURAL -> "Ag ${MoneyFormat.bpsToPercentText(settings.defaultAgTaxBps)}"
                                CustomerTaxProfile.TAX_EXEMPT -> "Exempt 0%"
                                CustomerTaxProfile.CUSTOM -> "Custom %"
                            }
                            label to (selectedProfile == profile)
                        },
                        testTags = taxProfiles.map { "override_tax_chip_${it.name.lowercase()}" },
                        onSelect = { idx -> selectedProfile = taxProfiles[idx] }
                    )

                    if (selectedProfile == CustomerTaxProfile.CUSTOM) {
                        OutlinedTextField(
                            value = customRateText,
                            onValueChange = { customRateText = it },
                            label = { Text("Custom Tax Rate (%)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("override_custom_tax_input")
                        )
                    }

                    if (selectedProfile != CustomerTaxProfile.STANDARD) {
                        OutlinedTextField(
                            value = certRef,
                            onValueChange = { certRef = it },
                            label = { Text("Exemption Cert #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingText = { Text("Optional • Printed on PDF") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("override_cert_ref_input")
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "New Rate: ${settings.resolveTaxProfileLabel(selectedProfile)} (${MoneyFormat.bpsToPercentText(resolvedRateBps)})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Taxable parts & fees recalculate immediately; labor stays non-taxable unless toggled per line.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            onSave(
                                selectedProfile,
                                if (selectedProfile == CustomerTaxProfile.CUSTOM) customBps else null,
                                if (selectedProfile == CustomerTaxProfile.STANDARD) "" else certRef.trim()
                            )
                        },
                        enabled = selectedProfile != CustomerTaxProfile.CUSTOM || customBps != null,
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("override_tax_save_button")
                    ) {
                        Text("Apply Tax Rate", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
