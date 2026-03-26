package com.nfz.tracker

import android.graphics.Color

enum class AppRegion(
    val displayName: String,
    val flag: String,
    val apiLabel: String,
    val prefsKey: String
) {
    USA("United States", "🇺🇸", "FAA", "usa"),
    EUROPE("Europe", "🇪🇺", "EASA", "europe"),
    UK("United Kingdom", "🇬🇧", "CAA", "uk"),
    AUSTRALIA("Australia", "🇦🇺", "CASA", "australia")
}

data class RegionConfig(
    val region: AppRegion,
    val availableFilters: Map<String, String>,
    val defaultFilters: Set<String>,
    val defaultFilterColors: (keys: Set<String>) -> Map<String, Int>,
    val zoneRestrictions: Map<String, String>,
    val zoneRestrictionsEn: Map<String, String>
)

object RegionConfigs {

    /** OpenAIP integer type → internal zone key */
    val OPENAIP_TYPE_MAP = mapOf(
        1 to "RESTRICTED",
        2 to "DANGER",
        3 to "PROHIBITED",
        4 to "CTR",
        5 to "TMZ",
        6 to "RMZ",
        7 to "TMA",
        8 to "TRA",
        9 to "TSA",
        13 to "ATZ",
        14 to "MATZ",
        21 to "GLIDER"
    )

    // ── USA / FAA ──────────────────────────────────────────────────────────────

    private val USA_FILTERS = mapOf(
        "CLASS_A"      to "Class A (IFR only)",
        "CLASS_B"      to "Class B (Major airports)",
        "CLASS_C"      to "Class C (Regional airports)",
        "CLASS_D"      to "Class D (Local airports)",
        "CLASS_E"      to "Class E (Controlled)",
        "CLASS_E2"     to "Class E2 (Surface)",
        "CLASS_E3"     to "Class E3 (Extension)",
        "CLASS_E4"     to "Class E4 (Extension)",
        "CLASS_E5"     to "Class E5 (700 ft+)",
        "CLASS_E6"     to "Class E6 (1200 ft+)",
        "MODE C"       to "Mode C Veil",
        "MILITARY_SUA" to "Military / SUA",
        "PARKS"        to "National Parks"
    )

    private fun usaColors(keys: Set<String>): Map<String, Int> = keys.associateWith { key ->
        when {
            key.startsWith("CLASS") -> Color.argb(120, 255, 50, 50)
            key == "MILITARY_SUA"   -> Color.argb(120, 150, 50, 255)
            key == "PARKS"          -> Color.argb(120, 255, 165, 0)
            else                    -> Color.argb(120, 50, 50, 255)
        }
    }

    private val USA_RESTRICTIONS = mapOf(
        "CLASS_A"      to "⛔ Запрещено. Только IFR-полёты на 18,000+ футов. Дроны не допускаются.",
        "CLASS_B"      to "⚠️ Требуется авторизация FAA/LAANC. Лимит высоты — сетка вплоть до 0 фут у ВПП.",
        "CLASS_C"      to "⚠️ Требуется авторизация FAA/LAANC. Действует лимит высоты.",
        "CLASS_D"      to "⚠️ Требуется авторизация FAA/LAANC. Действует лимит высоты.",
        "CLASS_E"      to "✅ Дрон разрешён до 400 футов AGL в Class G под этой зоной — без авторизации.",
        "CLASS_E2"     to "⚠️ Поверхностная зона Class E. Требуется авторизация LAANC для взлёта.",
        "CLASS_E3"     to "✅ Дрон разрешён до 400 футов AGL в Class G под зоной.",
        "CLASS_E4"     to "✅ Дрон разрешён до 400 футов AGL в Class G под зоной.",
        "CLASS_E5"     to "✅ Дрон разрешён ниже 700 футов AGL без авторизации (Class G).",
        "CLASS_E6"     to "✅ Дрон разрешён ниже 1200 футов AGL без авторизации (Class G).",
        "MODE C"       to "ℹ️ Зона транспондера Mode C. Ограничений для дронов нет, но проверьте соседние зоны.",
        "MILITARY_SUA" to "⛔/⚠️ Военная/специальная зона. Prohibited — запрещено. Restricted — в активные часы. MOA/Warning — на свой риск.",
        "PARKS"        to "⛔ Взлёт и посадка в нацпарках США категорически запрещены (FAA + NPS)."
    )

