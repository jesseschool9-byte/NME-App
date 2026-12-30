package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ConfirmationDialog
import com.example.ui.components.DemoModeBanner
import com.example.ui.components.NmeBrandLogo
import com.example.ui.components.PdfPreviewDialog
import com.example.ui.components.ScannerMode
import com.example.ui.components.SmartScannerDialog
import com.example.ui.screens.InsufficientStockDialog
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.InvoicesScreen
import com.example.ui.screens.PnlScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeShopTheme

/**
 * Strictly three primary destinations per the North Main Equipment brief.
 * Settings & Backup is a secondary screen, never a fourth primary tab.
 */
enum class PrimaryDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    INVOICES("Invoices", Icons.AutoMirrored.Filled.ReceiptLong, Icons.AutoMirrored.Outlined.ReceiptLong, "nav_invoices"),
    INVENTORY("Inventory", Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_inventory"),
    PNL("Profit & Loss", Icons.Filled.Assessment, Icons.Outlined.Assessment, "nav_pnl")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NmeApp(
    viewModel: ShopViewModel,
    cloudSyncViewModel: CloudSyncViewModel,
    onSignOut: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val customerAccounts by viewModel.customerAccounts.collectAsStateWithLifecycle()
    val inventory by viewModel.inventory.collectAsStateWithLifecycle()
    val stockMovements by viewModel.stockMovements.collectAsStateWithLifecycle()
    val invoices by viewModel.invoices.collectAsStateWithLifecycle()
    val allLineItems by viewModel.allLineItems.collectAsStateWithLifecycle()
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    val supplierReceipts by viewModel.supplierReceipts.collectAsStateWithLifecycle()
    val supplierReceiptLines by viewModel.supplierReceiptLines.collectAsStateWithLifecycle()
    val expenses by viewModel.expenses.collectAsStateWithLifecycle()
    val pnlSummary by viewModel.pnlSummary.collectAsStateWithLifecycle()

    val previewPdf by viewModel.previewPdfFile.collectAsStateWithLifecycle()
    val pendingShortage by viewModel.pendingShortage.collectAsStateWithLifecycle()
    val pendingDuplicateReceipt by viewModel.pendingDuplicateReceipt.collectAsStateWithLifecycle()
    val csvPreview by viewModel.csvPreview.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val isCloudSyncing by cloudSyncViewModel.isSyncing.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(PrimaryDestination.INVOICES) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showEquipmentTagScanner by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    NmeShopTheme(darkTheme = settings.darkThemeEnabled) {
        if (showSettings) {
            SettingsScreen(
                viewModel = viewModel,
                cloudSyncViewModel = cloudSyncViewModel,
                settings = settings,
                csvPreview = csvPreview,
                onSignOut = onSignOut,
                onBack = { showSettings = false }
            )
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    topBar = {
                        Column {
                            TopAppBar(
                                title = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        NmeBrandLogo(height = 38.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = "North Main Equipment",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                actions = {
                                    IconButton(
                                        onClick = { showEquipmentTagScanner = true },
                                        modifier = Modifier.testTag("topbar_scan_qr_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.QrCodeScanner,
                                            contentDescription = "Scan equipment QR tag to open invoice",
                                            tint = Color.White
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            cloudSyncViewModel.syncToDesktopCloud(
                                                localDb = viewModel.localDatabase,
                                                settings = settings,
                                                onMessage = { viewModel.emitMessage(it) }
                                            )
                                        },
                                        enabled = !isCloudSyncing,
                                        modifier = Modifier.testTag("topbar_cloud_sync_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CloudUpload,
                                            contentDescription = "Sync shop data to Desktop Cloud",
                                            tint = Color.White
                                        )
                                    }
                                    IconButton(
                                        onClick = { showSettings = true },
                                        modifier = Modifier.testTag("open_settings_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Settings,
                                            contentDescription = "Settings, Cloud Sync and Backup",
                                            tint = Color.White
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = ForestGreen,
                                    titleContentColor = Color.White
                                )
                            )
                            if (settings.isDemoMode) {
                                DemoModeBanner(onOpenSettings = { showSettings = true })
                            }
                            if (isBusy || isCloudSyncing) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    },
                    bottomBar = {
                        if (!useNavRail) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                PrimaryDestination.entries.forEach { dest ->
                                    val selected = currentTab == dest
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = dest },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = dest.label
                                            )
                                        },
                                        label = { Text(dest.label) },
                                        modifier = Modifier.testTag(dest.testTag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useNavRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxHeight()
                            ) {
                                PrimaryDestination.entries.forEach { dest ->
                                    val selected = currentTab == dest
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = dest },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = dest.label
                                            )
                                        },
                                        label = { Text(dest.label) },
                                        modifier = Modifier.testTag(dest.testTag)
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            when (currentTab) {
                                PrimaryDestination.INVOICES -> InvoicesScreen(
                                    viewModel = viewModel,
                                    settings = settings,
                                    customerAccounts = customerAccounts,
                                    invoices = invoices,
                                    allLineItems = allLineItems,
                                    payments = payments,
                                    inventory = inventory
                                )
                                PrimaryDestination.INVENTORY -> InventoryScreen(
                                    viewModel = viewModel,
                                    settings = settings,
                                    inventory = inventory,
                                    stockMovements = stockMovements,
                                    invoices = invoices,
                                    supplierReceipts = supplierReceipts,
                                    supplierReceiptLines = supplierReceiptLines
                                )
                                PrimaryDestination.PNL -> PnlScreen(
                                    viewModel = viewModel,
                                    cloudSyncViewModel = cloudSyncViewModel,
                                    summary = pnlSummary,
                                    expenses = expenses
                                )
                            }
                        }
                    }
                }
            }
        }

        // Global Modal Hosts
        if (previewPdf != null) {
            val (file, title) = previewPdf!!
            PdfPreviewDialog(
                pdfFile = file,
                documentTitle = title,
                onMessage = { viewModel.emitMessage(it) },
                onDismiss = { viewModel.dismissPdfPreview() }
            )
        }

        if (pendingShortage != null) {
            val prompt = pendingShortage!!
            InsufficientStockDialog(
                shortages = prompt.shortages,
                onResolve = { resolution ->
                    if (prompt.noChargeReason != null) {
                        viewModel.finalizeNoChargeInvoice(
                            invoiceId = prompt.invoiceId,
                            reason = prompt.noChargeReason,
                            resolution = resolution
                        )
                    } else {
                        viewModel.finalizeInvoice(prompt.invoiceId, resolution)
                    }
                },
                onDismiss = { viewModel.dismissShortagePrompt() }
            )
        }

        if (pendingDuplicateReceipt != null) {
            val dup = pendingDuplicateReceipt!!
            ConfirmationDialog(
                title = "Possible Duplicate Supplier Receipt",
                message = "A posted receipt matching \"${dup.existingRef}\" with the same supplier, date, total, and line count already exists. Post anyway?",
                confirmLabel = "Post Anyway",
                isDestructive = true,
                onConfirm = {
                    viewModel.postSupplierReceipt(dup.receipt, dup.lines, allowDuplicateOverride = true)
                },
                onDismiss = { viewModel.dismissDuplicateReceiptPrompt() }
            )
        }

        if (showEquipmentTagScanner) {
            SmartScannerDialog(
                initialMode = ScannerMode.BARCODE,
                targetFieldLabel = "Equipment Tag QR / Invoice # / Job #",
                onResultConfirmed = { scannedValue, _ ->
                    showEquipmentTagScanner = false
                    val matched = viewModel.openInvoiceFromQrScan(scannedValue)
                    if (matched) {
                        showSettings = false
                        currentTab = PrimaryDestination.INVOICES
                    }
                },
                onDismiss = { showEquipmentTagScanner = false }
            )
        }
    }
}
