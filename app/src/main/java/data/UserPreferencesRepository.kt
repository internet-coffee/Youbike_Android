package data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import java.io.IOException

private const val TAG = "UserPreferencesRepo"

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "user_preferences")

class UserPreferencesRepository(private val context: Context) {

    private val favoriteStationsKey = stringPreferencesKey("favorite_stations_json")

    val favoriteStations: Flow<List<StationInfo>> = context.dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { it.decodeFavorites() }

    suspend fun toggleFavorite(station: StationInfo) {
        context.dataStore.edit { prefs ->
            val current = prefs.decodeFavorites()
            val updated =
                if (current.any { it.stationNo == station.stationNo }) {
                    current.filterNot { it.stationNo == station.stationNo }
                } else {
                    current + station
                }
            prefs[favoriteStationsKey] = commonJson.encodeToString(updated)
        }
    }

    private fun Preferences.decodeFavorites(): List<StationInfo> =
        this[favoriteStationsKey]?.let { json ->
            try {
                commonJson.decodeFromString<List<StationInfo>>(json)
            } catch (e: SerializationException) {
                Log.w(TAG, "Failed to decode favorite stations", e)
                emptyList()
            }
        } ?: emptyList()
}