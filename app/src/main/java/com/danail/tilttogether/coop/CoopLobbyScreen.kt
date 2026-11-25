package com.danail.tilttogether.coop

import com.danail.tilttogether.game.Sensitivity

import com.danail.tilttogether.audio.SoloMusicScene
import com.danail.tilttogether.audio.coopMusicScene
import com.danail.tilttogether.data.CoopRecordsRepository
import com.danail.tilttogether.game.PlayerSettings
import com.danail.tilttogether.game.formatTime

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import java.net.Inet4Address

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
        Column(modifier.fillMaxSize().background(Color(0xFF09051B)).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Connection lost", style = MaterialTheme.typography.headlineMedium, color = Color.Cyan)
            Text(lobby.message, color = Color.White)
            Text("${lobby.recoverySeconds}s remaining • Round frozen", color = Color.Yellow)
            Text("Use the same Wi-Fi. Both players will recalibrate after reconnecting.", color = Color.White)
            CircularProgressIndicator()
            Button(onClick = { connection.cancelRecovery() }) { Text("Return to lobby") }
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
    var hostAddress by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var addresses by remember { mutableStateOf(emptyList<String>()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val permission = "android.permission.ACCESS_LOCAL_NETWORK"
    val busy = lobby.status in listOf(CoopStatus.CONNECTING, CoopStatus.WAITING, CoopStatus.CONNECTED)

    fun refreshAddresses() {
        addresses = runCatching { wifiAddresses(context) }.getOrDefault(emptyList())
        if (role == CoopRole.HOST && hostAddress !in addresses) hostAddress = addresses.firstOrNull().orEmpty()
    }
    fun connect() {
        error = null
        runCatching {
            if (role == CoopRole.HOST) connection.host(hostAddress.trim())
            else connection.join(hostAddress.trim(), port.toIntOrNull() ?: 0, code.trim())
        }.onFailure { error = it.message ?: "Check the connection details." }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) connect() else error = "Local-network access is needed for co-op. Allow Nearby devices in Android app settings, then retry. Solo play is still available."
    }
    fun connectWithPermission() {
        if (!validLobbyAddress(hostAddress.trim())) {
            error = if (role == CoopRole.HOST) "Connect to Wi-Fi and refresh the address list." else "Enter the host's IPv4 address, for example 192.168.1.20."
        } else if (Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(permission)
        } else connect()
    }
    LaunchedEffect(role) { refreshAddresses() }
    val leave = { connection.leave(); onBack() }
    BackHandler(onBack = leave)

    Column(
        modifier.fillMaxSize().background(Color(0xFF09051B)).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TextButton(onClick = leave, modifier = Modifier.align(Alignment.Start)) { Text("Back to solo & lobby") }
        Text(if (role == CoopRole.HOST) "HOST GAME" else "JOIN GAME",
            style = MaterialTheme.typography.headlineMedium, color = Color(0xFF28F0FF), fontWeight = FontWeight.Black)
        Text("Connect both phones to the same Wi-Fi network.", color = Color(0xFFF7F4FF))
        CoopSensitivitySelector(sensitivity, onChange = onSensitivityChange)

        if (!busy) {
            if (role == CoopRole.HOST) {
                Text("Create a room, then share its address, port, and code with your partner.", color = Color(0xFFB8B2D8))
                if (addresses.isEmpty()) Text("No Wi-Fi IPv4 address found. Connect to Wi-Fi first.", color = Color(0xFFFFE45E))
                addresses.forEach { address ->
                    FilterChip(selected = address == hostAddress, onClick = { hostAddress = address }, label = { Text(address) })
                }
                TextButton(onClick = { refreshAddresses() }) { Text("Refresh Wi-Fi addresses") }
            } else {
                Text("Ask the host for the three details shown in their room.", color = Color(0xFFB8B2D8))
                OutlinedTextField(hostAddress, { hostAddress = it }, label = { Text("Host IP address") },
                    placeholder = { Text("192.168.1.20") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("6-digit room code") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            }
            Button(onClick = { connectWithPermission() }, enabled = role != CoopRole.HOST || hostAddress.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()) {
                Text(if (role == CoopRole.HOST) "CREATE ROOM" else "CONNECT")
            }
        }
        error?.let { Text(it, color = Color(0xFFFF9DBF)) }
        if (lobby.status != CoopStatus.IDLE) {
            Surface(color = Color(0xFF211A42), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(lobby.status.name.replace('_', ' '), color = Color(0xFF28F0FF), fontWeight = FontWeight.Bold)
                    if (lobby.status == CoopStatus.CONNECTING) CircularProgressIndicator()
                    if (lobby.port != 0 && busy) {
                        SelectionContainer {
                            Text("Address: ${lobby.address}\nPort: ${lobby.port}\nRoom code: ${lobby.roomCode}",
                                color = Color(0xFFF7F4FF), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Text(lobby.message, color = Color(0xFFB8B2D8))
                    if (lobby.status in listOf(CoopStatus.WAITING, CoopStatus.CONNECTED)) {
                        val selected = COOP_COURSES[lobby.selectedLevelIndex]
                        val practice = lobby.selectedLevelIndex == COOP_PRACTICE_INDEX
                        val splitClue = lobby.selectedLevelIndex == COOP_SPLIT_CLUE_INDEX
                        Text(when {
                            practice -> "PRACTICE TOGETHER"
                            splitClue -> "BONUS • ${selected.name}"
                            else -> "LEVEL ${lobby.selectedLevelIndex + 1} OF ${COOP_LEVELS.size} • ${selected.name}"
                        }, color = Color.Cyan,
                            style = MaterialTheme.typography.titleLarge)
                        Text(when {
                            practice -> "Guided • No timer • No health loss"
                            splitClue -> "Different clues on each screen • No timer"
                            else -> "${selected.difficulty.name} • ${selected.timeLimitSeconds}s"
                        }, color = Color.White)
                        Text(selected.description, color = Color.White)
                        if (lobby.selectedLevelIndex in COOP_LEVELS.indices) {
                            val record = records.load(lobby.selectedLevelIndex)
                            Text(if (record == null) "No team record on this device yet." else
                                "Local team bests • Score ${record.bestScore} • ${record.bestStars}/3 stars\n" +
                                    "Fastest ${formatTime(record.fastestSeconds)} • Fewest collisions ${record.fewestHits}", color = Color.Yellow)
                            Text("Records are saved per device, across co-op partners.", color = Color.White)
                        }
                        if (role == CoopRole.HOST) {
                            FilterChip(selected = practice, onClick = { connection.selectLevel(COOP_PRACTICE_INDEX) },
                                label = { Text("Practice together") })
                            COOP_LEVELS.forEachIndexed { index, level ->
                                FilterChip(selected = index == lobby.selectedLevelIndex,
                                    onClick = { connection.selectLevel(index) },
                                    label = { Text("${index + 1}. ${level.name}") })
                            }
                            FilterChip(selected = splitClue, onClick = { connection.selectLevel(COOP_SPLIT_CLUE_INDEX) },
                                label = { Text("Bonus: Split Clue") })
                            Text("Changing the level clears both Ready states.", color = Color(0xFFB8B2D8))
                        } else Text("The host selects the level. Ready when you agree to this course.", color = Color(0xFFB8B2D8))
                    }
                    if (lobby.status == CoopStatus.WAITING || lobby.status == CoopStatus.CONNECTED) {
                        Text("Host${if (role == CoopRole.HOST) " (you)" else ""}: ${if (lobby.hostReady) "Ready" else "Not ready"}", color = Color(0xFFF7F4FF))
                        Text("Player 2${if (role == CoopRole.GUEST) " (you)" else ""}: ${if (lobby.status == CoopStatus.WAITING) "Waiting to join" else if (lobby.guestReady) "Ready" else "Not ready"}", color = Color(0xFFF7F4FF))
                    }
                    if (lobby.status == CoopStatus.CONNECTED) {
                        val ready = if (role == CoopRole.HOST) lobby.hostReady else lobby.guestReady
                        Button(onClick = { connection.setReady(!ready) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (ready) "NOT READY" else "READY")
                        }
                        if (lobby.hostReady && lobby.guestReady) Text("Both players are ready!", color = Color(0xFF43FF9C))
                        if (role == CoopRole.HOST) Button(onClick = connection::startGame,
                            enabled = lobby.hostReady && lobby.guestReady, modifier = Modifier.fillMaxWidth()) { Text("START GAME") }
                        else Text("The host starts the round when both players are ready.", color = Color(0xFFB8B2D8))
                    }
                }
            }
            if (busy) OutlinedButton(onClick = { connection.leave() }) {
                Text(if (role == CoopRole.HOST) "CLOSE ROOM" else "DISCONNECT")
            }
        }
        Text("Play three campaign courses, practice together, or try the Split Clue bonus. Host starts on left/right; guest starts on up/down. Calibrate in landscape before each round.", color = Color(0xFFFFE45E))
        Text("Can't connect? Check Wi-Fi and the host's details. Guest/public Wi-Fi may block connections between phones.",
            style = MaterialTheme.typography.bodySmall, color = Color(0xFFB8B2D8))
    }
}
