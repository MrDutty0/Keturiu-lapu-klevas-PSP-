package lt.trafik.app.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import lt.trafik.app.model.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** ServerApi over HTTP: the backend's /v1 endpoints (backend/src/main/kotlin/api/AppApi.kt). */
class HttpServerApi(
    private val baseUrl: String,
    private val log: (String) -> Unit = { Log.w("HttpServerApi", it) },
) : ServerApi {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun search(text: String, lang: String): ApiResult<List<SearchResult>> =
        get("/search?q=${encode(text)}&lang=${encode(lang)}")

    override suspend fun nearestStops(point: LatLon): ApiResult<List<NearbyStop>> =
        get("/stops/nearest?lat=${point.lat}&lon=${point.lon}")

    override suspend fun stopBoard(stopId: String): ApiResult<StopBoard> =
        get("/stops/${encode(stopId)}/departures")

    override suspend fun lineDetails(lineId: String): ApiResult<LineDetails> =
        get("/lines/${encode(lineId)}")

    override suspend fun nearbyVehicles(point: LatLon, radiusM: Int): ApiResult<VehiclesSnapshot> =
        get("/vehicles/nearby?lat=${point.lat}&lon=${point.lon}&radius=$radiusM")

    override suspend fun vehiclesOnLine(lineNumber: String): ApiResult<List<VehicleInfo>> =
        get("/vehicles?line=${encode(lineNumber)}")

    override suspend fun vehicle(vehicleId: String): ApiResult<VehicleInfo> =
        get("/vehicles/${encode(vehicleId)}")

    override suspend fun plan(request: JourneyRequest): ApiResult<List<JourneyOption>> =
        post("/journeys", json.encodeToString(request))

    /** Route change notices (Tier 3, S-9) have no server endpoint yet. */
    override suspend fun changes(sinceVersion: Int): ApiResult<ChangeList> =
        ApiResult.Success(ChangeList(sinceVersion, emptyList()))

    private suspend inline fun <reified T> get(path: String): ApiResult<T> =
        exchange(path, body = null) { json.decodeFromString<T>(it) }

    private suspend inline fun <reified T> post(path: String, body: String): ApiResult<T> =
        exchange(path, body) { json.decodeFromString<T>(it) }

    /** Network calls must not run on the main thread, so the whole exchange runs on Dispatchers.IO. */
    private suspend fun <T> exchange(path: String, body: String?, decode: (String) -> T): ApiResult<T> =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(baseUrl + path).openConnection() as HttpURLConnection
                connection.connectTimeout = 5_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                when (val code = connection.responseCode) {
                    HttpURLConnection.HTTP_OK ->
                        ApiResult.Success(decode(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }))
                    HttpURLConnection.HTTP_NOT_FOUND -> ApiResult.Failure(ApiError.NOT_FOUND)
                    else -> {
                        log("HTTP $code for $path")
                        ApiResult.Failure(ApiError.SERVER)
                    }
                }
            } catch (e: IOException) {
                log("No connection for $path: $e")
                ApiResult.Failure(ApiError.OFFLINE)
            } catch (e: SerializationException) {
                log("Unexpected JSON for $path: $e")
                ApiResult.Failure(ApiError.SERVER)
            } finally {
                connection?.disconnect()
            }
        }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
