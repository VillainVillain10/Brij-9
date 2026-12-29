package com.geotagstudio.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

const val OSM_USER_AGENT = "GeoTagStudio/4.0 (com.geotagstudio.app)"

data class ReverseGeocodeResult(
    val title: String,
    val address: String
)

data class ForwardGeocodeResult(
    val latitude: Double,
    val longitude: Double,
    val title: String,
    val address: String
)

data class WeatherTelemetry(
    val temperature: String,
    val windSpeed: String,
    val humidity: String,
    val pressure: String
)

data class SensorSnapshot(
    val compassText: String,
    val magneticField: String
)

fun hasLocationPermission(context: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}

@SuppressLint("MissingPermission")
suspend fun fetchCurrentLocation(context: Context): Location? {
    if (!hasLocationPermission(context)) return null
    val client = LocationServices.getFusedLocationProviderClient(context)
    val fresh = suspendCancellableCoroutine<Location?> { cont ->
        val cts = CancellationTokenSource()
        cont.invokeOnCancellation { cts.cancel() }
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
            .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
            .addOnFailureListener { if (cont.isActive) cont.resume(null) }
    }
    if (fresh != null) return fresh
    return suspendCancellableCoroutine { cont ->
        client.lastLocation
            .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
            .addOnFailureListener { if (cont.isActive) cont.resume(null) }
    }
}

suspend fun reverseGeocode(
    context: Context,
    latitude: Double,
    longitude: Double
): ReverseGeocodeResult? = withContext(Dispatchers.IO) {
    if (!Geocoder.isPresent()) return@withContext null
    val geocoder = Geocoder(context, Locale.getDefault())
    val addressObj = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine<Address?> { cont ->
                geocoder.getFromLocation(latitude, longitude, 1) { list ->
                    if (cont.isActive) cont.resume(list.firstOrNull())
                }
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
        }
    } catch (_: Exception) {
        null
    } ?: return@withContext null

    val fullLine = addressObj.getAddressLine(0).orEmpty().ifBlank {
        listOfNotNull(
            addressObj.featureName,
            addressObj.subLocality,
            addressObj.locality,
            addressObj.adminArea,
            addressObj.postalCode,
            addressObj.countryName
        ).distinct().joinToString(", ")
    }
    val headlineParts = listOfNotNull(
        addressObj.locality ?: addressObj.subLocality,
        addressObj.adminArea,
        addressObj.countryName
    ).distinct().filter { it.isNotBlank() }

    val title = headlineParts.joinToString(", ").ifBlank {
        addressObj.featureName ?: "Pinned Location"
    }

    ReverseGeocodeResult(title = title, address = fullLine)
}

suspend fun forwardGeocode(
    context: Context,
    query: String
): ForwardGeocodeResult? = withContext(Dispatchers.IO) {
    if (query.isBlank() || !Geocoder.isPresent()) return@withContext null
    val geocoder = Geocoder(context, Locale.getDefault())
    val addr = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine<Address?> { cont ->
                geocoder.getFromLocationName(query, 1) { list ->
                    if (cont.isActive) cont.resume(list.firstOrNull())
                }
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocationName(query, 1)?.firstOrNull()
        }
    } catch (_: Exception) {
        null
    } ?: return@withContext null

    val title = listOfNotNull(
        addr.locality ?: addr.subLocality,
        addr.adminArea,
        addr.countryName
    ).distinct().filter { it.isNotBlank() }.joinToString(", ").ifBlank { query.trim() }

    ForwardGeocodeResult(
        latitude = addr.latitude,
        longitude = addr.longitude,
        title = title,
        address = addr.getAddressLine(0).orEmpty().ifBlank { query.trim() }
    )
}

suspend fun fetchWeatherTelemetry(
    latitude: Double,
    longitude: Double
): WeatherTelemetry? = withContext(Dispatchers.IO) {
    val endpoint = String.format(
        Locale.US,
        "https://api.open-meteo.com/v1/forecast?latitude=%.6f&longitude=%.6f&current=temperature_2m,relative_humidity_2m,wind_speed_10m,surface_pressure",
        latitude,
        longitude
    )
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 6000
            setRequestProperty("User-Agent", OSM_USER_AGENT)
        }
        if (conn.responseCode !in 200..299) return@withContext null
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val current = JSONObject(body).optJSONObject("current") ?: return@withContext null

        val temp = current.optDouble("temperature_2m", Double.NaN)
        val humidity = current.optInt("relative_humidity_2m", -1)
        val wind = current.optDouble("wind_speed_10m", Double.NaN)
        val pressure = current.optDouble("surface_pressure", Double.NaN)

        WeatherTelemetry(
            temperature = if (!temp.isNaN()) String.format(Locale.US, "%.2f° C", temp) else "",
            windSpeed = if (!wind.isNaN()) String.format(Locale.US, "%.2f km/h", wind) else "",
            humidity = if (humidity in 0..100) "$humidity%" else "",
            pressure = if (!pressure.isNaN()) "${pressure.roundToInt()} hpa" else ""
        )
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}

