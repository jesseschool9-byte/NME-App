package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CloudBookkeeperReport
import com.example.data.cloud.CloudSyncCounts
import com.example.data.cloud.CloudSyncWorkspace
import com.example.data.cloud.CloudUiState
import com.example.data.cloud.DesktopCloudSyncRepository
import com.example.data.db.NmeDatabase
import com.example.data.prefs.SettingsStore
import com.example.data.prefs.ShopSettings
import com.example.domain.PnlSummary
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Per-account ViewModel keyed by authenticated Google UID.
 * Handles live Desktop Cloud Sync observation and push/pull/publish actions with crash-safe error handling.
 */
class CloudSyncViewModel(
    private val syncRepository: DesktopCloudSyncRepository,
    val currentUserId: String,
    val currentUserEmail: String,
    val databaseId: String
) : ViewModel() {

    val workspaceState: StateFlow<CloudUiState<CloudSyncWorkspace?>> =
        syncRepository.observeWorkspace(currentUserId)
            .map<CloudSyncWorkspace?, CloudUiState<CloudSyncWorkspace?>> { CloudUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud sync workspace", rootError)
                emit(CloudUiState.Error(rootError.localizedMessage ?: "Unable to connect to Desktop Cloud Sync."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = CloudUiState.Loading
            )

    val publishedReportsState: StateFlow<CloudUiState<List<CloudBookkeeperReport>>> =
        syncRepository.observeBookkeeperReports(currentUserId)
            .map<List<CloudBookkeeperReport>, CloudUiState<List<CloudBookkeeperReport>>> { CloudUiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing published bookkeeper reports", rootError)
                emit(CloudUiState.Error(rootError.localizedMessage ?: "Unable to load published reports."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = CloudUiState.Loading
            )

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncStatus = MutableStateFlow<String?>(null)
    val lastSyncStatus: StateFlow<String?> = _lastSyncStatus.asStateFlow()

    fun syncToDesktopCloud(
        localDb: NmeDatabase,
        settings: ShopSettings,
        onMessage: (String) -> Unit
    ) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _lastSyncStatus.value = "Syncing to desktop cloud…"
            val result: Result<CloudSyncCounts> = syncRepository.pushShopDataToCloud(currentUserId, localDb, settings)
            _isSyncing.value = false
            result.onSuccess { counts ->
                val msg = "Synced ${counts.inventoryCount} parts, ${counts.invoiceCount} invoices & ${counts.paymentCount} payments to desktop cloud."
                _lastSyncStatus.value = msg
                onMessage(msg)
            }.onFailure { err ->
                val msg = "Cloud sync failed: ${err.localizedMessage ?: "Check connection"}"
                _lastSyncStatus.value = msg
                onMessage(msg)
            }
        }
    }

    fun pullFromDesktopCloud(
        localDb: NmeDatabase,
        settingsStore: SettingsStore,
        onMessage: (String) -> Unit
    ) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            _lastSyncStatus.value = "Pulling shop data from desktop cloud…"
            val result = syncRepository.pullShopDataFromCloud(currentUserId, localDb, settingsStore)
            _isSyncing.value = false
            result.onSuccess { counts ->
                val msg = "Pulled ${counts.inventoryCount} parts, ${counts.invoiceCount} invoices & ${counts.paymentCount} payments from cloud."
                _lastSyncStatus.value = msg
                onMessage(msg)
            }.onFailure { err ->
                val msg = "Cloud pull failed: ${err.localizedMessage ?: "No cloud backup found"}"
                _lastSyncStatus.value = msg
                onMessage(msg)
            }
        }
    }

    fun publishBookkeeperReport(
        summary: PnlSummary,
        onMessage: (String) -> Unit
    ) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val result = syncRepository.publishBookkeeperReport(currentUserId, summary)
            _isSyncing.value = false
            result.onSuccess {
                val msg = "Published ${summary.period.label} tax & cash pull report (${summary.range.displayLabel}) to desktop cloud."
                _lastSyncStatus.value = msg
                onMessage(msg)
            }.onFailure { err ->
                val msg = "Publish failed: ${err.localizedMessage ?: "Unable to upload report"}"
                _lastSyncStatus.value = msg
                onMessage(msg)
            }
        }
    }

    private companion object {
        const val TAG = "CloudSyncVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
