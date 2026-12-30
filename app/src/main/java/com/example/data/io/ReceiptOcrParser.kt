package com.example.data.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.data.db.ReceiptLineDestination
import com.example.data.db.SupplierReceiptLineEntity
import com.example.domain.MoneyFormat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

data class ParsedReceiptDraft(
    val supplierName: String,
    val receiptReference: String,
    val reportedTotalCents: Long,
    val freightCents: Long,
    val discountCents: Long,
    val localFilePath: String,
    val sourceFileName: String,
    val rawOcrText: String,
    val lines: List<SupplierReceiptLineEntity>
)

/**
 * Pure Kotlin representation of a single OCR text line with pixel bounding box,
 * enabling spatial row reconstruction for multi-column PDFs and unit testing without ML Kit mocks.
 */
data class OcrTextLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * 100% on-device OCR extraction using ML Kit Text Recognition.
 * Never sends supplier, financial, or customer data to any external OCR service.
 * Reconstructs visual rows from ML Kit bounding boxes so multi-column PDFs
 * (Amazon order documents, tabular wholesale invoices) pair descriptions with prices accurately.
 */
object ReceiptOcrParser {

    private enum class SummaryKind {
        PRIMARY_TOTAL,
        FALLBACK_TOTAL,
        SUBTOTAL,
        SHIPPING,
        TAX,
        DISCOUNT
    }

    private val currencyMoneyRegex = Regex(
        """(?<![0-9.])(?:USD\s*|\$\s*)([0-9]{1,3}(?:,[0-9]{3})*\.[0-9]{2}|[0-9]{1,5}\.[0-9]{2})(?![0-9])""",
        RegexOption.IGNORE_CASE
    )
    private val anyMoneyRegex = Regex(
        """(?<![0-9.])(?:USD\s*|\$\s*)?([0-9]{1,3}(?:,[0-9]{3})*\.[0-9]{2}|[0-9]{1,5}\.[0-9]{2})(?![0-9])(?!\s*(?:mm|cm|in|ft|lb|lbs|oz|kg|g|ml|hp|cc|ga|gauge|v|w|amp|amps)\b)""",
        RegexOption.IGNORE_CASE
    )
    private val standaloneMoneyRegex = Regex(
        """^\s*-?\s*(?:USD\s*|\$\s*)([0-9]{1,3}(?:,[0-9]{3})*\.[0-9]{2}|[0-9]{1,5}\.[0-9]{2})\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val amazonItemRegex = Regex(
        """^([0-9]{1,3}|[lI])\s+of\s*[:;]\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val skuRegex = Regex("""\b([A-Z0-9]{2,6}-[A-Z0-9-]{2,14}|[0-9]{6,14})\b""")
    private val leadingQtyRegex = Regex("""^([0-9]{1,3})\s*[xX]?\s+""")

    private val commonShortWords = setOf(
        "for", "and", "with", "to", "of", "in", "on", "or", "by", "at", "from",
        "the", "a", "an", "per", "up", "as", "fit", "fits", "set", "pack", "kit",
        "black", "red", "blue", "white", "purple", "green", "new", "used", "pcs"
    )

    suspend fun importAndScanUri(
        context: Context,
        uri: Uri,
        displayFileName: String
    ): ParsedReceiptDraft = withContext(Dispatchers.IO) {
        val receiptsDir = File(context.filesDir, "receipts").apply { mkdirs() }
        val resolvedName = resolveDisplayName(context, uri)
            ?.takeIf { it.isNotBlank() }
            ?: displayFileName.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() } }
            ?: ""

