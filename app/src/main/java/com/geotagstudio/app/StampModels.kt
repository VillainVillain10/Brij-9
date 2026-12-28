package com.geotagstudio.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class StampStyle(val label: String) {
    CLASSIC_GPS("Classic GPS"),
    DARK_CARD("Dark Card"),
    LIGHT_CARD("Light Card"),
    MINIMAL_LINE("Minimal")
}

enum class MapTileType(val label: String) {
    SATELLITE("Satellite"),
    STREET("Street")
}

data class GeoStampData(
    val badgeTitle: String = "GeoTag Studio",
    val placeTitle: String = "",
    val address: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val plusCode: String = "",
    val altitude: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
    val dateTimeText: String = formatClassicDate(timestampMillis),
    val noteLine1: String = "",
    val noteLine2: String = "",
    val temperature: String = "",
    val windSpeed: String = "",
    val humidity: String = "",
    val pressure: String = "",
    val compassText: String = "",
    val magneticField: String = "",
    // Tag visibility controls
    val showTopBadge: Boolean = true,
    val showStampLogo: Boolean = true,
    val showMiniMap: Boolean = true,
    val showAddress: Boolean = true,
    val showLatLong: Boolean = true,
    val showPlusCode: Boolean = true,
    val showDateTime: Boolean = true,
    val showNote: Boolean = true,
    val showTelemetry: Boolean = true,
    val showCompassMagnetic: Boolean = true,
    val writeExif: Boolean = true,
    // Appearance & map controls
    val stampStyle: StampStyle = StampStyle.CLASSIC_GPS,
    val mapTileType: MapTileType = MapTileType.SATELLITE,
    val mapZoom: Int = 16,
    val cardOpacity: Float = 0.78f
) {
    fun parsedLatitude(): Double? =
        latitude.trim().toDoubleOrNull()?.takeIf { it in -90.0..90.0 }

    fun parsedLongitude(): Double? =
        longitude.trim().toDoubleOrNull()?.takeIf { it in -180.0..180.0 }

    fun parsedAltitude(): Double? =
        altitude.trim().toDoubleOrNull()

    fun hasValidCoordinates(): Boolean =
        parsedLatitude() != null && parsedLongitude() != null
}

fun formatClassicDate(millis: Long): String {
    val datePart = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US).format(Date(millis))
    val offsetMillis = TimeZone.getDefault().getOffset(millis)
    val sign = if (offsetMillis >= 0) "+" else "-"
    val absMinutes = kotlin.math.abs(offsetMillis) / 60000
    val hrs = absMinutes / 60
    val mins = absMinutes % 60
    val gmtPart = String.format(Locale.US, "GMT %s%02d:%02d", sign, hrs, mins)
    return "$datePart $gmtPart"
}

fun formatExifDate(millis: Long): String {
    val sdf = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
    return sdf.format(Date(millis))
}

fun formatCoord(value: Double): String =
    String.format(Locale.US, "%.6f", value)
