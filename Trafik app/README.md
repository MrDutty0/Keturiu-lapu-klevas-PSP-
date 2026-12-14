# TrafiK – Android UI (Jetpack Compose)

UI layer only. Runs today on fake data (no server, no GPS needed). Open the folder in Android Studio, run `app`.
**Not compiled in the authoring environment** – expect to fix a few small compile errors on first sync.

## What is here
| Area | Files (`app/src/main/java/lt/trafik/app/ui/…`) | Spec |
|---|---|---|
| Home (map, search bar, nearby stops, "I'm travelling on bus No. X", List) | `home/` | M-1, M-11, S-4 |
| Search (From/To, My location, pin, recents/favourites) + Pin picker | `search/` | M-1, M-2, M-6–M-9, S-2, S-3 |
| Journey options (+ time sheet), Journey details | `journeys/` | M-5, S-5, S-12, S-1 |
| Select vehicle, Tracking, Transfer-at-risk / Replan | `ride/` | M-14–M-19, S-11 |
| Stop departures, Line | `stops/`, `lines/` | M-3, M-13 |
| Settings | `settings/` | S-10 |
| Theme, shared components, map placeholder, nav graph, EN + LT strings | `theme/ components/ map/ nav/`, `res/values*/` | M-12 |
| Tier 3 pieces (auto-detect dialog, route-change banner) – off by default | `tier3/` | S-6, S-7, S-9 |
[]()
Out of scope and NOT built: accounts, reports, tickets, step-free switch, iOS.

## Seams (the only things other people plug into)
| Interface | Owner | Fake used now | Where |
|---|---|---|---|
| `ServerApi` | backend | `FakeServerApi` | `data/ServerApi.kt` – every method lists its HTTP route |
| `RideController` + `RideUiState` | in-ride engine | `FakeRideController` | `ride/RideController.kt` |
| `TrafikMap(...)` | map | grey placeholder | `ui/map/TrafikMap.kt` (swap body for MapLibre, keep signature) |
| `LocationRepository` | – | `FakeLocationRepository` | `device/Location.kt` |
| `VehicleDetector` (Tier 3) | engine | no-op | `ui/tier3/Tier3.kt` |

Switches: `app/build.gradle.kts` → `USE_FAKE_API`, `USE_FAKE_LOCATION`, `USE_FAKE_RIDE`, `TIER2`, `TIER3`.
`model/Models.kt` is the spec section 7 entities as `@Serializable` classes – the Ktor server can copy it as is.

## Asks to other roles
* **Backend**: JSON = classes in `Models.kt`. Four additions the screens need: `Leg.lineNumber`, `VehicleInfo` (vehicle + line number, headsign, next stop name, distance), `Departure`, `StopBoard.liveDataAvailable` / `VehiclesSnapshot.liveDataAvailable` (drives the "live data unavailable" notice).
* **Engine**: fill `RideUiState` and call nothing else from the UI. Alerts = `RideUiState.alert`. Notification channel, ongoing notification (S-13), foreground service and sound/vibration are yours – the UI only shows in-app alerts and asks for `POST_NOTIFICATIONS`.

## Deviations / things to confirm with the team
1. Wireframe "Journey options" tags option 2 as LIVE, but its details screen shows a SCHEDULED leg. Implemented the spec rule (6.5.3): LIVE only if **all** vehicle legs are live.
2. When the vehicle is already known (BF-02 flow B) the Details button reads "Start ride assistance" (not "I'm travelling on bus No. X"), because there is nothing left to select.
3. Transfer/alert texts say "line 35" instead of "bus 35" (works for trolleybuses too).
4. Map is a placeholder until the tile source is confirmed (week 1).
