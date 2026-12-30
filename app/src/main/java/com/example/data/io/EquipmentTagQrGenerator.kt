package com.example.data.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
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
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.resolvedEquipmentUnits
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

enum class EquipmentTagFormat(val label: String, val subtitle: String) {
    DYMO_2_25X4("DYMO 2¼×4\" Badge", "DYMO LabelWriter 450 • 61.8 × 102.8 mm (auto-rotates to fill badge)"),
    LABEL_4X6("4×6\" Tag Label", "Thermal / shipping label printer (4 × 6 in)"),
    US_LETTER_HANG_TAG("US Letter Hang Tag", "Cut-out tag + spare stub on 8.5 × 11 in")
}

data class ParsedEquipmentTag(
    val invoiceNumber: String,
    val jobNumber: String,
    val invoiceId: Long?,
    val equipmentIndex: Int? = null,
    val equipmentTotal: Int? = null
)

/**
 * Pure geometry description for placing the 4.0" x 2.25" (288 x 162 pt) DYMO name badge layout
 * onto whatever physical page dimensions Android's PrintManager / DYMO driver reports.
 */
data class AdaptiveDymoTransform(
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val rotate90: Boolean,
    val isFullSheet: Boolean,
    val canvasWidthPt: Float,
    val canvasHeightPt: Float,
    val offsetX: Float,
    val offsetY: Float,
    val scale: Float,
    val renderedWidthPt: Float,
    val renderedHeightPt: Float
)

/**
 * Generates scannable QR codes and printable shop-floor equipment repair tags
 * for North Main Equipment.
 *
 * PRIVACY INVARIANT:
 * Printed tags only display customer contact, equipment info, requested work,
 * optional tag banner note, and the QR link — never wholesale cost, margin,
 * markup, or internal shop-only notes.
 */
object EquipmentTagQrGenerator {

    private const val TAG_PREFIX = "NME-TAG"

    // Exact DYMO 30857 / 2-1/4" x 4" Name Badge roll size advertised by DYMO 450 drivers (61.8 x 102.8 mm)
    const val DYMO_MEDIA_WIDTH_MILS = 2433    // 61.8 mm in thousandths of an inch (portrait roll width)
    const val DYMO_MEDIA_HEIGHT_MILS = 4047   // 102.8 mm in thousandths of an inch (feed length)

    const val DYMO_WIDTH = 288                // 4.0 in at 72 dpi (logical horizontal badge width)
    const val DYMO_HEIGHT = 162               // 2.25 in at 72 dpi (logical horizontal badge height)
    private const val TAG_4X6_WIDTH = 288     // 4.0 in at 72 dpi
    private const val TAG_4X6_HEIGHT = 432    // 6.0 in at 72 dpi
    private const val LETTER_WIDTH = 612      // 8.5 in at 72 dpi
    private const val LETTER_HEIGHT = 792     // 11.0 in at 72 dpi

    private const val FOREST_COLOR = 0xFF263F30.toInt()   // #263F30
    private const val BROWN_COLOR = 0xFF674831.toInt()    // #674831
    private const val CREAM_BG = 0xFFF5EFDF.toInt()       // #F5EFDF
    private const val CHARCOAL = 0xFF202020.toInt()
    private const val MUTED_INK = 0xFF5C5850.toInt()
    private const val RULE_COLOR = 0xFFC4BAA2.toInt()
    private const val ALERT_FILL = 0xFFFEF3C7.toInt()
    private const val ALERT_INK = 0xFF92400E.toInt()

    private val forestColor = FOREST_COLOR
    private val brownColor = BROWN_COLOR
    private val creamBg = CREAM_BG
    private val charcoal = CHARCOAL
    private val mutedInk = MUTED_INK
    private val ruleColor = RULE_COLOR
    private val alertFill = ALERT_FILL
    private val alertInk = ALERT_INK

    /**
     * Computes exact rotation, uniform scale (keeping QR codes 100% square), and safe clearance
     * margins (including bottom lanyard-slot clearance) for ANY media size reported by Android's
     * PrintAttributes when printing a DYMO 2¼" × 4" Name Badge.
     */
    fun computeAdaptiveDymoTransform(
        pageWidthPt: Float,
        pageHeightPt: Float,
        marginLeftPt: Float = 0f,
        marginTopPt: Float = 0f,
        marginRightPt: Float = 0f,
        marginBottomPt: Float = 0f
    ): AdaptiveDymoTransform {
        val safeW = pageWidthPt.coerceAtLeast(72f)
        val safeH = pageHeightPt.coerceAtLeast(72f)
        val isFullSheet = minOf(safeW, safeH) > 340f

        if (isFullSheet) {
            // Printing a 2¼" x 4" tag on an 8.5" x 11" / A4 office sheet: keep exact 1:1 physical size
            val renderedW = DYMO_WIDTH.toFloat()
            val renderedH = DYMO_HEIGHT.toFloat()
            val offsetX = ((safeW - renderedW) / 2f).coerceAtLeast(18f)
            val offsetY = 48f.coerceAtMost((safeH - renderedH) / 2f).coerceAtLeast(18f)
            return AdaptiveDymoTransform(
                pageWidthPt = safeW,
                pageHeightPt = safeH,
                rotate90 = false,
                isFullSheet = true,
                canvasWidthPt = safeW,
                canvasHeightPt = safeH,
                offsetX = offsetX,
                offsetY = offsetY,
                scale = 1f,
                renderedWidthPt = renderedW,
                renderedHeightPt = renderedH
            )
        }

        // Thermal label roll (e.g., DYMO 450 61.8 x 102.8 mm = 175 x 291 pt portrait):
        // Auto-rotate 90° CW whenever pageWidth < pageHeight so the horizontal badge fills the 4" feed length.
        val rotate90 = safeW < safeH
        val canvasW = if (rotate90) safeH else safeW
        val canvasH = if (rotate90) safeW else safeH

        // Map hardware margins into rotated horizontal badge coordinates, clamped so quirky drivers
        // never crush a 2¼" badge, while always reserving ~16 pt at the bottom for the lanyard slot.
        val rawLeft = if (rotate90) marginTopPt else marginLeftPt
        val rawRight = if (rotate90) marginBottomPt else marginRightPt
        val rawTop = if (rotate90) marginRightPt else marginTopPt
        val rawBottom = if (rotate90) marginLeftPt else marginBottomPt

        val insetLeft = maxOf(6f, rawLeft).coerceAtMost(14f)
        val insetRight = maxOf(6f, rawRight).coerceAtMost(14f)
        val insetTop = maxOf(6f, rawTop).coerceAtMost(14f)
        val insetBottom = maxOf(16f, rawBottom).coerceAtMost(22f)

        val usableW = (canvasW - insetLeft - insetRight).coerceAtLeast(72f)
        val usableH = (canvasH - insetTop - insetBottom).coerceAtLeast(54f)

        val scale = minOf(usableW / DYMO_WIDTH.toFloat(), usableH / DYMO_HEIGHT.toFloat())
        val renderedW = DYMO_WIDTH * scale
        val renderedH = DYMO_HEIGHT * scale
        val offsetX = insetLeft + (usableW - renderedW) / 2f
        val offsetY = insetTop + (usableH - renderedH) / 2f

        return AdaptiveDymoTransform(
            pageWidthPt = safeW,
            pageHeightPt = safeH,
            rotate90 = rotate90,
            isFullSheet = false,
            canvasWidthPt = canvasW,
            canvasHeightPt = canvasH,
            offsetX = offsetX,
            offsetY = offsetY,
            scale = scale,
            renderedWidthPt = renderedW,
            renderedHeightPt = renderedH
        )
    }

