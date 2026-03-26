package com.nfz.tracker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.PopupProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

val OPENTOPOMAP = object : OnlineTileSourceBase(
    "OpenTopoMap", 0, 17, 256, ".png",
    arrayOf("https://tile.opentopomap.org/")
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val zoom = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$zoom/$x/$y.png"
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(
            applicationContext,
            applicationContext.getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        )
        Configuration.getInstance().userAgentValue = packageName
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MapScreen()
                }
            }
        }
    }
}

private const val RADIUS_5KM_DEG = 0.045
private const val PREFS_NAME = "nfz_prefs"
private const val KEY_FILTERS = "enabled_filters"
private const val KEY_COLORS = "filter_colors"
private const val KEY_REGION = "selected_region"
private const val KEY_OPENAIP = "openaip_api_key"

data class NominatimSuggestion(val displayName: String, val lat: Double, val lon: Double)

// ───── Сохранение/загрузка настроек ─────

fun saveRegion(context: Context, region: AppRegion) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        .putString(KEY_REGION, region.name).apply()
}

fun loadSavedRegion(context: Context): AppRegion {
    val name = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_REGION, AppRegion.USA.name) ?: AppRegion.USA.name
    return try { AppRegion.valueOf(name) } catch (e: Exception) { AppRegion.USA }
}

fun saveSettings(context: Context, region: AppRegion, filters: Set<String>, colors: Map<String, Int>) {
    val colorsJson = JSONObject()
    colors.forEach { (k, v) -> colorsJson.put(k, v) }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        .putStringSet("${region.prefsKey}_$KEY_FILTERS", filters)
        .putString("${region.prefsKey}_$KEY_COLORS", colorsJson.toString())
        .apply()
}

fun loadSavedFilters(context: Context, region: AppRegion, default: Set<String>): Set<String> =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getStringSet("${region.prefsKey}_$KEY_FILTERS", default) ?: default

fun loadSavedColors(context: Context, region: AppRegion, default: Map<String, Int>): Map<String, Int> {
    val json = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString("${region.prefsKey}_$KEY_COLORS", null) ?: return default
    return try {
        val obj = JSONObject(json)
        val result = default.toMutableMap()
        for (key in default.keys) {
            if (obj.has(key)) result[key] = obj.getInt(key)
        }
        result
    } catch (e: Exception) { default }
}

