# DriveDeck

**DriveDeck** is a lightweight, 100%-free Android car dashboard and Car Home Launcher built specifically for landscape aftermarket Android head units (such as 1280×720 Dellson car panels).

It runs with **zero Google Play Services**, zero paid APIs, and minimal memory/APK overhead (**~12.5 MB** R8-minified `arm64-v8a` release APK).

---

## Features

### Themes & Cockpit Layouts
- **Volt Drive:** Full-bleed dark navigation map with floating thin-weight speed readout, acid-lime (`#D4FF3F`) accents, unified bottom media/action dock, and translucent Trips overlay.
- **Classic Dark & Classic Light:** 3-column car dashboard (Speedometer & Trip | Map / Trip / Weather / Compass switcher | Now Playing) with full Day/Night token support.
- **Focus Mode:** High-contrast OLED-friendly simplified night-drive display with large clock, temperature, speed, media controls, and quick map jump.
- **Car Display Scaling:** Built-in DPI scaling (`Standard`, `Large +31%` default for 720p car panels, `XL +49%`) switchable live in Settings.

### Navigation & Offline Maps
- **MapLibre Native Android (`11.11.0`):** Hardware-accelerated vector maps with 35° tilted 3D follow-car camera and full-screen map HUD.
- **Online & Offline Maps:** Uses OpenFreeMap online tiles by default, or switches to a local **Protomaps `pakistan.pmtiles`** archive for 100% offline driving with no internet connection.
- **Split-Screen Search & Routing:** Address/POI search via Photon/Nominatim, Home/Work/Fuel/Food shortcuts, live route preview, and turn-by-turn navigation via OpenRouteService (with OSRM fallback).
- **Smooth Real-Car Map Gliding (`MapGlideEngine`):** 60 FPS `Choreographer`-driven interpolation with EMA GPS cadence smoothing and gentle velocity dead-reckoning — stays smooth even on real car GPS pucks with jittery intervals or head units that disable Android system animations.

### Speedometer, Telemetry & Trips
- **7 Speedometer Styles:** Arc ring, Classic needle, Digital minimal, Segmented ring, Half dial, Rising bars, and Limit focus (long-press the speedometer or pick from Settings).
- **Speed Limit Sign & Road Name:** Live speed-limit lookup via Overpass OSM tags with manual speed-limit override and over-limit visual alert.
- **Drift-Free GPS & Trip Logger:** Filters noisy fixes (`> 20 m`), clamps stationary drift to `0 km/h`, tracks moving/stopped time, saves trips to a lightweight flat TSV log, flags GPS speed spikes (`≥ 180 km/h`), and presents dual-theme Trips screens.

### Media, Volume & Launcher
- **Universal Media Control:** Controls Spotify, YouTube Music, local players, and aftermarket car Bluetooth music apps via `MediaSessionManager` + AVRCP/legacy car broadcast fallback + media key dispatch, complete with full-screen player and Queue view.
- **Real-Time Hardware Volume Sync:** Keeps on-screen volume controls synchronized with physical steering-wheel and panel volume buttons.
- **Installed Apps Drawer & Car Home Launcher:** Registered as a `HOME` / `CAR_MODE` launcher with a searchable app drawer and quick access to Phone and Android system settings.
- **Scale-Proof Animations (`UiAnimator`):** All UI transitions, gauges, and compass rotation run on `Choreographer` + monotonic wall clock, so animations remain 60 FPS even when a car panel ships with `Animator duration scale = 0x`.

---

## Tech Stack

| Layer | Technology |
| --- | --- |
| Language | Kotlin (`2.4.20`, JVM 17) |
| UI | Android XML Views + ViewBinding + custom Canvas views (zero Compose overhead) |
| Maps | MapLibre Native Android `11.11.0` (OpenFreeMap online + PMTiles v3/v4 offline) |
| Location | Android `LocationManager` + `GnssStatus` (zero Play Services) |
| Networking | Standard `HttpURLConnection` + `org.json` on background executors |
| Persistence | `SharedPreferences` + flat TSV trip log (`drivedeck_trips.tsv`) |
| Min / Target / Compile SDK | API 26 / API 35 / API 36 |
| Testing | JUnit 4 (`4.13.2`) |

---

## Project Structure

