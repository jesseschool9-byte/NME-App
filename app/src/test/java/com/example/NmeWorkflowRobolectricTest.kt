package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.LineType
import com.example.data.db.NmeDatabase
import com.example.data.db.PaymentMethod
import com.example.data.db.ReceiptLineDestination
import com.example.data.db.SupplierReceiptEntity
import com.example.data.db.SupplierReceiptLineEntity
import com.example.data.db.completedEquipmentCount
import com.example.data.db.equipmentCount
import com.example.data.db.isNoChargeInvoice
import com.example.data.db.resolvedEquipmentUnits
import com.example.data.db.toggleEquipmentUnitCompleted
import com.example.data.io.BackupRestoreManager
import com.example.data.io.PdfInvoiceGenerator
import com.example.data.prefs.SettingsStore
import com.example.data.repo.FinalizeInvoiceResult
import com.example.data.repo.PostReceiptResult
import com.example.data.repo.ShopRepository
import com.example.domain.PnlCalculator
import com.example.domain.PricingMode
import com.example.domain.ReportPeriod
import com.example.domain.RoundingStrategy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NmeWorkflowRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: NmeDatabase
    private lateinit var settingsStore: SettingsStore
    private lateinit var repo: ShopRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NmeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsStore(context)
        repo = ShopRepository(db, settingsStore)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `sale updates stock and cogs once payment does not double post and return reverses cleanly`() = runTest {
        // 1. Add inventory item with leading-zero barcode
        val itemId = repo.saveInventoryItem(
            InventoryItemEntity(
                name = "Test Mower Blade",
                barcode = "001234567890",
                partNumber = "BLD-100",
                quantityOnHand = 5,
                purchaseCostCents = 10000L,
                actualSellingPriceCents = 15000L
            )
        ).getOrThrow()

        // Duplicate barcode rejected
        val dupResult = repo.saveInventoryItem(
            InventoryItemEntity(
                name = "Duplicate Blade",
                barcode = "001234567890",
                quantityOnHand = 2
            )
        )
        assertTrue(dupResult.isFailure)

        // Prevent negative inventory
        val negResult = repo.adjustStock(itemId, -10)
        assertTrue(negResult.isFailure)

        // 2. Create job and add part + labor
        val invoiceId = repo.createNewDraftJob(
            customerName = "Jesse Test",
            customerPhone = "555-0100",
            customerAddress = "",
            equipmentMakeModel = "Toro TimeMaster",
            serialNumber = "TM-551",
            requestedWork = "Replace blade",
            repairDescription = "Installed blade",
            internalNotes = "SECRET_INTERNAL_COST_NOTE"
        )
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = invoiceId,
                lineType = LineType.PART_STOCK.name,
                inventoryItemId = itemId,
                description = "Test Mower Blade",
                partNumber = "BLD-100",
                quantity = 2,
                unitPriceCents = 15000L,
                unitCostSnapshotCents = 10000L,
                isTaxable = true
            )
        )
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = invoiceId,
                lineType = LineType.LABOR.name,
                description = "Install Labor",
                quantity = 1,
                unitPriceCents = 5000L,
                unitCostSnapshotCents = 0L,
                isTaxable = false
            )
        )

        // Verify Tehama County 8.50% applies to $300 parts ($25.50 tax) and NOT to $50 labor
        val beforeFinalize = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(850, beforeFinalize.taxRateBps)
        assertEquals(35000L, beforeFinalize.subtotalCents)
        assertEquals(2550L, beforeFinalize.taxCents)
        assertEquals(37550L, beforeFinalize.totalCents)

        // 3. Finalize invoice -> stock drops 5 -> 3
        val firstFinalize = repo.finalizeInvoice(invoiceId)
        assertTrue(firstFinalize is FinalizeInvoiceResult.Success)
        assertEquals(3, db.inventoryDao().getById(itemId)!!.quantityOnHand)

        // Second finalize blocked (no double decrement!)
        val secondFinalize = repo.finalizeInvoice(invoiceId)
        assertTrue(secondFinalize is FinalizeInvoiceResult.AlreadyFinalized)
        assertEquals(3, db.inventoryDao().getById(itemId)!!.quantityOnHand)

        // 4. Record partial payment -> status becomes PARTIAL, stock unchanged
        repo.recordPayment(invoiceId, 10000L, PaymentMethod.CASH, isRefund = false, referenceNote = "Deposit").getOrThrow()
        val afterPay = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals("PARTIAL", afterPay.paymentStatus)
        assertEquals(10000L, afterPay.amountPaidCents)
        assertEquals(3, db.inventoryDao().getById(itemId)!!.quantityOnHand)

        // 5. Documented customer return restores 1 unit of stock and reverses COGS
        repo.recordCustomerReturnOrAdjustment(
            invoiceId = invoiceId,
            description = "Unused extra blade",
            returnQuantity = 1,
            unitRefundPriceCents = 15000L,
            unitCostReversalCents = 10000L,
            inventoryItemId = itemId,
            restockInventory = true,
            isTaxable = true
        ).getOrThrow()
        assertEquals(4, db.inventoryDao().getById(itemId)!!.quantityOnHand)
        val afterReturn = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(10000L, afterReturn.totalCostCents) // 20000 - 10000

        // 6. Verify customer-facing document never leaks internal notes or wholesale cost
        val customerDocText = PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = settingsStore.currentSettings(),
            invoice = afterReturn,
            lines = db.jobInvoiceDao().getLineItemsForInvoice(invoiceId),
            payments = db.paymentDao().getPaymentsForInvoice(invoiceId)
        )
        assertTrue(customerDocText.contains("Jesse Test"))
        assertTrue(customerDocText.contains("Test Mower Blade"))
        assertTrue(!customerDocText.contains("SECRET_INTERNAL_COST_NOTE"))
        assertTrue(!customerDocText.contains("Wholesale"))
    }

    @Test
    fun `tehama county defaults agricultural tax account override lock and zip v2 restore`() = runTest {
        // 1. Verify shop defaults match Tehama County, CA & user preferences
        val defaults = settingsStore.currentSettings()
        assertEquals(PricingMode.TIERED_MARKUP, defaults.pricingMode)
        assertEquals(RoundingStrategy.EXACT_CENTS, defaults.roundingStrategy)
        assertEquals(850, defaults.defaultSalesTaxBps)
        assertEquals(350, defaults.defaultAgTaxBps)
        assertTrue(defaults.taxPartsByDefault)
        assertFalse(defaults.taxLaborByDefault)
        assertTrue(defaults.taxFeesByDefault)

        // 2. Save a qualifying California Agricultural customer account
        val agAccountId = repo.saveCustomerAccount(
            CustomerAccountEntity(
                name = "Cottonwood Creek Orchards",
                phone = "(530) 555-0188",
                address = "Red Bluff, CA",
                taxProfile = CustomerTaxProfile.AGRICULTURAL.name,
                exemptionCertRef = "CDTFA-230-D-8812"
            )
        ).getOrThrow()

        // 3. Create an invoice for the Agricultural account -> auto-resolves 3.50%
        val agInvoiceId = repo.createNewDraftJob(
            customerName = "Cottonwood Creek Orchards",
            customerPhone = "(530) 555-0188",
            customerAddress = "Red Bluff, CA",
            equipmentMakeModel = "Kubota M7060",
            serialNumber = "KB-7060-9",
            requestedWork = "Hydraulic filter & service",
            repairDescription = "",
            internalNotes = "AG_INTERNAL_ONLY_MARGIN",
            customerAccountId = agAccountId,
            taxProfile = CustomerTaxProfile.AGRICULTURAL,
            taxExemptionCertRef = "CDTFA-230-D-8812"
        )
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = agInvoiceId,
                lineType = LineType.PART_DIRECT_JOB.name,
                description = "Hydraulic Pump Kit",
                quantity = 1,
                unitPriceCents = 20000L, // $200.00 taxable @ 3.50% = $7.00
                unitCostSnapshotCents = 12000L,
                isTaxable = true
            )
        )
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = agInvoiceId,
                lineType = LineType.LABOR.name,
                description = "Shop Labor",
                quantity = 1,
                unitPriceCents = 7500L, // $75.00 non-taxable
                unitCostSnapshotCents = 0L,
                isTaxable = false
            )
        )

        val agDraft = db.jobInvoiceDao().getInvoiceById(agInvoiceId)!!
        assertEquals(CustomerTaxProfile.AGRICULTURAL.name, agDraft.taxProfileType)
        assertEquals(350, agDraft.taxRateBps)
        assertEquals("CDTFA-230-D-8812", agDraft.taxExemptionCertRef)
        assertEquals(27500L, agDraft.subtotalCents)
        assertEquals(700L, agDraft.taxCents) // 3.50% of $200
        assertEquals(28200L, agDraft.totalCents)

        // 4. Per-invoice tax override on draft works (e.g., switch to 5.00% custom, then back to Ag 3.50%)
        repo.updateInvoiceTaxProfile(agInvoiceId, CustomerTaxProfile.CUSTOM, customTaxRateBps = 500, taxExemptionCertRef = "SPECIAL-5").getOrThrow()
        val customDraft = db.jobInvoiceDao().getInvoiceById(agInvoiceId)!!
        assertEquals(500, customDraft.taxRateBps)
        assertEquals(1000L, customDraft.taxCents) // 5.00% of $200
        assertEquals(28500L, customDraft.totalCents)

        repo.updateInvoiceTaxProfile(agInvoiceId, CustomerTaxProfile.AGRICULTURAL, taxExemptionCertRef = "CDTFA-230-D-8812").getOrThrow()

        // 5. Finalize invoice -> tax rate locks and subsequent overrides are rejected
        assertTrue(repo.finalizeInvoice(agInvoiceId) is FinalizeInvoiceResult.Success)
        val lockedOverride = repo.updateInvoiceTaxProfile(agInvoiceId, CustomerTaxProfile.TAX_EXEMPT)
        assertTrue(lockedOverride.isFailure)

        // 6. Verify customer-facing PDF summary shows Ag tax label & cert ref, never internal notes
        val finalizedAg = db.jobInvoiceDao().getInvoiceById(agInvoiceId)!!
        val pdfText = PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = settingsStore.currentSettings(),
            invoice = finalizedAg,
            lines = db.jobInvoiceDao().getLineItemsForInvoice(agInvoiceId),
            payments = emptyList()
        )
        assertTrue(pdfText.contains("Ag Partial Exempt"))
        assertTrue(pdfText.contains("3.5%"))
        assertTrue(pdfText.contains("CDTFA-230-D-8812"))
        assertFalse(pdfText.contains("AG_INTERNAL_ONLY_MARGIN"))

        // 7. ZIP v2 Backup & Restore roundtrip preserves customer accounts & invoice tax snapshots
        val baos = ByteArrayOutputStream()
        BackupRestoreManager.exportFullBackupZip(context, db, settingsStore, baos)

        db.customerAccountDao().deleteAll()
        db.jobInvoiceDao().deleteAllInvoices()
        assertEquals(0, db.customerAccountDao().getAll().size)

        BackupRestoreManager.restoreFullBackupZip(
            context,
            db,
            settingsStore,
            ByteArrayInputStream(baos.toByteArray())
        )
        val restoredAccounts = db.customerAccountDao().getAll()
        assertEquals(1, restoredAccounts.size)
        assertEquals("Cottonwood Creek Orchards", restoredAccounts.first().name)
        assertEquals("CDTFA-230-D-8812", restoredAccounts.first().exemptionCertRef)

        val restoredInvoice = db.jobInvoiceDao().getAllInvoices().first()
        assertEquals(CustomerTaxProfile.AGRICULTURAL.name, restoredInvoice.taxProfileType)
        assertEquals(350, restoredInvoice.taxRateBps)
        assertEquals("CDTFA-230-D-8812", restoredInvoice.taxExemptionCertRef)
        assertEquals(350, settingsStore.currentSettings().defaultAgTaxBps)
    }

    @Test
    fun `supplier receipt split workflow duplicate guard and full zip backup restore roundtrip`() = runTest {
        val draftJobId = repo.createNewDraftJob("Customer A", "", "", "Stihl MS250", "", "", "", "")
        val receipt = SupplierReceiptEntity(
            supplierName = "Oregon Dist",
            receiptReference = "ORD-991",
            subtotalCents = 4000L,
            freightCents = 400L,
            receiptReportedTotalCents = 4400L
        )
        val line = SupplierReceiptLineEntity(
            receiptId = 0L,
            partSku = "CHN-18",
            description = "18in Saw Chain",
            quantity = 4,
            unitCostCents = 1000L,
            destination = ReceiptLineDestination.SPLIT.name,
            stockQty = 3,
            jobQty = 1,
            targetInvoiceId = draftJobId
        )

        val postResult = repo.postSupplierReceipt(receipt, listOf(line))
        assertTrue(postResult is PostReceiptResult.Success)
        val success = postResult as PostReceiptResult.Success
        assertEquals(1, success.stockLinesPosted)
        assertEquals(1, success.directJobLinesPosted)

        // Verify 3 added to stock with landed unit cost ($10 base + $1 freight = $11.00 = 1100 cents)
        val stockItem = db.inventoryDao().getByPartNumber("CHN-18")!!
        assertEquals(3, stockItem.quantityOnHand)
        assertEquals(1100L, stockItem.purchaseCostCents)

        // Verify 1 attached directly to draft job
        val jobLines = db.jobInvoiceDao().getLineItemsForInvoice(draftJobId)
        assertEquals(1, jobLines.size)
        assertEquals(LineType.PART_DIRECT_JOB.name, jobLines.first().lineType)
        assertEquals(1100L, jobLines.first().unitCostSnapshotCents)

        // Duplicate receipt blocked
        val dupPost = repo.postSupplierReceipt(receipt, listOf(line))
        assertTrue(dupPost is PostReceiptResult.DuplicateDetected)

        // Full ZIP Backup & Restore roundtrip
        val baos = ByteArrayOutputStream()
        val exportSummary = BackupRestoreManager.exportFullBackupZip(context, db, settingsStore, baos)
        assertEquals(1, exportSummary.inventoryCount)
        assertEquals(1, exportSummary.invoiceCount)

        // Wipe database then restore from ZIP
        db.inventoryDao().deleteAll()
        db.jobInvoiceDao().deleteAllInvoices()
        assertEquals(0, db.inventoryDao().getAll().size)

        val restoreSummary = BackupRestoreManager.restoreFullBackupZip(
            context,
            db,
            settingsStore,
            ByteArrayInputStream(baos.toByteArray())
        )
        assertEquals(1, restoreSummary.inventoryCount)
        assertEquals(1, restoreSummary.invoiceCount)
        assertEquals(3, db.inventoryDao().getByPartNumber("CHN-18")!!.quantityOnHand)
    }

    @Test
    fun `equipment qr bitmap renders valid matrix and tag summary excludes internal notes`() = runTest {
        val invoiceId = repo.createNewDraftJob(
            customerName = "Red Bluff Farms",
            customerPhone = "(530) 555-0199",
            customerAddress = "Red Bluff, CA",
            equipmentMakeModel = "John Deere Z930M",
            serialNumber = "JD-930-884",
            requestedWork = "Replace spindle bearings, sharpen blades, oil change",
            repairDescription = "",
            internalNotes = "INTERNAL_COST_DO_NOT_PRINT"
        )
        val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        val payload = com.example.data.io.EquipmentTagQrGenerator.buildTagPayload(invoice)
        val qrBmp = com.example.data.io.EquipmentTagQrGenerator.generateQrBitmap(payload, 256)
        assertEquals(256, qrBmp.width)
        assertEquals(256, qrBmp.height)
        var blackPixels = 0
        var whitePixels = 0
        for (y in 0 until 256 step 4) {
            for (x in 0 until 256 step 4) {
                when (qrBmp.getPixel(x, y)) {
                    android.graphics.Color.BLACK -> blackPixels++
                    android.graphics.Color.WHITE -> whitePixels++
                }
            }
        }
        qrBmp.recycle()
        assertTrue("QR bitmap should contain black modules", blackPixels > 100)
        assertTrue("QR bitmap should contain white modules", whitePixels > 100)

        val settings = settingsStore.currentSettings()
        val tagText = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(
            settings = settings,
            invoice = invoice,
            tagBannerNote = "Call Before Repair"
        )
        assertTrue(tagText.contains("CALL BEFORE REPAIR"))
        assertTrue(tagText.contains("John Deere Z930M"))
        assertTrue(tagText.contains("Replace spindle bearings"))
        assertTrue(tagText.contains(payload))
        assertFalse(tagText.contains("INTERNAL_COST_DO_NOT_PRINT"))
    }

    @Test
    fun `multi equipment job persists through backup restore and generates numbered qr tags`() = runTest {
        val units = listOf(
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Husqvarna 455 Rancher",
                serialNumber = "HQ-11",
                workToBeDone = "New bar and chain"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Stihl FS 91R Trimmer",
                serialNumber = "ST-22",
                workToBeDone = "Carb clean and fuel lines"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Toro TimeMaster 30",
                serialNumber = "TM-33",
                workToBeDone = "Belt replacement"
            )
        )
        val invoiceId = repo.createNewDraftJob(
            customerName = "Valley Landscape Co",
            customerPhone = "(530) 555-3000",
            customerAddress = "Red Bluff, CA",
            equipmentMakeModel = "",
            serialNumber = "",
            requestedWork = "",
            repairDescription = "",
            internalNotes = "HIDDEN_INTERNAL",
            equipmentUnits = units
        )

        val saved = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(3, saved.equipmentCount())
        assertEquals("Carb clean and fuel lines", saved.resolvedEquipmentUnits()[1].workToBeDone)

        // Verify each of the 3 tags produces a valid scannable QR code & unit X of 3 summary
        val settings = settingsStore.currentSettings()
        units.forEachIndexed { idx, unit ->
            val unitNum = idx + 1
            val payload = com.example.data.io.EquipmentTagQrGenerator.buildTagPayload(saved, unitNum, 3)
            val qrBmp = com.example.data.io.EquipmentTagQrGenerator.generateQrBitmap(payload, 256)
            assertEquals(256, qrBmp.width)
            qrBmp.recycle()

            val summary = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(
                settings = settings,
                invoice = saved,
                unitIndex = idx
            )
            assertTrue(summary.contains("Unit $unitNum of 3 (3 Total Equipment on Invoice)"))
            assertTrue(summary.contains(unit.makeModel))
            assertTrue(summary.contains(unit.workToBeDone))
            assertFalse(summary.contains("HIDDEN_INTERNAL"))
            assertEquals(saved.id, com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice(payload, listOf(saved))?.id)
        }

        // Verify ZIP backup & restore preserves all 3 pieces of equipment and their notes
        val baos = ByteArrayOutputStream()
        BackupRestoreManager.exportFullBackupZip(context, db, settingsStore, baos)
        db.jobInvoiceDao().deleteInvoice(saved)
        assertEquals(null, db.jobInvoiceDao().getInvoiceById(invoiceId))

        BackupRestoreManager.restoreFullBackupZip(
            context,
            db,
            settingsStore,
            ByteArrayInputStream(baos.toByteArray())
        )
        val restored = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(3, restored.equipmentCount())
        assertEquals(units, restored.resolvedEquipmentUnits())
    }

    @Test
    fun `standalone prior sale saw refund updates pnl cash drawer tax restock and prints clean refund receipt`() = runTest {
        val sawItemId = repo.saveInventoryItem(
            InventoryItemEntity(
                name = "Husqvarna 455 Rancher Chainsaw",
                partNumber = "HQ-455",
                quantityOnHand = 2,
                purchaseCostCents = 32000L,
                actualSellingPriceCents = 50000L
            )
        ).getOrThrow()

        val refundDate = System.currentTimeMillis()
        val refundId = repo.createStandaloneCustomerRefund(
            customerName = "Dale Henderson",
            customerPhone = "(530) 555-7711",
            itemDescription = "Husqvarna 455 Rancher Chainsaw (Prior Sale)",
            serialNumber = "HQ-455-9012",
            reasonNote = "Returned saw purchased prior to app",
            refundSubtotalCents = 50000L,
            includeTax = true,
            taxProfile = CustomerTaxProfile.STANDARD,
            issuePayoutNow = true,
            refundMethod = PaymentMethod.CASH,
            payoutReferenceNote = "Cash drawer",
            restockInventoryItemId = sawItemId,
            unitCostReversalCents = 32000L,
            internalNotes = "SECRET_SHOP_MARGIN_NOTE",
            refundDateMillis = refundDate
        ).getOrThrow()

        val refundInvoice = db.jobInvoiceDao().getInvoiceById(refundId)!!
        assertEquals("FINALIZED", refundInvoice.invoiceState)
        assertEquals("PAID", refundInvoice.paymentStatus)
        assertEquals(-50000L, refundInvoice.subtotalCents)
        assertEquals(-4250L, refundInvoice.taxCents)       // 8.5% of $500 = $42.50 refunded
        assertEquals(-54250L, refundInvoice.totalCents)
        assertEquals(-32000L, refundInvoice.totalCostCents) // COGS reversed
        assertEquals(-54250L, refundInvoice.amountPaidCents)

        // Stock incremented from 2 -> 3
        val updatedSaw = db.inventoryDao().getById(sawItemId)!!
        assertEquals(3, updatedSaw.quantityOnHand)

        // P&L and Bookkeeper Cash Pull reflect the refund cleanly and never inflate receivables
        val range = PnlCalculator.computeRange(ReportPeriod.DAILY, refundDate)
        val summary = PnlCalculator.computePnl(
            period = ReportPeriod.DAILY,
            range = range,
            invoices = db.jobInvoiceDao().getAllInvoices(),
            allLineItems = db.jobInvoiceDao().getAllLineItems(),
            payments = db.paymentDao().getAllPayments(),
            expenses = emptyList()
        )
        assertEquals(-50000L, summary.totalSalesRevenueCents)
        assertEquals(-32000L, summary.cogsCents)
        assertEquals(-4250L, summary.collectedSalesTaxCents)
        assertEquals(-54250L, summary.cashPaymentsCents)
        assertEquals(54250L, summary.cashRefundsCents)
        assertEquals(-54250L, summary.cashAndChecksPullCents)
        assertEquals(0L, summary.unpaidReceivablesCents)

        // Customer Refund Receipt summary clearly shows money back and hides internal cost/notes
        val receiptText = PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = settingsStore.currentSettings(),
            invoice = refundInvoice,
            lines = db.jobInvoiceDao().getLineItemsForInvoice(refundId),
            payments = db.paymentDao().getPaymentsForInvoice(refundId)
        )
        assertTrue(receiptText.contains("CUSTOMER REFUND RECEIPT"))
        assertTrue(receiptText.contains("Refund Total: -$542.50"))
        assertTrue(receiptText.contains("Refund Given to Customer: $542.50"))
        assertTrue(receiptText.contains("Refund Remaining: $0.00"))
        assertTrue(receiptText.contains("Refund CASH: -$542.50"))
        assertFalse(receiptText.contains("SECRET_SHOP_MARGIN_NOTE"))
        assertFalse(receiptText.contains("320.00"))

        // Deferred payout workflow: starts UNPAID -> PARTIAL -> PAID as money is given back
        val deferredRefundId = repo.createStandaloneCustomerRefund(
            customerName = "Martha Cole",
            itemDescription = "Stihl MS 250 Chainsaw (Prior Sale)",
            refundSubtotalCents = 30000L,
            includeTax = false,
            issuePayoutNow = false,
            refundDateMillis = refundDate
        ).getOrThrow()

        val deferredInitial = db.jobInvoiceDao().getInvoiceById(deferredRefundId)!!
        assertEquals(-30000L, deferredInitial.totalCents)
        assertEquals(0L, deferredInitial.amountPaidCents)
        assertEquals("UNPAID", deferredInitial.paymentStatus)

        repo.recordPayment(
            invoiceId = deferredRefundId,
            amountCents = 10000L,
            method = PaymentMethod.CASH,
            isRefund = true,
            referenceNote = "Partial cash back"
        ).getOrThrow()
        assertEquals("PARTIAL", db.jobInvoiceDao().getInvoiceById(deferredRefundId)!!.paymentStatus)

        repo.recordPayment(
            invoiceId = deferredRefundId,
            amountCents = 20000L,
            method = PaymentMethod.CHECK,
            isRefund = true,
            referenceNote = "Check #1088"
        ).getOrThrow()
        val settled = db.jobInvoiceDao().getInvoiceById(deferredRefundId)!!
        assertEquals("PAID", settled.paymentStatus)
        assertEquals(-30000L, settled.amountPaidCents)
    }

    @Test
    fun `individual equipment units can be marked done independently and survive backup restore`() = runTest {
        val units = listOf(
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Stihl MS 271 Chainsaw",
                serialNumber = "ST-101",
                workToBeDone = "Sharpen chain & tune carb"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Husqvarna 128LD Trimmer",
                serialNumber = "HQ-202",
                workToBeDone = "Replace primer bulb"
            ),
            com.example.data.db.InvoiceEquipmentUnit(
                makeModel = "Echo PB-580T Blower",
                serialNumber = "EC-303",
                workToBeDone = "Replace pull cord"
            )
        )
        val invoiceId = repo.createNewDraftJob(
            customerName = "Sierra Tree Care",
            customerPhone = "(530) 555-8800",
            customerAddress = "Red Bluff, CA",
            equipmentMakeModel = "",
            serialNumber = "",
            requestedWork = "",
            repairDescription = "",
            internalNotes = "",
            equipmentUnits = units
        )

        var current = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(3, current.equipmentCount())
        assertEquals(0, current.completedEquipmentCount())

        // Mark unit #1 and unit #3 done; unit #2 stays not done
        repo.updateJobDetails(current.toggleEquipmentUnitCompleted(0).toggleEquipmentUnitCompleted(2))
        current = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(2, current.completedEquipmentCount())
        val afterToggle = current.resolvedEquipmentUnits()
        assertTrue(afterToggle[0].isCompleted)
        assertFalse(afterToggle[1].isCompleted)
        assertTrue(afterToggle[2].isCompleted)

        // Toggle unit #1 back to not done -> 1 of 3 done
        repo.updateJobDetails(current.toggleEquipmentUnitCompleted(0))
        current = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(1, current.completedEquipmentCount())
        assertFalse(current.resolvedEquipmentUnits()[0].isCompleted)
        assertTrue(current.resolvedEquipmentUnits()[2].isCompleted)

        // Verify ZIP backup & restore preserves per-unit completion flags
        val baos = ByteArrayOutputStream()
        BackupRestoreManager.exportFullBackupZip(context, db, settingsStore, baos)
        db.jobInvoiceDao().deleteInvoice(current)
        BackupRestoreManager.restoreFullBackupZip(
            context,
            db,
            settingsStore,
            ByteArrayInputStream(baos.toByteArray())
        )
        val restored = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        assertEquals(1, restored.completedEquipmentCount())
        assertFalse(restored.resolvedEquipmentUnits()[0].isCompleted)
        assertFalse(restored.resolvedEquipmentUnits()[1].isCompleted)
        assertTrue(restored.resolvedEquipmentUnits()[2].isCompleted)

        // Verify legacy JSON without isCompleted defaults safely to false
        val legacyDecoded = com.example.data.db.EquipmentUnitsCodec.decode(
            "[{\"makeModel\":\"Legacy Saw\",\"serialNumber\":\"L1\",\"workToBeDone\":\"Tune\"}]"
        )
        assertEquals(1, legacyDecoded.size)
        assertFalse(legacyDecoded.first().isCompleted)
    }

    @Test
    fun `refund only draft invoice finalizes cleanly without parts or labor`() = runTest {
        // Case 1: Draft invoice with zero parts/labor lines, only a recorded Refund payment
        val draftWithRefundPaymentId = repo.createNewDraftJob(
            customerName = "Sam Miller",
            customerPhone = "(530) 555-4411",
            customerAddress = "",
            equipmentMakeModel = "Stihl MS 250 Chainsaw",
            serialNumber = "ST-250-99",
            requestedWork = "Prior sale saw refund",
            repairDescription = "",
            internalNotes = ""
        )
        repo.recordPayment(
            invoiceId = draftWithRefundPaymentId,
            amountCents = 25000L,
            method = PaymentMethod.CASH,
            isRefund = true,
            referenceNote = "Cash drawer refund"
        ).getOrThrow()

        val finResult = repo.finalizeInvoice(draftWithRefundPaymentId)
        assertTrue("Expected refund-only draft to finalize, got $finResult", finResult is FinalizeInvoiceResult.Success)

        val finalized = db.jobInvoiceDao().getInvoiceById(draftWithRefundPaymentId)!!
        assertEquals("FINALIZED", finalized.invoiceState)
        assertEquals("COMPLETED", finalized.jobStatus)
        assertEquals("PAID", finalized.paymentStatus)
        assertEquals(-25000L, finalized.subtotalCents)
        assertEquals(0L, finalized.taxCents)
        assertEquals(-25000L, finalized.totalCents)
        assertEquals(-25000L, finalized.amountPaidCents)

        val lines = db.jobInvoiceDao().getLineItemsForInvoice(draftWithRefundPaymentId)
        assertEquals(1, lines.size)
        assertEquals(LineType.ADJUSTMENT_RETURN.name, lines.first().lineType)
        assertEquals(-1, lines.first().quantity)
        assertEquals(25000L, lines.first().unitPriceCents)

        val receiptSummary = PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = settingsStore.currentSettings(),
            invoice = finalized,
            lines = lines,
            payments = db.paymentDao().getPaymentsForInvoice(draftWithRefundPaymentId)
        )
        assertTrue(receiptSummary.contains("CUSTOMER REFUND RECEIPT"))
        assertTrue(receiptSummary.contains("Refund Given to Customer: $250.00"))

        // Case 2: Draft invoice with ONLY a Refund / Credit line (no parts or labor)
        val draftWithRefundLineId = repo.createNewDraftJob(
            customerName = "Carla Brooks",
            customerPhone = "",
            customerAddress = "",
            equipmentMakeModel = "Husqvarna 440 Chainsaw",
            serialNumber = "",
            requestedWork = "Refund credit",
            repairDescription = "",
            internalNotes = ""
        )
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = draftWithRefundLineId,
                lineType = LineType.ADJUSTMENT_RETURN.name,
                description = "Customer Refund",
                quantity = -1,
                unitPriceCents = 10000L,
                isTaxable = false
            )
        ).getOrThrow()
        assertTrue(repo.finalizeInvoice(draftWithRefundLineId) is FinalizeInvoiceResult.Success)
        val finalizedCredit = db.jobInvoiceDao().getInvoiceById(draftWithRefundLineId)!!
        assertEquals("FINALIZED", finalizedCredit.invoiceState)
        assertEquals(-10000L, finalizedCredit.totalCents)
        assertEquals("UNPAID", finalizedCredit.paymentStatus)

        // Case 3: Truly empty draft (no lines AND no refund payments) still blocks finalization
        val emptyDraftId = repo.createNewDraftJob("Empty", "", "", "", "", "", "", "")
        assertTrue(repo.finalizeInvoice(emptyDraftId) is FinalizeInvoiceResult.Error)
    }

    @Test
    fun `completed equipment displays COMPLETED on repair tags while incomplete equipment does not`() = runTest {
        val invoiceId = repo.createNewDraftJob(
            customerName = "Tom Henderson",
            customerPhone = "(530) 555-7722",
            customerAddress = "",
            equipmentMakeModel = "Stihl MS 271",
            serialNumber = "MS271-1",
            requestedWork = "Carb kit and sharpen chain",
            repairDescription = "",
            internalNotes = "SECRET_INTERNAL_NOTE",
            equipmentUnits = listOf(
                com.example.data.db.InvoiceEquipmentUnit(
                    makeModel = "Stihl MS 271",
                    serialNumber = "MS271-1",
                    workToBeDone = "Carb kit and sharpen chain",
                    tagAlertBanner = "",
                    isCompleted = true
                ),
                com.example.data.db.InvoiceEquipmentUnit(
                    makeModel = "Echo SRM-225 Trimmer",
                    serialNumber = "EC-225-2",
                    workToBeDone = "Replace primer bulb",
                    tagAlertBanner = "Call Before Repair",
                    isCompleted = true
                ),
                com.example.data.db.InvoiceEquipmentUnit(
                    makeModel = "Honda HRX217 Mower",
                    serialNumber = "HN-217-3",
                    workToBeDone = "Blade sharpen and oil change",
                    tagAlertBanner = "Rush Job",
                    isCompleted = false
                )
            )
        )
        val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        val settings = settingsStore.currentSettings()
        val units = invoice.resolvedEquipmentUnits()

        // Unit 1: completed without alert banner -> banner is COMPLETED
        assertEquals("COMPLETED", com.example.data.io.EquipmentTagQrGenerator.resolveEffectiveTagBanner(units[0]))
        val summary1 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 0)
        assertTrue(summary1.contains("Status: COMPLETED"))
        assertTrue(summary1.contains("ALERT: COMPLETED"))
        assertTrue(summary1.contains("Customer: Tom Henderson"))
        assertTrue(summary1.contains("Phone: (530) 555-7722"))
        assertFalse(summary1.contains("SECRET_INTERNAL_NOTE"))
        val visibleLines1 = summary1.lines().filterNot { it.startsWith("QR Payload:") }.joinToString("\n")
        assertFalse(visibleLines1.contains(invoice.invoiceNumber))
        assertFalse(visibleLines1.contains(invoice.jobNumber))

        // Unit 2: completed WITH alert banner -> combines COMPLETED + alert cleanly
        assertEquals(
            "COMPLETED • CALL BEFORE REPAIR",
            com.example.data.io.EquipmentTagQrGenerator.resolveEffectiveTagBanner(units[1])
        )
        val summary2 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 1)
        assertTrue(summary2.contains("Status: COMPLETED"))
        assertTrue(summary2.contains("COMPLETED • CALL BEFORE REPAIR"))

        // Unit 3: NOT completed -> must NOT show COMPLETED on tag
        assertEquals("Rush Job", com.example.data.io.EquipmentTagQrGenerator.resolveEffectiveTagBanner(units[2]))
        val summary3 = com.example.data.io.EquipmentTagQrGenerator.buildEquipmentTagSummary(settings, invoice, unitIndex = 2)
        assertFalse(summary3.contains("COMPLETED"))
        assertTrue(summary3.contains("ALERT: RUSH JOB"))

        // Verify QR bitmaps render cleanly for each equipment unit
        units.forEachIndexed { idx, _ ->
            val payload = com.example.data.io.EquipmentTagQrGenerator.buildTagPayload(invoice, idx + 1, units.size)
            val qrBmp = com.example.data.io.EquipmentTagQrGenerator.generateQrBitmap(payload, 256)
            assertEquals(256, qrBmp.width)
            assertEquals(256, qrBmp.height)
            qrBmp.recycle()
        }
    }

    @Test
    fun `customer invoice PDF includes scannable QR code that opens the invoice back in the app`() = runTest {
        val invoiceId = repo.createNewDraftJob(
            customerName = "Linda Morris",
            customerPhone = "(530) 555-8811",
            customerAddress = "450 Main St, Red Bluff, CA",
            equipmentMakeModel = "Husqvarna 550XP Chainsaw",
            serialNumber = "HQ-550-77",
            requestedWork = "Full tune-up and chain sharpen",
            repairDescription = "Replaced spark plug and tuned carb",
            internalNotes = "WHOLESALE_COST_DO_NOT_PRINT"
        )
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = invoiceId,
                lineType = LineType.LABOR.name,
                description = "Shop Labor",
                quantity = 1,
                unitPriceCents = 8500L,
                isTaxable = false
            )
        ).getOrThrow()
        assertTrue(repo.finalizeInvoice(invoiceId) is FinalizeInvoiceResult.Success)

        val invoice = db.jobInvoiceDao().getInvoiceById(invoiceId)!!
        val lines = db.jobInvoiceDao().getLineItemsForInvoice(invoiceId)
        val payments = db.paymentDao().getPaymentsForInvoice(invoiceId)
        val settings = settingsStore.currentSettings()

        val expectedPayload = com.example.data.io.EquipmentTagQrGenerator.buildTagPayload(invoice)
        val summary = PdfInvoiceGenerator.buildCustomerDocumentSummary(settings, invoice, lines, payments)
        assertTrue(summary.contains("Invoice QR: $expectedPayload"))
        assertFalse(summary.contains("WHOLESALE_COST_DO_NOT_PRINT"))

        // Verify the invoice QR bitmap generated for the PDF header has crisp black & white modules
        val qrBmp = com.example.data.io.EquipmentTagQrGenerator.generateQrBitmap(expectedPayload, 256)
        assertEquals(256, qrBmp.width)
        assertEquals(256, qrBmp.height)
        var blackPixels = 0
        var whitePixels = 0
        for (x in 0 until qrBmp.width step 8) {
            for (y in 0 until qrBmp.height step 8) {
                when (qrBmp.getPixel(x, y)) {
                    android.graphics.Color.BLACK -> blackPixels++
                    android.graphics.Color.WHITE -> whitePixels++
                }
            }
        }
        qrBmp.recycle()
        assertTrue("Invoice QR bitmap should contain black modules", blackPixels > 100)
        assertTrue("Invoice QR bitmap should contain white modules", whitePixels > 100)

        // Scanning that invoice QR payload resolves straight back to this exact invoice
        val allInvoices = listOf(invoice)
        val matched = com.example.data.io.EquipmentTagQrGenerator.findMatchingInvoice(expectedPayload, allInvoices)
        assertEquals(invoice.id, matched?.id)
        assertEquals(invoice.invoiceNumber, matched?.invoiceNumber)
    }

    @Test
    fun `customer accounts can attach existing invoices detach them and record previous historical invoices`() = runTest {
        // 1. Verify MoneyFormat.parseDateShort parses valid dates and rejects invalid ones
        val parsedAug = com.example.domain.MoneyFormat.parseDateShort("08/15/2025")
        assertTrue(parsedAug != null)
        assertEquals("08/15/2025", com.example.domain.MoneyFormat.formatDateShort(parsedAug!!))
        assertEquals(null, com.example.domain.MoneyFormat.parseDateShort("13/45/2025"))
        assertEquals(null, com.example.domain.MoneyFormat.parseDateShort(""))

        // 2. Create a Customer Account
        val accountId = repo.saveCustomerAccount(
            CustomerAccountEntity(
                name = "Tehama Timber & Ranch",
                phone = "(530) 555-4410",
                address = "900 Antelope Blvd, Red Bluff, CA",
                taxProfile = CustomerTaxProfile.AGRICULTURAL.name,
                exemptionCertRef = "CDTFA-230-D-881"
            )
        ).getOrThrow()

        // 3. Create an existing unlinked invoice for that customer and link it to the account
        val existingInvId = repo.createNewDraftJob(
            customerName = "Tehama Timber & Ranch",
            customerPhone = "(530) 555-4410",
            customerAddress = "900 Antelope Blvd, Red Bluff, CA",
            equipmentMakeModel = "Stihl MS 462 Chainsaw",
            serialNumber = "ST-462-19",
            requestedWork = "Chain brake repair",
            repairDescription = "",
            internalNotes = ""
        )
        assertEquals(null, db.jobInvoiceDao().getInvoiceById(existingInvId)!!.customerAccountId)
        val linkedCount = repo.linkInvoicesToAccount(accountId, listOf(existingInvId)).getOrThrow()
        assertEquals(1, linkedCount)
        assertEquals(accountId, db.jobInvoiceDao().getInvoiceById(existingInvId)!!.customerAccountId)

        // 4. Record a Paid previous historical invoice with a custom prior invoice number
        val prevPaidId = repo.createPreviousAccountInvoice(
            accountId = accountId,
            customInvoiceNumber = "OLD-1840",
            invoiceDateMillis = parsedAug,
            description = "Stihl MS 271 Carb Rebuild & Bar",
            equipmentSummary = "Stihl MS 271",
            totalCents = 18550L,
            amountPaidCents = 18550L,
            paymentMethod = PaymentMethod.CHECK,
            notes = "From 2025 paper invoice book"
        ).getOrThrow()

        val prevPaid = db.jobInvoiceDao().getInvoiceById(prevPaidId)!!
        assertEquals(accountId, prevPaid.customerAccountId)
        assertEquals("OLD-1840", prevPaid.invoiceNumber)
        assertEquals(parsedAug, prevPaid.createdAtMillis)
        assertEquals(parsedAug, prevPaid.finalizedAtMillis)
        assertEquals("FINALIZED", prevPaid.invoiceState)
        assertEquals("COMPLETED", prevPaid.jobStatus)
        assertEquals("PAID", prevPaid.paymentStatus)
        assertEquals(18550L, prevPaid.totalCents)
        assertEquals(18550L, prevPaid.amountPaidCents)
        assertEquals(0L, prevPaid.taxCents)

        // Duplicate custom invoice number must be rejected cleanly
        val dupAttempt = repo.createPreviousAccountInvoice(
            accountId = accountId,
            customInvoiceNumber = "old-1840",
            invoiceDateMillis = parsedAug,
            description = "Duplicate test",
            totalCents = 5000L,
            amountPaidCents = 5000L
        )
        assertTrue(dupAttempt.isFailure)

        // 5. Record a Partial-payment previous invoice and collect remaining balance later
        val prevPartialId = repo.createPreviousAccountInvoice(
            accountId = accountId,
            customInvoiceNumber = "OLD-1841",
            invoiceDateMillis = parsedAug,
            description = "Kubota Deck Spindle Replacement",
            totalCents = 30000L,
            amountPaidCents = 10000L,
            paymentMethod = PaymentMethod.CASH,
            notes = "Deposit paid on paper ticket"
        ).getOrThrow()

        val prevPartialBefore = db.jobInvoiceDao().getInvoiceById(prevPartialId)!!
        assertEquals("PARTIAL", prevPartialBefore.paymentStatus)
        assertEquals(30000L, prevPartialBefore.totalCents)
        assertEquals(10000L, prevPartialBefore.amountPaidCents)

        // Collecting the remaining $200 keeps totalCents unchanged at $300.00 and marks PAID
        repo.recordPayment(
            invoiceId = prevPartialId,
            amountCents = 20000L,
            method = PaymentMethod.CHECK,
            isRefund = false,
            referenceNote = "Check #4419"
        ).getOrThrow()
        val prevPartialAfter = db.jobInvoiceDao().getInvoiceById(prevPartialId)!!
        assertEquals(30000L, prevPartialAfter.totalCents)
        assertEquals(30000L, prevPartialAfter.amountPaidCents)
        assertEquals("PAID", prevPartialAfter.paymentStatus)

        // 6. Verify Backup & Restore preserves customerAccountId and previous invoices
        val baos = ByteArrayOutputStream()
        BackupRestoreManager.exportFullBackupZip(context, db, settingsStore, baos)
        db.customerAccountDao().deleteAll()
        db.jobInvoiceDao().deleteAllInvoices()
        assertTrue(db.jobInvoiceDao().getAllInvoices().isEmpty())

        val restoreSummary = BackupRestoreManager.restoreFullBackupZip(
            context,
            db,
            settingsStore,
            ByteArrayInputStream(baos.toByteArray())
        )
        assertEquals(3, restoreSummary.invoiceCount)
        assertEquals(1, db.customerAccountDao().getAll().size)

        val restoredPrev = db.jobInvoiceDao().getInvoiceByNumber("OLD-1840")!!
        assertEquals(accountId, restoredPrev.customerAccountId)
        assertEquals(18550L, restoredPrev.totalCents)
        assertEquals(parsedAug, restoredPrev.createdAtMillis)

        // 7. Unlinking detaches the invoice while keeping it intact
        repo.unlinkInvoiceFromAccount(existingInvId).getOrThrow()
        assertEquals(null, db.jobInvoiceDao().getInvoiceById(existingInvId)!!.customerAccountId)
    }

    @Test
    fun `single customer account comfortably handles 500 invoices in one year plus prior year across queries pnl and backup restore`() = runTest {
        val accountId = repo.saveCustomerAccount(
            CustomerAccountEntity(
                name = "Sierra Valley Orchards LLC",
                phone = "(530) 555-7700",
                address = "14000 Highway 99W, Corning, CA",
                taxProfile = CustomerTaxProfile.AGRICULTURAL.name,
                exemptionCertRef = "CDTFA-230-D-9901"
            )
        ).getOrThrow()

        // Build 600 invoices for one customer: 500 spread across 2026 + 100 in 2025
        val base2026 = com.example.domain.MoneyFormat.parseDateShort("01/02/2026")!!
        val base2025 = com.example.domain.MoneyFormat.parseDateShort("03/01/2025")!!
        val dayMs = 24L * 60L * 60L * 1000L

        val invoicesToInsert = ArrayList<com.example.data.db.JobInvoiceEntity>(600)
        for (i in 1..600) {
            val is2026 = i <= 500
            val dateMs = if (is2026) {
                base2026 + ((i % 360).toLong() * dayMs)
            } else {
                base2025 + (((i - 500) % 250).toLong() * dayMs)
            }
            val totalCents = 12500L + (i % 10) * 1000L
            val isPaid = (i % 5 != 0) // 80% paid, 20% unpaid
            val paidCents = if (isPaid) totalCents else 0L
            invoicesToInsert.add(
                com.example.data.db.JobInvoiceEntity(
                    id = i.toLong(),
                    jobNumber = "JOB-${20000 + i}",
                    invoiceNumber = "INV-${30000 + i}",
                    customerAccountId = null, // Link in bulk below to test >400 chunked SQL batching!
                    customerName = "Sierra Valley Orchards LLC",
                    customerPhone = "(530) 555-7700",
                    equipmentMakeModel = "Stihl MS 261 #$i",
                    requestedWork = "Fleet saw service #$i",
                    jobStatus = "COMPLETED",
                    invoiceState = "FINALIZED",
                    paymentStatus = if (isPaid) "PAID" else "UNPAID",
                    taxProfileType = CustomerTaxProfile.AGRICULTURAL.name,
                    taxProfileLabel = "Agricultural Partial Exempt",
                    taxRateBps = 225,
                    subtotalCents = totalCents,
                    taxCents = 0L,
                    totalCents = totalCents,
                    amountPaidCents = paidCents,
                    finalizeTransactionId = "PREV-STRESS-$i",
                    createdAtMillis = dateMs,
                    finalizedAtMillis = dateMs
                )
            )
        }

        val linesToInsert = invoicesToInsert.map { inv ->
            InvoiceLineItemEntity(
                invoiceId = inv.id,
                lineType = LineType.FEE.name,
                description = inv.requestedWork,
                quantity = 1,
                unitPriceCents = inv.totalCents,
                isTaxable = false
            )
        }
        val paymentsToInsert = invoicesToInsert.filter { it.amountPaidCents > 0L }.map { inv ->
            com.example.data.db.PaymentEntity(
                invoiceId = inv.id,
                transactionId = "PAY-STRESS-${inv.id}",
                amountCents = inv.amountPaidCents,
                method = PaymentMethod.CHECK.name,
                paymentDateMillis = inv.createdAtMillis
            )
        }

        db.jobInvoiceDao().insertInvoices(invoicesToInsert)
        db.jobInvoiceDao().insertLineItems(linesToInsert)
        db.paymentDao().insertPayments(paymentsToInsert)

        // 1. Bulk-link all 600 invoices in a single repository call (crosses the 400-ID SQL chunk boundary)
        val linkedCount = repo.linkInvoicesToAccount(accountId, invoicesToInsert.map { it.id }).getOrThrow()
        assertEquals(600, linkedCount)
        assertEquals(600, db.jobInvoiceDao().countInvoicesForAccount(accountId))

        // 2. Indexed account query returns all 600 sorted descending by date; year counts match 500 + 100
        val acctInvoices = db.jobInvoiceDao().getInvoicesForAccount(accountId)
        assertEquals(600, acctInvoices.size)
        assertTrue(acctInvoices.first().createdAtMillis >= acctInvoices.last().createdAtMillis)
        val count2026 = acctInvoices.count { com.example.domain.MoneyFormat.extractYear(it.createdAtMillis) == 2026 }
        val count2025 = acctInvoices.count { com.example.domain.MoneyFormat.extractYear(it.createdAtMillis) == 2025 }
        assertEquals(500, count2026)
        assertEquals(100, count2025)

        // 3. P&L calculation across all 600 invoices + 600 lines + 480 payments is accurate
        val jan2026Range = PnlCalculator.computeRange(ReportPeriod.MONTHLY, base2026)
        val pnl = PnlCalculator.computePnl(
            period = ReportPeriod.MONTHLY,
            range = jan2026Range,
            invoices = acctInvoices,
            allLineItems = db.jobInvoiceDao().getAllLineItems(),
            payments = db.paymentDao().getAllPayments(),
            expenses = emptyList()
        )
        assertTrue(pnl.finalizedInvoiceCount > 0)
        assertEquals(120, pnl.unpaidInvoiceCount) // 20% of 600

        // 4. Full ZIP Backup & Restore handles all 600 invoices + lines + payments cleanly
        val baos = ByteArrayOutputStream()
        val exported = BackupRestoreManager.exportFullBackupZip(context, db, settingsStore, baos)
        assertEquals(600, exported.invoiceCount)
        assertEquals(480, exported.paymentCount)

        db.paymentDao().deleteAllPayments()
        db.jobInvoiceDao().deleteAllLineItems()
        db.jobInvoiceDao().deleteAllInvoices()
        db.customerAccountDao().deleteAll()

        val restored = BackupRestoreManager.restoreFullBackupZip(
            context,
            db,
            settingsStore,
            ByteArrayInputStream(baos.toByteArray())
        )
        assertEquals(600, restored.invoiceCount)
        assertEquals(480, restored.paymentCount)
        assertEquals(600, db.jobInvoiceDao().countInvoicesForAccount(accountId))

        // 5. Deleting the customer account atomically detaches all 600 invoices via indexed SQL without deleting them
        val account = db.customerAccountDao().getById(accountId)!!
        repo.deleteCustomerAccount(account)
        assertEquals(0, db.jobInvoiceDao().countInvoicesForAccount(accountId))
        assertEquals(600, db.jobInvoiceDao().getAllInvoices().size)
    }

    @Test
    fun testNoChargeInvoiceWorkflowsAndBookkeeperExclusion() = runTest {
        val now = System.currentTimeMillis()

        // 1. Empty draft closed as No Charge ($0.00) with reason "Warranty"
        val emptyDraftId = repo.createNewDraftJob(
            customerName = "Dale Miller",
            customerPhone = "555-0144",
            customerAddress = "42 Pine Rd",
            equipmentMakeModel = "Stihl MS 271",
            serialNumber = "ST-9921",
            requestedWork = "Check oiler under warranty",
            repairDescription = "",
            internalNotes = ""
        )
        val emptyResult = repo.finalizeNoChargeInvoice(
            invoiceId = emptyDraftId,
            reason = "Warranty",
            finalizedAtOverrideMillis = now
        )
        assertEquals(FinalizeInvoiceResult.Success, emptyResult)

        val noChargeEmpty = db.jobInvoiceDao().getInvoiceById(emptyDraftId)!!
        assertEquals("FINALIZED", noChargeEmpty.invoiceState)
        assertEquals("COMPLETED", noChargeEmpty.jobStatus)
        assertEquals(0L, noChargeEmpty.totalCents)
        assertEquals(0L, noChargeEmpty.taxCents)
        assertEquals(0L, noChargeEmpty.amountPaidCents)
        assertTrue(noChargeEmpty.isNoChargeInvoice())
        assertTrue(noChargeEmpty.repairDescription.contains("Warranty"))

        val emptyLines = db.jobInvoiceDao().getLineItemsForInvoice(emptyDraftId)
        assertEquals(1, emptyLines.size)
        assertEquals("Warranty", emptyLines.first().description)
        assertEquals(0L, emptyLines.first().unitPriceCents)

        val docSummary = PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = com.example.data.prefs.ShopSettings(),
            invoice = noChargeEmpty,
            lines = emptyLines,
            payments = emptyList()
        )
        assertTrue(docSummary.contains("Document Type: NO CHARGE INVOICE"))
        assertTrue(docSummary.contains("Total: $0.00 (NO CHARGE)"))

        // 2. Draft with stock part ($15 retail, $8 cost) + labor ($65) waived to No Charge ($0.00)
        //    Customer owes $0.00, stock still deducts 5 -> 4, and COGS ($8.00) is tracked accurately.
        val plugId = repo.saveInventoryItem(
            InventoryItemEntity(
                name = "NGK BPMR7A Spark Plug",
                partNumber = "BPMR7A",
                purchaseCostCents = 800L,
                quantityOnHand = 5
            )
        ).getOrThrow()
        val goodwillDraftId = repo.createNewDraftJob(
            customerName = "Carla Benson",
            customerPhone = "555-0188",
            customerAddress = "",
            equipmentMakeModel = "Husqvarna 450",
            serialNumber = "HQ-4501",
            requestedWork = "Hard start follow-up",
            repairDescription = "",
            internalNotes = ""
        )
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = goodwillDraftId,
                lineType = LineType.PART_STOCK.name,
                inventoryItemId = plugId,
                description = "NGK BPMR7A Spark Plug",
                partNumber = "BPMR7A",
                quantity = 1,
                unitPriceCents = 1500L,
                unitCostSnapshotCents = 800L,
                isTaxable = true
            )
        ).getOrThrow()
        repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = goodwillDraftId,
                lineType = LineType.LABOR.name,
                description = "Diagnostic & plug swap",
                quantity = 1,
                unitPriceCents = 6500L,
                unitCostSnapshotCents = 0L,
                isTaxable = false
            )
        ).getOrThrow()

        val goodwillResult = repo.finalizeNoChargeInvoice(
            invoiceId = goodwillDraftId,
            reason = "Courtesy / Goodwill",
            finalizedAtOverrideMillis = now
        )
        assertEquals(FinalizeInvoiceResult.Success, goodwillResult)

        val noChargeGoodwill = db.jobInvoiceDao().getInvoiceById(goodwillDraftId)!!
        assertEquals("FINALIZED", noChargeGoodwill.invoiceState)
        assertEquals("COMPLETED", noChargeGoodwill.jobStatus)
        assertEquals(0L, noChargeGoodwill.subtotalCents)
        assertEquals(0L, noChargeGoodwill.taxCents)
        assertEquals(0L, noChargeGoodwill.totalCents)
        assertEquals(0L, noChargeGoodwill.amountPaidCents)
        assertEquals(800L, noChargeGoodwill.totalCostCents)
        assertTrue(noChargeGoodwill.isNoChargeInvoice())

        // Inventory stock was deducted once
        val updatedPlug = db.inventoryDao().getById(plugId)!!
        assertEquals(4, updatedPlug.quantityOnHand)

        // 3. P&L & Weekly Bookkeeper Report: $0 revenue, $8 COGS, $0 unpaid, ZERO bookkeeper entries
        val range = PnlCalculator.computeRange(ReportPeriod.WEEKLY, now)
        val pnl = PnlCalculator.computePnl(
            period = ReportPeriod.WEEKLY,
            range = range,
            invoices = db.jobInvoiceDao().getAllInvoices(),
            allLineItems = db.jobInvoiceDao().getAllLineItems(),
            payments = db.paymentDao().getAllPayments(),
            expenses = emptyList()
        )
        assertEquals(0L, pnl.totalSalesRevenueCents)
        assertEquals(800L, pnl.cogsCents)
        assertEquals(0L, pnl.unpaidReceivablesCents)
        assertEquals(0, pnl.unpaidInvoiceCount)
        assertTrue(pnl.bookkeeperInvoices.isEmpty())
    }

    @Test
    fun testMultiUnitEquipmentPdfGridFormattingAndSummary() = runTest {
        val units = listOf(
            com.example.data.db.InvoiceEquipmentUnit("Echo Hedger HC-165", "", "Tune and Service"),
            com.example.data.db.InvoiceEquipmentUnit("Echo Blower BP-770H", "", "Tune and Service"),
            com.example.data.db.InvoiceEquipmentUnit("Echo Blower BP-770H", "", "Tune and Service"),
            com.example.data.db.InvoiceEquipmentUnit("Echo Blower BP-770H", "", "Tune and Service"),
            com.example.data.db.InvoiceEquipmentUnit("Echo Blower BP-770H", "", "Tune and Service"),
            com.example.data.db.InvoiceEquipmentUnit("Honda Generator EU2200i", "", "Tune and Service"),
            com.example.data.db.InvoiceEquipmentUnit("Honda Generator EU2200i", "", "Tune and Service"),
            com.example.data.db.InvoiceEquipmentUnit("Husqvarna Chop Saw", "CS-8810", "Tune and Service")
        )
        assertEquals(
            "Echo Hedger HC-165, 4× Echo Blower BP-770H, 2× Honda Generator EU2200i, Husqvarna Chop Saw",
            PdfInvoiceGenerator.buildEquipmentModelSummary(units)
        )

        val invId = repo.createNewDraftJob(
            customerName = "Bay Area Drainage",
            customerPhone = "925-567-6445",
            customerAddress = "",
            equipmentMakeModel = "",
            serialNumber = "",
            requestedWork = "",
            repairDescription = "",
            internalNotes = "",
            equipmentUnits = units
        )
        repeat(11) { idx ->
            repo.addInvoiceLine(
                InvoiceLineItemEntity(
                    invoiceId = invId,
                    lineType = LineType.PART_DIRECT_JOB.name,
                    description = "Service Part #${idx + 1}",
                    partNumber = "PN-100$idx",
                    quantity = 1,
                    unitPriceCents = 1500L,
                    isTaxable = true
                )
            ).getOrThrow()
        }

        val invoice = db.jobInvoiceDao().getInvoiceById(invId)!!
        val lines = db.jobInvoiceDao().getLineItemsForInvoice(invId)
        val summary = PdfInvoiceGenerator.buildCustomerDocumentSummary(
            settings = settingsStore.currentSettings(),
            invoice = invoice,
            lines = lines,
            payments = emptyList()
        )
        assertTrue(summary.contains("Equipment Brought In: 8 Total"))
        assertTrue(summary.contains("Unit 1 of 8: Echo Hedger HC-165"))
        assertTrue(summary.contains("Unit 8 of 8: Husqvarna Chop Saw (S/N: CS-8810)"))
        assertTrue(summary.contains("1x Service Part #11"))
    }

    @Test
    fun testEditDraftLinesAndInventoryUpdateSyncsDraftInvoicesOnly() = runTest {
        // 1. Create a spark plug in inventory
        val plugId = repo.saveInventoryItem(
            InventoryItemEntity(
                name = "Spark Plug",
                partNumber = "BPMR7A",
                purchaseCostCents = 250L,
                actualSellingPriceCents = 500L,
                quantityOnHand = 20
            )
        ).getOrThrow()

        // Helper to attach the spark plug to an invoice
        suspend fun addPlugLine(invoiceId: Long, qty: Int = 2): Long =
            repo.addInvoiceLine(
                InvoiceLineItemEntity(
                    invoiceId = invoiceId,
                    lineType = LineType.PART_STOCK.name,
                    inventoryItemId = plugId,
                    description = "Spark Plug",
                    partNumber = "BPMR7A",
                    quantity = qty,
                    unitPriceCents = 500L,
                    unitCostSnapshotCents = 250L,
                    isTaxable = true
                )
            ).getOrThrow()

        // Case A: Open unpaid DRAFT invoice (should be updated when inventory changes)
        val openDraftId = repo.createNewDraftJob("Draft Open", "", "", "Stihl MS 250", "", "Tune up", "", "")
        val openDraftPlugLineId = addPlugLine(openDraftId, qty = 2)
        val openDraftLaborLineId = repo.addInvoiceLine(
            InvoiceLineItemEntity(
                invoiceId = openDraftId,
                lineType = LineType.LABOR.name,
                description = "Shop Repair Labor",
                quantity = 1,
                unitPriceCents = 6500L,
                isTaxable = false
            )
        ).getOrThrow()

        // Edit the part line & labor line directly in-place on the draft without deleting
        val existingPartLine = db.jobInvoiceDao().getLineItemsForInvoice(openDraftId)
            .first { it.id == openDraftPlugLineId }
        repo.updateInvoiceLine(existingPartLine.copy(quantity = 3)).getOrThrow()

        val existingLaborLine = db.jobInvoiceDao().getLineItemsForInvoice(openDraftId)
            .first { it.id == openDraftLaborLineId }
        repo.updateInvoiceLine(
            existingLaborLine.copy(description = "Carburetor Rebuild Labor", unitPriceCents = 8500L)
        ).getOrThrow()

        val afterEditLines = db.jobInvoiceDao().getLineItemsForInvoice(openDraftId)
        assertEquals(2, afterEditLines.size)
        assertEquals(3, afterEditLines.first { it.id == openDraftPlugLineId }.quantity)
        assertEquals("Carburetor Rebuild Labor", afterEditLines.first { it.id == openDraftLaborLineId }.description)
        assertEquals(8500L, afterEditLines.first { it.id == openDraftLaborLineId }.unitPriceCents)

        // Case B: Draft marked COMPLETED (must NOT be updated by inventory edits)
        val completedDraftId = repo.createNewDraftJob("Draft Completed", "", "", "Echo PB-770", "", "Tune up", "", "")
        addPlugLine(completedDraftId, qty = 2)
        val completedDraftInv = db.jobInvoiceDao().getInvoiceById(completedDraftId)!!
        repo.updateJobDetails(completedDraftInv.copy(jobStatus = "COMPLETED"))

        // Case C: Draft with payment already recorded (must NOT be updated by inventory edits)
        val paidDraftId = repo.createNewDraftJob("Draft Paid", "", "", "Honda EU2200i", "", "Service", "", "")
        addPlugLine(paidDraftId, qty = 2)
        repo.recordPayment(paidDraftId, 500L, PaymentMethod.CASH, isRefund = false, referenceNote = "Deposit").getOrThrow()

        // Case D: Finalized & paid invoice (must NOT be updated by inventory edits)
        val finalizedId = repo.createNewDraftJob("Finalized Paid", "", "", "Husqvarna 450", "", "Tune up", "", "")
        addPlugLine(finalizedId, qty = 2)
        assertEquals(FinalizeInvoiceResult.Success, repo.finalizeInvoice(finalizedId))
        val finBefore = db.jobInvoiceDao().getInvoiceById(finalizedId)!!
        repo.recordPayment(finalizedId, finBefore.totalCents, PaymentMethod.CASH, isRefund = false).getOrThrow()
        // Editing lines directly on finalized invoice is also blocked
        val finLine = db.jobInvoiceDao().getLineItemsForInvoice(finalizedId).first()
        assertTrue(repo.updateInvoiceLine(finLine.copy(quantity = 5)).isFailure)

        // 2. Update the spark plug in inventory (new name, SKU, cost, selling price)
        val currentPlug = db.inventoryDao().getById(plugId)!!
        val (_, syncedDraftCount) = repo.saveInventoryItemWithDraftSync(
            currentPlug.copy(
                name = "NGK Spark Plug (Premium)",
                partNumber = "BPMR7A-PRO",
                purchaseCostCents = 325L,
                actualSellingPriceCents = 750L
            )
        ).getOrThrow()

        // Only the 1 open unpaid DRAFT invoice was synced
        assertEquals(1, syncedDraftCount)

        // Verify open unpaid DRAFT invoice updated name, part #, price, cost snapshot, and totals
        val syncedPartLine = db.jobInvoiceDao().getLineItemsForInvoice(openDraftId)
            .first { it.id == openDraftPlugLineId }
        assertEquals("NGK Spark Plug (Premium)", syncedPartLine.description)
        assertEquals("BPMR7A-PRO", syncedPartLine.partNumber)
        assertEquals(3, syncedPartLine.quantity)
        assertEquals(750L, syncedPartLine.unitPriceCents)
        assertEquals(325L, syncedPartLine.unitCostSnapshotCents)

        val updatedOpenDraft = db.jobInvoiceDao().getInvoiceById(openDraftId)!!
        // 3 * $7.50 ($22.50) parts + $85.00 labor = $107.50 subtotal
        assertEquals(10750L, updatedOpenDraft.subtotalCents)
        assertEquals(975L, updatedOpenDraft.totalCostCents)

        // Verify COMPLETED draft, PAID draft, and FINALIZED paid invoices are 100% untouched
        for (protectedId in listOf(completedDraftId, paidDraftId, finalizedId)) {
            val line = db.jobInvoiceDao().getLineItemsForInvoice(protectedId).first()
            assertEquals("Spark Plug", line.description)
            assertEquals("BPMR7A", line.partNumber)
            assertEquals(500L, line.unitPriceCents)
            assertEquals(250L, line.unitCostSnapshotCents)
        }
    }
}




