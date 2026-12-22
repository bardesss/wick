package io.github.bardesss.wick.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter

val ThumbnailSize = 48.dp
private val ThumbnailShape = RoundedCornerShape(8.dp)

/** An image smaller than this on either side is a tracking pixel or an emoji, not a picture. */
internal const val MIN_PICTURE_PX = 48

/**
 * The article's image, or the feed icon in the middle of the same space while it loads, when it
 * fails and when there is none, so rows keep their size and titles line up.
 */
@Composable
fun Thumbnail(imageUrl: String?, iconUrl: String?, title: String, faded: Boolean, modifier: Modifier = Modifier) {
    var loaded by remember(imageUrl) { mutableStateOf(false) }
    var rejected by remember(imageUrl) { mutableStateOf(false) }
    Box(modifier.size(ThumbnailSize).clip(ThumbnailShape), contentAlignment = Alignment.Center) {
        if (!loaded) Favicon(iconUrl, title, faded, Modifier.testTag("thumbnail_icon"))
        if (imageUrl != null && !rejected) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (faded) Faded else null,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Success) {
                        val image = state.result.image
                        rejected = minOf(image.width, image.height) < MIN_PICTURE_PX
                        loaded = !rejected
                    } else {
                        loaded = false
                    }
                },
                modifier = Modifier.size(ThumbnailSize),
            )
        }
    }
}
