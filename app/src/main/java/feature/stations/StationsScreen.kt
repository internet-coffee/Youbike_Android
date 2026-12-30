package feature.stations

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android.youbike.R
import data.StationInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: YouBikeViewModel = viewModel(factory = YouBikeViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(context, message.asString(context), Toast.LENGTH_SHORT).show()
            viewModel.clearToastMessage()
        }
    }

    BackHandler(enabled = uiState.isSearching) {
        focusManager.clearFocus()
        viewModel.clearSearchResults()
        query = ""
    }

    Scaffold(
        topBar = {
            MySearchBar(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = 16.dp),
                query = query,
                onQueryChange = { query = it },
                onSearch = { viewModel.searchStations(query) }
            )
        }
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection)
                )
        ) {
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { viewModel.triggerManualRefresh() },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { focusManager.clearFocus() }
                    }
            ) {
                val stationsToShow =
                    if (uiState.isSearching) uiState.searchResults else uiState.favoriteStations
                val error = uiState.errorMessage

                when {
                    uiState.isLoading && stationsToShow.isEmpty() -> {
                        LoadingPlaceholder()
                    }

                    error != null && stationsToShow.isEmpty() -> {
                        ErrorPlaceholder(error)
                    }

                    stationsToShow.isNotEmpty() -> {
                        StationList(
                            stations = stationsToShow,
                            onFavoriteToggle = { viewModel.toggleFavorite(it) },
                            bottomInset = innerPadding.calculateBottomPadding()
                        )
                    }

                    else -> {
                        EmptyPlaceholder(isSearching = uiState.isSearching)
                    }
                }
            }
        }
    }
}

@Composable
private fun StationList(
    stations: List<StationResult>,
    onFavoriteToggle: (StationInfo) -> Unit,
    bottomInset: Dp,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = bottomInset + 8.dp
        )
    ) {
        items(
            items = stations,
            key = { it.info.stationNo }
        ) { result ->
            StationResultItem(
                result = result,
                onFavoriteClicked = onFavoriteToggle
            )
        }
    }
}

@Composable
private fun LoadingPlaceholder(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun ErrorPlaceholder(message: UiText, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Text(text = message.asString(), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun EmptyPlaceholder(isSearching: Boolean, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val message =
            if (isSearching) stringResource(R.string.search_no_results) else stringResource(R.string.favorite_empty_hint)
        Text(text = message, modifier = Modifier.padding(16.dp))
    }
}