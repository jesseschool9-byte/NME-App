package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.resolvedEquipmentUnits
import com.example.data.io.EquipmentTagFormat
import com.example.data.io.EquipmentTagQrGenerator
import com.example.domain.MoneyFormat
import com.example.ui.components.NmeModalDialog
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine

/**
 * Streamlined large-print preview & print dialog for DYMO LabelWriter 450 2¼" × 4" equipment QR tags.
 * Supports multi-equipment invoices with per-unit saved alert banners and flexible selection to print
 * one tag, any subset of tags, or all tags on the invoice.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EquipmentTagDialog(
    invoice: JobInvoiceEntity,
    initialUnitIndex: Int = 0,
    initialSelectedIndices: List<Int>? = null,
    onPrintTagsDirectly: (format: EquipmentTagFormat, unitIndices: List<Int>) -> Unit,
    onPreviewTagPdf: (format: EquipmentTagFormat, unitIndices: List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    val equipmentUnits = remember(
        invoice.equipmentItemsJson,
        invoice.equipmentMakeModel,
        invoice.serialNumber,
        invoice.requestedWork
    ) {
        invoice.resolvedEquipmentUnits()
    }
    val totalUnits = equipmentUnits.size.coerceAtLeast(1)

    var previewUnitIndex by remember(invoice.id, initialUnitIndex, totalUnits) {
        mutableIntStateOf(initialUnitIndex.coerceIn(0, equipmentUnits.lastIndex))
    }
    var selectedIndices by remember(invoice.id, initialUnitIndex, initialSelectedIndices, totalUnits) {
        val seed = (initialSelectedIndices ?: listOf(initialUnitIndex))
            .filter { it in 0 until totalUnits }
            .toSet()
            .ifEmpty { setOf(initialUnitIndex.coerceIn(0, equipmentUnits.lastIndex)) }
        mutableStateOf(seed)
    }
    var selectedFormat by remember { mutableStateOf(EquipmentTagFormat.DYMO_2_25X4) }
    var showOtherFormats by remember { mutableStateOf(false) }

    val safePreviewIdx = previewUnitIndex.coerceIn(0, equipmentUnits.lastIndex)
    val previewUnit = equipmentUnits[safePreviewIdx]
    val previewUnitNumber = safePreviewIdx + 1
    val selectedIndicesSorted = remember(selectedIndices, totalUnits) {
        selectedIndices.filter { it in 0 until totalUnits }.sorted()
    }

    val qrPayload = remember(invoice.id, invoice.invoiceNumber, invoice.jobNumber, previewUnitNumber, totalUnits) {
        EquipmentTagQrGenerator.buildTagPayload(invoice, previewUnitNumber, totalUnits)
    }
    val qrBitmap = remember(qrPayload) {
        EquipmentTagQrGenerator.generateQrBitmap(qrPayload, 440)
    }
    DisposableEffect(qrBitmap) {
        onDispose {
            if (!qrBitmap.isRecycled) qrBitmap.recycle()
        }
    }

    val primaryPrintLabel = when {
        totalUnits == 1 -> "Print Tag"
        selectedIndicesSorted.isEmpty() -> "Select a Tag"
        selectedIndicesSorted.size == totalUnits -> "Print All $totalUnits Tags"
        selectedIndicesSorted.size == 1 -> "Print Tag #${selectedIndicesSorted.first() + 1}"
        else -> "Print ${selectedIndicesSorted.size} Tags"
    }

    val previewPdfLabel = when {
        totalUnits == 1 -> "Preview / Save PDF"
        selectedIndicesSorted.isEmpty() -> "Select at Least 1 Tag for PDF"
        selectedIndicesSorted.size == totalUnits -> "Preview / Save All $totalUnits Tags PDF"
        selectedIndicesSorted.size == 1 -> "Preview / Save Tag #${selectedIndicesSorted.first() + 1} PDF"
        else -> "Preview / Save ${selectedIndicesSorted.size} Selected Tags PDF"
    }

    NmeModalDialog(
        title = if (totalUnits > 1) "Equipment QR Tags ($totalUnits)" else "Equipment QR Tag",
        subtitle = invoice.customerName.ifBlank { "Walk-In Customer" },
        headerIcon = Icons.Filled.QrCode2,
        fillHeightFraction = 0.90f,
        onDismiss = onDismiss,
        footer = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            ) {
                Text("Close", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = { onPrintTagsDirectly(selectedFormat, selectedIndicesSorted) },
                enabled = selectedIndicesSorted.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ForestGreen,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .weight(1.5f)
                    .testTag("generate_equipment_tag_pdf_button")
            ) {
                Icon(Icons.Filled.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(primaryPrintLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
                // Multi-equipment checklist: check one, some, or all tags to print; tap row to preview
                if (totalUnits > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Tags to Print (${selectedIndicesSorted.size} of $totalUnits)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = ForestGreen,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = { selectedIndices = (0 until totalUnits).toSet() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("select_all_tags_button")
                                ) {
                                    Text("All", fontWeight = FontWeight.SemiBold)
                                }
                                TextButton(
                                    onClick = { selectedIndices = setOf(safePreviewIdx) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("select_only_preview_tag_button")
                                ) {
                                    Text("Only #$previewUnitNumber", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            equipmentUnits.forEachIndexed { idx, unit ->
                                val unitNum = idx + 1
                                val isChecked = idx in selectedIndices
                                val isPreviewed = idx == safePreviewIdx
                                Surface(
                                    color = if (isPreviewed) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(
                                        width = if (isPreviewed) 1.5.dp else 1.dp,
                                        color = if (isPreviewed) ForestGreen else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { previewUnitIndex = idx }
                                        .testTag("select_tag_unit_row_$unitNum")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(end = 10.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { checked ->
                                                selectedIndices = if (checked) {
                                                    selectedIndices + idx
                                                } else {
                                                    selectedIndices - idx
                                                }
                                                if (checked) {
                                                    previewUnitIndex = idx
                                                }
                                            },
                                            modifier = Modifier.testTag("select_tag_unit_checkbox_$unitNum")
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "#$unitNum of $totalUnits • ${unit.makeModel.ifBlank { "Equipment #$unitNum" }}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (unit.isCompleted || unit.tagAlertBanner.isNotBlank()) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    if (unit.isCompleted) {
                                                        Surface(
                                                            color = ProfitPine,
                                                            shape = RoundedCornerShape(4.dp),
                                                            modifier = Modifier.testTag("tag_unit_completed_badge_$unitNum")
                                                        ) {
                                                            Text(
                                                                text = "COMPLETED",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color.White,
                                                                maxLines = 1,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                    }
                                                    if (unit.tagAlertBanner.isNotBlank()) {
                                                        Surface(
                                                            color = Color.Black,
                                                            shape = RoundedCornerShape(4.dp)
                                                        ) {
                                                            Text(
                                                                text = unit.tagAlertBanner.trim().uppercase(),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color.White,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (isPreviewed) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Preview",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = ForestGreen
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // High-contrast large-print monochrome badge preview matching the physical DYMO 2¼" x 4" print
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(2.dp, Color.Black),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("equipment_tag_preview_card")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = invoice.customerName.ifBlank { "Walk-In Customer" },
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = Color.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                color = Color.Black,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "UNIT $previewUnitNumber OF $totalUnits",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        if (invoice.customerPhone.isNotBlank()) {
                            Text(
                                text = invoice.customerPhone.trim(),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val effectivePreviewBanner = EquipmentTagQrGenerator.resolveEffectiveTagBanner(previewUnit)
                        if (effectivePreviewBanner.isNotBlank()) {
                            Surface(
                                color = Color.Black,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("equipment_tag_preview_banner")
                            ) {
                                Text(
                                    text = effectivePreviewBanner.uppercase(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        HorizontalDivider(thickness = 2.dp, color = Color.Black)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = previewUnit.makeModel.ifBlank { "Equipment #$previewUnitNumber" } +
                                        if (previewUnit.serialNumber.isNotBlank()) " (S/N ${previewUnit.serialNumber})" else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(4.dp),
                                    border = BorderStroke(1.5.dp, Color.Black),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = if (totalUnits > 1) {
                                                "WORK (UNIT $previewUnitNumber OF $totalUnits):"
                                            } else {
                                                "WORK TO BE DONE:"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.Black
                                        )
                                        HorizontalDivider(thickness = 1.dp, color = Color.Black)
                                        Text(
                                            text = previewUnit.workToBeDone.ifBlank { "Blank write-in lines will print on tag." },
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.Black,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Surface(
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color.Black),
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier.size(76.dp)
                                ) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = "Scannable QR code for ${invoice.invoiceNumber} unit $previewUnitNumber of $totalUnits",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(76.dp)
                                            .background(Color.White)
                                            .padding(3.dp)
                                    )
                                }
                                Text(
                                    text = "SCAN TAG",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black
                                )
                                Surface(
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color.Black),
                                    shape = RoundedCornerShape(3.dp)
                                ) {
                                    Text(
                                        text = if (totalUnits > 1) "$totalUnits TOTAL" else "1 EQUIP",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Black,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                                Text(
                                    text = MoneyFormat.formatDateShort(invoice.createdAtMillis),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black
                                )
                            }
                        }
                    }
                }

                // Clear, concise DYMO 450 tip so users know the exact stock size & auto-fill behavior
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = ForestGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (selectedFormat == EquipmentTagFormat.DYMO_2_25X4) {
                                "DYMO 450 (2¼×4\"): Large-print bold layout — pick 61.8 × 102.8 mm if prompted; auto-rotates to fill the badge and clears the lanyard slot."
                            } else {
                                selectedFormat.subtitle
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Tucked-away alternate printer size selector (keeps DYMO 2¼x4 clean by default)
                TextButton(
                    onClick = { showOtherFormats = !showOtherFormats },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("toggle_other_tag_formats_button")
                ) {
                    Text(
                        text = "Label Size: ${selectedFormat.label}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ForestGreen
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (showOtherFormats) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (showOtherFormats) "Hide other label sizes" else "Show other label sizes",
                        tint = ForestGreen,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = showOtherFormats) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        EquipmentTagFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                label = { Text(fmt.label, maxLines = 1) },
                                modifier = Modifier.testTag("tag_format_${fmt.name.lowercase()}")
                            )
                        }
                    }
                }

                // Secondary quick action to preview/save PDF for the selected tags
                OutlinedButton(
                    onClick = { onPreviewTagPdf(selectedFormat, selectedIndicesSorted) },
                    enabled = selectedIndicesSorted.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preview_equipment_tag_pdf_button")
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(previewPdfLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
        }
    }
}
