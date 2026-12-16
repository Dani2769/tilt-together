package com.danail.tilttogether.coop

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.danail.tilttogether.ui.theme.NeonGreen
import com.danail.tilttogether.ui.theme.NeonMutedText
import java.io.Closeable
import java.net.Inet4Address
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val ROOM_TYPE = "_tilttogether._tcp"
private const val MAX_ROOMS = 16
private data class Room(val address: String, val port: Int)

@Suppress("DEPRECATION")
private fun Context.roomNetwork(address: String?): Network {
    val manager = checkNotNull(getSystemService(ConnectivityManager::class.java))
    return manager.allNetworks.first { network ->
        manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
            manager.getLinkProperties(network)?.linkAddresses.orEmpty().any {
                it.address is Inet4Address && (address == null || it.address.hostAddress == address)
            }
    }
}

// Stop publishing/browsing on leaving this screen or putting the app in the background.
// All callbacks that update the UI run in this foreground scope, including on older devices.
@Composable
private fun RoomSession(
    address: String? = null,
    port: Int = 0,
    onFailure: () -> Unit,
    start: CoroutineScope.(NsdManager, Network) -> Closeable
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    LaunchedEffect(lifecycle, address, port) {
        if (lifecycle == null) {
            onFailure()
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val session = runCatching {
                start(checkNotNull(context.getSystemService(NsdManager::class.java)), context.roomNetwork(address))
            }.getOrElse {
                onFailure()
                return@repeatOnLifecycle
            }
            try {
                awaitCancellation()
            } finally {
                runCatching { session.close() }
            }
        }
    }
}

@Composable
internal fun AdvertiseRoom(address: String, port: Int) {
    val fallback = "Share the address and port manually."
    var status by remember(address, port) { mutableStateOf("Starting discovery…") }
    RoomSession(address, port, onFailure = { status = fallback }) { manager, wifi ->
        status = "Starting discovery…"
        val service = NsdServiceInfo()
        service.serviceType = ROOM_TYPE
        service.serviceName = "TiltTogether $port"
        service.port = port
        if (Build.VERSION.SDK_INT >= 33) service.network = wifi
        // The socket is bound to one selected address. Never advertise the six-digit code.
        service.setAttribute("ipv4", address)
        service.setAttribute("version", COOP_PROTOCOL_VERSION)
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                launch { status = fallback }
            }
            override fun onServiceRegistered(info: NsdServiceInfo) {
                launch { status = "Visible on Wi-Fi" }
            }
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
        }
        manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
        Closeable { manager.unregisterService(listener) }
    }
    Text("Room $port   ·   $status", color = NeonGreen, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun NearbyRooms(onSelect: (String, Int) -> Unit) {
    val rooms = remember { mutableStateMapOf<String, Room>() }
    var unavailable by remember { mutableStateOf(false) }
    val failed = { rooms.clear(); unavailable = true }
    RoomSession(onFailure = failed) { manager, wifi ->
        unavailable = false
        rooms.clear()
        val scope = this
        val active = mutableMapOf<String, Job>()
        val legacyResolver = Mutex()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                val name = info.serviceName ?: return
                scope.launch {
                    if (name in active || active.size >= MAX_ROOMS || unavailable) return@launch
                    active[name] = scope.launch {
                        if (Build.VERSION.SDK_INT >= 34) {
                            watchRoom(manager, info) { room ->
                                if (room != null) rooms[name] = room else rooms.remove(name)
                            }
                        } else {
                            // Older NSD stacks allow just one outstanding resolution at a time.
                            legacyResolver.withLock { resolveOnce(manager, info) }?.let { rooms[name] = it }
                        }
                    }
                }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                val name = info.serviceName ?: return
                scope.launch {
                    active.remove(name)?.cancel()
                    rooms.remove(name)
                }
            }
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) { scope.launch { failed() } }
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
        }
        if (Build.VERSION.SDK_INT >= 33) {
            val main = Executor { callback -> scope.launch { callback.run() } }
            manager.discoverServices(ROOM_TYPE, NsdManager.PROTOCOL_DNS_SD, wifi, main, listener)
        } else {
            manager.discoverServices(ROOM_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
        Closeable { manager.stopServiceDiscovery(listener) }
    }
    Column {
        Text(when {
            unavailable -> "Discovery unavailable. Enter the host’s address and port manually."
            rooms.isEmpty() -> "Looking on Wi-Fi… If your room is missing, enter the details manually."
            else -> "Tap your room, then enter the code from the host."
        }, color = NeonMutedText, style = MaterialTheme.typography.bodyMedium)
        for (room in rooms.values.distinct().sortedBy { it.port }) {
            OutlinedButton(onClick = { onSelect(room.address, room.port) }, modifier = Modifier.fillMaxWidth()) {
                Text("Room ${room.port}   ·   ${room.address}")
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun NsdServiceInfo.room(): Room? {
    if (port !in 1..65535 || attributes["version"]?.decodeToString() != COOP_PROTOCOL_VERSION) return null
    val binding = attributes["ipv4"]?.decodeToString() ?: return null
    val resolved = if (Build.VERSION.SDK_INT >= 34) hostAddresses else listOfNotNull(host)
    // A TXT attribute alone may not redirect the player to an unrelated address.
    if (resolved.none { it is Inet4Address && !it.isLoopbackAddress && it.hostAddress == binding }) return null
    return if (validLobbyAddress(binding)) Room(binding, port) else null
}

@RequiresApi(34)
private suspend fun watchRoom(manager: NsdManager, info: NsdServiceInfo, update: (Room?) -> Unit) =
    coroutineScope {
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) = update(serviceInfo.room())
            override fun onServiceLost() = update(null)
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = update(null)
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        val main = Executor { task -> launch { task.run() } }
        runCatching { manager.registerServiceInfoCallback(info, main, callback) }.onFailure {
            update(null)
            return@coroutineScope
        }
        try {
            awaitCancellation()
        } finally {
            runCatching { manager.unregisterServiceInfoCallback(callback) }
        }
    }

@Suppress("DEPRECATION")
private suspend fun resolveOnce(manager: NsdManager, info: NsdServiceInfo): Room? =
    suspendCancellableCoroutine { result ->
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = result.resume(null)
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) = result.resume(serviceInfo.room())
        }
        // Pre-34 Android has no stopServiceResolution. A cancelled continuation drops late replies.
        runCatching { manager.resolveService(info, listener) }.onFailure { result.resume(null) }
    }
