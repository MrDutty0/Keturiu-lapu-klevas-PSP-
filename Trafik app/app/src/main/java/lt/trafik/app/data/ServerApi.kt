package lt.trafik.app.data

import lt.trafik.app.model.*

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(val error: ApiError) : ApiResult<Nothing>
}

/** What the UI can say to the user. OFFLINE -> "needs internet" message, SERVER -> generic retry. */
enum class ApiError { OFFLINE, SERVER, NOT_FOUND }

/**
 * THE CONTRACT between the app and the Ktor server (spec 5.3 / Figure 2 "ServerApi").
 * The UI only ever talks to this interface:
 *   - FakeServerApi   : sample data from the wireframes (default, no server needed)
 *   - (backend/network owner) : a real implementation, using the route written next to each method
 * Backend: implement these routes and return the JSON of the classes in model/Models.kt.
 * All times are ISO-8601 UTC. All lists are already sorted as described.
 */
interface ServerApi {

    /** GET /search?q={text}&lang={lt|en}   (M-1, M-2). Must match names typed without Lithuanian letters. */
    suspend fun search(text: String, lang: String): ApiResult<List<SearchResult>>

    /** GET /stops/nearest?lat=&lon=   (S-4, Tier 2). Sorted by walking distance, each with next departures. */
    suspend fun nearestStops(point: LatLon): ApiResult<List<NearbyStop>>

    /** GET /stops/{stopId}/departures   (M-13). Sorted by expected time. */
    suspend fun stopBoard(stopId: String): ApiResult<StopBoard>

    /** GET /lines/{lineId}   (M-3). Ordered stops + today's departures from the first stop, per direction. */
    suspend fun lineDetails(lineId: String): ApiResult<LineDetails>

    /** GET /vehicles/nearby?lat=&lon=&radius=   (M-11, M-14). Sorted closest first; fills distanceM. */
    suspend fun nearbyVehicles(point: LatLon, radiusM: Int): ApiResult<VehiclesSnapshot>

    /** GET /vehicles?line={number}   (M-14 "enter a line number"). One entry per vehicle on that line. */
    suspend fun vehiclesOnLine(lineNumber: String): ApiResult<List<VehicleInfo>>

    /** GET /vehicles/{vehicleId}   (BF-03, used by the in-ride engine every 15 s). */
    suspend fun vehicle(vehicleId: String): ApiResult<VehicleInfo>

    /**
     * POST /journeys   (M-4..M-10, M-15, S-5). Sorted by arrival (or departure, latest first for arriveBy).
     * If a leg's times use real-time data, set Leg.isRealtime = true AND Leg.delay = the delay (s) you added,
     * otherwise the app adds the vehicle delay a second time (false "transfer at risk" warnings).
     */
    suspend fun plan(request: JourneyRequest): ApiResult<List<JourneyOption>>

    /** GET /changes?sinceVersion={id}   (Tier 3, S-9). */
    suspend fun changes(sinceVersion: Int): ApiResult<ChangeList>
}
