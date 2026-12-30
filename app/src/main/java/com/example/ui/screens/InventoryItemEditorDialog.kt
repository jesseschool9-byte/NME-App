package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import com.example.data.db.InventoryItemEntity
import com.example.data.db.StockMovementEntity
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.domain.PricingEngine
import com.example.domain.PricingMode
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.NmeDialogSectionCard
import com.example.ui.components.NmeModalDialog
import com.example.ui.components.ScannerMode
import com.example.ui.components.SmartScannerDialog
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.AmberAlertContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DangerCrimsonContainer
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import java.math.BigDecimal

private enum class ItemScanTarget {
    BARCODE, PART_NUMBER, COST
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryItemEditorDialog(
    initialItem: InventoryItemEntity?,
    prefilledBarcode: String = "",
    settings: ShopSettings,
    movements: List<StockMovementEntity>,
    onSave: (InventoryItemEntity) -> Unit,
    onDelete: ((InventoryItemEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val isEditing = initialItem != null && initialItem.id > 0L

    var name by remember { mutableStateOf(initialItem?.name.orEmpty()) }
    var barcode by remember { mutableStateOf(initialItem?.barcode?.ifBlank { prefilledBarcode } ?: prefilledBarcode) }
    var partNumber by remember { mutableStateOf(initialItem?.partNumber.orEmpty()) }
    var binLocation by remember { mutableStateOf(initialItem?.binLocation.orEmpty()) }
    var vendor by remember { mutableStateOf(initialItem?.vendor.orEmpty()) }
    var category by remember { mutableStateOf(initialItem?.category.orEmpty()) }
    var notes by remember { mutableStateOf(initialItem?.notes.orEmpty()) }
    var qtyText by remember { mutableStateOf((initialItem?.quantityOnHand ?: 0).toString()) }
    var minAlertText by remember { mutableStateOf((initialItem?.minStockAlert ?: 2).toString()) }
    var costText by remember {
        mutableStateOf(
            if (initialItem != null && initialItem.purchaseCostCents > 0L) {
                MoneyFormat.centsToPlainDecimal(initialItem.purchaseCostCents)
            } else ""
        )
    }
    var marginOverrideText by remember {
        mutableStateOf(
            initialItem?.targetMarginOverrideBps?.let { MoneyFormat.bpsToPlainPercent(it) }.orEmpty()
        )
    }
    var isCustomPrice by remember { mutableStateOf(initialItem?.isPriceOverridden ?: false) }
    var sellingPriceText by remember {
        mutableStateOf(
            if (initialItem != null && initialItem.actualSellingPriceCents > 0L) {
                MoneyFormat.centsToPlainDecimal(initialItem.actualSellingPriceCents)
            } else ""
        )
    }

    var activeScanTarget by remember { mutableStateOf<ItemScanTarget?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val parsedCostCents = MoneyFormat.parseDollarsToCents(costText) ?: 0L
    val parsedMarginOverride = if (marginOverrideText.isBlank()) null else MoneyFormat.parsePercentToBps(marginOverrideText)
    val effectiveMarginBps = parsedMarginOverride ?: settings.defaultTargetMarginBps

    val parsedSellingOverride = if (isCustomPrice) {
        MoneyFormat.parseDollarsToCents(sellingPriceText)
    } else null

    val pricing = PricingEngine.evaluate(
        costCents = parsedCostCents,
        mode = settings.pricingMode,
        targetMarginBps = effectiveMarginBps,
        tiers = settings.markupTiers,
        rounding = settings.roundingStrategy,
        actualSellingPriceOverrideCents = parsedSellingOverride
    )

    // Keep sellingPriceText synced with recommended when not overridden
    val displayedSellingText = if (isCustomPrice) {
        sellingPriceText
    } else {
        MoneyFormat.centsToPlainDecimal(pricing.recommendedPriceCents)
    }

    NmeModalDialog(
        title = if (isEditing) "Edit Inventory Item" else "New Inventory Item",
        subtitle = "Stock, barcode & live pricing",
        fillHeightFraction = 0.92f,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .testTag("item_editor_cancel_button")
            ) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    val finalSell = if (isCustomPrice) {
                        MoneyFormat.parseDollarsToCents(sellingPriceText) ?: pricing.recommendedPriceCents
                    } else {
                        pricing.recommendedPriceCents
                    }
                    val costChanged = initialItem == null || initialItem.purchaseCostCents != parsedCostCents
                    val entity = (initialItem ?: InventoryItemEntity(name = name)).copy(
                        name = name.trim(),
                        barcode = barcode.trim(),
                        partNumber = partNumber.trim(),
                        binLocation = binLocation.trim(),
                        vendor = vendor.trim(),
                        category = category.trim(),
                        notes = notes.trim(),
                        quantityOnHand = qtyText.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        minStockAlert = minAlertText.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        purchaseCostCents = maxOf(0L, parsedCostCents),
                        targetMarginOverrideBps = parsedMarginOverride,
                        actualSellingPriceCents = maxOf(0L, finalSell),
                        isPriceOverridden = isCustomPrice,
                        lastCostUpdateMillis = if (costChanged) System.currentTimeMillis() else initialItem.lastCostUpdateMillis
                    )
                    onSave(entity)
                },
                enabled = name.isNotBlank() && pricing.validationError == null,
                modifier = Modifier
                    .weight(1.3f)
                    .testTag("item_editor_save_button")
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save Item", maxLines = 1, softWrap = false)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            NmeDialogSectionCard(title = "Identification & Location") {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Item Name *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("item_name_input")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = barcode,
                        onValueChange = { barcode = it },
                        label = { Text("Barcode / SKU", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingText = { Text("Leading zeroes preserved") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = NmeMonoFont),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("item_barcode_input")
                    )
                    IconButton(
                        onClick = { activeScanTarget = ItemScanTarget.BARCODE },
                        modifier = Modifier.testTag("item_scan_barcode_button")
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan barcode")
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = partNumber,
                        onValueChange = { partNumber = it },
                        label = { Text("Part Number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = NmeMonoFont),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { activeScanTarget = ItemScanTarget.PART_NUMBER },
                        modifier = Modifier.testTag("item_ocr_part_button")
                    ) {
                        Icon(Icons.Filled.TextFields, contentDescription = "OCR scan part number")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = binLocation,
                        onValueChange = { binLocation = it },
                        label = { Text("Bin / Shelf", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = vendor,
                    onValueChange = { vendor = it },
                    label = { Text("Vendor / Supplier", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Shop Notes", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (initialItem != null) {
                    Text(
                        "Last cost update: ${MoneyFormat.formatDate(initialItem.lastCostUpdateMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            NmeDialogSectionCard(
                title = "Stock & Pricing",
                subtitle = "${settings.pricingMode.label} • ${settings.roundingStrategy.label}"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                        label = { Text("Qty on Hand", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minAlertText,
                        onValueChange = { minAlertText = it.filter { c -> c.isDigit() } },
                        label = { Text("Min Alert", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it },
                        label = { Text("Purchase Cost ($)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = NmeMonoFont),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("item_cost_input")
                    )
                    IconButton(
                        onClick = { activeScanTarget = ItemScanTarget.COST },
                        modifier = Modifier.testTag("item_ocr_cost_button")
                    ) {
                        Icon(Icons.Filled.TextFields, contentDescription = "OCR scan cost")
                    }
                }

                if (settings.pricingMode == PricingMode.TARGET_MARGIN) {
                    OutlinedTextField(
                        value = marginOverrideText,
                        onValueChange = { marginOverrideText = it },
                        label = {
                            Text(
                                "Margin Override %",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        supportingText = {
                            Text("Default: ${MoneyFormat.bpsToPercentText(settings.defaultTargetMarginBps)}")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    val markupLabel = pricing.appliedMarkupBps?.let { MoneyFormat.bpsToPercentText(it) } ?: "—"
                    Text(
                        text = "Tiered Markup Applied: $markupLabel" +
                            if (pricing.floorApplied) " (Boundary floor applied)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Read-Only Recommended Price Panel
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Recommended Price",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                MoneyFormat.centsToDollars(pricing.recommendedPriceCents),
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = NmeMonoFont, fontWeight = FontWeight.Bold),
                                color = ForestGreen,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.testTag("item_recommended_price")
                            )
                        }
                        Text(
                            "Effective margin after rounding: ${MoneyFormat.formatPercent(pricing.effectiveRecommendedMarginPercent)}" +
                                if ((pricing.roundingMarginShortfallPercent ?: BigDecimal.ZERO) > BigDecimal.ZERO) {
                                    " (Shortfall: -${pricing.roundingMarginShortfallPercent}%)"
                                } else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                // Editable Actual Selling Price
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = displayedSellingText,
                        onValueChange = {
                            isCustomPrice = true
                            sellingPriceText = it
                        },
                        label = { Text("Selling Price ($)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = NmeMonoFont),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("item_selling_price_input")
                    )
                    if (isCustomPrice) {
                        IconButton(
                            onClick = {
                                isCustomPrice = false
                                sellingPriceText = MoneyFormat.centsToPlainDecimal(pricing.recommendedPriceCents)
                            }
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Reset to recommended price")
                        }
                    }
                }

                // Live Gross Profit & Actual Margin Output
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("GROSS PROFIT", style = MaterialTheme.typography.labelSmall)
                            Text(
                                MoneyFormat.centsToSignedDollars(pricing.grossProfitCents),
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = NmeMonoFont, fontWeight = FontWeight.Bold),
                                color = if (pricing.grossProfitCents >= 0L) ProfitPine else DangerCrimson
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("ACTUAL MARGIN", style = MaterialTheme.typography.labelSmall)
                            Text(
                                MoneyFormat.formatPercent(pricing.actualMarginPercent),
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = NmeMonoFont, fontWeight = FontWeight.Bold),
                                color = when {
                                    pricing.isBelowCost -> DangerCrimson
                                    pricing.isBelowTargetMargin -> AmberAlert
                                    else -> ProfitPine
                                }
                            )
                        }
                    }
                }

                if (pricing.validationError != null) {
                    Surface(color = DangerCrimsonContainer, shape = MaterialTheme.shapes.small) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = DangerCrimson)
                            Spacer(Modifier.width(8.dp))
                            Text(pricing.validationError, color = DangerCrimson, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                    }
                } else if (pricing.isBelowCost) {
                    Surface(color = DangerCrimsonContainer, shape = MaterialTheme.shapes.small) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = DangerCrimson)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "BELOW COST SALE: Selling price is below purchase cost!",
                                color = DangerCrimson,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else if (pricing.isBelowTargetMargin) {
                    Surface(color = AmberAlertContainer, shape = MaterialTheme.shapes.small) {
                        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = AmberAlert)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Below target margin (${pricing.targetOrExpectedMarginPercent}%). Override allowed.",
                                color = AmberAlert,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (isEditing && movements.isNotEmpty()) {
                NmeDialogSectionCard(title = "Recent Stock Movements") {
                    movements.take(8).forEachIndexed { idx, m ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${m.reason.replace("_", " ")} ${if (m.referenceCode.isNotBlank()) "• ${m.referenceCode}" else ""}", style = MaterialTheme.typography.labelLarge)
                                Text("${MoneyFormat.formatDateTime(m.timestampMillis)} • ${m.note}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${if (m.deltaQty > 0) "+" else ""}${m.deltaQty} → ${m.newQty}",
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = NmeMonoFont),
                                color = if (m.deltaQty >= 0) ProfitPine else DangerCrimson,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (idx < minOf(7, movements.lastIndex)) HorizontalDivider()
                    }
                }
            }

            if (isEditing && onDelete != null) {
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerCrimson),
                    border = BorderStroke(1.dp, DangerCrimson),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete Inventory Item", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    if (activeScanTarget != null) {
        val target = activeScanTarget!!
        SmartScannerDialog(
            initialMode = if (target == ItemScanTarget.BARCODE) ScannerMode.BARCODE else ScannerMode.OCR_NUMBER,
            targetFieldLabel = when (target) {
                ItemScanTarget.BARCODE -> "Barcode / SKU"
                ItemScanTarget.PART_NUMBER -> "Printed Part Number"
                ItemScanTarget.COST -> "Printed Wholesale Cost"
            },
            onResultConfirmed = { value, _ ->
                when (target) {
                    ItemScanTarget.BARCODE -> barcode = value
                    ItemScanTarget.PART_NUMBER -> partNumber = value
                    ItemScanTarget.COST -> {
                        val cleaned = value.replace("$", "").replace(",", "").trim()
                        costText = cleaned
                    }
                }
                activeScanTarget = null
            },
            onDismiss = { activeScanTarget = null }
        )
    }

    if (showDeleteConfirm && initialItem != null && onDelete != null) {
        ConfirmationDialog(
            title = "Delete Inventory Item?",
            message = "Delete \"${initialItem.name}\" from inventory? Past finalized invoices keep their cost and description snapshots.",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                showDeleteConfirm = false
                onDelete(initialItem)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}
