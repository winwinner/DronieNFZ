package com.nfz.tracker

import android.content.Context
import android.graphics.Color
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polygon
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ZoneInfo(
    val zoneType: String,
    val lowerAlt: String = "SFC",
    val upperAlt: String = "UNL",
    val laanc: Boolean = false,
    val schedule: String = ""
)

object NfzParser {
    val loadedIds = mutableSetOf<String>()
    var parksLoaded = false
    val polygonInfo = mutableMapOf<Polygon, ZoneInfo>()

    /** API key for OpenAIP (openaip.net — free registration). Set from settings. */
    var openAipApiKey: String = ""

    private val LAANC_TYPES = setOf("CLASS_B", "CLASS_C", "CLASS_D", "CLASS_E2")

    data class FetchResult(val polygons: List<Polygon>?, val errorCode: Int)

    fun reset() {
        loadedIds.clear()
        parksLoaded = false
        polygonInfo.clear()
    }

    // ── Public entry point — routes by region ─────────────────────────────────

    suspend fun fetchNfzForBoundingBox(
        context: Context, mapView: MapView,
        lonMin: Double, latMin: Double, lonMax: Double, latMax: Double,
        enabledFilters: Set<String>,
        filterColors: Map<String, Int>,
        region: AppRegion = AppRegion.USA
    ): String = when (region) {
        AppRegion.USA       -> fetchNfzFaa(context, mapView, lonMin, latMin, lonMax, latMax, enabledFilters, filterColors)
        AppRegion.EUROPE    -> fetchNfzOpenAip(context, mapView, lonMin, latMin, lonMax, latMax, enabledFilters, filterColors, null)
        AppRegion.UK        -> fetchNfzOpenAip(context, mapView, lonMin, latMin, lonMax, latMax, enabledFilters, filterColors, "GB")
        AppRegion.AUSTRALIA -> fetchNfzOpenAip(context, mapView, lonMin, latMin, lonMax, latMax, enabledFilters, filterColors, "AU")
    }

    // ── FAA (USA) ─────────────────────────────────────────────────────────────

