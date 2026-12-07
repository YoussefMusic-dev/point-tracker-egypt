package com.pointtracker.egypt

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the real app on a real device/emulator: it must install, open, and every tab must show
 * its own screen. This is the check that a compiling project alone cannot give.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS
    )

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    /**
     * On a fresh install the app offers a map to download before anything else. The test declines
     * that (choosing an area instead of downloading on the test device) so the screens can be driven.
     */
    @Before
    fun dismissFirstRunOffer() {
        compose.waitForIdle()
        val offer = compose.onAllNodesWithText("Install a map to start").fetchSemanticsNodes()
        if (offer.isNotEmpty()) {
            compose.onNodeWithText("Choose another area").performClick()
            compose.waitForIdle()
            val back = compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes()
            if (back.isNotEmpty()) {
                compose.onNodeWithContentDescription("Back").performClick()
            }
            compose.waitForIdle()
        }
    }

    @Test
    fun opensOnTheMapWithPointAAndPointB() {
        compose.onNodeWithText("POINT A — CURRENT LOCATION").assertIsDisplayed()
        compose.onNodeWithText("POINT B — DESTINATION").assertIsDisplayed()
    }

    @Test
    fun everyTabOpensItsOwnScreen() {
        compose.onAllNodesWithText("Places").onFirst().performClick()
        compose.onNodeWithText("Search name, notes, tags, zone").assertIsDisplayed()

        compose.onAllNodesWithText("Routes").onFirst().performClick()
        compose.onNodeWithText("Saved routes").assertIsDisplayed()

        compose.onAllNodesWithText("Compounds").onFirst().performClick()
        compose.onNodeWithText("My compounds").assertIsDisplayed()

        compose.onAllNodesWithText("History").onFirst().performClick()
        compose.onNodeWithText("Walking history").assertIsDisplayed()

        compose.onAllNodesWithText("Map").onFirst().performClick()
        compose.onNodeWithText("POINT A — CURRENT LOCATION").assertIsDisplayed()
    }

    @Test
    fun settingsOpensAndCloses() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Language and appearance").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("POINT A — CURRENT LOCATION").assertIsDisplayed()
    }

    @Test
    fun offlineMapsScreenOpens() {
        compose.onNodeWithText("Offline maps").performClick()
        compose.onNodeWithText("Installed offline data").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("POINT A — CURRENT LOCATION").assertIsDisplayed()
    }
}
