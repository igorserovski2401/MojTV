package app.tiviate

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.tiviate.data.SyncProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * TV-05: the redesigned views on a TV emulator with the test server's made-up channels, guide and library (no real
 * broadcaster content). Each step drives the remote as a viewer would and checks the view is up before its picture is
 * taken; a view that does not come up fails the test, so a missing picture is never silent.
 *
 * Runs only when asked: -Pandroid.testInstrumentationRunnerArguments.screenshots=true. Pictures: /sdcard/tiviate-shots/tv05-*.png
 */
@RunWith(AndroidJUnit4::class)
class Tv05Screenshots {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val fixtures = FixtureServer().start()
    private var scenario: ActivityScenario<MainActivity>? = null
    private val graph get() = ApplicationProvider.getApplicationContext<TiviateApp>().graph
    private val ui get() = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val log = StringBuilder()

    @After
    fun tearDown() {
        ui.executeShellCommand("mkdir -p /sdcard/tiviate-shots").close()
        runCatching {
            val f = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "tv05-steps.txt")
            f.writeText(log.toString())
        }
        scenario?.close()
        fixtures.shutdown()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(1_000)
        ui.executeShellCommand("mkdir -p /sdcard/tiviate-shots").close()
        ui.executeShellCommand("screencap -p /sdcard/tiviate-shots/tv05-$name.png").close()
        Thread.sleep(700)
        log.append("shot ").append(name).append('\n')
    }

    private fun step(name: String, tag: String, timeoutMs: Long = 5_000) {
        rule.waitUntil(timeoutMs) { rule.onAllNodesWithTagExists(tag) }
        shot(name)
    }

    @Test
    fun section1LiveMenuChannelsScrub() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("screenshots") == "true")

        // 1 Start / welcome, before any provider.
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(10_000) { rule.onAllNodesWithTagExists("welcome_screen") }
        shot("01-start")
        scenario?.close()

        // The test provider (Xtream with guide and library), fullscreen on start.
        app.tiviate.data.MetaEndpoints.tmdb = fixtures.url("/tmdb/3").trimEnd('/')
        app.tiviate.data.MetaEndpoints.tmdbImages = fixtures.url("/img").trimEnd('/')
        runBlocking {
            val id = graph.playlists.addXtream("Test", app.tiviate.core.xtream.XtreamCredentials(fixtures.url("/").trimEnd('/'), "u", "p"), preferHls = true)
            graph.playlists.sync(id).first { it is SyncProgress.Done || it is SyncProgress.Failed }
            graph.settings.update { it.copy(activePlaylistId = id, startFullscreen = true, liveRewind = true, liveSeekKeys = true, seekPictures = true) }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) { graph.player.engine.state.value.isPlaying }
        Thread.sleep(6_000) // some live buffer for the scrub mode
        shot("03-live-vollbild")

        // ↓ main menu, the lens on Live TV; → moves the lens to the guide.
        Remote.down()
        step("05-hauptmenue", "tv_dock")
        assertTrue("the six destinations (or the allowed ones) are in the bar", rule.onAllNodesWithTagExists("dock_live") && rule.onAllNodesWithTagExists("dock_settings"))
        Remote.right()
        Thread.sleep(400)
        shot("05b-hauptmenue-linse")
        // ↓ in the menu: the quick options; Back returns to the menu, Back again to the picture.
        Remote.down()
        step("05c-schnelloptionen", "options_panel")
        Remote.back()
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("tv_dock") }
        Remote.back()
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("tv_dock") }

        // OK: the channel list; Right: the focused channel's programmes.
        Remote.ok()
        step("06-senderliste", "channel_panel")
        Remote.right()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagExists("channel_programmes") }
        Thread.sleep(800)
        shot("06b-senderliste-programm")
        Remote.back()
        Remote.back()
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("channel_panel") }

        // CH+: the zap banner.
        Remote.press(KeyEvent.KEYCODE_CHANNEL_UP)
        step("04-senderwechsel", "zap_banner")
        rule.waitUntil(20_000) { graph.player.engine.state.value.isPlaying }
        Thread.sleep(4_000)

        // ↑: the channels watched last.
        Remote.up()
        step("05d-zuletzt-gesehen", "recent_channels")
        Remote.back()
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("recent_channels") }

        // ← in live TV: the scrub mode with its one line and the preview at the playhead.
        Thread.sleep(6_000)
        Remote.left(3)
        rule.waitUntil(5_000) { rule.onAllNodesWithTagExists("scrub_overlay") }
        Thread.sleep(1_200)
        shot("08-timeshift")
        Remote.back()
        rule.waitUntil(4_000) { !rule.onAllNodesWithTagExists("scrub_overlay") }

        // → the TV guide.
        Remote.down()
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("dock_guide") }
        Remote.right()
        Remote.ok()
        rule.waitUntil(8_000) { rule.onAllNodesWithTagExists("guide_screen") }
        Thread.sleep(2_000)
        shot("07-tv-guide")
    }
}
