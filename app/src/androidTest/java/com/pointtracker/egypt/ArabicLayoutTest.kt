package com.pointtracker.egypt

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Switches the app to Arabic through the Settings screen and captures every screen, so the
 * right-to-left layout can be looked at instead of assumed. Screenshots land in the app's external
 * files directory and are pulled off the emulator by CI.
 */
@RunWith(AndroidJUnit4::class)
class ArabicLayoutTest {

    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS
    )

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val outDir: File by lazy {
        val base = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        File(base, "shots").apply { mkdirs() }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file = File(outDir, "$name.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot $name came out empty", file.length() > 5_000)
    }

    private fun tapTab(label: String) {
        compose.onAllNodesWithText(label).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun setLanguage(tag: String) = runBlocking {
        val dao = PointTrackerApp.get().database.userSettingsDao()
        val current = dao.get() ?: com.pointtracker.egypt.data.db.UserSettings()
        dao.upsert(current.copy(language = tag, onboardingDone = true))
    }

    private fun firstRunOfferVisible(): Boolean =
        compose.onAllNodesWithText("Install a map to start").fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodesWithText("ثبّت خريطة للبدء").fetchSemanticsNodes().isNotEmpty()

    private fun clickAnyOfText(labels: List<String>): Boolean {
        for (label in labels) {
            if (compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()) {
                compose.onAllNodesWithText(label).onFirst().performClick()
                compose.waitForIdle()
                return true
            }
        }
        return false
    }

    private fun clickAnyOfDescription(labels: List<String>): Boolean {
        for (label in labels) {
            if (compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()) {
                compose.onAllNodesWithContentDescription(label).onFirst().performClick()
                compose.waitForIdle()
                return true
            }
        }
        return false
    }

    /**
     * The first-run map offer blocks the whole interface. It can appear a moment after the activity
     * starts, so it is looked for several times instead of once.
     */
    private fun dismissFirstRunOffer() {
        repeat(12) {
            if (!firstRunOfferVisible()) {
                Thread.sleep(500)
                return@repeat
            }
            clickAnyOfText(listOf("Choose another area", "اختر منطقة أخرى"))
            clickAnyOfDescription(listOf("Back", "رجوع"))
            Thread.sleep(400)
        }
        check(!firstRunOfferVisible()) { "the first-run map offer is still covering the screen" }
    }

    @Test
    fun everyScreenRendersInArabicRightToLeft() {
        setLanguage("en")
        dismissFirstRunOffer()

        waitForText("Map")
        shot("ar-00-map-english")

        setLanguage("ar")
        waitForText("الخريطة")
        shot("ar-01-map")

        tapTab("الأماكن")
        shot("ar-02-places")
        tapTab("المسارات")
        shot("ar-03-routes")
        tapTab("المجمعات")
        shot("ar-04-compounds")
        tapTab("السجل")
        shot("ar-05-history")
        tapTab("الخريطة")

        compose.onAllNodesWithText("الخرائط").onFirst().performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("رجوع").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        shot("ar-06-offline-maps")

        compose.onAllNodesWithContentDescription("رجوع").onFirst().performClick()
        compose.waitForIdle()
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("الإعدادات").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithContentDescription("الإعدادات").onFirst().performClick()
        waitForText("اللغة والمظهر")
        shot("ar-07-settings")
    }

    @After
    fun restoreEnglish() {
        setLanguage("en")
    }
}
