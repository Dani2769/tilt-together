package com.danail.tilttogether.coop

import com.danail.tilttogether.game.Sensitivity

import com.danail.tilttogether.audio.SoloMusicScene
import com.danail.tilttogether.audio.coopMusicScene
import com.danail.tilttogether.data.CoopRecordsRepository
import com.danail.tilttogether.game.PlayerSettings

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import java.net.Inet4Address
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import com.danail.tilttogether.ui.*
import com.danail.tilttogether.ui.theme.*

class CoopLobbyViewModel : ViewModel() {
    val connection = CoopConnection()
    override fun onCleared() { connection.close() }
}

private fun wifiAddresses(context: Context): List<String> {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    return manager.allNetworks.filter { network ->
        manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }.flatMap { network ->
        manager.getLinkProperties(network)?.linkAddresses.orEmpty().mapNotNull {
            (it.address as? Inet4Address)?.hostAddress
        }
    }.distinct()
}

@Composable
fun CoopLobbyScreen(
    role: CoopRole,
    hostCourse: Int,
    connection: CoopConnection,
    onBack: () -> Unit,
    sensitivity: Sensitivity = Sensitivity.MEDIUM,
    onSensitivityChange: (Sensitivity) -> Unit,
    playerSettings: PlayerSettings,
    onPlayerSettingsChange: (PlayerSettings) -> Unit,
    onMusicSceneChange: (SoloMusicScene?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val records = remember { CoopRecordsRepository(context) }
    val lobby by connection.state.collectAsState()
    val round = lobby.round
    // Use the activity-retained players, also during shared pause/calibration.
    // SideEffect applies current volume settings without restarting either track.
    SideEffect { onMusicSceneChange(if (lobby.status == CoopStatus.RECONNECTING) SoloMusicScene.MENU else coopMusicScene(round?.phase)) }
    if (lobby.status == CoopStatus.RECONNECTING) {
        BackHandler { connection.cancelRecovery() }
        ArcadePage("Reconnecting", { connection.cancelRecovery() }, modifier) {
            Panel {
                Kicker("ROUND FROZEN    /    ${lobby.recoverySeconds}s", NeonYellow)
                Text(lobby.message)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Stay on the same Wi-Fi. Both players will recalibrate when the connection returns.", color = NeonMutedText)
                OutlinedButton(onClick = { connection.cancelRecovery() }) { Text("End recovery") }
            }
        }
        return
    }
    if (round != null && lobby.status == CoopStatus.CONNECTED) {
        key(round.roundId) {
        CoopGameScreen(connection, role, round, sensitivity, onSensitivityChange,
            playerSettings, onPlayerSettingsChange,
            onLeave = { connection.leave(); onBack() })
        }
        return
    }

    val host = role == CoopRole.HOST
    val waiting = lobby.status == CoopStatus.WAITING
    val connected = lobby.status == CoopStatus.CONNECTED
    val leave = { connection.leave(); onBack() }
    BackHandler(onBack = leave)
    if (waiting || connected) {
        ArcadePage(if (waiting) "Your room" else "Team room", leave, modifier) {
            if (waiting) {
                Panel {
                    AdvertiseRoom(lobby.address, lobby.port)
                    Kicker("GUEST ROOM CODE", NeonGreen)
                    SelectionContainer {
                        Text(lobby.roomCode, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = 5.sp,
                            fontWeight = FontWeight.Black)
                    }
                    SelectionContainer { Text("IP   ${lobby.address}     /     Port   ${lobby.port}", color = NeonMutedText) }
                    Text(lobby.message, color = NeonYellow, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Panel {
                    Kicker("CONNECTED    /    ROOM ${lobby.port}", NeonGreen)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        ReadyStatus(if (host) "You  ↔" else "Host  ↔", lobby.hostReady)
                        ReadyStatus(if (host) "Guest  ↕" else "You  ↕", lobby.guestReady)
                    }
                    val ready = if (host) lobby.hostReady else lobby.guestReady
                    if (host && lobby.hostReady && lobby.guestReady) {
                        Action("Start round", connection::startGame)
                    }
                    if (ready) {
                        OutlinedButton(onClick = { connection.setReady(false) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Cancel ready")
                        }
                        if (!host && lobby.hostReady) Text("Waiting for the host to start.", color = NeonMutedText)
                    } else {
                        Action("Ready for ${COOP_COURSES[lobby.selectedLevelIndex].name}", { connection.setReady(true) })
                    }
                }
            }
            val index = lobby.selectedLevelIndex
            Panel(stroke = NeonPurple.copy(alpha = .6f)) {
                CourseBrief(COOP_COURSES[index], courseLabel(index), NeonPurple, records.load(index)?.summary())
                if (host) {
                    var choose by rememberSaveable { mutableStateOf(false) }
                    OutlinedButton(onClick = { choose = true }, modifier = Modifier.fillMaxWidth()) { Text("Change course") }
                    if (choose) CourseDialog(index, onSelect = {
                        choose = false
                        connection.selectLevel(it)
                    }, close = { choose = false })
                } else Text("The host chooses the course.", color = NeonMutedText)
            }
            Text("Turn both devices sideways for calibration. You can adjust sensitivity after the round opens.",
                color = NeonMutedText, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { connection.leave() }, modifier = Modifier.fillMaxWidth()) {
                Text(if (host) "Close room" else "Disconnect")
            }
        }
        return
    }
    if (lobby.status == CoopStatus.CONNECTING) {
        ArcadePage(if (host) "Creating room" else "Joining room", leave, modifier) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = { connection.leave() }) { Text("Cancel") }
        }
        return
    }

    var hostAddress by rememberSaveable { mutableStateOf(lobby.address) }
    var port by rememberSaveable { mutableStateOf(lobby.port.takeIf { it != 0 }?.toString().orEmpty()) }
    var code by rememberSaveable { mutableStateOf(lobby.roomCode) }
    var addresses by remember { mutableStateOf(emptyList<String>()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var discovering by remember { mutableStateOf(false) }
    var discoveryRequested by rememberSaveable { mutableStateOf(false) }
    val permission = "android.permission.ACCESS_LOCAL_NETWORK"
    fun refreshAddresses() {
        addresses = runCatching { wifiAddresses(context) }.getOrDefault(emptyList())
        if (hostAddress !in addresses) hostAddress = addresses.firstOrNull().orEmpty()
    }
    fun proceed() {
        error = null
        if (discoveryRequested) discovering = true
        else runCatching {
            if (host) connection.host(hostAddress.trim(), hostCourse)
            else connection.join(hostAddress.trim(), port.toIntOrNull() ?: 0, code)
        }.onFailure { error = it.message ?: "Check the room details." }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) proceed() else error = "Allow local network access in Android app settings, then try again."
    }
    fun start(find: Boolean = false) {
        discoveryRequested = find
        error = when {
            find -> null
            !validLobbyAddress(hostAddress.trim()) -> if (host) "Connect to Wi-Fi and refresh." else "Enter the host’s IPv4 address."
            !host && (port.toIntOrNull() ?: 0) !in 1..65535 -> "Enter a port between 1 and 65535."
            !host && code.length != 6 -> "Enter the six-digit room code."
            else -> null
        }
        if (error != null) return
        if (Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(permission)
        } else proceed()
    }
    LaunchedEffect(role) { if (host) refreshAddresses() }
    ArcadePage(if (host) "Host game" else "Join game", leave, modifier) {
        Panel {
            Kicker(if (host) "HOST    /    LEFT & RIGHT" else "GUEST    /    UP & DOWN", if (host) NeonGreen else NeonPurple)
            if (host) {
                Text(COOP_COURSES[hostCourse].name, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                Text("Create a room on your Wi-Fi and give the six-digit code to your partner.")
                if (addresses.isEmpty()) Text("Connect to Wi-Fi, then refresh your address.", color = NeonYellow)
                addresses.forEach { address ->
                    FilterChip(selected = address == hostAddress, onClick = { hostAddress = address }, label = { Text(address) })
                }
                TextButton(onClick = { refreshAddresses() }) { Text("Refresh Wi-Fi addresses") }
            } else {
                Text("Find the host on the same Wi-Fi or type their room details.", color = NeonMutedText)
                OutlinedButton(onClick = { if (discovering) discovering = false else start(find = true) },
                    modifier = Modifier.fillMaxWidth()) { Text(if (discovering) "Stop searching" else "Find nearby rooms") }
                if (discovering) NearbyRooms { address, foundPort ->
                    hostAddress = address
                    port = foundPort.toString()
                    discovering = false
                    error = null
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(hostAddress, { hostAddress = it.trim().take(15) }, label = { Text("Host IP") },
                        placeholder = { Text("192.168.1.20") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1.8f))
                    OutlinedTextField(port, { port = it.filter { c -> c in '0'..'9' }.take(5) }, label = { Text("Port") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f))
                }
                OutlinedTextField(code, { code = it.filter { c -> c in '0'..'9' }.take(6) }, label = { Text("6-digit room code") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth())
            }
            (error ?: lobby.message.takeIf { it.isNotEmpty() })?.let { Text(it, color = NeonDanger) }
            Action(if (host) "Create room" else "Connect", { start() }, enabled = !host || hostAddress.isNotEmpty())
        }
        Text("Both players need the same app version. Some campus and guest networks block connections between devices.",
            color = NeonMutedText, style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CoopSensitivitySelector(sensitivity, onChange = onSensitivityChange)
        }
    }
}

@Composable
private fun ReadyStatus(name: String, ready: Boolean) {
    Column {
        Text(name, fontWeight = FontWeight.Bold)
        Text(if (ready) "Ready" else "Not ready", color = if (ready) NeonGreen else NeonMutedText)
    }
}

@Composable
private fun CourseDialog(selected: Int, onSelect: (Int) -> Unit, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("Choose course") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Changing course clears both ready checks.", color = NeonMutedText)
                courseOrder.forEach { i ->
                    val label = when (i) {
                        COOP_PRACTICE_INDEX -> "Practice together"
                        COOP_SPLIT_CLUE_INDEX -> "Bonus  ·  Split Clue"
                        else -> "${i+1}   ${COOP_COURSES[i].name}"
                    }
                    TextButton(onClick = { onSelect(i) }, modifier = Modifier.fillMaxWidth()) {
                        Text(label, Modifier.weight(1f), color = if (selected == i) NeonGreen else NeonText)
                        if (selected == i) Text("✓")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Cancel") } })
}