suspend fun readDeviceCompassAndMagnetic(context: Context): SensorSnapshot? {
    val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return null
    val accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val mag = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    if (accel == null || mag == null) return null

    return withTimeoutOrNull(2500L) {
        suspendCancellableCoroutine<SensorSnapshot?> { cont ->
            var lastAccel: FloatArray? = null
            var lastMag: FloatArray? = null

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_ACCELEROMETER -> lastAccel = event.values.clone()
                        Sensor.TYPE_MAGNETIC_FIELD -> lastMag = event.values.clone()
                    }
                    val a = lastAccel
                    val m = lastMag
                    if (a != null && m != null) {
                        val r = FloatArray(9)
                        val i = FloatArray(9)
                        val magStrength = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2])
                        val magText = String.format(Locale.US, "%.1f µT", magStrength)
                        val compassText = if (SensorManager.getRotationMatrix(r, i, a, m)) {
                            val orient = FloatArray(3)
                            SensorManager.getOrientation(r, orient)
                            val deg = ((Math.toDegrees(orient[0].toDouble()) + 360.0) % 360.0).roundToInt() % 360
                            "$deg° ${cardinalDirection(deg)}"
                        } else {
                            ""
                        }
                        manager.unregisterListener(this)
                        if (cont.isActive) cont.resume(SensorSnapshot(compassText, magText))
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }

            manager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
            manager.registerListener(listener, mag, SensorManager.SENSOR_DELAY_UI)
            cont.invokeOnCancellation { manager.unregisterListener(listener) }
        }
    }
}

private fun cardinalDirection(deg: Int): String {
    val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val idx = ((deg + 22.5) / 45.0).toInt() % 8
    return dirs[idx]
}

/**
 * Fetches & caches Hybrid Satellite (Satellite + Roads/Labels overlay, with optional Google Maps
 * Static API Hybrid upgrade when an API key is configured), Satellite, or OSM Street tiles, then
 * renders the translucent blue directional compass beam, crisp red teardrop pin, and the
 * reference-style outlined Google map logo at the bottom-left.
 */
