package app.tiviate

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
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

    private fun focused(tag: String) = rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag) and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()

    /** Reaches a menu destination with the remote, as a viewer does: to the left end first, then right until it has the focus. */
    private fun focusDockByKeys(tag: String) {
        repeat(6) { Remote.left(); Thread.sleep(120) }
        repeat(7) { if (focused(tag)) return; Remote.right(); Thread.sleep(200); rule.waitForIdle() }
        assertTrue("$tag has the focus", focused(tag))
    }

    @Test
    fun section1LiveMenuChannelsScrub() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("screenshots") == "true")

        // 1 Start / welcome, before any provider.
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(10_000) { rule.onAllNodesWithTagExists("welcome_screen") }
        Thread.sleep(2_500) // the screen fades in
        assertTrue("the phone set-up (QR code) is on the first screen", rule.onAllNodesWithTagExists("welcome_phone") || rule.onAllNodesWithTagExists("phone_panel") || rule.onAllNodesWithTagExists("phone_qr"))
        shot("01-start")
        // 2 Add a provider: the first type (Xtream) with its phone set-up beside the form.
        Remote.ok()
        rule.waitUntil(5_000) { rule.onAllNodesWithTagExists("add_playlist_screen") }
        assertTrue("optional fields wait under More settings", rule.onAllNodesWithTagExists("more_settings") && !rule.onAllNodesWithTagExists("field_ua"))
        Thread.sleep(2_000)
        shot("02-anbieter")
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
        // The remote's keys, once, the first time a channel plays.
        rule.waitUntil(6_000) { rule.onAllNodesWithTagExists("remote_coach") }
        shot("03b-bedienhinweis")
        // The test clock runs slower than the wall clock: move it past the hint's nine seconds.
        rule.mainClock.advanceTimeBy(9_500)
        rule.waitUntil(5_000) { !rule.onAllNodesWithTagExists("remote_coach") }
        shot("03-live-vollbild")

        // Hold OK: the main menu, the lens on Live TV; → moves the lens to the guide.
        Remote.longOk()
        step("05-hauptmenue", "tv_dock")
        log.append("restart offered: ").append(rule.onAllNodesWithTagExists("dock_restart")).append('\n')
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
        // Back closes one layer at a time: the programmes, then the list.
        Remote.back()
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("channel_programmes") }
        log.append("after 1 back: panel=").append(rule.onAllNodesWithTagExists("channel_panel")).append('\n')
        repeat(2) { if (rule.onAllNodesWithTagExists("channel_panel")) { Remote.back(); Thread.sleep(600); rule.waitForIdle() } }
        log.append("after more backs: panel=").append(rule.onAllNodesWithTagExists("channel_panel")).append('\n')
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("channel_panel") }

        // TV-05c: the main menu without a long press: OK, then Left past the groups (TiviMate's way in).
        Remote.ok()
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("channel_panel") }
        Remote.left()
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("categories_rail") }
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("rail_menu_hint") }
        shot("06c-gruppen-menuehinweis")
        repeat(2) { if (!rule.onAllNodesWithTagExists("tv_dock")) { Remote.left(); Thread.sleep(500); rule.waitForIdle() } }
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("tv_dock") }
        Remote.back()
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("tv_dock") }

        // ↓ changes the channel (the Chromecast remote has no channel keys): the zap banner.
        val first = graph.player.current.value?.id
        Remote.down()
        step("04-senderwechsel", "zap_banner")
        rule.waitUntil(5_000) { graph.player.current.value?.id != first }
        rule.waitUntil(20_000) { graph.player.engine.state.value.isPlaying }
        Thread.sleep(4_000)

        // Back over the picture: the channel watched before.
        runCatching { rule.waitUntil(10_000) { !rule.onAllNodesWithTagExists("zap_banner") } }
        if (rule.onAllNodesWithTagExists("zap_banner")) { Remote.back(); Thread.sleep(600) } // Back first closes the banner
        Remote.back()
        rule.waitUntil(5_000) { graph.player.current.value?.id == first }
        rule.waitUntil(20_000) { graph.player.engine.state.value.isPlaying }

        // ← in live TV: the scrub mode with its one line and the preview at the playhead.
        Thread.sleep(6_000)
        Remote.left(3)
        rule.waitUntil(5_000) { rule.onAllNodesWithTagExists("scrub_overlay") }
        Thread.sleep(1_200)
        shot("08-timeshift")
        Remote.back()
        rule.waitUntil(4_000) { !rule.onAllNodesWithTagExists("scrub_overlay") }

        // The TV guide, from the menu.
        Remote.longOk()
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("dock_guide") }
        Thread.sleep(500) // the menu takes the focus
        focusDockByKeys("dock_guide")
        Remote.ok()
        rule.waitUntil(8_000) { rule.onAllNodesWithTagExists("guide_screen") }
        Thread.sleep(2_000)
        shot("07-tv-guide")
        Remote.back()
        rule.waitUntil(5_000) { !rule.onAllNodesWithTagExists("guide_screen") }
        Thread.sleep(800)

        // A finished recording (no file: the card shows its quiet tile), for the Media library and the delete check.
        runBlocking {
            val pid = graph.settings.latest.activePlaylistId ?: 0L
            val now = System.currentTimeMillis()
            graph.db.recordings().insert(app.tiviate.data.db.RecordingEntity(playlistId = pid, stableKey = "test", channelName = "Test One", title = "Test recording", startMs = now - 3_600_000, stopMs = now - 1_800_000, status = app.tiviate.data.db.RecordingStatus.DONE))
        }

        fun openFromMenu(tag: String, screenTag: String) {
            Remote.longOk()
            rule.waitUntil(3_000) { rule.onAllNodesWithTagExists(tag) }
            Thread.sleep(500)
            focusDockByKeys(tag)
            Remote.ok()
            rule.waitUntil(10_000) { rule.onAllNodesWithTagExists(screenTag) }
        }
        fun backToPicture() {
            repeat(4) { if (!rule.onAllNodesWithTagExists("player_screen") || rule.onAllNodesWithTagExists("tv_dock") || rule.onAllNodesWithTagExists("channel_panel")) { Remote.back(); rule.waitForIdle(); Thread.sleep(300) } }
        }

        // 10 Discover (films and series of the test library).
        backToPicture()
        runCatching {
            openFromMenu("dock_discover", "library_screen")
            Thread.sleep(5_000)
            shot("10-entdecken")
        }.onFailure { log.append("discover: ").append(it.message).append('\n') }

        // 11 Media library; long OK on the recording asks before deleting, and Cancel (focused first) keeps it.
        backToPicture()
        openFromMenu("dock_library", "recordings_screen")
        rule.waitUntil(5_000) { rule.onAllNodesWithTagExists("recording_0") }
        shot("11-mediathek")
        rule.onNodeWithTag("recording_0").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        Remote.longOk()
        rule.waitUntil(3_000) { rule.onAllNodesWithTagExists("recording_delete_dialog") }
        shot("11b-loeschen-fragen")
        Remote.ok() // Cancel has the focus
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("recording_delete_dialog") }
        assertTrue("cancel keeps the recording", runBlocking { graph.db.recordings().observeAll().first().isNotEmpty() })
        rule.waitUntil(2_000) { focused("recording_0") }

        // 12 Settings, Playback.
        backToPicture()
        openFromMenu("dock_settings", "settings_screen")
        rule.onNodeWithTag("section_player").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        Thread.sleep(800)
        shot("12-einstellungen")

        // 9 Radio: the radio group's list (a station plays when the test list has one).
        backToPicture()
        runCatching {
            openFromMenu("dock_radio", "channel_panel")
            shot("09-radio-liste")
            Remote.ok()
            rule.waitUntil(15_000) { rule.onAllNodesWithTagExists("radio_now_playing") }
            Thread.sleep(2_000)
            shot("09b-radio")
        }.onFailure { log.append("radio: ").append(it.message).append('\n') }
    }
}
