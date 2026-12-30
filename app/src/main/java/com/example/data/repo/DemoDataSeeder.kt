package com.example.data.repo

import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.data.db.ExpenseCategory
import com.example.data.db.InventoryItemEntity
import com.example.data.db.InvoiceLineItemEntity
import com.example.data.db.JobInvoiceEntity
import com.example.data.db.LineType
import com.example.data.db.NmeDatabase
import com.example.data.db.OperatingExpenseEntity
import com.example.data.db.PaymentEntity
import com.example.data.db.PaymentMethod
import com.example.data.db.ReceiptLineDestination
import com.example.data.db.StockMovementEntity
import com.example.data.db.SupplierReceiptEntity
import com.example.data.db.SupplierReceiptLineEntity
import com.example.domain.PnlCalculator
import com.example.domain.PricingEngine
import com.example.domain.PricingMode
import com.example.domain.RoundingStrategy
import java.util.UUID

/**
 * Seeds clearly labeled realistic Demo Mode records for outdoor power equipment repair
 * using Tehama County 8.5% standard tax, 3.5% CA Ag partial exemption, and Tiered Markup pricing.
 * Never prefills real business contacts or real customer data.
 */
object DemoDataSeeder {

    suspend fun seedDemoRecords(db: NmeDatabase) {
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val tiers = PricingEngine.defaultExampleTiers()

        fun recPrice(costCents: Long): Long =
            PricingEngine.evaluate(
                costCents = costCents,
                mode = PricingMode.TIERED_MARKUP,
                targetMarginBps = 4000,
                tiers = tiers,
                rounding = RoundingStrategy.EXACT_CENTS
            ).recommendedPriceCents

        val custDao = db.customerAccountDao()
        val invDao = db.inventoryDao()
        val moveDao = db.stockMovementDao()
        val jobDao = db.jobInvoiceDao()
        val payDao = db.paymentDao()
        val recDao = db.supplierReceiptDao()
        val expDao = db.operatingExpenseDao()

        // 0. Sample Customer Accounts (Standard Tehama 8.5% + CA Ag Partial Exempt 3.5%)
        val standardAcctId = custDao.insert(
            CustomerAccountEntity(
                name = "Alex Sample (Demo)",
                phone = "(530) 555-0141",
                address = "42 Pine Hollow Rd, Red Bluff, CA",
                taxProfile = CustomerTaxProfile.STANDARD.name,
                notes = "Residential lawn & garden equipment",
                isDemo = true
            )
        )
        val agAcctId = custDao.insert(
            CustomerAccountEntity(
                name = "Tehama Valley Orchard & Ranch (Demo)",
                phone = "(530) 555-0182",
                address = "815 Cedar Creek Ln, Corning, CA",
                taxProfile = CustomerTaxProfile.AGRICULTURAL.name,
                exemptionCertRef = "CDTFA-230-D-DEMO-4410",
                notes = "Qualified farm equipment partial exemption (3.5% Ag rate)",
                isDemo = true
            )
        )
        val draftAcctId = custDao.insert(
            CustomerAccountEntity(
                name = "Taylor Ridgeway (Demo)",
                phone = "(530) 555-0174",
                address = "210 Antelope Blvd, Red Bluff, CA",
                taxProfile = CustomerTaxProfile.STANDARD.name,
                notes = "Forestry & chainsaw maintenance",
                isDemo = true
            )
        )

        // 1. Sample Small-Engine & Outdoor Power Equipment Parts (priced with Tiered Markup!)
        val sparkPlugId = invDao.insert(
            InventoryItemEntity(
                name = "NGK BPMR7A Spark Plug (Demo)",
                barcode = "008729514626", // Preserves leading zeroes!
                partNumber = "NGK-4626",
                binLocation = "A1-04",
                vendor = "Midwest Small Engine Supply",
                category = "Ignition",
                notes = "Fits standard 2-cycle chainsaws & trimmers",
                quantityOnHand = 18,
                minStockAlert = 6,
                purchaseCostCents = 285L,
                actualSellingPriceCents = recPrice(285L),
                lastCostUpdateMillis = now - 5 * dayMs,
                isDemo = true
            )
        )
        val mowerBladeId = invDao.insert(
            InventoryItemEntity(
                name = "21\" Mulching Mower Blade (Demo)",
                barcode = "002484798120",
                partNumber = "ORE-91-522",
                binLocation = "B2-11",
                vendor = "Oregon Parts Dist.",
                category = "Blades",
                notes = "Heavy-duty steel walk-behind blade",
                quantityOnHand = 3,
                minStockAlert = 5, // Low stock alert example
                purchaseCostCents = 1250L,
                actualSellingPriceCents = recPrice(1250L),
                lastCostUpdateMillis = now - 8 * dayMs,
                isDemo = true
            )
        )
        val carbKitId = invDao.insert(
            InventoryItemEntity(
                name = "Honda GX160 Carburetor Assembly (Demo)",
                barcode = "007861021610",
                partNumber = "HON-16100-Z0T",
                binLocation = "C3-02",
                vendor = "PowerEquip Wholesale",
                category = "Fuel System",
                notes = "Complete OEM-spec carb with gaskets",
                quantityOnHand = 4,
                minStockAlert = 2,
                purchaseCostCents = 3400L,
                actualSellingPriceCents = 4900L, // Slightly below tier target example
                isPriceOverridden = true,
                lastCostUpdateMillis = now - 3 * dayMs,
                isDemo = true
            )
        )
        val driveBeltId = invDao.insert(
            InventoryItemEntity(
                name = "48\" Deck Kevlar Drive Belt (Demo)",
                barcode = "003476109480",
                partNumber = "STN-265-824",
                binLocation = "D1-08",
                vendor = "Stens Supply",
                category = "Belts",
                notes = "Zero-turn / orchard mower deck drive belt",
                quantityOnHand = 2,
                minStockAlert = 3, // Low stock alert example
                purchaseCostCents = 2450L,
                actualSellingPriceCents = recPrice(2450L),
                lastCostUpdateMillis = now - 10 * dayMs,
                isDemo = true
            )
        )
        val barChainId = invDao.insert(
            InventoryItemEntity(
                name = "18\" Saw Chain 3/8\" Pitch 66DL (Demo)",
                barcode = "008866611866",
                partNumber = "CHN-72LPX066",
                binLocation = "E4-01",
                vendor = "Oregon Parts Dist.",
                category = "Chainsaw",
                notes = "Chisel cutter replacement chain",
                quantityOnHand = 9,
                minStockAlert = 4,
                purchaseCostCents = 1480L,
                actualSellingPriceCents = recPrice(1480L),
                lastCostUpdateMillis = now - 2 * dayMs,
                isDemo = true
            )
        )
        val airFilterId = invDao.insert(
            InventoryItemEntity(
                name = "Dual-Stage Foam Air Filter Kit (Demo)",
                barcode = "004728211205",
                partNumber = "BS-795066",
                binLocation = "A2-09",
                vendor = "Midwest Small Engine Supply",
                category = "Filters",
                notes = "Includes pre-cleaner",
                quantityOnHand = 11,
                minStockAlert = 4,
                purchaseCostCents = 640L,
                actualSellingPriceCents = recPrice(640L),
                lastCostUpdateMillis = now - 12 * dayMs,
                isDemo = true
            )
        )

        moveDao.insert(
            StockMovementEntity(
                itemId = sparkPlugId,
                itemNameSnapshot = "NGK BPMR7A Spark Plug (Demo)",
                deltaQty = 20,
                previousQty = 0,
                newQty = 20,
                unitCostCents = 285L,
                reason = "SUPPLIER_RECEIPT",
                referenceCode = "SR-DEMO-101",
                note = "Demo opening stock",
                timestampMillis = now - 5 * dayMs,
                isDemo = true
            )
        )

        // 2. Finalized & Paid Invoice — Standard Tehama County 8.50% (Labor tax-exempt!)
        val inv1PartPrice = 4900L
        val inv1PlugPrice = recPrice(285L)
        val inv1Labor = 8500L
        val inv1Supplies = 950L
        val inv1Taxable = inv1PartPrice + inv1PlugPrice + inv1Supplies
        val inv1Subtotal = inv1Taxable + inv1Labor
        val inv1Tax = PnlCalculator.calculateTaxCents(inv1Taxable, 850)
        val inv1Total = inv1Subtotal + inv1Tax
        val inv1Cost = 3400L + 285L

        val inv1Id = jobDao.insertInvoice(
            JobInvoiceEntity(
                jobNumber = "JOB-1001",
                invoiceNumber = "INV-2001",
                customerAccountId = standardAcctId,
                customerName = "Alex Sample (Demo)",
                customerPhone = "(530) 555-0141",
                customerAddress = "42 Pine Hollow Rd, Red Bluff, CA",
                equipmentMakeModel = "Honda HRX217 Mower",
                serialNumber = "MAGA-1904421",
                requestedWork = "Won't stay running under load, annual spring service",
                repairDescription = "Replaced carburetor assembly, installed fresh spark plug, cleaned fuel tank, tested RPM.",
                internalNotes = "Customer prefers pickup after 3pm",
                jobStatus = "COMPLETED",
                invoiceState = "FINALIZED",
                paymentStatus = "PAID",
                taxProfileType = CustomerTaxProfile.STANDARD.name,
                taxProfileLabel = "Tehama Standard",
                taxExemptionCertRef = "",
                taxRateBps = 850,
                subtotalCents = inv1Subtotal,
                taxCents = inv1Tax,
                totalCents = inv1Total,
                totalCostCents = inv1Cost,
                amountPaidCents = inv1Total,
                finalizeTransactionId = "DEMO-TX-2001",
                createdAtMillis = now - dayMs,
                finalizedAtMillis = now - 3_600_000L,
                isDemo = true
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv1Id,
                lineType = LineType.PART_STOCK.name,
                inventoryItemId = carbKitId,
                description = "Honda GX160 Carburetor Assembly (Demo)",
                partNumber = "HON-16100-Z0T",
                quantity = 1,
                unitPriceCents = inv1PartPrice,
                unitCostSnapshotCents = 3400L,
                isTaxable = true,
                stockDeducted = true
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv1Id,
                lineType = LineType.PART_STOCK.name,
                inventoryItemId = sparkPlugId,
                description = "NGK BPMR7A Spark Plug (Demo)",
                partNumber = "NGK-4626",
                quantity = 1,
                unitPriceCents = inv1PlugPrice,
                unitCostSnapshotCents = 285L,
                isTaxable = true,
                stockDeducted = true
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv1Id,
                lineType = LineType.LABOR.name,
                description = "Carburetor swap & full mower tune-up labor",
                quantity = 1,
                unitPriceCents = inv1Labor,
                unitCostSnapshotCents = 0L,
                isTaxable = false
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv1Id,
                lineType = LineType.SHOP_SUPPLIES.name,
                description = "Carb cleaner, fuel line clamps & shop towels",
                quantity = 1,
                unitPriceCents = inv1Supplies,
                unitCostSnapshotCents = 0L,
                isTaxable = true
            )
        )
        payDao.insertPayment(
            PaymentEntity(
                invoiceId = inv1Id,
                transactionId = "DEMO-PAY-${UUID.randomUUID()}",
                amountCents = inv1Total,
                method = PaymentMethod.CARD.name,
                referenceNote = "Terminal Auth 4821",
                paymentDateMillis = now - 2_000_000L,
                isDemo = true
            )
        )

        // 3. Finalized Invoice — Agricultural Account (3.50% CA Partial Exemption!) with Partial Payment
        val inv2BeltPrice = recPrice(2450L)
        val inv2BladePrice = recPrice(1250L)
        val inv2Labor = 11000L
        val inv2Taxable = inv2BeltPrice + (inv2BladePrice * 2)
        val inv2Subtotal = inv2Taxable + inv2Labor
        val inv2Tax = PnlCalculator.calculateTaxCents(inv2Taxable, 350)
        val inv2Total = inv2Subtotal + inv2Tax
        val inv2Cost = 2450L + (1250L * 2)
        val inv2Deposit = 10000L

        val inv2Id = jobDao.insertInvoice(
            JobInvoiceEntity(
                jobNumber = "JOB-1002",
                invoiceNumber = "INV-2002",
                customerAccountId = agAcctId,
                customerName = "Tehama Valley Orchard & Ranch (Demo)",
                customerPhone = "(530) 555-0182",
                customerAddress = "815 Cedar Creek Ln, Corning, CA",
                equipmentMakeModel = "Exmark Quest 48\" Orchard Mower",
                serialNumber = "EXM-488012",
                requestedWork = "Deck belt snapped during orchard mowing, replace blades",
                repairDescription = "Installed Kevlar deck belt and two replacement blades, leveled deck.",
                internalNotes = "Qualifying farm equipment partial exemption on file",
                jobStatus = "COMPLETED",
                invoiceState = "FINALIZED",
                paymentStatus = "PARTIAL",
                taxProfileType = CustomerTaxProfile.AGRICULTURAL.name,
                taxProfileLabel = "Ag Partial Exempt",
                taxExemptionCertRef = "CDTFA-230-D-DEMO-4410",
                taxRateBps = 350,
                subtotalCents = inv2Subtotal,
                taxCents = inv2Tax,
                totalCents = inv2Total,
                totalCostCents = inv2Cost,
                amountPaidCents = inv2Deposit,
                finalizeTransactionId = "DEMO-TX-2002",
                createdAtMillis = now - 3 * dayMs,
                finalizedAtMillis = now - 2 * dayMs,
                isDemo = true
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv2Id,
                lineType = LineType.PART_STOCK.name,
                inventoryItemId = driveBeltId,
                description = "48\" Deck Kevlar Drive Belt (Demo)",
                partNumber = "STN-265-824",
                quantity = 1,
                unitPriceCents = inv2BeltPrice,
                unitCostSnapshotCents = 2450L,
                isTaxable = true,
                stockDeducted = true
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv2Id,
                lineType = LineType.PART_STOCK.name,
                inventoryItemId = mowerBladeId,
                description = "21\" Mulching Mower Blade (Demo)",
                partNumber = "ORE-91-522",
                quantity = 2,
                unitPriceCents = inv2BladePrice,
                unitCostSnapshotCents = 1250L,
                isTaxable = true,
                stockDeducted = true
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv2Id,
                lineType = LineType.LABOR.name,
                description = "Deck removal, belt install & blade balance",
                quantity = 1,
                unitPriceCents = inv2Labor,
                unitCostSnapshotCents = 0L,
                isTaxable = false
            )
        )
        payDao.insertPayment(
            PaymentEntity(
                invoiceId = inv2Id,
                transactionId = "DEMO-PAY-${UUID.randomUUID()}",
                amountCents = inv2Deposit,
                method = PaymentMethod.CHECK.name,
                referenceNote = "Check #1142",
                paymentDateMillis = now - 2 * dayMs,
                isDemo = true
            )
        )

        // 4. Open Draft Job — Standard Tehama 8.50%
        val inv3ChainPrice = recPrice(1480L)
        val inv3Tax = PnlCalculator.calculateTaxCents(inv3ChainPrice, 850)
        val inv3Id = jobDao.insertInvoice(
            JobInvoiceEntity(
                jobNumber = "JOB-1003",
                invoiceNumber = "INV-2003",
                customerAccountId = draftAcctId,
                customerName = "Taylor Ridgeway (Demo)",
                customerPhone = "(530) 555-0174",
                customerAddress = "210 Antelope Blvd, Red Bluff, CA",
                equipmentMakeModel = "Husqvarna 455 Rancher Chainsaw",
                serialNumber = "HQ-2023-88412",
                requestedWork = "Chain dull, check oiler and pull starter cord",
                repairDescription = "Inspected bar groove; ready to mount new 18\" chain and test bar oiler.",
                jobStatus = "OPEN",
                invoiceState = "DRAFT",
                paymentStatus = "UNPAID",
                taxProfileType = CustomerTaxProfile.STANDARD.name,
                taxProfileLabel = "Tehama Standard",
                taxExemptionCertRef = "",
                taxRateBps = 850,
                subtotalCents = inv3ChainPrice + 4500L,
                taxCents = inv3Tax,
                totalCents = inv3ChainPrice + 4500L + inv3Tax,
                totalCostCents = 1480L,
                amountPaidCents = 0L,
                createdAtMillis = now - 4 * 3_600_000L,
                isDemo = true
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv3Id,
                lineType = LineType.PART_STOCK.name,
                inventoryItemId = barChainId,
                description = "18\" Saw Chain 3/8\" Pitch 66DL (Demo)",
                partNumber = "CHN-72LPX066",
                quantity = 1,
                unitPriceCents = inv3ChainPrice,
                unitCostSnapshotCents = 1480L,
                isTaxable = true,
                stockDeducted = false
            )
        )
        jobDao.insertLineItem(
            InvoiceLineItemEntity(
                invoiceId = inv3Id,
                lineType = LineType.LABOR.name,
                description = "Oiler flush & starter inspection",
                quantity = 1,
                unitPriceCents = 4500L,
                unitCostSnapshotCents = 0L,
                isTaxable = false
            )
        )

        // 5. Sample Posted Supplier Receipt
        val receiptId = recDao.insertReceipt(
            SupplierReceiptEntity(
                supplierName = "Midwest Small Engine Supply (Demo)",
                receiptDateMillis = now - 5 * dayMs,
                receiptReference = "SR-DEMO-101",
                subtotalCents = 12740L,
                freightCents = 1200L,
                discountCents = 0L,
                receiptReportedTotalCents = 13940L,
                importHash = "DEMO-SR-101",
                status = "POSTED",
                notes = "Demo weekly stock order",
                createdAtMillis = now - 5 * dayMs,
                isDemo = true
            )
        )
        recDao.insertLine(
            SupplierReceiptLineEntity(
                receiptId = receiptId,
                partSku = "NGK-4626",
                description = "NGK BPMR7A Spark Plug (Demo)",
                quantity = 20,
                unitCostCents = 285L,
                destination = ReceiptLineDestination.STOCK.name,
                stockQty = 20,
                jobQty = 0,
                matchedInventoryItemId = sparkPlugId,
                calculatedRetailCents = recPrice(285L),
                isPosted = true
            )
        )
        recDao.insertLine(
            SupplierReceiptLineEntity(
                receiptId = receiptId,
                partSku = "BS-795066",
                description = "Dual-Stage Foam Air Filter Kit (Demo)",
                quantity = 11,
                unitCostCents = 640L,
                destination = ReceiptLineDestination.STOCK.name,
                stockQty = 11,
                jobQty = 0,
                matchedInventoryItemId = airFilterId,
                calculatedRetailCents = recPrice(640L),
                isPosted = true
            )
        )

        // 6. Sample Operating Expenses
        expDao.insertExpense(
            OperatingExpenseEntity(
                expenseDateMillis = now - 3_600_000L,
                category = ExpenseCategory.SHOP_SUPPLIES.name,
                amountCents = 3850L,
                note = "Bulk shop rags & degreaser (Demo)",
                isDemo = true
            )
        )
        expDao.insertExpense(
            OperatingExpenseEntity(
                expenseDateMillis = now - 2 * dayMs,
                category = ExpenseCategory.UTILITIES.name,
                amountCents = 14500L,
                note = "Shop electric & heating bill (Demo)",
                isDemo = true
            )
        )
    }
}
