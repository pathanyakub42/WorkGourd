package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.example.cloud.LocationTrailPoint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

private const val TILE_SIZE_PX = 256
private const val MIN_ZOOM = 3
private const val MAX_ZOOM = 18
private const val DEFAULT_ZOOM = 16
private const val MAX_LAT = 85.05112878
private const val DISK_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L

/**
 * Lightweight, respectful OpenStreetMap tile loader with in-memory LRU + 7-day disk cache.
 * Zero API key or third-party map SDK required.
 */
private object OsmTileCache {
    private val memoryCache = object : LruCache<String, ImageBitmap>(96) {}
    private val networkGate = Semaphore(4)

    fun getFromMemory(z: Int, x: Int, y: Int): ImageBitmap? =
        synchronized(memoryCache) { memoryCache.get(key(z, x, y)) }

    suspend fun loadTile(context: Context, z: Int, x: Int, y: Int): ImageBitmap? {
        val k = key(z, x, y)
        getFromMemory(z, x, y)?.let { return it }

        return withContext(Dispatchers.IO) {
            val cacheDir = File(context.cacheDir, "osm_tiles/$z/$x")
            val tileFile = File(cacheDir, "$y.png")

            // Try fresh disk cache first
            if (tileFile.exists() && System.currentTimeMillis() - tileFile.lastModified() < DISK_CACHE_TTL_MS) {
                decodeAndCache(k, tileFile.readBytes())?.let { return@withContext it }
            }

            // Fetch from OpenStreetMap with polite concurrency & descriptive User-Agent
            val bytes = networkGate.withPermit {
                fetchTileBytes(z, x, y)
            } ?: run {
                // Fall back to stale cached tile if network is briefly unavailable
                return@withContext if (tileFile.exists()) {
                    decodeAndCache(k, tileFile.readBytes())
                } else {
                    null
                }
            }

            try {
                cacheDir.mkdirs()
                tileFile.writeBytes(bytes)
            } catch (_: Exception) {
                // Non-fatal if cache write fails
            }
            decodeAndCache(k, bytes)
        }
    }

    private fun fetchTileBytes(z: Int, x: Int, y: Int): ByteArray? {
        val urlString = "https://tile.openstreetmap.org/$z/$x/$y.png"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "WorkGuardAdmin/1.0 (Android Device Owner Console)")
                setRequestProperty("Accept", "image/png,image/*;q=0.9,*/*;q=0.5")
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                conn.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeAndCache(k: String, bytes: ByteArray): ImageBitmap? {
        return try {
            val bitmap: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val imageBitmap = bitmap.asImageBitmap()
            synchronized(memoryCache) {
                memoryCache.put(k, imageBitmap)
            }
            imageBitmap
        } catch (_: Exception) {
            null
        }
    }

    private fun key(z: Int, x: Int, y: Int): String = "$z/$x/$y"
}

private fun clampLat(lat: Double): Double = lat.coerceIn(-MAX_LAT, MAX_LAT)

private fun wrapLng(lng: Double): Double {
    var result = lng
    while (result < -180.0) result += 360.0
    while (result > 180.0) result -= 360.0
    return result
}

private fun latLngToWorldPx(lat: Double, lng: Double, zoom: Int, tileSizePx: Float): Pair<Double, Double> {
    val n = 2.0.pow(zoom)
    val clampedLatRad = Math.toRadians(clampLat(lat))
    val x = ((wrapLng(lng) + 180.0) / 360.0) * n * tileSizePx
    val y = ((1.0 - ln(tan(clampedLatRad) + 1.0 / cos(clampedLatRad)) / PI) / 2.0) * n * tileSizePx
    return x to y
}

private fun worldPxToLatLng(worldX: Double, worldY: Double, zoom: Int, tileSizePx: Float): Pair<Double, Double> {
    val n = 2.0.pow(zoom)
    val lng = wrapLng((worldX / (n * tileSizePx)) * 360.0 - 180.0)
    val latRad = atan(sinh(PI * (1.0 - 2.0 * worldY / (n * tileSizePx))))
    val lat = clampLat(Math.toDegrees(latRad))
    return lat to lng
}

private fun metersPerPixel(lat: Double, zoom: Int, tileSizePx: Float): Double {
    val earthCircumference = 40_075_016.686
    return earthCircumference * cos(Math.toRadians(clampLat(lat))) / (2.0.pow(zoom) * tileSizePx)
}

/**
 * Interactive, draggable, pinch-zoomable OpenStreetMap view with live pin & accuracy ring.
 * Pure Jetpack Compose — zero API key, zero billing, zero WebView risk.
 */
