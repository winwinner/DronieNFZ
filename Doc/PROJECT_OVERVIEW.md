# NFZ Tracker — Полная документация проекта

## Назначение

Android-приложение для пилотов дронов. Отображает на карте зоны ограничения полётов (No-Fly Zones) по данным авиационных властей разных стран. Поддерживает США (FAA), Европу (EASA/OpenAIP), Великобританию (CAA/OpenAIP) и Австралию (CASA/OpenAIP). Помогает быстро определить — можно ли взлетать в текущей точке, какие ограничения действуют, и на какую высоту.

---

## Технологии

| Компонент | Технология |
|---|---|
| Язык | Kotlin |
| UI | Jetpack Compose + Material3 (тёмная тема) |
| Карта | osmdroid 6.1.18 (OpenStreetMap tiles) |
| Данные зон (США) | FAA ArcGIS REST API |
| Данные зон (EU/UK/AU) | OpenAIP API v1 (`api.core.openaip.net`) |
| Геокодирование | Nominatim (OpenStreetMap) |
| Персистентность настроек | SharedPreferences |
| Кэш зон (офлайн) | Файлы в `context.cacheDir` |
| PDF генерация | `android.graphics.pdf.PdfDocument` |
| Виджет | `AppWidgetProvider` + `RemoteViews` |
| Шаринг файлов | `androidx.core.content.FileProvider` |

---

## Структура файлов

```
D:\AG\NFZ\
├── app/src/main/
│   ├── java/com/nfz/tracker/
│   │   ├── MainActivity.kt        — весь UI (Compose), вся логика экранов
│   │   ├── NfzParser.kt           — загрузка/парсинг зон FAA + OpenAIP + офлайн-кэш
│   │   ├── RegionProvider.kt      — AppRegion enum, RegionConfig, RegionConfigs (фильтры/цвета/ограничения по регионам)
│   │   └── NfzWidget.kt           — виджет рабочего стола
│   ├── res/
│   │   ├── layout/widget_nfz.xml  — layout виджета
│   │   └── xml/
│   │       ├── nfz_widget_info.xml      — метаданные виджета (minSize, updatePeriod)
│   │       └── file_provider_paths.xml  — пути для FileProvider (PDF шаринг)
│   ├── assets/
│   │   └── parks.geojson          — локальный GeoJSON нацпарков США
│   └── AndroidManifest.xml
├── Doc/
│   └── PROJECT_OVERVIEW.md        — этот файл
└── gradle-8.4/                    — встроенный Gradle (не трогать)
```

---

## Все реализованные функции

### Карта и навигация

- **Тёмная тема** — инверсия цветов тайлов через `ColorMatrix` (`-1` по каналам RGB + сдвиг 255)
- **GPS-центрирование** — FAB внизу справа. Показывает 5 км радиус вокруг текущей позиции (`BoundingBox ±0.045°`)
- **Слой рельефа (OpenTopoMap)** — второй FAB над кнопкой GPS. Переключает тайловый источник между OSM MAPNIK и OpenTopoMap. Оба режима используют одинаковую тёмную инверсию.
- **Мультитач, зум-кнопки** — стандартные осмдройдовские контролы

### Выбор региона (настройки)

- Кнопка **⚙️** в правом верхнем углу — открывает диалог настроек
- **Выбор страны:** США 🇺🇸, Европа 🇪🇺, Великобритания 🇬🇧, Австралия 🇦🇺
- **Поле OpenAIP API Key** — для регионов EU/UK/AU (ключ сохраняется в SharedPreferences)
- После выбора региона приложение переключается на соответствующий API, обновляет фильтры и цвета зон

### Зоны FAA (США)

- Загружаются автоматически каждые **4 секунды** при zoom ≥ 9.0
- Отображаются как полупрозрачные полигоны с цветным контуром
- При zoom < 9.0 — статус "Приблизьте карту"

**Типы зон:**

| Тип | Источник | Описание |
|---|---|---|
| CLASS_A — CLASS_E6 | FAA ArcGIS (Class_Airspace) | Классы воздушного пространства |
| MODE C | FAA ArcGIS (Class_Airspace) | Зона транспондера |
| MILITARY_SUA | FAA ArcGIS (Special_Use_Airspace) | Военные и специальные зоны |
| PARKS | Локальный `assets/parks.geojson` | Нацпарки США (загружается 1 раз) |

**Данные о каждой зоне (`ZoneInfo`):**

