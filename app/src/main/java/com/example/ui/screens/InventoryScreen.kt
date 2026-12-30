package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.Text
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
import com.example.data.db.InventoryItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.StockMovementEntity
import com.example.data.db.SupplierReceiptEntity
import com.example.data.db.SupplierReceiptLineEntity
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.domain.PricingEngine
import com.example.ui.ShopViewModel
import com.example.ui.components.EmptyShopState
import com.example.ui.components.MetricTile
import com.example.ui.components.ScannerMode
import com.example.ui.components.SmartScannerDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.AmberAlertContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DangerCrimsonContainer
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.ProfitPineContainer

private enum class InventoryFilter(val label: String) {
    ALL("All Stock"),
    LOW_STOCK("Low Stock"),
    BELOW_MARGIN("Below Margin"),
    RECEIPTS("Supplier Receipts")
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun InventoryScreen(
    viewModel: ShopViewModel,
    settings: ShopSettings,
    inventory: List<InventoryItemEntity>,
    stockMovements: List<StockMovementEntity>,
    invoices: List<JobInvoiceEntity>,
    supplierReceipts: List<SupplierReceiptEntity>,
    supplierReceiptLines: List<SupplierReceiptLineEntity>,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(InventoryFilter.ALL) }
    var showScanner by remember { mutableStateOf(false) }
    var showSupplierReceiptModal by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var showNewItemEditor by remember { mutableStateOf(false) }
    var prefilledNewBarcode by remember { mutableStateOf("") }
    var receiptForReturn by remember { mutableStateOf<SupplierReceiptEntity?>(null) }

    val evaluatedItems = remember(inventory, settings) {
        inventory.map { item ->
            val pricing = PricingEngine.evaluate(
                costCents = item.purchaseCostCents,
                mode = settings.pricingMode,
                targetMarginBps = item.targetMarginOverrideBps ?: settings.defaultTargetMarginBps,
                tiers = settings.markupTiers,
                rounding = settings.roundingStrategy,
                actualSellingPriceOverrideCents = item.actualSellingPriceCents
            )
            item to pricing
        }
    }

    val lowStockCount = remember(inventory) { inventory.count { it.quantityOnHand <= it.minStockAlert } }
    val belowMarginCount = remember(evaluatedItems) { evaluatedItems.count { (_, p) -> p.isBelowTargetMargin } }
    val totalInventoryValueCents = remember(inventory) {
        inventory.sumOf { it.purchaseCostCents * it.quantityOnHand }
    }

