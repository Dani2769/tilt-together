package com.danail.tilttogether

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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
            // Exercise the actual host view with a loopback guest, without moving the test device.
            val token = host.state.value.round!!.token
            compose.waitUntil(10_000) { guest.state.value.round?.token == token }
            host.calibrated(token)
            guest.calibrated(token)
            compose.waitUntil(10_000) {
                host.input(token, 0f)
                guest.input(token, .7f)
                host.state.value.round?.steering?.y == .7f
            }
            compose.onNodeWithContentDescription("You, left and right").assertIsDisplayed()
            compose.onNodeWithContentDescription("Partner, up and down").assertIsDisplayed()
            compose.onNodeWithText("Pause").performClick()
            compose.waitUntil(10_000) { guest.state.value.round?.phase == CoopPhase.CALIBRATING }
            compose.onNodeWithText("Partner").assertDoesNotExist()
            click("Back to room")
            compose.onNodeWithText("Stay").performClick()
            compose.onNodeWithText("Calibrate").performScrollTo().assertIsDisplayed()
            assertEquals(CoopPhase.CALIBRATING, guest.state.value.round?.phase)
            click("Back to room")
            compose.onNodeWithText("End round").performClick()
            compose.waitUntil(10_000) { guest.state.value.round == null }
            assertEquals(CoopStatus.CONNECTED, guest.state.value.status)
            assertEquals(CoopStatus.CONNECTED, host.state.value.status)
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