// ───── MapScreen ─────

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MapScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchSuggestions by remember { mutableStateOf(listOf<NominatimSuggestion>()) }
    var showSuggestions by remember { mutableStateOf(false) }

    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var locationOverlayRef by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var previousBboxHash by remember { mutableStateOf("") }
    var apiStatus by remember { mutableStateOf("Ожидание запуска...") }

    var terrainMode by remember { mutableStateOf(false) }
    var takeoffPoint by remember { mutableStateOf<GeoPoint?>(null) }
    var takeoffMarkerRef by remember { mutableStateOf<Marker?>(null) }

    // ── Регион и конфиг ──────────────────────────────────────────────────────
    var selectedRegion by remember { mutableStateOf(loadSavedRegion(context)) }
    val regionConfig = remember(selectedRegion) { RegionConfigs.forRegion(selectedRegion) }
    val allPossibleFilters = remember(selectedRegion) { regionConfig.availableFilters }
    val defaultColors = remember(selectedRegion) {
        regionConfig.defaultFilterColors(regionConfig.availableFilters.keys)
    }
    var enabledFilters by remember(selectedRegion) {
        mutableStateOf(loadSavedFilters(context, selectedRegion, regionConfig.defaultFilters))
    }
    var filterColors by remember(selectedRegion) {
        mutableStateOf(loadSavedColors(context, selectedRegion, defaultColors))
    }

    var showFilterDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showZonesDialog by remember { mutableStateOf(false) }
    var colorPickerTarget by remember { mutableStateOf<String?>(null) }
    var currentZones by remember { mutableStateOf(listOf<Pair<String, ZoneInfo>>()) }
    var zonesNoMap by remember { mutableStateOf(false) }

    // Загрузка ключа OpenAIP при старте
    LaunchedEffect(Unit) {
        NfzParser.openAipApiKey = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_OPENAIP, "") ?: ""
    }

    // Сброс карты при смене региона
    LaunchedEffect(selectedRegion) {
        mapViewRef?.overlays?.removeAll { it is Polygon }
        NfzParser.reset()
        previousBboxHash = ""
    }

    // Автодополнение: дебаунс 500 мс
    LaunchedEffect(searchQuery) {
        if (searchQuery.length >= 2) {
            delay(500L)
            if (isActive) {
                val results = fetchSuggestions(searchQuery)
                searchSuggestions = results
                showSuggestions = results.isNotEmpty()
            }
        } else {
            showSuggestions = false
            searchSuggestions = emptyList()
        }
    }

    // Периодическое обновление зон
    LaunchedEffect(mapViewRef, selectedRegion) {
        val mv = mapViewRef ?: return@LaunchedEffect
        while (isActive) {
            delay(4000)
            val bbox = mv.boundingBox
            if (bbox != null) {
                if (mv.zoomLevelDouble < 9.0) {
                    apiStatus = "Приблизьте карту (Zoom ${String.format(Locale.US, "%.1f", mv.zoomLevelDouble)} < 9.0)"
                } else {
                    val currentHash = String.format(
                        Locale.US, "%.1f,%.1f,%d,%d",
                        bbox.lonWest, bbox.latSouth,
                        enabledFilters.hashCode(), filterColors.hashCode()
                    )
                    if (currentHash != previousBboxHash) {
                        previousBboxHash = currentHash
                        apiStatus = "${selectedRegion.apiLabel}: Загрузка зон..."
                        val result = NfzParser.fetchNfzForBoundingBox(
                            context, mv,
                            bbox.lonWest, bbox.latSouth, bbox.lonEast, bbox.latNorth,
                            enabledFilters, filterColors, selectedRegion
                        )
                        apiStatus = "${selectedRegion.apiLabel}: $result"
                    }
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.entries.all { it.value }) {
            locationOverlayRef?.enableMyLocation()
            locationOverlayRef?.enableFollowLocation()
        } else {
            Toast.makeText(context, "Location permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {

        // Карта
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.ALWAYS)
                    controller.setZoom(11.0)
                    val inverseMatrix = ColorMatrix().apply {
                        set(floatArrayOf(
                            -1f, 0f, 0f, 0f, 255f,
                             0f, -1f, 0f, 0f, 255f,
                             0f, 0f, -1f, 0f, 255f,
                             0f, 0f,  0f, 1f,   0f
                        ))
                    }
                    overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(inverseMatrix))
                    val locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(ctx), this)
                    locationOverlay.enableMyLocation()
                    locationOverlay.enableFollowLocation()
                    this.overlays.add(locationOverlay)
                    locationOverlayRef = locationOverlay
                    mapViewRef = this
                }
            }
        )

        // Верхняя панель
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .align(Alignment.TopCenter)
        ) {
            // Поиск с автодополнением и кнопкой очистки
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            shape = MaterialTheme.shapes.medium
                        ),
                    placeholder = { Text("Поиск (e.g. Los Angeles)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboardController?.hide()
                            showSuggestions = false
                            if (searchQuery.isNotBlank()) {
                                isSearching = true
                                coroutineScope.launch {
                                    val pt = searchAddress(searchQuery)
                                    isSearching = false
                                    if (pt != null) mapViewRef?.zoomToBoundingBox(pt.toBbox(), true)
                                    else Toast.makeText(context, "Локация не найдена", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    ),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Кнопка очистки — только когда есть текст
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    showSuggestions = false
                                    searchSuggestions = emptyList()
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Очистить")
                                }
                            }
                            if (isSearching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp).padding(end = 4.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                IconButton(onClick = {
                                    keyboardController?.hide()
                                    showSuggestions = false
                                    if (searchQuery.isNotBlank()) {
                                        isSearching = true
                                        coroutineScope.launch {
                                            val pt = searchAddress(searchQuery)
                                            isSearching = false
                                            if (pt != null) mapViewRef?.zoomToBoundingBox(pt.toBbox(), true)
                                            else Toast.makeText(context, "Локация не найдена", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }) {
                                    Icon(Icons.Default.Search, contentDescription = "Поиск")
                                }
                            }
                            IconButton(onClick = { showHelpDialog = true }) {
                                Icon(Icons.Default.Info, contentDescription = "Справка")
                            }
                            IconButton(onClick = { showSettingsDialog = true }) {
                                Icon(Icons.Default.Settings, contentDescription = "Настройки")
                            }
                        }
                    }
                )

                // Выпадающий список подсказок
                DropdownMenu(
                    expanded = showSuggestions && searchSuggestions.isNotEmpty(),
                    onDismissRequest = { showSuggestions = false },
                    modifier = Modifier.fillMaxWidth(),
                    properties = PopupProperties(focusable = false)
                ) {
                    searchSuggestions.take(5).forEach { suggestion ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = suggestion.displayName,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            onClick = {
                                searchQuery = suggestion.displayName.substringBefore(",").trim()
                                showSuggestions = false
                                keyboardController?.hide()
                                val box = BoundingBox(
                                    suggestion.lat + RADIUS_5KM_DEG, suggestion.lon + RADIUS_5KM_DEG,
                                    suggestion.lat - RADIUS_5KM_DEG, suggestion.lon - RADIUS_5KM_DEG
                                )
                                mapViewRef?.zoomToBoundingBox(box, true)
                            }
                        )
                    }
                }
            }

            // Кнопки первого ряда: Фильтры + Мои зоны
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showFilterDialog = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Text("Фильтры (${enabledFilters.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                Button(
                    onClick = {
                        val checkPoint = if (takeoffPoint != null) {
                            takeoffPoint!!
                        } else {
                            val center = mapViewRef?.mapCenter
                            if (center == null) {
                                zonesNoMap = true
                                currentZones = emptyList()
                                showZonesDialog = true
                                return@Button
                            }
                            GeoPoint(center.latitude, center.longitude)
                        }
                        zonesNoMap = false
                        val polygons = mapViewRef?.overlays?.filterIsInstance<Polygon>() ?: emptyList()
                        val zones = polygons
                            .filter { poly -> isPointInPolygon(checkPoint, poly.points) }
                            .mapNotNull { poly ->
                                val info = NfzParser.polygonInfo[poly] ?: return@mapNotNull null
                                Pair(poly.title ?: "NFZ", info)
                            }
                            .distinctBy { it.second.zoneType + it.first }
                        currentZones = zones
                        pushWidgetUpdate(context, zones.size, zones.firstOrNull()?.first)
                        showZonesDialog = true
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                ) {
                    Text("Мои зоны", maxLines = 1)
                }
            }

            // Кнопки второго ряда: Взлёт / Экспорт
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val mv = mapViewRef ?: return@OutlinedButton
                        if (takeoffPoint != null) {
                            // Убрать маркер взлёта
                            takeoffMarkerRef?.let { mv.overlays.remove(it) }
                            takeoffMarkerRef = null
                            takeoffPoint = null
                            mv.invalidate()
                        } else {
                            // Установить маркер взлёта в центре карты
                            val center = mv.mapCenter
                            val pt = GeoPoint(center.latitude, center.longitude)
                            takeoffPoint = pt
                            val marker = Marker(mv).apply {
                                position = pt
                                title = "Точка взлёта"
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            }
                            mv.overlays.add(marker)
                            takeoffMarkerRef = marker
                            mv.invalidate()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (takeoffPoint != null) "📍 Убрать" else "📍 Взлёт",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        val checkPoint = if (takeoffPoint != null) {
                            takeoffPoint!!
                        } else {
                            val center = mapViewRef?.mapCenter ?: return@OutlinedButton
                            GeoPoint(center.latitude, center.longitude)
                        }
                        val polygons = mapViewRef?.overlays?.filterIsInstance<Polygon>() ?: emptyList()
                        val zones = polygons
                            .filter { poly -> isPointInPolygon(checkPoint, poly.points) }
                            .mapNotNull { poly ->
                                val info = NfzParser.polygonInfo[poly] ?: return@mapNotNull null
                                Pair(poly.title ?: "NFZ", info)
                            }
                            .distinctBy { it.second.zoneType + it.first }

                        val pointLabel = if (takeoffPoint != null)
                            "Точка взлёта: %.5f, %.5f".format(checkPoint.latitude, checkPoint.longitude)
                        else
                            "Центр карты: %.5f, %.5f".format(checkPoint.latitude, checkPoint.longitude)

                        val pdfFile = buildNfzPdf(context, checkPoint, zones, takeoffPoint != null, regionConfig)
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Сохранить PDF отчёт"))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("📤 Экспорт", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Статус-бар внизу
        Text(
            text = apiStatus,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp, start = 16.dp, end = 16.dp)
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    shape = MaterialTheme.shapes.medium
                )
                .padding(12.dp)
        )

        // FAB — переключение рельефной карты
        FloatingActionButton(
            onClick = {
                terrainMode = !terrainMode
                val mv = mapViewRef ?: return@FloatingActionButton
                val inverseMatrix = ColorMatrix().apply {
                    set(floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                         0f, -1f, 0f, 0f, 255f,
                         0f, 0f, -1f, 0f, 255f,
                         0f, 0f,  0f, 1f,   0f
                    ))
                }
                if (terrainMode) {
                    mv.setTileSource(OPENTOPOMAP)
                    mv.overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(inverseMatrix))
                } else {
                    mv.setTileSource(TileSourceFactory.MAPNIK)
                    mv.overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(inverseMatrix))
                }
                mv.invalidate()
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 160.dp)
        ) {
            Text(if (terrainMode) "🗺" else "🏔", style = MaterialTheme.typography.titleMedium)
        }

        // FAB — центрировать на позиции с радиусом 5 км
        FloatingActionButton(
            onClick = {
                locationOverlayRef?.enableFollowLocation()
                locationOverlayRef?.myLocation?.let { loc ->
                    mapViewRef?.zoomToBoundingBox(
                        GeoPoint(loc.latitude, loc.longitude).toBbox(), true
                    )
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 90.dp)
        ) {
            Icon(Icons.Default.LocationOn, contentDescription = "Мое местоположение")
        }
    }

    // ───── Диалог "Мои зоны" ─────
    if (showZonesDialog) {
        val dialogTitle = if (takeoffPoint != null) "Зоны в точке взлёта" else "Зоны в центре карты"
        AlertDialog(
            onDismissRequest = { showZonesDialog = false },
            title = { Text(dialogTitle) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (zonesNoMap) {
                        Text("Карта ещё не загружена. Подождите и попробуйте ещё раз.")
                    } else if (currentZones.isEmpty()) {
                        Text(
                            "✅ В центре карты нет активных зон.\n\nОткрытое воздушное пространство (Class G) — полёты до 400 футов (120 м) AGL разрешены без авторизации.\n\nЕсли вы ожидаете зоны — приблизьте карту, дождитесь их загрузки и повторите.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(
                            "Найдено зон: ${currentZones.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        currentZones.forEach { (name, info) ->
                            val restriction = regionConfig.zoneRestrictions[info.zoneType] ?: "Тип: ${info.zoneType}"
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        info.zoneType.replace("_", " "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "${info.lowerAlt} — ${info.upperAlt}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (info.laanc) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            "✅ LAANC авторизация доступна",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (info.schedule.isNotEmpty()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            "🕐 ${info.schedule}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(restriction, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showZonesDialog = false }) { Text("Закрыть") }
            }
        )
    }

    // ───── Диалог фильтров ─────
    if (showFilterDialog) {
        // Локальные копии настроек для редактирования (каждый раз свежие от текущих filterColors)
        var tempFilters by remember(showFilterDialog) { mutableStateOf(enabledFilters.toSet()) }
        var tempColors by remember(showFilterDialog) { mutableStateOf(filterColors.toMap()) }

        AlertDialog(
            onDismissRequest = { showFilterDialog = false; colorPickerTarget = null },
            title = { Text("Выберите классы зон") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    allPossibleFilters.forEach { (key, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    tempFilters = if (tempFilters.contains(key)) tempFilters - key else tempFilters + key
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(
                                        Color(tempColors[key] ?: defaultColors[key] ?: android.graphics.Color.argb(120, 255, 50, 50)),
                                        shape = androidx.compose.foundation.shape.CircleShape
                                    )
                                    .clickable { colorPickerTarget = key }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Checkbox(checked = tempFilters.contains(key), onCheckedChange = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // Всегда сохраняем без условий — чтобы цвета точно применялись
                    enabledFilters = tempFilters
                    filterColors = tempColors
                    saveSettings(context, selectedRegion, tempFilters, tempColors)
                    mapViewRef?.overlays?.removeAll { it is Polygon }
                    NfzParser.loadedIds.clear()
                    NfzParser.parksLoaded = false
                    NfzParser.polygonInfo.clear()
                    previousBboxHash = ""
                    showFilterDialog = false
                    colorPickerTarget = null
                }) { Text("Применить") }
            },
            dismissButton = {
                TextButton(onClick = { showFilterDialog = false; colorPickerTarget = null }) { Text("Отмена") }
            }
        )

        // Диалог выбора цвета поверх диалога фильтров
        colorPickerTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { colorPickerTarget = null },
                title = { Text("Цвет зоны: ${allPossibleFilters[target] ?: target}") },
                text = {
                    ColorWheelSelector(
                        onColorSelected = { colorInt ->
                            val newColor = android.graphics.Color.argb(
                                120,
                                android.graphics.Color.red(colorInt),
                                android.graphics.Color.green(colorInt),
                                android.graphics.Color.blue(colorInt)
                            )
                            tempColors = tempColors.toMutableMap().apply { this[target] = newColor }
                        }
                    )
                },
                confirmButton = {
                    TextButton(onClick = { colorPickerTarget = null }) { Text("Готово") }
                }
            )
        }
    }

    // ───── Справка ─────
    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            title = { Text("Справка / Drone Flight Rules") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("🇺🇸 FAA Part 107 (USA):", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text("- Class A: 18,000+ ft. PROHIBITED.\n- Class B, C, D: LAANC required. Altitude grids apply.\n- Class E2: LAANC required.\n- Class E, E3-E6: Fly in Class G below — up to 400 ft AGL.\n- National Parks: PROHIBITED.\n- Military/SUA: Prohibited — no-fly, Restricted — active hours, MOA — caution.")
                    Divider(Modifier.padding(vertical = 12.dp))
                    Text("🇪🇺 EASA (Europe) / 🇬🇧 CAA (UK):", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text("- Prohibited / Restricted: No flight without explicit authorization.\n- CTR / ATZ: Airport control zones — contact ATC.\n- TMA: Terminal area — authorization required.\n- MATZ: Military zone — authorization required.\n- TMZ/RMZ: Transponder/radio mandatory.")
                    Divider(Modifier.padding(vertical = 12.dp))
                    Text("🇦🇺 CASA (Australia):", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text("- Prohibited / Restricted: No flight.\n- CTR / ATZ: Contact airservices Australia.\n- Fly below 120m AGL in uncontrolled airspace.\n- Must register drone > 250g.")
                }
            },
            confirmButton = { TextButton(onClick = { showHelpDialog = false }) { Text("Понятно / Got it") } }
        )
    }

    // ───── Настройки ─────
    if (showSettingsDialog) {
        var tempRegion by remember { mutableStateOf(selectedRegion) }
        var tempApiKey by remember {
            mutableStateOf(
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_OPENAIP, "") ?: ""
            )
        }
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Настройки") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Регион / Country",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))
                    AppRegion.entries.forEach { region ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { tempRegion = region }
                                .background(
                                    if (tempRegion == region)
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    else
                                        MaterialTheme.colorScheme.surface,
                                    shape = MaterialTheme.shapes.small
                                )
                                .padding(vertical = 4.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = tempRegion == region,
                                onClick = { tempRegion = region }
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "${region.flag}  ${region.displayName}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (tempRegion == region) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    region.apiLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }

                    if (tempRegion != AppRegion.USA) {
                        Divider(Modifier.padding(vertical = 12.dp))
                        Text(
                            "OpenAIP API Key",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = tempApiKey,
                            onValueChange = { tempApiKey = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Вставьте ключ...") },
                            singleLine = true,
                            label = { Text("API Key") }
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Бесплатный ключ на openaip.net",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    saveRegion(context, tempRegion)
                    val trimmedKey = tempApiKey.trim()
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putString(KEY_OPENAIP, trimmedKey).apply()
                    NfzParser.openAipApiKey = trimmedKey
                    selectedRegion = tempRegion
                    showSettingsDialog = false
                }) { Text("Применить") }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("Отмена") }
            }
        )
    }
}