| Поле | Откуда | Описание |
|---|---|---|
| `zoneType` | LOCAL_TYPE (FAA) | CLASS_B, PARKS, MILITARY_SUA... |
| `lowerAlt` | LOWER_VAL + LOWER_UOM (FAA) | Нижняя граница: SFC / "700 ft" / "FL180" |
| `upperAlt` | UPPER_VAL + UPPER_UOM (FAA) | Верхняя граница: UNL / "10000 ft" |
| `laanc` | вычисляется | true для CLASS_B/C/D/E2 |
| `schedule` | TIME_CODE (FAA) | Расписание активности SUA ("H24", "MON-FRI...") |

### Зоны OpenAIP (Европа / Великобритания / Австралия)

- Загружаются по тому же таймеру (4 сек, zoom ≥ 9.0)
- Эндпоинт: `https://api.core.openaip.net/api/airspaces`
- Параметры: `country=XX&geometry={bbox_wkt}&page=0&limit=200`
- Заголовок авторизации: `x-openaip-api-key: <ключ>`
- Страны: `DE`, `FR`, `ES`... (Европа), `GB` (UK), `AU` (Австралия)

**Типы зон (OpenAIP integer type → внутренний ключ):**

| OpenAIP type | Ключ | Описание |
|---|---|---|
| 1 | RESTRICTED | Restricted Zone |
| 2 | DANGER | Danger Zone |
| 3 | PROHIBITED | Prohibited Zone |
| 4 | CTR | Control Zone |
| 5 | TMZ | Transponder Mandatory Zone |
| 6 | RMZ | Radio Mandatory Zone |
| 7 | TMA | Terminal Maneuvering Area |
| 8 | TRA | Temporary Reserved Area |
| 9 | TSA | Temporary Segregated Area |
| 13 | ATZ | Aerodrome Traffic Zone |
| 14 | MATZ | Military ATZ |
| 21 | GLIDER | Glider Sector |

**Офлайн-кэш:**
- FAA: `cacheDir/nfz_airspace_last.json`, `cacheDir/nfz_sua_last.json`
- OpenAIP: `cacheDir/nfz_openaip_last.json`
- При ошибке сети — автоматически подгружается кэш

### Поиск адреса

- Поле поиска вверху экрана
- **Автодополнение** (Nominatim API) — срабатывает через 500 мс после остановки ввода, показывает до 5 подсказок в `DropdownMenu`
- Кнопка **✕** — очистка поля
- При выборе/поиске — zoom на 5 км радиус вокруг результата
- Кнопка **ℹ️** — справочное окно с описанием всех классов зон (зависит от выбранного региона)

### Фильтры зон

- Кнопка **"Фильтры (N)"** — открывает диалог управления классами
- Для каждого класса: чекбокс включения + цветной кружок
- Нажатие на кружок открывает **отдельный диалог выбора цвета**:
  - HSV color wheel (круговая палитра)
  - Слайдер яркости (V в HSV)
  - Превью цвета + отображение RGB/HEX
- Настройки (активные фильтры + цвета) **сохраняются в SharedPreferences** → переживают перезапуск
- При смене региона фильтры и цвета сбрасываются к дефолтным для нового региона
- Ключи: `enabled_filters`, `filter_colors` (+ суффикс `_<region>` для разделения)

### Кнопка "Мои зоны"

- Проверяет зоны в **центре текущего вида карты**
- Если установлена **точка взлёта** — проверяет её
- Для каждой зоны показывает карточку:
  - Название зоны
  - Тип (CLASS_B, CTR, PROHIBITED и т.д.)
  - Диапазон высот в **метрах**: `SFC — 3048 m`
  - `✅ LAANC авторизация доступна` (для CLASS_B/C/D/E2, только USA)
  - `🕐 Расписание: H24` (для SUA с TIME_CODE)
  - Краткое ограничение для дрона
- Если зон нет — сообщение об открытом Class G (или открытом небе)
- **Обновляет виджет** рабочего стола (`pushWidgetUpdate`)

### Точка взлёта

- Кнопка **📍 Взлёт** — устанавливает `Marker` osmdroid в центре текущего вида
- Повторное нажатие → **📍 Убрать** — удаляет маркер
- "Мои зоны" и "Экспорт" автоматически используют точку взлёта (если установлена) вместо центра карты
- *Не сохраняется между перезапусками* (in-memory)

### Экспорт отчёта (PDF)

- Кнопка **📤 Экспорт**
- Проверяет зоны в текущей точке, генерирует PDF через `PdfDocument`:
  - Дата и время
  - Координаты точки проверки
  - Список зон: тип, высоты **в метрах**, LAANC, расписание, ограничение
  - Подвал с disclamer'ом о NOTAMs
- **Весь текст в PDF на английском языке** (ограничение `Canvas.drawText` — не поддерживает emoji/кириллицу)
- PDF сохраняется в `cacheDir/nfz_report.pdf`
- Шаринг через `FileProvider` → `Intent.ACTION_SEND` (почта, Telegram, Google Drive и т.д.)