suspend fun fetchMiniMapBitmap(
    context: Context,
    latitude: Double,
    longitude: Double,
    tileType: MapTileType,
    zoom: Int = 16,
    widthPx: Int = 300,
    heightPx: Int = 340,
    showCompassCone: Boolean = true,
    compassDegrees: Float? = null,
    showGoogleLogo: Boolean = true
): Bitmap? = withContext(Dispatchers.IO) {
    val safeLat = latitude.coerceIn(-85.0511, 85.0511)
    val safeZoom = zoom.coerceIn(2, 18)

    // Optional: If user configured a Google Maps Static API key and selected Hybrid Satellite,
    // load official 2x Google Hybrid imagery (already includes the Google watermark).
    if (tileType == MapTileType.HYBRID) {
        val apiKey = PresetsStore.loadGoogleMapsApiKey(context)
        if (apiKey.isNotBlank()) {
            val googleBmp = fetchGoogleStaticMapBitmap(
                context = context,
                latitude = safeLat,
                longitude = longitude,
                zoom = safeZoom,
                mapType = "hybrid",
                widthDp = widthPx,
                heightDp = heightPx,
                apiKey = apiKey
            )
            if (googleBmp != null) {
                val mutable = googleBmp.copy(Bitmap.Config.ARGB_8888, true)
                if (mutable !== googleBmp) googleBmp.recycle()
                val canvas = Canvas(mutable)
                val pinScale = (mutable.width / 300f).coerceIn(1.0f, 2.4f)
                val cx = mutable.width / 2f
                val cy = mutable.height / 2f
                if (showCompassCone) {
                    drawCompassBearingCone(canvas, cx, cy, compassDegrees ?: 110f, mutable.width * 0.34f)
                }
                drawTeardropPin(canvas, cx, cy, 1.15f * pinScale)
                return@withContext mutable
            }
        }
    }

    // Free tile-based rendering (Hybrid Satellite / Satellite / OSM Street) — works with zero API keys
    val n = 2.0.pow(safeZoom)
    val latRad = Math.toRadians(safeLat)
    val tileSize = 256

    val exactTileX = (longitude + 180.0) / 360.0 * n
    val exactTileY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n

    val centerPixelX = exactTileX * tileSize
    val centerPixelY = exactTileY * tileSize

    val leftPixel = centerPixelX - widthPx / 2.0
    val topPixel = centerPixelY - heightPx / 2.0

    val minTileX = floor(leftPixel / tileSize).toInt()
    val maxTileX = floor((leftPixel + widthPx) / tileSize).toInt()
    val minTileY = floor(topPixel / tileSize).toInt()
    val maxTileY = floor((topPixel + heightPx) / tileSize).toInt()
    val maxIndex = n.toInt() - 1

    val output = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawColor(Color.parseColor("#1E293B"))

    var loadedAny = false
    for (tx in minTileX..maxTileX) {
        for (ty in minTileY..maxTileY) {
            if (ty !in 0..maxIndex) continue
            val wrappedX = ((tx % n.toInt()) + n.toInt()) % n.toInt()
            val drawX = (tx * tileSize - leftPixel).roundToInt().toFloat()
            val drawY = (ty * tileSize - topPixel).roundToInt().toFloat()

            val baseFolder = if (tileType == MapTileType.STREET) "osm_street" else "esri_sat"
            val baseUrl = if (tileType == MapTileType.STREET) {
                "https://tile.openstreetmap.org/$safeZoom/$wrappedX/$ty.png"
            } else {
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$safeZoom/$ty/$wrappedX"
            }

            val baseTile = loadCachedTileUrl(context, baseFolder, safeZoom, wrappedX, ty, baseUrl)
            if (baseTile != null) {
                canvas.drawBitmap(baseTile, drawX, drawY, null)
                baseTile.recycle()
                loadedAny = true
            }

            if (tileType == MapTileType.HYBRID) {
                val roadsUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/$safeZoom/$ty/$wrappedX"
                val roadsTile = loadCachedTileUrl(context, "esri_roads", safeZoom, wrappedX, ty, roadsUrl)
                if (roadsTile != null) {
                    canvas.drawBitmap(roadsTile, drawX, drawY, null)
                    roadsTile.recycle()
                }
                val labelsUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/$safeZoom/$ty/$wrappedX"
                val labelsTile = loadCachedTileUrl(context, "esri_labels", safeZoom, wrappedX, ty, labelsUrl)
                if (labelsTile != null) {
                    canvas.drawBitmap(labelsTile, drawX, drawY, null)
                    labelsTile.recycle()
                }
            }
        }
    }

    if (!loadedAny) {
        output.recycle()
        return@withContext null
    }

    val cx = widthPx / 2f
    val cy = heightPx / 2f
    if (showCompassCone) {
        drawCompassBearingCone(canvas, cx, cy, compassDegrees ?: 110f, widthPx * 0.36f)
    }
    drawTeardropPin(canvas, cx, cy, 1.15f)

    if (showGoogleLogo) {
        drawReferenceGoogleLogo(context, canvas, widthPx, heightPx)
    } else {
        val attrText = when (tileType) {
            MapTileType.HYBRID -> "Hybrid"
            MapTileType.SATELLITE -> "Satellite"
            MapTileType.STREET -> "© OSM"
        }
        val attrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        canvas.drawText(attrText, 10f, heightPx - 12f, attrPaint)
    }

    output
}

