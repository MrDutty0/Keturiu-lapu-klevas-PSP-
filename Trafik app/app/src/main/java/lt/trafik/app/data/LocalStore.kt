package lt.trafik.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.Clock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import lt.trafik.app.model.*
import java.util.UUID

/**
 * Everything stored on the phone, no account (S-1, S-2, S-10). Works offline.
 * Screens only use this interface; the Prefs implementation can be swapped for Room later.
 */
interface LocalStore {
    val favourites: StateFlow<List<Favourite>>
    val recents: StateFlow<List<RecentSearch>>        // newest first, max 20
    val settings: StateFlow<Settings>

    fun toggleFavourite(type: FavouriteType, name: String, refId: String? = null, place: Place? = null)
    fun addRecent(text: String, type: SearchResultType, refId: String? = null, place: Place? = null)
    fun updateSettings(transform: (Settings) -> Settings)

    /** Location rationale is shown once ("ask only when first needed"). */
    var locationPermissionAsked: Boolean
}

fun List<Favourite>.has(type: FavouriteType, refId: String? = null, place: Place? = null): Boolean =
    any { it.type == type && it.refId == refId && it.place?.lat == place?.lat && it.place?.lon == place?.lon }

class PrefsLocalStore(context: Context) : LocalStore {
    private val prefs = context.getSharedPreferences("trafik", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val favSer = ListSerializer(Favourite.serializer())
    private val recentSer = ListSerializer(RecentSearch.serializer())

    private fun <T> load(key: String, ser: KSerializer<List<T>>): List<T> =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() } ?: emptyList()

    private val _fav = MutableStateFlow(load("favourites", favSer))
    private val _recent = MutableStateFlow(load("recents", recentSer))
    private val _settings = MutableStateFlow(
        prefs.getString("settings", null)?.let { runCatching { json.decodeFromString(Settings.serializer(), it) }.getOrNull() }
            ?: Settings()
    )

    override val favourites: StateFlow<List<Favourite>> = _fav.asStateFlow()
    override val recents: StateFlow<List<RecentSearch>> = _recent.asStateFlow()
    override val settings: StateFlow<Settings> = _settings.asStateFlow()

    override fun toggleFavourite(type: FavouriteType, name: String, refId: String?, place: Place?) {
        val current = _fav.value
        val existing = current.firstOrNull { it.type == type && it.refId == refId && it.place?.lat == place?.lat && it.place?.lon == place?.lon }
        _fav.value = if (existing != null) current - existing
        else listOf(Favourite(UUID.randomUUID().toString(), type, name, refId, place, Clock.System.now())) + current
        prefs.edit().putString("favourites", json.encodeToString(favSer, _fav.value)).apply()
    }

    override fun addRecent(text: String, type: SearchResultType, refId: String?, place: Place?) {
        val entry = RecentSearch(text, type, refId, place, Clock.System.now())
        val rest = _recent.value.filterNot { it.type == type && it.refId == refId && it.place?.lat == place?.lat && it.place?.lon == place?.lon }
        _recent.value = (listOf(entry) + rest).take(20)
        prefs.edit().putString("recents", json.encodeToString(recentSer, _recent.value)).apply()
    }

    override fun updateSettings(transform: (Settings) -> Settings) {
        _settings.value = transform(_settings.value)
        prefs.edit().putString("settings", json.encodeToString(Settings.serializer(), _settings.value)).apply()
    }

    override var locationPermissionAsked: Boolean
        get() = prefs.getBoolean("locationAsked", false)
        set(v) { prefs.edit().putBoolean("locationAsked", v).apply() }
}
