# Dronie NFZ Tracker

Android app for drone pilots — displays **No-Fly Zones** on an interactive map with real-time airspace data.

Supports **USA** (FAA), **Europe** (EASA), **United Kingdom** (CAA), and **Australia** (CASA).

## Screenshots

> *Coming soon*

## Features

- **Dark map** with OpenStreetMap tiles + optional terrain layer (OpenTopoMap)
- **Real-time NFZ overlay** — airspace polygons with color-coded zones
- **Multi-region support:**
  - 🇺🇸 USA — FAA ArcGIS API (Class A–E, Mode C, Military/SUA, National Parks)
  - 🇪🇺 Europe / 🇬🇧 UK / 🇦🇺 Australia — OpenAIP API (CTR, ATZ, TMA, Restricted, Prohibited, Danger, etc.)
- **Region selector** in Settings with OpenAIP API key input
- **Zone filters** — toggle zone types on/off, customize colors (HSV picker)
- **"My Zones"** — tap to check restrictions at any point on the map
- **Address search** with autocomplete (Nominatim / OpenStreetMap)
- **Takeoff point** marker — pin a location and check its airspace
- **PDF report export** — generates an English-language report with coordinates, zones, altitudes, and restrictions
- **Home screen widget** — shows last checked zone status
- **Offline cache** — previously loaded zones available without internet

## Tech Stack

| Component | Technology |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose + Material3 |
| Map | osmdroid 6.1.18 (OpenStreetMap) |
| Airspace data (USA) | FAA ArcGIS REST API |
| Airspace data (EU/UK/AU) | OpenAIP API v1 |
| Geocoding | Nominatim (OpenStreetMap) |
| PDF generation | `android.graphics.pdf.PdfDocument` |

## Install

1. Download the latest APK from [Releases](https://github.com/winwinner/DronieNFZ/releases)
2. Install on Android 7.0+ (minSdk 24)
3. Grant location permission for GPS features

For EU/UK/AU regions — get a free API key at [openaip.net](https://www.openaip.net/) and enter it in Settings.

## Build from source

```bash
# Requirements: JDK 17+ (Android Studio JBR recommended)
export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"

# Build
./gradlew assembleDebug

# APK output
app/build/outputs/apk/debug/app-debug.apk
```

## Project Structure

```
app/src/main/java/com/nfz/tracker/
├── MainActivity.kt      — UI (Compose), all screens and logic
├── NfzParser.kt         — FAA + OpenAIP data loading, parsing, caching
├── RegionProvider.kt    — Region configs (filters, colors, restrictions)
└── NfzWidget.kt         — Home screen widget
```

## License

This project is provided as-is for educational and personal use.

## Disclaimer

This app is **not a substitute** for official aeronautical charts or NOTAMs. Always verify airspace restrictions through official sources before flying.