    val filteredItems = remember(evaluatedItems, searchQuery, activeFilter) {
        val q = searchQuery.trim().lowercase()
        evaluatedItems.filter { (item, pricing) ->
            val matchesFilter = when (activeFilter) {
                InventoryFilter.ALL -> true
                InventoryFilter.LOW_STOCK -> item.quantityOnHand <= item.minStockAlert
                InventoryFilter.BELOW_MARGIN -> pricing.isBelowTargetMargin
                InventoryFilter.RECEIPTS -> false
            }
            val matchesQuery = q.isEmpty() ||
                item.name.lowercase().contains(q) ||
                item.barcode.lowercase().contains(q) ||
                item.partNumber.lowercase().contains(q) ||
                item.binLocation.lowercase().contains(q) ||
                item.vendor.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 88.dp)
        ) {
            // Darker upper overview panel that scrolls smoothly off the top of the screen
            item(key = "inventory_header_overview") {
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
                        // Header + Primary Camera-First Actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Inventory & Pricing",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    "Mode: ${settings.pricingMode.label} • ${settings.roundingStrategy.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { showScanner = true },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.testTag("inventory_scan_button")
                            ) {
                                Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan", maxLines = 1, softWrap = false)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showSupplierReceiptModal = true },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("inventory_supplier_receipt_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Receipt OCR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = {
                                    prefilledNewBarcode = ""
                                    editingItem = null
                                    showNewItemEditor = true
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("inventory_add_item_button")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Part", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // KPI Summary Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricTile(
                                label = "Stock Value",
                                value = MoneyFormat.centsToDollars(totalInventoryValueCents),
                                subtitle = "${inventory.size} SKUs",
                                accentColor = ForestGreen,
                                modifier = Modifier.weight(1.2f)
                            )
                            MetricTile(
                                label = "Low Stock",
                                value = lowStockCount.toString(),
                                subtitle = "$belowMarginCount below margin",
                                accentColor = if (lowStockCount > 0) AmberAlert else ProfitPine,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Darker sticky search & category bar pinned cleanly above scrolling inventory cards
            stickyHeader(key = "inventory_search_and_filters") {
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
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        text = "Search parts, barcode, or bin...",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { searchQuery = "" }) {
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
                                    .testTag("inventory_search_input")
                            )

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(InventoryFilter.entries) { filter ->
                                    val badge = when (filter) {
                                        InventoryFilter.LOW_STOCK -> if (lowStockCount > 0) " ($lowStockCount)" else ""
                                        InventoryFilter.BELOW_MARGIN -> if (belowMarginCount > 0) " ($belowMarginCount)" else ""
                                        InventoryFilter.RECEIPTS -> " (${supplierReceipts.size})"
                                        else -> ""
                                    }
                                    val isSelectedFilter = activeFilter == filter
                                    FilterChip(
                                        selected = isSelectedFilter,
                                        onClick = { activeFilter = filter },
                                        label = { Text("${filter.label}$badge", maxLines = 1) },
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

            if (activeFilter == InventoryFilter.RECEIPTS) {
                if (supplierReceipts.isEmpty()) {
                    item(key = "inventory_receipts_empty") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            EmptyShopState(
                                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                                title = "No supplier receipts yet",
                                message = "Scan or upload a supplier receipt to add stock or route parts directly to a repair job.",
                                actionLabel = "Scan Supplier Receipt",
                                onAction = { showSupplierReceiptModal = true }
                            )
                        }
                    }
                } else {
                    items(supplierReceipts, key = { "receipt_${it.id}" }) { receipt ->
                        val recLines = supplierReceiptLines.filter { it.receiptId == receipt.id }
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                                .fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        receipt.supplierName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(
                                        text = receipt.status.replace("_", " "),
                                        containerColor = if (receipt.status == "POSTED") ProfitPineContainer else AmberAlertContainer,
                                        contentColor = if (receipt.status == "POSTED") ProfitPine else AmberAlert
                                    )
                                }
                                Text(
                                    "Ref: ${receipt.receiptReference.ifBlank { "SR-${receipt.id}" }} • ${MoneyFormat.formatDate(receipt.receiptDateMillis)} • ${recLines.size} line(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "Subtotal ${MoneyFormat.centsToDollars(receipt.subtotalCents)} • Freight ${MoneyFormat.centsToDollars(receipt.freightCents)} • Total ${MoneyFormat.centsToDollars(receipt.receiptReportedTotalCents)}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = NmeMonoFont),
                                    color = ForestGreen
                                )
                                if (receipt.notes.isNotBlank()) {
                                    Text(receipt.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                OutlinedButton(
                                    onClick = { receiptForReturn = receipt }
                                ) {
                                    Text("Record Supplier Return / Credit")
                                }
                            }
                        }
                    }
                }
            } else if (filteredItems.isEmpty()) {
                item(key = "inventory_parts_empty") {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        EmptyShopState(
                            icon = Icons.Filled.Inventory2,
                            title = "No matching parts",
                            message = "Scan a barcode or tap Add Part to build your shop inventory.",
                            actionLabel = "Add Part",
                            onAction = {
                                prefilledNewBarcode = ""
                                editingItem = null
                                showNewItemEditor = true
                            }
                        )
                    }
                }
            } else {
                items(filteredItems, key = { "part_${it.first.id}" }) { (item, pricing) ->
                    val isLow = item.quantityOnHand <= item.minStockAlert
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(
                            1.dp,
                            when {
                                pricing.isBelowCost -> DangerCrimson
                                isLow -> AmberAlert.copy(alpha = 0.7f)
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                            }
                        ),
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                            .fillMaxWidth()
                            .testTag("inventory_card_${item.id}")
                            .clickable {
                                editingItem = item
                                showNewItemEditor = true
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = buildString {
                                            if (item.partNumber.isNotBlank()) append("Part: ${item.partNumber}")
                                            if (item.barcode.isNotBlank()) {
                                                if (isNotEmpty()) append(" • ")
                                                append("UPC: ${item.barcode}")
                                            }
                                            if (item.binLocation.isNotBlank()) {
                                                if (isNotEmpty()) append(" • ")
                                                append("Bin ${item.binLocation}")
                                            }
                                        }.ifBlank { "Tap to add part # or bin location" },
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = MoneyFormat.centsToDollars(item.actualSellingPriceCents),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = NmeMonoFont,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = ForestGreen,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = "Cost ${MoneyFormat.centsToDollars(item.purchaseCostCents)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            // Status Pills + Quick +/- Stock Stepper (48.dp touch targets!)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (isLow) {
                                        StatusPill("LOW STOCK", AmberAlertContainer, AmberAlert, Icons.Filled.Warning)
                                    }
                                    if (pricing.isBelowCost) {
                                        StatusPill("BELOW COST", DangerCrimsonContainer, DangerCrimson, Icons.Filled.Warning)
                                    } else if (pricing.isBelowTargetMargin) {
                                        StatusPill(
                                            "Margin ${MoneyFormat.formatPercent(pricing.actualMarginPercent)}",
                                            AmberAlertContainer,
                                            AmberAlert
                                        )
                                    } else {
                                        StatusPill(
                                            "Margin ${MoneyFormat.formatPercent(pricing.actualMarginPercent)}",
                                            ProfitPineContainer,
                                            ProfitPine
                                        )
                                    }
                                }

                                Spacer(Modifier.width(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { viewModel.adjustStock(item.id, -1) },
                                        enabled = item.quantityOnHand > 0,
                                        modifier = Modifier.testTag("stock_minus_${item.id}")
                                    ) {
                                        Icon(Icons.Filled.Remove, contentDescription = "Decrease stock by 1")
                                    }
                                    Text(
                                        text = "${item.quantityOnHand}",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = NmeMonoFont,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = if (isLow) AmberAlert else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    IconButton(
                                        onClick = { viewModel.adjustStock(item.id, +1) },
                                        modifier = Modifier.testTag("stock_plus_${item.id}")
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = "Increase stock by 1")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                prefilledNewBarcode = ""
                editingItem = null
                showNewItemEditor = true
            },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Add Part", fontWeight = FontWeight.SemiBold) },
            containerColor = ForestGreen,
            contentColor = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("inventory_quick_add_fab")
        )
    }

