package com.example

import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.LineType
import com.example.data.db.OperatingExpenseEntity
import com.example.data.db.equipmentCount
import com.example.data.db.resolvedEquipmentUnits
import com.example.data.db.withEquipmentUnits
import com.example.data.io.CsvInventoryManager
import com.example.data.io.OcrTextLine
import com.example.data.io.ReceiptOcrParser
import com.example.domain.MoneyFormat
import com.example.domain.PnlCalculator
import com.example.domain.PricingEngine
import com.example.domain.PricingMode
import com.example.domain.ReportPeriod
import com.example.domain.RoundingStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class NmePricingAndPnlUnitTest {

    @Test
    fun `pricing engine matches NME brief test vector`() {
        val tiers = PricingEngine.defaultExampleTiers()

        // $100 cost at 40% target margin yields $166.67 recommended price
        val marginRes = PricingEngine.evaluate(
            costCents = 10000L,
            mode = PricingMode.TARGET_MARGIN,
            targetMarginBps = 4000,
            tiers = tiers,
            rounding = RoundingStrategy.EXACT_CENTS
        )
        assertEquals(16667L, marginRes.recommendedPriceCents)

        // $100 cost at 40% markup yields $140.00
        val markup40 = PricingEngine.calculateMarkupPriceCents(10000L, 4000)
        assertEquals(14000L, markup40)

        // A sale at $150 produces $50 gross profit and 33.33% actual margin
        val customSale = PricingEngine.evaluate(
            costCents = 10000L,
            mode = PricingMode.TARGET_MARGIN,
            targetMarginBps = 4000,
            tiers = tiers,
            rounding = RoundingStrategy.EXACT_CENTS,
            actualSellingPriceOverrideCents = 15000L
        )
        assertEquals(5000L, customSale.grossProfitCents)
        assertEquals(BigDecimal("33.33"), customSale.actualMarginPercent)
        assertTrue(customSale.isBelowTargetMargin)
        assertFalse(customSale.isBelowCost)
    }

    @Test
    fun `tiered markup prevents price drops across tier boundaries`() {
        val tiers = PricingEngine.defaultExampleTiers()
        // Tier 1 max is $5.00 @ 100% markup = $10.00 retail
        // Tier 2 starts at $5.01 @ 80% markup = raw $9.02 -> must floor at $10.00!
        val boundaryResult = PricingEngine.evaluate(
            costCents = 501L,
            mode = PricingMode.TIERED_MARKUP,
            targetMarginBps = 4000,
            tiers = tiers,
            rounding = RoundingStrategy.EXACT_CENTS
        )
        assertTrue(boundaryResult.floorApplied)
        assertEquals(1000L, boundaryResult.recommendedPriceCents)
    }

    @Test
    fun `zero selling price margin is NA and below cost flags alert`() {
        val tiers = PricingEngine.defaultExampleTiers()
        val zeroSale = PricingEngine.evaluate(
            costCents = 1000L,
            mode = PricingMode.TARGET_MARGIN,
            targetMarginBps = 4000,
            tiers = tiers,
            rounding = RoundingStrategy.EXACT_CENTS,
            actualSellingPriceOverrideCents = 0L
        )
        assertNull(zeroSale.actualMarginPercent)
        assertEquals("N/A", MoneyFormat.formatPercent(zeroSale.actualMarginPercent))
        assertTrue(zeroSale.isBelowCost)

        // Margin >= 100% rejected
        val invalidMargin = PricingEngine.evaluate(
            costCents = 1000L,
            mode = PricingMode.TARGET_MARGIN,
            targetMarginBps = 10000,
            tiers = tiers,
            rounding = RoundingStrategy.EXACT_CENTS
        )
        assertNotNull(invalidMargin.validationError)
    }

    @Test
    fun `rounding strategies calculate exact nickel and 99 endings`() {
        assertEquals(16667L, PricingEngine.applyRounding(16667L, RoundingStrategy.EXACT_CENTS))
        assertEquals(16665L, PricingEngine.applyRounding(16667L, RoundingStrategy.NEAREST_NICKEL))
        assertEquals(16699L, PricingEngine.applyRounding(16667L, RoundingStrategy.ENDING_99))
    }

    @Test
    fun `pnl calculator matches NME brief acceptance example`() {
        // $150 part sale + $50 labor, $100 historical part cost, $20 recorded overhead
        // = $200 revenue, $100 COGS, $100 gross profit, $80 net profit, excluding sales tax.
        // Unpaid invoice is included in revenue & receivables, NOT in cash received.
        val now = System.currentTimeMillis()
        val range = PnlCalculator.computeRange(ReportPeriod.DAILY, now)
        val invoice = JobInvoiceEntity(
            id = 1L,
            jobNumber = "JOB-9001",
            invoiceNumber = "INV-9001",
            customerName = "Test Customer",
            invoiceState = "FINALIZED",
            paymentStatus = "UNPAID",
            taxRateBps = 600,
            subtotalCents = 20000L,
            taxCents = 900L, // $9 sales tax on $150 part
            totalCents = 20900L,
            totalCostCents = 10000L,
            amountPaidCents = 0L,
            finalizedAtMillis = now
        )
        val lines = listOf(
            InvoiceLineItemEntity(
                id = 1L,
                invoiceId = 1L,
                lineType = LineType.PART_STOCK.name,
                description = "Test Part",
                quantity = 1,
                unitPriceCents = 15000L,
                unitCostSnapshotCents = 10000L,
                isTaxable = true
            ),
            InvoiceLineItemEntity(
                id = 2L,
                invoiceId = 1L,
                lineType = LineType.LABOR.name,
                description = "Shop Labor",
                quantity = 1,
                unitPriceCents = 5000L,
                unitCostSnapshotCents = 0L,
                isTaxable = false
            )
        )
        val expenses = listOf(
            OperatingExpenseEntity(
                id = 1L,
                expenseDateMillis = now,
                category = "SHOP_SUPPLIES",
                amountCents = 2000L,
                note = "Overhead"
            )
        )

        val summary = PnlCalculator.computePnl(
            period = ReportPeriod.DAILY,
            range = range,
            invoices = listOf(invoice),
            allLineItems = lines,
            payments = emptyList(),
            expenses = expenses
        )

        assertEquals(20000L, summary.totalSalesRevenueCents) // excludes $9 tax!
        assertEquals(15000L, summary.partsRevenueCents)
        assertEquals(5000L, summary.laborRevenueCents)
        assertEquals(10000L, summary.cogsCents)
        assertEquals(10000L, summary.grossProfitCents)
        assertEquals(2000L, summary.operatingExpensesCents)
        assertEquals(8000L, summary.netProfitLossCents)
        assertEquals(900L, summary.collectedSalesTaxCents)
        assertEquals(0L, summary.cashReceivedCents) // unpaid invoice not cash received
        assertEquals(20900L, summary.unpaidReceivablesCents)
    }

    @Test
    fun `csv roundtrip preserves leading zeroes in barcodes and detects duplicates`() {
        val original = listOf(
            InventoryItemEntity(
                id = 1L,
                name = "NGK Spark Plug",
                barcode = "008729514626",
                partNumber = "NGK-4626",
                binLocation = "A1",
                quantityOnHand = 10,
                purchaseCostCents = 285L,
                actualSellingPriceCents = 475L
            )
        )
        val csv = CsvInventoryManager.exportInventoryToCsv(original)
        val preview = CsvInventoryManager.previewInventoryCsv(csv, original)

        assertEquals(1, preview.validCount)
        assertEquals(1, preview.duplicateCount)
        assertEquals(0, preview.errorCount)
        assertEquals("008729514626", preview.rows.first().item.barcode)
    }

    @Test
    fun `receipt ocr parser extracts supplier ref and lines cleanly`() {
        val sampleText = """
            Midwest Parts Wholesale
            Invoice #MW-55821
            2 NGK-4626 Spark Plug 2.85 5.70
            1 ORE-91-522 Mower Blade 12.50
            Freight 8.00
            Total 26.20
        """.trimIndent()

        val draft = ReceiptOcrParser.parseRawOcrText(sampleText)
        assertEquals("Midwest Parts Wholesale", draft.supplierName)
        assertEquals("MW-55821", draft.receiptReference)
        assertEquals(800L, draft.freightCents)
        assertEquals(2620L, draft.reportedTotalCents)
        assertEquals(2, draft.lines.size)
    }

    @Test
    fun `weekly and custom timeframe calculates required tax due by rate and bookkeeper cash pull`() {
        val dayMs = 86_400_000L
        val base = PnlCalculator.computeRange(ReportPeriod.WEEKLY, System.currentTimeMillis()).startMillis
        val customRange = PnlCalculator.computeCustomRange(base, base + 4L * dayMs)

        // Invoice 1: Tehama Standard 8.5% ($100 taxable part + $50 non-taxable labor -> $8.50 tax)
        val invStandard = JobInvoiceEntity(
            id = 10L,
            jobNumber = "JOB-3001",
            invoiceNumber = "INV-3001",
            customerName = "Red Bluff Ranch",
            invoiceState = "FINALIZED",
            paymentStatus = "PAID",
            taxProfileType = "STANDARD",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = 15000L,
            taxCents = 850L,
            totalCents = 15850L,
            totalCostCents = 6000L,
            amountPaidCents = 15850L,
            finalizedAtMillis = base + dayMs
        )
        // Invoice 2: CA Ag Partial Exempt 3.5% ($200 taxable part -> $7.00 tax)
        val invAg = JobInvoiceEntity(
            id = 11L,
            jobNumber = "JOB-3002",
            invoiceNumber = "INV-3002",
            customerName = "Tehama Orchards",
            invoiceState = "FINALIZED",
            paymentStatus = "PAID",
            taxProfileType = "AGRICULTURAL",
            taxProfileLabel = "Ag Partial Exempt",
            taxRateBps = 350,
            subtotalCents = 20000L,
            taxCents = 700L,
            totalCents = 20700L,
            totalCostCents = 11000L,
            amountPaidCents = 20700L,
            finalizedAtMillis = base + 3L * dayMs
        )
        // Invoice 3: Outside custom timeframe (should be excluded!)
        val invOutside = invStandard.copy(
            id = 12L,
            invoiceNumber = "INV-OUT",
            finalizedAtMillis = base + 10L * dayMs
        )

        val lines = listOf(
            InvoiceLineItemEntity(
                id = 1L,
                invoiceId = 10L,
                lineType = LineType.PART_STOCK.name,
                description = "Belt",
                partNumber = "B-1",
                quantity = 1,
                unitPriceCents = 10000L,
                unitCostSnapshotCents = 6000L,
                isTaxable = true
            ),
            InvoiceLineItemEntity(
                id = 2L,
                invoiceId = 10L,
                lineType = LineType.LABOR.name,
                description = "Install Labor",
                quantity = 1,
                unitPriceCents = 5000L,
                unitCostSnapshotCents = 0L,
                isTaxable = false
            ),
            InvoiceLineItemEntity(
                id = 3L,
                invoiceId = 11L,
                lineType = LineType.PART_STOCK.name,
                description = "Hydraulic Hose",
                partNumber = "H-2",
                quantity = 1,
                unitPriceCents = 20000L,
                unitCostSnapshotCents = 11000L,
                isTaxable = true
            ),
            InvoiceLineItemEntity(
                id = 4L,
                invoiceId = 12L,
                lineType = LineType.PART_STOCK.name,
                description = "Outside Part",
                partNumber = "O-1",
                quantity = 1,
                unitPriceCents = 10000L,
                unitCostSnapshotCents = 6000L,
                isTaxable = true
            )
        )

        val payments = listOf(
            com.example.data.db.PaymentEntity(
                id = 1L,
                invoiceId = 10L,
                transactionId = "TXN-1",
                paymentDateMillis = base + dayMs,
                amountCents = 15850L,
                method = com.example.data.db.PaymentMethod.CASH.name
            ),
            com.example.data.db.PaymentEntity(
                id = 2L,
                invoiceId = 10L,
                transactionId = "TXN-2",
                paymentDateMillis = base + 2L * dayMs,
                amountCents = -2000L,
                method = com.example.data.db.PaymentMethod.CASH.name,
                isRefund = true
            ),
            com.example.data.db.PaymentEntity(
                id = 3L,
                invoiceId = 11L,
                transactionId = "TXN-3",
                paymentDateMillis = base + 3L * dayMs,
                amountCents = 10700L,
                method = com.example.data.db.PaymentMethod.CHECK.name
            ),
            com.example.data.db.PaymentEntity(
                id = 4L,
                invoiceId = 11L,
                transactionId = "TXN-4",
                paymentDateMillis = base + 3L * dayMs,
                amountCents = 10000L,
                method = com.example.data.db.PaymentMethod.CARD.name
            ),
            // Voided payment must not affect drawer cash pull
            com.example.data.db.PaymentEntity(
                id = 5L,
                invoiceId = 10L,
                transactionId = "TXN-5",
                paymentDateMillis = base + dayMs,
                amountCents = 50000L,
                method = com.example.data.db.PaymentMethod.CASH.name,
                isVoided = true
            )
        )

        val summary = PnlCalculator.computePnl(
            period = ReportPeriod.CUSTOM,
            range = customRange,
            invoices = listOf(invStandard, invAg, invOutside),
            allLineItems = lines,
            payments = payments,
            expenses = emptyList()
        )

        // Required Sales Tax Due: $8.50 (Standard) + $7.00 (Ag) = $15.50
        assertEquals(2, summary.finalizedInvoiceCount)
        assertEquals(1550L, summary.collectedSalesTaxCents)
        assertEquals(30000L, summary.taxableSalesCents)
        assertEquals(5000L, summary.nonTaxableSalesCents)
        assertEquals(2, summary.taxBreakdown.size)
        assertEquals(850, summary.taxBreakdown[0].taxRateBps)
        assertEquals(850L, summary.taxBreakdown[0].taxDueCents)
        assertEquals(350, summary.taxBreakdown[1].taxRateBps)
        assertEquals(700L, summary.taxBreakdown[1].taxDueCents)

        // Bookkeeper Cash Pull: $158.50 cash - $20.00 cash refund = $138.50 net cash
        // Checks: $107.00 -> Cash + Checks drop = $245.50; Card = $100.00
        assertEquals(13850L, summary.cashPaymentsCents)
        assertEquals(2000L, summary.cashRefundsCents)
        assertEquals(10700L, summary.checkPaymentsCents)
        assertEquals(24550L, summary.cashAndChecksPullCents)
        assertEquals(10000L, summary.cardPaymentsCents)
        assertEquals(34550L, summary.cashReceivedCents)

        // Sales ledger CSV includes both finalized invoices & excludes the outside invoice
        val salesCsv = CsvInventoryManager.exportSalesLedgerToCsv(summary)
        assertTrue(salesCsv.contains("invoice_number"))
        assertTrue(salesCsv.contains("INV-3001"))
        assertTrue(salesCsv.contains("INV-3002"))
        assertFalse(salesCsv.contains("INV-OUT"))
        assertTrue(salesCsv.contains("8.5"))
        assertTrue(salesCsv.contains("3.5"))

        val pnlCsv = CsvInventoryManager.exportPnlToCsv(summary)
        assertTrue(pnlCsv.contains("Bookkeeper Cash to Pull"))
        assertTrue(pnlCsv.contains("138.50"))
        assertTrue(pnlCsv.contains("Required Sales Tax Due"))
        assertTrue(pnlCsv.contains("15.50"))
    }

    @Test
    fun `equipment qr tag payload encodes parses and matches invoice reliably`() {
        val inv1 = JobInvoiceEntity(
            id = 42L,
            jobNumber = "JOB-1042",
            invoiceNumber = "INV-2042",
            customerName = "Tehama Orchards",
            equipmentMakeModel = "Kubota M7060",
            requestedWork = "Replace hydraulic coupler and service PTO"
        )
        val inv2 = JobInvoiceEntity(
            id = 99L,
            jobNumber = "JOB-1099",
            invoiceNumber = "INV-2099",
            customerName = "Red Bluff Landscaping"
        )

        val payload = com.example.data.io.EquipmentTagQrGenerator.buildTagPayload(inv1)
        assertEquals("NME-TAG|INV:INV-2042|JOB:JOB-1042|ID:42", payload)

        val parsed = com.example.data.io.EquipmentTagQrGenerator.parseTagPayload(payload)
        assertNotNull(parsed)
        assertEquals("INV-2042", parsed!!.invoiceNumber)
        assertEquals("JOB-1042", parsed.jobNumber)
        assertEquals(42L, parsed.invoiceId)

        // Direct QR match
        val matched = com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice(payload, listOf(inv1, inv2))
        assertEquals(inv1.id, matched?.id)

        // Survives local/cloud restore where local Room ID changes
        val restoredInv1 = inv1.copy(id = 777L)
        val matchedAfterRestore = com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice(payload, listOf(restoredInv1, inv2))
        assertEquals(777L, matchedAfterRestore?.id)

        // Manual entry fallback by Job # or Invoice # (case-insensitive)
        assertEquals(inv2.id, com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice("job-1099", listOf(inv1, inv2))?.id)
        assertEquals(inv1.id, com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice("inv-2042", listOf(inv1, inv2))?.id)
        assertNull(com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice("NME-TAG|INV:INV-9999|JOB:JOB-9999|ID:999", listOf(inv1, inv2)))
    }

    @Test
    fun `adaptive dymo 61_8x102_8mm transform auto rotates portrait fills badge and clears lanyard slot`() {
        // DYMO LabelWriter 450 portrait 61.8 x 102.8 mm = 2433 x 4047 mils = ~175 x 291 pt
        val portrait = com.example.data.io.EquipmentTagQrGenerator.computeAdaptiveDymoTransform(
            pageWidthPt = 175f,
            pageHeightPt = 291f
        )
        assertTrue("Portrait roll feed must auto-rotate 90 degrees", portrait.rotate90)
        assertFalse(portrait.isFullSheet)
        assertEquals(291f, portrait.canvasWidthPt, 0.1f)
        assertEquals(175f, portrait.canvasHeightPt, 0.1f)
        assertTrue("Tag width should fill >90% of 4-inch badge (was ${portrait.renderedWidthPt})", portrait.renderedWidthPt > 260f)
        assertTrue("Tag height should fill >85% of 2.25-inch badge (was ${portrait.renderedHeightPt})", portrait.renderedHeightPt > 145f)
        val bottomClearance = portrait.canvasHeightPt - (portrait.offsetY + portrait.renderedHeightPt)
        assertTrue("Bottom lanyard slot clearance must be >= 16pt (was $bottomClearance)", bottomClearance >= 15.9f)

        // Landscape 102.8 x 61.8 mm (291 x 175 pt) should not rotate and should render identical size
        val landscape = com.example.data.io.EquipmentTagQrGenerator.computeAdaptiveDymoTransform(
            pageWidthPt = 291f,
            pageHeightPt = 175f
        )
        assertFalse(landscape.rotate90)
        assertFalse(landscape.isFullSheet)
        assertEquals(portrait.renderedWidthPt, landscape.renderedWidthPt, 0.1f)
        assertEquals(portrait.renderedHeightPt, landscape.renderedHeightPt, 0.1f)

        // Full US Letter sheet (612 x 792 pt) keeps true 1:1 physical 4" x 2.25" badge size
        val letter = com.example.data.io.EquipmentTagQrGenerator.computeAdaptiveDymoTransform(
            pageWidthPt = 612f,
            pageHeightPt = 792f
        )
        assertTrue(letter.isFullSheet)
        assertFalse(letter.rotate90)
        assertEquals(1f, letter.scale, 0.001f)
        assertEquals(288f, letter.renderedWidthPt, 0.1f)
        assertEquals(162f, letter.renderedHeightPt, 0.1f)
    }

    @Test
    fun `invoice display breakdown excludes labor from line items and subtotal and lists labor after tax`() {
        val partLine = InvoiceLineItemEntity(
            id = 1L,
            invoiceId = 55L,
            lineType = LineType.PART_STOCK.name,
            description = "Carburetor Kit",
            quantity = 1,
            unitPriceCents = 4000L,
            isTaxable = true
        )
        val laborLine = InvoiceLineItemEntity(
            id = 2L,
            invoiceId = 55L,
            lineType = LineType.LABOR.name,
            description = "Carb Replacement Labor",
            quantity = 1,
            unitPriceCents = 9500L,
            isTaxable = false
        )
        // Tax 8.5% on $40.00 part = $3.40; internal pre-tax revenue = $135.00; total = $138.40
        val invoice = JobInvoiceEntity(
            id = 55L,
            jobNumber = "JOB-1055",
            invoiceNumber = "INV-2055",
            customerName = "Michael Heald",
            equipmentMakeModel = "Husqvarna Saw",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = 13500L,
            taxCents = 340L,
            totalCents = 13840L
        )

        val breakdown = com.example.data.io.PdfInvoiceGenerator.computeInvoiceDisplayBreakdown(
            invoice = invoice,
            lines = listOf(partLine, laborLine)
        )
        assertEquals(1, breakdown.itemLines.size)
        assertEquals("Carburetor Kit", breakdown.itemLines.first().description)
        assertEquals(1, breakdown.laborLines.size)
        assertEquals(4000L, breakdown.itemsSubtotalCents)
        assertEquals(340L, breakdown.taxCents)
        assertEquals(9500L, breakdown.laborTotalCents)
        assertEquals(13840L, breakdown.totalCents)

        val docSummary = com.example.data.io.PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = com.example.data.prefs.ShopSettings(),
            invoice = invoice,
            lines = listOf(partLine, laborLine),
            payments = emptyList()
        )
        val partIdx = docSummary.indexOf("1x Carburetor Kit")
        val subtotalIdx = docSummary.indexOf("Subtotal: $40.00")
        val taxIdx = docSummary.indexOf("Tax (Tehama Standard 8.5%): $3.40")
        val laborIdx = docSummary.indexOf("Labor (Carb Replacement Labor): $95.00")
        val totalIdx = docSummary.indexOf("Total: $138.40")

        assertTrue("Part must appear in line items", partIdx >= 0)
        assertTrue("Subtotal must exclude labor ($40.00)", subtotalIdx > partIdx)
        assertTrue("Tax must appear right after Subtotal", taxIdx > subtotalIdx)
        assertTrue("Labor must appear after Subtotal and Tax", laborIdx > taxIdx)
        assertTrue("Total must appear after Labor", totalIdx > laborIdx)
        assertFalse("Labor must not appear as a quantity line item", docSummary.contains("1x Carb Replacement Labor"))
    }

    @Test
    fun `multi equipment invoice encodes per unit notes shows total count and prints numbered repair tags`() {
        val units = listOf(
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Stihl MS 271 \"Farm Boss\"",
                serialNumber = "ST-101",
                workToBeDone = "Sharpen chain & rebuild carb\nCheck oiler"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Honda HRX217 Mower",
                serialNumber = "HD-202",
                workToBeDone = "Blade balance & drive cable"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Echo PB-580T Blower",
                serialNumber = "EC-303",
                workToBeDone = "Replace pull cord & spark plug"
            )
        )
        val encoded = com.example.data.db.EquipmentUnitsCodec.encode(units)
        val decoded = com.example.data.db.EquipmentUnitsCodec.decode(encoded)
        assertEquals(units, decoded)

        val invoice = JobInvoiceEntity(
            id = 88L,
            jobNumber = "JOB-1088",
            invoiceNumber = "INV-2088",
            customerName = "Tehama Orchards",
            customerPhone = "(530) 555-8800",
            internalNotes = "SECRET_SHOP_MARGIN_NOTE"
        ).withEquipmentUnits(units)

        assertEquals(3, invoice.equipmentCount())
        assertEquals(3, invoice.resolvedEquipmentUnits().size)
        assertTrue(invoice.equipmentMakeModel.contains("+2 more"))

        // Verify each of the 3 repair tags shows its specific piece of equipment, unit number out of 3, total 3, and its own notes
        val settings = com.example.data.prefs.ShopSettings()
        val tag1 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 0)
        val tag2 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 1)
        val tag3 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 2)

        assertTrue(tag1.contains("Unit 1 of 3 (3 Total Equipment on Invoice)"))
        assertTrue(tag1.contains("Stihl MS 271 \"Farm Boss\""))
        assertTrue(tag1.contains("Sharpen chain & rebuild carb"))
        assertFalse(tag1.contains("Blade balance & drive cable"))
        assertFalse(tag1.contains("SECRET_SHOP_MARGIN_NOTE"))

        assertTrue(tag2.contains("Unit 2 of 3 (3 Total Equipment on Invoice)"))
        assertTrue(tag2.contains("Honda HRX217 Mower"))
        assertTrue(tag2.contains("Blade balance & drive cable"))
        assertFalse(tag2.contains("Replace pull cord & spark plug"))

        assertTrue(tag3.contains("Unit 3 of 3 (3 Total Equipment on Invoice)"))
        assertTrue(tag3.contains("Echo PB-580T Blower"))
        assertTrue(tag3.contains("Replace pull cord & spark plug"))
        assertFalse(tag3.contains("Sharpen chain & rebuild carb"))

        // Verify each unit's QR payload includes EQ:X/3 and still resolves directly to the invoice
        val payload2 = com.example.data.io.EquipmentTagQrGenerator.buildTagPayload(invoice, unitNumber = 2, totalUnits = 3)
        assertEquals("NME-TAG|INV:INV-2088|JOB:JOB-1088|ID:88|EQ:2/3", payload2)
        val parsed2 = com.example.data.io.EquipmentTagQrGenerator.parseTagPayload(payload2)
        assertEquals(2, parsed2?.equipmentIndex)
        assertEquals(3, parsed2?.equipmentTotal)
        assertEquals(invoice.id, com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice(payload2, listOf(invoice))?.id)

        // Verify printed customer invoice summary lists total count and all 3 units
        val invoiceSummary = com.example.data.io.PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = settings,
            invoice = invoice,
            lines = emptyList(),
            payments = emptyList()
        )
        assertTrue(invoiceSummary.contains("Equipment Brought In: 3 Total"))
        assertTrue(invoiceSummary.contains("Unit 1 of 3: Stihl MS 271"))
        assertTrue(invoiceSummary.contains("Unit 2 of 3: Honda HRX217 Mower"))
        assertTrue(invoiceSummary.contains("Unit 3 of 3: Echo PB-580T Blower"))
        assertFalse(invoiceSummary.contains("SECRET_SHOP_MARGIN_NOTE"))
    }

    @Test
    fun `per equipment alert banners persist independently and support printing one some or all tags`() {
        val units = listOf(
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Stihl MS 271",
                serialNumber = "S1",
                workToBeDone = "Carb kit",
                tagAlertBanner = "Rush Job"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Honda Mower",
                serialNumber = "S2",
                workToBeDone = "Blade & oil",
                tagAlertBanner = "Call Before Repair"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Echo Blower",
                serialNumber = "S3",
                workToBeDone = "Pull cord",
                tagAlertBanner = ""
            )
        )
        val encoded = com.example.data.db.EquipmentUnitsCodec.encode(units)
        assertEquals(units, com.example.data.db.EquipmentUnitsCodec.decode(encoded))

        // Backwards compatibility: legacy JSON without tagAlertBanner decodes cleanly to blank
        val legacyJson = """[{"makeModel":"Old Saw","serialNumber":"123","workToBeDone":"Tune up"}]"""
        val legacyDecoded = com.example.data.db.EquipmentUnitsCodec.decode(legacyJson)
        assertEquals(1, legacyDecoded.size)
        assertEquals("", legacyDecoded.first().tagAlertBanner)

        val invoice = JobInvoiceEntity(
            id = 91L,
            jobNumber = "JOB-1091",
            invoiceNumber = "INV-2091",
            customerName = "Red Bluff Farms"
        ).withEquipmentUnits(units)

        val settings = com.example.data.prefs.ShopSettings()
        val summary1 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 0)
        val summary2 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 1)
        val summary3 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 2)

        assertTrue(summary1.contains("ALERT: RUSH JOB"))
        assertFalse(summary1.contains("CALL BEFORE REPAIR"))
        assertTrue(summary2.contains("ALERT: CALL BEFORE REPAIR"))
        assertFalse(summary2.contains("RUSH JOB"))
        assertFalse(summary3.contains("ALERT:"))

        // Flexible printing selection: one, subset, or all tags
        assertEquals(
            listOf(1),
            com.example.data.io.EquipmentTagQrGenerator.resolveTargetUnitIndices(3, unitIndices = listOf(1))
        )
        assertEquals(
            listOf(0, 2),
            com.example.data.io.EquipmentTagQrGenerator.resolveTargetUnitIndices(3, unitIndices = listOf(2, 0, 2, 99))
        )
        assertEquals(
            listOf(0, 1, 2),
            com.example.data.io.EquipmentTagQrGenerator.resolveTargetUnitIndices(3, unitIndices = listOf(0, 1, 2))
        )
        assertEquals(
            listOf(0, 1, 2),
            com.example.data.io.EquipmentTagQrGenerator.resolveTargetUnitIndices(3, unitIndex = null)
        )
    }

    @Test
    fun `bookkeeper report includes only invoices where money exchanged hands via payment or refund`() {
        val dayMs = 86_400_000L
        val thisWeek = PnlCalculator.computeRange(ReportPeriod.WEEKLY, System.currentTimeMillis())
        val weekStart = thisWeek.startMillis
        val lastWeekDay = weekStart - 4L * dayMs

        // 1. Finalized THIS week, UNPAID ($0 paid) -> MUST NOT appear on bookkeeper report!
        val invUnpaidThisWeek = JobInvoiceEntity(
            id = 101L,
            jobNumber = "JOB-8101",
            invoiceNumber = "INV-UNPAID-WK",
            customerName = "Unpaid Account Customer",
            invoiceState = "FINALIZED",
            paymentStatus = "UNPAID",
            taxProfileType = "STANDARD",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = 10000L,
            taxCents = 850L,
            totalCents = 10850L,
            amountPaidCents = 0L,
            finalizedAtMillis = weekStart + dayMs
        )

        // 2. Finalized THIS week, ONLY payment was VOIDED -> MUST NOT appear on bookkeeper report!
        val invVoidedPayment = JobInvoiceEntity(
            id = 102L,
            jobNumber = "JOB-8102",
            invoiceNumber = "INV-VOID-PAY",
            customerName = "Mistake Entry Customer",
            invoiceState = "FINALIZED",
            paymentStatus = "UNPAID",
            taxProfileType = "STANDARD",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = 5000L,
            taxCents = 425L,
            totalCents = 5425L,
            amountPaidCents = 0L,
            finalizedAtMillis = weekStart + dayMs
        )

        // 3. Finalized LAST week, PAID in full THIS week -> MUST appear on THIS week's bookkeeper report!
        val invPriorWeekPaidNow = JobInvoiceEntity(
            id = 103L,
            jobNumber = "JOB-8103",
            invoiceNumber = "INV-PRIOR-PAID",
            customerName = "Valley Orchard",
            invoiceState = "FINALIZED",
            paymentStatus = "PAID",
            taxProfileType = "STANDARD",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = 15000L, // $100 taxable part + $50 non-taxable labor
            taxCents = 850L,
            totalCents = 15850L,
            amountPaidCents = 15850L,
            finalizedAtMillis = lastWeekDay
        )

        // 4. Standalone refund finalized THIS week with cash payout -> MUST appear on bookkeeper report!
        val invRefundPaidOut = JobInvoiceEntity(
            id = 104L,
            jobNumber = "JOB-8104",
            invoiceNumber = "INV-REFUND-PAID",
            customerName = "Saw Return Customer",
            invoiceState = "FINALIZED",
            paymentStatus = "PAID",
            taxProfileType = "STANDARD",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = -10000L,
            taxCents = -850L,
            totalCents = -10850L,
            amountPaidCents = -10850L,
            finalizedAtMillis = weekStart + 2L * dayMs
        )

        // 5. Standalone refund finalized THIS week with NO payout yet -> MUST NOT appear on bookkeeper report!
        val invRefundUnpaid = JobInvoiceEntity(
            id = 105L,
            jobNumber = "JOB-8105",
            invoiceNumber = "INV-REFUND-PENDING",
            customerName = "Pending Credit Customer",
            invoiceState = "FINALIZED",
            paymentStatus = "UNPAID",
            taxProfileType = "STANDARD",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = -5000L,
            taxCents = -425L,
            totalCents = -5425L,
            amountPaidCents = 0L,
            finalizedAtMillis = weekStart + 2L * dayMs
        )

        val lines = listOf(
            InvoiceLineItemEntity(1L, 101L, LineType.PART_STOCK.name, description = "Part A", quantity = 1, unitPriceCents = 10000L, isTaxable = true),
            InvoiceLineItemEntity(2L, 102L, LineType.PART_STOCK.name, description = "Part B", quantity = 1, unitPriceCents = 5000L, isTaxable = true),
            InvoiceLineItemEntity(3L, 103L, LineType.PART_STOCK.name, description = "Belt", quantity = 1, unitPriceCents = 10000L, isTaxable = true),
            InvoiceLineItemEntity(4L, 103L, LineType.LABOR.name, description = "Labor", quantity = 1, unitPriceCents = 5000L, isTaxable = false),
            InvoiceLineItemEntity(5L, 104L, LineType.ADJUSTMENT_RETURN.name, description = "Returned Saw", quantity = -1, unitPriceCents = 10000L, isTaxable = true),
            InvoiceLineItemEntity(6L, 105L, LineType.ADJUSTMENT_RETURN.name, description = "Pending Return", quantity = -1, unitPriceCents = 5000L, isTaxable = true)
        )

        val payments = listOf(
            // Voided payment on invVoidedPayment (must be ignored)
            com.example.data.db.PaymentEntity(
                id = 1L,
                invoiceId = 102L,
                transactionId = "TXN-VOID",
                amountCents = 5425L,
                method = com.example.data.db.PaymentMethod.CASH.name,
                isVoided = true,
                paymentDateMillis = weekStart + dayMs
            ),
            // Payment received THIS week on last week's invoice
            com.example.data.db.PaymentEntity(
                id = 2L,
                invoiceId = 103L,
                transactionId = "TXN-PRIOR-PAY",
                amountCents = 15850L,
                method = com.example.data.db.PaymentMethod.CHECK.name,
                paymentDateMillis = weekStart + 2L * dayMs
            ),
            // Cash refund handed out THIS week
            com.example.data.db.PaymentEntity(
                id = 3L,
                invoiceId = 104L,
                transactionId = "TXN-REFUND-CASH",
                amountCents = -10850L,
                method = com.example.data.db.PaymentMethod.CASH.name,
                isRefund = true,
                paymentDateMillis = weekStart + 3L * dayMs
            )
        )

        val summary = PnlCalculator.computePnl(
            period = ReportPeriod.WEEKLY,
            range = thisWeek,
            invoices = listOf(invUnpaidThisWeek, invVoidedPayment, invPriorWeekPaidNow, invRefundPaidOut, invRefundUnpaid),
            allLineItems = lines,
            payments = payments,
            expenses = emptyList()
        )

        // ONLY invPriorWeekPaidNow (paid this week) and invRefundPaidOut (refunded this week) appear!
        val bookkeeperIds = summary.bookkeeperInvoices.map { it.invoice.invoiceNumber }
        assertEquals(listOf("INV-PRIOR-PAID", "INV-REFUND-PAID"), bookkeeperIds)
        assertFalse(bookkeeperIds.contains("INV-UNPAID-WK"))
        assertFalse(bookkeeperIds.contains("INV-VOID-PAY"))
        assertFalse(bookkeeperIds.contains("INV-REFUND-PENDING"))

        // Reconciles to exact cash/check exchanged: +$158.50 check - $108.50 cash refund = +$50.00 net
        assertEquals(5000L, summary.cashReceivedCents)
        assertEquals(0L, summary.bookkeeperTaxableSalesCents)     // +$100 - $100
        assertEquals(5000L, summary.bookkeeperNonTaxableSalesCents) // +$50 labor
        assertEquals(0L, summary.bookkeeperSalesTaxCents)          // +$8.50 - $8.50
        assertEquals(5000L, summary.bookkeeperNetSalesCents)
        assertEquals(summary.cashReceivedCents, summary.bookkeeperNetSalesCents + summary.bookkeeperSalesTaxCents)

        // Sales/Bookkeeper CSV also includes ONLY paid/refunded invoices
        val csv = CsvInventoryManager.exportSalesLedgerToCsv(summary)
        assertTrue(csv.contains("INV-PRIOR-PAID"))
        assertTrue(csv.contains("INV-REFUND-PAID"))
        assertFalse(csv.contains("INV-UNPAID-WK"))
        assertFalse(csv.contains("INV-VOID-PAY"))
        assertFalse(csv.contains("INV-REFUND-PENDING"))
    }

    @Test
    fun `partial payments across two weeks appear when paid without double counting sales or tax`() {
        val dayMs = 86_400_000L
        val week1 = PnlCalculator.computeRange(ReportPeriod.WEEKLY, System.currentTimeMillis())
        val week2 = PnlCalculator.computeRange(ReportPeriod.WEEKLY, week1.endExclusiveMillis + dayMs)

        // $100 taxable part + $50 labor + $8.50 tax = $158.50 total
        val inv = JobInvoiceEntity(
            id = 201L,
            jobNumber = "JOB-8201",
            invoiceNumber = "INV-SPLIT",
            customerName = "Split Pay Ranch",
            invoiceState = "FINALIZED",
            paymentStatus = "PAID",
            taxProfileType = "STANDARD",
            taxProfileLabel = "Tehama Standard",
            taxRateBps = 850,
            subtotalCents = 15000L,
            taxCents = 850L,
            totalCents = 15850L,
            amountPaidCents = 15850L,
            finalizedAtMillis = week1.startMillis + dayMs
        )
        val lines = listOf(
            InvoiceLineItemEntity(1L, 201L, LineType.PART_STOCK.name, description = "Pump", quantity = 1, unitPriceCents = 10000L, isTaxable = true),
            InvoiceLineItemEntity(2L, 201L, LineType.LABOR.name, description = "Install", quantity = 1, unitPriceCents = 5000L, isTaxable = false)
        )
        val payments = listOf(
            // 50% paid in Week 1 ($79.25)
            com.example.data.db.PaymentEntity(
                id = 1L,
                invoiceId = 201L,
                transactionId = "TXN-W1",
                amountCents = 7925L,
                method = com.example.data.db.PaymentMethod.CASH.name,
                paymentDateMillis = week1.startMillis + 2L * dayMs
            ),
            // Remaining 50% paid in Week 2 ($79.25)
            com.example.data.db.PaymentEntity(
                id = 2L,
                invoiceId = 201L,
                transactionId = "TXN-W2",
                amountCents = 7925L,
                method = com.example.data.db.PaymentMethod.CHECK.name,
                paymentDateMillis = week2.startMillis + dayMs
            )
        )

        val s1 = PnlCalculator.computePnl(ReportPeriod.WEEKLY, week1, listOf(inv), lines, payments, emptyList())
        val s2 = PnlCalculator.computePnl(ReportPeriod.WEEKLY, week2, listOf(inv), lines, payments, emptyList())

        assertEquals(1, s1.bookkeeperInvoices.size)
        assertEquals(1, s2.bookkeeperInvoices.size)
        assertEquals(7925L, s1.bookkeeperNetSalesCents + s1.bookkeeperSalesTaxCents)
        assertEquals(7925L, s2.bookkeeperNetSalesCents + s2.bookkeeperSalesTaxCents)
        // Combined across both weeks equals exact original invoice totals — zero double-counting!
        assertEquals(15000L, s1.bookkeeperNetSalesCents + s2.bookkeeperNetSalesCents)
        assertEquals(850L, s1.bookkeeperSalesTaxCents + s2.bookkeeperSalesTaxCents)
    }

    @Test
    fun `amazon 2 page order pdf raw ocr extracts exact 6 items order number and zero mismatch`() {
        val rawAmazonPdfOcr = """
            amazon.com
            Details for Order #113-2235731-4057002
            Order Placed: December 28, 2026
            Amazon.com order number: 113-2235731-4057002
            Order Total: USD 149.35
            Not Yet Shipped
            Items Ordered Price
            1 of: Baboni Dog Door for Door,Durable Plastic Frame,Small(Plus) | Pets Up to 20 Lb,for Interior and Exterior Doors,Aluminum L
            ock,Metal Panel,Strong Magnetic Flaps, Never Rust
            Sold by and invoiced on behalf of: Baboni Direct (seller profile)
            Condition: New
            $49.99
            Shipping Address:
            dan maplesden
            1899 MAIN ST
            RED BLUFF, CA 96080-2358
            United States
            Shipping Speed:
            FREE Prime Delivery
            Shipped on December 29, 2026
            Items Ordered Price
            1 of: HAISHINE Set of Two Carburetor Mount Bolts Studs Fit Hon GX240 GX270 GX340 GX390 13HP 8 * 106 mm
            Sold by and invoiced on behalf of: Haishine (seller profile)
            Business Price
            Condition: New
            $6.85
            1 of: TPmax 4-1/2" x7/8'' Stripping Discs Rust Remover Wheel Remove Paint and Oxidation Poly Strip Wheel Disc A
            brasive Angle Grinding Wheel - 10 Pack(Purple)
            Sold by and invoiced on behalf of: ur excellent (seller profile)
            Seller Credentials: ISO 9001:2015 - Quality Management Systems - Requirements
            Condition: New
            $26.99
            1 of: SIMPERAC Carburetor for Predator 420cc Generator 9000 8750 7000 6500 5500 Watt 13HP 14HP 15HP 16HP Gasoline
            Portable Gen
            erator with Air Filter Fuel Shut-off Valve
            Sold by and invoiced on behalf of: SIMPERAC (seller profile)
            Condition: New
            $23.98
            1 of: CCTI Rebar Tie Wire - 16.5 Gauge Black Soft Annealed 3.5 lb. Roll (Approx 390 Ft) - 1 Pack...
            Sold by and invoiced on behalf of: Opus-Equipment (seller profile)
            Seller Credentials: Classified Small Business - Gartner Standard
            Condition: New
            $15.90
            Shipping Address:
            dan maplesden
            1899 MAIN ST
            RED BLUFF, CA 96080-2358
            United States
            Item(s) Subtotal: $73.72
            Shipping & Handling: $0.00
            -----
            Total before tax: $73.72
            Shipping Speed:
            FREE Prime Delivery
            Sales Tax: $0.00
            -----
            Total for This Shipment: $73.72
            -----
            Shipped on December 29, 2026
            Items Ordered Price
            1 of: ZJNGVF Flap Discs 4 1/2 for Angle Grinder Self-Sharpening Purple Ceramic | 40/60/80/120 Grit Options, 20 Pack, 7/8"
            Bore, T29 Type, for Metal Grinding, Weld Cleaning, Rust Removal, Surface Finishing
            Sold by and invoiced on behalf of: MingToolTrading (seller profile)
            Business Price
            Condition: New
            $25.64
            Shipping Address:
            dan maplesden
            1899 MAIN ST
            RED BLUFF, CA 96080-2358
            United States
            Shipping Speed:
            FREE Prime Delivery
            Item(s) Subtotal: $25.64
            Shipping & Handling: $0.00
            -----
            Total before tax: $25.64
            Sales Tax: $0.00
            -----
            Total for This Shipment: $25.64
            -----
            Payment information
            Payment Method:
            MasterCard | Last digits: 2464
            Billing address
            DAN MAPLESDEN
            1899 MAIN ST
            RED BLUFF, CA 96080
            United States
            Item(s) Subtotal: USD 149.35
            Shipping & Handling: USD 0.00
            Total before tax: USD 149.35
            Estimated tax to be collected: USD 0.00
            Grand Total: USD 149.35
        """.trimIndent()

        val draft = ReceiptOcrParser.parseRawOcrText(rawAmazonPdfOcr)

        assertEquals("Amazon.com", draft.supplierName)
        assertEquals("113-2235731-4057002", draft.receiptReference)
        assertEquals(14935L, draft.reportedTotalCents)
        assertEquals(0L, draft.freightCents)
        assertEquals(6, draft.lines.size)

        val sumCents = draft.lines.sumOf { it.quantity * it.unitCostCents }
        assertEquals(14935L, sumCents)

        assertTrue(draft.lines.none { it.description.equals("OCR Part Line", ignoreCase = true) })
        assertTrue(draft.lines[0].description.contains("Baboni Dog Door"))
        assertTrue(draft.lines[0].description.contains("Aluminum Lock,Metal Panel"))
        assertEquals(4999L, draft.lines[0].unitCostCents)

        assertTrue(draft.lines[1].description.contains("HAISHINE Set of Two Carburetor Mount Bolts"))
        assertEquals(685L, draft.lines[1].unitCostCents)

        assertTrue(draft.lines[2].description.contains("TPmax 4-1/2\" x7/8'' Stripping Discs"))
        assertTrue(draft.lines[2].description.contains("Abrasive Angle Grinding Wheel"))
        assertEquals(2699L, draft.lines[2].unitCostCents)

        assertTrue(draft.lines[3].description.contains("SIMPERAC Carburetor for Predator 420cc"))
        assertTrue(draft.lines[3].description.contains("Portable Generator with Air Filter"))
        assertEquals(2398L, draft.lines[3].unitCostCents)

        assertTrue(draft.lines[4].description.contains("CCTI Rebar Tie Wire"))
        assertEquals(1590L, draft.lines[4].unitCostCents)

        assertTrue(draft.lines[5].description.contains("ZJNGVF Flap Discs 4 1/2"))
        assertTrue(draft.lines[5].description.contains("Bore, T29 Type"))
        assertEquals(2564L, draft.lines[5].unitCostCents)
    }

    @Test
    fun `amazon 2 page order pdf spatial mlkit bounding boxes pairs columns and skips subtotals`() {
        // Simulate ML Kit returning left-column blocks first and right-column price/subtotal blocks separately
        val page1 = listOf(
            OcrTextLine("amazon.com", 70, 60, 210, 95),
            OcrTextLine("Details for Order #113-2235731-4057002", 340, 100, 650, 120),
            OcrTextLine("Order Placed: December 28, 2026", 70, 130, 340, 148),
            OcrTextLine("Amazon.com order number: 113-2235731-4057002", 70, 152, 460, 170),
            OcrTextLine("Order Total: USD 149.35", 70, 174, 280, 192),
            OcrTextLine("Items Ordered", 70, 230, 190, 248),
            OcrTextLine("1 of: Baboni Dog Door for Door,Aluminum L", 70, 255, 700, 273),
            OcrTextLine("ock,Metal Panel,Strong Magnetic Flaps", 70, 276, 400, 294),
            OcrTextLine("Sold by and invoiced on behalf of: Baboni Direct", 70, 298, 430, 314),
            OcrTextLine("Condition: New", 70, 318, 170, 334),
            // Shipment 2 left column
            OcrTextLine("1 of: HAISHINE Set of Two Carburetor Mount Bolts", 70, 520, 710, 538),
            OcrTextLine("Condition: New", 70, 560, 170, 576),
            OcrTextLine("1 of: TPmax 4-1/2\" Stripping Discs A", 70, 600, 710, 618),
            OcrTextLine("brasive Angle Grinding Wheel", 70, 621, 380, 639),
            OcrTextLine("1 of: SIMPERAC Carburetor Predator 420cc Gen", 70, 690, 710, 708),
            OcrTextLine("erator with Air Filter", 70, 711, 320, 729),
            OcrTextLine("1 of: CCTI Rebar Tie Wire 16.5 Gauge", 70, 780, 680, 798),
            OcrTextLine("Shipping Address:", 70, 860, 220, 878),
            OcrTextLine("dan maplesden", 70, 882, 200, 900),
            OcrTextLine("United States", 70, 926, 200, 944),
            // Separate right-column price & subtotal blocks emitted out-of-order by ML Kit
            OcrTextLine("Price", 845, 230, 910, 248),
            OcrTextLine("$49.99", 845, 255, 910, 273),
            OcrTextLine("$6.85", 855, 520, 910, 538),
            OcrTextLine("$26.99", 845, 600, 910, 618),
            OcrTextLine("$23.98", 845, 690, 910, 708),
            OcrTextLine("$15.90", 845, 780, 910, 798),
            OcrTextLine("Item(s) Subtotal:", 690, 860, 825, 878),
            OcrTextLine("$73.72", 845, 860, 910, 878),
            OcrTextLine("Shipping & Handling:", 675, 882, 825, 900),
            OcrTextLine("$0.00", 855, 882, 910, 900),
            OcrTextLine("Total before tax:", 700, 926, 825, 944),
            OcrTextLine("$73.72", 845, 926, 910, 944)
        )
        val page2 = listOf(
            OcrTextLine("FREE Prime Delivery", 70, 90, 240, 108),
            OcrTextLine("Total for This Shipment:", 640, 90, 825, 108),
            OcrTextLine("$73.72", 845, 90, 910, 108),
            OcrTextLine("1 of: ZJNGVF Flap Discs 4 1/2 for Angle Grinder", 70, 200, 710, 218),
            OcrTextLine("Bore, T29 Type, for Metal Grinding", 70, 221, 410, 239),
            OcrTextLine("$25.64", 845, 200, 910, 218),
            OcrTextLine("Item(s) Subtotal:", 690, 300, 825, 318),
            OcrTextLine("$25.64", 845, 300, 910, 318),
            OcrTextLine("Total for This Shipment:", 640, 360, 825, 378),
            OcrTextLine("$25.64", 845, 360, 910, 378),
            OcrTextLine("Grand Total: USD 149.35", 710, 580, 910, 598)
        )

        val draft = ReceiptOcrParser.parsePositionedPages(listOf(page1, page2))

        assertEquals("Amazon.com", draft.supplierName)
        assertEquals("113-2235731-4057002", draft.receiptReference)
        assertEquals(14935L, draft.reportedTotalCents)
        assertEquals(6, draft.lines.size)
        assertEquals(14935L, draft.lines.sumOf { it.quantity * it.unitCostCents })
        assertTrue(draft.lines.none { it.description.equals("OCR Part Line", ignoreCase = true) })
        assertEquals(4999L, draft.lines[0].unitCostCents)
        assertEquals(685L, draft.lines[1].unitCostCents)
        assertEquals(2699L, draft.lines[2].unitCostCents)
        assertEquals(2398L, draft.lines[3].unitCostCents)
        assertEquals(1590L, draft.lines[4].unitCostCents)
        assertEquals(2564L, draft.lines[5].unitCostCents)
    }

    @Test
    fun `amazon split block mlkit dump pairs queued prices and filters separated subtotals`() {
        val splitColumnDump = """
            amazon.com
            Order Placed: December 28, 2026
            Details for Order #113-2235731-4057002
            Order Total: USD 56.84
            1 of: Baboni Dog Door
            Condition: New
            1 of: HAISHINE Carburetor Mount Bolts
            Condition: New
            $49.99
            $6.85
            Item(s) Subtotal:
            Shipping & Handling:
            Total before tax:
            Total for This Shipment:
            $56.84
            $0.00
            $56.84
            $56.84
            Grand Total:
            USD 56.84
        """.trimIndent()

        val draft = ReceiptOcrParser.parseRawOcrText(splitColumnDump)

        assertEquals("Amazon.com", draft.supplierName)
        assertEquals("113-2235731-4057002", draft.receiptReference)
        assertEquals(5684L, draft.reportedTotalCents)
        assertEquals(2, draft.lines.size)
        assertEquals("Baboni Dog Door", draft.lines[0].description)
        assertEquals(4999L, draft.lines[0].unitCostCents)
        assertEquals("HAISHINE Carburetor Mount Bolts", draft.lines[1].description)
        assertEquals(685L, draft.lines[1].unitCostCents)
    }

    @Test
    fun `tabular multi column wholesale pdf reconstructs rows and infers middle column quantity`() {
        val page = listOf(
            OcrTextLine("Oregon Turf Supply", 60, 50, 320, 75),
            OcrTextLine("Invoice Number: OR-90841", 60, 85, 310, 105),
            OcrTextLine("4140-400", 60, 160, 160, 180),
            OcrTextLine("Ignition Coil Module", 180, 160, 460, 180),
            OcrTextLine("2", 520, 160, 545, 180),
            OcrTextLine("$34.50", 600, 160, 680, 180),
            OcrTextLine("$69.00", 740, 160, 820, 180),
            OcrTextLine("ORE-91-522", 60, 200, 175, 220),
            OcrTextLine("Heavy Duty Mower Blade", 180, 200, 480, 220),
            OcrTextLine("1", 520, 200, 545, 220),
            OcrTextLine("$12.50", 600, 200, 680, 220),
            OcrTextLine("$12.50", 740, 200, 820, 220),
            OcrTextLine("Subtotal", 600, 260, 690, 280),
            OcrTextLine("$81.50", 740, 260, 820, 280),
            OcrTextLine("Freight", 600, 290, 690, 310),
            OcrTextLine("$10.00", 740, 290, 820, 310),
            OcrTextLine("Invoice Total", 580, 325, 700, 345),
            OcrTextLine("$91.50", 740, 325, 820, 345)
        )

        val draft = ReceiptOcrParser.parsePositionedPages(listOf(page))

        assertEquals("Oregon Turf Supply", draft.supplierName)
        assertEquals("OR-90841", draft.receiptReference)
        assertEquals(1000L, draft.freightCents)
        assertEquals(9150L, draft.reportedTotalCents)
        assertEquals(2, draft.lines.size)

        assertEquals("4140-400", draft.lines[0].partSku)
        assertEquals(2, draft.lines[0].quantity)
        assertEquals(3450L, draft.lines[0].unitCostCents)
        assertTrue(draft.lines[0].description.contains("Ignition Coil Module"))

        assertEquals("ORE-91-522", draft.lines[1].partSku)
        assertEquals(1, draft.lines[1].quantity)
        assertEquals(1250L, draft.lines[1].unitCostCents)
        assertEquals(8150L, draft.lines.sumOf { it.quantity * it.unitCostCents })
    }
}

