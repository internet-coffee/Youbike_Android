package feature.stations

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.android.youbike.R
import com.android.youbike.ui.theme.FavoriteRed
import com.android.youbike.ui.theme.YoubikeTheme
import data.StationInfo

@Composable
fun StationResultItem(
    result: StationResult,
    onFavoriteClicked: (StationInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Box {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = result.info.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = result.info.address,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    BikeInfo(
                        stringResource(R.string.label_youbike_2_0),
                        result.availableBikes?.toString() ?: "--"
                    )
                    BikeInfo(
                        stringResource(R.string.label_youbike_2_0e),
                        result.availableEBikes?.toString() ?: "--"
                    )
                    BikeInfo(
                        stringResource(R.string.label_empty_spaces),
                        result.emptySpaces?.toString() ?: "--"
                    )
                }
            }

            IconButton(
                onClick = { onFavoriteClicked(result.info) },
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Icon(
                    imageVector = if (result.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = stringResource(
                        if (result.isFavorite) R.string.favorite_remove_desc else R.string.favorite_add_desc
                    ),
                    tint = if (result.isFavorite) FavoriteRed else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun BikeInfo(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall)
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge
        )
    }
}

private class StationResultProvider : PreviewParameterProvider<StationResult> {
    private val info = StationInfo(
        stationNo = "500101001",
        name = "YouBike2.0_捷運科技大樓站",
        district = "大安區",
        address = "復興南路二段235號前",
        latitude = 25.026,
        longitude = 121.543
    )

    override val values = sequenceOf(
        StationResult(info, isFavorite = true, availableBikes = 8, availableEBikes = 2, emptySpaces = 12),
        StationResult(info) // 尚未取得車輛資料,數字顯示 "--"
    )
}

@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StationResultItemPreview(
    @PreviewParameter(StationResultProvider::class) result: StationResult
) {
    YoubikeTheme { StationResultItem(result = result, onFavoriteClicked = {}) }
}