package com.example.data.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.example.R
import com.example.data.db.InvoiceEquipmentUnit
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.LineType
import com.example.data.db.PaymentEntity
import com.example.data.db.isNoChargeInvoice
import com.example.data.db.resolvedEquipmentUnits
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.domain.PnlSummary
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Generates clean, print-ready US Letter (8.5 x 11 in = 612 x 792 pt) PDFs
 * featuring the original North Main Equipment logo.
 *
 * SECURITY / PRIVACY INVARIANT:
 * Customer-facing invoices and receipts NEVER render wholesale cost, target margin,
 * markup %, internal notes, or profit.
 */
/**
 * Separates non-labor line items (parts, shop supplies, fees, adjustments) from labor charges
 * so invoices display Subtotal (parts & fees) -> Tax -> Labor -> Invoice Total cleanly
 * without confusing customers into thinking labor is taxed or bundled into the parts subtotal.
 */
data class InvoiceDisplayBreakdown(
    val itemLines: List<InvoiceLineItemEntity>,
    val laborLines: List<InvoiceLineItemEntity>,
    val itemsSubtotalCents: Long,
    val taxCents: Long,
    val laborTotalCents: Long,
    val totalCents: Long
)

object PdfInvoiceGenerator {

    private const val PAGE_WIDTH = 612  // 8.5 in at 72 dpi
    private const val PAGE_HEIGHT = 792 // 11.0 in at 72 dpi
    private const val MARGIN = 40f

    private const val FOREST_COLOR = 0xFF263F30.toInt()   // #263F30
    private const val BROWN_COLOR = 0xFF674831.toInt()    // #674831
    private const val CREAM_BG = 0xFFF5EFDF.toInt()       // #F5EFDF
    private const val CHARCOAL = 0xFF292929.toInt()       // #292929
    private const val MUTED_INK = 0xFF5F5C55.toInt()
    private const val LINE_RULE = 0xFFD2C7AE.toInt()

    private val forestColor = FOREST_COLOR
    private val brownColor = BROWN_COLOR
    private val creamBg = CREAM_BG
    private val charcoal = CHARCOAL
    private val mutedInk = MUTED_INK
    private val lineRule = LINE_RULE

    fun computeInvoiceDisplayBreakdown(
        invoice: JobInvoiceEntity,
        lines: List<InvoiceLineItemEntity>
    ): InvoiceDisplayBreakdown {
        val (laborLines, itemLines) = lines.partition { it.lineType == LineType.LABOR.name }
        val itemsSubtotal = if (lines.isEmpty()) {
            invoice.subtotalCents
        } else {
            itemLines.sumOf { it.unitPriceCents * it.quantity }
        }
        val laborTotal = laborLines.sumOf { it.unitPriceCents * it.quantity }
        return InvoiceDisplayBreakdown(
            itemLines = itemLines,
            laborLines = laborLines,
            itemsSubtotalCents = itemsSubtotal,
            taxCents = invoice.taxCents,
            laborTotalCents = laborTotal,
            totalCents = invoice.totalCents
        )
    }

