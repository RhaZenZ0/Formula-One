package com.rhazenz0.f1info.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rhazenz0.f1info.data.wec.AlKamelClient
import com.rhazenz0.f1info.data.wec.WecSessionData
import com.rhazenz0.f1info.ui.theme.F1Theme
import com.rhazenz0.f1info.ui.wec.WecTabs
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.URLDecoder

/** Renders the WEC screens with the real 2026 Le Mans race. Needs WEC_FEED_DIR and SCREENSHOT_DIR. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class WecScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val dir = System.getenv("WEC_FEED_DIR")?.let(::File)
    private val out = System.getenv("SCREENSHOT_DIR")?.let(::File)

    companion object { private var data: WecSessionData? = null }

    private fun load(): WecSessionData = data ?: runBlocking {
        val client = AlKamelClient { url, _ ->
            File(dir, URLDecoder.decode(url.substringAfterLast('/'), "UTF-8").replace(' ', '_')).takeIf { it.exists() }?.readText()
        }
        val race = client.parseEvents("2026", File(dir, "wec2026.json").readText())
            .single { it.name == "Le Mans" }.sessions.single { it.series == "FIA WEC" && it.name == "Race" }
        client.load(race, true)
    }.also { data = it }

    private fun shoot(name: String, tab: Int) {
        assumeTrue(dir != null && out != null && File(dir, "wec2026.json").exists())
        val d = load()
        compose.setContent {
            F1Theme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    WecTabs(d, outline = null, initialTab = tab, initialReplaySeconds = 12 * 3600.0 + 600)
                }
            }
        }
        compose.waitForIdle()
        Thread.sleep(300)
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        out!!.mkdirs()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun results() = shoot("wec_01_results", 0)
    @Test fun track() = shoot("wec_02_track", 1)
    @Test fun laps() = shoot("wec_03_laps", 2)
    @Test fun progress() = shoot("wec_04_progress", 3)
    @Test fun stints() = shoot("wec_05_stints", 4)
    @Test fun weather() = shoot("wec_06_weather", 5)
}
