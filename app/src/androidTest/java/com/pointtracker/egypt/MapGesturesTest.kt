package com.pointtracker.egypt

import android.Manifest
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Proves the two gestures the user said did not work: a pinch has to change the zoom, and a drag
 * has to move the camera and leave it where he put it. The camera is read from the map's own
 * semantics, so this is a number changing, not an impression of a screenshot.
 */
@RunWith(AndroidJUnit4::class)
class MapGesturesTest {

    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS
    )

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val outDir: File by lazy {
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "shots").apply { mkdirs() }
    }

    private fun shot(name: String) {
        try {
            val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            FileOutputStream(File(outDir, name)).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
        } catch (_: Throwable) {
        }
    }

    /** The real frame numbers behind "it does not feel smooth", straight from the renderer. */
    private fun frameStats(): String {
        return try {
            val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("dumpsys gfxinfo com.pointtracker.egypt")
            val text = java.io.FileInputStream(pfd.fileDescriptor).bufferedReader().use { it.readText() }
            text.lineSequence()
                .filter {
                    it.contains("Total frames rendered") || it.contains("Janky frames") ||
                        it.contains("percentile") || it.contains("Number Missed Vsync") ||
                        it.contains("HISTOGRAM")
                }
                .joinToString("\n")
        } catch (t: Throwable) {
            "gfxinfo failed: " + t
        }
    }

    private fun camera(): Triple<Double, Double, Double> {
        compose.waitForIdle()
        // the camera the map is drawing with, published by the screen itself
        com.pointtracker.egypt.ui.components.CameraProbe.camera?.let {
            return Triple(it.lat, it.lon, it.metersPerPixel)
        }
        val node = compose.onNodeWithTag("map").fetchSemanticsNode()
        val text = node.config.getOrNull(SemanticsProperties.StateDescription) ?: "0,0,0"
        val parts = text.split(",")
        return Triple(parts[0].toDouble(), parts[1].toDouble(), parts[2].toDouble())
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

    private fun setLanguage(code: String) = runBlocking {
        val dao = PointTrackerApp.get().database.userSettingsDao()
        val current = dao.get() ?: com.pointtracker.egypt.data.db.UserSettings()
        dao.upsert(current.copy(language = code, onboardingDone = true))
    }

    /**
     * One horizontal drag across the map at a given fraction of its height.
     *
     * The chips card sits at the top and the action card at the bottom, and both grow with the text
     * in them, so the only reliable place to drag is the strip of map between them. This drags at a
     * stated fraction of the height and returns the camera afterwards.
     */
    private fun dragAcrossMap(heightFraction: Float, durationMillis: Long = 500): Triple<Double, Double, Double> {
        val bounds = compose.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot
        val y = bounds.top + bounds.height * heightFraction
        val before = camera()
        compose.onNodeWithTag("map").performTouchInput {
            swipe(
                start = Offset(bounds.left + bounds.width * 0.15f, y),
                end = Offset(bounds.left + bounds.width * 0.55f, y - bounds.height * 0.15f),
                durationMillis = durationMillis
            )
        }
        val immediate = camera()
        compose.waitForIdle()
        Thread.sleep(900)
        val after = camera()
        val line = "drag y=" + heightFraction + " dur=" + durationMillis +
            " before=" + before.first + "," + before.second +
            " immediate=" + immediate.first + "," + immediate.second +
            " after=" + after.first + "," + after.second +
            " bounds=" + bounds.left + "," + bounds.top + "," + bounds.right + "," + bounds.bottom
        android.util.Log.i("GESTURE", line)
        FileOutputStream(File(outDir, "drag-diag.txt"), true).use { it.write((line + "\n").toByteArray()) }
        return after
    }

    /**
     * The Arabic screen, with the street names he reads. Taken as a screenshot so the words can be
     * checked by eye rather than trusted because a test passed.
     */
    @Test
    fun arabicMapShowsStreetNames() {
        setLanguage("ar")
        compose.activityRule.scenario.recreate()
        Thread.sleep(2500)
        compose.activity.runOnUiThread {
            val vm = androidx.lifecycle.ViewModelProvider(compose.activity)[com.pointtracker.egypt.ui.AppViewModel::class.java]
            vm.setPointBFromTap(30.0554, 31.2405)
        }
        compose.waitForIdle()
        // the route needs an accepted fix and a worker: ask again once both are there, so the amber
        // snap notice can appear in the picture
        Thread.sleep(4000)
        compose.activity.runOnUiThread {
            val vm = androidx.lifecycle.ViewModelProvider(compose.activity)[com.pointtracker.egypt.ui.AppViewModel::class.java]
            vm.recalculateRoute()
        }
        Thread.sleep(4000)
        shot("arabic-01-map.png")
        dragAcrossMap(0.45f)
        compose.waitForIdle()
        Thread.sleep(2000)
        shot("arabic-02-panned.png")
        android.util.Log.i("GESTURE", "arabic screenshots written")
    }

    @Test
    fun pinchZoomsAndDraggingMovesTheCamera() {
        setOnboardingDone()
        dismissFirstRunOffer()
        Thread.sleep(1500)

        // a destination, so the line between A and B is on screen for the screenshot
        compose.activity.runOnUiThread {
            val vm = androidx.lifecycle.ViewModelProvider(compose.activity)[com.pointtracker.egypt.ui.AppViewModel::class.java]
            vm.setPointBFromTap(30.0554, 31.2405)
        }
        compose.waitForIdle()
        Thread.sleep(1200)

        val before = camera()
        shot("gesture-01-before.png")

        // spread two fingers apart: this has to zoom in, which lowers metres per pixel
        compose.onNodeWithTag("map").performTouchInput {
            pinch(
                start0 = center + Offset(-40f, 0f),
                end0 = center + Offset(-140f, 0f),
                start1 = center + Offset(40f, 0f),
                end1 = center + Offset(140f, 0f),
                durationMillis = 400
            )
        }
        compose.waitForIdle()
        Thread.sleep(800)
        val zoomed = camera()
        shot("gesture-02-zoomed.png")

        // A real system swipe, not a synthetic Compose gesture: the synthetic one never reaches
        // the map in this app, while the system one does, which the app's own logs showed.
        val bounds = compose.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot
        val y = (bounds.top + bounds.height * 0.5f).toInt()
        val x0 = (bounds.left + bounds.width * 0.2f).toInt()
        val x1 = (bounds.left + bounds.width * 0.8f).toInt()
        com.pointtracker.egypt.ui.components.CameraProbe.moves = 0
        try {
            // Drain the pipe: closing it at once kills the shell command part-way through the
            // swipe, which is what made the camera move only a few metres.
            val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("input swipe $x0 $y $x1 $y 900")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        } catch (t: Throwable) {
            android.util.Log.i("GESTURE", "system swipe failed: $t")
        }
        compose.waitForIdle()
        Thread.sleep(1500)
        val panned = camera()
        val moves = com.pointtracker.egypt.ui.components.CameraProbe.moves
        FileOutputStream(File(outDir, "drag-diag.txt"), true).use {
            it.write(("system swipe $x0,$y to $x1,$y moves=$moves panned=" + panned.first + "," + panned.second + "\n").toByteArray())
        }
        android.util.Log.i("GESTURE", "system swipe moves=$moves")
        shot("gesture-03-panned.png")

        Thread.sleep(2000)
        val settled = camera()

        val frames = frameStats()
        FileOutputStream(File(outDir, "frames.txt")).use { it.write(frames.toByteArray()) }
        android.util.Log.i("GFX", frames.replace("\n", " | "))

        val report = StringBuilder()
        report.appendLine("GESTURE start=${before.first},${before.second}@${before.third}")
        report.appendLine("GESTURE zoomed=${zoomed.first},${zoomed.second}@${zoomed.third}")
        report.appendLine("GESTURE panned=${panned.first},${panned.second}@${panned.third}")
        report.appendLine("GESTURE settled=${settled.first},${settled.second}@${settled.third}")
        val text = report.toString()
        FileOutputStream(File(outDir, "gestures.txt")).use { it.write(text.toByteArray()) }
        android.util.Log.i("GESTURE", text)

        assertTrue(
            "pinching did not change the zoom (${before.third} then ${zoomed.third})",
            zoomed.third < before.third - 0.05
        )
        val moved = kotlin.math.abs(panned.first - zoomed.first) + kotlin.math.abs(panned.second - zoomed.second)
        assertTrue(
            "dragging did not move the camera (moved=$moved, camera stores=$moves)",
            moved > 0.00002 && moves >= 3
        )
        val drift = kotlin.math.abs(settled.first - panned.first) + kotlin.math.abs(settled.second - panned.second)
        assertTrue("the camera moved back by itself after the drag (drift=$drift)", drift < 0.00005)
    }

    /**
     * The two pictures that matter for 1.0.5: the heading arrow turned to a known direction on a
     * real map, and a walking route running along the roads drawn on that map.
     */
    @Test
    fun arrowAndRouteOnRealMap() {
        setOnboardingDone()
        dismissFirstRunOffer()
        Thread.sleep(1500)

        // the emulator console will not supply a heading, so the app is told one. Two headings a
        // quarter turn apart, so the picture cannot be misread.
        com.pointtracker.egypt.location.LocationProbe.bearingDegOverride = 90f
        compose.waitForIdle()
        Thread.sleep(2500)
        shot("arrow-90-east.png")

        com.pointtracker.egypt.location.LocationProbe.bearingDegOverride = 180f
        compose.waitForIdle()
        Thread.sleep(2500)
        shot("arrow-180-south.png")

        // a destination about 250 m north, so the route has to follow the streets between them
        compose.activity.runOnUiThread {
            val vm = androidx.lifecycle.ViewModelProvider(compose.activity)[com.pointtracker.egypt.ui.AppViewModel::class.java]
            vm.setPointBFromTap(30.0466, 31.2357)
        }
        compose.waitForIdle()
        val vm = androidx.lifecycle.ViewModelProvider(compose.activity)[com.pointtracker.egypt.ui.AppViewModel::class.java]
        // wait for the route to reach the screen, reading state only: re-queueing it crashed the app.
        // On this emulator a 380 m route takes about twenty seconds to build.
        var waitedMs = 0
        while (waitedMs < 90000 && vm.route.value?.ok != true) {
            Thread.sleep(1000)
            waitedMs += 1000
        }
        Thread.sleep(2000)
        // what the screen actually holds at the moment the picture is taken
        val pre = "PRE ok=${vm.route.value?.ok} dist=${vm.route.value?.distanceM} " +
            "routing=${vm.routing.value} points=${vm.route.value?.points?.size} " +
            "b=${vm.pointB.value?.lat},${vm.pointB.value?.lon}"
        android.util.Log.i("GESTURE", pre)
        FileOutputStream(File(outDir, "route-diag.txt"), true).use { it.write((pre + "\n").toByteArray()) }
        runCatching {
            FileOutputStream(File(outDir, "route-tree.txt"), true).use {
                it.write((compose.onRoot().printToString(maxDepth = 14) + "\n---\n").toByteArray())
            }
        }
        shot("route-on-road.png")
        Thread.sleep(3000)
        shot("route-on-road-late.png")

        // zoom out so the whole 378 m route is inside the short map area, not cut at its edge
        compose.onNodeWithTag("map").performTouchInput {
            pinch(
                start0 = center + Offset(-80f, 0f),
                end0 = center + Offset(-40f, 0f),
                start1 = center + Offset(80f, 0f),
                end1 = center + Offset(40f, 0f),
                durationMillis = 400
            )
        }
        compose.waitForIdle()
        Thread.sleep(2500)
        shot("route-fit.png")
        FileOutputStream(File(outDir, "route-diag.txt"), true).use {
            it.write(("FIT camera=" + camera() + "\n").toByteArray())
        }

        val r = vm.route.value
        val line = "ROUTE ok=${r?.ok} distanceM=${r?.distanceM} points=${r?.points?.size} " +
            "error=${r?.error} detail=${r?.errorDetail} snapA=${r?.startSnapDistanceM} snapB=${r?.endSnapDistanceM}"
        android.util.Log.i("GESTURE", line)
        FileOutputStream(File(outDir, "route-diag.txt"), true).use { it.write((line + "\n").toByteArray()) }
    }
}