    /**
     * Produces the exact customer-visible text fields rendered on US Letter PDFs.
     * Strictly excludes wholesale cost, target margin, markup %, internal notes, and profit.
     * Labor is excluded from line items and subtotal, and listed beneath Subtotal and Tax.
     */
    fun buildCustomerDocumentSummary(
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        lines: List<InvoiceLineItemEntity>,
        payments: List<PaymentEntity>
    ): String = buildString {
        val breakdown = computeInvoiceDisplayBreakdown(invoice, lines)
        val isRefundDoc = invoice.totalCents < 0L
        val isNoChargeDoc = invoice.isNoChargeInvoice()
        val units = invoice.resolvedEquipmentUnits()
        appendLine(settings.businessName)
        when {
            isRefundDoc -> appendLine("Document Type: CUSTOMER REFUND RECEIPT")
            isNoChargeDoc -> appendLine("Document Type: NO CHARGE INVOICE")
        }
        appendLine("Invoice: ${invoice.invoiceNumber} | Job: ${invoice.jobNumber}")
        appendLine("Customer: ${invoice.customerName}")
        appendLine("Equipment Brought In: ${units.size} Total")
        if (units.size == 1) {
            val u = units.first()
            appendLine("Equipment: ${u.makeModel} ${u.serialNumber}".trim())
            if (u.workToBeDone.isNotBlank()) appendLine("Requested Work: ${u.workToBeDone}")
        } else {
            units.forEachIndexed { idx, u ->
                val sn = if (u.serialNumber.isNotBlank()) " (S/N: ${u.serialNumber})" else ""
                val work = if (u.workToBeDone.isNotBlank()) " — ${u.workToBeDone}" else ""
                appendLine("Unit ${idx + 1} of ${units.size}: ${u.makeModel.ifBlank { "Equipment #${idx + 1}" }}$sn$work")
            }
        }
        breakdown.itemLines.forEach { l ->
            appendLine("${l.quantity}x ${l.description} @ ${MoneyFormat.centsToDollars(l.unitPriceCents)} = ${MoneyFormat.centsToDollars(l.unitPriceCents * l.quantity)}")
        }
        appendLine("Subtotal: ${MoneyFormat.centsToDollars(breakdown.itemsSubtotalCents)}")
        val taxDesc = buildString {
            append("Tax (${invoice.taxProfileLabel} ${MoneyFormat.bpsToPercentText(invoice.taxRateBps)})")
            if (invoice.taxExemptionCertRef.isNotBlank()) append(" [Cert: ${invoice.taxExemptionCertRef}]")
        }
        appendLine("$taxDesc: ${MoneyFormat.centsToDollars(breakdown.taxCents)}")
        if (breakdown.laborLines.isNotEmpty()) {
            breakdown.laborLines.forEach { l ->
                val amt = MoneyFormat.centsToDollars(l.unitPriceCents * l.quantity)
                val desc = l.description.trim()
                if (desc.isBlank() || desc.equals("Labor", ignoreCase = true)) {
                    appendLine("Labor: $amt")
                } else {
                    appendLine("Labor ($desc): $amt")
                }
            }
            if (breakdown.laborLines.size > 1) {
                appendLine("Labor Total: ${MoneyFormat.centsToDollars(breakdown.laborTotalCents)}")
            }
        }
        if (isRefundDoc) {
            val refundTotalAbs = kotlin.math.abs(breakdown.totalCents)
            val refundGivenAbs = kotlin.math.abs(minOf(0L, invoice.amountPaidCents))
            val refundRemaining = maxOf(0L, refundTotalAbs - refundGivenAbs)
            appendLine("Refund Total: ${MoneyFormat.centsToDollars(breakdown.totalCents)}")
            appendLine("Refund Given to Customer: ${MoneyFormat.centsToDollars(refundGivenAbs)}")
            appendLine("Refund Remaining: ${MoneyFormat.centsToDollars(refundRemaining)}")
        } else if (isNoChargeDoc) {
            appendLine("Total: ${MoneyFormat.centsToDollars(0L)} (NO CHARGE)")
        } else {
            appendLine("Total: ${MoneyFormat.centsToDollars(breakdown.totalCents)}")
        }
        payments.filter { !it.isVoided }.forEach { p ->
            val label = if (p.isRefund) "Refund" else "Payment"
            appendLine("$label ${p.method}: ${MoneyFormat.centsToDollars(p.amountCents)} ${p.referenceNote}")
        }
        appendLine("Invoice QR: ${EquipmentTagQrGenerator.buildTagPayload(invoice)}")
    }

    fun generateCustomerInvoicePdf(
        context: Context,
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        lines: List<InvoiceLineItemEntity>,
        payments: List<PaymentEntity>,
        isPaymentReceipt: Boolean = false
    ): File {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        var page = doc.startPage(pageInfo)
        var canvas = page.canvas
        var y = MARGIN

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            textSize = 18f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val boldBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedInk
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineRule
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }

        // 1. Header with Original NME Logo + Business Info
        val logoBitmap = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.nme_logo)
        }.getOrNull()

        var logoEndX = MARGIN
        if (logoBitmap != null) {
            val targetH = 66f
            val ratio = logoBitmap.width.toFloat() / logoBitmap.height.coerceAtLeast(1).toFloat()
            val targetW = targetH * ratio
            val dst = Rect(
                MARGIN.toInt(),
                y.toInt(),
                (MARGIN + targetW).toInt(),
                (y + targetH).toInt()
            )
            canvas.drawBitmap(logoBitmap, null, dst, null)
            logoBitmap.recycle()
            logoEndX = MARGIN + targetW
        } else {
            canvas.drawText(settings.businessName, MARGIN, y + 24f, titlePaint)
            logoEndX = MARGIN + titlePaint.measureText(settings.businessName)
        }

        val isRefundDoc = invoice.totalCents < 0L
        val isNoChargeDoc = invoice.isNoChargeInvoice()
        val refundAccentColor = 0xFF7F1D1D.toInt()
        val rightX = PAGE_WIDTH - MARGIN

        // Top-right scannable QR code linking straight back to this invoice in NME Shop
        val qrSize = 56f
        val qrLeft = rightX - qrSize
        val qrTop = y
        val qrRect = RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize)
        val invoiceQrPayload = EquipmentTagQrGenerator.buildTagPayload(invoice)
        val qrBitmap = EquipmentTagQrGenerator.generateQrBitmap(invoiceQrPayload, 256)
        try {
            val qrPaint = Paint().apply {
                isFilterBitmap = false
                isDither = false
            }
            canvas.drawBitmap(qrBitmap, null, qrRect, qrPaint)
            canvas.drawRect(
                qrRect,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isRefundDoc) refundAccentColor else forestColor
                    style = Paint.Style.STROKE
                    strokeWidth = 0.9f
                }
            )
        } finally {
            if (!qrBitmap.isRecycled) qrBitmap.recycle()
        }
        val qrCaptionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isRefundDoc) refundAccentColor else forestColor
            textSize = 6.5f
            letterSpacing = 0.06f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("SCAN INVOICE", qrRect.centerX(), qrRect.bottom + 8.5f, qrCaptionPaint)

        // Right-aligned Document Title & Metadata tucked cleanly to the left of the QR code
        val docTitle = when {
            invoice.invoiceState == "VOIDED" -> "VOIDED INVOICE"
            isRefundDoc && (isPaymentReceipt || invoice.amountPaidCents < 0L) -> "CUSTOMER REFUND RECEIPT"
            isRefundDoc -> "CUSTOMER REFUND CREDIT"
            isNoChargeDoc -> "NO CHARGE INVOICE"
            isPaymentReceipt -> "PAYMENT RECEIPT"
            invoice.invoiceState == "DRAFT" -> "ESTIMATE / DRAFT INVOICE"
            else -> "INVOICE"
        }
        val metaRightX = qrLeft - 12f
        val availTitleW = (metaRightX - (logoEndX + 10f)).coerceAtLeast(150f)
        val rightTitlePaint = Paint(titlePaint).apply {
            textAlign = Paint.Align.RIGHT
            if (isRefundDoc) {
                color = refundAccentColor
                textSize = 15.5f
            }
            while (textSize > 12.5f && measureText(docTitle) > availTitleW) {
                textSize -= 0.5f
            }
        }
        val rightBodyPaint = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightMutedPaint = Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT }

        canvas.drawText(docTitle, metaRightX, y + 18f, rightTitlePaint)
        canvas.drawText(
            if (isRefundDoc) "Refund #: ${invoice.invoiceNumber}" else "Invoice #: ${invoice.invoiceNumber}",
            metaRightX,
            y + 34f,
            rightBodyPaint
        )
        canvas.drawText("Ref #: ${invoice.jobNumber}", metaRightX, y + 48f, rightBodyPaint)
        val dateMillis = invoice.finalizedAtMillis ?: invoice.createdAtMillis
        canvas.drawText("Date: ${MoneyFormat.formatDate(dateMillis)}", metaRightX, y + 62f, rightMutedPaint)

        y += 76f
        // Business Contact Line
        val contactParts = listOf(
            settings.businessName,
            settings.businessAddress,
            settings.businessPhone,
            settings.businessEmail
        ).filter { it.isNotBlank() }
        canvas.drawText(contactParts.joinToString("  •  ").take(105), MARGIN, y, mutedPaint)
        y += 10f
        canvas.drawLine(
            MARGIN,
            y,
            rightX,
            y,
            Paint(strokePaint).apply {
                color = if (isRefundDoc) refundAccentColor else forestColor
                strokeWidth = 2f
            }
        )
        y += 18f

        val sectionAccent = if (isRefundDoc) refundAccentColor else forestColor
        var pageNum = 1

        fun drawPageFooter(c: Canvas, currentPage: Int) {
            val footerY = PAGE_HEIGHT - 36f
            c.drawLine(MARGIN, footerY - 12f, rightX, footerY - 12f, strokePaint)
            val maxFooterW = if (currentPage > 1) rightX - MARGIN - 55f else rightX - MARGIN
            c.drawText(
                ellipsizeToWidth(settings.invoiceFooterNote, mutedPaint, maxFooterW),
                MARGIN,
                footerY,
                mutedPaint
            )
            if (currentPage > 1) {
                c.drawText("Page $currentPage", rightX, footerY, rightMutedPaint)
            }
        }

        fun startContinuationPage(): Float {
            drawPageFooter(canvas, pageNum)
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            val headerY = MARGIN + 8f
            val contTitle = "${invoice.invoiceNumber} (Continued)  •  ${invoice.customerName.ifBlank { "Walk-In Customer" }}"
            canvas.drawText(
                ellipsizeToWidth(contTitle, headingPaint, rightX - MARGIN - 60f),
                MARGIN,
                headerY,
                headingPaint
            )
            canvas.drawText("Page $pageNum", rightX, headerY, rightMutedPaint)
            canvas.drawLine(
                MARGIN,
                headerY + 6f,
                rightX,
                headerY + 6f,
                Paint(strokePaint).apply { color = sectionAccent; strokeWidth = 1.2f }
            )
            return headerY + 18f
        }

        // 2. Customer & Service Summary Box
        val summaryBoxH = 70f
        fillPaint.color = creamBg
        canvas.drawRect(MARGIN, y, rightX, y + summaryBoxH, fillPaint)
        canvas.drawRect(MARGIN, y, rightX, y + summaryBoxH, strokePaint)

        val colMid = PAGE_WIDTH / 2f + 10f
        val leftColMaxW = (colMid - 18f) - (MARGIN + 10f)
        val rightColMaxW = (rightX - 10f) - colMid
        canvas.drawLine(colMid - 10f, y + 6f, colMid - 10f, y + summaryBoxH - 6f, strokePaint)

        canvas.drawText(if (isRefundDoc) "REFUND TO" else "BILL TO", MARGIN + 10f, y + 15f, headingPaint)
        canvas.drawText(
            ellipsizeToWidth(invoice.customerName.ifBlank { "Walk-in Customer" }, boldBodyPaint, leftColMaxW),
            MARGIN + 10f,
            y + 30f,
            boldBodyPaint
        )
        if (invoice.customerPhone.isNotBlank()) {
            canvas.drawText(
                ellipsizeToWidth("Phone: ${invoice.customerPhone}", bodyPaint, leftColMaxW),
                MARGIN + 10f,
                y + 44f,
                bodyPaint
            )
        }
        if (invoice.customerAddress.isNotBlank()) {
            canvas.drawText(
                ellipsizeToWidth(invoice.customerAddress, mutedPaint, leftColMaxW),
                MARGIN + 10f,
                y + 57f,
                mutedPaint
            )
        }

        val units = invoice.resolvedEquipmentUnits()
        val totalEquipCount = units.size
        canvas.drawText(
            when {
                isRefundDoc -> "RETURNED ITEM / EQUIPMENT"
                totalEquipCount > 1 -> "SERVICE SUMMARY ($totalEquipCount UNITS)"
                else -> "EQUIPMENT & SERVICE"
            },
            colMid,
            y + 15f,
            headingPaint
        )
        val primaryUnit = units.first()
        val equipHeaderLine = if (totalEquipCount == 1) {
            primaryUnit.makeModel.ifBlank { if (isRefundDoc) "Returned Equipment" else "General Shop Service" }
        } else {
            "$totalEquipCount Pieces of Equipment (Listed Below)"
        }
        canvas.drawText(
            ellipsizeToWidth(equipHeaderLine, boldBodyPaint, rightColMaxW),
            colMid,
            y + 30f,
            boldBodyPaint
        )
        if (totalEquipCount == 1 && primaryUnit.serialNumber.isNotBlank()) {
            canvas.drawText(
                ellipsizeToWidth("Serial #: ${primaryUnit.serialNumber}", bodyPaint, rightColMaxW),
                colMid,
                y + 44f,
                bodyPaint
            )
        } else if (totalEquipCount > 1) {
            canvas.drawText(
                ellipsizeToWidth(buildEquipmentModelSummary(units), bodyPaint, rightColMaxW),
                colMid,
                y + 44f,
                bodyPaint
            )
        }
        val statusText = when {
            isRefundDoc -> {
                val refundLabel = when (invoice.paymentStatus) {
                    "PAID" -> "REFUND GIVEN"
                    "PARTIAL" -> "PARTIAL REFUND"
                    else -> "REFUND OWED"
                }
                "Type: Customer Refund  |  Status: $refundLabel"
            }
            isNoChargeDoc -> "Job: ${invoice.jobStatus}  |  Charge: NO CHARGE ($0.00)"
            else -> "Job: ${invoice.jobStatus}  |  Payment: ${invoice.paymentStatus}"
        }
        canvas.drawText(ellipsizeToWidth(statusText, mutedPaint, rightColMaxW), colMid, y + 57f, mutedPaint)
        y += summaryBoxH + 12f

        // 2b. Multi-Unit Equipment 2-Column Structured Grid (or single-unit work notes)
        if (totalEquipCount > 1) {
            val equipHeaderBg = if (isRefundDoc) Color.rgb(252, 236, 236) else Color.rgb(232, 240, 235)
            val badgeBg = if (isRefundDoc) Color.rgb(248, 215, 215) else Color.rgb(220, 233, 224)
            val equipHdrPaint = Paint(headingPaint).apply { color = sectionAccent; textSize = 9f }
            val equipTitlePaint = Paint(boldBodyPaint).apply { textSize = 9.2f }
            val equipSubPaint = Paint(mutedPaint).apply { textSize = 8.4f }
            val badgeTextPaint = Paint(boldBodyPaint).apply {
                color = sectionAccent
                textSize = 7.6f
                textAlign = Paint.Align.CENTER
            }
            val topAccentPaint = Paint(strokePaint).apply {
                color = sectionAccent
                strokeWidth = 1.5f
            }

            val colW = (rightX - MARGIN) / 2f
            val midX = MARGIN + colW
            val cellTextOffset = 34f
            val cellTextMaxW = colW - cellTextOffset - 8f

            fun drawEquipmentGridHeader(c: Canvas, topY: Float, continued: Boolean): Float {
                val hdrH = 19f
                fillPaint.color = equipHeaderBg
                c.drawRect(MARGIN, topY, rightX, topY + hdrH, fillPaint)
                c.drawRect(MARGIN, topY, rightX, topY + hdrH, strokePaint)
                c.drawLine(MARGIN, topY, rightX, topY, topAccentPaint)
                val hdrLabel = if (continued) {
                    "EQUIPMENT BROUGHT IN ($totalEquipCount UNITS — CONTINUED)"
                } else {
                    "EQUIPMENT BROUGHT IN ($totalEquipCount UNITS)"
                }
                c.drawText(hdrLabel, MARGIN + 8f, topY + 13f, equipHdrPaint)
                return topY + hdrH
            }

            fun unitSubtitleLines(unit: InvoiceEquipmentUnit): List<String> {
                val detail = buildString {
                    if (unit.serialNumber.isNotBlank()) append("S/N: ${unit.serialNumber}")
                    if (unit.workToBeDone.isNotBlank()) {
                        if (isNotEmpty()) append("  •  ")
                        append(unit.workToBeDone)
                    }
                }
                return if (detail.isBlank()) emptyList() else wrapTextToLines(detail, equipSubPaint, cellTextMaxW, maxLines = 2)
            }

            fun drawEquipmentCell(
                c: Canvas,
                cellLeft: Float,
                rowTop: Float,
                unitIndex: Int,
                unit: InvoiceEquipmentUnit,
                subLines: List<String>
            ) {
                val badgeLeft = cellLeft + 7f
                val badgeTop = rowTop + 4.5f
                val badgeW = 21f
                val badgeH = 12.5f
                val badgeRect = RectF(badgeLeft, badgeTop, badgeLeft + badgeW, badgeTop + badgeH)
                fillPaint.color = badgeBg
                c.drawRoundRect(badgeRect, 3f, 3f, fillPaint)
                c.drawText("#${unitIndex + 1}", badgeRect.centerX(), badgeTop + 9.2f, badgeTextPaint)

                val modelTitle = unit.makeModel.ifBlank { "Equipment #${unitIndex + 1}" }
                c.drawText(
                    ellipsizeToWidth(modelTitle, equipTitlePaint, cellTextMaxW),
                    cellLeft + cellTextOffset,
                    rowTop + 13.5f,
                    equipTitlePaint
                )
                subLines.forEachIndexed { lineIdx, textLine ->
                    c.drawText(
                        textLine,
                        cellLeft + cellTextOffset,
                        rowTop + 24f + (lineIdx * 10f),
                        equipSubPaint
                    )
                }
            }

            y = drawEquipmentGridHeader(canvas, y, continued = false)
            var rowPairIdx = 0
            for (pairStart in units.indices step 2) {
                val leftUnit = units[pairStart]
                val rightUnit = units.getOrNull(pairStart + 1)
                val leftSub = unitSubtitleLines(leftUnit)
                val rightSub = rightUnit?.let { unitSubtitleLines(it) } ?: emptyList()
                val maxSubLines = maxOf(leftSub.size, rightSub.size)
                val rowH = when (maxSubLines) {
                    0 -> 21f
                    1 -> 30f
                    else -> 40f
                }

                if (y + rowH > PAGE_HEIGHT - 64f) {
                    y = startContinuationPage()
                    y = drawEquipmentGridHeader(canvas, y, continued = true)
                }

                fillPaint.color = if (rowPairIdx % 2 == 1) Color.rgb(250, 247, 240) else Color.WHITE
                canvas.drawRect(MARGIN, y, rightX, y + rowH, fillPaint)
                canvas.drawRect(MARGIN, y, rightX, y + rowH, strokePaint)
                canvas.drawLine(midX, y, midX, y + rowH, strokePaint)

                drawEquipmentCell(canvas, MARGIN, y, pairStart, leftUnit, leftSub)
                if (rightUnit != null) {
                    drawEquipmentCell(canvas, midX, y, pairStart + 1, rightUnit, rightSub)
                }

                y += rowH
                rowPairIdx++
            }
            y += 10f

            if (invoice.repairDescription.isNotBlank()) {
                val noteLines = wrapTextToLines(
                    "Work Performed: ${invoice.repairDescription}",
                    bodyPaint,
                    rightX - MARGIN - 16f,
                    maxLines = 3
                )
                val noteH = 8f + (noteLines.size * 12f)
                if (y + noteH > PAGE_HEIGHT - 64f) {
                    y = startContinuationPage()
                }
                fillPaint.color = creamBg
                canvas.drawRect(MARGIN, y, rightX, y + noteH, fillPaint)
                canvas.drawRect(MARGIN, y, rightX, y + noteH, strokePaint)
                noteLines.forEachIndexed { idx, line ->
                    canvas.drawText(line, MARGIN + 8f, y + 13f + (idx * 12f), bodyPaint)
                }
                y += noteH + 10f
            }
        } else if (primaryUnit.workToBeDone.isNotBlank() || invoice.repairDescription.isNotBlank()) {
            if (primaryUnit.workToBeDone.isNotBlank()) {
                val reqLines = wrapTextToLines(
                    "Requested Work: ${primaryUnit.workToBeDone}",
                    mutedPaint,
                    rightX - MARGIN,
                    maxLines = 2
                )
                reqLines.forEach { line ->
                    canvas.drawText(line, MARGIN, y, mutedPaint)
                    y += 13f
                }
            }
            if (invoice.repairDescription.isNotBlank()) {
                val perfLines = wrapTextToLines(
                    "Work Performed: ${invoice.repairDescription}",
                    bodyPaint,
                    rightX - MARGIN,
                    maxLines = 3
                )
                perfLines.forEach { line ->
                    canvas.drawText(line, MARGIN, y, bodyPaint)
                    y += 13f
                }
            }
            y += 5f
        }

        // 3. Line Items Table Header
        fun drawTableHeader(c: Canvas, topY: Float): Float {
            fillPaint.color = forestColor
            c.drawRect(MARGIN, topY, rightX, topY + 22f, fillPaint)
            val whiteHdr = Paint(headingPaint).apply { color = Color.WHITE; textSize = 9.5f }
            val whiteHdrR = Paint(whiteHdr).apply { textAlign = Paint.Align.RIGHT }
            c.drawText("DESCRIPTION", MARGIN + 8f, topY + 15f, whiteHdr)
            c.drawText("PART #", MARGIN + 260f, topY + 15f, whiteHdr)
            c.drawText("QTY", MARGIN + 355f, topY + 15f, whiteHdrR)
            c.drawText("TAX", MARGIN + 388f, topY + 15f, whiteHdr)
            c.drawText("UNIT PRICE", MARGIN + 465f, topY + 15f, whiteHdrR)
            c.drawText("TOTAL", rightX - 8f, topY + 15f, whiteHdrR)
            return topY + 22f
        }

        val breakdown = computeInvoiceDisplayBreakdown(invoice, lines)

        if (y + 42f > PAGE_HEIGHT - 64f) {
            y = startContinuationPage()
        }
        y = drawTableHeader(canvas, y)

        if (breakdown.itemLines.isEmpty()) {
            canvas.drawText(
                if (breakdown.laborLines.isNotEmpty()) "No parts or fees — labor listed below" else "No line items",
                MARGIN + 8f,
                y + 14f,
                mutedPaint
            )
            y += 20f
            canvas.drawLine(MARGIN, y, rightX, y, strokePaint)
        } else {
            for ((idx, line) in breakdown.itemLines.withIndex()) {
                if (y + 20f > PAGE_HEIGHT - 64f) {
                    y = startContinuationPage()
                    y = drawTableHeader(canvas, y)
                }
                if (idx % 2 == 1) {
                    fillPaint.color = Color.rgb(250, 247, 240)
                    canvas.drawRect(MARGIN, y, rightX, y + 20f, fillPaint)
                }
                val lineTotal = line.unitPriceCents * line.quantity
                val desc = buildString {
                    append(line.description)
                    if (line.isBackorder) append(" [BO]")
                }
                canvas.drawText(ellipsizeToWidth(desc, bodyPaint, 244f), MARGIN + 8f, y + 14f, bodyPaint)
                canvas.drawText(ellipsizeToWidth(line.partNumber, mutedPaint, 72f), MARGIN + 260f, y + 14f, mutedPaint)
                canvas.drawText(line.quantity.toString(), MARGIN + 355f, y + 14f, rightBodyPaint)
                canvas.drawText(if (line.isTaxable) "Y" else "EX", MARGIN + 392f, y + 14f, mutedPaint)
                canvas.drawText(MoneyFormat.centsToDollars(line.unitPriceCents), MARGIN + 465f, y + 14f, rightBodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(lineTotal), rightX - 8f, y + 14f, rightBodyPaint)
                y += 20f
                canvas.drawLine(MARGIN, y, rightX, y, strokePaint)
            }
        }

        // 4. Totals Block: Subtotal (Parts & Fees) -> Tax -> Labor -> Invoice Total
        val neededTotalsHeight = 115f + (breakdown.laborLines.size * 16f)
        if (y + neededTotalsHeight > PAGE_HEIGHT - 54f) {
            y = startContinuationPage()
        }

        y += 14f
        val totalsLabelX = rightX - 205f
        canvas.drawText("Subtotal:", totalsLabelX, y, bodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(breakdown.itemsSubtotalCents), rightX - 8f, y, rightBodyPaint)
        y += 16f

        val taxLabel = "${invoice.taxProfileLabel.take(22)} (${MoneyFormat.bpsToPercentText(invoice.taxRateBps)}):"
        canvas.drawText(taxLabel, totalsLabelX, y, bodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(breakdown.taxCents), rightX - 8f, y, rightBodyPaint)
        if (invoice.taxExemptionCertRef.isNotBlank()) {
            canvas.drawText("Exemption Cert: ${invoice.taxExemptionCertRef.take(38)}", MARGIN, y, mutedPaint)
        }
        y += 16f

        // Labor listed cleanly underneath Subtotal and Tax (never bundled into parts subtotal)
        if (breakdown.laborLines.isNotEmpty()) {
            if (breakdown.laborLines.size == 1) {
                val laborLine = breakdown.laborLines.first()
                val laborNote = laborLine.description.trim()
                if (laborNote.isNotBlank() && !laborNote.equals("Labor", ignoreCase = true)) {
                    canvas.drawText("Labor: ${laborNote.take(46)}", MARGIN, y, mutedPaint)
                }
                canvas.drawText("Labor:", totalsLabelX, y, bodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(breakdown.laborTotalCents), rightX - 8f, y, rightBodyPaint)
                y += 16f
            } else {
                breakdown.laborLines.forEach { laborLine ->
                    val laborAmt = laborLine.unitPriceCents * laborLine.quantity
                    val note = laborLine.description.trim().ifBlank { "Shop Labor" }
                    canvas.drawText("Labor — ${note.take(24)}:", totalsLabelX, y, bodyPaint)
                    canvas.drawText(MoneyFormat.centsToDollars(laborAmt), rightX - 8f, y, rightBodyPaint)
                    y += 16f
                }
            }
        }
        y += 4f

        fillPaint.color = if (isRefundDoc) refundAccentColor else forestColor
        canvas.drawRect(totalsLabelX - 8f, y - 13f, rightX, y + 9f, fillPaint)
        val totalWhiteL = Paint(boldBodyPaint).apply { color = Color.WHITE; textSize = 11f }
        val totalWhiteR = Paint(totalWhiteL).apply { textAlign = Paint.Align.RIGHT }
        val totalBannerLabel = when {
            isRefundDoc -> "REFUND TOTAL:"
            isNoChargeDoc -> "NO CHARGE TOTAL:"
            else -> "INVOICE TOTAL:"
        }
        canvas.drawText(totalBannerLabel, totalsLabelX, y + 2f, totalWhiteL)
        canvas.drawText(MoneyFormat.centsToDollars(breakdown.totalCents), rightX - 8f, y + 2f, totalWhiteR)
        y += 22f

        if (isRefundDoc) {
            val refundTotalAbs = kotlin.math.abs(breakdown.totalCents)
            val refundGivenAbs = kotlin.math.abs(minOf(0L, invoice.amountPaidCents))
            val refundRemaining = maxOf(0L, refundTotalAbs - refundGivenAbs)

            canvas.drawText("Refund Given to Customer:", totalsLabelX, y, boldBodyPaint)
            canvas.drawText(MoneyFormat.centsToDollars(refundGivenAbs), rightX - 8f, y, Paint(boldBodyPaint).apply {
                textAlign = Paint.Align.RIGHT
                color = refundAccentColor
            })
            y += 16f

            val remPaintL = Paint(boldBodyPaint).apply { color = if (refundRemaining > 0L) brownColor else forestColor }
            val remPaintR = Paint(remPaintL).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText("Refund Remaining:", totalsLabelX, y, remPaintL)
            canvas.drawText(MoneyFormat.centsToDollars(refundRemaining), rightX - 8f, y, remPaintR)
            y += 26f
        } else if (isNoChargeDoc) {
            val ncPaintL = Paint(boldBodyPaint).apply { color = forestColor }
            val ncPaintR = Paint(ncPaintL).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText("Balance Due:", totalsLabelX, y, ncPaintL)
            canvas.drawText("${MoneyFormat.centsToDollars(0L)} (NO CHARGE)", rightX - 8f, y, ncPaintR)
            y += 26f
        } else {
            val balanceDue = maxOf(0L, breakdown.totalCents - invoice.amountPaidCents)
            canvas.drawText("Amount Paid:", totalsLabelX, y, bodyPaint)
            canvas.drawText(MoneyFormat.centsToDollars(invoice.amountPaidCents), rightX - 8f, y, rightBodyPaint)
            y += 16f

            val balPaintL = Paint(boldBodyPaint).apply { color = if (balanceDue > 0L) brownColor else forestColor }
            val balPaintR = Paint(balPaintL).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText("Balance Due:", totalsLabelX, y, balPaintL)
            canvas.drawText(MoneyFormat.centsToDollars(balanceDue), rightX - 8f, y, balPaintR)
            y += 26f
        }

        // 5. Payment & Refund History (Never displays card numbers)
        val activePayments = payments.filter { !it.isVoided }
        if (activePayments.isNotEmpty() && y < PAGE_HEIGHT - 90f) {
            canvas.drawText(
                if (isRefundDoc || activePayments.any { it.isRefund }) "REFUND & PAYMENT HISTORY" else "PAYMENT HISTORY",
                MARGIN,
                y,
                headingPaint
            )
            y += 14f
            for (pay in activePayments) {
                val typeTag = if (pay.isRefund) "REFUND (${pay.method})" else pay.method
                val ref = if (pay.referenceNote.isNotBlank()) " (${pay.referenceNote.take(28)})" else ""
                val text = "${MoneyFormat.formatDate(pay.paymentDateMillis)}  •  $typeTag$ref"
                canvas.drawText(text, MARGIN + 6f, y, mutedPaint)
                canvas.drawText(MoneyFormat.centsToDollars(pay.amountCents), rightX - 8f, y, rightBodyPaint)
                y += 14f
                if (y > PAGE_HEIGHT - 60f) break
            }
        }

        // 6. Footer
        drawPageFooter(canvas, pageNum)
        doc.finishPage(page)

        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val prefix = when {
            isRefundDoc -> "RefundReceipt"
            isPaymentReceipt -> "Receipt"
            else -> "Invoice"
        }
        val outFile = File(dir, "${prefix}_${invoice.invoiceNumber.replace("[^A-Za-z0-9_-]".toRegex(), "_")}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generatePnlSummaryPdf(
        context: Context,
        settings: ShopSettings,
        summary: PnlSummary
    ): File {
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN
        val rightX = PAGE_WIDTH - MARGIN

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            textSize = 18f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val boldBodyPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rightBodyPaint = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val boldRightPaint = Paint(boldBodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedInk
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rightMutedPaint = Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineRule
            strokeWidth = 0.85f
        }
        val strongRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            strokeWidth = 1.6f
        }

        val generatedStamp = MoneyFormat.formatDateTime(System.currentTimeMillis())

        fun drawFooter(c: Canvas, pNum: Int) {
            val footerY = PAGE_HEIGHT - 30f
            c.drawLine(MARGIN, footerY - 12f, rightX, footerY - 12f, rulePaint)
            c.drawText("${settings.businessName} • Generated $generatedStamp", MARGIN, footerY, mutedPaint)
            if (pNum > 1) {
                c.drawText("Page $pNum", rightX, footerY, rightMutedPaint)
            }
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - 54f) {
                drawFooter(canvas, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = MARGIN
            }
        }

        // 1. Header with NME Logo + Title & Period Metadata
        val logoBitmap = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.nme_logo)
        }.getOrNull()
        if (logoBitmap != null) {
            val h = 58f
            val w = h * (logoBitmap.width.toFloat() / logoBitmap.height.coerceAtLeast(1).toFloat())
            canvas.drawBitmap(logoBitmap, null, Rect(MARGIN.toInt(), y.toInt(), (MARGIN + w).toInt(), (y + h).toInt()), null)
            logoBitmap.recycle()
        } else {
            canvas.drawText(settings.businessName, MARGIN, y + 22f, titlePaint)
        }
        val rightTitle = Paint(titlePaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("PROFIT & LOSS SUMMARY", rightX, y + 18f, rightTitle)
        canvas.drawText("${summary.period.label} Report: ${summary.range.displayLabel}", rightX, y + 35f, rightMutedPaint)
        canvas.drawText("Basis: Finalized Invoices (Accrual) • Excludes Sales Tax", rightX, y + 49f, rightMutedPaint)

        y += 68f
        canvas.drawLine(MARGIN, y, rightX, y, Paint(strongRulePaint).apply { strokeWidth = 2f })
        y += 16f

        // 2. Consistent Top-of-Row Layout Helpers (divider rules always drawn cleanly BELOW each row)
        fun drawSectionHeader(title: String) {
            ensureSpace(44f)
            val headerH = 21f
            fillPaint.color = creamBg
            canvas.drawRect(MARGIN, y, rightX, y + headerH, fillPaint)
            canvas.drawLine(MARGIN, y + headerH, rightX, y + headerH, strongRulePaint)
            canvas.drawText(title, MARGIN + 8f, y + 14.5f, headingPaint)
            y += headerH
        }

        fun drawRow(label: String, amount: String, bold: Boolean = false) {
            val rowH = 21f
            ensureSpace(rowH + 4f)
            if (bold) {
                fillPaint.color = Color.rgb(249, 246, 239)
                canvas.drawRect(MARGIN, y, rightX, y + rowH, fillPaint)
            }
            val baselineY = y + 14.5f
            canvas.drawText(label, MARGIN + 8f, baselineY, if (bold) boldBodyPaint else bodyPaint)
            canvas.drawText(amount, rightX - 8f, baselineY, if (bold) boldRightPaint else rightBodyPaint)
            y += rowH
            canvas.drawLine(MARGIN, y, rightX, y, rulePaint)
        }

        fun drawNetHighlightRow(label: String, amount: String) {
            val rowH = 26f
            ensureSpace(rowH + 20f)
            fillPaint.color = forestColor
            canvas.drawRect(MARGIN, y, rightX, y + rowH, fillPaint)
            val whiteL = Paint(boldBodyPaint).apply {
                color = Color.WHITE
                textSize = 11f
            }
            val whiteR = Paint(whiteL).apply { textAlign = Paint.Align.RIGHT }
            val baselineY = y + 17f
            canvas.drawText(label, MARGIN + 8f, baselineY, whiteL)
            canvas.drawText(amount, rightX - 8f, baselineY, whiteR)
            y += rowH
        }

        drawSectionHeader("REVENUE (EXCLUDING SALES TAX)")
        drawRow("Parts & Equipment Sales", MoneyFormat.centsToDollars(summary.partsRevenueCents))
        drawRow("Labor Revenue", MoneyFormat.centsToDollars(summary.laborRevenueCents))
        drawRow("Shop Supplies & Fees", MoneyFormat.centsToDollars(summary.otherRevenueCents))
        drawRow(
            "Total Sales Revenue (${summary.finalizedInvoiceCount} finalized)",
            MoneyFormat.centsToDollars(summary.totalSalesRevenueCents),
            bold = true
        )
        y += 14f

        drawSectionHeader("COST OF GOODS SOLD & GROSS PROFIT")
        drawRow("Cost of Goods Sold (Historical Cost Snapshot)", MoneyFormat.centsToDollars(summary.cogsCents))
        drawRow("Gross Profit (Revenue - COGS)", MoneyFormat.centsToSignedDollars(summary.grossProfitCents), bold = true)
        y += 14f

        drawSectionHeader("OPERATING EXPENSES")
        if (summary.expensesByCategory.isEmpty()) {
            drawRow("No operating expenses recorded for period", "$0.00")
        } else {
            summary.expensesByCategory.forEach { (cat, amt) ->
                drawRow(cat.replace("_", " "), MoneyFormat.centsToDollars(amt))
            }
        }
        drawRow("Total Operating Expenses", MoneyFormat.centsToDollars(summary.operatingExpensesCents), bold = true)
        y += 14f

        drawNetHighlightRow("NET PROFIT / LOSS", MoneyFormat.centsToSignedDollars(summary.netProfitLossCents))
        y += 13f
        canvas.drawText(
            "Note: Net profit is only as complete as manually recorded operating expenses.",
            MARGIN + 6f,
            y,
            mutedPaint
        )
        y += 18f

        drawSectionHeader("BOOKKEEPER CASH PULL & SALES TAX (TRACKED SEPARATELY)")
        drawRow("Physical Cash to Pull for Bookkeeper (CASH Net)", MoneyFormat.centsToDollars(summary.cashPaymentsCents), bold = true)
        drawRow("Checks to Hand to Bookkeeper (CHECK Net)", MoneyFormat.centsToDollars(summary.checkPaymentsCents))
        drawRow("Card & Electronic Payments (CARD / OTHER)", MoneyFormat.centsToDollars(summary.cardPaymentsCents + summary.otherPaymentsCents))
        drawRow("Total Collected in Period (All Payment Methods)", MoneyFormat.centsToDollars(summary.cashReceivedCents))
        drawRow("Required Sales Tax Due to Remit (Liability — Never Revenue)", MoneyFormat.centsToDollars(summary.collectedSalesTaxCents), bold = true)
        drawRow(
            "Open Unpaid Receivables (${summary.unpaidInvoiceCount} unpaid, ${summary.partialInvoiceCount} partial)",
            MoneyFormat.centsToDollars(summary.unpaidReceivablesCents),
            bold = true
        )

        drawFooter(canvas, pageNum)
        doc.finishPage(page)

        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val outFile = File(dir, "NME_PnL_${summary.period.name}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    /**
     * Generates a clean, multi-page US Letter (8.5 x 11 in) Sales, Required Tax Due,
     * and Bookkeeper Cash Pull report for any weekly or custom timeframe.
     */
    fun generateSalesAndBookkeeperPdf(
        context: Context,
        settings: ShopSettings,
        summary: PnlSummary,
        invoicesById: Map<Long, JobInvoiceEntity>
    ): File {
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN
        val rightX = PAGE_WIDTH - MARGIN

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            textSize = 16f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            textSize = 9.5f
        }
        val boldBodyPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rightBodyPaint = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightBoldPaint = Paint(boldBodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedInk
            textSize = 8.5f
        }
        val rightMutedPaint = Paint(mutedPaint).apply { textAlign = Paint.Align.RIGHT }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineRule
            strokeWidth = 1f
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineRule
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }

        fun drawFooter(c: Canvas, pNum: Int) {
            val footerY = PAGE_HEIGHT - 28f
            c.drawLine(MARGIN, footerY - 10f, rightX, footerY - 10f, rulePaint)
            c.drawText(
                "${settings.businessName} • Sales & Bookkeeper Report (${summary.range.displayLabel})",
                MARGIN,
                footerY,
                mutedPaint
            )
            c.drawText("Page $pNum", rightX, footerY, rightMutedPaint)
        }

        fun startNewPage(sectionHeader: String? = null) {
            drawFooter(canvas, pageNum)
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = MARGIN
            if (sectionHeader != null) {
                canvas.drawText("$sectionHeader (Continued)", MARGIN, y + 10f, headingPaint)
                y += 22f
            }
        }

        // 1. Header with Original NME Logo
        val logoBitmap = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.nme_logo)
        }.getOrNull()
        if (logoBitmap != null) {
            val h = 54f
            val w = h * (logoBitmap.width.toFloat() / logoBitmap.height.coerceAtLeast(1).toFloat())
            canvas.drawBitmap(logoBitmap, null, Rect(MARGIN.toInt(), y.toInt(), (MARGIN + w).toInt(), (y + h).toInt()), null)
            logoBitmap.recycle()
        } else {
            canvas.drawText(settings.businessName, MARGIN, y + 20f, titlePaint)
        }
        val rightTitle = Paint(titlePaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("SALES & BOOKKEEPER REPORT", rightX, y + 16f, rightTitle)
        canvas.drawText("${summary.period.label}: ${summary.range.displayLabel}", rightX, y + 32f, rightBoldPaint)
        canvas.drawText("Generated ${MoneyFormat.formatDateTime(System.currentTimeMillis())}", rightX, y + 46f, rightMutedPaint)
        y += 64f
        canvas.drawLine(MARGIN, y, rightX, y, Paint(rulePaint).apply { color = forestColor; strokeWidth = 2f })
        y += 16f

        // 2. Two-Column Executive Summary: Bookkeeper Cash Pull & Required Sales Tax Due
        val colGap = 12f
        val boxW = (rightX - MARGIN - colGap) / 2f
        val boxH = 104f

        // Left Box: Bookkeeper Cash Pull
        fillPaint.color = creamBg
        canvas.drawRect(MARGIN, y, MARGIN + boxW, y + boxH, fillPaint)
        canvas.drawRect(MARGIN, y, MARGIN + boxW, y + boxH, strokePaint)
        val lX = MARGIN + 10f
        val lR = MARGIN + boxW - 10f
        canvas.drawText("BOOKKEEPER CASH DRAWER PULL", lX, y + 16f, headingPaint)
        canvas.drawText("Physical Cash to Pull:", lX, y + 34f, boldBodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.cashPaymentsCents), lR, y + 34f, rightBoldPaint)
        canvas.drawText("Checks to Hand Off:", lX, y + 50f, bodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.checkPaymentsCents), lR, y + 50f, rightBodyPaint)
        canvas.drawLine(lX, y + 58f, lR, y + 58f, rulePaint)
        canvas.drawText("Total Cash + Checks Drop:", lX, y + 72f, boldBodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.cashAndChecksPullCents), lR, y + 72f, rightBoldPaint)
        canvas.drawText("Card & Electronic (Bank):", lX, y + 88f, mutedPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.cardPaymentsCents + summary.otherPaymentsCents), lR, y + 88f, rightMutedPaint)

        // Right Box: Required Sales Tax Due (Paid & Refunded Invoices Only)
        val rBoxLeft = MARGIN + boxW + colGap
        fillPaint.color = creamBg
        canvas.drawRect(rBoxLeft, y, rightX, y + boxH, fillPaint)
        canvas.drawRect(rBoxLeft, y, rightX, y + boxH, strokePaint)
        val rX = rBoxLeft + 10f
        val rR = rightX - 10f
        canvas.drawText("SALES TAX (PAID & REFUNDED)", rX, y + 16f, headingPaint)
        canvas.drawText("Sales Tax Due (CDTFA):", rX, y + 34f, boldBodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.bookkeeperSalesTaxCents), rR, y + 34f, rightBoldPaint)
        canvas.drawText("Taxable Sales (Parts/Fees):", rX, y + 50f, bodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.bookkeeperTaxableSalesCents), rR, y + 50f, rightBodyPaint)
        canvas.drawText("Non-Taxable (Labor/Exempt):", rX, y + 66f, bodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.bookkeeperNonTaxableSalesCents), rR, y + 66f, rightBodyPaint)
        canvas.drawLine(rX, y + 74f, rR, y + 74f, rulePaint)
        canvas.drawText("Net Sales (Excl. Tax):", rX, y + 88f, boldBodyPaint)
        canvas.drawText(MoneyFormat.centsToDollars(summary.bookkeeperNetSalesCents), rR, y + 88f, rightBoldPaint)

        y += boxH + 18f

        // 3. Sales Tax Breakdown by Rate / Profile (Paid & Refunded Invoices Only)
        canvas.drawText("SALES TAX BREAKDOWN BY TAX RATE / PROFILE", MARGIN, y, headingPaint)
        y += 8f
        fillPaint.color = forestColor
        canvas.drawRect(MARGIN, y, rightX, y + 19f, fillPaint)
        val whiteHdr = Paint(headingPaint).apply { color = Color.WHITE; textSize = 8.5f }
        val whiteHdrR = Paint(whiteHdr).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("TAX PROFILE", MARGIN + 6f, y + 13f, whiteHdr)
        canvas.drawText("RATE", MARGIN + 185f, y + 13f, whiteHdrR)
        canvas.drawText("INV #", MARGIN + 230f, y + 13f, whiteHdrR)
        canvas.drawText("TAXABLE SALES", MARGIN + 345f, y + 13f, whiteHdrR)
        canvas.drawText("EXEMPT / LABOR", MARGIN + 445f, y + 13f, whiteHdrR)
        canvas.drawText("TAX DUE", rightX - 6f, y + 13f, whiteHdrR)
        y += 19f

        if (summary.bookkeeperTaxBreakdown.isEmpty()) {
            canvas.drawText("No paid or refunded invoices in selected date range.", MARGIN + 6f, y + 13f, mutedPaint)
            y += 20f
        } else {
            summary.bookkeeperTaxBreakdown.forEachIndexed { idx, tb ->
                if (idx % 2 == 1) {
                    fillPaint.color = Color.rgb(250, 247, 240)
                    canvas.drawRect(MARGIN, y, rightX, y + 18f, fillPaint)
                }
                canvas.drawText(tb.profileLabel.take(26), MARGIN + 6f, y + 13f, bodyPaint)
                canvas.drawText(MoneyFormat.bpsToPercentText(tb.taxRateBps), MARGIN + 185f, y + 13f, rightBodyPaint)
                canvas.drawText(tb.invoiceCount.toString(), MARGIN + 230f, y + 13f, rightBodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(tb.taxableSalesCents), MARGIN + 345f, y + 13f, rightBodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(tb.nonTaxableSalesCents), MARGIN + 445f, y + 13f, rightBodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(tb.taxDueCents), rightX - 6f, y + 13f, rightBoldPaint)
                y += 18f
                canvas.drawLine(MARGIN, y, rightX, y, rulePaint)
            }
        }
        y += 16f

        // 4. Itemized Bookkeeper Invoice Ledger (Strictly Paid & Refunded Invoices Only)
        fun drawSalesTableHeader(c: Canvas, topY: Float): Float {
            fillPaint.color = forestColor
            c.drawRect(MARGIN, topY, rightX, topY + 19f, fillPaint)
            c.drawText("DATE", MARGIN + 6f, topY + 13f, whiteHdr)
            c.drawText("INVOICE #", MARGIN + 68f, topY + 13f, whiteHdr)
            c.drawText("CUSTOMER", MARGIN + 134f, topY + 13f, whiteHdr)
            c.drawText("TYPE", MARGIN + 298f, topY + 13f, whiteHdrR)
            c.drawText("NET SALES", MARGIN + 368f, topY + 13f, whiteHdrR)
            c.drawText("TAX", MARGIN + 422f, topY + 13f, whiteHdrR)
            c.drawText("INV TOTAL", MARGIN + 480f, topY + 13f, whiteHdrR)
            c.drawText("EXCHANGED", rightX - 6f, topY + 13f, whiteHdrR)
            return topY + 19f
        }

        if (y > PAGE_HEIGHT - 120f) startNewPage()
        canvas.drawText(
            "BOOKKEEPER INVOICE LEDGER (${summary.bookkeeperInvoices.size} PAID / REFUNDED INVOICE(S))",
            MARGIN,
            y,
            headingPaint
        )
        y += 11f
        canvas.drawText(
            "Only invoices where money exchanged hands (customer payment or refund) during this period.",
            MARGIN,
            y,
            mutedPaint
        )
        y += 8f
        y = drawSalesTableHeader(canvas, y)

        if (summary.bookkeeperInvoices.isEmpty()) {
            canvas.drawText("No invoices with payments or refunds in this timeframe.", MARGIN + 6f, y + 13f, mutedPaint)
            y += 20f
        } else {
            summary.bookkeeperInvoices.forEachIndexed { idx, entry ->
                val inv = entry.invoice
                if (y > PAGE_HEIGHT - 64f) {
                    startNewPage("BOOKKEEPER INVOICE LEDGER")
                    y = drawSalesTableHeader(canvas, y)
                }
                if (idx % 2 == 1) {
                    fillPaint.color = Color.rgb(250, 247, 240)
                    canvas.drawRect(MARGIN, y, rightX, y + 18f, fillPaint)
                }
                val dateStr = MoneyFormat.formatDate(entry.lastPaymentDateMillis)
                canvas.drawText(dateStr.take(11), MARGIN + 6f, y + 13f, mutedPaint)
                canvas.drawText(inv.invoiceNumber.take(12), MARGIN + 68f, y + 13f, bodyPaint)
                canvas.drawText(inv.customerName.ifBlank { "Walk-in" }.take(21), MARGIN + 134f, y + 13f, bodyPaint)
                canvas.drawText(entry.activityLabel.take(10), MARGIN + 298f, y + 13f, rightMutedPaint)
                canvas.drawText(MoneyFormat.centsToDollars(entry.periodNetSalesCents), MARGIN + 368f, y + 13f, rightBodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(entry.periodTaxCents), MARGIN + 422f, y + 13f, rightBodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(inv.totalCents), MARGIN + 480f, y + 13f, rightBodyPaint)
                canvas.drawText(MoneyFormat.centsToDollars(entry.periodNetAmountCents), rightX - 6f, y + 13f, rightBoldPaint)
                y += 18f
                canvas.drawLine(MARGIN, y, rightX, y, rulePaint)
            }
            // Totals bar
            if (y > PAGE_HEIGHT - 64f) startNewPage("BOOKKEEPER INVOICE LEDGER")
            fillPaint.color = creamBg
            canvas.drawRect(MARGIN, y, rightX, y + 20f, fillPaint)
            canvas.drawText("BOOKKEEPER PERIOD TOTALS", MARGIN + 6f, y + 14f, boldBodyPaint)
            canvas.drawText(MoneyFormat.centsToDollars(summary.bookkeeperNetSalesCents), MARGIN + 368f, y + 14f, rightBoldPaint)
            canvas.drawText(MoneyFormat.centsToDollars(summary.bookkeeperSalesTaxCents), MARGIN + 422f, y + 14f, rightBoldPaint)
            canvas.drawText(MoneyFormat.centsToDollars(summary.cashReceivedCents), rightX - 6f, y + 14f, rightBoldPaint)
            y += 28f
        }

        // 5. Payments & Cash Receipts Log (For Bookkeeper Cash Pull Verification)
        fun drawPaymentsHeader(c: Canvas, topY: Float): Float {
            fillPaint.color = brownColor
            c.drawRect(MARGIN, topY, rightX, topY + 19f, fillPaint)
            c.drawText("DATE", MARGIN + 6f, topY + 13f, whiteHdr)
            c.drawText("INVOICE #", MARGIN + 78f, topY + 13f, whiteHdr)
            c.drawText("METHOD", MARGIN + 158f, topY + 13f, whiteHdr)
            c.drawText("REFERENCE / NOTE", MARGIN + 230f, topY + 13f, whiteHdr)
            c.drawText("AMOUNT", rightX - 6f, topY + 13f, whiteHdrR)
            return topY + 19f
        }

        if (y > PAGE_HEIGHT - 100f) startNewPage()
        canvas.drawText("PAYMENTS & CASH RECEIPTS LOG (${summary.periodPayments.size} TRANSACTION(S))", MARGIN, y, headingPaint)
        y += 8f
        y = drawPaymentsHeader(canvas, y)

        if (summary.periodPayments.isEmpty()) {
            canvas.drawText("No payments recorded in this timeframe.", MARGIN + 6f, y + 13f, mutedPaint)
            y += 20f
        } else {
            summary.periodPayments.forEachIndexed { idx, pay ->
                if (y > PAGE_HEIGHT - 64f) {
                    startNewPage("PAYMENTS & CASH RECEIPTS LOG")
                    y = drawPaymentsHeader(canvas, y)
                }
                if (idx % 2 == 1) {
                    fillPaint.color = Color.rgb(250, 247, 240)
                    canvas.drawRect(MARGIN, y, rightX, y + 18f, fillPaint)
                }
                val invNum = invoicesById[pay.invoiceId]?.invoiceNumber ?: "INV-${pay.invoiceId}"
                val methodLabel = if (pay.isRefund) "${pay.method} (REFUND)" else pay.method
                canvas.drawText(MoneyFormat.formatDate(pay.paymentDateMillis), MARGIN + 6f, y + 13f, mutedPaint)
                canvas.drawText(invNum.take(12), MARGIN + 78f, y + 13f, bodyPaint)
                canvas.drawText(methodLabel.take(14), MARGIN + 158f, y + 13f, boldBodyPaint)
                canvas.drawText(pay.referenceNote.ifBlank { "—" }.take(40), MARGIN + 230f, y + 13f, mutedPaint)
                canvas.drawText(MoneyFormat.centsToDollars(pay.amountCents), rightX - 6f, y + 13f, rightBoldPaint)
                y += 18f
                canvas.drawLine(MARGIN, y, rightX, y, rulePaint)
            }
        }

        drawFooter(canvas, pageNum)
        doc.finishPage(page)

        val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
        val outFile = File(dir, "NME_Sales_Bookkeeper_${summary.period.name}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun printPdfFile(context: Context, pdfFile: File, jobName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val isDymoBadge = pdfFile.name.contains("DYMO_2_25x4", ignoreCase = true)
        val is4x6Label = pdfFile.name.contains("_4x6", ignoreCase = true)

        val adapter = object : PrintDocumentAdapter() {
            private var activeAttributes: PrintAttributes? = null

            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val changed = oldAttributes == null ||
                    oldAttributes.mediaSize != newAttributes.mediaSize ||
                    oldAttributes.minMargins != newAttributes.minMargins
                activeAttributes = newAttributes
                val pageCount = if (isDymoBadge || is4x6Label) {
                    countPdfPages(pdfFile).coerceAtLeast(1)
                } else {
                    PrintDocumentInfo.PAGE_COUNT_UNKNOWN
                }
                val info = PrintDocumentInfo.Builder(pdfFile.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pageCount)
                    .build()
                callback.onLayoutFinished(info, changed)
            }

            override fun onWrite(
                pages: Array<out PageRange>,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onWriteCancelled()
                    return
                }
                try {
                    if (isDymoBadge) {
                        writeAdaptiveDymoPdf(pdfFile, activeAttributes, destination)
                    } else {
                        FileInputStream(pdfFile).use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message)
                }
            }
        }

        val attrs = when {
            isDymoBadge -> EquipmentTagQrGenerator.buildPrintAttributes(EquipmentTagFormat.DYMO_2_25X4)
            is4x6Label -> EquipmentTagQrGenerator.buildPrintAttributes(EquipmentTagFormat.LABEL_4X6)
            else -> PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.NA_LETTER)
                .build()
        }
        printManager.print(jobName, adapter, attrs)
    }

    private fun countPdfPages(pdfFile: File): Int {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            renderer.pageCount
        } catch (_: Exception) {
            1
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    /**
     * Re-renders every page of a cached DYMO 2¼" x 4" PDF at high thermal DPI onto PdfDocument pages
     * whose dimensions match PrintAttributes.MediaSize 1:1 (auto-rotating 90° for portrait rolls
     * like 61.8 x 102.8 mm) so PrintSpooler/DYMO drivers never shrink it into a corner.
     */
    private fun writeAdaptiveDymoPdf(
        sourcePdf: File,
        attrs: PrintAttributes?,
        destination: ParcelFileDescriptor
    ) {
        val media = attrs?.mediaSize
        val margins = attrs?.minMargins
        val defaultW = (EquipmentTagQrGenerator.DYMO_MEDIA_WIDTH_MILS * 72f / 1000f).roundToInt()
        val defaultH = (EquipmentTagQrGenerator.DYMO_MEDIA_HEIGHT_MILS * 72f / 1000f).roundToInt()

        val pageWidthPt = media?.let { (it.widthMils * 72f / 1000f).roundToInt().coerceAtLeast(72) } ?: defaultW
        val pageHeightPt = media?.let { (it.heightMils * 72f / 1000f).roundToInt().coerceAtLeast(72) } ?: defaultH

        val transform = EquipmentTagQrGenerator.computeAdaptiveDymoTransform(
            pageWidthPt = pageWidthPt.toFloat(),
            pageHeightPt = pageHeightPt.toFloat(),
            marginLeftPt = (margins?.leftMils ?: 0) * 72f / 1000f,
            marginTopPt = (margins?.topMils ?: 0) * 72f / 1000f,
            marginRightPt = (margins?.rightMils ?: 0) * 72f / 1000f,
            marginBottomPt = (margins?.bottomMils ?: 0) * 72f / 1000f
        )

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val outDoc = PdfDocument()
        try {
            pfd = ParcelFileDescriptor.open(sourcePdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount.coerceAtLeast(1)
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                isFilterBitmap = true
            }
            val dstRect = RectF(
                transform.offsetX,
                transform.offsetY,
                transform.offsetX + transform.renderedWidthPt,
                transform.offsetY + transform.renderedHeightPt
            )

            for (pageIndex in 0 until totalPages) {
                var renderedBmp: Bitmap? = null
                try {
                    val srcPage = renderer.openPage(pageIndex)
                    // 4x scale = ~288–300 DPI matching DYMO LabelWriter 450 thermal print head
                    val bmpW = (srcPage.width * 4).coerceAtLeast(288)
                    val bmpH = (srcPage.height * 4).coerceAtLeast(162)
                    renderedBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888).apply {
                        eraseColor(Color.WHITE)
                    }
                    srcPage.render(renderedBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    srcPage.close()

                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, pageIndex + 1).create()
                    val outPage = outDoc.startPage(pageInfo)
                    val canvas = outPage.canvas
                    canvas.drawColor(Color.WHITE)
                    canvas.save()
                    if (transform.rotate90) {
                        canvas.translate(transform.pageWidthPt, 0f)
                        canvas.rotate(90f)
                    }
                    canvas.drawBitmap(renderedBmp, null, dstRect, bmpPaint)
                    canvas.restore()
                    outDoc.finishPage(outPage)
                } finally {
                    if (renderedBmp != null && !renderedBmp.isRecycled) renderedBmp.recycle()
                }
            }

            FileOutputStream(destination.fileDescriptor).use { out ->
                outDoc.writeTo(out)
            }
        } finally {
            outDoc.close()
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    internal fun buildEquipmentModelSummary(units: List<InvoiceEquipmentUnit>): String {
        if (units.isEmpty()) return ""
        val counts = LinkedHashMap<String, Int>()
        for (unit in units) {
            val label = unit.makeModel.trim().ifBlank { "Equipment" }
            counts[label] = (counts[label] ?: 0) + 1
        }
        return counts.entries.joinToString(", ") { (model, count) ->
            if (count > 1) "${count}× $model" else model
        }
    }

    private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
        val clean = text.trim()
        if (clean.isEmpty() || maxWidth <= 0f) return ""
        if (paint.measureText(clean) <= maxWidth) return clean
        val ellipsis = "…"
        val ellipsisW = paint.measureText(ellipsis)
        if (ellipsisW >= maxWidth) return ellipsis
        var lo = 0
        var hi = clean.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (paint.measureText(clean, 0, mid) + ellipsisW <= maxWidth) {
                lo = mid
            } else {
                hi = mid - 1
            }
        }
        return clean.substring(0, lo).trimEnd() + ellipsis
    }

    private fun wrapTextToLines(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxLines: Int = 2
    ): List<String> {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || maxWidth <= 0f || maxLines <= 0) return emptyList()
        if (paint.measureText(clean) <= maxWidth) return listOf(clean)

        val words = clean.split(" ")
        val result = mutableListOf<String>()
        var current = ""
        var idx = 0
        while (idx < words.size && result.size < maxLines) {
            val word = words[idx]
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = candidate
                idx++
            } else if (current.isEmpty()) {
                result.add(ellipsizeToWidth(word, paint, maxWidth))
                idx++
            } else {
                if (result.size == maxLines - 1) {
                    val remaining = (listOf(current) + words.subList(idx, words.size)).joinToString(" ")
                    result.add(ellipsizeToWidth(remaining, paint, maxWidth))
                    current = ""
                    break
                } else {
                    result.add(current)
                    current = ""
                }
            }
        }
        if (current.isNotEmpty() && result.size < maxLines) {
            result.add(current)
        }
        return result
    }
}