    /**
     * Builds the recommended PrintAttributes for a given EquipmentTagFormat.
     * For DYMO_2_25X4, requests the exact portrait 61.8 x 102.8 mm (2433 x 4047 mils) size
     * so Android PrintSpooler matches the DYMO LabelWriter 450 name badge roll directly.
     */
    fun buildPrintAttributes(format: EquipmentTagFormat): PrintAttributes {
        val builder = PrintAttributes.Builder()
        when (format) {
            EquipmentTagFormat.DYMO_2_25X4 -> {
                val dymoBadge = PrintAttributes.MediaSize(
                    "DYMO_30857",
                    "DYMO 61.8 × 102.8 mm (2¼ × 4 in)",
                    DYMO_MEDIA_WIDTH_MILS,
                    DYMO_MEDIA_HEIGHT_MILS
                )
                builder
                    .setMediaSize(dymoBadge)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
                    .setResolution(PrintAttributes.Resolution("DYMO_300DPI", "300 dpi", 300, 300))
            }
            EquipmentTagFormat.LABEL_4X6 -> {
                val label4x6 = PrintAttributes.MediaSize(
                    "LABEL_4X6",
                    "4 × 6 in Tag Label",
                    4000,
                    6000
                )
                builder
                    .setMediaSize(label4x6)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            }
            EquipmentTagFormat.US_LETTER_HANG_TAG -> {
                builder.setMediaSize(PrintAttributes.MediaSize.NA_LETTER)
            }
        }
        return builder.build()
    }

    /**
     * Resolves a deduplicated, sorted list of valid 0-based equipment unit indices to print/export.
     * Supports printing a single tag, any custom subset of tags, or all tags on the invoice.
     */
    fun resolveTargetUnitIndices(
        totalUnits: Int,
        unitIndices: List<Int>? = null,
        unitIndex: Int? = 0
    ): List<Int> {
        val safeTotal = totalUnits.coerceAtLeast(1)
        if (unitIndices != null) {
            val cleaned = unitIndices
                .mapNotNull { it.takeIf { idx -> idx in 0 until safeTotal } }
                .distinct()
                .sorted()
            if (cleaned.isNotEmpty()) return cleaned
        }
        return if (unitIndex == null) {
            (0 until safeTotal).toList()
        } else {
            listOf(unitIndex.coerceIn(0, safeTotal - 1))
        }
    }

    /**
     * Resolves the prominent banner text printed at the top of a repair tag.
     * When an equipment unit is marked done, prefixes "COMPLETED" so technicians and
     * counter staff can spot finished equipment immediately.
     */
    fun resolveEffectiveTagBanner(
        unit: InvoiceEquipmentUnit,
        fallbackBanner: String = ""
    ): String {
        val alert = unit.tagAlertBanner.trim().ifBlank { fallbackBanner.trim() }
        return when {
            unit.isCompleted && alert.isNotBlank() -> "COMPLETED • ${alert.uppercase()}"
            unit.isCompleted -> "COMPLETED"
            else -> alert
        }
    }

    /**
     * Sends one tag, a custom subset of tags ([unitIndices]), or ALL equipment tags on the invoice
     * straight to Android's PrintManager with a dynamic PrintDocumentAdapter that re-renders the
     * vector PDF inside onWrite() to match the exact PrintAttributes.MediaSize chosen by the driver.
     */
    fun printEquipmentTagDirectly(
        context: Context,
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        format: EquipmentTagFormat = EquipmentTagFormat.DYMO_2_25X4,
        tagBannerNote: String = "",
        unitIndex: Int? = 0,
        unitIndices: List<Int>? = null
    ) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val units = invoice.resolvedEquipmentUnits()
        val totalUnits = units.size.coerceAtLeast(1)
        val targetIndices = resolveTargetUnitIndices(totalUnits, unitIndices, unitIndex)