    private suspend fun fetchNfzFaa(
        context: Context, mapView: MapView,
        lonMin: Double, latMin: Double, lonMax: Double, latMax: Double,
        enabledFilters: Set<String>,
        filterColors: Map<String, Int>
    ): String {
        return withContext(Dispatchers.IO) {
            try {
                val geometry = "$lonMin,$latMin,$lonMax,$latMax"
                val newPolygons = mutableListOf<Polygon>()

                val fetchAirspace = enabledFilters.any { it.startsWith("CLASS") || it == "MODE C" }
                val airportsDef = if (fetchAirspace) async {
                    fetchLayer(
                        context, mapView,
                        "https://services6.arcgis.com/ssFJjBXIUyZDrSYZ/arcgis/rest/services/Class_Airspace/FeatureServer/0/query?geometry=$geometry&geometryType=esriGeometryEnvelope&inSR=4326&spatialRel=esriSpatialRelIntersects&outFields=OBJECTID,NAME,LOCAL_TYPE,LOWER_VAL,UPPER_VAL,LOWER_UOM,UPPER_UOM&f=geojson",
                        Color.argb(120, 255, 50, 50), Color.argb(255, 255, 0, 0),
                        enabledFilters, "AIRSPACE", filterColors,
                        cacheKey = "nfz_airspace_last.json"
                    )
                } else null

                val fetchSua = enabledFilters.contains("MILITARY_SUA")
                val suaDef = if (fetchSua) async {
                    fetchLayer(
                        context, mapView,
                        "https://services6.arcgis.com/ssFJjBXIUyZDrSYZ/arcgis/rest/services/Special_Use_Airspace/FeatureServer/0/query?geometry=$geometry&geometryType=esriGeometryEnvelope&inSR=4326&spatialRel=esriSpatialRelIntersects&outFields=OBJECTID,NAME,TYPE_CODE,TIME_CODE&f=geojson",
                        Color.argb(130, 200, 0, 200), Color.argb(255, 150, 0, 150),
                        enabledFilters, "SUA", filterColors,
                        cacheKey = "nfz_sua_last.json"
                    )
                } else null

                val fetchParks = enabledFilters.contains("PARKS")
                if (fetchParks && !parksLoaded) {
                    val localParks = loadLocalLayer(
                        context, mapView, "parks.geojson",
                        Color.argb(120, 255, 165, 0), Color.argb(255, 255, 165, 0),
                        enabledFilters, "PARKS", filterColors
                    )
                    newPolygons.addAll(localParks)
                    parksLoaded = true
                }

                val resAirports = airportsDef?.await()
                val resSua = suaDef?.await()

                if (resAirports?.errorCode == 429 || resSua?.errorCode == 429) {
                    return@withContext "Лимит FAA (429)! Ждите 60 сек."
                }

                if (resAirports?.polygons != null) newPolygons.addAll(resAirports.polygons)
                if (resSua?.polygons != null) newPolygons.addAll(resSua.polygons)

                if (newPolygons.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        mapView.overlays.addAll(newPolygons)
                        mapView.invalidate()
                    }
                    return@withContext "Загружено: ${newPolygons.size} новых зон"
                }

                return@withContext "В этой области нет новых зон"

            } catch (e: Exception) {
                Log.e("NFZTracker", "FAA API Error", e)
                return@withContext "Ошибка сети: ${e.localizedMessage}"
            }
        }
    }

    // ── OpenAIP (Europe / UK / Australia) ─────────────────────────────────────
    // Register for a free API key at: https://www.openaip.net
    // Paste it in the app Settings → OpenAIP API Key

    private suspend fun fetchNfzOpenAip(
        context: Context, mapView: MapView,
        lonMin: Double, latMin: Double, lonMax: Double, latMax: Double,
        enabledFilters: Set<String>,
        filterColors: Map<String, Int>,
        countryCode: String?
    ): String = withContext(Dispatchers.IO) {
        if (openAipApiKey.isBlank()) {
            return@withContext "Нет ключа OpenAIP. Добавьте в Настройках."
        }
        try {
            val cacheKey = "nfz_openaip${if (countryCode != null) "_$countryCode" else ""}_last.json"
            var urlStr = "https://api.core.openaip.net/api/airspaces" +
                    "?bbox=$lonMin,$latMin,$lonMax,$latMax&limit=300"
            if (countryCode != null) urlStr += "&country=$countryCode"

            val url = URL(urlStr)
            val connection = url.openConnection() as HttpURLConnection
            connection.setRequestProperty("User-Agent", "NFZTracker/1.0")
            connection.setRequestProperty("x-openaip-api-key", openAipApiKey)
            connection.setRequestProperty("Accept", "application/json")
            connection.connectTimeout = 8000
            connection.readTimeout = 15000

            val jsonStr = when (val code = connection.responseCode) {
                200 -> {
                    val text = connection.inputStream.bufferedReader().use { it.readText() }
                    saveCacheFile(context, cacheKey, text)
                    text
                }
                401 -> return@withContext "Неверный ключ OpenAIP (401)."
                429 -> return@withContext "Лимит OpenAIP (429). Подождите."
                else -> {
                    Log.w("NFZTracker", "OpenAIP HTTP $code — trying cache")
                    loadCacheFile(context, cacheKey)
                        ?: return@withContext "HTTP $code, кэш недоступен."
                }
            }

            val jsonObject = JSONObject(jsonStr)
            val polygons = parseOpenAipFeatures(mapView, jsonObject, enabledFilters, filterColors)

            if (polygons.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    mapView.overlays.addAll(polygons)
                    mapView.invalidate()
                }
            }
            "Загружено: ${polygons.size} новых зон"
        } catch (e: Exception) {
            Log.e("NFZTracker", "OpenAIP Error", e)
            "Ошибка сети: ${e.localizedMessage}"
        }
    }

    private fun parseOpenAipFeatures(
        mapView: MapView,
        jsonObject: JSONObject,
        enabledFilters: Set<String>,
        filterColors: Map<String, Int>
    ): List<Polygon> {
        val newPolygons = mutableListOf<Polygon>()
        val items = jsonObject.optJSONArray("items") ?: return newPolygons

        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val id = item.optString("_id")
            if (id.isNotEmpty() && loadedIds.contains(id)) continue

            val typeInt = item.optInt("type", -1)
            val mappedType = RegionConfigs.OPENAIP_TYPE_MAP[typeInt] ?: "OTHER"
            // Check if this zone type (or OTHER as fallback) is in enabled filters
            val effectiveType = when {
                enabledFilters.contains(mappedType) -> mappedType
                enabledFilters.contains("OTHER")    -> "OTHER"
                else                                -> continue
            }

            val name = item.optString("name", "NFZ")
            val lowerAlt = formatOpenAipAlt(item.optJSONObject("lowerLimit"))
            val upperAlt = formatOpenAipAlt(item.optJSONObject("upperLimit"))

            val color = filterColors[effectiveType] ?: Color.argb(120, 200, 50, 50)
            val strokeColor = Color.argb(255, Color.red(color), Color.green(color), Color.blue(color))
            val zoneInfo = ZoneInfo(zoneType = effectiveType, lowerAlt = lowerAlt, upperAlt = upperAlt)

            val geometry = item.optJSONObject("geometry") ?: continue
            val geomType = geometry.optString("type")
            val coords = geometry.optJSONArray("coordinates") ?: continue

            if (geomType == "Polygon") {
                val ring = coords.getJSONArray(0)
                val geoPoints = mutableListOf<GeoPoint>()
                for (j in 0 until ring.length()) {
                    val pt = ring.getJSONArray(j)
                    geoPoints.add(GeoPoint(pt.getDouble(1), pt.getDouble(0)))
                }
                val polygon = Polygon(mapView).apply {
                    points = geoPoints
                    fillPaint.color = color
                    outlinePaint.color = strokeColor
                    outlinePaint.strokeWidth = 8f
                    title = name
                }
                newPolygons.add(polygon)
                polygonInfo[polygon] = zoneInfo
                if (id.isNotEmpty()) loadedIds.add(id)

            } else if (geomType == "MultiPolygon") {
                for (p in 0 until coords.length()) {
                    val ring = coords.getJSONArray(p).getJSONArray(0)
                    val geoPoints = mutableListOf<GeoPoint>()
                    for (j in 0 until ring.length()) {
                        val pt = ring.getJSONArray(j)
                        geoPoints.add(GeoPoint(pt.getDouble(1), pt.getDouble(0)))
                    }
                    val polygon = Polygon(mapView).apply {
                        points = geoPoints
                        fillPaint.color = color
                        outlinePaint.color = strokeColor
                        outlinePaint.strokeWidth = 8f
                        title = name
                    }
                    newPolygons.add(polygon)
                    polygonInfo[polygon] = zoneInfo
                }
                if (id.isNotEmpty()) loadedIds.add(id)
            }
        }
        return newPolygons
    }

    /**
     * OpenAIP altitude object:
     *   unit: 0=m, 1=ft, 6=FL
     *   referenceDatum: 1=GND(SFC), 2=MSL, 3=STD
     */
    private fun formatOpenAipAlt(limit: JSONObject?): String {
        if (limit == null) return "UNL"
        val value = limit.optInt("value", 0)
        val unit = limit.optInt("unit", 1)
        val referenceDatum = limit.optInt("referenceDatum", 1)
        if (referenceDatum == 1 && value == 0) return "SFC"
        return when (unit) {
            0    -> "${value} m"
            1    -> "${Math.round(value * 0.3048)} m"
            6    -> "FL${value}"
            else -> "${value}"
        }
    }

    // ── Altitude formatting (FAA) ──────────────────────────────────────────────

    fun formatAltitude(value: Double?, uom: String?): String {
        if (value == null) return "UNL"
        val v = value.toInt()
        return when (uom?.uppercase()) {
            "FT"  -> "${Math.round(v * 0.3048)} m"
            "FL"  -> "FL${v}"
            "M"   -> "${v} m"
            else  -> if (v == 0) "SFC" else "${Math.round(v * 0.3048)} m"
        }
    }

    // ── Cache helpers ──────────────────────────────────────────────────────────

    private fun saveCacheFile(context: Context, cacheKey: String, data: String) {
        try {
            File(context.cacheDir, cacheKey).writeText(data)
        } catch (e: Exception) {
            Log.w("NFZTracker", "Cache write failed for $cacheKey", e)
        }
    }

    private fun loadCacheFile(context: Context, cacheKey: String): String? {
        return try {
            val file = File(context.cacheDir, cacheKey)
            if (file.exists()) file.readText() else null
        } catch (e: Exception) {
            Log.w("NFZTracker", "Cache read failed for $cacheKey", e)
            null
        }
    }

    // ── FAA layer fetch ────────────────────────────────────────────────────────

    private fun fetchLayer(
        context: Context, mapView: MapView,
        urlString: String,
        fillColor: Int, strokeColor: Int,
        enabledFilters: Set<String>, layerType: String,
        filterColors: Map<String, Int> = emptyMap(),
        cacheKey: String = ""
    ): FetchResult {
        try {
            val url = URL(urlString)
            val connection = url.openConnection() as HttpURLConnection
            connection.setRequestProperty("User-Agent", "NFZTracker/1.0")
            connection.connectTimeout = 5000
            connection.readTimeout = 10000

            return if (connection.responseCode == 200) {
                val jsonStr = connection.inputStream.bufferedReader().use { it.readText() }
                if (cacheKey.isNotEmpty()) saveCacheFile(context, cacheKey, jsonStr)
                val jsonObject = JSONObject(jsonStr)
                val polygons = parseFeatures(mapView, jsonObject, fillColor, strokeColor, enabledFilters, layerType, filterColors)
                FetchResult(polygons, 200)
            } else {
                val errorCode = connection.responseCode
                if (cacheKey.isNotEmpty()) {
                    val cached = loadCacheFile(context, cacheKey)
                    if (cached != null) {
                        Log.i("NFZTracker", "Using cache for $cacheKey after HTTP $errorCode")
                        val polygons = parseFeatures(mapView, JSONObject(cached), fillColor, strokeColor, enabledFilters, layerType, filterColors)
                        return FetchResult(polygons, 200)
                    }
                }
                FetchResult(null, errorCode)
            }
        } catch (e: Exception) {
            Log.e("NFZTracker", "Err $urlString", e)
            if (cacheKey.isNotEmpty()) {
                val cached = loadCacheFile(context, cacheKey)
                if (cached != null) {
                    return try {
                        val polygons = parseFeatures(mapView, JSONObject(cached), fillColor, strokeColor, enabledFilters, layerType, filterColors)
                        FetchResult(polygons, 200)
                    } catch (ex: Exception) {
                        FetchResult(null, -1)
                    }
                }
            }
            return FetchResult(null, -1)
        }
    }

    private fun loadLocalLayer(
        context: Context, mapView: MapView, fileName: String,
        fillColor: Int, strokeColor: Int,
        enabledFilters: Set<String>, layerType: String,
        filterColors: Map<String, Int> = emptyMap()
    ): List<Polygon> {
        return try {
            val jsonStr = context.assets.open(fileName).bufferedReader().use { it.readText() }
            parseFeatures(mapView, JSONObject(jsonStr), fillColor, strokeColor, enabledFilters, layerType, filterColors)
        } catch (e: Exception) {
            Log.e("NFZTracker", "Error loading local $fileName", e)
            emptyList()
        }
    }

    private fun parseFeatures(
        mapView: MapView, jsonObject: JSONObject,
        fillColor: Int, strokeColor: Int,
        enabledFilters: Set<String>, layerType: String,
        filterColors: Map<String, Int>
    ): List<Polygon> {
        val newPolygons = mutableListOf<Polygon>()
        if (!jsonObject.has("features")) return newPolygons

        val features = jsonObject.getJSONArray("features")
        for (i in 0 until features.length()) {
            val feature = features.getJSONObject(i)
            val props = feature.optJSONObject("properties")
            var objectId = feature.optString("id")
            if (objectId.isEmpty() && props != null) objectId = props.optString("OBJECTID")
            if (objectId.isEmpty()) objectId = feature.toString().hashCode().toString()
            if (loadedIds.contains(objectId)) continue

            var finalColor = fillColor
            var finalStroke = strokeColor
            var zoneType = ""
            var lowerAlt = "SFC"
            var upperAlt = "UNL"
            var laanc = false
            var schedule = ""

            if (layerType == "AIRSPACE") {
                var typeToCheck = props?.optString("LOCAL_TYPE") ?: ""
                if (typeToCheck == "null" || typeToCheck.isEmpty()) typeToCheck = "CLASS_E"
                typeToCheck = typeToCheck.uppercase()
                if (!enabledFilters.contains(typeToCheck)) continue
                zoneType = typeToCheck
                laanc = LAANC_TYPES.contains(zoneType)

                val lowerVal = props?.optDouble("LOWER_VAL", Double.NaN).let { if (it != null && !it.isNaN()) it else null }
                val upperVal = props?.optDouble("UPPER_VAL", Double.NaN).let { if (it != null && !it.isNaN()) it else null }
                val lowerUom = props?.optString("LOWER_UOM")?.takeIf { it != "null" }
                val upperUom = props?.optString("UPPER_UOM")?.takeIf { it != "null" }

                lowerAlt = if (lowerVal != null && lowerVal == 0.0) "SFC" else formatAltitude(lowerVal, lowerUom)
                upperAlt = formatAltitude(upperVal, upperUom)

                filterColors[typeToCheck]?.let {
                    finalColor = it
                    finalStroke = Color.argb(255, Color.red(it), Color.green(it), Color.blue(it))
                }
            } else if (layerType == "SUA" && filterColors.containsKey("MILITARY_SUA")) {
                zoneType = "MILITARY_SUA"
                val timeCode = props?.optString("TIME_CODE")?.takeIf { it != "null" && it.isNotEmpty() } ?: ""
                schedule = timeCode
                filterColors["MILITARY_SUA"]?.let {
                    finalColor = it
                    finalStroke = Color.argb(255, Color.red(it), Color.green(it), Color.blue(it))
                }
            } else if (layerType == "PARKS" && filterColors.containsKey("PARKS")) {
                zoneType = "PARKS"
                filterColors["PARKS"]?.let {
                    finalColor = it
                    finalStroke = Color.argb(255, Color.red(it), Color.green(it), Color.blue(it))
                }
            }

            val geometrySection = feature.optJSONObject("geometry") ?: continue
            val type = geometrySection.getString("type")
            val coords = geometrySection.getJSONArray("coordinates")
            val zoneName = props?.optString("NAME") ?: "NFZ"

            val zoneInfo = ZoneInfo(
                zoneType = zoneType,
                lowerAlt = lowerAlt,
                upperAlt = upperAlt,
                laanc = laanc,
                schedule = schedule
            )

            if (type == "Polygon") {
                val ring = coords.getJSONArray(0)
                val geoPoints = mutableListOf<GeoPoint>()
                for (j in 0 until ring.length()) {
                    val point = ring.getJSONArray(j)
                    geoPoints.add(GeoPoint(point.getDouble(1), point.getDouble(0)))
                }
                val polygon = Polygon(mapView).apply {
                    points = geoPoints
                    fillPaint.color = finalColor
                    outlinePaint.color = finalStroke
                    outlinePaint.strokeWidth = 8f
                    title = zoneName
                }
                newPolygons.add(polygon)
                polygonInfo[polygon] = zoneInfo
                loadedIds.add(objectId)
            } else if (type == "MultiPolygon") {
                for (p in 0 until coords.length()) {
                    val ring = coords.getJSONArray(p).getJSONArray(0)
                    val geoPoints = mutableListOf<GeoPoint>()
                    for (j in 0 until ring.length()) {
                        val point = ring.getJSONArray(j)
                        geoPoints.add(GeoPoint(point.getDouble(1), point.getDouble(0)))
                    }
                    val polygon = Polygon(mapView).apply {
                        points = geoPoints
                        fillPaint.color = finalColor
                        outlinePaint.color = finalStroke
                        outlinePaint.strokeWidth = 8f
                        title = zoneName
                    }
                    newPolygons.add(polygon)
                    polygonInfo[polygon] = zoneInfo
                }
                loadedIds.add(objectId)
            }
        }
        return newPolygons
    }
}
