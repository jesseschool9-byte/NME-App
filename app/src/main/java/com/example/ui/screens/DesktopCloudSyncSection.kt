package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.cloud.CloudBookkeeperReport
import com.example.data.cloud.CloudSyncWorkspace
import com.example.data.cloud.CloudUiState
import com.example.data.prefs.ShopSettings
import com.example.domain.MoneyFormat
import com.example.ui.CloudSyncViewModel
import com.example.ui.ShopViewModel
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.SectionCard
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.example.ui.theme.ProfitPine
import com.example.ui.theme.RusticBrown
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DesktopCloudSyncSection(
    shopViewModel: ShopViewModel,
    cloudSyncViewModel: CloudSyncViewModel,
    settings: ShopSettings,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val workspaceState by cloudSyncViewModel.workspaceState.collectAsStateWithLifecycle()
    val reportsState by cloudSyncViewModel.publishedReportsState.collectAsStateWithLifecycle()
    val isSyncing by cloudSyncViewModel.isSyncing.collectAsStateWithLifecycle()
    val lastSyncStatus by cloudSyncViewModel.lastSyncStatus.collectAsStateWithLifecycle()

    var showPullConfirm by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }

    SectionCard(
        title = "Desktop Cloud Sync",
        subtitle = "Sync inventory, invoices, payments & weekly bookkeeper reports with your desktop system",
        modifier = modifier.testTag("settings_desktop_cloud_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Account & Connection Status Banner
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            val icon = when (workspaceState) {
                                is CloudUiState.Loading -> Icons.Filled.CloudSync
                                is CloudUiState.Error -> Icons.Filled.CloudOff
                                is CloudUiState.Success -> Icons.Filled.CloudDone
                            }
                            val tint = when (workspaceState) {
                                is CloudUiState.Loading -> AmberAlert
                                is CloudUiState.Error -> DangerCrimson
                                is CloudUiState.Success -> ProfitPine
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = "Cloud sync status",
                                tint = tint,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = cloudSyncViewModel.currentUserEmail.ifBlank { "Signed in with Google" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = formatWorkspaceStatusLine(workspaceState),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (isSyncing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (workspaceState is CloudUiState.Success) {
                        val ws = (workspaceState as CloudUiState.Success<CloudSyncWorkspace?>).data
                        if (ws != null) {
                            Text(
                                text = "Cloud Snapshot: ${ws.inventoryCount} parts • ${ws.customerCount} customers • ${ws.invoiceCount} invoices • ${ws.paymentCount} payments • ${ws.expenseCount} expenses",
                                style = MaterialTheme.typography.labelSmall,
                                color = ForestGreen
                            )
                        }
                    }

                    if (!lastSyncStatus.isNullOrBlank()) {
                        Text(
                            text = lastSyncStatus!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Two-Way Sync Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        cloudSyncViewModel.syncToDesktopCloud(
                            localDb = shopViewModel.localDatabase,
                            settings = settings,
                            onMessage = { shopViewModel.emitMessage(it) }
                        )
                    },
                    enabled = !isSyncing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ForestGreen,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_cloud_push_button")
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync to Desktop", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { showPullConfirm = true },
                    enabled = !isSyncing,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_cloud_pull_button")
                ) {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pull Cloud", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // Desktop Endpoint Details + One-Tap Copy
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Desktop Connection Details",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = RusticBrown
                    )
                    Text(
                        text = "Workspace Path: /users/${cloudSyncViewModel.currentUserId}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Database ID: ${cloudSyncViewModel.databaseId}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = NmeMonoFont),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Collections: sync_meta, inventory, customers, invoices, invoice_lines, payments, expenses, bookkeeper_reports",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(2.dp))
                    OutlinedButton(
                        onClick = {
                            val summaryText = buildString {
                                appendLine("North Main Equipment — Desktop Cloud Sync")
                                appendLine("Google Account: ${cloudSyncViewModel.currentUserEmail}")
                                appendLine("Firestore Database ID: ${cloudSyncViewModel.databaseId}")
                                appendLine("Workspace Path: /users/${cloudSyncViewModel.currentUserId}")
                                appendLine("Collections: sync_meta, inventory, customers, invoices, invoice_lines, payments, expenses, bookkeeper_reports")
                            }
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("NME Desktop Sync Info", summaryText))
                            shopViewModel.emitMessage("Copied Desktop Sync connection details.")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_copy_desktop_info_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Desktop Sync Info", maxLines = 1)
                    }
                }
            }

            // Recently Published Bookkeeper Reports in Desktop Cloud
            when (val rState = reportsState) {
                is CloudUiState.Success -> {
                    val reports = rState.data
                    if (reports.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            text = "Published Bookkeeper Reports in Cloud (${reports.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        reports.take(5).forEach { report ->
                            PublishedReportRow(report = report)
                        }
                    }
                }
                is CloudUiState.Error -> {
                    Text(
                        text = "Reports status: ${rState.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = DangerCrimson
                    )
                }
                CloudUiState.Loading -> Unit
            }

            // Sign Out
            HorizontalDivider()
            OutlinedButton(
                onClick = { showSignOutConfirm = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerCrimson),
                border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Sign Out of Google Account", maxLines = 1)
            }
        }
    }

    if (showPullConfirm) {
        ConfirmationDialog(
            title = "Pull Shop Data from Desktop Cloud?",
            message = "This will replace your current local device records and shop settings with the latest snapshot stored in your Desktop Cloud workspace.",
            confirmLabel = "Pull from Cloud",
            isDestructive = true,
            onConfirm = {
                showPullConfirm = false
                cloudSyncViewModel.pullFromDesktopCloud(
                    localDb = shopViewModel.localDatabase,
                    settingsStore = shopViewModel.localSettingsStore,
                    onMessage = { shopViewModel.emitMessage(it) }
                )
            },
            onDismiss = { showPullConfirm = false }
        )
    }

    if (showSignOutConfirm) {
        ConfirmationDialog(
            title = "Sign Out?",
            message = "Your local shop records stay safely on this device, and you can sign back in with Google anytime to resume Desktop Cloud Sync.",
            confirmLabel = "Sign Out",
            isDestructive = true,
            onConfirm = {
                showSignOutConfirm = false
                onSignOut()
            },
            onDismiss = { showSignOutConfirm = false }
        )
    }
}