        val safeJob = invoice.jobNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val jobName = when {
            targetIndices.size == totalUnits && totalUnits > 1 ->
                "NME All $totalUnits Tags ${invoice.jobNumber} (${invoice.invoiceNumber})"
            targetIndices.size > 1 ->
                "NME ${targetIndices.size} of $totalUnits Tags ${invoice.jobNumber} (${invoice.invoiceNumber})"
            totalUnits > 1 ->
                "NME Tag ${targetIndices.first() + 1} of $totalUnits ${invoice.jobNumber} (${invoice.invoiceNumber})"
            else -> "NME Tag ${invoice.jobNumber} (${invoice.invoiceNumber})"
        }
        val docName = when {
            targetIndices.size == totalUnits && totalUnits > 1 -> "NME_Tags_All_${totalUnits}_${safeJob}.pdf"
            targetIndices.size > 1 -> "NME_Tags_${targetIndices.size}_of_${totalUnits}_${safeJob}.pdf"
            totalUnits > 1 -> "NME_Tag_${targetIndices.first() + 1}_of_${totalUnits}_${safeJob}.pdf"
            else -> "NME_Tag_${safeJob}.pdf"
        }
        val cleanBanner = tagBannerNote.trim()
        val appContext = context.applicationContext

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
                    oldAttributes.minMargins != newAttributes.minMargins ||
                    oldAttributes.colorMode != newAttributes.colorMode
                activeAttributes = newAttributes
                val info = PrintDocumentInfo.Builder(docName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(targetIndices.size)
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

                val attrs = activeAttributes ?: buildPrintAttributes(format)
                val media = attrs.mediaSize
                val margins = attrs.minMargins

                val defaultW = when (format) {
                    EquipmentTagFormat.DYMO_2_25X4 -> (DYMO_MEDIA_WIDTH_MILS * 72f / 1000f).roundToInt()
                    EquipmentTagFormat.LABEL_4X6 -> TAG_4X6_WIDTH
                    EquipmentTagFormat.US_LETTER_HANG_TAG -> LETTER_WIDTH
                }
                val defaultH = when (format) {
                    EquipmentTagFormat.DYMO_2_25X4 -> (DYMO_MEDIA_HEIGHT_MILS * 72f / 1000f).roundToInt()
                    EquipmentTagFormat.LABEL_4X6 -> TAG_4X6_HEIGHT
                    EquipmentTagFormat.US_LETTER_HANG_TAG -> LETTER_HEIGHT
                }

                val pageWidthPt = media?.let { (it.widthMils * 72f / 1000f).roundToInt().coerceAtLeast(72) } ?: defaultW
                val pageHeightPt = media?.let { (it.heightMils * 72f / 1000f).roundToInt().coerceAtLeast(72) } ?: defaultH

                val mLeftPt = (margins?.leftMils ?: 0) * 72f / 1000f
                val mTopPt = (margins?.topMils ?: 0) * 72f / 1000f
                val mRightPt = (margins?.rightMils ?: 0) * 72f / 1000f
                val mBottomPt = (margins?.bottomMils ?: 0) * 72f / 1000f

                val logoBitmap = if (format == EquipmentTagFormat.DYMO_2_25X4) {
                    null
                } else {
                    runCatching {
                        BitmapFactory.decodeResource(appContext.resources, R.drawable.nme_logo)
                    }.getOrNull()
                }

                val doc = PdfDocument()
                val bitmapsToRecycle = mutableListOf<Bitmap>()
                try {
                    targetIndices.forEachIndexed { pageIdx, idx ->
                        val unit = units[idx]
                        val unitNumber = idx + 1
                        val unitBanner = resolveEffectiveTagBanner(unit, cleanBanner)
                        val payload = buildTagPayload(invoice, unitNumber, totalUnits)
                        val qrBitmap = generateQrBitmap(payload, 512)
                        bitmapsToRecycle += qrBitmap

                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, pageIdx + 1).create()
                        val page = doc.startPage(pageInfo)
                        val canvas = page.canvas
                        canvas.drawColor(Color.WHITE)

                        when (format) {
                            EquipmentTagFormat.DYMO_2_25X4 -> {
                                val transform = computeAdaptiveDymoTransform(
                                    pageWidthPt = pageWidthPt.toFloat(),
                                    pageHeightPt = pageHeightPt.toFloat(),
                                    marginLeftPt = mLeftPt,
                                    marginTopPt = mTopPt,
                                    marginRightPt = mRightPt,
                                    marginBottomPt = mBottomPt
                                )
                                canvas.save()
                                if (transform.rotate90) {
                                    canvas.translate(transform.pageWidthPt, 0f)
                                    canvas.rotate(90f)
                                }
                                if (transform.isFullSheet) {
                                    val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.rgb(120, 120, 120)
                                        style = Paint.Style.STROKE
                                        strokeWidth = 0.8f
                                        pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
                                    }
                                    canvas.drawRect(
                                        RectF(
                                            transform.offsetX - 3f,
                                            transform.offsetY - 3f,
                                            transform.offsetX + transform.renderedWidthPt + 3f,
                                            transform.offsetY + transform.renderedHeightPt + 3f
                                        ),
                                        dashPaint
                                    )
                                }
                                canvas.translate(transform.offsetX, transform.offsetY)
                                canvas.scale(transform.scale, transform.scale)
                                drawDymoThermalNameTag(
                                    canvas = canvas,
                                    settings = settings,
                                    invoice = invoice,
                                    unit = unit,
                                    unitNumber = unitNumber,
                                    totalUnits = totalUnits,
                                    qrBitmap = qrBitmap,
                                    tagBannerNote = unitBanner
                                )
                                canvas.restore()
                            }

                            EquipmentTagFormat.LABEL_4X6 -> {
                                val rotateToPortrait = pageWidthPt > pageHeightPt
                                val drawW = if (rotateToPortrait) pageHeightPt.toFloat() else pageWidthPt.toFloat()
                                val drawH = if (rotateToPortrait) pageWidthPt.toFloat() else pageHeightPt.toFloat()
                                val scale = minOf(drawW / TAG_4X6_WIDTH.toFloat(), drawH / TAG_4X6_HEIGHT.toFloat())
                                val offsetX = (drawW - TAG_4X6_WIDTH * scale) / 2f
                                val offsetY = (drawH - TAG_4X6_HEIGHT * scale) / 2f

                                canvas.save()
                                if (rotateToPortrait) {
                                    canvas.translate(pageWidthPt.toFloat(), 0f)
                                    canvas.rotate(90f)
                                }
                                canvas.translate(offsetX, offsetY)
                                canvas.scale(scale, scale)
                                drawShopTagCard(
                                    canvas = canvas,
                                    bounds = RectF(10f, 10f, TAG_4X6_WIDTH - 10f, TAG_4X6_HEIGHT - 10f),
                                    settings = settings,
                                    invoice = invoice,
                                    unit = unit,
                                    unitNumber = unitNumber,
                                    totalUnits = totalUnits,
                                    qrBitmap = qrBitmap,
                                    logoBitmap = logoBitmap,
                                    tagBannerNote = unitBanner,
                                    drawHangHole = true
                                )
                                canvas.restore()
                            }

                            EquipmentTagFormat.US_LETTER_HANG_TAG -> {
                                val scale = minOf(
                                    pageWidthPt.toFloat() / LETTER_WIDTH.toFloat(),
                                    pageHeightPt.toFloat() / LETTER_HEIGHT.toFloat()
                                )
                                val offsetX = (pageWidthPt - LETTER_WIDTH * scale) / 2f
                                val offsetY = (pageHeightPt - LETTER_HEIGHT * scale) / 2f
                                canvas.save()
                                canvas.translate(offsetX, offsetY)
                                canvas.scale(scale, scale)
                                drawUsLetterHangTagSheet(
                                    canvas = canvas,
                                    settings = settings,
                                    invoice = invoice,
                                    unit = unit,
                                    unitNumber = unitNumber,
                                    totalUnits = totalUnits,
                                    qrBitmap = qrBitmap,
                                    logoBitmap = logoBitmap,
                                    tagBannerNote = unitBanner
                                )
                                canvas.restore()
                            }
                        }

                        doc.finishPage(page)
                    }

