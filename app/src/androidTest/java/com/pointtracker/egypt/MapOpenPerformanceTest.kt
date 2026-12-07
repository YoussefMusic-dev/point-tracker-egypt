package com.pointtracker.egypt

import android.Manifest
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * The path the user hit: download a region, then open the map. The main thread is watched by a
 * watchdog that posts to the main looper every 50 ms and records the longest delay, which is what
 * Android turns into "the app is not responding" once it passes five seconds.
 *
 * Runs only with the instrumentation argument perfE2e=true, because it downloads real packages.
 */
@RunWith(AndroidJUnit4::class)
class MapOpenPerformanceTest {

    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS
    )

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    /** Posts to the main looper from a background thread and keeps the worst delay it saw. */
    private class Watchdog {
        private val main = Handler(Looper.getMainLooper())

        @Volatile
        private var running = true

        @Volatile
        var maxDelayMs: Long = 0
            private set

        private val thread = Thread {
            while (running) {
                val posted = System.currentTimeMillis()
                main.post {
                    val delay = System.currentTimeMillis() - posted
                    if (delay > maxDelayMs) maxDelayMs = delay
                }
                try {
                    Thread.sleep(50)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }

        fun start() = thread.start()

        fun stop() {
            running = false
        }

        fun reset() {
            maxDelayMs = 0
        }
    }

    private val outDir: File by lazy {
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "shots").apply { mkdirs() }
    }

    private fun dismissFirstRunOffer() {
        repeat(10) {
            val visible = compose.onAllNodesWithText("Install a map to start").fetchSemanticsNodes().isNotEmpty()
            if (!visible) {
                Thread.sleep(400)
                return@repeat
            }
            compose.onAllNodesWithText("Choose another area").onFirst().performClick()
            compose.waitForIdle()
            Thread.sleep(300)
        }
    }

    private fun setOnboardingDone() = runBlocking {
        val dao = PointTrackerApp.get().database.userSettingsDao()
        val current = dao.get() ?: com.pointtracker.egypt.data.db.UserSettings()
        dao.upsert(current.copy(language = "en", onboardingDone = true))
    }

    @Test
    fun downloadingRegionsThenOpeningTheMapKeepsTheMainThreadFree() = runBlocking {
        assumeTrue(
            "network and performance test: pass -e perfE2e true",
            InstrumentationRegistry.getArguments().getString("perfE2e") == "true"
        )

        val instr = InstrumentationRegistry.getInstrumentation()
        val app = PointTrackerApp.get()
        val repo = app.mapPackages
        val store = app.mapDataStore
        val report = StringBuilder()
        val dog = Watchdog()
        dog.start()

        var worstReloadMs = 0L
        var worstReloadDelayMs = 0L
        var firstTilesMs = -1L
        var panDelayMs = 0L

        try {
            setOnboardingDone()
            dismissFirstRunOffer()

            val catalog = repo.bundledCatalog()
            for (id in listOf("cairo-city", "greater-cairo")) {
                val entry = catalog.firstOrNull { it.id == id }
                assertTrue("the catalogue must list $id", entry != null)
                entry!!

                val downloadStart = System.currentTimeMillis()
                val result = repo.download(entry)
                val downloadMs = System.currentTimeMillis() - downloadStart
                assertTrue("download of $id failed: " + (result.exceptionOrNull()?.message ?: ""), result.isSuccess)

                // exactly what the app does when a download finishes: reconcile, then reload the
                // package list that the map draws from, on the main thread
                dog.reset()
                var reloadMs = 0L
                instr.runOnMainSync {
                    val start = System.currentTimeMillis()
                    runBlocking {
                        repo.reconcile()
                        store.reload(repo.installedFiles())
                    }
                    reloadMs = System.currentTimeMillis() - start
                }
                if (reloadMs > worstReloadMs) worstReloadMs = reloadMs
                if (dog.maxDelayMs > worstReloadDelayMs) worstReloadDelayMs = dog.maxDelayMs
                report.appendLine(
                    "download $id took ${downloadMs}ms; reload on the main thread took ${reloadMs}ms; " +
                        "worst main thread delay while reloading ${dog.maxDelayMs}ms"
                )
            }

            // the map has to draw on its own, without the user moving the camera first
            val openStart = System.currentTimeMillis()
            try {
                compose.waitUntil(40_000) { store.lastTileCount > 0 }
                firstTilesMs = System.currentTimeMillis() - openStart
            } catch (_: Throwable) {
                firstTilesMs = -1
            }

            dog.reset()
            repeat(5) {
                compose.onRoot().performTouchInput { swipeLeft() }
                compose.waitForIdle()
                compose.onRoot().performTouchInput { swipeUp() }
                compose.waitForIdle()
            }
            panDelayMs = dog.maxDelayMs

            // a picture of the map after the downloads, so the tiles can be looked at, not just counted
            try {
                val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                FileOutputStream(File(outDir, "perf-map.png")).use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            } catch (t: Throwable) {
                report.appendLine("screenshot failed: " + t.message)
            }

            report.appendLine(
                "first tiles drawn after ${firstTilesMs}ms (tiles=${store.lastTileCount}); " +
                    "worst main thread delay while panning ${panDelayMs}ms"
            )
        } finally {
            dog.stop()
            val text = report.toString()
            FileOutputStream(File(outDir, "perf.txt")).use { it.write(text.toByteArray()) }
            println("PERF REPORT\n$text")
            android.util.Log.i("PERF", text)
        }

        // What the router sees where the map is drawing streets: run off the main thread so it
        // cannot be confused with the main-thread measurements above.
        val activity = compose.activity
        var vm: com.pointtracker.egypt.ui.AppViewModel? = null
        activity.runOnUiThread {
            vm = androidx.lifecycle.ViewModelProvider(activity)[com.pointtracker.egypt.ui.AppViewModel::class.java]
        }
        val probe = Thread {
            try {
                android.util.Log.i("ROUTE", "tahrir " + vm?.routeProbe(30.0444, 31.2357))
            } catch (t: Throwable) {
                android.util.Log.i("ROUTE", "probe failed: " + t)
            }
        }
        probe.start()
        probe.join(120_000)

        assertTrue(
            "reloading the package list on the main thread blocked it for ${worstReloadMs}ms; " +
                "the worst main thread delay was ${worstReloadDelayMs}ms",
            worstReloadMs < 800 && worstReloadDelayMs < 800
        )
        assertTrue("the map never drew a tile after the download (tiles=${store.lastTileCount})", firstTilesMs in 0..10_000)
        assertTrue("panning blocked the main thread for ${panDelayMs}ms", panDelayMs < 2_000)
    }
}
