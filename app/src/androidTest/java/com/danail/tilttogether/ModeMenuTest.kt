package com.danail.tilttogether

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import org.junit.Rule
import org.junit.Test

class ModeMenuTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun click(label: String) =
        compose.onNodeWithText(label).performScrollTo().performClick()

    @Test fun separateMenusAndSystemBackRestoreThePlayersMode() {
        click("Solo")
        compose.onNodeWithText("Host game").assertDoesNotExist()
        click("Settings")
        Espresso.pressBack()
        compose.onNodeWithText("Solo").assertIsDisplayed()
        Espresso.pressBack()
        click("Co-op")
        compose.onNodeWithText("Continue solo").assertDoesNotExist()
        click("Join game")
        compose.onNodeWithText("Find nearby rooms").performScrollTo().assertIsDisplayed()
        click("Connect")
        compose.onNodeWithText("Enter the host’s IPv4 address.").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Host game").performScrollTo().assertIsDisplayed()
        Espresso.pressBack()
        compose.onNodeWithText("Solo").assertIsDisplayed()
        compose.onNodeWithText("Co-op").assertIsDisplayed()
    }
}
