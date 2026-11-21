package feature.stations

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource

@Immutable
data class UiText(
    @StringRes val resId: Int,
    val args: List<String> = emptyList()
) {
    @Composable
    fun asString(): String = stringResource(resId, *args.toTypedArray())

    fun asString(context: Context): String = context.getString(resId, *args.toTypedArray())
}