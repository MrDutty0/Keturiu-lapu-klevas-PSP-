package lt.trafik.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import lt.trafik.app.model.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * [ServerApi] over HTTP to the Ktor backend (backend/src/main/kotlin/app/AppRouting.kt).
 * [baseUrl] e.g. "http://10.0.2.2:8080" (emulator -> this PC). No extra libraries: HttpURLConnection + kotlinx.serialization.
 * Errors: no connection -> OFFLINE, 404 -> NOT_FOUND, anything else (incl. 503 "timetable still loading") -> SERVER.
 */
class HttpServerApi(
    private val baseUrl: String,
    private val timeoutMs: Int = 15_000,
) : ServerApi {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    override suspend fun search(text: String, lang: String) =
        get("/search?q=${enc(text)}&lang=${enc(lang)}", ListSerializer(SearchResult.serializer()))

    override suspend fun nearestStops(point: LatLon) =
        get("/stops/nearest?lat=${point.lat}&lon=${point.lon}", ListSerializer(NearbyStop.serializer()))

    override suspend fun stopBoard(stopId: String) =
        get("/stops/${enc(stopId)}/departures", StopBoard.serializer())

    override suspend fun lineDetails(lineId: String) =
        get("/lines/${enc(lineId)}", LineDetails.serializer())

    override suspend fun nearbyVehicles(point: LatLon, radiusM: Int) =
        get("/vehicles/nearby?lat=${point.lat}&lon=${point.lon}&radius=$radiusM", VehiclesSnapshot.serializer())

    override suspend fun vehiclesOnLine(lineNumber: String) =
        get("/vehicles?line=${enc(lineNumber)}", ListSerializer(VehicleInfo.serializer()))

    override suspend fun vehicle(vehicleId: String) =
        get("/vehicles/${enc(vehicleId)}", VehicleInfo.serializer())

    override suspend fun plan(request: JourneyRequest) =
        call("POST", "/journeys", json.encodeToString(JourneyRequest.serializer(), request),
            ListSerializer(JourneyOption.serializer()))

    override suspend fun changes(sinceVersion: Int) =
        get("/changes?sinceVersion=$sinceVersion", ChangeList.serializer())

    private suspend fun <T> get(path: String, serializer: KSerializer<T>) = call("GET", path, null, serializer)

    private suspend fun <T> call(method: String, path: String, body: String?, serializer: KSerializer<T>): ApiResult<T> =
        withContext(Dispatchers.IO) {
            val connection = try {
                URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
            } catch (e: IOException) {
                return@withContext ApiResult.Failure(ApiError.OFFLINE)
            }
            try {
                connection.requestMethod = method
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                connection.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                when (val code = connection.responseCode) {
                    in 200..299 -> {
                        val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        ApiResult.Success(json.decodeFromString(serializer, text))
                    }
                    404 -> ApiResult.Failure(ApiError.NOT_FOUND)
                    else -> ApiResult.Failure(ApiError.SERVER).also { android.util.Log.w(TAG, "$method $path -> $code") }
                }
            } catch (e: IOException) {
                android.util.Log.w(TAG, "$method $path failed: ${e.message}")
                ApiResult.Failure(ApiError.OFFLINE)
            } catch (e: kotlinx.serialization.SerializationException) {
                android.util.Log.e(TAG, "$method $path: bad JSON", e)
                ApiResult.Failure(ApiError.SERVER)
            } catch (e: IllegalArgumentException) {
                android.util.Log.e(TAG, "$method $path: bad JSON", e)
                ApiResult.Failure(ApiError.SERVER)
            } finally {
                connection.disconnect()
            }
        }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private companion object { const val TAG = "HttpServerApi" }
}