```text
app/src/main/java/com/drivedeck/
├── service/
│   └── DriveDeckService.kt          # Foreground service owning live sources & emitting DashboardState
├── sources/
│   ├── BluetoothSource.kt           # Paired/connected Bluetooth phone state
│   ├── GpsFilter.kt                 # Accuracy filter, EMA speed smoothing, sticky heading
│   ├── LocationSource.kt            # Android LocationManager + GnssStatus listener
│   ├── MediaSource.kt               # MediaSession + car Bluetooth broadcast + media-key fallback
│   ├── RouteMath.kt                 # Polyline slicing, off-route detection, ETA math
│   ├── RouteSource.kt               # Photon/Nominatim search & ORS/OSRM routing
│   ├── SpeedLimitSource.kt          # Overpass speed limit & road name lookup
│   ├── TripStats.kt                 # Drift-free trip odometer, moving/stopped time
│   └── WeatherSource.kt             # Open-Meteo current weather, hourly forecast & sunset
├── state/
│   └── DashboardState.kt            # Immutable UI snapshot data classes
├── storage/
│   ├── PrefsStore.kt                # Theme, display scale, speedometer style, active trip, API key
│   ├── RecentPlacesStore.kt         # Recent destinations, Home & Work shortcuts
│   └── TripLogStore.kt              # Flat TSV saved trip history
├── ui/
│   ├── DashboardActivity.kt         # Single landscape launcher Activity
│   ├── DashboardRenderer.kt         # Stateless snapshot-to-view binder
│   ├── AppTheme.kt                  # Classic Dark, Classic Light, Volt Drive
│   ├── UiScale.kt                   # Resolution-aware car display scaling
│   ├── anim/UiAnimator.kt           # Choreographer-backed scale-proof UI animator
│   ├── map/                         # MapController, MapGlideEngine, MapStyleProvider, CarPuckBitmapFactory
│   ├── overlays/                    # Apps, Focus, Music, Volt Music, Reset, Search, Settings, Speedo Picker, Trips, Dialogs
│   └── views/                       # SpeedometerView (7 styles), CompassView, SpeedLimitSignView, VoltOrbView, VinylPlaceholderView
└── util/
    ├── AppLauncherHelper.kt         # Dialer, Settings, Bluetooth music & installed app launching
    ├── GeoMath.kt                   # Haversine distance, forward bearing, cardinal helpers
    └── VolumeController.kt          # Real-time hardware + UI STREAM_MUSIC sync
```

---

## Building & Testing

### Prerequisites
- JDK 17 or 21 (Gradle `8.14.4` requires Java ≤ 21)
- Android SDK Platform 36 (`compileSdk = 36`)

### Optional Routing API Key
DriveDeck works out of the box using the free OSRM demo router. For higher reliability and rate limits, add a free [OpenRouteService](https://openrouteservice.org/) key (2,000 req/day) either inside **Settings → Routing key** or in `local.properties`:

```properties
ORS_API_KEY=your_openrouteservice_api_key
```

### Gradle Commands

```powershell
# Run JVM unit tests
.\gradlew.bat testDebugUnitTest

# Build debug APKs (split by ABI: arm64-v8a, armeabi-v7a, x86_64)
.\gradlew.bat assembleDebug

# Build R8-minified release APKs (split by ABI)
.\gradlew.bat assembleRelease
```

Release ABI APKs are generated in `app/build/outputs/apk/release/`:
- `app-arm64-v8a-release.apk` — 64-bit ARM car panels (~12.5 MB)
- `app-armeabi-v7a-release.apk` — 32-bit ARM car panels
- `app-x86_64-release.apk` — Desktop Android emulator

> **Note:** Release builds currently use the debug keystore in `app/build.gradle.kts` for convenient sideloading onto a personal car head unit. Configure a dedicated release keystore before publishing publicly.

---

## Offline Maps Setup (`pakistan.pmtiles`)

1. Extract a regional archive using the [Protomaps CLI](https://docs.protomaps.com/pmtiles/cli):
   ```bash
   pmtiles extract https://build.protomaps.com/<YYYYMMDD>.pmtiles pakistan.pmtiles --bbox=60.8,23.6,77.9,37.2
   ```
2. Install and open DriveDeck once on your car panel so Android creates its app directory.
3. Copy `pakistan.pmtiles` to the device:
   - **Release build (`com.drivedeck`):**
     `/storage/emulated/0/Android/data/com.drivedeck/files/maps/pakistan.pmtiles`
   - **Debug build (`com.drivedeck.debug`):**
     `/storage/emulated/0/Android/data/com.drivedeck.debug/files/maps/pakistan.pmtiles`
4. Open **Settings → Map & driving** and toggle **Map source** to **Offline**.

---

## Unit Tests

Pure JVM tests live in `app/src/test/java/com/drivedeck/`:
- `GeoMathTest` — haversine distance, forward bearing, cardinal conversion
- `GpsFilterTest` — accuracy rejection, stationary clamping, sticky heading, displacement fallback
- `TripStatsTest` — drift-free odometer, moving vs stopped time, speed spikes
- `RouteMathTest` — route slicing, remaining distance/ETA, off-route threshold
- `MapGlideEngineTest` — 60 FPS glide interpolation, EMA cadence adaptation, velocity coasting, shortest-arc rotation
- `MediaFormatterTest` — track/artist formatting and Bluetooth fallback handling
- `Phase5SourcesTest` — speed limit & weather parsing
