package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class CloudSyncWorkspace(
    @DocumentId val id: String = "",
    val userId: String = "",
    val businessName: String = "North Main Equipment",
    val businessPhone: String = "",
    val businessEmail: String = "",
    val businessAddress: String = "",
    val defaultSalesTaxBps: Long = 850L,
    val defaultAgTaxBps: Long = 350L,
    val pricingMode: String = "TIERED_MARKUP",
    val roundingStrategy: String = "EXACT_CENTS",
    val deviceLabel: String = "",
    val inventoryCount: Long = 0L,
    val customerCount: Long = 0L,
    val invoiceCount: Long = 0L,
    val paymentCount: Long = 0L,
    val expenseCount: Long = 0L,
    val lastSyncedAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudBookkeeperReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val periodLabel: String = "",
    val dateRangeLabel: String = "",
    val startMillis: Long = 0L,
    val endExclusiveMillis: Long = 0L,
    val finalizedInvoiceCount: Long = 0L,
    val partsRevenueCents: Long = 0L,
    val laborRevenueCents: Long = 0L,
    val otherRevenueCents: Long = 0L,
    val totalSalesRevenueCents: Long = 0L,
    val cogsCents: Long = 0L,
    val grossProfitCents: Long = 0L,
    val operatingExpensesCents: Long = 0L,
    val netProfitLossCents: Long = 0L,
    val salesTaxDueCents: Long = 0L,
    val cashToPullCents: Long = 0L,
    val checksToDepositCents: Long = 0L,
    val cardAndOtherCents: Long = 0L,
    val totalCollectedCents: Long = 0L,
    val unpaidReceivablesCents: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface CloudUiState<out T> {
    data object Loading : CloudUiState<Nothing>
    data class Success<T>(val data: T) : CloudUiState<T>
    data class Error(val message: String) : CloudUiState<Nothing>
}

data class CloudSyncCounts(
    val inventoryCount: Int,
    val customerCount: Int,
    val invoiceCount: Int,
    val lineCount: Int,
    val paymentCount: Int,
    val expenseCount: Int,
    val syncedAtMillis: Long
)
