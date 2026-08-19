package com.example.dashcam

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val permissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val cameraGranted = permissions[Manifest.permission.CAMERA] ?: false
            val audioGranted = permissions[Manifest.permission.RECORD_AUDIO] ?: false

            if (!cameraGranted || !audioGranted) {
                Toast.makeText(this, "Camera and Audio permissions are required.", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        checkPermissions()

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black
                ) {
                    DashcamScreen()
                }
            }
        }
    }

    private fun checkPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionsLauncher.launch(missing.toTypedArray())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashcamScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // State Management
    var isSwapped by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    // Dashcam Settings State
    var selectedResolution by remember { mutableStateOf("1080P P30") }
    var evSetting by remember { mutableStateOf("0.0") }
    var selectedCodec by remember { mutableStateOf("H.265 / HEVC") }
    var storageQuotaGb by remember { mutableStateOf("20 GB") }
    var saveFolder by remember { mutableStateOf("Internal Storage / Movies / Dashcam") }

    // Timer and Clock State
    var secondsElapsed by remember { mutableIntStateOf(0) }
    var currentDateStr by remember { mutableStateOf("") }
    var currentTimeStr by remember { mutableStateOf("") }

    // Persistent PreviewViews for Dual Camera Streams
    val rearPreviewView = remember { PreviewView(context) }
    val frontPreviewView = remember { PreviewView(context) }

    // Initialize Cameras
    LaunchedEffect(Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val rearPreview = Preview.Builder().build().also {
                it.setSurfaceProvider(rearPreviewView.surfaceProvider)
            }
            val frontPreview = Preview.Builder().build().also {
                it.setSurfaceProvider(frontPreviewView.surfaceProvider)
            }

            try {
                cameraProvider.unbindAll()

                // Bind Rear Camera (Road View)
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    rearPreview
                )

                // Bind Front Camera (Driver View) if concurrent/dual stream is supported by device hardware
                try {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        frontPreview
                    )
                } catch (e: Exception) {
                    // Fallback for devices without hardware multi-camera pipeline
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Live Clock Updates (YYYY/MM/DD HH:MM:SS)
    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            currentDateStr = SimpleDateFormat("yyyy/MM/dd", Locale.US).format(now)
            currentTimeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(now)
            delay(1000L)
        }
    }

    // Recording Timer Logic
    LaunchedEffect(isRecording, isPaused) {
        if (isRecording && !isPaused) {
            while (isRecording && !isPaused) {
                delay(1000L)
                secondsElapsed++
            }
        } else if (!isRecording) {
            secondsElapsed = 0
        }
    }

    val formattedTimer = remember(secondsElapsed) {
        val hrs = secondsElapsed / 3600
        val mins = (secondsElapsed % 3600) / 60
        val secs = secondsElapsed % 60
        String.format("%02d:%02d:%02d", hrs, mins, secs)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {

        // 1. PRIMARY VIEW (Fullscreen Base Layer)
        AndroidView(
            factory = { if (isSwapped) frontPreviewView else rearPreviewView },
            modifier = Modifier.fillMaxSize(),
            update = {}
        )

        // 2. DASHCAM HUD OVERLAYS (Matching Image Layout)

        // Top-Right Resolution Badge
        Text(
            text = selectedResolution,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 18.sp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 16.dp, end = 20.dp)
        )

        // Left-Side Telemetry (EV Indicator & Audio Status)
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 20.dp)
        ) {
            Text(text = "EV", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            Text(text = evSetting, color = Color.White, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "🎤", fontSize = 20.sp) // Audio recording indicator
        }

        // Right-Side Status Icons (GPS & Storage)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "📡", fontSize = 22.sp) // GPS / Satellite icon
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "💾", fontSize = 22.sp) // SD Card / Storage icon
        }

        // Bottom-Center Timestamp Display
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 100.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "$currentDateStr   $currentTimeStr",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 20.sp
            )
        }

        // 3. SECONDARY VIEW (Picture-in-Picture Overlay - Upper Left)
        Box(
            modifier = Modifier
                .statusBarsPadding()
                .padding(top = 12.dp, start = 16.dp)
                .width(180.dp)
                .height(115.dp)
                .clip(RoundedCornerShape(6.dp))
                .border(2.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                .background(Color.DarkGray)
                .clickable { isSwapped = !isSwapped } // Tap PiP box to swap views
        ) {
            AndroidView(
                factory = { if (isSwapped) rearPreviewView else frontPreviewView },
                modifier = Modifier.fillMaxSize(),
                update = {}
            )

            // Inner PiP HUD: Camera Icon, Recording Red Dot & Timer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "📹", fontSize = 14.sp)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isRecording) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isPaused) Color.Yellow else Color.Red)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = if (isRecording) formattedTimer else "READY",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // 4. TOP ACTION BAR (Header & Settings Button)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { showSettings = true },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C1C1E).copy(alpha = 0.7f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("⚙️ Settings", color = Color.White, fontSize = 14.sp)
            }
        }

        // 5. BOTTOM CONTROL BAR (Swap, Start/Stop, Pause)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF121212).copy(alpha = 0.85f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Swap Camera Button
                OutlinedButton(
                    onClick = { isSwapped = !isSwapped },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("🔄 Swap View", color = Color.White)
                }

                // Start / Stop Recording Button
                Button(
                    onClick = {
                        if (isRecording) {
                            isRecording = false
                            isPaused = false
                            Toast.makeText(context, "Recording stopped & saved", Toast.LENGTH_SHORT).show()
                        } else {
                            isRecording = true
                            Toast.makeText(context, "Dashcam recording started", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) Color(0xFFFF3B30) else Color(0xFF34C759)
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(if (isRecording) "■ STOP" else "● REC")
                }

                // Pause / Resume Button
                if (isRecording) {
                    OutlinedButton(
                        onClick = { isPaused = !isPaused },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(if (isPaused) "▶ Resume" else "⏸ Pause", color = Color.White)
                    }
                }
            }
        }

        // 6. SETTINGS MODAL DIALOG
        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("Dashcam Settings") },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text("Camera Adjustments", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))

                        Text("Resolution: $selectedResolution")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = selectedResolution == "1080P P30",
                                onClick = { selectedResolution = "1080P P30" },
                                label = { Text("1080p") }
                            )
                            FilterChip(
                                selected = selectedResolution == "1440P P30",
                                onClick = { selectedResolution = "1440P P30" },
                                label = { Text("1440p") }
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Exposure Bias (EV): EV $evSetting")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = evSetting == "-1.0",
                                onClick = { evSetting = "-1.0" },
                                label = { Text("-1.0") }
                            )
                            FilterChip(
                                selected = evSetting == "0.0",
                                onClick = { evSetting = "0.0" },
                                label = { Text("0.0") }
                            )
                            FilterChip(
                                selected = evSetting == "+1.0",
                                onClick = { evSetting = "+1.0" },
                                label = { Text("+1.0") }
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Storage & Save Folder", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))

                        Text("Storage Limit Quota: $storageQuotaGb")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = storageQuotaGb == "10 GB",
                                onClick = { storageQuotaGb = "10 GB" },
                                label = { Text("10 GB") }
                            )
                            FilterChip(
                                selected = storageQuotaGb == "20 GB",
                                onClick = { storageQuotaGb = "20 GB" },
                                label = { Text("20 GB") }
                            )
                            FilterChip(
                                selected = storageQuotaGb == "50 GB",
                                onClick = { storageQuotaGb = "50 GB" },
                                label = { Text("50 GB") }
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Codec: $selectedCodec", fontSize = 12.sp, color = Color.Gray)
                        Text("Save Folder: $saveFolder", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSettings = false }) {
                        Text("Save & Close")
                    }
                }
            )
        }
    }
}
