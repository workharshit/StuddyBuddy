package com.studybuddy.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.studybuddy.app.ui.StudyBuddyViewModel
import com.studybuddy.app.ui.theme.AppleCard
import com.studybuddy.app.ui.theme.AppleColors
import com.studybuddy.app.ui.theme.AppleIconBadge
import com.studybuddy.app.ui.theme.AppleSectionHeader
import java.util.concurrent.Executors

@Composable
fun PairingScreen(vm: StudyBuddyViewModel) {
    val ctx = LocalContext.current
    val pairedPcName by vm.pairedPcName.collectAsState()
    val pairingMessage by vm.pairingMessage.collectAsState()
    val pairingBusy by vm.pairingBusy.collectAsState()

    var scannerOpen by remember { mutableStateOf(false) }
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var manualIp by remember { mutableStateOf("192.168.1.") }
    var manualPort by remember { mutableStateOf("8787") }
    var manualCode by remember { mutableStateOf("") }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPerm = granted
        if (granted) scannerOpen = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppleSectionHeader(
            title = "Pair PC",
            subtitle = "X25519 + HKDF key exchange stored inside Android Keystore"
        )

        if (pairedPcName != null) {
            AppleCard(borderColor = AppleColors.Green.copy(alpha = 0.4f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppleIconBadge(Icons.Default.Computer, AppleColors.Green)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Paired with $pairedPcName", style = MaterialTheme.typography.titleMedium)
                        Text("Keys secured in Android Keystore", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { vm.unpair() },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppleColors.Red)
                ) {
                    Text("Unpair Device")
                }
            }
        }

        // QR Code Scanner Card
        AppleCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppleIconBadge(Icons.Default.QrCodeScanner, AppleColors.Blue)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Scan QR Code", style = MaterialTheme.typography.titleMedium)
                    Text("Open PC StudyBuddy → Pair → Generate QR", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(14.dp))

            if (!scannerOpen) {
                Button(
                    onClick = {
                        if (hasCameraPerm) scannerOpen = true
                        else cameraLauncher.launch(Manifest.permission.CAMERA)
                    },
                    enabled = !pairingBusy,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open Camera QR Scanner")
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.5.dp, AppleColors.Blue.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                ) {
                    OfflineQrScanner(
                        onQrScanned = { raw ->
                            scannerOpen = false
                            vm.pairWithQrRaw(raw)
                        }
                    )
                    // Subtle viewfinder frame
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(190.dp)
                            .border(2.dp, AppleColors.Label.copy(alpha = 0.85f), RoundedCornerShape(18.dp))
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { scannerOpen = false },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Close Camera")
                }
            }
        }

        // Manual IP + 6-Digit Code Card
        AppleCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppleIconBadge(Icons.Default.Key, AppleColors.Indigo)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Manual IP + 6-Digit PIN", style = MaterialTheme.typography.titleMedium)
                    Text("Use if camera focus is obstructed", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = manualIp,
                    onValueChange = { manualIp = it },
                    label = { Text("PC LAN IP") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(2f)
                )
                OutlinedTextField(
                    value = manualPort,
                    onValueChange = { manualPort = it },
                    label = { Text("Port") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = manualCode,
                onValueChange = { if (it.length <= 6) manualCode = it.filter(Char::isDigit) },
                label = { Text("6-Digit Code from PC") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { vm.pairManual(manualIp, manualPort, manualCode) },
                enabled = !pairingBusy && manualCode.length == 6,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Pair with PIN")
            }
        }

        pairingMessage?.let { msg ->
            AppleCard(borderColor = AppleColors.Blue.copy(alpha = 0.4f)) {
                Text(msg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * Extracts tight row-packed Y-plane bytes (ignoring camera rowStride padding)
 * so ZXing never receives skewed scanlines.
 */
private fun extractTightYPlane(image: ImageProxy): ByteArray {
    val plane = image.planes[0]
    val width = image.width
    val height = image.height
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val buffer = plane.buffer
    buffer.rewind()

    val out = ByteArray(width * height)
    if (pixelStride == 1 && rowStride == width) {
        buffer.get(out, 0, out.size)
        return out
    }

    val rowBuf = ByteArray(rowStride)
    var outOffset = 0
    for (row in 0 until height) {
        val remaining = buffer.remaining()
        val toRead = minOf(rowStride, remaining)
        buffer.get(rowBuf, 0, toRead)
        if (pixelStride == 1) {
            System.arraycopy(rowBuf, 0, out, outOffset, width)
            outOffset += width
        } else {
            var colOffset = 0
            for (col in 0 until width) {
                out[outOffset++] = rowBuf[colOffset]
                colOffset += pixelStride
            }
        }
    }
    return out
}

@Composable
private fun OfflineQrScanner(onQrScanned: (String) -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.CHARACTER_SET to "UTF-8"
                )
            )
        }
    }
    var delivered by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewCtx ->
            val previewView = PreviewView(viewCtx)
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener({
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }
                @Suppress("DEPRECATION")
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(1280, 720))
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(executor) { image ->
                    if (delivered) {
                        image.close()
                        return@setAnalyzer
                    }
                    try {
                        val yData = extractTightYPlane(image)
                        val source = PlanarYUVLuminanceSource(
                            yData,
                            image.width,
                            image.height,
                            0,
                            0,
                            image.width,
                            image.height,
                            false
                        )
                        val candidates = listOf(
                            BinaryBitmap(HybridBinarizer(source)),
                            BinaryBitmap(GlobalHistogramBinarizer(source)),
                            BinaryBitmap(HybridBinarizer(source.invert()))
                        )
                        for (bitmap in candidates) {
                            val result = runCatching { reader.decodeWithState(bitmap) }.getOrNull()
                            if (result != null && result.text.isNotBlank()) {
                                delivered = true
                                ContextCompat.getMainExecutor(ctx).execute {
                                    onQrScanned(result.text)
                                }
                                break
                            }
                        }
                    } catch (_: Throwable) {
                        // Frame did not decode
                    } finally {
                        reader.reset()
                        image.close()
                    }
                }
                runCatching {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        }
    )
}
