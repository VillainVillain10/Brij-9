package com.geotagstudio.app

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.osmdroid.config.Configuration

private sealed interface AppScreen {
    data object Home : AppScreen
    data object Camera : AppScreen
    data class Editor(val uri: Uri) : AppScreen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        Configuration.getInstance().apply {
            load(applicationContext, getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
            userAgentValue = OSM_USER_AGENT
        }

        setContent {
            val colors = darkColorScheme(
                primary = Color(0xFF14B8A6),
                onPrimary = Color(0xFF042F2E),
                background = Color(0xFF0B1120),
                surface = Color(0xFF0F172A),
                onBackground = Color.White,
                onSurface = Color.White
            )
            MaterialTheme(colorScheme = colors) {
                GeoTagApp()
            }
        }
    }
}

@Composable
private fun GeoTagApp() {
    var screen by remember { mutableStateOf<AppScreen>(AppScreen.Home) }
    var pendingPickerMode by remember { mutableStateOf<String?>(null) }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) screen = AppScreen.Editor(uri)
    }

    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) screen = AppScreen.Editor(uri)
    }

    val mediaLocationPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        when (pendingPickerMode) {
            "gallery" -> galleryPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
            "document" -> documentPicker.launch(arrayOf("image/*"))
        }
        pendingPickerMode = null
    }

    fun launchImporter(mode: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pendingPickerMode = mode
            mediaLocationPerm.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
        } else if (mode == "gallery") {
            galleryPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } else {
            documentPicker.launch(arrayOf("image/*"))
        }
    }

    when (val current = screen) {
        AppScreen.Home -> HomeScreen(
            onOpenCamera = { screen = AppScreen.Camera },
            onImportGallery = { launchImporter("gallery") },
            onImportOriginal = { launchImporter("document") }
        )

        AppScreen.Camera -> CameraScreen(
            onPhotoCaptured = { uri -> screen = AppScreen.Editor(uri) },
            onBack = { screen = AppScreen.Home }
        )

        is AppScreen.Editor -> EditorScreen(
            sourceUri = current.uri,
            onBack = { screen = AppScreen.Home }
        )
    }
}

@Composable
private fun HomeScreen(
    onOpenCamera: () -> Unit,
    onImportGallery: () -> Unit,
    onImportOriginal: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1120))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_stamp_logo),
            contentDescription = "GeoTag Studio Icon",
            modifier = Modifier
                .size(92.dp)
                .clip(RoundedCornerShape(22.dp)),
            contentScale = ContentScale.Crop
        )

        Spacer(Modifier.height(20.dp))

        Text(
            text = "GeoTag Studio",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Capture or import photos, customize every Classic GPS stamp tag manually, and write coordinates directly into EXIF metadata.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF94A3B8),
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(32.dp))

        Button(
            onClick = onOpenCamera,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14B8A6))
        ) {
            Icon(Icons.Rounded.CameraAlt, null, Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
            Text("Open Camera", fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(12.dp))

        OutlinedButton(
            onClick = onImportGallery,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
            Text("Import from Gallery")
        }

        Spacer(Modifier.height(6.dp))

        TextButton(onClick = onImportOriginal) {
            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Import Original File (Keep EXIF GPS)")
        }

        Spacer(Modifier.height(28.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            listOf("Satellite/OSM", "Tag Editor", "EXIF Writer").forEach { tag ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1E293B),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFCBD5E1),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                }
            }
        }
    }
}