@Composable
fun InteractiveOsmMap(
    latitude: Double,
    longitude: Double,
    accuracyMeters: Double?,
    isLive: Boolean,
    deviceLabel: String,
    modifier: Modifier = Modifier,
    routeHistory: List<LocationTrailPoint> = emptyList(),
    showRouteTrail: Boolean = true,
    initialZoom: Int = DEFAULT_ZOOM,
    onExpandClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val cs = MaterialTheme.colorScheme

    // Keep tiles sharp on high-DPI phones (roughly 256dp visual size on mdpi/hdpi, ~288dp scaled)
    val tileDrawSizePx = remember(density) { with(density) { 256.dp.toPx() }.coerceAtLeast(TILE_SIZE_PX.toFloat()) }

    var zoom by remember { mutableIntStateOf(initialZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)) }
    var centerLat by remember { mutableDoubleStateOf(clampLat(latitude)) }
    var centerLng by remember { mutableDoubleStateOf(wrapLng(longitude)) }
    var followDevice by remember { mutableStateOf(true) }
    var pinchAccum by remember { mutableDoubleStateOf(1.0) }

    // Smoothly re-center on new live GPS updates only while follow mode is active
    LaunchedEffect(latitude, longitude, followDevice) {
        if (followDevice) {
            centerLat = clampLat(latitude)
            centerLng = wrapLng(longitude)
        }
    }

    val tileImages = remember { mutableStateMapOf<String, ImageBitmap>() }

    // Subtle pulsing ring animation for live tracking indicator
    val pulseTransition = rememberInfiniteTransition(label = "live_pin_pulse")
    val pulseProgress by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_progress",
    )

    val gridColor = cs.outlineVariant.copy(alpha = 0.45f)
    val pinPrimary = if (isLive) Color(0xFF1565C0) else cs.primary
    val pinRing = if (isLive) Color(0xFF2196F3) else cs.primary

    Surface(
        modifier = modifier.clip(RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFECEAE4),
        border = BorderStroke(1.dp, cs.outlineVariant),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(tileDrawSizePx) {
                    detectTransformGestures(panZoomLock = false) { _, pan, gestureZoom, _ ->
                        if (pan.x != 0f || pan.y != 0f) {
                            followDevice = false
                            val (cx, cy) = latLngToWorldPx(centerLat, centerLng, zoom, tileDrawSizePx)
                            val maxWorldY = (1 shl zoom) * tileDrawSizePx.toDouble()
                            val nextX = cx - pan.x
                            val nextY = (cy - pan.y).coerceIn(0.0, maxWorldY)
                            val (nLat, nLng) = worldPxToLatLng(nextX, nextY, zoom, tileDrawSizePx)
                            centerLat = nLat
                            centerLng = nLng
                        }
                        if (gestureZoom != 1f && gestureZoom.isFinite()) {
                            pinchAccum *= gestureZoom.toDouble()
                            if (pinchAccum >= 1.45 && zoom < MAX_ZOOM) {
                                zoom = (zoom + 1).coerceAtMost(MAX_ZOOM)
                                pinchAccum = 1.0
                            } else if (pinchAccum <= 0.68 && zoom > MIN_ZOOM) {
                                zoom = (zoom - 1).coerceAtLeast(MIN_ZOOM)
                                pinchAccum = 1.0
                            }
                        }
                    }
                },
        ) {
            val widthPx = with(density) { maxWidth.toPx() }
            val heightPx = with(density) { maxHeight.toPx() }
            val maxTileIndex = 1 shl zoom
            val (centerWorldX, centerWorldY) = latLngToWorldPx(centerLat, centerLng, zoom, tileDrawSizePx)
            val topLeftWorldX = centerWorldX - widthPx / 2.0
            val topLeftWorldY = centerWorldY - heightPx / 2.0

            val startTileX = floor(topLeftWorldX / tileDrawSizePx).toInt() - 1
            val endTileX = floor((topLeftWorldX + widthPx) / tileDrawSizePx).toInt() + 1
            val startTileY = floor(topLeftWorldY / tileDrawSizePx).toInt().coerceAtLeast(0)
            val endTileY = floor((topLeftWorldY + heightPx) / tileDrawSizePx).toInt().coerceAtMost(maxTileIndex - 1)

            val visibleTiles = remember(zoom, startTileX, endTileX, startTileY, endTileY) {
                buildList {
                    for (ty in startTileY..endTileY) {
                        for (tx in startTileX..endTileX) {
                            val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
                            add(Triple(tx, wrappedX, ty))
                        }
                    }
                }
            }

            // Load visible OSM tiles asynchronously
            LaunchedEffect(zoom, visibleTiles) {
                visibleTiles.forEach { (_, wrappedX, ty) ->
                    val k = "$zoom/$wrappedX/$ty"
                    if (!tileImages.containsKey(k)) {
                        OsmTileCache.getFromMemory(zoom, wrappedX, ty)?.let {
                            tileImages[k] = it
                        } ?: run {
                            val loaded = OsmTileCache.loadTile(context, zoom, wrappedX, ty)
                            if (loaded != null) {
                                tileImages[k] = loaded
                            }
                        }
                    }
                }
                // Keep composable map bounded so memory stays tiny
                if (tileImages.size > 100) {
                    val keepKeys = visibleTiles.map { (_, wx, ty) -> "$zoom/$wx/$ty" }.toSet()
                    val toDrop = tileImages.keys.filter { it !in keepKeys }
                    toDrop.forEach { tileImages.remove(it) }
                }
            }

            // Subtle placeholder grid before tiles arrive
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = tileDrawSizePx / 2f
                val offsetX = ((-(topLeftWorldX % step) + step) % step).toFloat()
                val offsetY = ((-(topLeftWorldY % step) + step) % step).toFloat()
                var gx = offsetX
                while (gx < size.width) {
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                    gx += step
                }
                var gy = offsetY
                while (gy < size.height) {
                    drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                    gy += step
                }
            }

            // Draw OSM map tiles
            val tileSizeDp = with(density) { tileDrawSizePx.toDp() }
            visibleTiles.forEach { (rawX, wrappedX, ty) ->
                val bmp = tileImages["$zoom/$wrappedX/$ty"]
                if (bmp != null) {
                    val drawX = (rawX * tileDrawSizePx - topLeftWorldX).roundToInt()
                    val drawY = (ty * tileDrawSizePx - topLeftWorldY).roundToInt()
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .offset { IntOffset(drawX, drawY) }
                            .size(tileSizeDp),
                    )
                }
            }

            // Draw live GPS accuracy circle + pulsing pin marker
            val (pinWorldX, pinWorldY) = latLngToWorldPx(latitude, longitude, zoom, tileDrawSizePx)
            val pinScreenX = (pinWorldX - topLeftWorldX).toFloat()
            val pinScreenY = (pinWorldY - topLeftWorldY).toFloat()

            // Handle horizontal wrap-around so pin stays visible near dateline
            val wrappedPinX = run {
                val worldWidth = maxTileIndex * tileDrawSizePx.toFloat()
                var x = pinScreenX
                while (x < -worldWidth / 2f) x += worldWidth
                while (x > worldWidth / 2f) x -= worldWidth
                x
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val worldWidth = maxTileIndex * tileDrawSizePx.toFloat()

                // Draw recent route history polyline + stop dots behind the live marker
                if (showRouteTrail && routeHistory.isNotEmpty()) {
                    val screenPoints = routeHistory.map { pt ->
                        val (wx, wy) = latLngToWorldPx(pt.latitude, pt.longitude, zoom, tileDrawSizePx)
                        var sx = (wx - topLeftWorldX).toFloat()
                        while (sx < -worldWidth / 2f) sx += worldWidth
                        while (sx > worldWidth / 2f) sx -= worldWidth
                        Offset(sx, (wy - topLeftWorldY).toFloat())
                    } + Offset(wrappedPinX, pinScreenY)

                    if (screenPoints.size >= 2) {
                        val path = Path().apply {
                            moveTo(screenPoints.first().x, screenPoints.first().y)
                            for (i in 1 until screenPoints.size) {
                                lineTo(screenPoints[i].x, screenPoints[i].y)
                            }
                        }
                        drawPath(
                            path = path,
                            color = Color.White.copy(alpha = 0.85f),
                            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        drawPath(
                            path = path,
                            color = pinPrimary.copy(alpha = 0.85f),
                            style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    screenPoints.dropLast(1).forEachIndexed { idx, ptOffset ->
                        val isStart = idx == 0
                        drawCircle(
                            color = Color.White,
                            radius = if (isStart) 5.5.dp.toPx() else 3.5.dp.toPx(),
                            center = ptOffset,
                        )
                        drawCircle(
                            color = if (isStart) Color(0xFF1E8E3E) else pinPrimary.copy(alpha = 0.75f),
                            radius = if (isStart) 3.5.dp.toPx() else 2.2.dp.toPx(),
                            center = ptOffset,
                        )
                    }
                }

                val pinCenter = Offset(wrappedPinX, pinScreenY)

                // Accuracy radius circle
                if (accuracyMeters != null && accuracyMeters > 0.0) {
                    val mpp = metersPerPixel(latitude, zoom, tileDrawSizePx)
                    val radiusPx = (accuracyMeters / mpp).toFloat().coerceIn(14f, size.maxDimension * 0.45f)
                    drawCircle(
                        color = pinRing.copy(alpha = 0.16f),
                        radius = radiusPx,
                        center = pinCenter,
                    )
                    drawCircle(
                        color = pinRing.copy(alpha = 0.45f),
                        radius = radiusPx,
                        center = pinCenter,
                        style = Stroke(width = 2f),
                    )
                }

                // Subtle live pulse
                if (isLive) {
                    val pulseRadius = 12.dp.toPx() + (26.dp.toPx() * pulseProgress)
                    val pulseAlpha = (1f - pulseProgress) * 0.45f
                    drawCircle(
                        color = pinRing.copy(alpha = pulseAlpha),
                        radius = pulseRadius,
                        center = pinCenter,
                    )
                }

                // Soft shadow under marker
                drawCircle(
                    color = Color.Black.copy(alpha = 0.25f),
                    radius = 11.dp.toPx(),
                    center = pinCenter + Offset(0f, 2.dp.toPx()),
                )
                // Crisp white outer ring
                drawCircle(
                    color = Color.White,
                    radius = 10.dp.toPx(),
                    center = pinCenter,
                )
                // Solid blue core dot
                drawCircle(
                    color = pinPrimary,
                    radius = 7.dp.toPx(),
                    center = pinCenter,
                )
            }

            // Top-left live status badge
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                shape = RoundedCornerShape(50),
                color = cs.surface.copy(alpha = 0.92f),
                shadowElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isLive) Color(0xFF1E8E3E) else cs.outline),
                    )
                    Text(
                        text = if (isLive) "LIVE • $deviceLabel" else deviceLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Top-right Expand button (when embedded inside the card)
            if (onExpandClick != null) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    shape = CircleShape,
                    color = cs.surface.copy(alpha = 0.94f),
                    shadowElevation = 2.dp,
                ) {
                    IconButton(
                        onClick = onExpandClick,
                        modifier = Modifier.testTag("expand_live_map_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInFull,
                            contentDescription = "Open full screen map",
                            tint = cs.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Right-side Zoom + / - and Recenter controls (48dp touch targets)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Surface(
                    shape = CircleShape,
                    color = cs.surface.copy(alpha = 0.94f),
                    shadowElevation = 2.dp,
                ) {
                    IconButton(
                        onClick = {
                            followDevice = true
                            centerLat = clampLat(latitude)
                            centerLng = wrapLng(longitude)
                            if (zoom < DEFAULT_ZOOM) zoom = DEFAULT_ZOOM
                        },
                        modifier = Modifier.testTag("recenter_map_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MyLocation,
                            contentDescription = "Center on live device",
                            tint = if (followDevice) pinPrimary else cs.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = cs.surface.copy(alpha = 0.94f),
                    shadowElevation = 2.dp,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = { zoom = (zoom + 1).coerceAtMost(MAX_ZOOM) },
                            enabled = zoom < MAX_ZOOM,
                            modifier = Modifier.testTag("map_zoom_in_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Zoom in",
                                tint = if (zoom < MAX_ZOOM) cs.onSurface else cs.outline,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.width(24.dp),
                            color = cs.outlineVariant,
                        )
                        IconButton(
                            onClick = { zoom = (zoom - 1).coerceAtLeast(MIN_ZOOM) },
                            enabled = zoom > MIN_ZOOM,
                            modifier = Modifier.testTag("map_zoom_out_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Remove,
                                contentDescription = "Zoom out",
                                tint = if (zoom > MIN_ZOOM) cs.onSurface else cs.outline,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Bottom-left OpenStreetMap attribution (required by OSM Tile Usage Policy)
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
                shape = RoundedCornerShape(6.dp),
                color = cs.surface.copy(alpha = 0.85f),
            ) {
                Text(
                    text = "© OpenStreetMap • Z$zoom",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * Full-screen movable live map dialog for Owner Console.
 */
@Composable
fun FullscreenLiveMapDialog(
    deviceLabel: String,
    latitude: Double,
    longitude: Double,
    accuracyMeters: Double?,
    address: String,
    updatedText: String?,
    isLive: Boolean,
    routeHistory: List<LocationTrailPoint> = emptyList(),
    showRouteTrail: Boolean = true,
    onOpenGoogleMaps: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surface,
            tonalElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(
                            text = deviceLabel,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                        )
                        Text(
                            text = buildString {
                                append(if (isLive) "Live GPS tracking" else "Last known location")
                                if (showRouteTrail && routeHistory.isNotEmpty()) {
                                    append(" • ${routeHistory.size} trail stops")
                                }
                                if (!updatedText.isNullOrBlank()) {
                                    append(" • $updatedText")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_fullscreen_map_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close map",
                            tint = cs.onSurface,
                        )
                    }
                }

                InteractiveOsmMap(
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    isLive = isLive,
                    deviceLabel = deviceLabel,
                    routeHistory = routeHistory,
                    showRouteTrail = showRouteTrail,
                    initialZoom = DEFAULT_ZOOM,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("fullscreen_live_map"),
                )

                if (address.isNotBlank()) {
                    Text(
                        text = address,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onOpenGoogleMaps,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open in Google Maps")
                }
            }
        }
    }
}