@Composable
private fun PublishedReportRow(report: CloudBookkeeperReport) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${report.periodLabel} • ${report.dateRangeLabel}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Cash Pull: ${MoneyFormat.centsToDollars(report.cashToPullCents)} • Tax Due: ${MoneyFormat.centsToDollars(report.salesTaxDueCents)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = MoneyFormat.centsToDollars(report.totalSalesRevenueCents),
            style = MaterialTheme.typography.labelLarge.copy(
                fontFamily = NmeMonoFont,
                fontWeight = FontWeight.Bold
            ),
            color = ForestGreen,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun formatWorkspaceStatusLine(state: CloudUiState<CloudSyncWorkspace?>): String {
    return when (state) {
        CloudUiState.Loading -> "Connecting to Desktop Cloud workspace…"
        is CloudUiState.Error -> "Offline or sync error: ${state.message}"
        is CloudUiState.Success -> {
            val ws = state.data
            if (ws == null) {
                "Connected • Tap \"Sync to Desktop\" to upload your first snapshot"
            } else {
                val syncDate = ws.updatedAt?.toDate()
                    ?: if (ws.lastSyncedAtMillis > 0L) Date(ws.lastSyncedAtMillis) else null
                val timeStr = syncDate?.let { date ->
                    SimpleDateFormat("MMM d, h:mm a", Locale.US).format(date)
                } ?: "just now"
                "Last synced $timeStr from ${ws.deviceLabel.ifBlank { "device" }}"
            }
        }
    }
}
