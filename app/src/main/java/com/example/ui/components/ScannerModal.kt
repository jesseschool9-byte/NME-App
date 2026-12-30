package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.NmeMonoFont
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors

enum class ScannerMode(val label: String) {
    BARCODE("Barcode / QR"),
    OCR_NUMBER("OCR Part # / Cost")
}

/**
 * On-device CameraX + ML Kit scanner supporting:
 * - UPC-A, UPC-E, EAN-13, EAN-8, Code 128, QR Code (preserving leading zeroes)
 * - OCR Number mode with targeted crop reticle + editable captured text confirmation
 * - Torch toggle, haptic/audio feedback, CAMERA permission handling, and manual fallback
 */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartScannerDialog(
    initialMode: ScannerMode = ScannerMode.BARCODE,
    targetFieldLabel: String = "Barcode / Part Number",
    onResultConfirmed: (value: String, mode: ScannerMode) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var activeMode by remember { mutableStateOf(initialMode) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var capturedValue by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("Point camera at code or type below") }
    var cameraError by remember { mutableStateOf<String?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            statusText = "Camera permission denied — use manual entry below."
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun playFeedback() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Smart Scanner", style = MaterialTheme.typography.titleLarge) },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("scanner_close_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close scanner")
                        }
                    },
                    actions = {
                        if (hasTorch) {
                            IconButton(
                                onClick = {
                                    torchEnabled = !torchEnabled
                                    boundCamera?.cameraControl?.enableTorch(torchEnabled)
                                },
                                modifier = Modifier.testTag("scanner_torch_button")
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                    contentDescription = if (torchEnabled) "Turn off flashlight" else "Turn on flashlight"
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = ForestGreen,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Mode Switcher
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = activeMode == ScannerMode.BARCODE,
                        onClick = {
                            activeMode = ScannerMode.BARCODE
                            statusText = "Align UPC, EAN, Code 128, or QR in box"
                        },
                        label = { Text("Barcode / QR") },
                        leadingIcon = { Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("scanner_mode_barcode")
                    )
                    FilterChip(
                        selected = activeMode == ScannerMode.OCR_NUMBER,
                        onClick = {
                            activeMode = ScannerMode.OCR_NUMBER
                            statusText = "Center printed Part #, SKU, or Cost inside crop box"
                        },
                        label = { Text("OCR Number") },
                        leadingIcon = { Icon(Icons.Filled.TextFields, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("scanner_mode_ocr")
                    )
                }

                // Live Camera Preview + Crop Reticle Box
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF151A17),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (hasCameraPermission && cameraError == null) {
                            CameraAnalyzerPreview(
                                mode = activeMode,
                                onCameraBound = { cam ->
                                    boundCamera = cam
                                    hasTorch = cam.cameraInfo.hasFlashUnit()
                                },
                                onDetected = { value ->
                                    if (value.isNotBlank() && value != capturedValue) {
                                        capturedValue = value
                                        playFeedback()
                                        if (activeMode == ScannerMode.BARCODE) {
                                            // Immediate open/prefill on barcode match
                                            onResultConfirmed(value, ScannerMode.BARCODE)
                                        } else {
                                            statusText = "Captured text! Edit below if needed, then tap Use Value."
                                        }
                                    }
                                },
                                onCameraError = { msg ->
                                    cameraError = msg
                                    statusText = "Camera unavailable — use manual entry below."
                                }
                            )

                            // Targeted Crop Reticle Overlay
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val boxW = if (activeMode == ScannerMode.OCR_NUMBER) size.width * 0.82f else size.width * 0.74f
                                val boxH = if (activeMode == ScannerMode.OCR_NUMBER) size.height * 0.24f else size.height * 0.42f
                                val left = (size.width - boxW) / 2f
                                val top = (size.height - boxH) / 2f

                                drawRoundRect(
                                    color = Color(0xFFF5EFDF),
                                    topLeft = Offset(left, top),
                                    size = Size(boxW, boxH),
                                    cornerRadius = CornerRadius(14.dp.toPx()),
                                    style = Stroke(width = 3.dp.toPx())
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = null,
                                    tint = Color(0xFFF5EFDF),
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = cameraError ?: "Camera permission is needed for live scanning.",
                                    color = Color(0xFFF5EFDF),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (!hasCameraPermission) {
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                        Text("Grant Camera Permission")
                                    }
                                }
                            }
                        }

                        // Status Overlay Banner
                        Surface(
                            color = Color.Black.copy(alpha = 0.68f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = statusText,
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Editable OCR Result & Manual Fallback Panel (Always Accessible)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (activeMode == ScannerMode.OCR_NUMBER) {
                                "Captured OCR Text / Manual Fallback (Editable)"
                            } else {
                                "Manual Entry Fallback (Leading zeroes preserved)"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = capturedValue,
                            onValueChange = { capturedValue = it },
                            label = { Text(targetFieldLabel) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = NmeMonoFont),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanner_manual_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scanner_cancel_button")
                            ) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = {
                                    if (capturedValue.isNotBlank()) {
                                        onResultConfirmed(capturedValue.trim(), activeMode)
                                    }
                                },
                                enabled = capturedValue.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scanner_use_value_button")
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Use Value")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraAnalyzerPreview(
    mode: ScannerMode,
    onCameraBound: (Camera) -> Unit,
    onDetected: (String) -> Unit,
    onCameraError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }

    val barcodeScanner = remember {
        val opts = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_QR_CODE
            )
            .build()
        BarcodeScanning.getClient(opts)
    }
    val textRecognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    var lastAnalyzeMillis by remember { mutableLongStateOf(0L) }
    val currentModeState = remember { mutableStateOf(mode) }
    currentModeState.value = mode

    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
            barcodeScanner.close()
            textRecognizer.close()
        }
    }

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener({
                try {
                    val provider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val analyzer = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analyzer.setAnalyzer(executor) { imageProxy: ImageProxy ->
                        val now = System.currentTimeMillis()
                        if (now - lastAnalyzeMillis < 450L) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        lastAnalyzeMillis = now
                        val mediaImage = imageProxy.image
                        if (mediaImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = InputImage.fromMediaImage(
                            mediaImage,
                            imageProxy.imageInfo.rotationDegrees
                        )
                        if (currentModeState.value == ScannerMode.BARCODE) {
                            barcodeScanner.process(inputImage)
                                .addOnSuccessListener { barcodes ->
                                    val value = barcodes.firstNotNullOfOrNull { it.rawValue }
                                    if (!value.isNullOrBlank()) {
                                        onDetected(value)
                                    }
                                }
                                .addOnCompleteListener { imageProxy.close() }
                        } else {
                            textRecognizer.process(inputImage)
                                .addOnSuccessListener { visionText ->
                                    // Filter text blocks near the center crop band
                                    val imgH = inputImage.height.coerceAtLeast(1)
                                    val centerTop = (imgH * 0.32f).toInt()
                                    val centerBottom = (imgH * 0.68f).toInt()
                                    val candidate = visionText.textBlocks
                                        .flatMap { it.lines }
                                        .firstOrNull { line ->
                                            val box = line.boundingBox
                                            box != null && box.centerY() in centerTop..centerBottom &&
                                                line.text.any { it.isLetterOrDigit() }
                                        }?.text
                                        ?: visionText.textBlocks.firstOrNull()?.text?.lines()?.firstOrNull()
                                    if (!candidate.isNullOrBlank()) {
                                        onDetected(candidate.trim())
                                    }
                                }
                                .addOnCompleteListener { imageProxy.close() }
                        }
                    }

                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analyzer
                    )
                    onCameraBound(cam)
                } catch (e: Exception) {
                    onCameraError("Camera not available on this device.")
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        },
        modifier = Modifier.fillMaxSize()
    )
}