### Виджет рабочего стола

- Добавляется через "Виджеты" лаунчера → "NFZ Tracker"
- Показывает статус последней проверки "Мои зоны":
  - `Открытое небо` — нет ограниченных зон
  - `[Название зоны] +N` — найдены зоны
- Время последнего обновления
- Нажатие открывает приложение
- Обновляется при каждом нажатии "Мои зоны"
- Фон: `#FF1A1A2E` (тёмно-синий, непрозрачный)

---

## API-эндпоинты

| Назначение | URL |
|---|---|
| Воздушное пространство (США) | `https://services6.arcgis.com/ssFJjBXIUyZDrSYZ/arcgis/rest/services/Class_Airspace/FeatureServer/0/query` |
| Военные зоны (США, SUA) | `https://services6.arcgis.com/ssFJjBXIUyZDrSYZ/arcgis/rest/services/Special_Use_Airspace/FeatureServer/0/query` |
| Зоны EU/UK/AU | `https://api.core.openaip.net/api/airspaces` |
| Геокодирование | `https://nominatim.openstreetmap.org/search` |
| Тайлы карты (стандарт) | OpenStreetMap MAPNIK (osmdroid) |
| Тайлы рельефа | `https://tile.opentopomap.org/{z}/{x}/{y}.png` |

**Параметры FAA-запросов:**
```
geometry=lonMin,latMin,lonMax,latMax
geometryType=esriGeometryEnvelope
inSR=4326
spatialRel=esriSpatialRelIntersects
outFields=OBJECTID,NAME,LOCAL_TYPE,LOWER_VAL,UPPER_VAL,LOWER_UOM,UPPER_UOM  (airspace)
outFields=OBJECTID,NAME,TYPE_CODE,TIME_CODE                                  (SUA)
f=geojson
```

**Параметры OpenAIP-запросов:**
```
country=XX         (напр. DE, GB, AU)
geometry=POLYGON((...))   (WKT bbox)
page=0
limit=200
Header: x-openaip-api-key: <ключ>
```

---

## Константы и ключи

```kotlin
// MainActivity.kt (package-level)
RADIUS_5KM_DEG = 0.045        // ~5 км в градусах для BoundingBox

// SharedPreferences (PREFS_NAME = "nfz_prefs")
KEY_FILTERS      = "enabled_filters"   // Set<String> — активные классы зон
KEY_COLORS       = "filter_colors"     // String (JSON) — цвет каждого класса
KEY_REGION       = "selected_region"   // String — текущий регион (usa/europe/uk/australia)
KEY_OPENAIP_KEY  = "openaip_api_key"   // String — ключ OpenAIP API

// Виджет в SharedPreferences:
"widget_status"  // String — текст статуса
"widget_time"    // String — "Обновлено: HH:mm"

// FileProvider authority:
"${applicationId}.fileprovider"   // = "com.nfz.tracker.fileprovider"
```

---

## Сборка и установка

**Требования:**
- JDK: `C:\Program Files\Android\Android Studio\jbr`
- ADB: `C:\Users\Winwi\AppData\Local\Android\Sdk\platform-tools\adb.exe`
- `compileSdk = 34`, `minSdk = 24`, Kotlin `jvmTarget = "17"`, compose ext `1.5.8`

**Bash команды:**
```bash
export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"
export PATH="$JAVA_HOME/bin:$PATH"
cd /d/AG/NFZ

# Сборка
./gradlew assembleDebug

# Установка (device ID: 38291FDJG00AZK)
/c/Users/Winwi/AppData/Local/Android/Sdk/platform-tools/adb.exe install -r app/build/outputs/apk/debug/app-debug.apk

# Запуск
/c/Users/Winwi/AppData/Local/Android/Sdk/platform-tools/adb.exe shell am start -n com.nfz.tracker/.MainActivity
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

---

## Известные ограничения

| Ограничение | Причина |
|---|---|
| OpenAIP требует API key | Бесплатный ключ — на сайте openaip.net |
| PDF текст на английском/латинице | `Canvas.drawText` не поддерживает emoji и кириллицу |
| Расписание SUA — сырой `TIME_CODE` | Парсинг расписаний не реализован |
| Точка взлёта не сохраняется | In-memory состояние Compose |
| Высоты иногда UNL/SFC | Данные приходят такими из FAA/OpenAIP |
| Rate limit FAA API | При HTTP 429 — ждать ~60 сек |
| OpenAIP: страны EU запрашиваются по одной | Bbox ограничен одной страной за раз |
