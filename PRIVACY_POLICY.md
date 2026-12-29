# Privacy Policy — DriveDeck

**Effective Date:** December 29, 2026

DriveDeck ("the App") is a lightweight, privacy-first Android car dashboard and launcher. DriveDeck does **not** require an account, does **not** include Google Play Services, does **not** display ads, and does **not** collect, sell, or upload your personal data to any developer-owned server.

---

## 1. Data We Process & Why

All core processing happens locally on your Android head unit or device:

- **Precise Location (GPS):** Used locally to display your live speed, heading, altitude, map position, active route progress, and trip odometer. When the foreground GPS service is active, location is updated continuously while driving so speed and trip distance remain accurate.
- **Trip History & Saved Places:** Your current trip, saved trip history (`drivedeck_trips.tsv`), recent destinations, and Home/Work shortcuts are stored **exclusively on your device** in private app storage.
- **Installed Apps List (`QUERY_ALL_PACKAGES`):** Used strictly on-device to populate the Car Home Launcher's **Apps Drawer**, launch installed apps you tap, and locate your car panel's built-in Bluetooth Music player. Your list of installed apps is never transmitted off the device.
- **Media & Notification Access (`NotificationListenerService`):** Used strictly to read active media sessions (e.g., Spotify, YouTube Music) and transport/Bluetooth playback metadata (song title, artist, album art, queue, and playback controls). DriveDeck does **not** read, log, store, or transmit personal messages, emails, or non-media notifications.
- **Bluetooth Status (`BLUETOOTH_CONNECT`):** Used strictly on-device to detect whether a phone is paired/connected for the dashboard status indicator.
- **Device & Audio Diagnostics:** Information shown in **Settings → About device** (device model, Android version, screen dimensions, audio stream ranges, and detected car/Bluetooth packages) is displayed locally on your screen for troubleshooting and is never sent anywhere automatically.

---

## 2. Third-Party Services (Online Features Only)

DriveDeck has **no backend server** of its own. When your device is connected to the internet and you use online features, the App makes direct requests from your device to the following independent, free third-party services:

| Feature | Third-Party Service | Data Sent in Request |
| --- | --- | --- |
| Online Map Tiles | OpenFreeMap (`tiles.openfreemap.org`) | Standard map tile coordinates (skipped completely when **Offline Map** mode is enabled) |
| Place & POI Search | Photon / Nominatim (OpenStreetMap) | Your search query and approximate coordinates to bias nearby results |
| Turn-by-Turn Routing | OpenRouteService (`api.openrouteservice.org`) or OSRM demo server | Origin and destination coordinates (plus your optional ORS API key if configured) |
| Road Name & Speed Limits | Overpass API (OpenStreetMap) | Current coordinates to look up public OSM road/speed-limit tags |
| Live Weather | Open-Meteo (`api.open-meteo.com`) | Rounded current coordinates for temperature, forecast, and sunset |

These services operate under their own privacy policies. If you enable **Offline Map** mode (using a local `.pmtiles` file) and disconnect from the internet, DriveDeck operates offline without making network requests.

---

## 3. Permissions Summary

| Permission | Purpose |
| --- | --- |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Live GPS speed, map position, heading, and trip tracking |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_LOCATION` | Keep GPS trip & navigation tracking accurate while driving |
| `POST_NOTIFICATIONS` | Display the required ongoing foreground-service status notification |
| `INTERNET` / `ACCESS_NETWORK_STATE` | Optional online maps, search, routing, speed limits, and weather |
| `BLUETOOTH` / `BLUETOOTH_CONNECT` | Show phone Bluetooth connection status |
| `QUERY_ALL_PACKAGES` | Show and launch installed apps in the Car Home Launcher drawer |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Display and control active media/Bluetooth playback |
| `RECEIVE_BOOT_COMPLETED` | Optional auto-launch when your car panel boots up |

---

## 4. Data Storage, Retention & Deletion

- All preferences, trip logs, recent searches, Home/Work addresses, and optional routing API keys remain **only on your device**.
- You can delete your data at any time:
  - **Trip history:** Open **Trips → Clear log** (or **Save and reset trip** for the current drive).
  - **Recent searches:** Open **Search → Clear**.
  - **All app data:** Uninstall DriveDeck or clear app storage in Android Settings.

---

## 5. Analytics, Tracking & Advertising

DriveDeck contains **no** third-party advertising SDKs, **no** analytics/telemetry trackers, **no** crash-reporting uploads, and **no** cross-app user tracking.

---

## 6. Children's Privacy

DriveDeck is a vehicle dashboard utility intended for licensed drivers and is not directed to children under 13. Because the App collects no personal data on any server, it does not knowingly collect personal information from children.

---

## 7. Changes to This Policy

This Privacy Policy may be updated as DriveDeck adds new features or permissions. Any updates will be reflected in this document with a revised effective date.

---

## 8. Contact

If you have questions about this Privacy Policy or how DriveDeck handles data, please contact the developer at [hashim.ahmad531@gmail.com](mailto:hashim.ahmad531@gmail.com).
