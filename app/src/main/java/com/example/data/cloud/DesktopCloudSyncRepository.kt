package com.example.data.cloud

import android.content.Context
import android.os.Build
import androidx.room.withTransaction
import com.example.R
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
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.ShopSettings
import com.example.domain.PnlSummary
import com.example.domain.PricingMode
import com.example.domain.RoundingStrategy
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Cloud synchronization repository for Desktop & Multi-Device access via Firebase Firestore.
 * Always connects to the provisioned named database ID (R.string.firestore_database_id).
 */
class DesktopCloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Sign in with Google before accessing Desktop Cloud Sync.")
    }

    private fun userRoot(uid: String): DocumentReference =
        db.collection("users").document(uid)

    fun observeWorkspace(userId: String): Flow<CloudSyncWorkspace?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val docRef = userRoot(uid).collection("sync_meta").document("workspace")
        val path = docRef.path
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            CloudSyncWorkspace::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeBookkeeperReports(userId: String): Flow<List<CloudBookkeeperReport>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val colRef = userRoot(uid).collection("bookkeeper_reports")
        val path = colRef.path
        emitAll(
            colRef.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudBookkeeperReport::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.startMillis }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Pushes all local Room records + shop workspace metadata to the user's private
     * Firestore desktop workspace under /users/{uid}/...
     * Preserves immutable fields (userId, localId, createdAt) on updates.
     */
    suspend fun pushShopDataToCloud(
        userId: String,
        localDb: NmeDatabase,
        settings: ShopSettings
    ): Result<CloudSyncCounts> {
        var currentPath = "users/$userId/sync_meta/workspace"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user sync." }

            val inventory = localDb.inventoryDao().getAll()
            val customers = localDb.customerAccountDao().getAll()
            val invoices = localDb.jobInvoiceDao().getAllInvoices()
            val invoiceLines = localDb.jobInvoiceDao().getAllLineItems()
            val payments = localDb.paymentDao().getAllPayments()
            val expenses = localDb.operatingExpenseDao().getAllExpenses()

            val root = userRoot(uid)
            val pendingOps = mutableListOf<BatchOp>()

            // 1. Inventory
            currentPath = "users/$uid/inventory"
            val existingInvIds = root.collection("inventory").get().await().documents.map { it.id }.toSet()
            for (item in inventory) {
                val docId = "inv_${item.id}"
                val docRef = root.collection("inventory").document(docId)
                if (docId in existingInvIds) {
                    val updateMap = mutableMapOf<String, Any>(
                        "name" to item.name.trim().ifBlank { "Unnamed Item" }.take(200),
                        "barcode" to item.barcode.take(120),
                        "partNumber" to item.partNumber.take(120),
                        "binLocation" to item.binLocation.take(80),
                        "vendor" to item.vendor.take(120),
                        "category" to item.category.take(80),
                        "notes" to item.notes.take(500),
                        "quantityOnHand" to item.quantityOnHand.coerceAtLeast(0).toLong(),
                        "minStockAlert" to item.minStockAlert.coerceAtLeast(0).toLong(),
                        "purchaseCostCents" to item.purchaseCostCents.coerceAtLeast(0L),
                        "actualSellingPriceCents" to item.actualSellingPriceCents.coerceAtLeast(0L),
                        "priceOverridden" to item.isPriceOverridden,
                        "lastCostUpdateMillis" to item.lastCostUpdateMillis.coerceAtLeast(0L),
                        "demoRecord" to item.isDemo,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    val marginOverride = item.targetMarginOverrideBps
                    if (marginOverride != null) {
                        updateMap["targetMarginOverrideBps"] = marginOverride.coerceIn(0, 9999).toLong()
                    } else {
                        updateMap["targetMarginOverrideBps"] = FieldValue.delete()
                    }
                    pendingOps.add(BatchOp.Update(docRef, updateMap))
                } else {
                    val createMap = mapOf(
                        "userId" to uid,
                        "localId" to item.id.coerceAtLeast(1L),
                        "name" to item.name.trim().ifBlank { "Unnamed Item" }.take(200),
                        "barcode" to item.barcode.take(120),
                        "partNumber" to item.partNumber.take(120),
                        "binLocation" to item.binLocation.take(80),
                        "vendor" to item.vendor.take(120),
                        "category" to item.category.take(80),
                        "notes" to item.notes.take(500),
                        "quantityOnHand" to item.quantityOnHand.coerceAtLeast(0).toLong(),
                        "minStockAlert" to item.minStockAlert.coerceAtLeast(0).toLong(),
                        "purchaseCostCents" to item.purchaseCostCents.coerceAtLeast(0L),
                        "targetMarginOverrideBps" to item.targetMarginOverrideBps?.coerceIn(0, 9999)?.toLong(),
                        "actualSellingPriceCents" to item.actualSellingPriceCents.coerceAtLeast(0L),
                        "priceOverridden" to item.isPriceOverridden,
                        "lastCostUpdateMillis" to item.lastCostUpdateMillis.coerceAtLeast(0L),
                        "demoRecord" to item.isDemo,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }.mapValues { it.value as Any }
                    pendingOps.add(BatchOp.Create(docRef, createMap))
                }
            }

            // 2. Customer Accounts
            currentPath = "users/$uid/customers"
            val existingCustIds = root.collection("customers").get().await().documents.map { it.id }.toSet()
            for (c in customers) {
                val docId = "cust_${c.id}"
                val docRef = root.collection("customers").document(docId)
                val safeProfile = CustomerTaxProfile.entries.firstOrNull { it.name == c.taxProfile }?.name
                    ?: CustomerTaxProfile.STANDARD.name
                if (docId in existingCustIds) {
                    val updateMap = mutableMapOf<String, Any>(
                        "name" to c.name.trim().ifBlank { "Customer" }.take(200),
                        "phone" to c.phone.take(60),
                        "address" to c.address.take(240),
                        "taxProfile" to safeProfile,
                        "exemptionCertRef" to c.exemptionCertRef.take(120),
                        "notes" to c.notes.take(500),
                        "createdAtMillis" to c.createdAtMillis.coerceAtLeast(0L),
                        "demoRecord" to c.isDemo,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (c.customTaxRateBps != null) {
                        updateMap["customTaxRateBps"] = c.customTaxRateBps.coerceIn(0, 5000).toLong()
                    } else {
                        updateMap["customTaxRateBps"] = FieldValue.delete()
                    }
                    pendingOps.add(BatchOp.Update(docRef, updateMap))
                } else {
                    val createMap = mapOf(
                        "userId" to uid,
                        "localId" to c.id.coerceAtLeast(1L),
                        "name" to c.name.trim().ifBlank { "Customer" }.take(200),
                        "phone" to c.phone.take(60),
                        "address" to c.address.take(240),
                        "taxProfile" to safeProfile,
                        "customTaxRateBps" to c.customTaxRateBps?.coerceIn(0, 5000)?.toLong(),
                        "exemptionCertRef" to c.exemptionCertRef.take(120),
                        "notes" to c.notes.take(500),
                        "createdAtMillis" to c.createdAtMillis.coerceAtLeast(0L),
                        "demoRecord" to c.isDemo,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }.mapValues { it.value as Any }
                    pendingOps.add(BatchOp.Create(docRef, createMap))
                }
            }

            // 3. Job Invoices
            currentPath = "users/$uid/invoices"
            val existingInvDocs = root.collection("invoices").get().await().documents
                .associate { it.id to (it.getString("invoiceState") ?: "DRAFT") }
            for (inv in invoices) {
                val docId = "job_${inv.id}"
                val docRef = root.collection("invoices").document(docId)
                val safeJobStatus = if (inv.jobStatus == "COMPLETED") "COMPLETED" else "OPEN"
                val safeInvState = when (inv.invoiceState) {
                    "FINALIZED", "VOIDED" -> inv.invoiceState
                    else -> "DRAFT"
                }
                val safePayStatus = when (inv.paymentStatus) {
                    "PARTIAL", "PAID" -> inv.paymentStatus
                    else -> "UNPAID"
                }
                val safeTaxProfile = CustomerTaxProfile.entries.firstOrNull { it.name == inv.taxProfileType }?.name
                    ?: CustomerTaxProfile.STANDARD.name

                val existingState = existingInvDocs[docId]
                if (existingState != null) {
                    // Terminal VOIDED state cannot be overwritten per security rules
                    if (existingState == "VOIDED") continue
                    val updateMap = mutableMapOf<String, Any>(
                        "jobNumber" to inv.jobNumber.ifBlank { "JOB-${inv.id}" }.take(60),
                        "invoiceNumber" to inv.invoiceNumber.ifBlank { "INV-${inv.id}" }.take(60),
                        "customerName" to inv.customerName.take(200),
                        "customerPhone" to inv.customerPhone.take(60),
                        "customerAddress" to inv.customerAddress.take(240),
                        "equipmentMakeModel" to inv.equipmentMakeModel.take(200),
                        "serialNumber" to inv.serialNumber.take(120),
                        "requestedWork" to inv.requestedWork.take(1000),
                        "equipmentItemsJson" to inv.equipmentItemsJson.take(8000),
                        "repairDescription" to inv.repairDescription.take(2000),
                        "internalNotes" to inv.internalNotes.take(2000),
                        "jobStatus" to safeJobStatus,
                        "invoiceState" to safeInvState,
                        "paymentStatus" to safePayStatus,
                        "taxProfileType" to safeTaxProfile,
                        "taxProfileLabel" to inv.taxProfileLabel.ifBlank { "Standard Tax" }.take(80),
                        "taxExemptionCertRef" to inv.taxExemptionCertRef.take(120),
                        "taxRateBps" to inv.taxRateBps.coerceIn(0, 5000).toLong(),
                        "subtotalCents" to inv.subtotalCents,
                        "taxCents" to inv.taxCents,
                        "totalCents" to inv.totalCents,
                        "totalCostCents" to inv.totalCostCents,
                        "amountPaidCents" to inv.amountPaidCents,
                        "createdAtMillis" to inv.createdAtMillis.coerceAtLeast(0L),
                        "demoRecord" to inv.isDemo,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    updateMap["customerAccountId"] = inv.customerAccountId?.takeIf { it >= 1L } ?: FieldValue.delete()
                    updateMap["finalizeTransactionId"] = inv.finalizeTransactionId?.take(120) ?: FieldValue.delete()
                    updateMap["finalizedAtMillis"] = inv.finalizedAtMillis?.coerceAtLeast(0L) ?: FieldValue.delete()
                    pendingOps.add(BatchOp.Update(docRef, updateMap))
                } else {
                    val createMap = mapOf(
                        "userId" to uid,
                        "localId" to inv.id.coerceAtLeast(1L),
                        "jobNumber" to inv.jobNumber.ifBlank { "JOB-${inv.id}" }.take(60),
                        "invoiceNumber" to inv.invoiceNumber.ifBlank { "INV-${inv.id}" }.take(60),
                        "customerAccountId" to inv.customerAccountId?.takeIf { it >= 1L },
                        "customerName" to inv.customerName.take(200),
                        "customerPhone" to inv.customerPhone.take(60),
                        "customerAddress" to inv.customerAddress.take(240),
                        "equipmentMakeModel" to inv.equipmentMakeModel.take(200),
                        "serialNumber" to inv.serialNumber.take(120),
                        "requestedWork" to inv.requestedWork.take(1000),
                        "equipmentItemsJson" to inv.equipmentItemsJson.take(8000),
                        "repairDescription" to inv.repairDescription.take(2000),
                        "internalNotes" to inv.internalNotes.take(2000),
                        "jobStatus" to safeJobStatus,
                        "invoiceState" to safeInvState,
                        "paymentStatus" to safePayStatus,
                        "taxProfileType" to safeTaxProfile,
                        "taxProfileLabel" to inv.taxProfileLabel.ifBlank { "Standard Tax" }.take(80),
                        "taxExemptionCertRef" to inv.taxExemptionCertRef.take(120),
                        "taxRateBps" to inv.taxRateBps.coerceIn(0, 5000).toLong(),
                        "subtotalCents" to inv.subtotalCents,
                        "taxCents" to inv.taxCents,
                        "totalCents" to inv.totalCents,
                        "totalCostCents" to inv.totalCostCents,
                        "amountPaidCents" to inv.amountPaidCents,
                        "finalizeTransactionId" to inv.finalizeTransactionId?.take(120),
                        "createdAtMillis" to inv.createdAtMillis.coerceAtLeast(0L),
                        "finalizedAtMillis" to inv.finalizedAtMillis?.coerceAtLeast(0L),
                        "demoRecord" to inv.isDemo,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }.mapValues { it.value as Any }
                    pendingOps.add(BatchOp.Create(docRef, createMap))
                }
            }

            // 4. Invoice Lines
            currentPath = "users/$uid/invoice_lines"
            val existingLineIds = root.collection("invoice_lines").get().await().documents.map { it.id }.toSet()
            for (l in invoiceLines) {
                val docId = "line_${l.id}"
                val docRef = root.collection("invoice_lines").document(docId)
                val safeType = LineType.entries.firstOrNull { it.name == l.lineType }?.name ?: LineType.FEE.name
                if (docId in existingLineIds) {
                    val updateMap = mutableMapOf<String, Any>(
                        "invoiceId" to l.invoiceId.coerceAtLeast(1L),
                        "lineType" to safeType,
                        "description" to l.description.take(300),
                        "partNumber" to l.partNumber.take(120),
                        "quantity" to l.quantity.toLong(),
                        "unitPriceCents" to l.unitPriceCents,
                        "unitCostSnapshotCents" to l.unitCostSnapshotCents,
                        "taxable" to l.isTaxable,
                        "backorder" to l.isBackorder,
                        "stockDeducted" to l.stockDeducted,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    updateMap["inventoryItemId"] = l.inventoryItemId?.takeIf { it >= 1L } ?: FieldValue.delete()
                    updateMap["supplierReceiptId"] = l.supplierReceiptId?.takeIf { it >= 1L } ?: FieldValue.delete()
                    pendingOps.add(BatchOp.Update(docRef, updateMap))
                } else {
                    val createMap = mapOf(
                        "userId" to uid,
                        "localId" to l.id.coerceAtLeast(1L),
                        "invoiceId" to l.invoiceId.coerceAtLeast(1L),
                        "lineType" to safeType,
                        "inventoryItemId" to l.inventoryItemId?.takeIf { it >= 1L },
                        "supplierReceiptId" to l.supplierReceiptId?.takeIf { it >= 1L },
                        "description" to l.description.take(300),
                        "partNumber" to l.partNumber.take(120),
                        "quantity" to l.quantity.toLong(),
                        "unitPriceCents" to l.unitPriceCents,
                        "unitCostSnapshotCents" to l.unitCostSnapshotCents,
                        "taxable" to l.isTaxable,
                        "backorder" to l.isBackorder,
                        "stockDeducted" to l.stockDeducted,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }.mapValues { it.value as Any }
                    pendingOps.add(BatchOp.Create(docRef, createMap))
                }
            }

            // 5. Payments
            currentPath = "users/$uid/payments"
            val existingPayIds = root.collection("payments").get().await().documents.map { it.id }.toSet()
            for (p in payments) {
                val docId = "pay_${p.id}"
                val docRef = root.collection("payments").document(docId)
                val safeMethod = PaymentMethod.entries.firstOrNull { it.name == p.method }?.name ?: PaymentMethod.OTHER.name
                if (docId in existingPayIds) {
                    val updateMap = mapOf<String, Any>(
                        "voided" to p.isVoided,
                        "referenceNote" to p.referenceNote.take(240),
                        "demoRecord" to p.isDemo,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    pendingOps.add(BatchOp.Update(docRef, updateMap))
                } else {
                    val createMap = mapOf<String, Any>(
                        "userId" to uid,
                        "localId" to p.id.coerceAtLeast(1L),
                        "invoiceId" to p.invoiceId.coerceAtLeast(1L),
                        "transactionId" to p.transactionId.ifBlank { "TXN-${p.id}" }.take(120),
                        "amountCents" to p.amountCents,
                        "method" to safeMethod,
                        "refund" to p.isRefund,
                        "voided" to p.isVoided,
                        "referenceNote" to p.referenceNote.take(240),
                        "paymentDateMillis" to p.paymentDateMillis.coerceAtLeast(0L),
                        "demoRecord" to p.isDemo,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    pendingOps.add(BatchOp.Create(docRef, createMap))
                }
            }

            // 6. Operating Expenses
            currentPath = "users/$uid/expenses"
            val existingExpIds = root.collection("expenses").get().await().documents.map { it.id }.toSet()
            for (e in expenses) {
                val docId = "exp_${e.id}"
                val docRef = root.collection("expenses").document(docId)
                val safeCat = ExpenseCategory.entries.firstOrNull { it.name == e.category }?.name ?: ExpenseCategory.OTHER.name
                if (docId in existingExpIds) {
                    val updateMap = mapOf<String, Any>(
                        "expenseDateMillis" to e.expenseDateMillis.coerceAtLeast(0L),
                        "category" to safeCat,
                        "amountCents" to e.amountCents.coerceAtLeast(0L),
                        "note" to e.note.take(300),
                        "demoRecord" to e.isDemo,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    pendingOps.add(BatchOp.Update(docRef, updateMap))
                } else {
                    val createMap = mapOf<String, Any>(
                        "userId" to uid,
                        "localId" to e.id.coerceAtLeast(1L),
                        "expenseDateMillis" to e.expenseDateMillis.coerceAtLeast(0L),
                        "category" to safeCat,
                        "amountCents" to e.amountCents.coerceAtLeast(0L),
                        "note" to e.note.take(300),
                        "demoRecord" to e.isDemo,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    pendingOps.add(BatchOp.Create(docRef, createMap))
                }
            }

            // 7. Workspace sync metadata document
            currentPath = "users/$uid/sync_meta/workspace"
            val now = System.currentTimeMillis()
            val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Device" }.take(80)
            val workspaceRef = root.collection("sync_meta").document("workspace")
            val workspaceExists = workspaceRef.get().await().exists()
            if (workspaceExists) {
                pendingOps.add(
                    BatchOp.Update(
                        workspaceRef,
                        mapOf(
                            "businessName" to settings.businessName.ifBlank { "North Main Equipment" }.take(120),
                            "businessPhone" to settings.businessPhone.take(60),
                            "businessEmail" to settings.businessEmail.take(120),
                            "businessAddress" to settings.businessAddress.take(240),
                            "defaultSalesTaxBps" to settings.defaultSalesTaxBps.coerceIn(0, 5000).toLong(),
                            "defaultAgTaxBps" to settings.defaultAgTaxBps.coerceIn(0, 5000).toLong(),
                            "pricingMode" to settings.pricingMode.name,
                            "roundingStrategy" to settings.roundingStrategy.name,
                            "deviceLabel" to deviceLabel,
                            "inventoryCount" to inventory.size.toLong(),
                            "customerCount" to customers.size.toLong(),
                            "invoiceCount" to invoices.size.toLong(),
                            "paymentCount" to payments.size.toLong(),
                            "expenseCount" to expenses.size.toLong(),
                            "lastSyncedAtMillis" to now,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                )
            } else {
                pendingOps.add(
                    BatchOp.Create(
                        workspaceRef,
                        mapOf(
                            "userId" to uid,
                            "businessName" to settings.businessName.ifBlank { "North Main Equipment" }.take(120),
                            "businessPhone" to settings.businessPhone.take(60),
                            "businessEmail" to settings.businessEmail.take(120),
                            "businessAddress" to settings.businessAddress.take(240),
                            "defaultSalesTaxBps" to settings.defaultSalesTaxBps.coerceIn(0, 5000).toLong(),
                            "defaultAgTaxBps" to settings.defaultAgTaxBps.coerceIn(0, 5000).toLong(),
                            "pricingMode" to settings.pricingMode.name,
                            "roundingStrategy" to settings.roundingStrategy.name,
                            "deviceLabel" to deviceLabel,
                            "inventoryCount" to inventory.size.toLong(),
                            "customerCount" to customers.size.toLong(),
                            "invoiceCount" to invoices.size.toLong(),
                            "paymentCount" to payments.size.toLong(),
                            "expenseCount" to expenses.size.toLong(),
                            "lastSyncedAtMillis" to now,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                )
            }

            // Commit in safe chunks under Firestore's 500-op batch ceiling
            currentPath = "users/$uid (batch write)"
            pendingOps.chunked(380).forEach { chunk ->
                val batch = db.batch()
                for (op in chunk) {
                    when (op) {
                        is BatchOp.Create -> batch.set(op.ref, op.data)
                        is BatchOp.Update -> batch.update(op.ref, op.data)
                    }
                }
                batch.commit().await()
            }

            Result.success(
                CloudSyncCounts(
                    inventoryCount = inventory.size,
                    customerCount = customers.size,
                    invoiceCount = invoices.size,
                    lineCount = invoiceLines.size,
                    paymentCount = payments.size,
                    expenseCount = expenses.size,
                    syncedAtMillis = now
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    /**
     * Pulls synced shop records from the user's cloud workspace (including any changes synced
     * from a desktop system) into the local Room database inside a single transaction.
     */
    suspend fun pullShopDataFromCloud(
        userId: String,
        localDb: NmeDatabase,
        settingsStore: SettingsStore
    ): Result<CloudSyncCounts> {
        var currentPath = "users/$userId/sync_meta/workspace"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user pull." }
            val root = userRoot(uid)

            val workspaceSnap = root.collection("sync_meta").document("workspace").get().await()
            if (!workspaceSnap.exists()) {
                return Result.failure(IllegalStateException("No cloud workspace found yet. Tap 'Sync to Cloud' first."))
            }

            currentPath = "users/$uid/inventory"
            val invSnaps = root.collection("inventory").get().await().documents
            currentPath = "users/$uid/customers"
            val custSnaps = root.collection("customers").get().await().documents
            currentPath = "users/$uid/invoices"
            val jobSnaps = root.collection("invoices").get().await().documents
            currentPath = "users/$uid/invoice_lines"
            val lineSnaps = root.collection("invoice_lines").get().await().documents
            currentPath = "users/$uid/payments"
            val paySnaps = root.collection("payments").get().await().documents
            currentPath = "users/$uid/expenses"
            val expSnaps = root.collection("expenses").get().await().documents

            val parsedCustomers = custSnaps.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val localId = (data["localId"] as? Number)?.toLong() ?: return@mapNotNull null
                val rawProfile = data["taxProfile"] as? String ?: CustomerTaxProfile.STANDARD.name
                val safeProfile = CustomerTaxProfile.entries.firstOrNull { it.name == rawProfile }?.name
                    ?: CustomerTaxProfile.STANDARD.name
                CustomerAccountEntity(
                    id = localId,
                    name = (data["name"] as? String).orEmpty().ifBlank { "Customer" },
                    phone = (data["phone"] as? String).orEmpty(),
                    address = (data["address"] as? String).orEmpty(),
                    taxProfile = safeProfile,
                    customTaxRateBps = (data["customTaxRateBps"] as? Number)?.toInt(),
                    exemptionCertRef = (data["exemptionCertRef"] as? String).orEmpty(),
                    notes = (data["notes"] as? String).orEmpty(),
                    createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    isDemo = (data["demoRecord"] as? Boolean) ?: false
                )
            }

            val parsedInventory = invSnaps.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val localId = (data["localId"] as? Number)?.toLong() ?: return@mapNotNull null
                InventoryItemEntity(
                    id = localId,
                    name = (data["name"] as? String).orEmpty().ifBlank { "Item" },
                    barcode = (data["barcode"] as? String).orEmpty(),
                    partNumber = (data["partNumber"] as? String).orEmpty(),
                    binLocation = (data["binLocation"] as? String).orEmpty(),
                    vendor = (data["vendor"] as? String).orEmpty(),
                    category = (data["category"] as? String).orEmpty(),
                    notes = (data["notes"] as? String).orEmpty(),
                    quantityOnHand = (data["quantityOnHand"] as? Number)?.toInt() ?: 0,
                    minStockAlert = (data["minStockAlert"] as? Number)?.toInt() ?: 2,
                    purchaseCostCents = (data["purchaseCostCents"] as? Number)?.toLong() ?: 0L,
                    targetMarginOverrideBps = (data["targetMarginOverrideBps"] as? Number)?.toInt(),
                    actualSellingPriceCents = (data["actualSellingPriceCents"] as? Number)?.toLong() ?: 0L,
                    isPriceOverridden = (data["priceOverridden"] as? Boolean) ?: false,
                    lastCostUpdateMillis = (data["lastCostUpdateMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    isDemo = (data["demoRecord"] as? Boolean) ?: false
                )
            }

            val parsedInvoices = jobSnaps.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val localId = (data["localId"] as? Number)?.toLong() ?: return@mapNotNull null
                JobInvoiceEntity(
                    id = localId,
                    jobNumber = (data["jobNumber"] as? String).orEmpty().ifBlank { "JOB-$localId" },
                    invoiceNumber = (data["invoiceNumber"] as? String).orEmpty().ifBlank { "INV-$localId" },
                    customerAccountId = (data["customerAccountId"] as? Number)?.toLong(),
                    customerName = (data["customerName"] as? String).orEmpty(),
                    customerPhone = (data["customerPhone"] as? String).orEmpty(),
                    customerAddress = (data["customerAddress"] as? String).orEmpty(),
                    equipmentMakeModel = (data["equipmentMakeModel"] as? String).orEmpty(),
                    serialNumber = (data["serialNumber"] as? String).orEmpty(),
                    requestedWork = (data["requestedWork"] as? String).orEmpty(),
                    equipmentItemsJson = (data["equipmentItemsJson"] as? String).orEmpty(),
                    repairDescription = (data["repairDescription"] as? String).orEmpty(),
                    internalNotes = (data["internalNotes"] as? String).orEmpty(),
                    jobStatus = (data["jobStatus"] as? String).orEmpty().ifBlank { "OPEN" },
                    invoiceState = (data["invoiceState"] as? String).orEmpty().ifBlank { "DRAFT" },
                    paymentStatus = (data["paymentStatus"] as? String).orEmpty().ifBlank { "UNPAID" },
                    taxProfileType = (data["taxProfileType"] as? String).orEmpty().ifBlank { CustomerTaxProfile.STANDARD.name },
                    taxProfileLabel = (data["taxProfileLabel"] as? String).orEmpty().ifBlank { "Standard Tax" },
                    taxExemptionCertRef = (data["taxExemptionCertRef"] as? String).orEmpty(),
                    taxRateBps = (data["taxRateBps"] as? Number)?.toInt() ?: 850,
                    subtotalCents = (data["subtotalCents"] as? Number)?.toLong() ?: 0L,
                    taxCents = (data["taxCents"] as? Number)?.toLong() ?: 0L,
                    totalCents = (data["totalCents"] as? Number)?.toLong() ?: 0L,
                    totalCostCents = (data["totalCostCents"] as? Number)?.toLong() ?: 0L,
                    amountPaidCents = (data["amountPaidCents"] as? Number)?.toLong() ?: 0L,
                    finalizeTransactionId = data["finalizeTransactionId"] as? String,
                    createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    finalizedAtMillis = (data["finalizedAtMillis"] as? Number)?.toLong(),
                    isDemo = (data["demoRecord"] as? Boolean) ?: false
                )
            }
            val invoiceIdSet = parsedInvoices.map { it.id }.toSet()

            val parsedLines = lineSnaps.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val localId = (data["localId"] as? Number)?.toLong() ?: return@mapNotNull null
                val invoiceId = (data["invoiceId"] as? Number)?.toLong() ?: return@mapNotNull null
                if (invoiceId !in invoiceIdSet) return@mapNotNull null
                val rawType = data["lineType"] as? String ?: LineType.FEE.name
                val safeType = LineType.entries.firstOrNull { it.name == rawType }?.name ?: LineType.FEE.name
                InvoiceLineItemEntity(
                    id = localId,
                    invoiceId = invoiceId,
                    lineType = safeType,
                    inventoryItemId = (data["inventoryItemId"] as? Number)?.toLong(),
                    supplierReceiptId = (data["supplierReceiptId"] as? Number)?.toLong(),
                    description = (data["description"] as? String).orEmpty(),
                    partNumber = (data["partNumber"] as? String).orEmpty(),
                    quantity = (data["quantity"] as? Number)?.toInt() ?: 1,
                    unitPriceCents = (data["unitPriceCents"] as? Number)?.toLong() ?: 0L,
                    unitCostSnapshotCents = (data["unitCostSnapshotCents"] as? Number)?.toLong() ?: 0L,
                    isTaxable = (data["taxable"] as? Boolean) ?: true,
                    isBackorder = (data["backorder"] as? Boolean) ?: false,
                    stockDeducted = (data["stockDeducted"] as? Boolean) ?: false
                )
            }

            val parsedPayments = paySnaps.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val localId = (data["localId"] as? Number)?.toLong() ?: return@mapNotNull null
                val invoiceId = (data["invoiceId"] as? Number)?.toLong() ?: return@mapNotNull null
                if (invoiceId !in invoiceIdSet) return@mapNotNull null
                val rawMethod = data["method"] as? String ?: PaymentMethod.OTHER.name
                val safeMethod = PaymentMethod.entries.firstOrNull { it.name == rawMethod }?.name ?: PaymentMethod.OTHER.name
                PaymentEntity(
                    id = localId,
                    invoiceId = invoiceId,
                    transactionId = (data["transactionId"] as? String).orEmpty().ifBlank { "TXN-$localId" },
                    amountCents = (data["amountCents"] as? Number)?.toLong() ?: 0L,
                    method = safeMethod,
                    isRefund = (data["refund"] as? Boolean) ?: false,
                    isVoided = (data["voided"] as? Boolean) ?: false,
                    referenceNote = (data["referenceNote"] as? String).orEmpty(),
                    paymentDateMillis = (data["paymentDateMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    isDemo = (data["demoRecord"] as? Boolean) ?: false
                )
            }

            val parsedExpenses = expSnaps.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val localId = (data["localId"] as? Number)?.toLong() ?: return@mapNotNull null
                val rawCat = data["category"] as? String ?: ExpenseCategory.OTHER.name
                val safeCat = ExpenseCategory.entries.firstOrNull { it.name == rawCat }?.name ?: ExpenseCategory.OTHER.name
                OperatingExpenseEntity(
                    id = localId,
                    expenseDateMillis = (data["expenseDateMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    category = safeCat,
                    amountCents = (data["amountCents"] as? Number)?.toLong() ?: 0L,
                    note = (data["note"] as? String).orEmpty(),
                    isDemo = (data["demoRecord"] as? Boolean) ?: false
                )
            }

            localDb.withTransaction {
                localDb.paymentDao().deleteAllPayments()
                localDb.jobInvoiceDao().deleteAllLineItems()
                localDb.jobInvoiceDao().deleteAllInvoices()
                localDb.inventoryDao().deleteAll()
                localDb.customerAccountDao().deleteAll()
                localDb.operatingExpenseDao().deleteAllExpenses()

                parsedCustomers.forEach { localDb.customerAccountDao().insert(it) }
                parsedInventory.forEach { localDb.inventoryDao().insert(it) }
                parsedInvoices.forEach { localDb.jobInvoiceDao().insertInvoice(it) }
                parsedLines.forEach { localDb.jobInvoiceDao().insertLineItem(it) }
                parsedPayments.forEach { localDb.paymentDao().insertPayment(it) }
                parsedExpenses.forEach { localDb.operatingExpenseDao().insertExpense(it) }
            }

            // Apply workspace contact & tax defaults from cloud
            val wsData = workspaceSnap.data.orEmpty()
            val cur = settingsStore.currentSettings()
            val rawPricingMode = wsData["pricingMode"] as? String
            val rawRounding = wsData["roundingStrategy"] as? String
            settingsStore.saveSettings(
                cur.copy(
                    businessName = (wsData["businessName"] as? String)?.takeIf { it.isNotBlank() } ?: cur.businessName,
                    businessPhone = (wsData["businessPhone"] as? String) ?: cur.businessPhone,
                    businessEmail = (wsData["businessEmail"] as? String) ?: cur.businessEmail,
                    businessAddress = (wsData["businessAddress"] as? String) ?: cur.businessAddress,
                    defaultSalesTaxBps = (wsData["defaultSalesTaxBps"] as? Number)?.toInt() ?: cur.defaultSalesTaxBps,
                    defaultAgTaxBps = (wsData["defaultAgTaxBps"] as? Number)?.toInt() ?: cur.defaultAgTaxBps,
                    pricingMode = PricingMode.entries.firstOrNull { it.name == rawPricingMode } ?: cur.pricingMode,
                    roundingStrategy = RoundingStrategy.entries.firstOrNull { it.name == rawRounding } ?: cur.roundingStrategy
                )
            )

            Result.success(
                CloudSyncCounts(
                    inventoryCount = parsedInventory.size,
                    customerCount = parsedCustomers.size,
                    invoiceCount = parsedInvoices.size,
                    lineCount = parsedLines.size,
                    paymentCount = parsedPayments.size,
                    expenseCount = parsedExpenses.size,
                    syncedAtMillis = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }

    /**
     * Publishes a verified weekly or custom-range sales, required tax due, and bookkeeper cash pull
     * report to /users/{uid}/bookkeeper_reports/{reportId} for immediate desktop/bookkeeper access.
     */
    suspend fun publishBookkeeperReport(
        userId: String,
        summary: PnlSummary
    ): Result<String> {
        val docId = "rep_${summary.range.startMillis}_${summary.range.endExclusiveMillis}"
        val path = "users/$userId/bookkeeper_reports/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user publish." }

            val docRef = userRoot(uid).collection("bookkeeper_reports").document(docId)
            val exists = docRef.get().await().exists()
            val cardAndOther = summary.cardPaymentsCents + summary.otherPaymentsCents

            if (exists) {
                docRef.update(
                    mapOf(
                        "periodLabel" to summary.period.label.take(60),
                        "dateRangeLabel" to summary.range.displayLabel.take(120),
                        "startMillis" to summary.range.startMillis.coerceAtLeast(0L),
                        "endExclusiveMillis" to summary.range.endExclusiveMillis.coerceAtLeast(summary.range.startMillis + 1L),
                        "finalizedInvoiceCount" to summary.bookkeeperInvoices.size.coerceAtLeast(0).toLong(),
                        "partsRevenueCents" to summary.partsRevenueCents,
                        "laborRevenueCents" to summary.laborRevenueCents,
                        "otherRevenueCents" to summary.otherRevenueCents,
                        "totalSalesRevenueCents" to summary.bookkeeperNetSalesCents,
                        "cogsCents" to summary.cogsCents,
                        "grossProfitCents" to summary.grossProfitCents,
                        "operatingExpensesCents" to summary.operatingExpensesCents.coerceAtLeast(0L),
                        "netProfitLossCents" to summary.netProfitLossCents,
                        "salesTaxDueCents" to summary.bookkeeperSalesTaxCents,
                        "cashToPullCents" to summary.cashPaymentsCents,
                        "checksToDepositCents" to summary.checkPaymentsCents,
                        "cardAndOtherCents" to cardAndOther,
                        "totalCollectedCents" to summary.cashReceivedCents,
                        "unpaidReceivablesCents" to summary.unpaidReceivablesCents.coerceAtLeast(0L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "periodLabel" to summary.period.label.take(60),
                        "dateRangeLabel" to summary.range.displayLabel.take(120),
                        "startMillis" to summary.range.startMillis.coerceAtLeast(0L),
                        "endExclusiveMillis" to summary.range.endExclusiveMillis.coerceAtLeast(summary.range.startMillis + 1L),
                        "finalizedInvoiceCount" to summary.bookkeeperInvoices.size.coerceAtLeast(0).toLong(),
                        "partsRevenueCents" to summary.partsRevenueCents,
                        "laborRevenueCents" to summary.laborRevenueCents,
                        "otherRevenueCents" to summary.otherRevenueCents,
                        "totalSalesRevenueCents" to summary.bookkeeperNetSalesCents,
                        "cogsCents" to summary.cogsCents,
                        "grossProfitCents" to summary.grossProfitCents,
                        "operatingExpensesCents" to summary.operatingExpensesCents.coerceAtLeast(0L),
                        "netProfitLossCents" to summary.netProfitLossCents,
                        "salesTaxDueCents" to summary.bookkeeperSalesTaxCents,
                        "cashToPullCents" to summary.cashPaymentsCents,
                        "checksToDepositCents" to summary.checkPaymentsCents,
                        "cardAndOtherCents" to cardAndOther,
                        "totalCollectedCents" to summary.cashReceivedCents,
                        "unpaidReceivablesCents" to summary.unpaidReceivablesCents.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private sealed interface BatchOp {
        data class Create(val ref: DocumentReference, val data: Map<String, Any>) : BatchOp
        data class Update(val ref: DocumentReference, val data: Map<String, Any>) : BatchOp
    }
}
