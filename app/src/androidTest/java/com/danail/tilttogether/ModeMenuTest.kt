package com.danail.tilttogether

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.lifecycle.ViewModelProvider
import com.danail.tilttogether.coop.COOP_COURSES
import com.danail.tilttogether.coop.CoopConnection
import com.danail.tilttogether.coop.CoopLobbyViewModel
import com.danail.tilttogether.coop.CoopPhase
import com.danail.tilttogether.coop.CoopStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class ModeMenuTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun click(label: String) =
        compose.onNodeWithText(label).performScrollTo().performClick()

    @Test fun courseGuideCanHostPracticeDirectly() {
        click("Co-op")
        if (compose.onAllNodesWithText("Host practice").fetchSemanticsNodes().isEmpty()) {
            click("Practice together")
        }
        click("Host practice")
        compose.onNodeWithText("Create room").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Practice together").assertExists()
        Espresso.pressBack()
        compose.onNodeWithText("Join game").performScrollTo().assertIsDisplayed()
    }

    @Test fun hostKeepsTheSameRoomWhenTheRoundTurnsSideways() {
        click("Co-op")
        click("Host game")
        val host = compose.runOnIdle {
            ViewModelProvider(compose.activity)[CoopLobbyViewModel::class.java].connection
        }
        val course = COOP_COURSES.indexOfFirst { it.name == "Cross Talk" }
        host.host("127.0.0.1", course)
        compose.waitUntil(10_000) { host.state.value.status == CoopStatus.WAITING }
        CoopConnection().use { guest ->
            val room = host.state.value
            guest.join(room.address, room.port, room.roomCode)
            compose.waitUntil(10_000) { guest.state.value.status == CoopStatus.CONNECTED }
            guest.setReady(true)
            click("Ready for Cross Talk")
            compose.waitUntil(10_000) { host.state.value.guestReady && host.state.value.hostReady }
            click("Start round")
            compose.waitUntil(30_000) {
                compose.onAllNodesWithText("Calibrate").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Calibrate").performScrollTo().assertIsDisplayed()
            compose.runOnIdle {
                assertSame(host, ViewModelProvider(compose.activity)[CoopLobbyViewModel::class.java].connection)
            }
            assertEquals(CoopPhase.CALIBRATING, guest.state.value.round?.phase)
            assertEquals(course, guest.state.value.round?.levelIndex)
            assertEquals(0f, guest.state.value.round!!.elapsed, 0f)
        }
    }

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