    private val USA_RESTRICTIONS_EN = mapOf(
        "CLASS_A"      to "PROHIBITED. IFR flights only above 18,000 ft. Drones not permitted.",
        "CLASS_B"      to "FAA/LAANC authorization required. Altitude grids apply down to 0 ft at runway.",
        "CLASS_C"      to "FAA/LAANC authorization required. Altitude limit applies.",
        "CLASS_D"      to "FAA/LAANC authorization required. Altitude limit applies.",
        "CLASS_E"      to "Drone permitted up to 400 ft AGL in Class G below this zone — no authorization needed.",
        "CLASS_E2"     to "Class E surface area. LAANC authorization required for takeoff.",
        "CLASS_E3"     to "Drone permitted up to 400 ft AGL in Class G below this zone.",
        "CLASS_E4"     to "Drone permitted up to 400 ft AGL in Class G below this zone.",
        "CLASS_E5"     to "Drone permitted below 700 ft AGL without authorization (Class G).",
        "CLASS_E6"     to "Drone permitted below 1200 ft AGL without authorization (Class G).",
        "MODE C"       to "Mode C transponder zone. No drone restrictions, but check neighboring zones.",
        "MILITARY_SUA" to "Military/Special Use Airspace. Prohibited: no-fly. Restricted: active hours only. MOA/Warning: fly at own risk.",
        "PARKS"        to "Takeoff and landing in US National Parks strictly prohibited (FAA + NPS)."
    )

    // ── OpenAIP (Europe / UK / Australia) ─────────────────────────────────────

    val OPENAIP_FILTERS = mapOf(
        "PROHIBITED" to "Prohibited Zone",
        "RESTRICTED" to "Restricted Zone",
        "DANGER"     to "Danger Zone",
        "CTR"        to "Control Zone (CTR)",
        "ATZ"        to "Aerodrome Zone (ATZ)",
        "TMA"        to "Terminal Area (TMA)",
        "TMZ"        to "Transponder Zone (TMZ)",
        "RMZ"        to "Radio Mandatory Zone (RMZ)",
        "MATZ"       to "Military ATZ (MATZ)",
        "TRA"        to "Temp. Reserved Area",
        "TSA"        to "Temp. Segregated Area",
        "GLIDER"     to "Glider Sector",
        "OTHER"      to "Other Zones"
    )

    private fun openAipColors(keys: Set<String>): Map<String, Int> = keys.associateWith { key ->
        when (key) {
            "PROHIBITED"     -> Color.argb(130, 200, 0, 0)
            "RESTRICTED"     -> Color.argb(130, 255, 80, 0)
            "DANGER"         -> Color.argb(120, 255, 180, 0)
            "CTR", "ATZ"     -> Color.argb(120, 0, 80, 220)
            "TMA"            -> Color.argb(100, 100, 0, 200)
            "TMZ", "RMZ"     -> Color.argb(100, 0, 180, 200)
            "MATZ"           -> Color.argb(120, 150, 0, 150)
            "TRA", "TSA"     -> Color.argb(120, 180, 120, 0)
            "GLIDER"         -> Color.argb(100, 0, 180, 80)
            else             -> Color.argb(100, 120, 120, 120)
        }
    }