    if (showScanner) {
        SmartScannerDialog(
            initialMode = ScannerMode.BARCODE,
            targetFieldLabel = "Barcode / SKU or Part #",
            onResultConfirmed = { scannedValue, _ ->
                showScanner = false
                val match = inventory.firstOrNull {
                    it.barcode == scannedValue || it.partNumber.equals(scannedValue, ignoreCase = true)
                }
                if (match != null) {
                    editingItem = match
                    prefilledNewBarcode = ""
                    showNewItemEditor = true
                    viewModel.emitMessage("Opened existing item: ${match.name}")
                } else {
                    editingItem = null
                    prefilledNewBarcode = scannedValue
                    showNewItemEditor = true
                    viewModel.emitMessage("New code \"$scannedValue\" — prefilled new inventory item.")
                }
            },
            onDismiss = { showScanner = false }
        )
    }

    if (showNewItemEditor) {
        val currentMovements = editingItem?.let { item ->
            stockMovements.filter { it.itemId == item.id }
        }.orEmpty()
        InventoryItemEditorDialog(
            initialItem = editingItem,
            prefilledBarcode = prefilledNewBarcode,
            settings = settings,
            movements = currentMovements,
            onSave = { item ->
                viewModel.saveInventoryItem(item) {
                    showNewItemEditor = false
                    editingItem = null
                }
            },
            onDelete = if (editingItem != null) {
                { item ->
                    viewModel.deleteInventoryItem(item)
                    showNewItemEditor = false
                    editingItem = null
                }
            } else null,
            onDismiss = {
                showNewItemEditor = false
                editingItem = null
            }
        )
    }

    if (showSupplierReceiptModal) {
        SupplierReceiptWorkflowDialog(
            viewModel = viewModel,
            settings = settings,
            inventory = inventory,
            draftJobs = invoices.filter { it.invoiceState == "DRAFT" },
            onDismiss = { showSupplierReceiptModal = false }
        )
    }

    if (receiptForReturn != null) {
        val rec = receiptForReturn!!
        SupplierReturnDialog(
            receipt = rec,
            receiptLines = supplierReceiptLines.filter { it.receiptId == rec.id },
            onSubmit = { itemId, qty, creditCents, note ->
                viewModel.recordSupplierReturn(rec.id, itemId, qty, creditCents, note)
                receiptForReturn = null
            },
            onDismiss = { receiptForReturn = null }
        )
    }
}
