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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceEquipmentUnit
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.LineType
import com.example.data.db.PaymentMethod
import com.example.data.db.QUICK_TAG_ALERT_BANNERS
import com.example.data.prefs.ShopSettings
import com.example.data.repo.InsufficientStockResolution
import com.example.data.repo.StockShortage
import com.example.domain.MoneyFormat
import com.example.domain.PnlCalculator
import com.example.ui.components.NmeChoiceGrid
import com.example.ui.components.NmeDialogSectionCard
import com.example.ui.components.NmeDialogTone
import com.example.ui.components.NmeModalDialog
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.AmberAlertContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DangerCrimsonContainer
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.ProfitPineContainer

@Composable
internal fun CompactChoiceGrid(
    options: List<Pair<String, Boolean>>,
    testTags: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    NmeChoiceGrid(
        options = options,
        testTags = testTags,
        onSelect = onSelect,
        modifier = modifier
    )
}

@Composable
internal fun SavedAccountSelectorBlock(
    customerAccounts: List<CustomerAccountEntity>,
    selectedAccount: CustomerAccountEntity?,
    showAccountPicker: Boolean,
    settings: ShopSettings,
    pickButtonTestTag: String,
    optionTestTagPrefix: String,
    onTogglePicker: () -> Unit,
    onSelectAccount: (CustomerAccountEntity) -> Unit,
    onClearAccount: () -> Unit
) {
    if (customerAccounts.isEmpty()) return
    var accountSearch by remember(showAccountPicker) { mutableStateOf("") }
    val filteredAccounts = remember(customerAccounts, accountSearch) {
        val q = accountSearch.trim()
        if (q.isEmpty()) customerAccounts
        else customerAccounts.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.phone.contains(q, ignoreCase = true) ||
                it.exemptionCertRef.contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (selectedAccount != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Linked Account",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                        )
                        Text(
                            text = selectedAccount.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = onTogglePicker,
                        modifier = Modifier.testTag(pickButtonTestTag)
                    ) {
                        Text(if (showAccountPicker) "Hide" else "Change")
                    }
                    IconButton(onClick = onClearAccount) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Clear linked customer account",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        } else {
            OutlinedButton(
                onClick = onTogglePicker,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(pickButtonTestTag)
            ) {
                Icon(Icons.Filled.People, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (showAccountPicker) {
                        "Hide Saved Accounts"
                    } else {
                        "Choose Saved Account (${customerAccounts.size})"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showAccountPicker) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (customerAccounts.size > 4) {
                        OutlinedTextField(
                            value = accountSearch,
                            onValueChange = { accountSearch = it },
                            placeholder = { Text("Search saved accounts...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (filteredAccounts.isEmpty()) {
                        Text(
                            text = "No saved accounts match \"$accountSearch\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        filteredAccounts.forEach { acct ->
                            val acctBps = settings.resolveAccountTaxRateBps(acct)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selectedAccount?.id == acct.id) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectAccount(acct) }
                                    .testTag("${optionTestTagPrefix}_${acct.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            acct.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (acct.phone.isNotBlank() || acct.exemptionCertRef.isNotBlank()) {
                                            Text(
                                                listOf(
                                                    acct.phone,
                                                    acct.exemptionCertRef.takeIf { it.isNotBlank() }?.let { "Cert: $it" } ?: ""
                                                ).filter { it.isNotBlank() }.joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    CustomerTaxProfileBadge(acct.taxProfile, acctBps)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NewJobDialog(
    customerAccounts: List<CustomerAccountEntity>,
    settings: ShopSettings,
    onCreate: (
        customerName: String,
        customerPhone: String,
        customerAddress: String,
        equipmentMakeModel: String,
        serialNumber: String,
        requestedWork: String,
        repairDescription: String,
        internalNotes: String,
        customerAccountId: Long?,
        taxProfile: CustomerTaxProfile,
        customTaxRateBps: Int?,
        taxExemptionCertRef: String,
        saveAsCustomerAccount: Boolean,
        equipmentUnits: List<InvoiceEquipmentUnit>
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedAccount by remember { mutableStateOf<CustomerAccountEntity?>(null) }
    var showAccountPicker by remember { mutableStateOf(false) }
    var customerName by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var customerAddress by remember { mutableStateOf("") }
    var equipmentUnits by remember { mutableStateOf(listOf(InvoiceEquipmentUnit())) }
    var internalNotes by remember { mutableStateOf("") }

    var taxProfile by remember { mutableStateOf(CustomerTaxProfile.STANDARD) }
    var customRateText by remember { mutableStateOf(MoneyFormat.bpsToPlainPercent(settings.defaultAgTaxBps)) }
    var certRef by remember { mutableStateOf("") }
    var saveAsAccount by remember { mutableStateOf(false) }

    val customBps = MoneyFormat.parsePercentToBps(customRateText)
    val resolvedRateBps = settings.resolveTaxRateBps(taxProfile, customBps)

    val taxOptions = listOf(
        "Std (${MoneyFormat.bpsToPercentText(settings.defaultSalesTaxBps)})" to (taxProfile == CustomerTaxProfile.STANDARD),
        "Ag (${MoneyFormat.bpsToPercentText(settings.defaultAgTaxBps)})" to (taxProfile == CustomerTaxProfile.AGRICULTURAL),
        "Exempt (0%)" to (taxProfile == CustomerTaxProfile.TAX_EXEMPT),
        "Custom %" to (taxProfile == CustomerTaxProfile.CUSTOM)
    )
    val taxProfilesOrder = listOf(
        CustomerTaxProfile.STANDARD,
        CustomerTaxProfile.AGRICULTURAL,
        CustomerTaxProfile.TAX_EXEMPT,
        CustomerTaxProfile.CUSTOM
    )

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
                .fillMaxHeight(0.92f)
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .widthIn(max = 620.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header Banner
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "New Shop Job",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Check in equipment & create a job draft",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close new shop job dialog",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))

                // Scrollable Form Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Section 1: Customer
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Customer",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )

                            SavedAccountSelectorBlock(
                                customerAccounts = customerAccounts,
                                selectedAccount = selectedAccount,
                                showAccountPicker = showAccountPicker,
                                settings = settings,
                                pickButtonTestTag = "new_job_pick_account_button",
                                optionTestTagPrefix = "new_job_account_option",
                                onTogglePicker = { showAccountPicker = !showAccountPicker },
                                onSelectAccount = { acct ->
                                    selectedAccount = acct
                                    customerName = acct.name
                                    customerPhone = acct.phone
                                    customerAddress = acct.address
                                    val prof = runCatching { CustomerTaxProfile.valueOf(acct.taxProfile) }
                                        .getOrDefault(CustomerTaxProfile.STANDARD)
                                    taxProfile = prof
                                    acct.customTaxRateBps?.let {
                                        customRateText = MoneyFormat.bpsToPlainPercent(it)
                                    }
                                    certRef = acct.exemptionCertRef
                                    saveAsAccount = false
                                    showAccountPicker = false
                                },
                                onClearAccount = {
                                    selectedAccount = null
                                    showAccountPicker = false
                                }
                            )

                            OutlinedTextField(
                                value = customerName,
                                onValueChange = { customerName = it },
                                label = { Text("Customer Name *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                placeholder = { Text("Walk-In Customer") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("new_job_customer_name")
                            )
                            OutlinedTextField(
                                value = customerPhone,
                                onValueChange = { customerPhone = it },
                                label = { Text("Phone Number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = customerAddress,
                                onValueChange = { customerAddress = it },
                                label = { Text("Address (Optional)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (selectedAccount == null && customerName.isNotBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Save as reusable account",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = saveAsAccount,
                                        onCheckedChange = { saveAsAccount = it },
                                        modifier = Modifier.testTag("new_job_save_account_switch")
                                    )
                                }
                            }
                        }
                    }

                    // Section 2: Sales Tax Profile
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Sales Tax",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Surface(
                                    color = ForestGreen.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = MoneyFormat.bpsToPercentText(resolvedRateBps),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = NmeMonoFont,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = ForestGreen,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            CompactChoiceGrid(
                                options = taxOptions,
                                testTags = taxProfilesOrder.map { "new_job_tax_${it.name.lowercase()}" },
                                onSelect = { idx -> taxProfile = taxProfilesOrder[idx] }
                            )

                            if (taxProfile == CustomerTaxProfile.CUSTOM) {
                                OutlinedTextField(
                                    value = customRateText,
                                    onValueChange = { customRateText = it },
                                    label = { Text("Custom Tax Rate (%)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (taxProfile != CustomerTaxProfile.STANDARD) {
                                OutlinedTextField(
                                    value = certRef,
                                    onValueChange = { certRef = it },
                                    label = { Text("Exemption Cert #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    placeholder = { Text("e.g. CDTFA-230-D") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Section 3: Equipment Brought In
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Build,
                                    contentDescription = null,
                                    tint = ForestGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Equipment",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Surface(
                                color = ForestGreen.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = if (equipmentUnits.size == 1) "1 Unit" else "${equipmentUnits.size} Units",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = NmeMonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = ForestGreen,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                        .testTag("new_job_equipment_total_badge")
                                )
                            }
                        }

                        equipmentUnits.forEachIndexed { idx, unit ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (equipmentUnits.size == 1) "Unit #1" else "Unit #${idx + 1} of ${equipmentUnits.size}",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = NmeMonoFont),
                                            fontWeight = FontWeight.Bold,
                                            color = ForestGreen
                                        )
                                        if (equipmentUnits.size > 1) {
                                            IconButton(
                                                onClick = {
                                                    equipmentUnits = equipmentUnits.filterIndexed { i, _ -> i != idx }
                                                },
                                                modifier = Modifier.testTag("new_job_remove_equipment_$idx")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = "Remove equipment unit ${idx + 1}",
                                                    tint = DangerCrimson
                                                )
                                            }
                                        }
                                    }
                                    OutlinedTextField(
                                        value = unit.makeModel,
                                        onValueChange = { updated ->
                                            equipmentUnits = equipmentUnits.mapIndexed { i, u ->
                                                if (i == idx) u.copy(makeModel = updated) else u
                                            }
                                        },
                                        label = { Text("Make & Model", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        placeholder = { Text("e.g. Stihl MS 271 Chainsaw") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag(if (idx == 0) "new_job_equipment" else "new_job_equipment_$idx")
                                    )
                                    OutlinedTextField(
                                        value = unit.serialNumber,
                                        onValueChange = { updated ->
                                            equipmentUnits = equipmentUnits.mapIndexed { i, u ->
                                                if (i == idx) u.copy(serialNumber = updated) else u
                                            }
                                        },
                                        label = { Text("Serial Number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = unit.workToBeDone,
                                        onValueChange = { updated ->
                                            equipmentUnits = equipmentUnits.mapIndexed { i, u ->
                                                if (i == idx) u.copy(workToBeDone = updated) else u
                                            }
                                        },
                                        label = { Text("Work To Be Done", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        placeholder = { Text("Repair notes printed on tag") },
                                        minLines = 2,
                                        maxLines = 3,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("new_job_equipment_work_$idx")
                                    )
                                    EquipmentAlertBannerPicker(
                                        value = unit.tagAlertBanner,
                                        onValueChange = { updated ->
                                            equipmentUnits = equipmentUnits.mapIndexed { i, u ->
                                                if (i == idx) u.copy(tagAlertBanner = updated) else u
                                            }
                                        },
                                        testTagPrefix = "new_job_equipment_alert_$idx"
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { equipmentUnits = equipmentUnits + InvoiceEquipmentUnit() },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_job_add_equipment_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Equipment", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    // Section 4: Internal Notes
                    OutlinedTextField(
                        value = internalNotes,
                        onValueChange = { internalNotes = it },
                        label = { Text("Internal Notes", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingText = { Text("Shop only — hidden on customer PDF & repair tags") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Sticky Bottom Action Bar
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            val primary = equipmentUnits.firstOrNull() ?: InvoiceEquipmentUnit()
                            onCreate(
                                customerName.ifBlank { "Walk-In Customer" },
                                customerPhone,
                                customerAddress,
                                primary.makeModel,
                                primary.serialNumber,
                                primary.workToBeDone,
                                "",
                                internalNotes,
                                selectedAccount?.id,
                                taxProfile,
                                if (taxProfile == CustomerTaxProfile.CUSTOM) customBps else null,
                                if (taxProfile == CustomerTaxProfile.STANDARD) "" else certRef.trim(),
                                selectedAccount == null && saveAsAccount && customerName.isNotBlank(),
                                equipmentUnits
                            )
                        },
                        enabled = taxProfile != CustomerTaxProfile.CUSTOM || customBps != null,
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("new_job_save_button")
                    ) {
                        Text("Create Job", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun EquipmentAlertBannerPicker(
    value: String,
    onValueChange: (String) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text("Tag Alert (Optional)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            placeholder = { Text("Tap a preset or type custom alert") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${testTagPrefix}_input")
        )
        CompactChoiceGrid(
            options = QUICK_TAG_ALERT_BANNERS.map { preset ->
                preset to value.trim().equals(preset, ignoreCase = true)
            },
            testTags = QUICK_TAG_ALERT_BANNERS.map { preset ->
                "${testTagPrefix}_chip_${preset.lowercase().replace(" ", "_")}"
            },
            onSelect = { idx ->
                val preset = QUICK_TAG_ALERT_BANNERS[idx]
                onValueChange(if (value.trim().equals(preset, ignoreCase = true)) "" else preset)
            }
        )
    }
}

@Composable
fun EquipmentUnitEditorDialog(
    unitNumber: Int,
    totalAfterSave: Int,
    initialUnit: InvoiceEquipmentUnit,
    isEditing: Boolean,
    onSave: (InvoiceEquipmentUnit) -> Unit,
    onDismiss: () -> Unit
) {
    var makeModel by remember(initialUnit) { mutableStateOf(initialUnit.makeModel) }
    var serialNumber by remember(initialUnit) { mutableStateOf(initialUnit.serialNumber) }
    var workToBeDone by remember(initialUnit) { mutableStateOf(initialUnit.workToBeDone) }
    var tagAlertBanner by remember(initialUnit) { mutableStateOf(initialUnit.tagAlertBanner) }
    var isCompleted by remember(initialUnit) { mutableStateOf(initialUnit.isCompleted) }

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
                .padding(horizontal = 12.dp, vertical = 16.dp)
                .widthIn(max = 580.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEditing) "Edit Equipment" else "Add Equipment",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Unit #$unitNumber of $totalAfterSave",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close equipment editor",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = makeModel,
                        onValueChange = { makeModel = it },
                        label = { Text("Make & Model *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("equipment_unit_make_model_input")
                    )
                    OutlinedTextField(
                        value = serialNumber,
                        onValueChange = { serialNumber = it },
                        label = { Text("Serial Number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("equipment_unit_serial_input")
                    )
                    OutlinedTextField(
                        value = workToBeDone,
                        onValueChange = { workToBeDone = it },
                        label = { Text("Work To Be Done", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("Printed on this unit's repair tag") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("equipment_unit_work_input")
                    )
                    EquipmentAlertBannerPicker(
                        value = tagAlertBanner,
                        onValueChange = { tagAlertBanner = it },
                        testTagPrefix = "equipment_unit_alert"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Equipment Done",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (isCompleted) "Marked finished on invoice & tag" else "Still needs repair work",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isCompleted,
                            onCheckedChange = { isCompleted = it },
                            modifier = Modifier.testTag("equipment_unit_completed_switch")
                        )
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            onSave(
                                InvoiceEquipmentUnit(
                                    makeModel = makeModel.trim(),
                                    serialNumber = serialNumber.trim(),
                                    workToBeDone = workToBeDone.trim(),
                                    tagAlertBanner = tagAlertBanner.trim(),
                                    isCompleted = isCompleted
                                )
                            )
                        },
                        enabled = makeModel.isNotBlank() || workToBeDone.isNotBlank(),
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("equipment_unit_save_button")
                    ) {
                        Text(if (isEditing) "Save Changes" else "Add Unit", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun AddPartToInvoiceDialog(
    inventory: List<InventoryItemEntity>,
    settings: ShopSettings,
    initialSearch: String = "",
    onOpenScanner: () -> Unit,
    onAddPart: (InventoryItemEntity, Int, Long, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember(initialSearch) { mutableStateOf(initialSearch) }
    var selectedItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var qtyText by remember { mutableStateOf("1") }
    var priceText by remember { mutableStateOf("") }
    var isTaxable by remember { mutableStateOf(settings.taxPartsByDefault) }

    val filtered = remember(inventory, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) inventory
        else inventory.filter {
            it.name.lowercase().contains(q) ||
                it.barcode.lowercase().contains(q) ||
                it.partNumber.lowercase().contains(q) ||
                it.binLocation.lowercase().contains(q)
        }
    }

    val currentItem = selectedItem
    val parsedQty = qtyText.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val parsedUnitCents = if (currentItem != null) {
        maxOf(0L, MoneyFormat.parseDollarsToCents(priceText) ?: currentItem.actualSellingPriceCents)
    } else 0L
    val lineTotalCents = parsedUnitCents * parsedQty

    NmeModalDialog(
        title = "Add Part",
        subtitle = if (currentItem == null) {
            "Pick from inventory or scan barcode"
        } else {
            "Set quantity & price for invoice"
        },
        fillHeightFraction = if (currentItem == null) 0.88f else null,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            if (currentItem != null) {
                Button(
                    onClick = {
                        onAddPart(currentItem, parsedQty, parsedUnitCents, isTaxable)
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("add_part_confirm_button")
                ) {
                    Text(
                        text = "Add ${MoneyFormat.centsToDollars(lineTotalCents)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    ) {
        if (currentItem == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search name, part #, bin", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_part_search_input")
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    IconButton(
                        onClick = onOpenScanner,
                        modifier = Modifier.testTag("add_part_scan_button")
                    ) {
                        Icon(
                            Icons.Filled.QrCodeScanner,
                            contentDescription = "Scan barcode",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                NmeDialogSectionCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (inventory.isEmpty()) "No inventory items yet" else "No matching parts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (inventory.isEmpty()) {
                                "Add parts in the Inventory tab first, or scan a barcode."
                            } else {
                                "Try a different name, part number, or bin location."
                            },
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
                    items(filtered, key = { it.id }) { item ->
                        val isLowStock = item.quantityOnHand <= item.minStockAlert
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedItem = item
                                    qtyText = "1"
                                    priceText = MoneyFormat.centsToPlainDecimal(item.actualSellingPriceCents)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (isLowStock) AmberAlertContainer else ProfitPineContainer
                                        ) {
                                            Text(
                                                text = "Qty ${item.quantityOnHand}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = NmeMonoFont,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = if (isLowStock) AmberAlert else ProfitPine,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        val meta = listOfNotNull(
                                            item.partNumber.takeIf { it.isNotBlank() },
                                            item.binLocation.takeIf { it.isNotBlank() }?.let { "Bin $it" }
                                        ).joinToString(" • ")
                                        if (meta.isNotBlank()) {
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = MoneyFormat.centsToDollars(item.actualSellingPriceCents),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = NmeMonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NmeDialogSectionCard(
                    title = "Selected Part",
                    trailing = {
                        TextButton(onClick = { selectedItem = null }) {
                            Text("Change", maxLines = 1, softWrap = false)
                        }
                    }
                ) {
                    Text(
                        text = currentItem.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "On hand: ${currentItem.quantityOnHand}  •  Cost: ${MoneyFormat.centsToDollars(currentItem.purchaseCostCents)} (shop-only)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                NmeDialogSectionCard(title = "Quantity & Price") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                            label = { Text("Qty", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_part_qty_input")
                        )
                        OutlinedTextField(
                            value = priceText,
                            onValueChange = { priceText = it },
                            label = { Text("Unit Price ($)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("add_part_price_input")
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Taxable Line",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Switch(checked = isTaxable, onCheckedChange = { isTaxable = it })
                    }
                }
            }
        }
    }
}

@Composable
fun AddLaborOrFeeDialog(
    settings: ShopSettings,
    onAddLine: (LineType, String, Long, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedType by remember { mutableStateOf(LineType.LABOR) }
    var description by remember { mutableStateOf("Shop Repair Labor") }
    var amountText by remember { mutableStateOf("") }
    var isTaxable by remember { mutableStateOf(settings.taxLaborByDefault) }

    val lineTypes = listOf(
        LineType.LABOR,
        LineType.SHOP_SUPPLIES,
        LineType.FEE,
        LineType.ADJUSTMENT_RETURN
    )
    val parsedCents = MoneyFormat.parseDollarsToCents(amountText)
    val isRefundLine = selectedType == LineType.ADJUSTMENT_RETURN
    val validAmount = if (isRefundLine) (parsedCents ?: 0L) > 0L else (parsedCents ?: -1L) >= 0L

    NmeModalDialog(
        title = if (isRefundLine) "Add Refund Line" else "Add Labor or Fee",
        subtitle = "Flat-rate labor, shop supplies, fee, or credit",
        tone = if (isRefundLine) NmeDialogTone.DESTRUCTIVE else NmeDialogTone.STANDARD,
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
                onClick = {
                    val cents = parsedCents ?: 0L
                    if (validAmount && description.isNotBlank()) {
                        onAddLine(selectedType, description.trim(), cents, isTaxable)
                    }
                },
                enabled = validAmount && description.isNotBlank(),
                colors = if (isRefundLine) {
                    ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("add_labor_confirm_button")
            ) {
                Text(
                    text = if (isRefundLine) "Add Refund Line" else "Add Line",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NmeDialogSectionCard(title = "Line Type") {
                NmeChoiceGrid(
                    options = lineTypes.map { type ->
                        val label = if (type == LineType.ADJUSTMENT_RETURN) "Refund / Credit" else type.label
                        label to (selectedType == type)
                    },
                    testTags = lineTypes.map { "add_line_type_${it.name.lowercase()}" },
                    destructiveIndices = setOf(3),
                    onSelect = { idx ->
                        val type = lineTypes[idx]
                        selectedType = type
                        description = when (type) {
                            LineType.LABOR -> "Shop Repair Labor"
                            LineType.SHOP_SUPPLIES -> "Shop Supplies"
                            LineType.ADJUSTMENT_RETURN -> "Customer Refund"
                            else -> "Diagnostic / Pickup Fee"
                        }
                        isTaxable = when (type) {
                            LineType.LABOR -> settings.taxLaborByDefault
                            LineType.ADJUSTMENT_RETURN -> false
                            else -> settings.taxFeesByDefault
                        }
                    }
                )
            }

            NmeDialogSectionCard(title = "Details") {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_labor_description_input")
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = {
                        Text(
                            text = if (isRefundLine) "Refund Credit ($)" else "Flat Amount ($)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_labor_amount_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isRefundLine) "Refund Sales Tax" else "Taxable Line",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    Switch(checked = isTaxable, onCheckedChange = { isTaxable = it })
                }
            }
        }
    }
}

@Composable
fun EditInvoiceLineDialog(
    line: InvoiceLineItemEntity,
    inventory: List<InventoryItemEntity>,
    settings: ShopSettings,
    onSave: (InvoiceLineItemEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val initialType = runCatching { LineType.valueOf(line.lineType) }.getOrDefault(LineType.FEE)
    val isPartLine = initialType == LineType.PART_STOCK || initialType == LineType.PART_DIRECT_JOB

    var selectedType by remember(line.id) { mutableStateOf(initialType) }
    var linkedInventoryId by remember(line.id) { mutableStateOf(line.inventoryItemId) }
    var description by remember(line.id) { mutableStateOf(line.description) }
    var partNumber by remember(line.id) { mutableStateOf(line.partNumber) }
    var qtyText by remember(line.id) { mutableStateOf(kotlin.math.abs(line.quantity).coerceAtLeast(1).toString()) }
    var priceText by remember(line.id) { mutableStateOf(MoneyFormat.centsToPlainDecimal(line.unitPriceCents)) }
    var unitCostSnapshotCents by remember(line.id) { mutableStateOf(line.unitCostSnapshotCents) }
    var isTaxable by remember(line.id) { mutableStateOf(line.isTaxable) }

    var swappingInventoryPart by remember(line.id) { mutableStateOf(false) }
    var swapSearch by remember(line.id) { mutableStateOf("") }

    val linkedInventoryItem = remember(inventory, linkedInventoryId) {
        linkedInventoryId?.let { id -> inventory.firstOrNull { it.id == id } }
    }
    val filteredSwapParts = remember(inventory, swapSearch) {
        val q = swapSearch.trim()
        if (q.isEmpty()) inventory.take(40)
        else inventory.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.partNumber.contains(q, ignoreCase = true) ||
                it.barcode.contains(q, ignoreCase = true) ||
                it.category.contains(q, ignoreCase = true)
        }.take(40)
    }

    val nonPartTypes = listOf(
        LineType.LABOR,
        LineType.SHOP_SUPPLIES,
        LineType.FEE,
        LineType.ADJUSTMENT_RETURN
    )

    val parsedQty = qtyText.toIntOrNull() ?: 0
    val parsedPriceCents = MoneyFormat.parseDollarsToCents(priceText)
    val isRefundLine = selectedType == LineType.ADJUSTMENT_RETURN
    val signedQty = if (isRefundLine) -kotlin.math.abs(parsedQty) else kotlin.math.abs(parsedQty)
    val lineTotalCents = (parsedPriceCents ?: 0L) * signedQty
    val validAmount = if (isRefundLine) (parsedPriceCents ?: 0L) > 0L else (parsedPriceCents ?: -1L) >= 0L
    val canSave = !swappingInventoryPart && parsedQty > 0 && validAmount && description.trim().isNotEmpty()

    NmeModalDialog(
        title = when {
            swappingInventoryPart -> "Swap Inventory Part"
            isPartLine -> "Edit Part on Job"
            isRefundLine -> "Edit Refund Line"
            else -> "Edit Labor / Fee"
        },
        subtitle = when {
            swappingInventoryPart -> "Select a replacement part from inventory"
            isPartLine -> "Update quantity, price, description, or linked part"
            else -> "Update description, quantity, amount, or tax setting"
        },
        tone = if (!swappingInventoryPart && isRefundLine) NmeDialogTone.DESTRUCTIVE else NmeDialogTone.STANDARD,
        maxWidth = 560.dp,
        onDismiss = {
            if (swappingInventoryPart) swappingInventoryPart = false else onDismiss()
        },
        footer = {
            OutlinedButton(
                onClick = {
                    if (swappingInventoryPart) swappingInventoryPart = false else onDismiss()
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(if (swappingInventoryPart) "Back" else "Cancel", maxLines = 1, softWrap = false)
            }
            if (!swappingInventoryPart) {
                Button(
                    onClick = {
                        val unitCents = parsedPriceCents ?: 0L
                        if (canSave) {
                            onSave(
                                line.copy(
                                    lineType = selectedType.name,
                                    inventoryItemId = if (isPartLine) linkedInventoryId else null,
                                    description = description.trim(),
                                    partNumber = partNumber.trim(),
                                    quantity = signedQty,
                                    unitPriceCents = unitCents,
                                    unitCostSnapshotCents = unitCostSnapshotCents,
                                    isTaxable = isTaxable
                                )
                            )
                        }
                    },
                    enabled = canSave,
                    colors = if (isRefundLine) {
                        ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("edit_line_save_button")
                ) {
                    Text("Save Changes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    ) {
        if (swappingInventoryPart) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = swapSearch,
                    onValueChange = { swapSearch = it },
                    label = { Text("Search inventory parts", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_line_swap_search_input")
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredSwapParts, key = { it.id }) { item ->
                        val isCurrent = item.id == linkedInventoryId
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    linkedInventoryId = item.id
                                    selectedType = LineType.PART_STOCK
                                    description = item.name
                                    partNumber = item.partNumber.ifBlank { item.barcode }
                                    priceText = MoneyFormat.centsToPlainDecimal(item.actualSellingPriceCents)
                                    unitCostSnapshotCents = item.purchaseCostCents
                                    isTaxable = settings.taxPartsByDefault
                                    swappingInventoryPart = false
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append("On hand: ${item.quantityOnHand}")
                                            if (item.partNumber.isNotBlank()) append(" • #${item.partNumber}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = MoneyFormat.centsToDollars(item.actualSellingPriceCents),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = NmeMonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isRefundLine) DangerCrimsonContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (isRefundLine) "Updated Refund Credit" else "Updated Line Total",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isRefundLine) DangerCrimson else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Qty ${kotlin.math.abs(parsedQty)} × ${MoneyFormat.centsToDollars(parsedPriceCents ?: 0L)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isRefundLine) DangerCrimson.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Text(
                            text = MoneyFormat.centsToDollars(lineTotalCents),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = NmeMonoFont,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (isRefundLine) DangerCrimson else MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (isPartLine) {
                    if (linkedInventoryItem != null || inventory.isNotEmpty()) {
                        NmeDialogSectionCard(
                            title = if (linkedInventoryItem != null) "Linked Inventory Part" else "Inventory Link",
                            trailing = {
                                if (inventory.isNotEmpty()) {
                                    TextButton(
                                        onClick = { swappingInventoryPart = true },
                                        modifier = Modifier.testTag("edit_line_swap_part_button")
                                    ) {
                                        Text(
                                            text = if (linkedInventoryItem != null) "Swap Part" else "Link Part",
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        ) {
                            if (linkedInventoryItem != null) {
                                Text(
                                    text = linkedInventoryItem.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "On hand: ${linkedInventoryItem.quantityOnHand}  •  Inventory price: ${MoneyFormat.centsToDollars(linkedInventoryItem.actualSellingPriceCents)}  •  Cost: ${MoneyFormat.centsToDollars(linkedInventoryItem.purchaseCostCents)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val differsFromInventory =
                                    description.trim() != linkedInventoryItem.name ||
                                        (parsedPriceCents ?: -1L) != linkedInventoryItem.actualSellingPriceCents ||
                                        unitCostSnapshotCents != linkedInventoryItem.purchaseCostCents
                                if (differsFromInventory) {
                                    OutlinedButton(
                                        onClick = {
                                            description = linkedInventoryItem.name
                                            partNumber = linkedInventoryItem.partNumber.ifBlank { linkedInventoryItem.barcode }
                                            priceText = MoneyFormat.centsToPlainDecimal(linkedInventoryItem.actualSellingPriceCents)
                                            unitCostSnapshotCents = linkedInventoryItem.purchaseCostCents
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Reset to Current Inventory Name & Price")
                                    }
                                }
                            } else {
                                Text(
                                    text = "Custom / direct-job part (not linked to stock inventory).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    NmeDialogSectionCard(title = "Line Type") {
                        NmeChoiceGrid(
                            options = nonPartTypes.map { type ->
                                val label = if (type == LineType.ADJUSTMENT_RETURN) "Refund / Credit" else type.label
                                label to (selectedType == type)
                            },
                            testTags = nonPartTypes.map { "edit_line_type_${it.name.lowercase()}" },
                            destructiveIndices = setOf(3),
                            onSelect = { idx ->
                                val type = nonPartTypes[idx]
                                selectedType = type
                                isTaxable = when (type) {
                                    LineType.LABOR -> settings.taxLaborByDefault
                                    LineType.ADJUSTMENT_RETURN -> false
                                    else -> settings.taxFeesByDefault
                                }
                            }
                        )
                    }
                }

                NmeDialogSectionCard(title = if (isPartLine) "Part Details & Pricing" else "Details & Pricing") {
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_line_description_input")
                    )
                    if (isPartLine) {
                        OutlinedTextField(
                            value = partNumber,
                            onValueChange = { partNumber = it },
                            label = { Text("Part # / SKU", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_line_part_number_input")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = qtyText,
                            onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                            label = { Text("Qty", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("edit_line_qty_input")
                        )
                        OutlinedTextField(
                            value = priceText,
                            onValueChange = { priceText = it },
                            label = {
                                Text(
                                    text = if (isRefundLine) "Unit Refund ($)" else "Unit Price ($)",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("edit_line_price_input")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isRefundLine) "Refund Sales Tax" else "Taxable Line",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Switch(
                            checked = isTaxable,
                            onCheckedChange = { isTaxable = it },
                            modifier = Modifier.testTag("edit_line_taxable_switch")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RecordPaymentDialog(
    invoice: JobInvoiceEntity,
    onSubmit: (amountCents: Long, method: PaymentMethod, isRefund: Boolean, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val isRefundRecord = invoice.totalCents < 0L
    val balanceDue = maxOf(0L, invoice.totalCents - invoice.amountPaidCents)
    val refundTotal = if (isRefundRecord) kotlin.math.abs(invoice.totalCents) else 0L
    val refundGiven = if (isRefundRecord) kotlin.math.abs(minOf(0L, invoice.amountPaidCents)) else 0L
    val refundRemaining = if (isRefundRecord) maxOf(0L, refundTotal - refundGiven) else 0L

    var isRefund by remember(invoice.id) { mutableStateOf(isRefundRecord) }
    var amountText by remember(invoice.id) {
        mutableStateOf(
            MoneyFormat.centsToPlainDecimal(if (isRefundRecord) refundRemaining else balanceDue)
        )
    }
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var note by remember { mutableStateOf("") }

    val parsed = MoneyFormat.parseDollarsToCents(amountText) ?: 0L
    val methods = PaymentMethod.entries

    NmeModalDialog(
        title = if (isRefund) "Issue Refund" else "Record Payment",
        subtitle = invoice.invoiceNumber,
        tone = if (isRefund) NmeDialogTone.DESTRUCTIVE else NmeDialogTone.STANDARD,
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
                onClick = { onSubmit(parsed, method, isRefund, note) },
                enabled = parsed > 0L,
                colors = if (isRefund) {
                    ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("payment_confirm_button")
            ) {
                Text(
                    text = if (isRefund) "Post Refund" else "Post Payment",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isRefundRecord) DangerCrimsonContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isRefundRecord) "Refund Remaining" else "Balance Due",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isRefundRecord) DangerCrimson else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = if (isRefundRecord) {
                                "Total Refund ${MoneyFormat.centsToDollars(refundTotal)}"
                            } else {
                                "Invoice Total ${MoneyFormat.centsToDollars(invoice.totalCents)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isRefundRecord) DangerCrimson.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                    Text(
                        text = MoneyFormat.centsToDollars(if (isRefundRecord) refundRemaining else balanceDue),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = NmeMonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (isRefundRecord) DangerCrimson else MaterialTheme.colorScheme.primary
                    )
                }
            }

            NmeChoiceGrid(
                options = listOf(
                    "Payment" to !isRefund,
                    "Refund" to isRefund
                ),
                testTags = listOf("payment_mode_payment", "payment_mode_refund"),
                destructiveIndices = setOf(1),
                onSelect = { idx -> isRefund = idx == 1 }
            )

            NmeDialogSectionCard(title = if (isRefund) "Refund Payout" else "Payment Details") {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = {
                        Text(
                            text = if (isRefund) "Refund Amount ($)" else "Payment Amount ($)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_amount_input")
                )
                Text(
                    text = if (isRefund) "Payout Method" else "Payment Method",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                NmeChoiceGrid(
                    options = methods.map { it.label to (method == it) },
                    testTags = methods.map { "payment_method_${it.name.lowercase()}" },
                    onSelect = { idx -> method = methods[idx] }
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Reference", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("Check #, Cash Drawer, Auth Code") },
                    supportingText = { Text("Never enter full payment card numbers.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun NoChargeInvoiceDialog(
    invoice: JobInvoiceEntity,
    lineCount: Int,
    onConfirm: (reason: String) -> Unit,
    onDismiss: () -> Unit
) {
    val presets = listOf(
        "Warranty",
        "Courtesy / Goodwill",
        "Free Inspection",
        "No Issue Found"
    )
    var reason by remember(invoice.id) { mutableStateOf(presets.first()) }
    val hasExistingCharge = invoice.totalCents > 0L

    NmeModalDialog(
        title = "Finalize as No Charge",
        subtitle = "${invoice.invoiceNumber} • $0.00 Customer Charge",
        maxWidth = 540.dp,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = { onConfirm(reason.trim().ifBlank { "No Charge Service" }) },
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("confirm_no_charge_button")
            ) {
                Text(
                    text = "Finalize $0.00",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Customer Charge",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = if (lineCount == 0) {
                                "Closes job as completed with a $0.00 No Charge invoice."
                            } else {
                                "Closes $lineCount line item${if (lineCount == 1) "" else "s"} at $0.00 with no balance due."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$0.00",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = NmeMonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            if (hasExistingCharge) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberAlertContainer,
                    border = BorderStroke(1.dp, AmberAlert.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Existing draft charges (${MoneyFormat.centsToDollars(invoice.totalCents)}) will be waived to $0.00. Any stock parts on this job will still deduct from inventory and record shop cost.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberAlert,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            NmeDialogSectionCard(title = "No Charge Reason") {
                NmeChoiceGrid(
                    options = presets.map { preset -> preset to reason.equals(preset, ignoreCase = true) },
                    testTags = presets.mapIndexed { idx, _ -> "no_charge_preset_$idx" },
                    onSelect = { idx -> reason = presets[idx] }
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason / Note on Invoice", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("e.g., Warranty check, courtesy adjustment") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("no_charge_reason_input")
                )
            }
        }
    }
}

@Composable
fun ReturnOrAdjustmentDialog(
    lines: List<InvoiceLineItemEntity>,
    onSubmit: (
        description: String,
        returnQty: Int,
        unitRefundCents: Long,
        unitCostReversalCents: Long,
        inventoryItemId: Long?,
        restock: Boolean,
        isTaxable: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val returnableLines = lines.filter { it.quantity > 0 && it.lineType != LineType.ADJUSTMENT_RETURN.name }
    var selectedLine by remember { mutableStateOf(returnableLines.firstOrNull()) }
    var description by remember { mutableStateOf(selectedLine?.description ?: "Customer Billing Adjustment") }
    var qtyText by remember { mutableStateOf("1") }
    var refundPriceText by remember {
        mutableStateOf(MoneyFormat.centsToPlainDecimal(selectedLine?.unitPriceCents ?: 0L))
    }
    var restock by remember { mutableStateOf(selectedLine?.inventoryItemId != null) }
    var isTaxable by remember { mutableStateOf(selectedLine?.isTaxable ?: true) }

    NmeModalDialog(
        title = "Return / Adjustment",
        subtitle = "Reverses revenue, COGS & stock accurately",
        tone = NmeDialogTone.DESTRUCTIVE,
        maxWidth = 580.dp,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    val qty = qtyText.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    val refundCents = MoneyFormat.parseDollarsToCents(refundPriceText) ?: 0L
                    onSubmit(
                        description,
                        qty,
                        refundCents,
                        selectedLine?.unitCostSnapshotCents ?: 0L,
                        selectedLine?.inventoryItemId,
                        restock,
                        isTaxable
                    )
                },
                enabled = description.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White),
                modifier = Modifier.weight(1.4f)
            ) {
                Text("Post Adjustment", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (returnableLines.isNotEmpty()) {
                NmeDialogSectionCard(title = "Line to Reverse (Optional)") {
                    returnableLines.take(5).forEach { line ->
                        val isSelected = selectedLine?.id == line.id
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) DangerCrimsonContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) DangerCrimson else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedLine = line
                                    description = line.description
                                    qtyText = "1"
                                    refundPriceText = MoneyFormat.centsToPlainDecimal(line.unitPriceCents)
                                    restock = line.inventoryItemId != null
                                    isTaxable = line.isTaxable
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = {
                                        selectedLine = line
                                        description = line.description
                                        refundPriceText = MoneyFormat.centsToPlainDecimal(line.unitPriceCents)
                                        restock = line.inventoryItemId != null
                                        isTaxable = line.isTaxable
                                    }
                                )
                                Text(
                                    text = "${line.description} (${MoneyFormat.centsToDollars(line.unitPriceCents)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            NmeDialogSectionCard(title = "Adjustment Details") {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Reason / Description", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                        label = { Text("Qty", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = refundPriceText,
                        onValueChange = { refundPriceText = it },
                        label = { Text("Credit Each ($)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                }
                if (selectedLine?.inventoryItemId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Return Part to Stock", style = MaterialTheme.typography.titleSmall)
                        Switch(checked = restock, onCheckedChange = { restock = it })
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Reverse Sales Tax", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = isTaxable, onCheckedChange = { isTaxable = it })
                }
            }
        }
    }
}

@Composable
fun InsufficientStockDialog(
    shortages: List<StockShortage>,
    onResolve: (InsufficientStockResolution) -> Unit,
    onDismiss: () -> Unit
) {
    NmeModalDialog(
        title = "Insufficient Stock",
        subtitle = "Parts exceed current quantity on hand",
        headerIcon = Icons.Filled.Warning,
        tone = NmeDialogTone.WARNING,
        maxWidth = 520.dp,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Confirm how to proceed before finalizing this invoice:",
                style = MaterialTheme.typography.bodyMedium
            )
            shortages.forEach { s ->
                Surface(
                    color = DangerCrimsonContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(s.itemName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Needed: ${s.requestedQty}  •  On hand: ${s.availableQty}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                            color = DangerCrimson
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { onResolve(InsufficientStockResolution.ALLOW_BACKORDER) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Finalize as Backorder", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = { onResolve(InsufficientStockResolution.CONVERT_TO_DIRECT_JOB) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Mark Direct-to-Job Purchase", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StandaloneRefundDialog(
    customerAccounts: List<CustomerAccountEntity>,
    inventory: List<InventoryItemEntity>,
    settings: ShopSettings,
    onCreateRefund: (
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
        internalNotes: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedAccount by remember { mutableStateOf<CustomerAccountEntity?>(null) }
    var showAccountPicker by remember { mutableStateOf(false) }
    var customerName by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var customerAddress by remember { mutableStateOf("") }

    var itemDescription by remember { mutableStateOf("") }
    var serialNumber by remember { mutableStateOf("") }
    var reasonNote by remember { mutableStateOf("") }

    var refundAmountText by remember { mutableStateOf("") }
    var includeTax by remember { mutableStateOf(true) }
    var taxProfile by remember { mutableStateOf(CustomerTaxProfile.STANDARD) }
    var customRateText by remember { mutableStateOf(MoneyFormat.bpsToPlainPercent(settings.defaultAgTaxBps)) }
    var certRef by remember { mutableStateOf("") }

    var issuePayoutNow by remember { mutableStateOf(true) }
    var refundMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var payoutRef by remember { mutableStateOf("") }

    var showShopOptions by remember { mutableStateOf(false) }
    var restockSearch by remember { mutableStateOf("") }
    var selectedRestockItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var costReversalText by remember { mutableStateOf("") }
    var internalNotes by remember { mutableStateOf("") }

    val customBps = MoneyFormat.parsePercentToBps(customRateText)
    val effectiveTaxBps = if (includeTax) settings.resolveTaxRateBps(taxProfile, customBps) else 0
    val refundSubtotalCents = MoneyFormat.parseDollarsToCents(refundAmountText)?.coerceAtLeast(0L) ?: 0L
    val refundTaxCents = if (includeTax && effectiveTaxBps > 0 && refundSubtotalCents > 0L) {
        PnlCalculator.calculateTaxCents(refundSubtotalCents, effectiveTaxBps)
    } else {
        0L
    }
    val totalMoneyBackCents = refundSubtotalCents + refundTaxCents
    val canSubmit = itemDescription.isNotBlank() &&
        refundSubtotalCents > 0L &&
        (!includeTax || taxProfile != CustomerTaxProfile.CUSTOM || customBps != null)

    val filteredRestockItems = remember(inventory, restockSearch) {
        val q = restockSearch.trim().lowercase()
        if (q.isEmpty()) inventory.take(8)
        else inventory.filter {
            it.name.lowercase().contains(q) ||
                it.partNumber.lowercase().contains(q) ||
                it.barcode.lowercase().contains(q)
        }.take(8)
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
                .fillMaxHeight(0.92f)
                .padding(horizontal = 12.dp, vertical = 14.dp)
                .widthIn(max = 620.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Tinted Crimson Header Banner
                Surface(
                    color = DangerCrimsonContainer,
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
                                text = "Customer Refund",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = DangerCrimson,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Prior sale return & refund receipt",
                                style = MaterialTheme.typography.bodySmall,
                                color = DangerCrimson.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close customer refund dialog",
                                tint = DangerCrimson
                            )
                        }
                    }
                }

                // Scrollable Form Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Section 1: Customer
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Customer",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        SavedAccountSelectorBlock(
                            customerAccounts = customerAccounts,
                            selectedAccount = selectedAccount,
                            showAccountPicker = showAccountPicker,
                            settings = settings,
                            pickButtonTestTag = "standalone_refund_pick_account_button",
                            optionTestTagPrefix = "standalone_refund_account_option",
                            onTogglePicker = { showAccountPicker = !showAccountPicker },
                            onSelectAccount = { acct ->
                                selectedAccount = acct
                                customerName = acct.name
                                customerPhone = acct.phone
                                customerAddress = acct.address
                                val prof = runCatching { CustomerTaxProfile.valueOf(acct.taxProfile) }
                                    .getOrDefault(CustomerTaxProfile.STANDARD)
                                taxProfile = prof
                                acct.customTaxRateBps?.let {
                                    customRateText = MoneyFormat.bpsToPlainPercent(it)
                                }
                                certRef = acct.exemptionCertRef
                                showAccountPicker = false
                            },
                            onClearAccount = {
                                selectedAccount = null
                                showAccountPicker = false
                            }
                        )

                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it },
                            label = { Text("Customer Name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("Walk-In Customer") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("standalone_refund_customer_name")
                        )
                        OutlinedTextField(
                            value = customerPhone,
                            onValueChange = { customerPhone = it },
                            label = { Text("Phone Number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Section 2: Returned Item
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Returned Item",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = itemDescription,
                            onValueChange = { itemDescription = it },
                            label = { Text("Returned Item / Saw *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("e.g. Stihl MS 271 Chainsaw") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("standalone_refund_item_input")
                        )
                        OutlinedTextField(
                            value = serialNumber,
                            onValueChange = { serialNumber = it },
                            label = { Text("Serial Number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("standalone_refund_serial_input")
                        )
                        OutlinedTextField(
                            value = reasonNote,
                            onValueChange = { reasonNote = it },
                            label = { Text("Refund Reason", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("e.g. Prior-sale saw return") },
                            supportingText = { Text("Printed on customer refund receipt") },
                            minLines = 2,
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("standalone_refund_reason_input")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Section 3: Refund Amount & Tax
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Amount & Tax",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = refundAmountText,
                            onValueChange = { refundAmountText = it },
                            label = {
                                Text(
                                    text = if (includeTax) "Pre-Tax Amount ($) *" else "Total Refund ($) *",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            placeholder = { Text("0.00") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("standalone_refund_amount_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Include Sales Tax",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Reduces sales tax due for this period",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = includeTax,
                                onCheckedChange = { includeTax = it },
                                modifier = Modifier.testTag("standalone_refund_include_tax_switch")
                            )
                        }

                        if (includeTax) {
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
                                testTags = taxProfiles.map { "standalone_refund_tax_${it.name.lowercase()}" },
                                onSelect = { idx -> taxProfile = taxProfiles[idx] }
                            )
                            if (taxProfile == CustomerTaxProfile.CUSTOM) {
                                OutlinedTextField(
                                    value = customRateText,
                                    onValueChange = { customRateText = it },
                                    label = { Text("Custom Tax Rate (%)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (taxProfile != CustomerTaxProfile.STANDARD) {
                                OutlinedTextField(
                                    value = certRef,
                                    onValueChange = { certRef = it },
                                    label = { Text("Exemption Cert #", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        // Live Refund Summary Box
                        Surface(
                            color = DangerCrimsonContainer,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Item Refund", style = MaterialTheme.typography.bodySmall, color = DangerCrimson)
                                    Text(
                                        MoneyFormat.centsToDollars(-refundSubtotalCents),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                                        color = DangerCrimson
                                    )
                                }
                                if (includeTax) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            "Tax (${MoneyFormat.bpsToPercentText(effectiveTaxBps)})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DangerCrimson
                                        )
                                        Text(
                                            MoneyFormat.centsToDollars(-refundTaxCents),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                                            color = DangerCrimson
                                        )
                                    }
                                }
                                HorizontalDivider(color = DangerCrimson.copy(alpha = 0.3f))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "MONEY BACK",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = DangerCrimson
                                    )
                                    Text(
                                        MoneyFormat.centsToDollars(totalMoneyBackCents),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = NmeMonoFont,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = DangerCrimson,
                                        modifier = Modifier.testTag("standalone_refund_total_preview")
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Section 4: Payout
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Give Money Back Now",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (issuePayoutNow) "Posts payout to today's Cash Drawer report"
                                    else "Saves as Refund Owed to pay out later",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = issuePayoutNow,
                                onCheckedChange = { issuePayoutNow = it },
                                modifier = Modifier.testTag("standalone_refund_payout_now_switch")
                            )
                        }

                        if (issuePayoutNow) {
                            Text(
                                "Refund Method",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            val methods = PaymentMethod.entries
                            CompactChoiceGrid(
                                options = methods.map { it.label to (refundMethod == it) },
                                testTags = methods.map { "standalone_refund_method_${it.name.lowercase()}" },
                                onSelect = { idx -> refundMethod = methods[idx] }
                            )
                            OutlinedTextField(
                                value = payoutRef,
                                onValueChange = { payoutRef = it },
                                label = { Text("Payout Reference", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                placeholder = { Text("Check #, Cash Drawer, or Auth") },
                                supportingText = { Text("Never enter full payment card numbers.") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("standalone_refund_payout_ref_input")
                            )
                        }
                    }

                    // Optional Shop-Only Inventory Restock / COGS Reversal
                    OutlinedButton(
                        onClick = { showShopOptions = !showShopOptions },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (showShopOptions) "Hide Restock & Cost Options" else "Restock / Reverse Cost (Optional)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (showShopOptions) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "Shop-only accounting (hidden on customer receipt)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (selectedRestockItem != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Restock +1: ${selectedRestockItem!!.name}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ForestGreen,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { selectedRestockItem = null }) {
                                            Text("Clear")
                                        }
                                    }
                                } else if (inventory.isNotEmpty()) {
                                    OutlinedTextField(
                                        value = restockSearch,
                                        onValueChange = { restockSearch = it },
                                        label = { Text("Restock Inventory Item (+1)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    filteredRestockItems.forEach { item ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedRestockItem = item
                                                    if (costReversalText.isBlank() && item.purchaseCostCents > 0L) {
                                                        costReversalText = MoneyFormat.centsToPlainDecimal(item.purchaseCostCents)
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    item.name,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "Qty ${item.quantityOnHand}",
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = costReversalText,
                                    onValueChange = { costReversalText = it },
                                    label = { Text("Wholesale Cost Reversal ($)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = internalNotes,
                                    onValueChange = { internalNotes = it },
                                    label = { Text("Internal Shop Notes", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingText = { Text("Hidden on customer PDF") },
                                    maxLines = 2,
                                    modifier = Modifier.fillMaxWidth()
                                )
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
                            val costCents = MoneyFormat.parseDollarsToCents(costReversalText)?.coerceAtLeast(0L) ?: 0L
                            onCreateRefund(
                                customerName.ifBlank { "Walk-In Customer" },
                                customerPhone,
                                customerAddress,
                                itemDescription.trim(),
                                serialNumber.trim(),
                                reasonNote.trim(),
                                refundSubtotalCents,
                                includeTax,
                                taxProfile,
                                if (includeTax && taxProfile == CustomerTaxProfile.CUSTOM) customBps else null,
                                if (includeTax && taxProfile != CustomerTaxProfile.STANDARD) certRef.trim() else "",
                                selectedAccount?.id,
                                issuePayoutNow,
                                refundMethod,
                                payoutRef.trim(),
                                selectedRestockItem?.id,
                                costCents,
                                internalNotes.trim()
                            )
                        },
                        enabled = canSubmit,
                        colors = ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White),
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("standalone_refund_confirm_button")
                    ) {
                        Text(
                            text = if (totalMoneyBackCents > 0L && issuePayoutNow) {
                                "Refund ${MoneyFormat.centsToDollars(totalMoneyBackCents)}"
                            } else {
                                "Record Refund"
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
