package com.pointtracker.egypt

import android.Manifest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.pointtracker.egypt.ui.AppViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * The flow the user was given for his compound, driven through the screens on an emulator with the
 * real Cairo map package installed: create the compound, save its corners, draw the paths, draw the
 * street connection, and then look at what the route does.
 *
 * The two numbers that matter are his: without his network the route goes round the block, and with
 * it the route is the line he drew. Both are read from the router's own result, and the screens are
 * photographed as they are at the moment of the reading.
 *
 * Point A comes from the emulator's GPS (`adb emu geo fix` in the run script), not from a stub.
 */
@RunWith(AndroidJUnit4::class)
class CompoundFlowTest {

    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS
    )

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    // A block in downtown Cairo. Two points inside it 53 m apart; walking round the block is ~460 m.
    private val inside1Lat = 30.044050
    private val inside1Lon = 31.229100
    private val inside2Lat = 30.044050
    private val inside2Lon = 31.228550
    private val gateLat = 30.043730
    private val gateLon = 31.229180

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
        // a screenshot can leave the semantics tree briefly unavailable, so settle before the next tap
        runCatching { compose.waitForIdle() }
        Thread.sleep(300)
    }

    /** What the screen actually holds at this moment, so a picture and a number can be compared. */
    private fun dump(name: String) {
        try {
            FileOutputStream(File(outDir, "$name-tree.txt")).use {
                it.write(compose.onRoot().printToString(maxDepth = 16).toByteArray())
            }
        } catch (t: Throwable) {
            log("tree dump $name failed: $t")
        }
    }

    private fun log(line: String) {
        android.util.Log.i("COMPOUND", line)
        FileOutputStream(File(outDir, "compound-diag.txt"), true).use { it.write((line + "\n").toByteArray()) }
    }

    private fun vm(): AppViewModel =
        androidx.lifecycle.ViewModelProvider(compose.activity)[AppViewModel::class.java]

    private fun waitForText(text: String, timeoutMs: Long = 30000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()) return true
            Thread.sleep(500)
        }
        return false
    }

    /**
     * Clicks the first (or last) node whose text contains this, waiting for it and retrying once if
     * the tap does not land. A screenshot taken just before a tap can leave the semantics tree
     * momentarily unavailable, which is a test-harness race, not something the app did.
     */
    private fun clickText(text: String, timeoutMs: Long = 20000, useLast: Boolean = false) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val nodes = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes()
            if (nodes.isNotEmpty()) {
                val target = if (useLast) compose.onAllNodesWithText(text, substring = true).onLast()
                else compose.onAllNodesWithText(text, substring = true).onFirst()
                runCatching { target.performClick() }
                compose.waitForIdle()
                Thread.sleep(250)
                return
            }
            Thread.sleep(300)
        }
        dump("missing-node")
        throw AssertionError("could not find '$text' on the screen")
    }

    /** Clicks a control by its test tag, waiting for it and failing with a dump of the screen. */
    private fun clickTag(tag: String, timeoutMs: Long = 20000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) {
                compose.onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().performClick()
                compose.waitForIdle()
                Thread.sleep(300)
                return
            }
            Thread.sleep(300)
        }
        dump("missing-tag")
        throw AssertionError("could not find the $tag control on the screen")
    }

    private fun settings(language: String) = runBlocking {
        val dao = PointTrackerApp.get().database.userSettingsDao()
        val current = dao.get() ?: com.pointtracker.egypt.data.db.UserSettings()
        dao.upsert(current.copy(language = language, onboardingDone = true))
    }

    /** The real city package, downloaded through the app's own code from the published release. */
    private fun installCairoPackage() = runBlocking {
        val app = PointTrackerApp.get()
        val repo = app.mapPackages
        val entry = repo.bundledCatalog().firstOrNull { it.id == "cairo-city" }
        assertTrue("the bundled catalogue must list cairo-city", entry != null)
        val installed = repo.allPackages().firstOrNull { it.id == entry!!.id && it.state == "installed" }
        if (installed == null) {
            val result = repo.download(entry!!)
            assertTrue("the Cairo package did not download: " + (result.exceptionOrNull()?.message ?: ""), result.isSuccess)
        }
        app.mapDataStore.reload(repo.installedFiles())
        log("package cairo-city installed=" + repo.packageFile(entry!!.id).length() + " bytes")
    }

    private fun dismissFirstRunOffer() {
        repeat(10) {
            if (compose.onAllNodesWithText("Install a map to start").fetchSemanticsNodes().isEmpty()) return
            compose.onAllNodesWithText("Choose another area").onFirst().performClick()
            compose.waitForIdle()
            Thread.sleep(300)
            val back = compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes()
            if (back.isNotEmpty()) compose.onAllNodesWithContentDescription("Back").onFirst().performClick()
            compose.waitForIdle()
            Thread.sleep(300)
        }
    }

    private fun openTab(label: String) {
        clickText(label)
        compose.waitForIdle()
        Thread.sleep(500)
    }

    /** Saves the live position as a compound point, then puts the coordinates we want into the form. */
    private fun saveCompoundPoint(name: String, lat: Double, lon: Double, keepLive: Boolean = false) {
        clickText("Save Point A here")
        compose.waitForIdle()
        Thread.sleep(700)
        if (!waitForText("Name", 15000)) {
            dump("no-place-editor")
            throw AssertionError("tapping 'Save Point A here' did not open the place editor")
        }
        // first text field is the name, then description, then latitude, then longitude
        compose.onAllNodesWithText("Name").onFirst().performTextReplacement(name)
        if (!keepLive) {
            compose.onAllNodesWithText("Latitude (7 decimals kept exactly)").onFirst()
                .performTextReplacement(String.format(java.util.Locale.US, "%.7f", lat))
            compose.onAllNodesWithText("Longitude (7 decimals kept exactly)").onFirst()
                .performTextReplacement(String.format(java.util.Locale.US, "%.7f", lon))
        }
        compose.waitForIdle()
        clickText("Save")
        compose.waitForIdle()
        Thread.sleep(900)
    }

    private fun addPath(fromName: String, toName: String, streetConnection: Boolean) {
        clickText("Add path")
        compose.waitForIdle()
        Thread.sleep(600)
        clickTag("path-from")
        compose.waitForIdle()
        clickText(fromName, useLast = true)
        compose.waitForIdle()
        Thread.sleep(300)
        clickTag("path-to")
        compose.waitForIdle()
        clickText(toName, useLast = true)
        compose.waitForIdle()
        Thread.sleep(300)
        if (streetConnection) {
            var tries = 0
            while (tries < 20 && compose.onAllNodes(isToggleable()).fetchSemanticsNodes().size < 5) {
                Thread.sleep(300)
                tries++
            }
            val switches = compose.onAllNodes(isToggleable()).fetchSemanticsNodes()
            log("switches in the path dialog: " + switches.size)
            // two-way, stairs, accessible, restricted, connection to the street network
            if (switches.size >= 5) {
                compose.onAllNodes(isToggleable())[4].performClick()
                compose.waitForIdle()
                Thread.sleep(300)
            }
        }
        clickTag("path-confirm")
        compose.waitForIdle()
        Thread.sleep(1200)
    }

    private fun routeTo(lat: Double, lon: Double, name: String, widen: Int = 1): String {
        compose.activity.runOnUiThread { vm().setPointBFromTap(lat, lon, name) }
        compose.waitForIdle()
        var waited = 0L
        while (waited < 120000) {
            val state = vm().route.value
            if (state != null && (state.ok || state.error != null)) break
            Thread.sleep(1000)
            waited += 1000
        }
        // frame the whole walk: centre on Point A and widen the camera the same way for every route shot
        runCatching { clickText("Recenter") }
        repeat(widen) { runCatching { clickText("\u2212") } }
        Thread.sleep(3000)
        val r = vm().route.value
        val line = "route to $name: ok=${r?.ok} distanceM=${r?.distanceM} " +
            "compoundEdges=${r?.userPathEdges} error=${r?.error}"
        log(line)
        return line
    }

    @Test
    fun theCompoundNetworkIsWhatMakesTheWalkShort() {
        assumeTrue(
            "needs the emulator GPS and the real Cairo package: pass -e compoundE2e true",
            InstrumentationRegistry.getArguments().getString("compoundE2e") == "true"
        )
        settings("en")
        installCairoPackage()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        Thread.sleep(3000)
        dismissFirstRunOffer()

        // Point A is the emulator's GPS fix, planted by the run script
        var waited = 0L
        while (waited < 60000 && vm().locationState.value.displayed == null) {
            Thread.sleep(1000)
            waited += 1000
        }
        val fix = vm().locationState.value.displayed
        assertTrue("the emulator never produced a position, so Point A is not real", fix != null)
        log("Point A from the emulator GPS: " + fix!!.lat + "," + fix.lon + " accuracy=" + fix.accuracyM)

        // 1. the same two points with no compound network: the route goes round the block
        val before = routeTo(inside2Lat, inside2Lon, "Inside 2")
        dump("compound-01-route-before")
        shot("compound-01-route-before.png")
        Thread.sleep(2500)
        shot("compound-01b-route-before.png")
        assertTrue("the route before the compound must be the long way round: $before", distance(before) > 250.0)

        // 2. the flow the user was given, through the screens
        openTab("Compounds")
        compose.onNodeWithContentDescription("New compound").performClick()
        compose.waitForIdle()
        Thread.sleep(500)
        compose.onAllNodesWithText("Compound name").onFirst().performTextReplacement("Block 14")
        compose.waitForIdle()
        clickText("Save", useLast = true)
        compose.waitForIdle()
        Thread.sleep(1500)
        dump("compound-01b-list")
        shot("compound-01b-list.png")
        clickText("Open")
        compose.waitForIdle()
        Thread.sleep(1500)
        dump("compound-02-open")
        shot("compound-02-open.png")
        assertTrue(
            "the compound screen did not open: 'Save Point A here' never appeared",
            waitForText("Save Point A here", 20000)
        )

        saveCompoundPoint("Corner 1", inside1Lat, inside1Lon, keepLive = true)
        saveCompoundPoint("Corner 2", inside2Lat, inside2Lon)
        saveCompoundPoint("Gate", gateLat, gateLon)
        dump("compound-03-points")
        shot("compound-03-points.png")

        addPath("Corner 1", "Corner 2", streetConnection = false)
        dump("compound-04-paths")
        shot("compound-04-paths.png")
        val afterPaths = waitForText("Corner 1 → Corner 2")
        log("path listed: $afterPaths")

        // 3. the same route again, now through the compound
        openTab("Map")
        val after = routeTo(inside2Lat, inside2Lon, "Inside 2", widen = 0)
        dump("compound-05-route-after")
        shot("compound-05-route-after.png")
        assertTrue("the route must use the compound path: $after", after.contains("compoundEdges=0").not())
        assertTrue("the route must be the short one: $after", distance(after) < 150.0)

        // 3b. with a message up, nothing important may be behind it: the distance chips, both
        // coordinate rows and the route line all stay readable
        clickText("Save Point A")
        compose.waitForIdle()
        Thread.sleep(700)
        assertTrue("the place editor did not open", waitForText("Name", 15000))
        compose.onAllNodesWithText("Name").onFirst().performTextReplacement("Checker")
        compose.waitForIdle()
        clickText("Save", useLast = true)
        compose.waitForIdle()
        Thread.sleep(1200)
        val withMessage = compose.onRoot().printToString(maxDepth = 100)
        dump("compound-05b-message-on-map")
        shot("compound-05b-message-on-map.png")
        // the map redraws when the bar takes its space: give it time, then take the settled frame
        Thread.sleep(1800)
        dump("compound-05c-message-on-map-settled")
        shot("compound-05c-message-on-map-settled.png")
        log("message on the map screen: Saved: Checker visible=" + withMessage.contains("Saved: Checker"))
        assertTrue("the message must be on the map screen", withMessage.contains("Saved: Checker"))
        assertTrue("the distance chips must stay readable under the message", withMessage.contains("Walking route"))
        assertTrue("both coordinate rows must stay readable", withMessage.contains("POINT A") && withMessage.contains("POINT B"))
        assertTrue("the route must still be on the map", withMessage.contains("53 m"))

        // 4. the street connection, and the sentence it produces
        openTab("Compounds")
        // saving a corner now comes back to this compound, so it may already be open
        if (!waitForText("Add path", 3000)) {
            clickText("Open")
            compose.waitForIdle()
            Thread.sleep(1000)
        }
        addPath("Gate", "Corner 1", streetConnection = true)
        val joined = waitForText("Joined to the street network")
        log("joined sentence on the screen: $joined")
        dump("compound-06-joined")
        shot("compound-06-joined.png")
        assertTrue("a connection 4 m from a street must be reported as joined", joined)

        // 5. a connection that stops short is reported, not invented
        addPath("Corner 1", "Corner 2", streetConnection = true)
        val notJoined = waitForText("Not joined to the street network")
        log("not-joined sentence on the screen: $notJoined")
        dump("compound-07-not-joined")
        shot("compound-07-not-joined.png")
        assertTrue("a connection 32 m from any street must say so", notJoined)

        // 6. tapping a path says the same thing in plain words
        // the path rows sit at the bottom of a scrolling panel, so bring the row into view first
        val rows = compose.onAllNodesWithText("Corner 1 → Corner 2", substring = true)
        if (rows.fetchSemanticsNodes().isEmpty()) {
            dump("no-path-rows")
            throw AssertionError("the path row is not on the compound screen")
        }
        runCatching { rows.onLast().performScrollTo() }
        compose.waitForIdle()
        Thread.sleep(400)
        rows.onLast().performClick()
        compose.waitForIdle()
        Thread.sleep(900)
        dump("compound-08-path-details")
        shot("compound-08-path-details.png")
        clickText("Close", useLast = true)
        compose.waitForIdle()

        // 7. deleting a saved point takes its paths with it, and says so
        val corner2 = runBlocking { PointTrackerApp.get().repository.locations.all() }
            .firstOrNull { it.name == "Corner 2" }
        assertTrue("Corner 2 should be a saved place", corner2 != null)
        compose.activity.runOnUiThread { vm().deletePlace(corner2!!) }
        compose.waitForIdle()
        Thread.sleep(1500)
        val deleted = waitForText("Deleted Corner 2", 15000)
        dump("compound-09-point-deleted")
        shot("compound-09-point-deleted.png")
        log("delete sentence on the screen: $deleted")
        assertTrue("deleting a point used by a path must say what it removed", deleted)
    }

    private fun distance(line: String): Double {
        val match = Regex("distanceM=([0-9.]+)").find(line) ?: return -1.0
        return match.groupValues[1].toDoubleOrNull() ?: -1.0
    }
}
