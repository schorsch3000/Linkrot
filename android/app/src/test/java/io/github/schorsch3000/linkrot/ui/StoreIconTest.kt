package io.github.schorsch3000.linkrot.ui

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.schorsch3000.linkrot.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the launcher icon as the 512x512 PNG of the app stores (make -C android fastlane): the visible 72dp of the
 * 108dp adaptive icon, full bleed, at mdpi so that a dp is a pixel.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w600dp-h600dp-mdpi", application = Application::class)
class StoreIconTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun icon() {
        val size = 512
        compose.setContent {
            Box(Modifier.size(size.dp).clipToBounds().background(colorResource(R.color.icon_bg)), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize((size * 108 / 72).dp))
            }
        }
        compose.onRoot().captureRoboImage("icon.png")
    }
}