// ───── Цветовой круг (HSV + яркость) ─────
@Composable
fun ColorWheelSelector(onColorSelected: (Int) -> Unit) {
    var hue by remember { mutableStateOf(0f) }
    var saturation by remember { mutableStateOf(1f) }
    var value by remember { mutableStateOf(1f) }

    val currentColorInt = remember(hue, saturation, value) {
        android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))
    }

    val wheelColors = remember {
        listOf(Color.Red, Color.Magenta, Color.Blue, Color.Cyan, Color.Green, Color.Yellow, Color.Red)
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    val sz = this.size
                    val center = Offset(sz.width / 2f, sz.height / 2f)
                    val dx = change.position.x - center.x
                    val dy = change.position.y - center.y
                    var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    if (angle < 0) angle += 360f
                    hue = angle
                    saturation = (hypot(dx.toDouble(), dy.toDouble()).toFloat() / (sz.width / 2f)).coerceIn(0f, 1f)
                    onColorSelected(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)))
                }
            }) {
                val radius = size.minDimension / 2f
                drawCircle(brush = Brush.sweepGradient(wheelColors, center = center), radius = radius)
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color.White, Color.Transparent), center = center, radius = radius),
                    radius = radius
                )
                drawCircle(color = Color.Black.copy(alpha = 1f - value), radius = radius)
                val rad = Math.toRadians(hue.toDouble())
                val r = saturation * radius
                val kx = center.x + r * cos(rad).toFloat()
                val ky = center.y + r * sin(rad).toFloat()
                drawCircle(color = Color.Black, radius = 12.dp.toPx(), center = Offset(kx, ky), style = Stroke(4.dp.toPx()))
                drawCircle(color = Color.White, radius = 10.dp.toPx(), center = Offset(kx, ky), style = Stroke(4.dp.toPx()))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Яркость", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(64.dp))
            Slider(value = value, onValueChange = { v ->
                value = v
                onColorSelected(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, v)))
            }, modifier = Modifier.weight(1f))
        }
        Box(modifier = Modifier.fillMaxWidth().height(40.dp).background(Color(currentColorInt), shape = MaterialTheme.shapes.medium))
        Spacer(Modifier.height(4.dp))
        val r = android.graphics.Color.red(currentColorInt)
        val g = android.graphics.Color.green(currentColorInt)
        val b = android.graphics.Color.blue(currentColorInt)
        Text(
            text = "RGB($r, $g, $b)   #%02X%02X%02X".format(r, g, b),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ───── Вспомогательные функции ─────

fun GeoPoint.toBbox() = BoundingBox(
    latitude + RADIUS_5KM_DEG, longitude + RADIUS_5KM_DEG,
    latitude - RADIUS_5KM_DEG, longitude - RADIUS_5KM_DEG
)

fun isPointInPolygon(point: GeoPoint, polygon: List<GeoPoint>): Boolean {
    if (polygon.size < 3) return false
    val x = point.longitude
    val y = point.latitude
    var inside = false
    var j = polygon.size - 1
    for (i in polygon.indices) {
        val xi = polygon[i].longitude; val yi = polygon[i].latitude
        val xj = polygon[j].longitude; val yj = polygon[j].latitude
        if (((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi)) inside = !inside
        j = i
    }
    return inside
}

suspend fun searchAddress(query: String): GeoPoint? = withContext(Dispatchers.IO) {
    try {
        val url = URL("https://nominatim.openstreetmap.org/search?q=${URLEncoder.encode(query, "UTF-8")}&format=json&limit=1")
        val connection = url.openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", "NFZTracker/1.0")
        connection.connectTimeout = 5000; connection.readTimeout = 5000
        if (connection.responseCode == 200) {
            val arr = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            if (arr.length() > 0) {
                val obj = arr.getJSONObject(0)
                return@withContext GeoPoint(obj.getDouble("lat"), obj.getDouble("lon"))
            }
        }
    } catch (e: Exception) { e.printStackTrace() }
    null
}

fun buildNfzPdf(
    context: Context,
    checkPoint: GeoPoint?,
    zones: List<Pair<String, ZoneInfo>>,
    isTakeoffPoint: Boolean,
    regionConfig: RegionConfig = RegionConfigs.USA
): File {
    fun String.clean() = replace(Regex("[^\\p{L}\\p{N}\\p{P}\\p{Zs}./:\\-]"), " ").trim()

    val W = 595f; val margin = 45f
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(W.toInt(), 842, 1).create()
    val page = doc.startPage(pageInfo)
    val cv = page.canvas

    val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; color = android.graphics.Color.BLACK }
    val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT; color = android.graphics.Color.BLACK }
    val gray = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT; color = android.graphics.Color.DKGRAY }
    val blue = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT; color = android.graphics.Color.rgb(0, 90, 200) }
    val line = Paint().apply { color = android.graphics.Color.LTGRAY; strokeWidth = 0.7f; style = Paint.Style.STROKE }

    var y = 52f

    // Header
    bold.textSize = 19f; cv.drawText("NFZ Tracker", margin, y, bold); y += 22f
    gray.textSize = 10f; cv.drawText("Airspace Status Report (${regionConfig.region.apiLabel}, ${regionConfig.region.displayName})", margin, y, gray); y += 8f
    cv.drawLine(margin, y, W - margin, y, line); y += 16f

    // Meta
    body.textSize = 11f
    val dateStr = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(Date())
    cv.drawText("Date: $dateStr", margin, y, body); y += 15f
    checkPoint?.let {
        val label = if (isTakeoffPoint) "Takeoff Point" else "Map Center"
        cv.drawText("$label: ${"%.5f".format(it.latitude)}, ${"%.5f".format(it.longitude)}", margin, y, body); y += 15f
    }
    bold.textSize = 11f; cv.drawText("Zones found: ${zones.size}", margin, y, bold); y += 8f
    cv.drawLine(margin, y, W - margin, y, line); y += 18f

    if (zones.isEmpty()) {
        blue.textSize = 13f; cv.drawText("Open Sky (Class G)", margin, y, blue); y += 16f
        body.textSize = 11f; cv.drawText("Flights up to 400 ft AGL permitted without authorization.", margin, y, body)
    } else {
        zones.forEachIndexed { idx, (name, info) ->
            if (y > 760f) return@forEachIndexed
            bold.textSize = 12f; cv.drawText("${idx + 1}. ${name.clean().take(60)}", margin, y, bold); y += 15f
            body.textSize = 10f
            cv.drawText("  Type: ${info.zoneType}", margin, y, body); y += 13f
            cv.drawText("  Altitude: ${info.lowerAlt} -- ${info.upperAlt}", margin, y, body); y += 13f
            if (info.laanc) { blue.textSize = 10f; cv.drawText("  LAANC: authorization available", margin, y, blue); y += 13f }
            if (info.schedule.isNotEmpty()) { gray.textSize = 10f; cv.drawText("  Schedule: ${info.schedule.clean()}", margin, y, gray); y += 13f }
            regionConfig.zoneRestrictionsEn[info.zoneType]?.let { r ->
                gray.textSize = 9f
                cv.drawText("  ${r.take(75)}", margin, y, gray); y += 11f
                if (r.length > 75) { cv.drawText("  ${r.drop(75).take(75)}", margin, y, gray); y += 11f }
            }
            y += 6f; cv.drawLine(margin + 8, y, W - margin - 8, y, line); y += 12f
        }
    }

    // Footer
    cv.drawLine(margin, 820f, W - margin, 820f, line)
    val dataSource = if (regionConfig.region == AppRegion.USA) "FAA ArcGIS" else "OpenAIP (openaip.net)"
    gray.textSize = 8f; cv.drawText("Data: $dataSource. Always verify NOTAMs before flight.", margin, 834f, gray)

    doc.finishPage(page)
    val file = File(context.cacheDir, "nfz_report.pdf")
    file.outputStream().use { doc.writeTo(it) }
    doc.close()
    return file
}

suspend fun fetchSuggestions(query: String): List<NominatimSuggestion> = withContext(Dispatchers.IO) {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = URL("https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=5&addressdetails=0")
        val connection = url.openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", "NFZTracker/1.0")
        connection.connectTimeout = 5000; connection.readTimeout = 5000
        if (connection.responseCode == 200) {
            val arr = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            val results = mutableListOf<NominatimSuggestion>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                results.add(NominatimSuggestion(obj.getString("display_name"), obj.getDouble("lat"), obj.getDouble("lon")))
            }
            return@withContext results
        }
    } catch (e: Exception) { /* тихо игнорируем */ }
    emptyList()
}
