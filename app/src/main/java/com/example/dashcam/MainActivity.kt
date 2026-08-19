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

    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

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
                    DashcamScreen(
                        onStartRecording = { startRecording() },
                        onStopRecording = { stopRecording() },
                        onVideoCaptureReady = { capture -> videoCapture = capture }
                    )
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

    private fun startRecording() {
        val capture = videoCapture ?: run {
            Toast.makeText(this, "Camera not ready yet", Toast.LENGTH_SHORT).show()
            return
        }

        val timestamp = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US).format(System.currentTimeMillis())
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "DASHCAM_$timestamp")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Dashcam")
            }
        }

        val mediaStoreOutputOptions = MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(contentValues).build()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            activeRecording = capture.output
                .prepareRecording(this, mediaStoreOutputOptions)
                .withAudioEnabled()
                .start(ContextCompat.getMainExecutor(this)) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> {
                            Toast.makeText(this, "Recording Started", Toast.LENGTH_SHORT).show()
                        }
                        is VideoRecordEvent.Finalize -> {
                            if (!event.hasError()) {
                                Toast.makeText(this, "Saved to Movies/Dashcam!", Toast.LENGTH_LONG).show()
                            } else {
                                activeRecording?.close()
                                activeRecording = null
                                Toast.makeText(this, "Error: ${event.error}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
        }
    }

    private fun stopRecording() {
        activeRecording?.stop()
        activeRecording = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashcamScreen(
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onVideoCaptureReady: (VideoCapture<Recorder>) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // State Management
    var isSwapped by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    // Settings State
    var selectedResolution by remember { mutableStateOf("1080P P30") }
    var evSetting by remember { mutableStateOf("0.0") }
    var selectedCodec by remember { mutableStateOf("H.265 / HEVC") }
    var storageQuotaGb by remember { mutableStateOf("20 GB") }
    var saveFolder by remember { mutableStateOf("Internal Storage / Movies / Dashcam") }

    // Timers
    var secondsElapsed by remember { mutableIntStateOf(0) }
    var currentDateStr by remember { mutableStateOf("") }
    var currentTimeStr by remember { mutableStateOf("") }

    val mainPreviewView = remember { PreviewView(context) }
    val pipPreviewView = remember { PreviewView(context) }

    // Bind Camera lifecycle dynamically when swapping or starting
    LaunchedEffect(isSwapped) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val primarySelector = if (!isSwapped) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            val secondarySelector = if (!isSwapped) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

            val mainPreview = Preview.Builder().build().also {
                it.setSurfaceProvider(mainPreviewView.surfaceProvider)
            }
            val pipPreview = Preview.Builder().build().also {
                it.setSurfaceProvider(pipPreviewView.surfaceProvider)
            }

            val recorder = Recorder.Builder().build()
            val videoCapture = VideoCapture.withOutput(recorder)
            onVideoCaptureReady(videoCapture)

            try {
                cameraProvider.unbindAll()

                // Bind Primary Active Lens + Video Recording
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    primarySelector,
                    mainPreview,
                    videoCapture
                )

                // Safe fallback bind for PiP secondary stream
                try {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        secondarySelector,
                        pipPreview
                    )
                } catch (e: Exception) {
                    // Handled gracefully on hardware without concurrent camera support
                }

            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Live Clock
    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            currentDateStr = SimpleDateFormat("yyyy/MM/dd", Locale.US).format(now)
            currentTimeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(now)
            delay(1000L)
        }
    }

    // Recording Counter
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
            factory = { mainPreviewView },
            modifier = Modifier.fillMaxSize()
        )

        // 2. DASHCAM HUD OVERLAYS
        Text(
            text = selectedResolution,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 18.sp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 16.dp, end = 20.dp)
        )

        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 20.dp)
        ) {
            Text(text = "EV", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            Text(text = evSetting, color = Color.White, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "🎤", fontSize = 20.sp)
        }

        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "📡", fontSize = 22.sp)
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "💾", fontSize = 22.sp)
        }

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

        // 3. PIP OVERLAY (Upper Left Box)
        Box(
            modifier = Modifier
                .statusBarsPadding()
                .padding(top = 12.dp, start = 16.dp)
                .width(180.dp)
                .height(115.dp)
                .clip(RoundedCornerShape(6.dp))
                .border(2.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                .background(Color.DarkGray)
                .clickable { isSwapped = !isSwapped }
        ) {
            AndroidView(
                factory = { pipPreviewView },
                modifier = Modifier.fillMaxSize()
            )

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

        // 4. TOP ACTION BAR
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

        // 5. BOTTOM CONTROL BAR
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
                OutlinedButton(
                    onClick = { isSwapped = !isSwapped },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("🔄 Swap View", color = Color.White)
                }

                Button(
                    onClick = {
                        if (isRecording) {
                            onStopRecording()
                            isRecording = false
                            isPaused = false
                        } else {
                            onStartRecording()
                            isRecording = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) Color(0xFFFF3B30) else Color(0xFF34C759)
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(if (isRecording) "■ STOP" else "● REC")
                }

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

        // 6. SETTINGS DIALOG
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

                        Text("Storage Quota: $storageQuotaGb")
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
