package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.example.data.io.CsvDuplicateResolution
import com.example.data.io.CsvImportPreview
import com.example.data.io.CsvInventoryManager
import com.example.data.prefs.ShopSettings
import com.example.domain.MarkupTier
import com.example.domain.MoneyFormat
import com.example.domain.PricingEngine
import com.example.domain.PricingMode
import com.example.domain.RoundingStrategy
import com.example.ui.components.NmeDialogSectionCard
import com.example.ui.components.NmeModalDialog
import com.example.ui.CloudSyncViewModel
import com.example.ui.ShopViewModel
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.SectionCard
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: ShopViewModel,
    cloudSyncViewModel: CloudSyncViewModel,
    settings: ShopSettings,
    csvPreview: CsvImportPreview?,
    onSignOut: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var businessName by remember(settings) { mutableStateOf(settings.businessName) }
    var businessPhone by remember(settings) { mutableStateOf(settings.businessPhone) }
    var businessEmail by remember(settings) { mutableStateOf(settings.businessEmail) }
    var businessAddress by remember(settings) { mutableStateOf(settings.businessAddress) }
    var footerNote by remember(settings) { mutableStateOf(settings.invoiceFooterNote) }

    var pricingMode by remember(settings) { mutableStateOf(settings.pricingMode) }
    var defaultMarginText by remember(settings) { mutableStateOf(MoneyFormat.bpsToPlainPercent(settings.defaultTargetMarginBps)) }
    var roundingStrategy by remember(settings) { mutableStateOf(settings.roundingStrategy) }
    var editableTiers by remember(settings) { mutableStateOf(settings.markupTiers) }

    var salesTaxText by remember(settings) { mutableStateOf(MoneyFormat.bpsToPlainPercent(settings.defaultSalesTaxBps)) }
    var agTaxText by remember(settings) { mutableStateOf(MoneyFormat.bpsToPlainPercent(settings.defaultAgTaxBps)) }
    var taxParts by remember(settings) { mutableStateOf(settings.taxPartsByDefault) }
    var taxLabor by remember(settings) { mutableStateOf(settings.taxLaborByDefault) }
    var taxFees by remember(settings) { mutableStateOf(settings.taxFeesByDefault) }
    var darkTheme by remember(settings) { mutableStateOf(settings.darkThemeEnabled) }

    var showClearDemoConfirm by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) viewModel.exportInventoryCsvToUri(uri) }

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.previewCsvFromUri(uri) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> if (uri != null) viewModel.exportFullBackupToUri(uri) }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pendingRestoreUri = uri }

    fun saveAllSettings() {
        val marginBps = (MoneyFormat.parsePercentToBps(defaultMarginText) ?: settings.defaultTargetMarginBps).coerceIn(0, 9999)
        val taxBps = (MoneyFormat.parsePercentToBps(salesTaxText) ?: settings.defaultSalesTaxBps).coerceIn(0, 5000)
        val agTaxBps = (MoneyFormat.parsePercentToBps(agTaxText) ?: settings.defaultAgTaxBps).coerceIn(0, 5000)
        viewModel.saveSettings(
            settings.copy(
                businessName = businessName.trim().ifBlank { "North Main Equipment" },
                businessPhone = businessPhone.trim(),
                businessEmail = businessEmail.trim(),
                businessAddress = businessAddress.trim(),
                invoiceFooterNote = footerNote.trim(),
                pricingMode = pricingMode,
                defaultTargetMarginBps = marginBps,
                roundingStrategy = roundingStrategy,
                markupTiers = PricingEngine.recomputeTierFloors(editableTiers),
                defaultSalesTaxBps = taxBps,
                defaultAgTaxBps = agTaxBps,
                taxPartsByDefault = taxParts,
                taxLaborByDefault = taxLabor,
                taxFeesByDefault = taxFees,
                darkThemeEnabled = darkTheme
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings & Cloud Sync") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Button(
                        onClick = { saveAllSettings() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = ForestGreen),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("settings_save_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ForestGreen,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Desktop Cloud Sync (Firebase Firestore + Google Account)
            DesktopCloudSyncSection(
                shopViewModel = viewModel,
                cloudSyncViewModel = cloudSyncViewModel,
                settings = settings,
                onSignOut = onSignOut
            )

            // 2. Demo Mode & Live Shop Switch
            SectionCard(
                title = "Shop Mode (Demo vs. Live)",
                subtitle = if (settings.isDemoMode) "Currently showing clearly labeled sample data." else "Live shop database active (offline-first + Desktop Cloud Sync)."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { showClearDemoConfirm = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_go_live_button")
                    ) {
                        Text("Go Live", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { viewModel.reloadDemoData() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Reload Demo", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // 2. Business Contact & Print Branding
            SectionCard(
                title = "Business Contact & Invoice Branding",
                subtitle = "Printed with the original NME logo on US Letter invoices & receipts"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = businessName, onValueChange = { businessName = it }, label = { Text("Business Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = businessPhone, onValueChange = { businessPhone = it }, label = { Text("Shop Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = businessEmail, onValueChange = { businessEmail = it }, label = { Text("Shop Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = businessAddress, onValueChange = { businessAddress = it }, label = { Text("Shop Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = footerNote, onValueChange = { footerNote = it }, label = { Text("Invoice Footer Note") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Dark Theme", style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = darkTheme, onCheckedChange = { darkTheme = it })
                    }
                }
            }

            // 3. Pricing Engine Configuration
            SectionCard(
                title = "Pricing Engine",
                subtitle = "Choose ONE active pricing mode — Target Gross Margin OR Tiered Markup (never both)"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PricingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = pricingMode == mode,
                                onClick = { pricingMode = mode },
                                label = { Text(mode.label, maxLines = 1) },
                                modifier = Modifier.testTag("settings_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = defaultMarginText,
                        onValueChange = { defaultMarginText = it },
                        label = { Text("Global Default Target Margin % (0 to <100)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_default_margin_input")
                    )

                    Text("Price Rounding", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RoundingStrategy.entries.forEach { strat ->
                            FilterChip(
                                selected = roundingStrategy == strat,
                                onClick = { roundingStrategy = strat },
                                label = { Text(strat.label, maxLines = 1) }
                            )
                        }
                    }

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automatic Markup Tiers (Editable Examples)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Boundary floors recompute automatically to prevent price drops.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { editableTiers = PricingEngine.defaultExampleTiers() }) {
                            Text("Reset", maxLines = 1)
                        }
                    }

                    editableTiers.forEachIndexed { idx, tier ->
                        TierRowEditor(
                            tier = tier,
                            onMarkupChanged = { newBps ->
                                val updated = editableTiers.toMutableList()
                                updated[idx] = tier.copy(markupBps = newBps.coerceIn(0, 50000))
                                editableTiers = PricingEngine.recomputeTierFloors(updated)
                            }
                        )
                    }
                }
            }

            // 4. Sales Tax Configuration (Tehama County, CA & Agricultural Partial Exemption)
            SectionCard(
                title = "Sales Tax Rules — Tehama County, CA",
                subtitle = "Standard 8.50% & CA Agricultural partial exemption 3.50% (5.0% state deduction). Collected tax is never revenue."
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = salesTaxText,
                        onValueChange = { salesTaxText = it },
                        label = { Text("Standard Sales Tax Rate (%)") },
                        supportingText = { Text("Default: 8.5% for Tehama County, CA.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_tax_rate_input")
                    )
                    OutlinedTextField(
                        value = agTaxText,
                        onValueChange = { agTaxText = it },
                        label = { Text("Agricultural Partial Exempt Rate (%)") },
                        supportingText = { Text("CA CDTFA-230-D deducts 5.0% state tax (8.5% → 3.5%). Individual accounts or invoices can override.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_ag_tax_rate_input")
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Tax Parts by Default", modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = taxParts, onCheckedChange = { taxParts = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Tax Labor by Default (Off in CA)", modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = taxLabor, onCheckedChange = { taxLabor = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Tax Shop Supplies & Fees by Default", modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = taxFees, onCheckedChange = { taxFees = it })
                    }
                }
            }

            // 5. Inventory CSV Import / Export
            SectionCard(
                title = "Inventory CSV Import & Export",
                subtitle = "Barcodes & part numbers stay text (leading zeroes preserved). CSV alone is not a full backup."
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Columns: ${CsvInventoryManager.DOCUMENTED_HEADERS.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { exportCsvLauncher.launch("NME_Inventory.csv") },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_export_csv_button")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = { importCsvLauncher.launch(arrayOf("text/*", "application/csv", "*/*")) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_import_csv_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // 6. Full Portable Backup & Restore (ZIP with all tables + receipts)
            SectionCard(
                title = "Full Portable Backup & Restore (.zip)",
                subtitle = "Includes all inventory, jobs, invoices, payments, expenses, settings, and retained receipt images/PDFs"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { exportBackupLauncher.launch("NME_Full_Backup.zip") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_export_backup_button")
                    ) {
                        Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Full Backup", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { restoreBackupLauncher.launch(arrayOf("application/zip", "*/*")) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_restore_backup_button")
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Restore ZIP", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Button(
                onClick = { saveAllSettings() },
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save All Settings", maxLines = 1)
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showClearDemoConfirm) {
        ConfirmationDialog(
            title = "Clear Demo Data & Go Live?",
            message = "Removes all sample demo inventory, customer accounts, jobs, invoices, receipts, and demo expenses so Dan & Jesse can enter real shop records.",
            confirmLabel = "Clear Demo Data",
            isDestructive = true,
            onConfirm = {
                showClearDemoConfirm = false
                viewModel.clearDemoAndGoLive()
            },
            onDismiss = { showClearDemoConfirm = false }
        )
    }

    if (pendingRestoreUri != null) {
        val uri = pendingRestoreUri!!
        ConfirmationDialog(
            title = "Restore Full Backup?",
            message = "Restoring this ZIP backup will replace all current local shop records, settings, and receipts with the backup contents.",
            confirmLabel = "Restore Now",
            isDestructive = true,
            onConfirm = {
                pendingRestoreUri = null
                viewModel.restoreFullBackupFromUri(uri)
            },
            onDismiss = { pendingRestoreUri = null }
        )
    }

    if (csvPreview != null) {
        CsvImportPreviewDialog(
            preview = csvPreview,
            onConfirm = { resolution -> viewModel.confirmCsvImport(resolution) },
            onDismiss = { viewModel.dismissCsvPreview() }
        )
    }
}

@Composable
private fun TierRowEditor(
    tier: MarkupTier,
    onMarkupChanged: (Int) -> Unit
) {
    var markupText by remember(tier.id, tier.markupBps) {
        mutableStateOf(MoneyFormat.bpsToPlainPercent(tier.markupBps))
    }
    val rangeLabel = if (tier.maxCostCents == null) {
        "Over ${MoneyFormat.centsToDollars(tier.minCostCents - 1L)}"
    } else {
        "${MoneyFormat.centsToDollars(tier.minCostCents)} – ${MoneyFormat.centsToDollars(tier.maxCostCents)}"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1.15f)) {
                Text(rangeLabel, style = MaterialTheme.typography.labelLarge.copy(fontFamily = NmeMonoFont), fontWeight = FontWeight.SemiBold)
                Text(
                    "Eq. Margin: ${tier.equivalentGrossMarginPercent()}% • Floor: ${MoneyFormat.centsToDollars(tier.computedFloorPriceCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = markupText,
                onValueChange = { text ->
                    markupText = text
                    MoneyFormat.parsePercentToBps(text)?.let { onMarkupChanged(it) }
                },
                label = { Text("Markup %", maxLines = 1) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(0.85f)
            )
        }
    }
}

@Composable
private fun CsvImportPreviewDialog(
    preview: CsvImportPreview,
    onConfirm: (CsvDuplicateResolution) -> Unit,
    onDismiss: () -> Unit
) {
    var resolution by remember { mutableStateOf(CsvDuplicateResolution.SKIP_DUPLICATES) }

    NmeModalDialog(
        title = "CSV Import Preview",
        subtitle = "${preview.rows.size} rows • ${preview.validCount} valid",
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
                onClick = { onConfirm(resolution) },
                enabled = preview.validCount > 0,
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("csv_import_confirm_button")
            ) {
                Text("Import Valid Rows", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NmeDialogSectionCard(title = "Validation Summary") {
                Text(
                    "Rows: ${preview.rows.size} • Valid: ${preview.validCount} • Duplicates: ${preview.duplicateCount} • Errors: ${preview.errorCount}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (preview.errorCount > 0) AmberAlert else ProfitPine
                )

                if (preview.duplicateCount > 0) {
                    HorizontalDivider()
                    Text("Duplicate Handling", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    CsvDuplicateResolution.entries.forEach { opt ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = resolution == opt, onClick = { resolution = opt })
                            Text(opt.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            NmeDialogSectionCard(title = "Row Preview") {
                preview.rows.take(8).forEachIndexed { idx, row ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Row ${row.rowNumber}: ${row.item.name.ifBlank { "(Unnamed)" }} • SKU: ${row.item.barcode.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (row.validationErrors.isNotEmpty()) {
                            Text(
                                "Errors: ${row.validationErrors.joinToString("; ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DangerCrimson
                            )
                        } else if (row.duplicateOf != null) {
                            Text(
                                "Matches existing: ${row.duplicateOf.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberAlert
                            )
                        }
                    }
                    if (idx < minOf(7, preview.rows.lastIndex)) HorizontalDivider()
                }
                if (preview.rows.size > 8) {
                    Text("…and ${preview.rows.size - 8} more row(s).", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
