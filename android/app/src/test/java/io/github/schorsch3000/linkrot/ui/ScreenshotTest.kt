package io.github.schorsch3000.linkrot.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.schorsch3000.linkrot.api.Account
import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.api.Quota
import io.github.schorsch3000.linkrot.api.RemoteFile
import io.github.schorsch3000.linkrot.api.RmAfterLimits
import io.github.schorsch3000.linkrot.model.Lifetime
import io.github.schorsch3000.linkrot.model.Lifetimes
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the screens on the JVM into app/build/outputs/roborazzi, to see that they look like the web pages. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi", application = Application::class)
class ScreenshotTest(private val dark: Boolean) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}")
        fun themes(): List<Array<Any>> = listOf(arrayOf(false), arrayOf(true))
    }

    @get:Rule
    val compose = createComposeRule()

    private val now = 1_800_000_000L
    private val account = Account("https://files.example.com", "lr_" + "x".repeat(43), "phone")
    private val limits = Limits(RmAfterLimits("1w", 7 * 86400L, "1y", 365 * 86400L))

    private fun file(id: String, name: String, size: Long, hours: Long, uses: Int?, ready: Boolean = true) = RemoteFile(
        id = id, name = name, size = size, status = if (ready) "ready" else "uploading", offset = if (ready) size else size / 3,
        createdAt = now - 3600, expiresAt = if (ready) now + hours * 3600 else null, usesLeft = uses,
        url = if (ready) "https://files.example.com/file/$id/$name" else null,
    )

    private val files = listOf(
        file("pwzhpaykdZ9Y6KbJ", "report.pdf", 1_234_567, 47, 3),
        file("a8Kd3mPq2xYz7wRt", "holiday-2026.jpg", 4_812_345, 160, null),
        file("Zq7wE4rT9yU2iO5p", "db.sql.gz", 734_003_200, 5, 1),
        file("m3N8bV5cX1zL6kJh", "talk.mp4", 1_288_490_188, 0, null, ready = false),
        file("k2J9hG4fD7sA1qWe", "notes.md", 2_048, 700, 10),
    )

    private val actions = FilesActions({}, {}, { _, _, _, _ -> }, {}, {}, {})

    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.setContent { LinkrotTheme(dark = dark) { content() } }
        compose.onRoot().captureRoboImage("$name-${if (dark) "dark" else "light"}.png")
    }

    @Test
    fun connect() {
        val vm = AppViewModel(ApplicationProvider.getApplicationContext())
        shoot("connect") { ConnectScreen(vm, null) {} }
    }

    @Test
    fun files() {
        shoot("files") {
            FilesContent(account, AppViewModel.FilesState(files = files, quota = Quota(2_030_000_000, 10_000_000_000), loaded = true), limits, emptyList(), null, actions, now)
        }
    }

    @Test
    fun fileSheet() {
        shoot("file") {
            FilesContent(account, AppViewModel.FilesState(files = files, loaded = true), limits, emptyList(), null, actions, now, initiallySelected = files[0])
        }
    }

    @Test
    fun empty() {
        shoot("empty") { FilesContent(account, AppViewModel.FilesState(loaded = true), limits, emptyList(), null, actions, now) }
    }

    @Test
    fun upload() {
        val one = listOf(UploadViewModel.Item(null, null, "holiday-2026.jpg", 4_812_345))
        shootUpload("upload", one)
    }

    @Test
    fun uploadMany() {
        shootUpload("upload-many", listOf("a.pdf", "b.zip", "c.mp3", "d.kt").mapIndexed { i, n -> UploadViewModel.Item(null, null, n, (i + 1) * 123_456L) })
    }

    private fun shootUpload(name: String, items: List<UploadViewModel.Item>) {
        shoot(name) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.BottomCenter) {
                LinkrotCard(Modifier.fillMaxWidth().padding(12.dp)) {
                    val lifetime: Lifetime = Lifetimes.default(limits)
                    ChooseContent(items, limits, lifetime, 3, { _, _ -> }, {}, {}, {}, {})
                }
            }
        }
    }
}