private fun drawReferenceGoogleLogo(
    context: Context,
    canvas: Canvas,
    widthPx: Int,
    heightPx: Int
) {
    val logoBmp = runCatching {
        BitmapFactory.decodeResource(context.resources, R.drawable.ic_map_google_logo)
    }.getOrNull() ?: return

    try {
        val targetW = widthPx * 0.53f
        val targetH = targetW * (logoBmp.height.toFloat() / logoBmp.width.toFloat().coerceAtLeast(1f))
        val marginLeft = widthPx * 0.04f
        val marginBottom = heightPx * 0.03f
        val dst = RectF(
            marginLeft,
            heightPx - marginBottom - targetH,
            marginLeft + targetW,
            heightPx - marginBottom
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(logoBmp, null, dst, paint)
    } finally {
        logoBmp.recycle()
    }
}

private fun fetchGoogleStaticMapBitmap(
    context: Context,
    latitude: Double,
    longitude: Double,
    zoom: Int,
    mapType: String,
    widthDp: Int,
    heightDp: Int,
    apiKey: String
): Bitmap? {
    val latKey = String.format(Locale.US, "%.5f", latitude)
    val lonKey = String.format(Locale.US, "%.5f", longitude)
    val keyHash = apiKey.hashCode().toUInt().toString(16)
    val cacheFile = File(context.cacheDir, "map_tiles/gstatic_${mapType}_${zoom}_${latKey}_${lonKey}_$keyHash.png")
    if (cacheFile.exists() && cacheFile.length() > 1024L) {
        BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { return it }
    }

    val safeW = widthDp.coerceIn(160, 640)
    val safeH = heightDp.coerceIn(160, 640)
    val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
    val urlStr = String.format(
        Locale.US,
        "https://maps.googleapis.com/maps/api/staticmap?center=%.6f,%.6f&zoom=%d&size=%dx%d&scale=2&maptype=%s&format=png&key=%s",
        latitude,
        longitude,
        zoom,
        safeW,
        safeH,
        mapType,
        encodedKey
    )

    var conn: HttpURLConnection? = null
    return try {
        conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("User-Agent", OSM_USER_AGENT)
        }
        if (conn.responseCode !in 200..299) return null
        val bytes = conn.inputStream.use { it.readBytes() }
        if (bytes.size < 512) return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        cacheFile.parentFile?.mkdirs()
        cacheFile.writeBytes(bytes)
        bmp
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}

private fun drawCompassBearingCone(
    canvas: Canvas,
    cx: Float,
    cy: Float,
    bearingDegrees: Float,
    radius: Float
) {
    val sweepAngle = 56f
    // Compass 0° = North (-90° in Android Canvas where 0° is East/right)
    val centerCanvasAngle = bearingDegrees - 90f
    val startAngle = centerCanvasAngle - sweepAngle / 2f

    val conePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx,
            cy,
            radius,
            intArrayOf(
                Color.argb(195, 45, 118, 245),
                Color.argb(115, 66, 133, 244),
                Color.argb(0, 66, 133, 244)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
    canvas.drawArc(oval, startAngle, sweepAngle, true, conePaint)
}

private fun drawTeardropPin(canvas: Canvas, cx: Float, tipY: Float, scale: Float) {
    val r = 16f * scale
    val headY = tipY - 26f * scale

    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 0, 0, 0)
    }
    canvas.drawOval(
        RectF(cx - 10f * scale, tipY - 3f * scale, cx + 10f * scale, tipY + 5f * scale),
        shadowPaint
    )

    val path = Path().apply {
        moveTo(cx, tipY)
        cubicTo(cx - r * 1.1f, headY + r * 0.9f, cx - r, headY - r * 0.5f, cx, headY - r)
        cubicTo(cx + r, headY - r * 0.5f, cx + r * 1.1f, headY + r * 0.9f, cx, tipY)
        close()
    }
    val pinFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EA4335")
    }
    val pinStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * scale
        color = Color.parseColor("#B31412")
    }
    canvas.drawPath(path, pinFill)
    canvas.drawPath(path, pinStroke)

    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7A1212")
    }
    canvas.drawCircle(cx, headY - 2f * scale, 5.5f * scale, dotPaint)
}

private fun loadCachedTileUrl(
    context: Context,
    folder: String,
    z: Int,
    x: Int,
    y: Int,
    urlStr: String
): Bitmap? {
    val cacheFile = File(context.cacheDir, "map_tiles/$folder/$z/$x/$y.tile")
    if (cacheFile.exists() && cacheFile.length() > 0) {
        return BitmapFactory.decodeFile(cacheFile.absolutePath)
    }
    var conn: HttpURLConnection? = null
    return try {
        conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5500
            readTimeout = 5500
            setRequestProperty("User-Agent", OSM_USER_AGENT)
        }
        if (conn.responseCode !in 200..299) return null
        val bytes = conn.inputStream.use { it.readBytes() }
        if (bytes.isEmpty()) return null
        cacheFile.parentFile?.mkdirs()
        cacheFile.writeBytes(bytes)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}
