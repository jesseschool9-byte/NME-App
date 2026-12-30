package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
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
import coil.compose.AsyncImage
import com.example.data.db.InventoryItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.ReceiptLineDestination
import com.example.data.db.SupplierReceiptEntity
import com.example.data.db.SupplierReceiptLineEntity
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.domain.PricingEngine
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import com.example.ui.ShopViewModel
import com.example.ui.components.NmeDialogSectionCard
import com.example.ui.components.NmeDialogTone
import com.example.ui.components.NmeModalDialog
import com.example.ui.components.SectionCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.AmberAlertContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DangerCrimsonContainer
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.ProfitPineContainer
import java.io.File

private data class EditableReceiptLine(
    val uid: Long,
    val partSku: String = "",
    val description: String = "",
    val qtyText: String = "1",
    val unitCostText: String = "0.00",
    val destination: ReceiptLineDestination = ReceiptLineDestination.STOCK,
    val stockQtyText: String = "1",
    val targetInvoiceId: Long? = null,
    val matchedItemId: Long? = null,
    val overrideRetailText: String = "",
    val isUncertain: Boolean = false,
    val rawOcr: String = ""
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SupplierReceiptWorkflowDialog(
    viewModel: ShopViewModel,
    settings: ShopSettings,
    inventory: List<InventoryItemEntity>,
    draftJobs: List<JobInvoiceEntity>,
    onDismiss: () -> Unit
) {
    var supplierName by remember { mutableStateOf("") }
    var receiptRef by remember { mutableStateOf("") }
    var reportedTotalText by remember { mutableStateOf("") }
    var freightText by remember { mutableStateOf("0.00") }
    var discountText by remember { mutableStateOf("0.00") }
    var notes by remember { mutableStateOf("") }
    var localFilePath by remember { mutableStateOf("") }
    var sourceFileName by remember { mutableStateOf("") }
    var hasImportedDocument by remember { mutableStateOf(false) }

    var nextLineUid by remember { mutableLongStateOf(2L) }
    val lines = remember {
        mutableStateListOf(
            EditableReceiptLine(uid = 1L, isUncertain = false)
        )
    }

    fun applyParsedDraft(
        sup: String,
        ref: String,
        totalCents: Long,
        freightCents: Long,
        discountCents: Long,
        path: String,
        fileName: String,
        parsedLines: List<SupplierReceiptLineEntity>
    ) {
        if (sup.isNotBlank()) supplierName = sup
        if (ref.isNotBlank()) receiptRef = ref
        if (totalCents > 0L) reportedTotalText = MoneyFormat.centsToPlainDecimal(totalCents)
        freightText = MoneyFormat.centsToPlainDecimal(freightCents)
        discountText = MoneyFormat.centsToPlainDecimal(discountCents)
        localFilePath = path
        sourceFileName = fileName
        hasImportedDocument = true

        lines.clear()
        parsedLines.forEach { pl ->
            val autoMatch = if (pl.partSku.isNotBlank()) {
                inventory.firstOrNull {
                    it.barcode == pl.partSku || it.partNumber.equals(pl.partSku, ignoreCase = true)
                }?.id
            } else null
            lines.add(
                EditableReceiptLine(
                    uid = nextLineUid++,
                    partSku = pl.partSku,
                    description = pl.description,
                    qtyText = pl.quantity.toString(),
                    unitCostText = MoneyFormat.centsToPlainDecimal(pl.unitCostCents),
                    destination = ReceiptLineDestination.STOCK,
                    stockQtyText = pl.quantity.toString(),
                    matchedItemId = autoMatch,
                    isUncertain = pl.isUncertain,
                    rawOcr = pl.rawOcrText
                )
            )
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.scanReceiptUri(uri, "supplier_receipt.jpg") { parsed ->
                applyParsedDraft(
                    parsed.supplierName,
                    parsed.receiptReference,
                    parsed.reportedTotalCents,
                    parsed.freightCents,
                    parsed.discountCents,
                    parsed.localFilePath,
                    parsed.sourceFileName,
                    parsed.lines
                )
            }
        }
    }

    val pdfOrImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.scanReceiptUri(uri, uri.lastPathSegment ?: "receipt.pdf") { parsed ->
                applyParsedDraft(
                    parsed.supplierName,
                    parsed.receiptReference,
                    parsed.reportedTotalCents,
                    parsed.freightCents,
                    parsed.discountCents,
                    parsed.localFilePath,
                    parsed.sourceFileName,
                    parsed.lines
                )
            }
        }
    }

    // Live line reconciliation
    val linesSubtotalCents = lines.sumOf { line ->
        val q = line.qtyText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val c = MoneyFormat.parseDollarsToCents(line.unitCostText) ?: 0L
        q * c
    }
    val freightCents = MoneyFormat.parseDollarsToCents(freightText) ?: 0L
    val discountCents = MoneyFormat.parseDollarsToCents(discountText) ?: 0L
    val computedTotalCents = linesSubtotalCents + freightCents - discountCents
    val reportedTotalCents = MoneyFormat.parseDollarsToCents(reportedTotalText) ?: 0L
    val discrepancyCents = if (reportedTotalCents > 0L) computedTotalCents - reportedTotalCents else 0L

    NmeModalDialog(
        title = "Supplier Receipt",
        subtitle = "Scan or enter supplier invoice lines",
        fillHeightFraction = 0.92f,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = {
                    val entityLines = lines.filter { it.description.isNotBlank() || it.partSku.isNotBlank() }.map { l ->
                        val qty = l.qtyText.toIntOrNull()?.coerceAtLeast(1) ?: 1
                        val stockQty = when (l.destination) {
                            ReceiptLineDestination.STOCK -> qty
                            ReceiptLineDestination.DIRECT_TO_JOB -> 0
                            ReceiptLineDestination.SPLIT -> (l.stockQtyText.toIntOrNull() ?: 0).coerceIn(0, qty)
                        }
                        SupplierReceiptLineEntity(
                            receiptId = 0L,
                            rawOcrText = l.rawOcr,
                            partSku = l.partSku.trim(),
                            description = l.description.trim(),
                            quantity = qty,
                            unitCostCents = maxOf(0L, MoneyFormat.parseDollarsToCents(l.unitCostText) ?: 0L),
                            destination = l.destination.name,
                            stockQty = stockQty,
                            jobQty = (qty - stockQty).coerceAtLeast(0),
                            targetInvoiceId = l.targetInvoiceId,
                            matchedInventoryItemId = l.matchedItemId,
                            overrideRetailCents = l.overrideRetailText.takeIf { it.isNotBlank() }
                                ?.let { MoneyFormat.parseDollarsToCents(it) },
                            isUncertain = l.isUncertain
                        )
                    }
                    val receipt = SupplierReceiptEntity(
                        supplierName = supplierName.trim(),
                        receiptDateMillis = System.currentTimeMillis(),
                        receiptReference = receiptRef.trim(),
                        imageLocalPath = localFilePath,
                        sourceFileName = sourceFileName,
                        subtotalCents = linesSubtotalCents,
                        freightCents = maxOf(0L, freightCents),
                        discountCents = maxOf(0L, discountCents),
                        receiptReportedTotalCents = if (reportedTotalCents > 0L) reportedTotalCents else computedTotalCents,
                        notes = notes.trim()
                    )
                    viewModel.postSupplierReceipt(receipt, entityLines) {
                        onDismiss()
                    }
                },
                enabled = supplierName.isNotBlank() && lines.any { it.description.isNotBlank() || it.partSku.isNotBlank() },
                modifier = Modifier
                    .weight(1.3f)
                    .testTag("supplier_receipt_post_button")
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Confirm & Post", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
                // Step 1: On-Device Receipt Import (Photo Picker or PDF)
                SectionCard(
                    title = "1. Attach & Scan Receipt (On-Device OCR)",
                    subtitle = "100% private on-device scanning — original image/PDF is retained locally"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("receipt_pick_photo_button")
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Photo", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                pdfOrImageLauncher.launch(arrayOf("application/pdf", "image/*"))
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("receipt_pick_pdf_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Upload PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (hasImportedDocument && localFilePath.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!localFilePath.endsWith(".pdf", ignoreCase = true)) {
                                    AsyncImage(
                                        model = File(localFilePath),
                                        contentDescription = "Retained supplier receipt image",
                                        modifier = Modifier.size(56.dp)
                                    )
                                } else {
                                    Icon(Icons.Filled.Description, contentDescription = "PDF receipt", modifier = Modifier.size(36.dp), tint = ForestGreen)
                                }
                                Column {
                                    Text("Retained Locally: $sourceFileName", style = MaterialTheme.typography.titleSmall)
                                    Text("Review every OCR line below before posting.", style = MaterialTheme.typography.bodySmall, color = AmberAlert)
                                }
                            }
                        }
                    }
                }

                // Step 2: Receipt Header & Freight / Discount Allocation
                SectionCard(
                    title = "2. Supplier Details & Landed Cost",
                    subtitle = "Freight & discounts allocate proportionally into landed unit cost"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = supplierName,
                            onValueChange = { supplierName = it },
                            label = { Text("Supplier Name *") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("receipt_supplier_name_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = receiptRef,
                                onValueChange = { receiptRef = it },
                                label = { Text("Receipt / Invoice #") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = reportedTotalText,
                                onValueChange = { reportedTotalText = it },
                                label = { Text("Receipt Total ($)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = freightText,
                                onValueChange = { freightText = it },
                                label = { Text("Freight ($)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = discountText,
                                onValueChange = { discountText = it },
                                label = { Text("Discount ($)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            label = { Text("Notes") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Reconciliation Check
                        val reconciled = reportedTotalCents == 0L || discrepancyCents == 0L
                        Surface(
                            color = if (reconciled) ProfitPineContainer else AmberAlertContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (reconciled) {
                                        "Computed Net Total: ${MoneyFormat.centsToDollars(computedTotalCents)}"
                                    } else {
                                        "Mismatch: Lines+Adj ${MoneyFormat.centsToDollars(computedTotalCents)} vs Receipt ${MoneyFormat.centsToDollars(reportedTotalCents)} (${MoneyFormat.centsToSignedDollars(discrepancyCents)})"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (reconciled) ProfitPine else AmberAlert
                                )
                            }
                        }
                    }
                }

                // Step 3: Line-by-Line Review, Split & Pricing
                SectionCard(
                    title = "3. Review & Route Lines (${lines.size})",
                    subtitle = "Choose Stock Purchase, Direct to Job, or Split; verify calculated retail price"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        lines.forEachIndexed { index, line ->
                            val costCents = MoneyFormat.parseDollarsToCents(line.unitCostText) ?: 0L
                            val pricing = PricingEngine.evaluate(
                                costCents = costCents,
                                mode = settings.pricingMode,
                                targetMarginBps = settings.defaultTargetMarginBps,
                                tiers = settings.markupTiers,
                                rounding = settings.roundingStrategy
                            )
                            var showJobMenu by remember { mutableStateOf(false) }
                            var showMatchMenu by remember { mutableStateOf(false) }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(
                                    1.dp,
                                    if (line.isUncertain) AmberAlert else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("Line ${index + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            if (line.isUncertain) {
                                                StatusPill("Verify OCR", AmberAlertContainer, AmberAlert, Icons.Filled.Warning)
                                            }
                                        }
                                        if (lines.size > 1) {
                                            IconButton(onClick = { lines.removeAt(index) }) {
                                                Icon(Icons.Filled.Delete, contentDescription = "Delete receipt line", tint = DangerCrimson)
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = line.partSku,
                                            onValueChange = { lines[index] = line.copy(partSku = it, isUncertain = false) },
                                            label = { Text("Part / SKU") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = line.qtyText,
                                            onValueChange = { lines[index] = line.copy(qtyText = it.filter { c -> c.isDigit() }, isUncertain = false) },
                                            label = { Text("Qty") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier.weight(0.6f)
                                        )
                                        OutlinedTextField(
                                            value = line.unitCostText,
                                            onValueChange = { lines[index] = line.copy(unitCostText = it, isUncertain = false) },
                                            label = { Text("Unit Cost") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(0.9f)
                                        )
                                    }

                                    OutlinedTextField(
                                        value = line.description,
                                        onValueChange = { lines[index] = line.copy(description = it, isUncertain = false) },
                                        label = { Text("Part Description *") },
                                        minLines = 1,
                                        maxLines = 4,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    // Destination Chips: Stock / Direct to Job / Split
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        ReceiptLineDestination.entries.forEach { dest ->
                                            FilterChip(
                                                selected = line.destination == dest,
                                                onClick = {
                                                    lines[index] = line.copy(
                                                        destination = dest,
                                                        targetInvoiceId = if (dest != ReceiptLineDestination.STOCK && line.targetInvoiceId == null) {
                                                            draftJobs.firstOrNull()?.id
                                                        } else line.targetInvoiceId
                                                    )
                                                },
                                                label = { Text(dest.label, maxLines = 1) }
                                            )
                                        }
                                    }

                                    if (line.destination == ReceiptLineDestination.SPLIT) {
                                        val totalQ = line.qtyText.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                        val stockQ = (line.stockQtyText.toIntOrNull() ?: 0).coerceIn(0, totalQ)
                                        val jobQ = (totalQ - stockQ).coerceAtLeast(0)
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedTextField(
                                                value = line.stockQtyText,
                                                onValueChange = { lines[index] = line.copy(stockQtyText = it.filter { c -> c.isDigit() }) },
                                                label = { Text("To Stock Qty") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                "To Job Qty: $jobQ",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }

                                    if (line.destination != ReceiptLineDestination.STOCK) {
                                        val selectedJob = draftJobs.firstOrNull { it.id == line.targetInvoiceId }
                                        Column {
                                            OutlinedButton(
                                                onClick = { showJobMenu = true },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    if (selectedJob != null) {
                                                        "Job: ${selectedJob.jobNumber} (${selectedJob.customerName})"
                                                    } else if (draftJobs.isEmpty()) {
                                                        "No Open Draft Jobs Available"
                                                    } else {
                                                        "Select Target Repair Job"
                                                    }
                                                )
                                            }
                                            DropdownMenu(expanded = showJobMenu, onDismissRequest = { showJobMenu = false }) {
                                                draftJobs.forEach { job ->
                                                    DropdownMenuItem(
                                                        text = { Text("${job.jobNumber} • ${job.customerName} (${job.equipmentMakeModel})") },
                                                        onClick = {
                                                            lines[index] = line.copy(targetInvoiceId = job.id)
                                                            showJobMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (line.destination != ReceiptLineDestination.DIRECT_TO_JOB) {
                                        val matched = inventory.firstOrNull { it.id == line.matchedItemId }
                                        Column {
                                            OutlinedButton(
                                                onClick = { showMatchMenu = true },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    if (matched != null) "Match Existing: ${matched.name}"
                                                    else "Create New Inventory Part (Tap to Match Existing)"
                                                )
                                            }
                                            DropdownMenu(expanded = showMatchMenu, onDismissRequest = { showMatchMenu = false }) {
                                                DropdownMenuItem(
                                                    text = { Text("+ Create New Inventory Item") },
                                                    onClick = {
                                                        lines[index] = line.copy(matchedItemId = null)
                                                        showMatchMenu = false
                                                    }
                                                )
                                                inventory.take(15).forEach { invItem ->
                                                    DropdownMenuItem(
                                                        text = { Text("${invItem.name} (${invItem.partNumber.ifBlank { invItem.barcode }})") },
                                                        onClick = {
                                                            lines[index] = line.copy(
                                                                matchedItemId = invItem.id,
                                                                description = line.description.ifBlank { invItem.name }
                                                            )
                                                            showMatchMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Pricing Preview & Retail Override
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Calculated Retail", style = MaterialTheme.typography.labelSmall)
                                            Text(
                                                MoneyFormat.centsToDollars(pricing.recommendedPriceCents),
                                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = NmeMonoFont, fontWeight = FontWeight.Bold),
                                                color = ForestGreen
                                            )
                                        }
                                        OutlinedTextField(
                                            value = line.overrideRetailText,
                                            onValueChange = { lines[index] = line.copy(overrideRetailText = it) },
                                            label = { Text("Retail Override ($)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1.3f)
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                lines.add(EditableReceiptLine(uid = nextLineUid++))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("receipt_add_line_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Receipt Line")
                        }
                    }
                }
        }
    }
}

@Composable
fun SupplierReturnDialog(
    receipt: SupplierReceiptEntity,
    receiptLines: List<SupplierReceiptLineEntity>,
    onSubmit: (inventoryItemId: Long?, returnQty: Int, creditCents: Long, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val firstStockLine = receiptLines.firstOrNull { it.matchedInventoryItemId != null }
    var selectedLine by remember { mutableStateOf(firstStockLine) }
    var qtyText by remember { mutableStateOf("1") }
    var creditText by remember {
        mutableStateOf(MoneyFormat.centsToPlainDecimal(firstStockLine?.unitCostCents ?: 0L))
    }
    var note by remember { mutableStateOf("") }

    NmeModalDialog(
        title = "Supplier Return",
        subtitle = "${receipt.supplierName} • ${receipt.receiptReference.ifBlank { "SR-${receipt.id}" }}",
        tone = NmeDialogTone.DESTRUCTIVE,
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
                    val qty = qtyText.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    val credit = MoneyFormat.parseDollarsToCents(creditText) ?: 0L
                    onSubmit(selectedLine?.matchedInventoryItemId, qty, credit, note)
                },
                colors = ButtonDefaults.buttonColors(containerColor = DangerCrimson, contentColor = Color.White),
                modifier = Modifier.weight(1.3f)
            ) {
                Text("Record Return", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (receiptLines.isNotEmpty()) {
                NmeDialogSectionCard(title = "Returned Line") {
                    receiptLines.take(5).forEach { rl ->
                        val isSelected = selectedLine?.id == rl.id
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
                                    selectedLine = rl
                                    creditText = MoneyFormat.centsToPlainDecimal(rl.unitCostCents)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = rl.description.ifBlank { rl.partSku.ifBlank { "Receipt Line" } },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = MoneyFormat.centsToDollars(rl.unitCostCents),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = NmeMonoFont),
                                    color = if (isSelected) DangerCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            NmeDialogSectionCard(title = "Credit Details") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                        label = { Text("Return Qty", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = creditText,
                        onValueChange = { creditText = it },
                        label = { Text("Credit Total ($)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Credit Memo / Reason", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
