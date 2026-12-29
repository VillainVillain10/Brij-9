package com.geotagstudio.app

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

private enum class MoreTab(val label: String) {
    TEXT("Edit Text"),
    STYLE("Style & Map"),
    PRESETS("Presets & EXIF")
}

@Composable
fun EditorScreen(
    sourceUri: Uri,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val defaultLogoBitmap = remember {
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_stamp_logo)
    }
    val googleMapLogoBitmap = remember {
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_map_google_logo)
    }

    var fullBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var previewBaseBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var renderedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var miniMapBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var customLogoBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val activeLogoBitmap = customLogoBitmap ?: defaultLogoBitmap

    var data by remember(sourceUri) { mutableStateOf(PresetsStore.loadPreferredStampBase(context)) }
    var counterDailyReset by remember { mutableStateOf(PresetsStore.loadCounter(context).dailyReset) }
    var presets by remember { mutableStateOf(PresetsStore.loadPresets(context)) }
    var showMoreSettings by remember { mutableStateOf(false) }
    var showFullPreview by remember { mutableStateOf(false) }
    var activeMoreTab by remember { mutableStateOf(MoreTab.TEXT) }

    var isLoadingImage by remember(sourceUri) { mutableStateOf(true) }
    var isFetchingGeo by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var showMapPicker by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    var showGoogleKeyDialog by remember { mutableStateOf(false) }
    var googleApiKeyInput by remember { mutableStateOf(PresetsStore.loadGoogleMapsApiKey(context)) }
    var hasGoogleApiKey by remember { mutableStateOf(googleApiKeyInput.isNotBlank()) }
    var mapRefreshTick by remember { mutableIntStateOf(0) }

    val logoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = loadOrientedBitmap(context, uri, maxSidePx = 256)
                if (bmp != null) {
                    customLogoBitmap = bmp
                    Toast.makeText(context, "Custom tag icon updated", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    suspend fun populateFromCoordinates(lat: Double, lon: Double, alt: Double?) {
        isFetchingGeo = true
        val autoPlus = PlusCodeUtil.encode(lat, lon)
        data = data.copy(
            latitude = formatCoord(lat),
            longitude = formatCoord(lon),
            plusCode = autoPlus,
            altitude = alt?.let { String.format(Locale.US, "%.1f", it) } ?: data.altitude
        )
        val geo = reverseGeocode(context, lat, lon)
        val weather = fetchWeatherTelemetry(lat, lon)
        val detectedFlag = detectFlagFromAddress(
            "${geo?.title.orEmpty()} ${geo?.address.orEmpty()}"
        )
        data = data.copy(
            placeTitle = geo?.title ?: data.placeTitle,
            address = geo?.address ?: data.address,
            flagCode = detectedFlag ?: data.flagCode,
            temperature = weather?.temperature?.ifBlank { data.temperature } ?: data.temperature,
            windSpeed = weather?.windSpeed?.ifBlank { data.windSpeed } ?: data.windSpeed,
            humidity = weather?.humidity?.ifBlank { data.humidity } ?: data.humidity,
            pressure = weather?.pressure?.ifBlank { data.pressure } ?: data.pressure
        )
        isFetchingGeo = false
    }

    fun triggerLiveGps() {
        scope.launch {
            isFetchingGeo = true
            val loc = fetchCurrentLocation(context)
            val sensor = readDeviceCompassAndMagnetic(context)
            if (sensor != null) {
                data = data.copy(
                    compassText = sensor.compassText.ifBlank { data.compassText },
                    magneticField = sensor.magneticField.ifBlank { data.magneticField }
                )
            }
            if (loc != null) {
                val now = System.currentTimeMillis()
                data = data.copy(
                    timestampMillis = now,
                    dateTimeText = formatClassicDate(now, data.includeDayOfWeek)
                )
                populateFromCoordinates(
                    loc.latitude,
                    loc.longitude,
                    if (loc.hasAltitude()) loc.altitude else null
                )
            } else {
                isFetchingGeo = false
                Toast.makeText(
                    context,
                    "GPS unavailable. Fill tags manually or pick on map.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) triggerLiveGps()
    }

    LaunchedEffect(sourceUri) {
        isLoadingImage = true
        val decoded = loadOrientedBitmap(context, sourceUri, maxSidePx = 2560)
        fullBitmap = decoded
        previewBaseBitmap = decoded?.let { bmp ->
            val maxPreview = 1440f
            val longestSide = maxOf(bmp.width, bmp.height).toFloat()
            if (longestSide > maxPreview) {
                val ratio = maxPreview / longestSide
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * ratio).roundToInt().coerceAtLeast(1),
                    (bmp.height * ratio).roundToInt().coerceAtLeast(1),
                    true
                )
            } else {
                bmp
            }
        }
        val exif = readPhotoExif(context, sourceUri)
        val ts = exif.timestampMillis ?: System.currentTimeMillis()
        val initialPlus = if (exif.latitude != null && exif.longitude != null) {
            PlusCodeUtil.encode(exif.latitude, exif.longitude)
        } else {
            ""
        }
        data = data.copy(
            timestampMillis = ts,
            dateTimeText = formatClassicDate(ts, data.includeDayOfWeek),
            latitude = exif.latitude?.let { formatCoord(it) } ?: "",
            longitude = exif.longitude?.let { formatCoord(it) } ?: "",
            plusCode = initialPlus,
            altitude = exif.altitude?.let { String.format(Locale.US, "%.1f", it) } ?: ""
        )
        isLoadingImage = false

        val sensor = readDeviceCompassAndMagnetic(context)
        if (sensor != null) {
            data = data.copy(
                compassText = sensor.compassText,
                magneticField = sensor.magneticField
            )
        }

        if (exif.latitude != null && exif.longitude != null) {
            populateFromCoordinates(exif.latitude, exif.longitude, exif.altitude)
        } else if (hasLocationPermission(context)) {
            triggerLiveGps()
        }
    }

    val parsedLat = data.parsedLatitude()
    val parsedLon = data.parsedLongitude()
    val parsedBearing = parseCompassDegrees(data.compassText)
    LaunchedEffect(parsedLat, parsedLon, data.showMiniMap, data.mapTileType, data.mapZoom, data.showMapCompassCone, data.showGoogleMapLogo, parsedBearing, mapRefreshTick) {
        if (!data.showMiniMap || parsedLat == null || parsedLon == null) {
            miniMapBitmap = null
            return@LaunchedEffect
        }
        delay(300)
        miniMapBitmap = fetchMiniMapBitmap(
            context = context,
            latitude = parsedLat,
            longitude = parsedLon,
            tileType = data.mapTileType,
            zoom = data.mapZoom,
            showCompassCone = data.showMapCompassCone,
            compassDegrees = parsedBearing,
            showGoogleLogo = data.showGoogleMapLogo
        )
    }

    LaunchedEffect(previewBaseBitmap, data, miniMapBitmap, activeLogoBitmap) {
        val base = previewBaseBitmap ?: return@LaunchedEffect
        delay(90)
        val updated = withContext(Dispatchers.Default) {
            renderStampedBitmap(base, data, miniMapBitmap, activeLogoBitmap, if (hasGoogleApiKey && data.mapTileType == MapTileType.HYBRID) null else googleMapLogoBitmap)
        }
        renderedPreview = updated
    }

    fun openDateTimePicker() {
        val cal = Calendar.getInstance().apply { timeInMillis = data.timestampMillis }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                cal.set(year, month, day)
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        cal.set(Calendar.HOUR_OF_DAY, hour)
                        cal.set(Calendar.MINUTE, minute)
                        cal.set(Calendar.SECOND, 0)
                        val newMillis = cal.timeInMillis
                        data = data.copy(
                            timestampMillis = newMillis,
                            dateTimeText = formatClassicDate(newMillis, data.includeDayOfWeek)
                        )
                    },
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    false
                ).show()
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    if (showMapPicker) {
        MapPickerDialog(
            initialLatitude = parsedLat ?: 13.0827,
            initialLongitude = parsedLon ?: 80.2707,
            onLocationPicked = { lat, lon, zoom ->
                showMapPicker = false
                data = data.copy(mapZoom = zoom)
                scope.launch { populateFromCoordinates(lat, lon, null) }
            },
            onDismiss = { showMapPicker = false }
        )
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text("Save Location Preset") },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it },
                    label = { Text("Preset Name (e.g. Office Gate, Site A)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val preset = data.toPreset(newPresetName)
                        presets = PresetsStore.addPreset(context, preset)
                        newPresetName = ""
                        showSavePresetDialog = false
                        Toast.makeText(context, "Preset '${preset.name}' saved!", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Save Preset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showGoogleKeyDialog) {
        AlertDialog(
            onDismissRequest = { showGoogleKeyDialog = false },
            title = { Text("Google Maps Static API Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Optional: Paste a Google Maps Static API key to load official Google Hybrid satellite imagery on the Hybrid Satellite layer. Leave blank to use free Hybrid Satellite tiles with the Google logo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1)
                    )
                    OutlinedTextField(
                        value = googleApiKeyInput,
                        onValueChange = { googleApiKeyInput = it },
                        label = { Text("AIzaSy...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        PresetsStore.saveGoogleMapsApiKey(context, googleApiKeyInput)
                        hasGoogleApiKey = googleApiKeyInput.trim().isNotEmpty()
                        showGoogleKeyDialog = false
                        mapRefreshTick++
                        Toast.makeText(
                            context,
                            if (hasGoogleApiKey) "Google Maps API key saved!" else "Google Maps API key cleared",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                ) {
                    Text("Save Key")
                }
            },
            dismissButton = {
                TextButton(onClick = { showGoogleKeyDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showFullPreview && renderedPreview != null) {
        var zoomScale by remember { mutableFloatStateOf(1f) }
        var panOffset by remember { mutableStateOf(Offset.Zero) }

        Dialog(
            onDismissRequest = { showFullPreview = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF050811))
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Image(
                    bitmap = renderedPreview!!.asImageBitmap(),
                    contentDescription = "Full Screen Preview",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 56.dp, horizontal = 8.dp)
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                zoomScale = newScale
                                panOffset = if (newScale > 1.02f) {
                                    panOffset + pan
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                        .graphicsLayer(
                            scaleX = zoomScale,
                            scaleY = zoomScale,
                            translationX = panOffset.x,
                            translationY = panOffset.y
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (zoomScale > 1.05f) "Zoom ${(zoomScale * 100).roundToInt()}%  •  Pinch or Drag" else "Full Preview  •  Pinch to Zoom",
                        color = Color(0xFFCBD5E1),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (zoomScale > 1.05f) {
                            OutlinedButton(onClick = {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                            }) {
                                Text("Reset", color = Color.White)
                            }
                        }
                        IconButton(onClick = { showFullPreview = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }
            }
        }
    }

    fun selectStampStyle(style: StampStyle) {
        data = when (style) {
            StampStyle.CLASSIC_CLEAN -> data.copy(
                stampStyle = style,
                showCountryFlag = true,
                showPlusCode = false,
                includeDayOfWeek = true,
                dateTimeText = formatClassicDate(data.timestampMillis, true)
            )
            StampStyle.CLASSIC_GPS -> data.copy(
                stampStyle = style,
                showPlusCode = true,
                includeDayOfWeek = false,
                dateTimeText = formatClassicDate(data.timestampMillis, false)
            )
            else -> data.copy(stampStyle = style)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1120))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = "GeoTag Studio Editor",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            if (isFetchingGeo) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(end = 12.dp).size(20.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFF14B8A6)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Crisp Bounded Live Stamped Preview (tap for Full-Screen Pinch-to-Zoom)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0F172A))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(16.dp))
                    .clickable(enabled = renderedPreview != null) { showFullPreview = true },
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoadingImage || (previewBaseBitmap != null && renderedPreview == null) ->
                        CircularProgressIndicator(color = Color(0xFF14B8A6))
                    renderedPreview != null -> {
                        Image(
                            bitmap = renderedPreview!!.asImageBitmap(),
                            contentDescription = "Stamped Preview",
                            modifier = Modifier.fillMaxSize().padding(4.dp),
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.High
                        )
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0xCC0B1120),
                            border = BorderStroke(1.dp, Color(0xFF334155)),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ZoomIn,
                                    contentDescription = "Zoom Preview",
                                    tint = Color(0xFF5EEAD4),
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    "Full View",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    else -> Text("Unable to decode image", color = Color.White)
                }
            }

            // =========================================================================
            // PRIORITY 1: LIVE LOCATION + PICK MAP (Big, High-Contrast Side-by-Side)
            // =========================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (hasLocationPermission(context)) {
                            triggerLiveGps()
                        } else {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF14B8A6),
                        contentColor = Color(0xFF042F2E)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.MyLocation, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Live Location", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { showMapPicker = true },
                    border = BorderStroke(1.5.dp, Color(0xFF14B8A6)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.Map, null, tint = Color(0xFF5EEAD4), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Pick Map", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }

            // =========================================================================
            // PRIORITY 2: DATE & TIME CHANGE (1-Tap Prominent Card)
            // =========================================================================
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF1E293B),
                border = BorderStroke(1.dp, Color(0xFF334155)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openDateTimePicker() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF134E4A),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = Color(0xFF5EEAD4),
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Date & Time",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF94A3B8)
                        )
                        Text(
                            text = data.dateTimeText.ifBlank { "Tap to set date & time" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF0F766E)
                    ) {
                        Text(
                            "Change",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // =========================================================================
            // PRIORITY 3: SAVED PRESETS (1-Tap Strip + Quick Save Button)
            // =========================================================================
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF1E293B),
                border = BorderStroke(1.dp, Color(0xFF334155)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Bookmark, null, tint = Color(0xFF5EEAD4), modifier = Modifier.size(18.dp))
                            Text("Presets", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = {
                                newPresetName = data.placeTitle.take(28)
                                showSavePresetDialog = true
                            }
                        ) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Save Current", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (presets.isEmpty()) {
                        Text(
                            "No presets yet — tap + Save Current to reuse any location in 1 tap.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            presets.forEach { preset ->
                                val isActivePreset = data.latitude == preset.latitude &&
                                    data.longitude == preset.longitude &&
                                    data.placeTitle == preset.placeTitle
                                FilterChip(
                                    selected = isActivePreset,
                                    onClick = {
                                        data = data.applyPreset(preset)
                                        Toast.makeText(context, "Applied '${preset.name}'", Toast.LENGTH_SHORT).show()
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Bookmark, null, Modifier.size(15.dp))
                                    },
                                    label = { Text(preset.name, fontWeight = FontWeight.Medium) }
                                )
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // PRIORITY 4: CLASSIC FLAG + HYBRID SATELLITE & SATELLITE (Quick Card)
            // =========================================================================
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF1E293B),
                border = BorderStroke(1.dp, Color(0xFF334155)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Stamp Style",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF94A3B8)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PriorityChoiceButton(
                            label = "Classic Flag",
                            selected = data.stampStyle == StampStyle.CLASSIC_CLEAN,
                            onClick = { selectStampStyle(StampStyle.CLASSIC_CLEAN) },
                            modifier = Modifier.weight(1f)
                        )
                        PriorityChoiceButton(
                            label = "Classic Pro",
                            selected = data.stampStyle == StampStyle.CLASSIC_GPS,
                            onClick = { selectStampStyle(StampStyle.CLASSIC_GPS) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(
                        "Mini-Map Layer",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF94A3B8)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PriorityChoiceButton(
                            label = "Hybrid Satellite",
                            selected = data.mapTileType == MapTileType.HYBRID,
                            onClick = { data = data.copy(mapTileType = MapTileType.HYBRID) },
                            modifier = Modifier.weight(1f)
                        )
                        PriorityChoiceButton(
                            label = "Satellite",
                            selected = data.mapTileType == MapTileType.SATELLITE,
                            onClick = { data = data.copy(mapTileType = MapTileType.SATELLITE) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // =========================================================================
            // SECONDARY PRIORITY: COLLAPSIBLE "MORE SETTINGS & TEXT EDIT"
            // =========================================================================
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF0F172A),
                border = BorderStroke(1.dp, if (showMoreSettings) Color(0xFF14B8A6) else Color(0xFF334155)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showMoreSettings = !showMoreSettings }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = Color(0xFF5EEAD4),
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "More Settings & Text Edit",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Address, Notes, Flag, Sliders, Weather, EXIF",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                    Icon(
                        imageVector = if (showMoreSettings) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (showMoreSettings) "Collapse" else "Expand",
                        tint = Color(0xFF94A3B8)
                    )
                }
            }

            if (showMoreSettings) {
                // Secondary Sub-Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MoreTab.entries.forEach { tab ->
                        FilterChip(
                            selected = activeMoreTab == tab,
                            onClick = { activeMoreTab = tab },
                            label = {
                                Text(
                                    tab.label,
                                    fontWeight = if (activeMoreTab == tab) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }

                when (activeMoreTab) {
                    MoreTab.TEXT -> {
                        // Quick Fetch Weather & Sensors
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                enabled = parsedLat != null && parsedLon != null,
                                onClick = {
                                    scope.launch {
                                        isFetchingGeo = true
                                        val w = fetchWeatherTelemetry(parsedLat!!, parsedLon!!)
                                        isFetchingGeo = false
                                        if (w != null) {
                                            data = data.copy(
                                                temperature = w.temperature.ifBlank { data.temperature },
                                                windSpeed = w.windSpeed.ifBlank { data.windSpeed },
                                                humidity = w.humidity.ifBlank { data.humidity },
                                                pressure = w.pressure.ifBlank { data.pressure }
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Cloud, null, Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Fetch Weather")
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val sensor = readDeviceCompassAndMagnetic(context)
                                        if (sensor != null) {
                                            data = data.copy(
                                                compassText = sensor.compassText.ifBlank { data.compassText },
                                                magneticField = sensor.magneticField.ifBlank { data.magneticField }
                                            )
                                        } else {
                                            Toast.makeText(context, "Compass/magnetometer not found", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Explore, null, Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Read Sensors")
                            }
                        }

                        OutlinedTextField(
                            value = data.placeTitle,
                            onValueChange = { data = data.copy(placeTitle = it) },
                            label = { Text("City / Place Title") },
                            placeholder = { Text("Chennai, Tamil Nadu, India") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = data.address,
                            onValueChange = { data = data.copy(address = it) },
                            label = { Text("Full Address") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = data.latitude,
                                onValueChange = { newLat ->
                                    val next = data.copy(latitude = newLat)
                                    val pLat = next.parsedLatitude()
                                    val pLon = next.parsedLongitude()
                                    data = if (pLat != null && pLon != null) {
                                        next.copy(plusCode = PlusCodeUtil.encode(pLat, pLon))
                                    } else next
                                },
                                label = { Text("Latitude") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = data.longitude,
                                onValueChange = { newLon ->
                                    val next = data.copy(longitude = newLon)
                                    val pLat = next.parsedLatitude()
                                    val pLon = next.parsedLongitude()
                                    data = if (pLat != null && pLon != null) {
                                        next.copy(plusCode = PlusCodeUtil.encode(pLat, pLon))
                                    } else next
                                },
                                label = { Text("Longitude") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = data.noteLine1,
                                onValueChange = { data = data.copy(noteLine1 = it) },
                                label = { Text("Note Line 1") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = data.noteLine2,
                                onValueChange = { data = data.copy(noteLine2 = it) },
                                label = { Text("Note Line 2 / ID") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        OutlinedTextField(
                            value = data.dateTimeText,
                            onValueChange = { data = data.copy(dateTimeText = it) },
                            label = { Text("Custom Date & Time Text") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = data.plusCode,
                                onValueChange = { data = data.copy(plusCode = it) },
                                label = { Text("Plus Code") },
                                singleLine = true,
                                modifier = Modifier.weight(0.6f)
                            )
                            OutlinedTextField(
                                value = data.altitude,
                                onValueChange = { data = data.copy(altitude = it) },
                                label = { Text("Altitude (m)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(0.4f)
                            )
                        }

                        Text("Show / Hide Tag Elements", style = MaterialTheme.typography.labelLarge, color = Color(0xFF94A3B8))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(selected = data.showTopBadge, onClick = { data = data.copy(showTopBadge = !data.showTopBadge) }, label = { Text("Top Badge") })
                            FilterChip(selected = data.showStampLogo, onClick = { data = data.copy(showStampLogo = !data.showStampLogo) }, label = { Text("Stamp Icon") })
                            FilterChip(selected = data.showMiniMap, onClick = { data = data.copy(showMiniMap = !data.showMiniMap) }, label = { Text("Mini-Map") })
                            FilterChip(selected = data.showAddress, onClick = { data = data.copy(showAddress = !data.showAddress) }, label = { Text("Address") })
                            FilterChip(selected = data.showLatLong, onClick = { data = data.copy(showLatLong = !data.showLatLong) }, label = { Text("Coords") })
                            FilterChip(selected = data.showPlusCode, onClick = { data = data.copy(showPlusCode = !data.showPlusCode) }, label = { Text("Plus Code") })
                            FilterChip(selected = data.showDateTime, onClick = { data = data.copy(showDateTime = !data.showDateTime) }, label = { Text("Date/Time") })
                            FilterChip(
                                selected = data.includeDayOfWeek,
                                onClick = {
                                    val nextDay = !data.includeDayOfWeek
                                    data = data.copy(
                                        includeDayOfWeek = nextDay,
                                        dateTimeText = formatClassicDate(data.timestampMillis, nextDay)
                                    )
                                },
                                label = { Text("Day Name") }
                            )
                            FilterChip(selected = data.showNote, onClick = { data = data.copy(showNote = !data.showNote) }, label = { Text("Notes") })
                            FilterChip(selected = data.showTelemetry, onClick = { data = data.copy(showTelemetry = !data.showTelemetry) }, label = { Text("Weather") })
                            FilterChip(selected = data.showCompassMagnetic, onClick = { data = data.copy(showCompassMagnetic = !data.showCompassMagnetic) }, label = { Text("Compass/µT") })
                        }

                        // Badge & Icon Card
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF1E293B),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (activeLogoBitmap != null) {
                                        Image(
                                            bitmap = activeLogoBitmap.asImageBitmap(),
                                            contentDescription = "Active Tag Icon",
                                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    OutlinedTextField(
                                        value = data.badgeTitle,
                                        onValueChange = { data = data.copy(badgeTitle = it) },
                                        label = { Text("Badge Header Tag") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf("GPS Map Camera", "GeoTag Studio").forEach { preset ->
                                        FilterChip(
                                            selected = data.badgeTitle == preset,
                                            onClick = { data = data.copy(badgeTitle = preset) },
                                            label = { Text(preset) }
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Image, null, Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text("Change Icon")
                                    }
                                    if (customLogoBitmap != null) {
                                        TextButton(onClick = { customLogoBitmap = null }) {
                                            Icon(Icons.Rounded.RestartAlt, null, Modifier.size(16.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("Reset")
                                        }
                                    }
                                }
                            }
                        }

                        Text("Weather & Sensor Tags (Classic Pro)", style = MaterialTheme.typography.labelLarge, color = Color(0xFF94A3B8))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(value = data.temperature, onValueChange = { data = data.copy(temperature = it) }, label = { Text("Temp") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = data.windSpeed, onValueChange = { data = data.copy(windSpeed = it) }, label = { Text("Wind") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(value = data.humidity, onValueChange = { data = data.copy(humidity = it) }, label = { Text("Humidity") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = data.pressure, onValueChange = { data = data.copy(pressure = it) }, label = { Text("Pressure") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(value = data.compassText, onValueChange = { data = data.copy(compassText = it) }, label = { Text("Compass") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = data.magneticField, onValueChange = { data = data.copy(magneticField = it) }, label = { Text("Magnetic") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }

                    MoreTab.STYLE -> {
                        Text("All Stamp Templates", style = MaterialTheme.typography.labelLarge, color = Color(0xFF94A3B8))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StampStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = data.stampStyle == style,
                                    onClick = { selectStampStyle(style) },
                                    label = { Text(style.label) }
                                )
                            }
                        }

                        Text("Map Layers & Overlays", style = MaterialTheme.typography.labelLarge, color = Color(0xFF94A3B8))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MapTileType.entries.forEach { mapType ->
                                FilterChip(
                                    selected = data.mapTileType == mapType,
                                    onClick = { data = data.copy(mapTileType = mapType) },
                                    label = { Text(mapType.label) }
                                )
                            }
                            FilterChip(
                                selected = data.showGoogleMapLogo,
                                onClick = { data = data.copy(showGoogleMapLogo = !data.showGoogleMapLogo) },
                                label = { Text("Google Logo") }
                            )
                            FilterChip(
                                selected = data.showMapCompassCone,
                                onClick = { data = data.copy(showMapCompassCone = !data.showMapCompassCone) },
                                label = { Text("Blue Beam") }
                            )
                            FilterChip(
                                selected = hasGoogleApiKey,
                                onClick = {
                                    googleApiKeyInput = PresetsStore.loadGoogleMapsApiKey(context)
                                    showGoogleKeyDialog = true
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Key,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(if (hasGoogleApiKey) "API Key Active" else "API Key") }
                            )
                        }

                        Text("Stamp Position & Coordinate Format", style = MaterialTheme.typography.labelLarge, color = Color(0xFF94A3B8))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StampPosition.entries.forEach { pos ->
                                FilterChip(
                                    selected = data.stampPosition == pos,
                                    onClick = { data = data.copy(stampPosition = pos) },
                                    label = { Text("${pos.label} Card") }
                                )
                            }
                            CoordinateFormat.entries.forEach { fmt ->
                                FilterChip(
                                    selected = data.coordinateFormat == fmt,
                                    onClick = { data = data.copy(coordinateFormat = fmt) },
                                    label = { Text(fmt.label) }
                                )
                            }
                        }

                        Text("Country Flag Icon", style = MaterialTheme.typography.labelLarge, color = Color(0xFF94A3B8))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FlagCode.entries.forEach { flag ->
                                FilterChip(
                                    selected = data.flagCode == flag && (flag == FlagCode.NONE || data.showCountryFlag),
                                    onClick = {
                                        data = data.copy(
                                            flagCode = flag,
                                            showCountryFlag = flag != FlagCode.NONE
                                        )
                                    },
                                    label = { Text(flag.label) }
                                )
                            }
                        }

                        // Sliders Card
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF1E293B),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Text Size: ${(data.textScale * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFCBD5E1)
                                )
                                Slider(
                                    value = data.textScale,
                                    onValueChange = { data = data.copy(textScale = it) },
                                    valueRange = 0.75f..1.35f
                                )

                                Text(
                                    "Mini-Map Zoom: ${data.mapZoom}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFCBD5E1)
                                )
                                Slider(
                                    value = data.mapZoom.toFloat(),
                                    onValueChange = { data = data.copy(mapZoom = it.roundToInt().coerceIn(13, 18)) },
                                    valueRange = 13f..18f,
                                    steps = 4
                                )

                                Text(
                                    "Card Opacity: ${(data.cardOpacity * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFCBD5E1)
                                )
                                Slider(
                                    value = data.cardOpacity,
                                    onValueChange = { data = data.copy(cardOpacity = it) },
                                    valueRange = 0.35f..0.95f
                                )
                            }
                        }
                    }

                    MoreTab.PRESETS -> {
                        // Manage Saved Location Profiles
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF1E293B),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Manage Saved Presets", color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Button(onClick = {
                                        newPresetName = data.placeTitle.take(28)
                                        showSavePresetDialog = true
                                    }) {
                                        Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("Save Current")
                                    }
                                }

                                if (presets.isEmpty()) {
                                    Text(
                                        "Save your frequently used places (address, coordinates, flag, note) to apply them in 1 tap.",
                                        color = Color(0xFF94A3B8),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                } else {
                                    presets.forEach { preset ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = Color(0xFF0F172A),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(Icons.Rounded.Bookmark, null, tint = Color(0xFF5EEAD4), modifier = Modifier.size(18.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(preset.name, color = Color.White, fontWeight = FontWeight.Medium)
                                                    Text(
                                                        preset.address.ifBlank { "${preset.latitude}, ${preset.longitude}" },
                                                        color = Color(0xFF94A3B8),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 1
                                                    )
                                                }
                                                OutlinedButton(onClick = {
                                                    data = data.applyPreset(preset)
                                                    Toast.makeText(context, "Applied '${preset.name}'", Toast.LENGTH_SHORT).show()
                                                }) {
                                                    Text("Apply")
                                                }
                                                IconButton(onClick = {
                                                    presets = PresetsStore.deletePreset(context, preset.id)
                                                }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = Color(0xFFF87171))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Auto-Increment Counter Card
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF1E293B),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Auto-Increment Counter Tag", color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Appends sequential number (e.g. ${data.counterPrefix}${String.format(Locale.US, "%02d", data.counterNumber)}) on save",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF94A3B8)
                                        )
                                    }
                                    Switch(
                                        checked = data.counterEnabled,
                                        onCheckedChange = { enabled ->
                                            data = data.copy(counterEnabled = enabled)
                                            PresetsStore.saveCounter(
                                                context,
                                                CounterConfig(enabled, data.counterPrefix, data.counterNumber, counterDailyReset)
                                            )
                                        }
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedTextField(
                                        value = data.counterPrefix,
                                        onValueChange = { pfx ->
                                            data = data.copy(counterPrefix = pfx)
                                            PresetsStore.saveCounter(
                                                context,
                                                CounterConfig(data.counterEnabled, pfx, data.counterNumber, counterDailyReset)
                                            )
                                        },
                                        label = { Text("Prefix") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.3f)
                                    )
                                    OutlinedTextField(
                                        value = data.counterNumber.toString(),
                                        onValueChange = { raw ->
                                            val parsed = raw.filter { it.isDigit() }.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                            data = data.copy(counterNumber = parsed)
                                            PresetsStore.saveCounter(
                                                context,
                                                CounterConfig(data.counterEnabled, data.counterPrefix, parsed, counterDailyReset)
                                            )
                                        },
                                        label = { Text("Next #") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(0.7f)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Switch(
                                            checked = counterDailyReset,
                                            onCheckedChange = { daily ->
                                                counterDailyReset = daily
                                                PresetsStore.saveCounter(
                                                    context,
                                                    CounterConfig(data.counterEnabled, data.counterPrefix, data.counterNumber, daily)
                                                )
                                            }
                                        )
                                        Text("Auto-reset daily", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodySmall)
                                    }
                                    OutlinedButton(onClick = {
                                        data = data.copy(counterNumber = 1)
                                        PresetsStore.saveCounter(
                                            context,
                                            CounterConfig(data.counterEnabled, data.counterPrefix, 1, counterDailyReset)
                                        )
                                    }) {
                                        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(16.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("Reset #01")
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF1E293B),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Embed Hidden EXIF Metadata", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text("Writes GPS, altitude & timestamp into saved JPEG", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
                                }
                                Switch(checked = data.writeExif, onCheckedChange = { data = data.copy(writeExif = it) })
                            }
                        }
                    }
                }
            }

            // Post-Save Actions Card (WhatsApp + Map Link, General Share)
            if (savedUri != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF064E3B),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF6EE7B7))
                            Text(
                                "Saved to Pictures/GeoTagStudio",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(onClick = {
                                sharePhotoWithMapLink(
                                    context = context,
                                    photoUri = savedUri!!,
                                    title = data.placeTitle,
                                    address = data.address,
                                    lat = parsedLat,
                                    lon = parsedLon,
                                    dateText = data.dateTimeText,
                                    preferWhatsApp = true
                                )
                            }) {
                                Icon(Icons.Rounded.Send, null, Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("WhatsApp + Map")
                            }
                            OutlinedButton(onClick = {
                                sharePhotoWithMapLink(
                                    context = context,
                                    photoUri = savedUri!!,
                                    title = data.placeTitle,
                                    address = data.address,
                                    lat = parsedLat,
                                    lon = parsedLon,
                                    dateText = data.dateTimeText,
                                    preferWhatsApp = false
                                )
                            }) {
                                Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Share")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
        }

        // Sticky Save Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0F172A))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Button(
                enabled = !isSaving && fullBitmap != null,
                onClick = {
                    val bmp = fullBitmap ?: return@Button
                    scope.launch {
                        isSaving = true
                        PresetsStore.savePreferredDefaults(context, data)
                        val exportData = data.copy(exportMode = ExportMode.STAMP_AND_EXIF)
                        val mapForExport = if (exportData.showMiniMap && parsedLat != null && parsedLon != null) {
                            miniMapBitmap ?: fetchMiniMapBitmap(
                                context = context,
                                latitude = parsedLat,
                                longitude = parsedLon,
                                tileType = data.mapTileType,
                                zoom = data.mapZoom,
                                showCompassCone = data.showMapCompassCone,
                                compassDegrees = parsedBearing,
                                showGoogleLogo = data.showGoogleMapLogo
                            )
                        } else {
                            null
                        }
                        val outBmp = withContext(Dispatchers.Default) {
                            renderStampedBitmap(bmp, exportData, mapForExport, activeLogoBitmap, if (hasGoogleApiKey && exportData.mapTileType == MapTileType.HYBRID) null else googleMapLogoBitmap)
                        }
                        val result = saveStampedJpegWithExif(context, outBmp, exportData)
                        outBmp.recycle()
                        isSaving = false
                        savedUri = result
                        if (result != null) {
                            val nextCfg = PresetsStore.incrementCounterIfEnabled(context)
                            data = data.copy(counterNumber = nextCfg.nextNumber)
                        }
                        val msg = if (result == null) "Save failed" else "Photo saved with stamp & EXIF!"
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("Exporting...")
                } else {
                    Icon(Icons.Rounded.Save, null, Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Save Stamped Photo", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PriorityChoiceButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF134E4A) else Color(0xFF0F172A),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) Color(0xFF14B8A6) else Color(0xFF334155)
        ),
        modifier = modifier
            .height(44.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            Text(
                text = label,
                color = if (selected) Color(0xFF5EEAD4) else Color(0xFFCBD5E1),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
