package io.github.bardesss.wick.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import io.github.bardesss.wick.api.KnownApiPaths
import io.github.bardesss.wick.ui.theme.InstrumentSans
import io.github.bardesss.wick.ui.theme.WickColors
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The site the API lives on: the API URL without a trailing known API path, else the URL itself. */
fun siteRoot(apiUrl: String): String {
    val url = apiUrl.trim().trimEnd('/')
    val suffix = KnownApiPaths.all.firstOrNull { url.endsWith(it, ignoreCase = true) } ?: return url
    return url.dropLast(suffix.length).trimEnd('/')
}

/**
 * Absolute URLs normalised by HttpUrl, relative ones resolved against the site of the API at
 * [server], null when there is no icon. Only http and https come back, so the image loader never
 * reads a local file.
 */
fun resolveIcon(server: String, iconUrl: String?): String? {
    val icon = iconUrl?.trim()
    if (icon.isNullOrEmpty()) return null
    // HttpUrl encodes spaces and similar characters and only accepts http and https
    val resolved = icon.toHttpUrlOrNull()
        ?: (siteRoot(server) + "/").toHttpUrlOrNull()?.resolve(icon)
    return resolved?.toString()
}

private val TileShape = RoundedCornerShape(6.dp)
private const val FADED_ALPHA = 0.3f

// Grey and see-through in one filter. A separate alpha layer, added and dropped with the read
// state, stayed behind on some unread rows on a device and left their icons dim.
internal val Faded = ColorFilter.colorMatrix(
    ColorMatrix().apply {
        setToSaturation(0f)
        this[3, 3] = FADED_ALPHA
    },
)
private val LetterStyle = TextStyle(
    fontFamily = InstrumentSans,
    fontWeight = FontWeight.SemiBold,
    fontSize = 11.sp,
    color = WickColors.Meta,
)

/** The feed icon, or the first letter of the feed on a tile while it loads or when there is none. */
@Composable
fun Favicon(
    url: String?,
    title: String,
    faded: Boolean,
    modifier: Modifier = Modifier,
    tile: Color = WickColors.Raised,
) {
    var loaded by remember(url) { mutableStateOf(false) }
    val fade = if (faded) FADED_ALPHA else 1f
    Box(modifier.size(20.dp).clip(TileShape), contentAlignment = Alignment.Center) {
        if (!loaded) {
            Box(Modifier.size(20.dp).background(tile.copy(alpha = tile.alpha * fade)), contentAlignment = Alignment.Center) {
                Text(
                    title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "",
                    style = LetterStyle,
                    color = WickColors.Meta.copy(alpha = fade),
                )
            }
        }
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (faded) Faded else null,
                onState = { loaded = it is AsyncImagePainter.State.Success },
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
