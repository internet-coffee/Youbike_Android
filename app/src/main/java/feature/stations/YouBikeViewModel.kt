package feature.stations

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.android.youbike.R
import data.StationInfo
import data.StationRequest
import data.UserPreferencesRepository
import data.VehicleInfo
import data.YouBikeApi
import data.YouBikeApiService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

private const val MAX_RESULTS = 100
private const val VEHICLE_BATCH_SIZE = 20

private data class SearchIndex(
    val info: StationInfo,
    val searchKey: String
)

@Immutable
data class StationResult(
    val info: StationInfo,
    val isFavorite: Boolean = false,
    val availableBikes: Int? = null,
    val availableEBikes: Int? = null,
    val emptySpaces: Int? = null
)

@Immutable
data class YouBikeUiState(
    val searchResults: List<StationResult> = emptyList(),
    val favoriteStations: List<StationResult> = emptyList(),
    val isSearching: Boolean = false,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: UiText? = null,
    val toastMessage: UiText? = null,
    val currentQuery: String = ""
)

private inline fun <T> suspendRunCatching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

@OptIn(FlowPreview::class)
class YouBikeViewModel(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val api: YouBikeApiService,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val _uiState = MutableStateFlow(YouBikeUiState())
    val uiState: StateFlow<YouBikeUiState> = _uiState.asStateFlow()

    @Volatile
    private var allStationsCache: List<StationInfo>? = null

    @Volatile
    private var stationIdMap: Map<String, StationInfo> = emptyMap()

    @Volatile
    private var searchableIndex: List<SearchIndex> = emptyList()

    private val stationsMutex = Mutex()
    private var searchJob: Job? = null

    /** 已知的車輛即時資料(stationNo -> VehicleInfo) */
    private val availability = MutableStateFlow<Map<String, VehicleInfo>>(emptyMap())

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                YouBikeViewModel(
                    userPreferencesRepository = UserPreferencesRepository(app),
                    api = YouBikeApi.retrofitService
                )
            }
        }
    }

    init {
        // 收藏清單 = DataStore + 已知車輛資料
        viewModelScope.launch {
            combine(userPreferencesRepository.favoriteStations, availability) { favs, vehicles ->
                favs to vehicles
            }.collect { (favs, vehicles) ->
                val favIds = favs.mapTo(HashSet()) { it.stationNo }
                _uiState.update { state ->
                    state.copy(
                        favoriteStations = favs.map { it.toResult(true, vehicles[it.stationNo]) },
                        // 搜尋結果的 isFavorite 也由這裡同步,toggleFavorite 不必再手動 copy
                        searchResults = state.searchResults.map { r ->
                            r.copy(isFavorite = r.info.stationNo in favIds)
                        },
                        isLoading = if (state.isSearching) state.isLoading else false
                    )
                }
            }
        }

        viewModelScope.launch {
            userPreferencesRepository.favoriteStations
                .debounce(100)
                .distinctUntilChangedBy { favs -> favs.map { it.stationNo } }
                .collectLatest { favs ->
                    if (favs.isEmpty()) return@collectLatest
                    suspendRunCatching { fetchVehicleData(favs) }
                        .onSuccess { data ->
                            availability.update { it + data }
                            _uiState.update { if (it.isSearching) it else it.copy(errorMessage = null) }
                        }
                        .onFailure {
                            _uiState.update { state ->
                                state.copy(
                                    errorMessage = UiText(R.string.error_update_failed)
                                )
                            }
                        }
                }
        }
    }

    private fun StationInfo.toResult(isFavorite: Boolean, vehicle: VehicleInfo?) = StationResult(
        info = this,
        isFavorite = isFavorite,
        availableBikes = vehicle?.vehicleDetails?.youbike2,
        availableEBikes = vehicle?.vehicleDetails?.youbike2E,
        emptySpaces = vehicle?.emptySpaces
    )

    /** 搜尋與下拉重整共用的過濾邏輯,結果一律限制在 MAX_RESULTS 筆以內。 */
    private fun filterStations(query: String): List<StationInfo> {
        val q = query.lowercase().trim()
        val matched = when {
            q.isBlank() -> allStationsCache.orEmpty()
            else -> stationIdMap[q]?.let(::listOf)
                ?: searchableIndex.filter { it.searchKey.contains(q) }.map { it.info }
        }
        return matched.take(MAX_RESULTS)
    }

    fun toggleFavorite(stationInfo: StationInfo) {
        viewModelScope.launch { userPreferencesRepository.toggleFavorite(stationInfo) }
    }

    fun triggerManualRefresh() {
        val currentState = _uiState.value
        if (!currentState.isRefreshing && !currentState.isLoading) {
            if (currentState.isSearching) {
                refreshSearchResults(currentState.currentQuery)
            } else {
                refreshFavoriteStations()
            }
        }
    }

    fun searchStations(query: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isSearching = true,
                    errorMessage = null,
                    currentQuery = query
                )
            }

            suspendRunCatching {
                fetchAndCacheAllStations()

                val stationsToQuery = withContext(defaultDispatcher) { filterStations(query) }
                val favoriteIds =
                    userPreferencesRepository.favoriteStations.first().map { it.stationNo }.toSet()
                fetchParkingInfoForSearch(stationsToQuery, favoriteIds)
            }
        }
    }

    private suspend fun fetchAndCacheAllStations() = stationsMutex.withLock {
        if (allStationsCache != null) return@withLock

        val stations = api.getAllStations()
        val index = withContext(defaultDispatcher) {
            stations.map {
                SearchIndex(it, "${it.name}|${it.address}|${it.stationNo}".lowercase())
            }
        }
        stationIdMap = stations.associateBy { it.stationNo }
        searchableIndex = index
        allStationsCache = stations
    }

    private suspend fun performRefreshAction(
        fetchStations: suspend () -> List<StationInfo>,
        updateState: (List<StationResult>) -> YouBikeUiState
    ) {
        _uiState.update { it.copy(isRefreshing = true) }
        suspendRunCatching {
            val stations = fetchStations()
            if (stations.isNotEmpty()) {
                val results = aggregateStationData(stations)
                _uiState.update {
                    updateState(results).copy(
                        isRefreshing = false,
                        toastMessage = UiText(R.string.refresh_success),
                        errorMessage = null
                    )
                }
            } else {
                _uiState.update { it.copy(isRefreshing = false, errorMessage = null) }
            }
        }.onFailure {
            _uiState.update {
                it.copy(
                    isRefreshing = false,
                    toastMessage = UiText(R.string.refresh_failed)
                )
            }
        }
    }

    private suspend fun aggregateStationData(stations: List<StationInfo>): List<StationResult> {
        val favoriteIds =
            userPreferencesRepository.favoriteStations.first().map { it.stationNo }.toSet()
        val vehicleDataMap = fetchVehicleData(stations)
        return stations.map { info ->
            info.toResult(info.stationNo in favoriteIds, vehicleDataMap[info.stationNo])
        }
    }

    fun refreshFavoriteStations() {
        viewModelScope.launch {
            val favorites = userPreferencesRepository.favoriteStations.first()
            if (favorites.isEmpty()) {
                _uiState.update { it.copy(isRefreshing = false) }
                return@launch
            }

            _uiState.update { it.copy(isRefreshing = true) }
            suspendRunCatching { fetchVehicleData(favorites) }
                .onSuccess { data ->
                    // 收藏清單由 init 內的 combine 自動更新
                    availability.update { it + data }
                    _uiState.update {
                        it.copy(
                            isRefreshing = false,
                            errorMessage = null,
                            toastMessage = UiText(R.string.refresh_success)
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            isRefreshing = false,
                            toastMessage = UiText(R.string.refresh_failed)
                        )
                    }
                }
        }
    }

    fun refreshSearchResults(query: String) {
        viewModelScope.launch {
            performRefreshAction(
                fetchStations = { filterStations(query) },
                updateState = { results -> _uiState.value.copy(searchResults = results) }
            )
        }
    }

    fun clearSearchResults() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchResults = emptyList(),
                isSearching = false,
                isLoading = false,
                currentQuery = ""
            )
        }
    }

    fun clearToastMessage() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private suspend fun fetchParkingInfoForSearch(
        stations: List<StationInfo>,
        favoriteIds: Set<String>
    ) {
        if (stations.isEmpty()) {
            _uiState.update { it.copy(searchResults = emptyList(), isLoading = false) }
            return
        }
        suspendRunCatching {
            val vehicleDataMap = fetchVehicleData(stations)
            val results = stations.map { info ->
                info.toResult(info.stationNo in favoriteIds, vehicleDataMap[info.stationNo])
            }
            _uiState.update { it.copy(searchResults = results, isLoading = false) }
        }.onFailure {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = UiText(R.string.search_failed)
                )
            }
        }
    }

    private suspend fun fetchVehicleData(stations: List<StationInfo>): Map<String, VehicleInfo> =
        withContext(ioDispatcher) {
            val stationIds = stations.map { it.stationNo }
            val chunks = stationIds.chunked(VEHICLE_BATCH_SIZE)

            val results = chunks.map { batchIds ->
                async {
                    suspendRunCatching {
                        api.getParkingInfo(StationRequest(batchIds))
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull()

            if (stations.isNotEmpty() && results.isEmpty()) {
                throw IOException("All parking info requests failed")
            }

            results.flatMap { it.retVal.data }.associateBy { it.stationNo }
        }
}