        val mime = context.contentResolver.getType(uri).orEmpty()
        val isPdf = mime.contains("pdf", ignoreCase = true) ||
            resolvedName.endsWith(".pdf", ignoreCase = true) ||
            displayFileName.endsWith(".pdf", ignoreCase = true)
        val ext = if (isPdf) "pdf" else "jpg"
        val savedFile = File(receiptsDir, "receipt_${System.currentTimeMillis()}.$ext")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(savedFile).use { output -> input.copyTo(output) }
        }

        val rawText = if (isPdf) {
            extractTextFromPdfOnDevice(savedFile)
        } else {
            val bitmap = BitmapFactory.decodeFile(savedFile.absolutePath)
            if (bitmap != null) {
                try {
                    recognizeTextOnDevice(bitmap)
                } finally {
                    bitmap.recycle()
                }
            } else {
                ""
            }
        }

        parseRawOcrText(
            rawText = rawText,
            localFilePath = savedFile.absolutePath,
            sourceFileName = resolvedName.ifBlank { displayFileName.ifBlank { savedFile.name } }
        )
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(nameIdx)?.trim()
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    suspend fun recognizeTextOnDevice(bitmap: Bitmap): String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            recognizeWithClient(recognizer, bitmap)
        } finally {
            runCatching { recognizer.close() }
        }
    }

    private suspend fun recognizeWithClient(
        recognizer: TextRecognizer,
        bitmap: Bitmap
    ): String = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) {
                    val structured = formatMlKitResultByVisualRows(result)
                    cont.resume(structured)
                }
            }
            .addOnFailureListener { e ->
                if (cont.isActive) cont.resumeWithException(e)
            }
    }

    private fun formatMlKitResultByVisualRows(result: Text): String {
        val positioned = mutableListOf<OcrTextLine>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val text = line.text.trim()
                val box = line.boundingBox
                if (text.isNotBlank() && box != null) {
                    positioned.add(
                        OcrTextLine(
                            text = text,
                            left = box.left,
                            top = box.top,
                            right = box.right,
                            bottom = box.bottom
                        )
                    )
                }
            }
        }
        if (positioned.isEmpty()) return result.text
        return reconstructVisualRows(positioned).joinToString("\n")
    }

    /**
     * Groups ML Kit text lines sharing the same visual horizontal row and sorts columns left-to-right.
     * Prevents vertically stacked lines in the same column from colliding while rejoining
     * left-column descriptions/labels with right-column prices.
     */
    fun reconstructVisualRows(lines: List<OcrTextLine>): List<String> {
        val valid = lines.filter { it.text.isNotBlank() }
        if (valid.isEmpty()) return emptyList()

        val sorted = valid.sortedWith(compareBy<OcrTextLine> { it.top }.thenBy { it.left })
        val rows = mutableListOf<MutableList<OcrTextLine>>()

        for (candidate in sorted) {
            var bestRow: MutableList<OcrTextLine>? = null
            var bestYDiff = Float.MAX_VALUE

            for (row in rows) {
                val rowTop = row.minOf { it.top }
                val rowBottom = row.maxOf { it.bottom }
                val rowAvgHeight = row.map { it.height }.average().toFloat().coerceAtLeast(1f)
                val rowCenterY = row.map { it.centerY }.average().toFloat()

                val vOverlap = minOf(rowBottom, candidate.bottom) - maxOf(rowTop, candidate.top)
                val minH = minOf(rowAvgHeight, candidate.height.toFloat()).coerceAtLeast(1f)
                val maxH = maxOf(rowAvgHeight, candidate.height.toFloat()).coerceAtLeast(1f)
                val yDiff = abs(candidate.centerY - rowCenterY)

                val verticallyAligned = vOverlap >= minH * 0.40f || yDiff <= maxH * 0.50f
                if (!verticallyAligned) continue

                // Guard against merging two lines stacked directly on top of each other in the same column
                val collidesHorizontally = row.any { existing ->
                    val hOverlap = minOf(existing.right, candidate.right) - maxOf(existing.left, candidate.left)
                    val minW = minOf(existing.width, candidate.width).coerceAtLeast(1)
                    hOverlap > minW * 0.35f &&
                        abs(candidate.centerY - existing.centerY) > minOf(existing.height, candidate.height) * 0.35f
                }
                if (collidesHorizontally) continue

                if (yDiff < bestYDiff) {
                    bestYDiff = yDiff
                    bestRow = row
                }
            }

            if (bestRow != null) {
                bestRow.add(candidate)
            } else {
                rows.add(mutableListOf(candidate))
            }
        }

        return rows
            .sortedBy { row -> row.map { it.centerY }.average() }
            .map { row ->
                val ordered = row.sortedBy { it.left }
                val sb = StringBuilder()
                for (i in ordered.indices) {
                    val item = ordered[i]
                    if (i > 0) {
                        val prev = ordered[i - 1]
                        val gap = item.left - prev.right
                        val threshold = maxOf(prev.height, item.height) * 0.85f
                        sb.append(if (gap > threshold) "  " else " ")
                    }
                    sb.append(item.text.trim())
                }
                sb.toString().trim()
            }
            .filter { it.isNotBlank() }
    }

    /**
     * Parses structured multi-page OCR output (useful for unit testing exact ML Kit bounding-box layouts).
     */
    fun parsePositionedPages(
        pages: List<List<OcrTextLine>>,
        localFilePath: String = "",
        sourceFileName: String = ""
    ): ParsedReceiptDraft {
        val combinedText = pages
            .map { reconstructVisualRows(it).joinToString("\n") }
            .filter { it.isNotBlank() }
            .joinToString("\n")
        return parseRawOcrText(
            rawText = combinedText,
            localFilePath = localFilePath,
            sourceFileName = sourceFileName
        )
    }

    private suspend fun extractTextFromPdfOnDevice(pdfFile: File): String {
        val sb = StringBuilder()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val pagesToScan = minOf(renderer.pageCount, 10)
            for (i in 0 until pagesToScan) {
                val page = renderer.openPage(i)
                val scale = minOf(
                    3f,
                    2200f / page.width.coerceAtLeast(1),
                    2900f / page.height.coerceAtLeast(1)
                )
                val bmp = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                bmp.eraseColor(android.graphics.Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                try {
                    val pageText = runCatching { recognizeWithClient(recognizer, bmp) }.getOrDefault("")
                    if (pageText.isNotBlank()) {
                        sb.appendLine(pageText)
                    }
                } finally {
                    bmp.recycle()
                }
            }
        } catch (_: Exception) {
            // Manual fallback remains available if PDF rendering fails
        } finally {
            runCatching { recognizer.close() }
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
        return sb.toString()
    }

    /**
     * Pure deterministic text parser — handles both spatially-reconstructed visual rows
     * and raw split-column OCR text (Amazon Order Details PDFs, wholesale invoices, paper receipts).
     */
    fun parseRawOcrText(
        rawText: String,
        localFilePath: String = "",
        sourceFileName: String = ""
    ): ParsedReceiptDraft {
        val lines = rawText.lines()
            .map { it.trim().trim('|').trim() }
            .filter { it.isNotBlank() }

        val supplierName = extractSupplierName(lines)
        val receiptRef = extractReceiptReference(lines)

        val isAmazonFormat = lines.any { amazonItemRegex.containsMatchIn(it) }

        val parsedResult = if (isAmazonFormat) {
            parseAmazonOrderLines(lines)
        } else {
            parseGeneralSupplierLines(lines)
        }

        val finalLines = if (parsedResult.lines.isEmpty()) {
            listOf(
                SupplierReceiptLineEntity(
                    receiptId = 0L,
                    rawOcrText = rawText.take(120),
                    partSku = "",
                    description = "",
                    quantity = 1,
                    unitCostCents = 0L,
                    destination = ReceiptLineDestination.STOCK.name,
                    stockQty = 1,
                    jobQty = 0,
                    isUncertain = true
                )
            )
        } else {
            parsedResult.lines
        }

        return ParsedReceiptDraft(
            supplierName = supplierName,
            receiptReference = receiptRef,
            reportedTotalCents = parsedResult.reportedTotalCents,
            freightCents = parsedResult.freightCents,
            discountCents = parsedResult.discountCents,
            localFilePath = localFilePath,
            sourceFileName = sourceFileName,
            rawOcrText = rawText,
            lines = finalLines
        )
    }

    private data class LineExtractionResult(
        val lines: List<SupplierReceiptLineEntity>,
        val reportedTotalCents: Long,
        val freightCents: Long,
        val discountCents: Long
    )

    private fun extractSupplierName(lines: List<String>): String {
        if (lines.any { it.contains("amazon.com", ignoreCase = true) }) {
            return "Amazon.com"
        }
        return lines.firstOrNull { line ->
            val lower = line.lowercase()
            line.length in 3..48 &&
                line.any { it.isLetter() } &&
                !lower.startsWith("invoice") &&
                !lower.startsWith("receipt") &&
                !lower.startsWith("date") &&
                !lower.startsWith("order ") &&
                !lower.startsWith("details for order") &&
                !lower.startsWith("packing slip") &&
                !lower.startsWith("items ordered") &&
                !lower.startsWith("shipped on") &&
                !lower.startsWith("not yet shipped") &&
                !lower.startsWith("bill to") &&
                !lower.startsWith("ship to") &&
                !lower.startsWith("page ")
        }.orEmpty()
    }

    private fun extractReceiptReference(lines: List<String>): String {
        val patterns = listOf(
            // Highest priority: explicit "#", "No.", or "Number" (e.g. "Order #113-2235731-4057002", "order number: 113-...", "Invoice #MW-55821")
            Regex(
                """\b(?:ORDER|INVOICE|RECEIPT|INV|REF|PO)\s*(?:#|NO\.?|NUMBER)\s*[:#-]?\s*([A-Z0-9][A-Z0-9\-/]{2,27})\b""",
                RegexOption.IGNORE_CASE
            ),
            // Keyword followed directly by colon or hash (e.g. "Invoice: 98412", "REF# 4421")
            Regex(
                """\b(?:INVOICE|RECEIPT|ORDER|INV|REF|PO)\.?\s*[:#]\s*([A-Z0-9][A-Z0-9\-/]{2,27})\b""",
                RegexOption.IGNORE_CASE
            ),
            // Keyword followed by whitespace and a digit-bearing reference token
            Regex(
                """\b(?:INVOICE|RECEIPT|ORDER|INV|REF)\s+([A-Z0-9][A-Z0-9\-/]{2,27})\b""",
                RegexOption.IGNORE_CASE
            )
        )
        for (pattern in patterns) {
            for (line in lines) {
                val match = pattern.find(line) ?: continue
                val candidate = match.groupValues[1].trim('-', '/', ':', '.')
                if (isValidReferenceToken(candidate)) {
                    return candidate
                }
            }
        }
        return ""
    }

    private fun isValidReferenceToken(token: String): Boolean {
        if (token.length !in 3..28) return false
        if (!token.any { it.isDigit() }) return false
        // Exclude standalone 4-digit calendar years like "2026"
        if (Regex("^(19|20)\\d{2}$").matches(token)) return false
        return true
    }

    private fun classifySummaryLine(line: String): SummaryKind? {
        val lower = line.lowercase()
        return when {
            lower.contains("subtotal") || lower.contains("sub-total") || lower.contains("sub total") -> SummaryKind.SUBTOTAL
            lower.contains("total before tax") || lower.contains("before tax") -> SummaryKind.SUBTOTAL
            lower.contains("total for this shipment") || lower.contains("shipment total") -> SummaryKind.FALLBACK_TOTAL
            lower.contains("shipping & handling") ||
                lower.contains("shipping and handling") ||
                lower.contains("freight") ||
                lower.contains("delivery fee") ||
                lower.contains("handling fee") ||
                (lower.contains("shipping") && !lower.contains("shipping address") && !lower.contains("shipping speed")) -> SummaryKind.SHIPPING
            lower.contains("sales tax") ||
                lower.contains("estimated tax") ||
                lower.contains("tax to be collected") ||
                Regex("""\btax\b""").containsMatchIn(lower) -> SummaryKind.TAX
            lower.contains("discount") ||
                lower.contains("promotion applied") ||
                lower.contains("promo") ||
                lower.contains("coupon") -> SummaryKind.DISCOUNT
            lower.contains("grand total") ||
                lower.contains("order total") ||
                lower.contains("invoice total") ||
                lower.contains("amount due") ||
                lower.contains("total due") ||
                lower.contains("balance due") ||
                lower.contains("amount paid") ||
                lower.contains("net total") ||
                (Regex("""\btotal\b""").containsMatchIn(lower) && !lower.contains("subtotal")) -> SummaryKind.PRIMARY_TOTAL
            else -> null
        }
    }

    private fun isMetadataOrBoilerplateLine(line: String): Boolean {
        val lower = line.lowercase().trim()
        if (lower.isBlank()) return true
        if (lower.all { it == '-' || it == '_' || it == '=' || it == '*' || it == '.' }) return true

        val exactMatches = setOf(
            "price", "qty", "quantity", "amount", "ext price", "unit price", "description",
            "items ordered", "items ordered price", "items ordered  price",
            "not yet shipped", "payment information", "business price",
            "shipping address:", "shipping address", "shipping speed:", "shipping speed",
            "billing address", "billing address:", "payment method:", "payment method",
            "free prime delivery", "united states", "condition: new", "condition: used"
        )
        if (lower in exactMatches) return true

        val prefixes = listOf(
            "sold by", "invoiced on behalf", "seller credentials", "condition:",
            "business price", "shipping address", "shipping speed", "billing address",
            "payment method", "payment information", "shipped on ", "not yet shipped",
            "order placed", "details for order", "amazon.com order", "amazon.com",
            "to view the status", "conditions of use", "privacy notice",
            "items ordered", "mastercard", "visa", "amex", "discover", "last digits",
            "card ending", "thank you", "page "
        )
        if (prefixes.any { lower.startsWith(it) }) return true

        // US street / city-state-zip address patterns (e.g. "RED BLUFF, CA 96080-2358")
        if (Regex("""^[A-Z\s.'-]+,\s*[A-Z]{2}\s+\d{5}(?:-\d{4})?$""").matches(line.trim())) return true
        if (Regex("""^(?:©|\(c\)|copyright)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) return true

        return false
    }

    private fun extractTrailingPrice(text: String): Pair<Long?, String> {
        val trimmed = text.trimEnd()
        // Prefer currency-prefixed price at the end of the row (e.g. "  $49.99" or " USD 149.35")
        val currencyMatch = currencyMoneyRegex.findAll(trimmed).lastOrNull()
        if (currencyMatch != null && currencyMatch.range.last >= trimmed.length - 2) {
            val cents = MoneyFormat.parseDollarsToCents(currencyMatch.groupValues[1].replace(",", ""))
            val withoutPrice = trimmed.removeRange(currencyMatch.range).trim()
            return cents to withoutPrice
        }
        return null to trimmed
    }

    private fun extractMoneyValuesCents(line: String, preferCurrency: Boolean = false): List<Long> {
        val currencyMatches = currencyMoneyRegex.findAll(line).toList()
        val chosen = if (preferCurrency && currencyMatches.isNotEmpty()) {
            currencyMatches
        } else if (currencyMatches.isNotEmpty()) {
            currencyMatches
        } else {
            anyMoneyRegex.findAll(line).toList()
        }
        return chosen.mapNotNull { m ->
            MoneyFormat.parseDollarsToCents(m.groupValues[1].replace(",", ""))
        }
    }

    private fun appendWrappedTitle(existing: String, continuation: String): String {
        val left = existing.trimEnd()
        val right = continuation.trimStart()
        if (left.isEmpty()) return right
        if (right.isEmpty()) return left

        // Rejoin mid-word PDF line breaks like "Aluminum L" + "ock,Metal" or "Portable Gen" + "erator"
        val lastToken = left.substringAfterLast(' ', left)
        val nextWord = right.takeWhile { it.isLetter() }
        val looksLikeBrokenWord =
            lastToken.length in 1..3 &&
                lastToken.all { it.isLetter() } &&
                right.first().isLowerCase() &&
                nextWord.lowercase() !in commonShortWords

        return if (looksLikeBrokenWord) {
            "$left$right"
        } else {
            "$left $right"
        }
    }

    private fun cleanSkuFromText(text: String): String {
        val matches = skuRegex.findAll(text)
        for (match in matches) {
            val candidate = match.groupValues[1]
            if (candidate.length < 6) continue
            // Require at least one digit so hyphenated English words like "SELF-SHARPENING" are not treated as SKUs
            if (!candidate.any { it.isDigit() }) continue
            // Exclude US ZIP+4 codes like 96080-2358 and numeric-word labels like 20-PACK
            if (Regex("""^\d{5}-\d{4}$""").matches(candidate)) continue
            if (Regex("""^\d{1,3}-[A-Z]{2,}$""").matches(candidate)) continue
            return candidate
        }
        return ""
    }

    /**
     * Specialized parser for Amazon Order Details / Business Invoice PDFs (`N of: <product title>`).
     * Handles both spatially-reconstructed rows (title + price on same row) and split-column raw OCR
     * (price lines appearing after `Condition: New` or in a separate right-column block).
     */
    private fun parseAmazonOrderLines(lines: List<String>): LineExtractionResult {
        data class MutableAmazonItem(
            val qty: Int,
            var description: String,
            var unitCostCents: Long? = null,
            val rawLines: MutableList<String> = mutableListOf()
        )

        val items = mutableListOf<MutableAmazonItem>()
        val pendingSummaryQueue = ArrayDeque<SummaryKind>()
        var primaryTotalCents = 0L
        var fallbackTotalCents = 0L
        var freightCents = 0L
        var discountCents = 0L
        var expectingContinuation = false
        var inAddressBlock = false

        fun applySummaryAmount(kind: SummaryKind, amountCents: Long) {
            when (kind) {
                SummaryKind.PRIMARY_TOTAL -> primaryTotalCents = maxOf(primaryTotalCents, amountCents)
                SummaryKind.FALLBACK_TOTAL -> fallbackTotalCents = maxOf(fallbackTotalCents, amountCents)
                SummaryKind.SHIPPING -> freightCents = maxOf(freightCents, amountCents)
                SummaryKind.DISCOUNT -> discountCents = maxOf(discountCents, amountCents)
                SummaryKind.SUBTOTAL, SummaryKind.TAX -> Unit
            }
        }

        for (line in lines) {
            val itemMatch = amazonItemRegex.find(line)
            if (itemMatch != null) {
                inAddressBlock = false
                val qtyRaw = itemMatch.groupValues[1]
                val qty = if (qtyRaw.equals("l", ignoreCase = true) || qtyRaw.equals("i", ignoreCase = true)) {
                    1
                } else {
                    qtyRaw.toIntOrNull()?.coerceIn(1, 999) ?: 1
                }
                val rest = itemMatch.groupValues[2].trim()
                val (trailingPrice, titlePart) = extractTrailingPrice(rest)
                items.add(
                    MutableAmazonItem(
                        qty = qty,
                        description = titlePart,
                        unitCostCents = trailingPrice,
                        rawLines = mutableListOf(line)
                    )
                )
                expectingContinuation = true
                continue
            }

            // Check summary lines BEFORE metadata so spatially merged rows like
            // "United States  Total before tax:  $73.72" or "dan maplesden  Shipping & Handling:  $0.00"
            // are captured and never mistaken for item lines.
            val summaryKind = classifySummaryLine(line)
            if (summaryKind != null) {
                expectingContinuation = false
                val amounts = extractMoneyValuesCents(line)
                val lastAmount = amounts.lastOrNull()
                if (lastAmount != null) {
                    applySummaryAmount(summaryKind, lastAmount)
                } else {
                    pendingSummaryQueue.addLast(summaryKind)
                }
                continue
            }

            // Check standalone price line (e.g. "$49.99" or "USD 149.35")
            val standaloneMatch = standaloneMoneyRegex.find(line)
            if (standaloneMatch != null) {
                expectingContinuation = false
                val cents = MoneyFormat.parseDollarsToCents(standaloneMatch.groupValues[1].replace(",", ""))
                if (cents != null) {
                    if (pendingSummaryQueue.isNotEmpty()) {
                        val kind = pendingSummaryQueue.removeFirst()
                        applySummaryAmount(kind, cents)
                    } else if (cents > 0L) {
                        val nextUnpriced = items.firstOrNull { it.unitCostCents == null }
                        if (nextUnpriced != null) {
                            nextUnpriced.unitCostCents = cents
                            nextUnpriced.rawLines.add(line)
                        }
                        // Otherwise ignore stray subtotal/shipment total amounts instead of creating fake "OCR Part Line" rows
                    }
                }
                continue
            }

            val lower = line.lowercase()
            if (lower.startsWith("shipping address") || lower.startsWith("billing address")) {
                expectingContinuation = false
                inAddressBlock = true
                continue
            }

            if (isMetadataOrBoilerplateLine(line)) {
                expectingContinuation = false
                if (lower.startsWith("shipping speed") || lower.startsWith("items ordered") || lower.startsWith("shipped on")) {
                    inAddressBlock = false
                }
                continue
            }

            if (inAddressBlock) {
                continue
            }

            // Wrapped continuation line of the current Amazon product title
            if (expectingContinuation && items.isNotEmpty()) {
                val current = items.last()
                val (trailingPrice, textPart) = extractTrailingPrice(line)
                if (trailingPrice != null && current.unitCostCents == null) {
                    current.unitCostCents = trailingPrice
                }
                if (textPart.isNotBlank()) {
                    current.description = appendWrappedTitle(current.description, textPart)
                }
                current.rawLines.add(line)
            }
        }

        val entities = items
            .filter { it.description.isNotBlank() }
            .map { item ->
                val cleanedDesc = item.description.replace(Regex("\\s+"), " ").trim()
                val costCents = item.unitCostCents ?: 0L
                val sku = cleanSkuFromText(cleanedDesc)
                val uncertain = costCents <= 0L || cleanedDesc.length < 4
                SupplierReceiptLineEntity(
                    receiptId = 0L,
                    rawOcrText = item.rawLines.joinToString(" | ").take(240),
                    partSku = sku,
                    description = cleanedDesc,
                    quantity = item.qty,
                    unitCostCents = costCents,
                    destination = ReceiptLineDestination.STOCK.name,
                    stockQty = item.qty,
                    jobQty = 0,
                    isUncertain = uncertain
                )
            }

        val reportedTotal = if (primaryTotalCents > 0L) primaryTotalCents else fallbackTotalCents
        return LineExtractionResult(
            lines = entities,
            reportedTotalCents = reportedTotal,
            freightCents = freightCents,
            discountCents = discountCents
        )
    }

    /**
     * General supplier invoice / hardware receipt parser.
     * Supports single-line items (`2 NGK-4626 Spark Plug 2.85 5.70`),
     * spatially-reconstructed tabular rows (`4140-400 Ignition Coil 2 $34.50 $69.00`),
     * and split-line description + price pairs without emitting phantom subtotal lines.
     */
    private fun parseGeneralSupplierLines(lines: List<String>): LineExtractionResult {
        val extractedLines = mutableListOf<SupplierReceiptLineEntity>()
        val pendingSummaryQueue = ArrayDeque<SummaryKind>()
        var primaryTotalCents = 0L
        var fallbackTotalCents = 0L
        var freightCents = 0L
        var discountCents = 0L
        var pendingDescription: String? = null

        fun applySummaryAmount(kind: SummaryKind, amountCents: Long) {
            when (kind) {
                SummaryKind.PRIMARY_TOTAL -> primaryTotalCents = maxOf(primaryTotalCents, amountCents)
                SummaryKind.FALLBACK_TOTAL -> fallbackTotalCents = maxOf(fallbackTotalCents, amountCents)
                SummaryKind.SHIPPING -> freightCents = maxOf(freightCents, amountCents)
                SummaryKind.DISCOUNT -> discountCents = maxOf(discountCents, amountCents)
                SummaryKind.SUBTOTAL, SummaryKind.TAX -> Unit
            }
        }

        for (line in lines) {
            val summaryKind = classifySummaryLine(line)
            if (summaryKind != null) {
                pendingDescription = null
                val moneyVals = extractMoneyValuesCents(line)
                val lastMoney = moneyVals.lastOrNull()
                if (lastMoney != null) {
                    applySummaryAmount(summaryKind, lastMoney)
                } else {
                    pendingSummaryQueue.addLast(summaryKind)
                }
                continue
            }

            // Standalone price line (split-column OCR)
            val standaloneMatch = standaloneMoneyRegex.find(line)
            if (standaloneMatch != null) {
                val cents = MoneyFormat.parseDollarsToCents(standaloneMatch.groupValues[1].replace(",", ""))
                if (cents != null) {
                    if (pendingSummaryQueue.isNotEmpty()) {
                        applySummaryAmount(pendingSummaryQueue.removeFirst(), cents)
                    } else if (cents > 0L) {
                        val descSource = pendingDescription
                        if (!descSource.isNullOrBlank()) {
                            pendingDescription = null
                            val qtyMatch = leadingQtyRegex.find(descSource)
                            val qty = qtyMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 999) ?: 1
                            val sku = cleanSkuFromText(descSource)
                            val cleanedDesc = descSource.replace(leadingQtyRegex, "").trim()
                            val unitCost = if (qty > 1) cents / qty else cents
                            extractedLines.add(
                                SupplierReceiptLineEntity(
                                    receiptId = 0L,
                                    rawOcrText = "$descSource | $line",
                                    partSku = sku,
                                    description = cleanedDesc,
                                    quantity = qty,
                                    unitCostCents = unitCost,
                                    destination = ReceiptLineDestination.STOCK.name,
                                    stockQty = qty,
                                    jobQty = 0,
                                    isUncertain = cleanedDesc.length < 4 || qty > 1
                                )
                            )
                        }
                    }
                }
                continue
            }

            if (isMetadataOrBoilerplateLine(line)) {
                pendingDescription = null
                continue
            }

            val moneyMatches = currencyMoneyRegex.findAll(line).toList().ifEmpty {
                anyMoneyRegex.findAll(line).toList()
            }
            val moneyVals = moneyMatches.mapNotNull {
                MoneyFormat.parseDollarsToCents(it.groupValues[1].replace(",", ""))
            }
            val lastMoney = moneyVals.lastOrNull()

            if (lastMoney != null && lastMoney > 0L) {
                pendingDescription = null
                val qtyMatch = leadingQtyRegex.find(line)
                var qty = qtyMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 999) ?: 1
                var qtyInferredFromTrailingCol = false
                val sku = cleanSkuFromText(line)

                val unitCost = if (moneyVals.size >= 2) {
                    val firstVal = moneyVals.first()
                    // Infer qty on tabular invoices where Qty sits in a middle column (e.g. "SKU Name 2 $34.50 $69.00")
                    if (qty == 1 && firstVal > 0L && lastMoney > firstVal && lastMoney % firstVal == 0L) {
                        val inferred = (lastMoney / firstVal).toInt()
                        if (inferred in 2..999) {
                            qty = inferred
                            qtyInferredFromTrailingCol = true
                        }
                    }
                    firstVal
                } else if (qty > 1) {
                    lastMoney / qty
                } else {
                    lastMoney
                }

                var cleanedDesc = line
                for (m in moneyMatches.asReversed()) {
                    cleanedDesc = cleanedDesc.removeRange(m.range)
                }
                cleanedDesc = cleanedDesc
                    .replace(leadingQtyRegex, "")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim(' ', '-', ':', '|')
                if (qtyInferredFromTrailingCol) {
                    cleanedDesc = cleanedDesc.replace(Regex("""\s+$qty\s*$"""), "").trim()
                }

                // Skip stray numeric/non-item lines that have no real description and no SKU
                if (cleanedDesc.isBlank() && sku.isBlank()) {
                    continue
                }

                val finalDesc = cleanedDesc.ifBlank { sku }
                val uncertain = (moneyVals.size == 1 && qty > 1) || finalDesc.length < 4

                extractedLines.add(
                    SupplierReceiptLineEntity(
                        receiptId = 0L,
                        rawOcrText = line,
                        partSku = sku,
                        description = finalDesc,
                        quantity = qty,
                        unitCostCents = unitCost,
                        destination = ReceiptLineDestination.STOCK.name,
                        stockQty = qty,
                        jobQty = 0,
                        isUncertain = uncertain
                    )
                )
            } else if (line.any { it.isLetter() } && line.length >= 3) {
                // Hold potential split-column description line for an immediately following price line
                pendingDescription = line
            }
        }

        val reportedTotal = if (primaryTotalCents > 0L) primaryTotalCents else fallbackTotalCents
        return LineExtractionResult(
            lines = extractedLines,
            reportedTotalCents = reportedTotal,
            freightCents = freightCents,
            discountCents = discountCents
        )
    }
}