    private val OPENAIP_RESTRICTIONS = mapOf(
        "PROHIBITED" to "⛔ Полёты запрещены. Нет исключений для дронов.",
        "RESTRICTED" to "⚠️ Ограниченная зона. Требуется разрешение или активна в определённые часы.",
        "DANGER"     to "⚠️ Опасная зона. Полёт возможен, но на свой риск.",
        "CTR"        to "⚠️ Контрольная зона аэродрома. Требуется разрешение ATC.",
        "ATZ"        to "⚠️ Зона движения аэродрома. Требуется согласование.",
        "TMA"        to "⚠️ Зона подхода. Требуется разрешение.",
        "TMZ"        to "ℹ️ Зона обязательного транспондера.",
        "RMZ"        to "ℹ️ Зона обязательной радиосвязи.",
        "MATZ"       to "⛔ Военная зона ATZ. Требуется разрешение.",
        "TRA"        to "⚠️ Временно зарезервированная зона.",
        "TSA"        to "⛔ Временно выделенная зона. Как правило — военные учения.",
        "GLIDER"     to "⚠️ Зона планеристов. Будьте осторожны.",
        "OTHER"      to "ℹ️ Прочая зона. Уточните ограничения."
    )

    private val OPENAIP_RESTRICTIONS_EN = mapOf(
        "PROHIBITED" to "Flights prohibited. No exceptions for drones.",
        "RESTRICTED" to "Restricted zone. Authorization required or active during certain hours.",
        "DANGER"     to "Danger zone. Flight possible but at own risk.",
        "CTR"        to "Airport control zone. ATC authorization required.",
        "ATZ"        to "Aerodrome traffic zone. Coordination required.",
        "TMA"        to "Terminal maneuvering area. Authorization required.",
        "TMZ"        to "Transponder mandatory zone.",
        "RMZ"        to "Radio mandatory zone.",
        "MATZ"       to "Military ATZ. Authorization required.",
        "TRA"        to "Temporary reserved area.",
        "TSA"        to "Temporary segregated area (typically military exercises).",
        "GLIDER"     to "Glider sector. Exercise caution.",
        "OTHER"      to "Other zone. Verify restrictions."
    )

    // ── Region configs ─────────────────────────────────────────────────────────

    val USA = RegionConfig(
        region = AppRegion.USA,
        availableFilters = USA_FILTERS,
        defaultFilters = setOf("CLASS_B", "CLASS_C", "CLASS_D", "CLASS_E2", "CLASS_E", "PARKS"),
        defaultFilterColors = ::usaColors,
        zoneRestrictions = USA_RESTRICTIONS,
        zoneRestrictionsEn = USA_RESTRICTIONS_EN
    )

    val EUROPE = RegionConfig(
        region = AppRegion.EUROPE,
        availableFilters = OPENAIP_FILTERS,
        defaultFilters = setOf("PROHIBITED", "RESTRICTED", "DANGER", "CTR", "ATZ"),
        defaultFilterColors = ::openAipColors,
        zoneRestrictions = OPENAIP_RESTRICTIONS,
        zoneRestrictionsEn = OPENAIP_RESTRICTIONS_EN
    )

    val UK = RegionConfig(
        region = AppRegion.UK,
        availableFilters = OPENAIP_FILTERS,
        defaultFilters = setOf("PROHIBITED", "RESTRICTED", "DANGER", "CTR", "ATZ", "MATZ"),
        defaultFilterColors = ::openAipColors,
        zoneRestrictions = OPENAIP_RESTRICTIONS,
        zoneRestrictionsEn = OPENAIP_RESTRICTIONS_EN
    )

    val AUSTRALIA = RegionConfig(
        region = AppRegion.AUSTRALIA,
        availableFilters = OPENAIP_FILTERS,
        defaultFilters = setOf("PROHIBITED", "RESTRICTED", "DANGER", "CTR", "ATZ"),
        defaultFilterColors = ::openAipColors,
        zoneRestrictions = OPENAIP_RESTRICTIONS,
        zoneRestrictionsEn = OPENAIP_RESTRICTIONS_EN
    )

    fun forRegion(region: AppRegion): RegionConfig = when (region) {
        AppRegion.USA       -> USA
        AppRegion.EUROPE    -> EUROPE
        AppRegion.UK        -> UK
        AppRegion.AUSTRALIA -> AUSTRALIA
    }
}
