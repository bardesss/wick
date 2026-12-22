package io.github.bardesss.wick.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import io.github.bardesss.wick.ui.theme.WickTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ThumbnailTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @OptIn(DelicateCoilApi::class)
    @Before
    fun fakeImages() {
        val loader = ImageLoader.Builder(rule.activity)
            .components {
                add(
                    object : Interceptor {
                        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                            val url = chain.request.data.toString()
                            if ("broken" in url) return ErrorResult(null, chain.request, IllegalStateException("broken"))
                            val side = if ("tiny" in url) 16 else 200
                            val image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).asImage()
                            return SuccessResult(image, chain.request, DataSource.MEMORY)
                        }
                    },
                )
            }
            .build()
        SingletonImageLoader.setUnsafe(loader)
    }

    /** How many feed icons show next to the image at [url]. */
    private fun icons(url: String?): Int {
        rule.setContent { WickTheme { Thumbnail(url, iconUrl = null, title = "Ars", faded = false) } }
        rule.waitForIdle()
        return rule.onAllNodesWithTag("thumbnail_icon", useUnmergedTree = true).fetchSemanticsNodes().size
    }

    @Test
    fun a_loaded_image_replaces_the_feed_icon() = assertEquals(0, icons("https://e.x/photo.jpg"))

    @Test
    fun no_image_shows_the_feed_icon() = assertEquals(1, icons(null))

    @Test
    fun a_failed_image_shows_the_feed_icon() = assertEquals(1, icons("https://e.x/broken.jpg"))

    @Test
    fun a_tiny_image_shows_the_feed_icon() = assertEquals(1, icons("https://e.x/tiny.gif"))
}