                    FileOutputStream(destination.fileDescriptor).use { out ->
                        doc.writeTo(out)
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message ?: "Failed to render equipment tag for printing.")
                } finally {
                    doc.close()
                    bitmapsToRecycle.forEach { if (!it.isRecycled) it.recycle() }
                    if (logoBitmap != null && !logoBitmap.isRecycled) logoBitmap.recycle()
                }
            }
        }

        printManager.print(jobName, adapter, buildPrintAttributes(format))
    }

    /**
     * Produces the exact shop-visible text rendered on a printed Equipment QR Tag for [unitIndex].
     * Displays the specific piece of equipment, its unit number out of total, total equipment count
     * on the invoice, and that unit's dedicated "Work To Be Done" notes.
     * Strictly excludes wholesale cost, markup, margin, and internal shop-only notes.
     */
    fun buildEquipmentTagSummary(
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        tagBannerNote: String = "",
        unitIndex: Int = 0
    ): String = buildString {
        val units = invoice.resolvedEquipmentUnits()
        val safeIdx = unitIndex.coerceIn(0, units.lastIndex)
        val unit = units[safeIdx]
        val unitNumber = safeIdx + 1
        val totalUnits = units.size

        val effectiveBanner = resolveEffectiveTagBanner(unit, tagBannerNote)
        appendLine(settings.businessName.ifBlank { "North Main Equipment" })
        if (unit.isCompleted) appendLine("Status: COMPLETED")
        if (effectiveBanner.isNotBlank()) appendLine("ALERT: ${effectiveBanner.uppercase()}")
        appendLine("Customer: ${invoice.customerName.ifBlank { "Walk-In Customer" }}")
        if (invoice.customerPhone.isNotBlank()) appendLine("Phone: ${invoice.customerPhone.trim()}")
        appendLine("Equipment Count: Unit $unitNumber of $totalUnits ($totalUnits Total Equipment on Invoice)")
        appendLine(
            "Equipment: ${unit.makeModel.ifBlank { "—" }}" +
                if (unit.serialNumber.isNotBlank()) " (S/N: ${unit.serialNumber})" else ""
        )
        appendLine("Work To Be Done: ${unit.workToBeDone.ifBlank { "—" }}")
        appendLine("QR Payload: ${buildTagPayload(invoice, unitNumber, totalUnits)}")
    }

    fun buildTagPayload(
        invoice: JobInvoiceEntity,
        unitNumber: Int = 1,
        totalUnits: Int = 1
    ): String {
        val invNum = invoice.invoiceNumber.trim().replace("|", "")
        val jobNum = invoice.jobNumber.trim().replace("|", "")
        val base = "$TAG_PREFIX|INV:$invNum|JOB:$jobNum|ID:${invoice.id}"
        return if (totalUnits > 1) "$base|EQ:$unitNumber/$totalUnits" else base
    }

    fun parseTagPayload(raw: String): ParsedEquipmentTag? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("$TAG_PREFIX|", ignoreCase = true)) return null
        val parts = trimmed.split("|")
        var invNum = ""
        var jobNum = ""
        var invId: Long? = null
        var equipIndex: Int? = null
        var equipTotal: Int? = null
        for (part in parts.drop(1)) {
            when {
                part.startsWith("INV:", ignoreCase = true) -> invNum = part.substringAfter(":").trim()
                part.startsWith("JOB:", ignoreCase = true) -> jobNum = part.substringAfter(":").trim()
                part.startsWith("ID:", ignoreCase = true) -> invId = part.substringAfter(":").trim().toLongOrNull()
                part.startsWith("EQ:", ignoreCase = true) -> {
                    val eqSpec = part.substringAfter(":").trim()
                    val nums = eqSpec.split("/")
                    if (nums.size == 2) {
                        equipIndex = nums[0].trim().toIntOrNull()
                        equipTotal = nums[1].trim().toIntOrNull()
                    }
                }
            }
        }
        if (invNum.isBlank() && jobNum.isBlank() && invId == null) return null
        return ParsedEquipmentTag(
            invoiceNumber = invNum,
            jobNumber = jobNum,
            invoiceId = invId,
            equipmentIndex = equipIndex,
            equipmentTotal = equipTotal
        )
    }

    /**
     * Resolves a scanned QR payload (or manually entered Invoice # / Job #) directly to the matching invoice.
     * Matches invoiceNumber -> jobNumber -> local ID so printed tags continue working after backup/cloud restore.
     */
    fun findMatchingInvoice(rawScan: String, invoices: List<JobInvoiceEntity>): JobInvoiceEntity? {
        val cleaned = rawScan.trim()
        if (cleaned.isEmpty()) return null

        val parsed = parseTagPayload(cleaned)
        if (parsed != null) {
            if (parsed.invoiceNumber.isNotBlank()) {
                invoices.firstOrNull { it.invoiceNumber.equals(parsed.invoiceNumber, ignoreCase = true) }
                    ?.let { return it }
            }
            if (parsed.jobNumber.isNotBlank()) {
                invoices.firstOrNull { it.jobNumber.equals(parsed.jobNumber, ignoreCase = true) }
                    ?.let { return it }
            }
            if (parsed.invoiceId != null) {
                invoices.firstOrNull { it.id == parsed.invoiceId }?.let { return it }
            }
            return null
        }

        // Manual fallback: user typed or scanned an Invoice # or Job # directly
        return invoices.firstOrNull {
            it.invoiceNumber.equals(cleaned, ignoreCase = true) ||
                it.jobNumber.equals(cleaned, ignoreCase = true)
        } ?: cleaned.toLongOrNull()?.let { numId ->
            invoices.firstOrNull { it.id == numId }
        }
    }

    /**
     * Produces a sharp black-on-white QR Bitmap with Medium error correction (15% recovery)
     * so shop tags stay scannable even with grease, dust, or scuffs.
     */
    fun generateQrBitmap(payload: String, sizePx: Int = 512): Bitmap {
        val safeSize = sizePx.coerceIn(128, 1024)
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, safeSize, safeSize, hints)
        val pixels = IntArray(safeSize * safeSize)
        for (y in 0 until safeSize) {
            val offset = y * safeSize
            for (x in 0 until safeSize) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, safeSize, 0, 0, safeSize, safeSize)
        }
    }

    /**
     * Generates a printable Equipment QR Tag PDF file for in-app preview, saving, or sharing.
     * Pass [unitIndices] to print one, a custom subset, or all equipment units on the invoice.
     */
    fun generateEquipmentTagPdf(
        context: Context,
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        format: EquipmentTagFormat = EquipmentTagFormat.DYMO_2_25X4,
        tagBannerNote: String = "",
        unitIndex: Int? = 0,
        unitIndices: List<Int>? = null
    ): File {
        val units = invoice.resolvedEquipmentUnits()
        val totalUnits = units.size.coerceAtLeast(1)
        val targetIndices = resolveTargetUnitIndices(totalUnits, unitIndices, unitIndex)
        val fallbackBanner = tagBannerNote.trim()

        val logoBitmap = if (format == EquipmentTagFormat.DYMO_2_25X4) {
            null // Thermal B&W name tags use crisp high-contrast black text instead of color logos
        } else {
            runCatching {
                BitmapFactory.decodeResource(context.resources, R.drawable.nme_logo)
            }.getOrNull()
        }

        val doc = PdfDocument()
        val bitmapsToRecycle = mutableListOf<Bitmap>()
        try {
            targetIndices.forEachIndexed { pageIdx, idx ->
                val unit = units[idx]
                val unitNumber = idx + 1
                val unitBanner = resolveEffectiveTagBanner(unit, fallbackBanner)
                val payload = buildTagPayload(invoice, unitNumber, totalUnits)
                val qrBitmap = generateQrBitmap(payload, 512)
                bitmapsToRecycle += qrBitmap

                when (format) {
                    EquipmentTagFormat.DYMO_2_25X4 -> {
                        val pageInfo = PdfDocument.PageInfo.Builder(DYMO_WIDTH, DYMO_HEIGHT, pageIdx + 1).create()
                        val page = doc.startPage(pageInfo)
                        drawDymoThermalNameTag(
                            canvas = page.canvas,
                            settings = settings,
                            invoice = invoice,
                            unit = unit,
                            unitNumber = unitNumber,
                            totalUnits = totalUnits,
                            qrBitmap = qrBitmap,
                            tagBannerNote = unitBanner
                        )
                        doc.finishPage(page)
                    }

                    EquipmentTagFormat.LABEL_4X6 -> {
                        val pageInfo = PdfDocument.PageInfo.Builder(TAG_4X6_WIDTH, TAG_4X6_HEIGHT, pageIdx + 1).create()
                        val page = doc.startPage(pageInfo)
                        drawShopTagCard(
                            canvas = page.canvas,
                            bounds = RectF(10f, 10f, TAG_4X6_WIDTH - 10f, TAG_4X6_HEIGHT - 10f),
                            settings = settings,
                            invoice = invoice,
                            unit = unit,
                            unitNumber = unitNumber,
                            totalUnits = totalUnits,
                            qrBitmap = qrBitmap,
                            logoBitmap = logoBitmap,
                            tagBannerNote = unitBanner,
                            drawHangHole = true
                        )
                        doc.finishPage(page)
                    }

                    EquipmentTagFormat.US_LETTER_HANG_TAG -> {
                        val pageInfo = PdfDocument.PageInfo.Builder(LETTER_WIDTH, LETTER_HEIGHT, pageIdx + 1).create()
                        val page = doc.startPage(pageInfo)
                        drawUsLetterHangTagSheet(
                            canvas = page.canvas,
                            settings = settings,
                            invoice = invoice,
                            unit = unit,
                            unitNumber = unitNumber,
                            totalUnits = totalUnits,
                            qrBitmap = qrBitmap,
                            logoBitmap = logoBitmap,
                            tagBannerNote = unitBanner
                        )
                        doc.finishPage(page)
                    }
                }
            }

            val dir = File(context.cacheDir, "pdfs").apply { mkdirs() }
            val safeJob = invoice.jobNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val suffix = when (format) {
                EquipmentTagFormat.DYMO_2_25X4 -> "DYMO_2_25x4"
                EquipmentTagFormat.LABEL_4X6 -> "4x6"
                EquipmentTagFormat.US_LETTER_HANG_TAG -> "Letter"
            }
            val unitTag = when {
                targetIndices.size == totalUnits && totalUnits > 1 -> "_All_${totalUnits}"
                targetIndices.size > 1 -> "_Selected_${targetIndices.size}_of_${totalUnits}"
                totalUnits > 1 -> "_Unit_${targetIndices.first() + 1}_of_${totalUnits}"
                else -> ""
            }
            val file = File(dir, "NME_Tag_${safeJob}${unitTag}_${suffix}.pdf")
            FileOutputStream(file).use { out -> doc.writeTo(out) }
            return file
        } finally {
            doc.close()
            bitmapsToRecycle.forEach { if (!it.isRecycled) it.recycle() }
            if (logoBitmap != null && !logoBitmap.isRecycled) logoBitmap.recycle()
        }
    }

    private fun drawUsLetterHangTagSheet(
        canvas: Canvas,
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        unit: InvoiceEquipmentUnit,
        unitNumber: Int,
        totalUnits: Int,
        qrBitmap: Bitmap,
        logoBitmap: Bitmap?,
        tagBannerNote: String
    ) {
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedInk
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(140, 140, 140)
            style = Paint.Style.STROKE
            strokeWidth = 1f
            pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
        }

        canvas.drawText(
            "CUT ALONG DASHED LINE — PUNCH HOLE AT TOP TO ATTACH TO EQUIPMENT (UNIT $unitNumber OF $totalUnits • $totalUnits TOTAL)",
            42f,
            30f,
            guidePaint
        )

        val tagLeft = (LETTER_WIDTH - 320f) / 2f
        val tagTop = 44f
        val tagBounds = RectF(tagLeft, tagTop, tagLeft + 320f, tagTop + 470f)
        canvas.drawRect(
            RectF(tagBounds.left - 4f, tagBounds.top - 4f, tagBounds.right + 4f, tagBounds.bottom + 4f),
            dashPaint
        )
        drawShopTagCard(
            canvas = canvas,
            bounds = tagBounds,
            settings = settings,
            invoice = invoice,
            unit = unit,
            unitNumber = unitNumber,
            totalUnits = totalUnits,
            qrBitmap = qrBitmap,
            logoBitmap = logoBitmap,
            tagBannerNote = tagBannerNote,
            drawHangHole = true
        )

        val foldY = 548f
        canvas.drawLine(40f, foldY, LETTER_WIDTH - 40f, foldY, dashPaint)
        canvas.drawText(
            "SHOP BENCH / PARTS BIN STUB — UNIT $unitNumber OF $totalUnits ($totalUnits TOTAL ON INVOICE)",
            42f,
            foldY + 18f,
            guidePaint
        )

        val stubBounds = RectF(42f, foldY + 28f, LETTER_WIDTH - 42f, LETTER_HEIGHT - 36f)
        drawPartsStubCard(
            canvas = canvas,
            bounds = stubBounds,
            settings = settings,
            invoice = invoice,
            unit = unit,
            unitNumber = unitNumber,
            totalUnits = totalUnits,
            qrBitmap = qrBitmap,
            tagBannerNote = tagBannerNote
        )
    }

    /**
     * Large-print, high-contrast direct-thermal monochrome (pure #000000 on #FFFFFF) layout
     * designed in 288 x 162 pt (4.0" x 2.25") coordinates for easy readability at arm's length
     * by 60+ and 80+ year-old technicians. Scaled edge-to-edge by AdaptiveDymoTransform to fill
     * DYMO LabelWriter 450 2¼" x 4" Name Badges while clearing the bottom lanyard slot.
     */
    private fun drawDymoThermalNameTag(
        canvas: Canvas,
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        unit: InvoiceEquipmentUnit,
        unitNumber: Int,
        totalUnits: Int,
        qrBitmap: Bitmap,
        tagBannerNote: String
    ) {
        val margin = 1.5f
        val left = margin
        val top = margin
        val right = DYMO_WIDTH - margin
        val bottom = DYMO_HEIGHT - margin

        val bgWhite = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val solidBlack = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
        }
        val boxBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.3f
        }
        val thinRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }
        val qrPaint = Paint().apply {
            isFilterBitmap = false
            isDither = false
        }

        // Pure white background + heavy crisp thermal outer frame
        canvas.drawRect(0f, 0f, DYMO_WIDTH.toFloat(), DYMO_HEIGHT.toFloat(), bgWhite)
        canvas.drawRoundRect(RectF(left, top, right, bottom), 3.5f, 3.5f, borderPaint)

        val pad = 4.0f
        val contentLeft = left + pad
        val contentRight = right - pad
        val contentWidth = contentRight - contentLeft
        var y = top + 3.0f

        // Top header: HUGE BOLD Customer Name + Phone Number (no Invoice/Job # clutter) + UNIT X OF Y pill
        val unitBadgeText = "UNIT $unitNumber OF $totalUnits"
        val unitPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11.0f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val badgeW = (unitPillPaint.measureText(unitBadgeText) + 11f).coerceAtLeast(72f)
        val badgeRect = RectF(contentRight - badgeW, y, contentRight, y + 17.5f)
        canvas.drawRoundRect(badgeRect, 3f, 3f, solidBlack)
        canvas.drawText(unitBadgeText, badgeRect.centerX(), y + 13.0f, unitPillPaint)

        val custName = invoice.customerName.ifBlank { "Walk-In" }
        val custPhone = invoice.customerPhone.trim()
        val nameMaxW = (badgeRect.left - contentLeft - 5f).coerceAtLeast(115f)
        val custNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = fitSingleLineTextSize(
                text = custName,
                paint = this,
                maxWidth = nameMaxW,
                preferredSize = 17.5f,
                minSize = 13.0f
            )
        }
        canvas.drawText(
            truncateText(custName, custNamePaint, nameMaxW),
            contentLeft,
            y + 15.2f,
            custNamePaint
        )
        y += 19.5f

        if (custPhone.isNotBlank()) {
            val custPhonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textSize = fitSingleLineTextSize(
                    text = custPhone,
                    paint = this,
                    maxWidth = contentWidth,
                    preferredSize = 15.0f,
                    minSize = 12.0f
                )
            }
            canvas.drawText(
                truncateText(custPhone, custPhonePaint, contentWidth),
                contentLeft,
                y + 12.8f,
                custPhonePaint
            )
            y += 16.0f
        }

        canvas.drawLine(left, y, right, y, borderPaint)
        y += 3.0f

        // Optional inverted black/white high-contrast thermal status/alert strip (e.g. COMPLETED)
        if (tagBannerNote.isNotBlank()) {
            val bannerH = 16.0f
            canvas.drawRect(contentLeft, y, contentRight, y + bannerH, solidBlack)
            val bannerText = tagBannerNote.uppercase()
            val bannerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                textSize = fitSingleLineTextSize(
                    text = bannerText,
                    paint = this,
                    maxWidth = contentWidth - 8f,
                    preferredSize = 10.8f,
                    minSize = 9.0f
                )
            }
            canvas.drawText(
                truncateText(bannerText, bannerTextPaint, contentWidth - 8f),
                (contentLeft + contentRight) / 2f,
                y + 11.8f,
                bannerTextPaint
            )
            y += bannerH + 3.0f
        }

        // Right column: razor-sharp QR code sized to fit cleanly below header & banner
        val bodyBottom = bottom - 3.5f
        val availBodyH = (bodyBottom - y).coerceAtLeast(66f)
        val qrSize = when {
            availBodyH < 102f -> 56f
            availBodyH < 118f -> 62f
            else -> 68f
        }
        val qrLeft = contentRight - qrSize
        val qrTop = y
        val qrRect = RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize)
        canvas.drawBitmap(qrBitmap, null, qrRect, qrPaint)
        canvas.drawRect(qrRect, thinRulePaint)

        // Bold high-legibility captions underneath QR code (Scan label + Total Equipment Count + Date)
        val qrCapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val qrTotalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val qrDatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        var qrInfoY = qrRect.bottom + 9.8f
        if (qrInfoY <= bodyBottom - 1f) {
            canvas.drawText("SCAN TAG", qrRect.centerX(), qrInfoY, qrCapPaint)
            qrInfoY += 11.2f
        }
        val totalEquipLabel = if (totalUnits > 1) "$totalUnits TOTAL" else "1 EQUIP"
        if (qrInfoY <= bodyBottom - 1f) {
            val pillTop = qrInfoY - 8.8f
            val pillBottom = qrInfoY + 2.4f
            canvas.drawRoundRect(
                RectF(qrLeft + 1f, pillTop, contentRight - 1f, pillBottom),
                2.5f,
                2.5f,
                boxBorderPaint
            )
            canvas.drawText(totalEquipLabel, qrRect.centerX(), qrInfoY, qrTotalPaint)
            qrInfoY += 12.5f
        }
        if (qrInfoY <= bodyBottom - 0.5f) {
            canvas.drawText(
                truncateText(MoneyFormat.formatDateShort(invoice.createdAtMillis), qrDatePaint, qrSize + 4f),
                qrRect.centerX(),
                qrInfoY,
                qrDatePaint
            )
        }

        // Left column: ALL-BOLD large-print Equipment Make/Model and Auto-Sized Work Notes
        val leftColWidth = (qrLeft - contentLeft - 6f).coerceAtLeast(145f)
        val equipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12.6f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val workHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        var ly = y + 11.4f
        val equipLine = buildString {
            append(unit.makeModel.ifBlank { "Equipment #$unitNumber" })
            if (unit.serialNumber.isNotBlank()) append(" (S/N ${unit.serialNumber})")
        }
        val maxEquipLines = if (availBodyH >= 104f) 2 else 1
        val equipLines = wrapText(equipLine, equipPaint, leftColWidth, maxLines = maxEquipLines)
        equipLines.forEachIndexed { idx, line ->
            canvas.drawText(line, contentLeft, ly, equipPaint)
            ly += if (idx == equipLines.lastIndex) 4.5f else 13.8f
        }

        // Framed WORK TO BE DONE box filling all remaining left-column height cleanly
        val workRect = RectF(contentLeft, ly, contentLeft + leftColWidth, bodyBottom)
        canvas.drawRoundRect(workRect, 3f, 3f, boxBorderPaint)

        val workPadX = 4.5f
        val workInnerWidth = (leftColWidth - workPadX * 2f).coerceAtLeast(80f)
        val headerBaselineY = workRect.top + 10.8f
        val workLabel = if (totalUnits > 1) {
            "WORK (UNIT $unitNumber OF $totalUnits):"
        } else {
            "WORK TO BE DONE:"
        }
        canvas.drawText(
            truncateText(workLabel, workHeaderPaint, workInnerWidth),
            workRect.left + workPadX,
            headerBaselineY,
            workHeaderPaint
        )
        val workBodyTop = headerBaselineY + 3.2f
        canvas.drawLine(workRect.left + 3f, workBodyTop - 1f, workRect.right - 3f, workBodyTop - 1f, thinRulePaint)

        val workText = buildString {
            if (unit.workToBeDone.isNotBlank()) append(unit.workToBeDone.trim())
            if (totalUnits == 1 && invoice.repairDescription.isNotBlank()) {
                if (isNotEmpty()) append(" • ")
                append(invoice.repairDescription.trim())
            }
        }
        val workBodyAvailH = (workRect.bottom - workBodyTop - 2.5f).coerceAtLeast(16f)
        if (workText.isNotBlank()) {
            val workBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val fitted = fitWrappedText(
                text = workText,
                paint = workBodyPaint,
                maxWidth = workInnerWidth,
                maxHeight = workBodyAvailH,
                candidateSizes = floatArrayOf(14.0f, 13.0f, 12.0f, 11.0f, 10.5f, 10.0f),
                lineStepMultiplier = 1.15f
            )
            workBodyPaint.textSize = fitted.textSize
            var wy = workBodyTop + fitted.textSize * 0.96f
            fitted.lines.forEach { line ->
                if (wy <= workRect.bottom - 1.5f) {
                    canvas.drawText(line, workRect.left + workPadX, wy, workBodyPaint)
                    wy += fitted.lineStep
                }
            }
        } else {
            // Bold, generous pen write-in lines if technician fills by hand
            var lineY = workBodyTop + 15f
            while (lineY < workRect.bottom - 5f) {
                canvas.drawLine(workRect.left + workPadX, lineY, workRect.right - workPadX, lineY, thinRulePaint)
                lineY += 16f
            }
        }
    }

    private fun drawShopTagCard(
        canvas: Canvas,
        bounds: RectF,
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        unit: InvoiceEquipmentUnit,
        unitNumber: Int,
        totalUnits: Int,
        qrBitmap: Bitmap,
        logoBitmap: Bitmap?,
        tagBannerNote: String,
        drawHangHole: Boolean
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
        }
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ruleColor
            style = Paint.Style.STROKE
            strokeWidth = 1.0f
        }

        // White tag background + crisp forest green border
        fillPaint.color = Color.WHITE
        canvas.drawRoundRect(bounds, 8f, 8f, fillPaint)
        canvas.drawRoundRect(bounds, 8f, 8f, borderPaint)

        val pad = 11f
        val innerLeft = bounds.left + pad
        val innerRight = bounds.right - pad
        val innerWidth = innerRight - innerLeft
        var y = bounds.top + 7f

        // Optional hang-tag punch hole guide centered at top
        if (drawHangHole) {
            val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedInk
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
            canvas.drawCircle(bounds.centerX(), y + 6.5f, 6f, holePaint)
            y += 17f
        }

        // Top forest-green header bar with NME emblem & business contact
        val headerHeight = 42f
        val headerRect = RectF(bounds.left + 2f, y, bounds.right - 2f, y + headerHeight)
        fillPaint.color = forestColor
        canvas.drawRect(headerRect, fillPaint)

        var textStartX = innerLeft
        if (logoBitmap != null) {
            val logoH = 32f
            val logoW = logoH * (logoBitmap.width.toFloat() / logoBitmap.height.coerceAtLeast(1).toFloat())
            val dst = Rect(
                innerLeft.toInt(),
                (y + 5f).toInt(),
                (innerLeft + logoW).toInt(),
                (y + 5f + logoH).toInt()
            )
            canvas.drawBitmap(logoBitmap, null, dst, null)
            textStartX = innerLeft + logoW + 8f
        }

        val headerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 13.0f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val headerSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(235, 244, 238)
            textSize = 9.0f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val availHeaderW = (innerRight - textStartX).coerceAtLeast(60f)
        canvas.drawText(
            truncateText(settings.businessName.ifBlank { "North Main Equipment" }, headerTitlePaint, availHeaderW),
            textStartX,
            y + 19f,
            headerTitlePaint
        )
        canvas.drawText(
            truncateText(
                listOf(settings.businessPhone, "REPAIR TAG").filter { it.isNotBlank() }.joinToString(" • "),
                headerSubPaint,
                availHeaderW
            ),
            textStartX,
            y + 33f,
            headerSubPaint
        )
        y += headerHeight + 7f

        // Prominent COMPLETED / shop-floor alert banner (e.g. "COMPLETED", "CALL BEFORE REPAIR", "RUSH")
        if (tagBannerNote.isNotBlank()) {
            val bannerRect = RectF(innerLeft, y, innerRight, y + 23f)
            fillPaint.color = if (unit.isCompleted) forestColor else alertFill
            canvas.drawRoundRect(bannerRect, 4f, 4f, fillPaint)
            val bannerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (unit.isCompleted) forestColor else alertInk
                style = Paint.Style.STROKE
                strokeWidth = 1.3f
            }
            canvas.drawRoundRect(bannerRect, 4f, 4f, bannerBorder)
            val bannerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (unit.isCompleted) Color.WHITE else alertInk
                textSize = 11.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                truncateText(tagBannerNote.uppercase(), bannerTextPaint, innerWidth - 10f),
                bounds.centerX(),
                y + 15.8f,
                bannerTextPaint
            )
            y += 28f
        }

        // Large-Print Equipment Count Strip + Check-in Date (no Invoice/Job # clutter)
        val countBarRect = RectF(innerLeft, y, innerRight, y + 23f)
        fillPaint.color = forestColor
        canvas.drawRoundRect(countBarRect, 4f, 4f, fillPaint)
        val dateText = MoneyFormat.formatDateShort(invoice.createdAtMillis)
        val countBarText = "UNIT $unitNumber OF $totalUnits  •  $totalUnits TOTAL  •  $dateText"
        val countBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = fitSingleLineTextSize(countBarText, this, innerWidth - 10f, preferredSize = 11.8f, minSize = 9.5f)
        }
        canvas.drawText(
            truncateText(countBarText, countBarPaint, innerWidth - 10f),
            countBarRect.centerX(),
            y + 15.8f,
            countBarPaint
        )
        y += 28f
        canvas.drawLine(innerLeft, y, innerRight, y, rulePaint)
        y += 12f

        // Extra-Large Customer Name & Phone Block (high legibility at arm's length)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = brownColor
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val custNameText = invoice.customerName.ifBlank { "Walk-In Customer" }
        val custNameBigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = fitSingleLineTextSize(custNameText, this, innerWidth, preferredSize = 19.0f, minSize = 14.5f)
        }
        val custPhoneBigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 16.5f
        }
        val valueBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        canvas.drawText("CUSTOMER", innerLeft, y, labelPaint)
        y += 19.5f
        canvas.drawText(truncateText(custNameText, custNameBigPaint, innerWidth), innerLeft, y, custNameBigPaint)
        y += 19.5f
        if (invoice.customerPhone.isNotBlank()) {
            canvas.drawText(
                truncateText(invoice.customerPhone.trim(), custPhoneBigPaint, innerWidth),
                innerLeft,
                y,
                custPhoneBigPaint
            )
            y += 18.0f
        }
        y += 2f

        canvas.drawText("EQUIPMENT #$unitNumber OF $totalUnits", innerLeft, y, labelPaint)
        y += 14.5f
        val equipLine = buildString {
            append(unit.makeModel.ifBlank { "Equipment #$unitNumber" })
            if (unit.serialNumber.isNotBlank()) append(" (S/N: ${unit.serialNumber})")
        }
        wrapText(equipLine, valueBoldPaint, innerWidth, maxLines = 2).forEach { line ->
            canvas.drawText(line, innerLeft, y, valueBoldPaint)
            y += 15.5f
        }
        y += 3f

        // Bottom QR Zone height reservation (84 pt = 1.17 in — razor-sharp & frees extra room for large work text)
        val qrSize = 84f
        val qrSectionTop = bounds.bottom - qrSize - 12f

        // Prominent Large-Print "WORK TO BE DONE" Framed Box occupying all middle space cleanly
        val workBoxTop = y
        val workBoxBottom = (qrSectionTop - 9f).coerceAtLeast(workBoxTop + 60f)
        val workRect = RectF(innerLeft, workBoxTop, innerRight, workBoxBottom)
        fillPaint.color = creamBg
        canvas.drawRoundRect(workRect, 6f, 6f, fillPaint)
        val workBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = brownColor
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        canvas.drawRoundRect(workRect, 6f, 6f, workBorder)

        val workHeaderY = workBoxTop + 14f
        val workBoxHeader = if (totalUnits > 1) "WORK TO BE DONE — UNIT $unitNumber OF $totalUnits" else "WORK TO BE DONE"
        canvas.drawText(truncateText(workBoxHeader, labelPaint, innerWidth - 16f), innerLeft + 8f, workHeaderY, labelPaint)
        val workBodyTop = workHeaderY + 5f

        val workText = buildString {
            if (unit.workToBeDone.isNotBlank()) append(unit.workToBeDone.trim())
            if (totalUnits == 1 && invoice.repairDescription.isNotBlank()) {
                if (isNotEmpty()) append("\nNotes: ")
                append(invoice.repairDescription.trim())
            }
        }
        val workBodyAvailH = (workBoxBottom - workBodyTop - 4f).coerceAtLeast(20f)
        if (workText.isNotBlank()) {
            val workBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val fitted = fitWrappedText(
                text = workText,
                paint = workBodyPaint,
                maxWidth = innerWidth - 16f,
                maxHeight = workBodyAvailH,
                candidateSizes = floatArrayOf(15.0f, 14.0f, 13.0f, 12.0f, 11.0f),
                lineStepMultiplier = 1.18f
            )
            workBodyPaint.textSize = fitted.textSize
            var wy = workBodyTop + fitted.textSize * 0.96f
            fitted.lines.forEach { line ->
                if (wy <= workBoxBottom - 3f) {
                    canvas.drawText(line, innerLeft + 8f, wy, workBodyPaint)
                    wy += fitted.lineStep
                }
            }
        } else {
            // Generous write-in lines if technician fills by hand at check-in
            var lineY = workBodyTop + 18f
            while (lineY < workBoxBottom - 8f) {
                canvas.drawLine(innerLeft + 8f, lineY, innerRight - 8f, lineY, rulePaint)
                lineY += 20f
            }
        }

        // Bottom QR Code + Large-Print Scan Instructions
        val qrRect = RectF(innerLeft, qrSectionTop, innerLeft + qrSize, qrSectionTop + qrSize)
        val qrBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            style = Paint.Style.STROKE
            strokeWidth = 1.0f
        }
        canvas.drawBitmap(qrBitmap, null, qrRect, null)
        canvas.drawRect(qrRect, qrBorder)

        val infoLeft = innerLeft + qrSize + 10f
        val infoWidth = (innerRight - infoLeft).coerceAtLeast(60f)
        val scanHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val scanSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val scanMonoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11.0f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        var qy = qrSectionTop + 14f
        canvas.drawText("SCAN TO OPEN", infoLeft, qy, scanHeadPaint)
        qy += 14f
        canvas.drawText("INVOICE IN APP", infoLeft, qy, scanHeadPaint)
        qy += 16f
        val scanSteps = wrapText("Tap Scan QR Tag in NME Shop.", scanSubPaint, infoWidth, maxLines = 2)
        scanSteps.forEach { line ->
            canvas.drawText(line, infoLeft, qy, scanSubPaint)
            qy += 12f
        }
        qy += 4f
        val unitStatusLabel = if (unit.isCompleted) "COMPLETED" else invoice.jobStatus
        canvas.drawText(
            truncateText("Unit $unitNumber/$totalUnits • $unitStatusLabel", scanSubPaint, infoWidth),
            infoLeft,
            qy,
            scanSubPaint
        )
    }

    private fun drawPartsStubCard(
        canvas: Canvas,
        bounds: RectF,
        settings: ShopSettings,
        invoice: JobInvoiceEntity,
        unit: InvoiceEquipmentUnit,
        unitNumber: Int,
        totalUnits: Int,
        qrBitmap: Bitmap,
        tagBannerNote: String
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = creamBg }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
        }
        canvas.drawRoundRect(bounds, 6f, 6f, fillPaint)
        canvas.drawRoundRect(bounds, 6f, 6f, borderPaint)

        val qrSize = (bounds.height() - 24f).coerceIn(80f, 112f)
        val qrLeft = bounds.right - qrSize - 14f
        val qrTop = bounds.top + (bounds.height() - qrSize) / 2f
        val qrRect = RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize)
        canvas.drawBitmap(qrBitmap, null, qrRect, null)
        canvas.drawRect(qrRect, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            style = Paint.Style.STROKE
            strokeWidth = 1.0f
        })

        val textLeft = bounds.left + 14f
        val textWidth = (qrLeft - textLeft - 14f).coerceAtLeast(100f)
        var y = bounds.top + 24f

        val completedSuffix = if (unit.isCompleted) " • COMPLETED" else ""
        val titleText = "UNIT $unitNumber OF $totalUnits ($totalUnits TOTAL)$completedSuffix"
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = forestColor
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = fitSingleLineTextSize(titleText, this, textWidth, preferredSize = 14.5f, minSize = 11.5f)
        }
        val custStubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 16.0f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 13.0f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = charcoal
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        canvas.drawText(truncateText(titleText, titlePaint, textWidth), textLeft, y, titlePaint)
        y += 22f
        val stubCustLine = buildString {
            append(invoice.customerName.ifBlank { "Walk-In" })
            if (invoice.customerPhone.isNotBlank()) append("  •  ${invoice.customerPhone.trim()}")
        }
        canvas.drawText(truncateText(stubCustLine, custStubPaint, textWidth), textLeft, y, custStubPaint)
        y += 20f
        canvas.drawText(
            truncateText(
                "Equip #$unitNumber/$totalUnits: ${unit.makeModel.ifBlank { "—" }}" +
                    if (unit.serialNumber.isNotBlank()) " (S/N ${unit.serialNumber})" else "",
                boldPaint,
                textWidth
            ),
            textLeft,
            y,
            boldPaint
        )
        y += 16f

        val workSummary = buildString {
            if (tagBannerNote.isNotBlank()) append("[${tagBannerNote.uppercase()}] ")
            append(unit.workToBeDone.ifBlank { "See main work order" })
        }
        val workBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val stubAvailH = ((bounds.bottom - 24f) - (y - 10f)).coerceAtLeast(24f)
        val fittedStub = fitWrappedText(
            text = "Work: $workSummary",
            paint = workBodyPaint,
            maxWidth = textWidth,
            maxHeight = stubAvailH,
            candidateSizes = floatArrayOf(13.0f, 12.0f, 11.0f),
            lineStepMultiplier = 1.18f
        )
        workBodyPaint.textSize = fittedStub.textSize
        var sy = y
        fittedStub.lines.forEach { line ->
            if (sy <= bounds.bottom - 24f) {
                canvas.drawText(line, textLeft, sy, workBodyPaint)
                sy += fittedStub.lineStep
            }
        }
        canvas.drawText(
            truncateText(
                "${settings.businessName.ifBlank { "North Main Equipment" }} • ${MoneyFormat.formatDate(invoice.createdAtMillis)} • Scan QR for invoice",
                subPaint,
                textWidth
            ),
            textLeft,
            bounds.bottom - 11f,
            subPaint
        )
    }

    private data class FittedTextLayout(
        val textSize: Float,
        val lineStep: Float,
        val lines: List<String>
    )

    /**
     * Picks the largest text size in [preferredSize]..[minSize] that fits [text] on one line
     * within [maxWidth], maximizing legibility without clipping.
     */
    private fun fitSingleLineTextSize(
        text: String,
        paint: Paint,
        maxWidth: Float,
        preferredSize: Float,
        minSize: Float
    ): Float {
        var size = preferredSize
        while (size > minSize) {
            paint.textSize = size
            if (paint.measureText(text) <= maxWidth) return size
            size -= 0.5f
        }
        return minSize
    }

    /**
     * Picks the largest text size from [candidateSizes] (descending) whose wrapped lines all
     * fit inside [maxWidth] x [maxHeight] without truncation; falls back cleanly to the smallest
     * candidate size with ellipsis on the final line if the note is extraordinarily long.
     */
    private fun fitWrappedText(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxHeight: Float,
        candidateSizes: FloatArray,
        lineStepMultiplier: Float = 1.16f
    ): FittedTextLayout {
        for (size in candidateSizes) {
            paint.textSize = size
            val lineStep = size * lineStepMultiplier
            val maxLines = (((maxHeight - size * 1.15f) / lineStep).toInt() + 1).coerceAtLeast(1)
            val allLines = wrapTextUnclipped(text, paint, maxWidth)
            if (allLines.size <= maxLines) {
                return FittedTextLayout(textSize = size, lineStep = lineStep, lines = allLines)
            }
        }
        val fallbackSize = candidateSizes.last()
        paint.textSize = fallbackSize
        val lineStep = fallbackSize * lineStepMultiplier
        val maxLines = (((maxHeight - fallbackSize * 1.15f) / lineStep).toInt() + 1).coerceAtLeast(1)
        return FittedTextLayout(
            textSize = fallbackSize,
            lineStep = lineStep,
            lines = wrapText(text, paint, maxWidth, maxLines = maxLines)
        )
    }

    private fun wrapTextUnclipped(text: String, paint: Paint, maxWidth: Float): List<String> {
        val result = mutableListOf<String>()
        val paragraphs = text.split("\n")
        for (paragraph in paragraphs) {
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) result.add(current)
                    current = truncateText(word, paint, maxWidth)
                }
            }
            if (current.isNotEmpty()) result.add(current)
        }
        return result
    }

    private fun truncateText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val result = mutableListOf<String>()
        val paragraphs = text.split("\n")
        for (paragraph in paragraphs) {
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) {
                        result.add(current)
                        if (result.size >= maxLines) {
                            result[result.lastIndex] = truncateText(result.last(), paint, maxWidth)
                            return result
                        }
                    }
                    current = truncateText(word, paint, maxWidth)
                }
            }
            if (current.isNotEmpty()) {
                result.add(current)
                if (result.size >= maxLines) {
                    return result.take(maxLines)
                }
            }
        }
        return result
    }
}
