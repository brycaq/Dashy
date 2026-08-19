package com.example.dashcam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.concurrent.SingleCameraConfig
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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

class MainActivity : ComponentActivity() {

    private val permissionsToRequest = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO
    )

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (!allGranted) {
            Toast.makeText(this, "Camera and Audio permissions are required.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        if (!hasPermissions()) {
            requestPermissionLauncher.launch(permissionsToRequest)
        }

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

    private fun hasPermissions(): Boolean {
        return permissionsToRequest.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashcamScreen() {
    var isSwapped by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val primaryPreviewView = remember { PreviewView(context) }
    val secondaryPreviewView = remember { PreviewView(context) }

    LaunchedEffect(Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            
            val backPreview = Preview.Builder().build().also {
                it.setSurfaceProvider(primaryPreviewView.surfaceProvider)
            }
            val frontPreview = Preview.Builder().build().also {
                it.setSurfaceProvider(secondaryPreviewView.surfaceProvider)
            }

            val backUseCaseGroup = UseCaseGroup.Builder().addUseCase(backPreview).build()
            val frontUseCaseGroup = UseCaseGroup.Builder().addUseCase(frontPreview).build()

            try {
                cameraProvider.unbindAll()
                if (cameraProvider.isConcurrentCameraModeSupported) {
                    val primaryConfig = SingleCameraConfig(
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        backUseCaseGroup,
                        lifecycleOwner
                    )
                    val secondaryConfig = SingleCameraConfig(
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        frontUseCaseGroup,
                        lifecycleOwner
                    )
                    cameraProvider.bindConcurrentCamera(listOf(primaryConfig, secondaryConfig))
                } else {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        backPreview
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { if (isSwapped) secondaryPreviewView else primaryPreviewView },
            modifier = Modifier.fillMaxSize(),
            update = {}
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Dashcam App",
                color = Color.White,
                fontSize = 20.sp
            )
            Button(
                onClick = { showSettings = true },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2C2C2E))
            ) {
                Text("Settings", color = Color.White)
            }
        }

        Box(
            modifier = Modifier
                .padding(top = 70.dp, start = 16.dp)
                .width(130.dp)
                .height(180.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, Color(0xFF2C2C2E), RoundedCornerShape(12.dp))
                .background(Color.DarkGray)
        ) {
            AndroidView(
                factory = { if (isSwapped) primaryPreviewView else secondaryPreviewView },
                modifier = Modifier.fillMaxSize(),
                update = {}
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(16.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF121212).copy(alpha = 0.85f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { isSwapped = !isSwapped }) {
                    Text("Swap", color = Color.White)
                }

                Button(
                    onClick = {
                        if (isRecording) {
                            isRecording = false
                            isPaused = false
                        } else {
                            isRecording = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) Color(0xFFFF3B30) else Color(0xFF34C759)
                    )
                ) {
                    Text(if (isRecording) "Stop" else "Start")
                }

                if (isRecording) {
                    OutlinedButton(onClick = { isPaused = !isPaused }) {
                        Text(if (isPaused) "Resume" else "Pause", color = Color.White)
                    }
                }
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("Dashcam Settings") },
                text = {
                    Column {
                        Text("Resolution: Full HD (1080p)")
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Codec: H.265 / HEVC")
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Storage Quota: 20 GB (Auto-overwrite)")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSettings = false }) {
                        Text("Close")
                    }
                }
            )
        }
    }
}
