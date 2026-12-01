package dev.nura.app.field.sync.core.sync

import android.content.Context
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.nura.app.field.sync.core.database.dao.SyncDao
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.security.HandshakeResult
import dev.nura.app.field.sync.core.security.LocalIdentity
import dev.nura.app.field.sync.core.security.PairingManager
import dev.nura.app.field.sync.core.security.PairingRequest
import dev.nura.app.field.sync.core.security.PeerIdentity
import dev.nura.app.field.sync.core.security.SessionAuthenticator
import dev.nura.app.field.sync.core.transport.AuthenticationFailedException
import dev.nura.app.field.sync.core.transport.MessageChannel
import dev.nura.app.field.sync.core.transport.PairingRejectedException
import dev.nura.app.field.sync.core.transport.ProtocolViolationException
import dev.nura.app.field.sync.core.transport.TcpConnector
import dev.nura.app.field.sync.core.transport.TransferException
import dev.nura.app.field.sync.core.wifi.P2pConnection
import dev.nura.app.field.sync.core.wifi.WifiDirectManager
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.time.Clock
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton

/** A phone this one has exchanged data with during the current link. */
data class LinkedPeer(val identity: PeerIdentity, val lastSyncAt: Long, val newlyPaired: Boolean)

sealed interface LinkPhase {
    /** No Wi-Fi Direct connection. */
    data object Idle : LinkPhase
    data class Connecting(val message: String) : LinkPhase

    /** Not linked with anyone yet, and a new phone's pairing code is waiting for this user. */
    data class AwaitingApproval(val request: PairingRequest) : LinkPhase

    /** Linked: data is exchanged every few seconds and right after local changes. */
    data class Live(
        val peers: List<LinkedPeer>,
        val syncing: Boolean,
        val totals: TransferStats,
        /** Last transient problem; the link keeps retrying. */
        val warning: String?,
        /** This phone cannot reach the hub right now and is retrying. */
        val reconnecting: Boolean = false,
    ) : LinkPhase

    data class Failed(val message: String) : LinkPhase
}

/** Signals local edits (an order sent, a status changed) so the link syncs immediately. */
@Singleton
class LocalChanges @Inject constructor() {
    private val signal = Channel<Unit>(Channel.CONFLATED)

    fun notifyChanged() {
        signal.trySend(Unit)
    }

    suspend fun await() = signal.receive()
}

/**
 * Keeps a live link with nearby phones while a Wi-Fi Direct group exists.
 *
 * Each round is one complete session of the transfer protocol: TCP connect, mutual
 * authentication (user-approved pairing the first time, silent HMAC proof afterwards), the
 * encrypted batch exchange, close.
 *
 * - The Group Owner is the hub. It keeps one listening socket open and serves every phone in
 *   its own session, so a phone waiting for its pairing code to be checked (or failing in any
 *   other way) never holds up the others, and the hub never stops because of one phone.
 * - A client starts a round every [POLL_INTERVAL_MS], or as soon as something changes locally,
 *   and keeps retrying while the group exists. It only gives up when pairing was rejected or the
 *   other phone could not prove its identity, which needs a person to look at it.
 *
 * The link runs app-wide (attached once setup is done), so orders flow while any screen is
 * open. A [TransferService] keeps the process in the foreground while linked.
 */
@Singleton
class SyncManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val wifi: WifiDirectManager,
    private val engine: SyncEngine,
    private val pairingManager: PairingManager,
    private val syncDao: SyncDao,
    private val deviceSettings: DeviceSettingsRepository,
    private val localChanges: LocalChanges,
    private val gson: Gson,
    private val clock: Clock,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _phase = MutableStateFlow<LinkPhase>(LinkPhase.Idle)
    val phase: StateFlow<LinkPhase> = _phase.asStateFlow()

    private val _approvalRequest = MutableStateFlow<PairingRequest?>(null)

    /** A new phone's pairing code waiting for this user. Shown on every screen. */
    val approvalRequest: StateFlow<PairingRequest?> = _approvalRequest.asStateFlow()

    @Volatile
    private var attached = false

    @Volatile
    private var linkJob: Job? = null

    /** State of the running link. Sessions of an older link never publish into a newer one. */
    @Volatile
    private var currentLink: ActiveLink? = null

    @Volatile
    private var pendingApproval: CompletableDeferred<Boolean>? = null

    /** One pairing prompt at a time; a second new phone waits its turn. */
    private val approvalLock = Mutex()

    /** Sessions authenticate in parallel, but apply data one at a time. */
    private val exchangeLock = Mutex()

    private val openResources = CopyOnWriteArrayList<Closeable>()

    private val isLinkActive: Boolean get() = linkJob?.isActive == true

    /**
     * Kitchen only: keep a Wi-Fi Direct group hosted on this phone, so waiters and the Admin all
     * join one link here. Switched off when the user disconnects, back on with [startHosting].
     */
    @Volatile
    private var keepHosting = false

    init {
        scope.launch {
            wifi.state.map { it.connection }.distinctUntilChanged().collect { connection ->
                if (connection == null) {
                    stopLinkJob()
                    if (_phase.value !is LinkPhase.Failed) _phase.value = LinkPhase.Idle
                    if (keepHosting) {
                        // The group went away (Wi-Fi reset, phone rebooted): host it again.
                        delay(REHOST_DELAY_MS)
                        hostIfIdle()
                    }
                } else if (attached && !isLinkActive) {
                    startLink(connection)
                }
            }
        }
        scope.launch {
            // On Android 13+ Wi-Fi Direct may only switch on some time after start.
            wifi.state.map { it.isEnabled }.distinctUntilChanged().collect { enabled -> if (enabled && keepHosting) hostIfIdle() }
        }
    }

    /** Called once the phone is set up. Starts listening for Wi-Fi Direct connections. */
    fun attach() {
        if (attached) return
        attached = true
        wifi.start()
        wifi.state.value.connection?.let { if (!isLinkActive) startLink(it) }
        scope.launch {
            if (deviceSettings.profile.first()?.role == Role.KITCHEN) {
                keepHosting = true
                hostIfIdle()
            }
        }
    }

    /** Kitchen: host the link on this phone (after the user disconnected it). */
    suspend fun startHosting() {
        keepHosting = true
        if (wifi.state.value.connection == null) {
            _phase.value = LinkPhase.Idle
            wifi.hostGroup()
        }
    }

    /** Best effort: no permission yet or Wi-Fi Direct busy just means trying again later. */
    private suspend fun hostIfIdle() {
        if (!attached || wifi.state.value.connection != null) return
        runCatching { wifi.hostGroup() }
    }

    /** Stops everything (used when the phone is reset). */
    suspend fun shutdown() {
        attached = false
        keepHosting = false
        stopLinkJob()
        wifi.disconnect()
        wifi.stop()
        _phase.value = LinkPhase.Idle
    }

    fun respondToPairing(approved: Boolean) {
        pendingApproval?.complete(approved)
    }

    /** Restarts a link that stopped after an error, if the phones are still connected. */
    fun retry() {
        if (isLinkActive) return
        val connection = wifi.state.value.connection
        if (connection == null) {
            _phase.value = LinkPhase.Idle
            return
        }
        startLink(connection)
    }

    /** Ends the link and leaves the Wi-Fi Direct group on both phones. */
    fun disconnect() {
        keepHosting = false
        scope.launch {
            stopLinkJob()
            wifi.disconnect()
            _phase.value = LinkPhase.Idle
        }
    }

    fun dismissError() {
        if (_phase.value is LinkPhase.Failed) _phase.value = LinkPhase.Idle
    }

    private fun startLink(connection: P2pConnection) {
        val link = ActiveLink(
            if (connection.isGroupOwner) "Waiting for other phones to join…" else "Connecting to the other phone…",
        )
        currentLink = link
        link.publish()
        linkJob = scope.launch { runLink(link, connection) }
    }

    private fun stopLinkJob() {
        currentLink = null
        pendingApproval?.complete(false)
        linkJob?.cancel()
        linkJob = null
        closeResources()
    }

    private suspend fun runLink(link: ActiveLink, connection: P2pConnection) {
        TransferService.start(context)
        try {
            if (connection.isGroupOwner) serveClients(link) else runClientRounds(link, connection)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            link.fail(userMessage(e))
        } finally {
            closeResources()
            TransferService.stop(context)
        }
    }

    // region Group Owner (hub)

    private suspend fun serveClients(link: ActiveLink) {
        val server = listenWithRetry()
        openResources.add(server)
        try {
            coroutineScope {
                while (currentCoroutineContext().isActive) {
                    val socket = try {
                        runInterruptible { server.accept() }
                    } catch (e: SocketTimeoutException) {
                        // Nobody connected this second: a good moment to drop phones that went quiet.
                        link.dropQuietPeers()
                        continue
                    }
                    launch { serveSession(link, socket) }
                }
            }
        } finally {
            runCatching { server.close() }
            openResources.remove(server)
        }
    }

    /** One phone's session. Whatever goes wrong here stays with that phone; the hub keeps serving. */
    private suspend fun serveSession(link: ActiveLink, socket: Socket) {
        try {
            val (handshake, stats) = runSession(link, socket, isServer = true)
            link.recordSuccess(handshake, stats)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            link.recordProblem(userMessage(e), retrying = false)
        }
    }

    /** The port can stay busy for a moment after the previous link closed it. */
    private suspend fun listenWithRetry(): ServerSocket {
        var lastError: IOException? = null
        repeat(BIND_ATTEMPTS) {
            try {
                return TcpConnector.listen(pollMs = ACCEPT_POLL_MS)
            } catch (e: IOException) {
                lastError = e
                delay(RETRY_DELAY_MS)
            }
        }
        throw TransferException("Could not start listening for other phones. Restart TableSync and try again.", lastError)
    }

    // endregion

    // region Client

    private suspend fun runClientRounds(link: ActiveLink, connection: P2pConnection) {
        var failures = 0
        while (currentCoroutineContext().isActive) {
            try {
                val host = connection.groupOwnerAddress ?: throw TransferException("The other phone's address is unknown.")
                val socket = TcpConnector.connect(host, timeoutMs = CONNECT_TIMEOUT_MS, onOpened = openResources::add)
                val (handshake, stats) = runSession(link, socket, isServer = false)
                failures = 0
                link.recordSuccess(handshake, stats)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // These need a person: retrying would only repeat the prompt or the refusal.
                if (e is PairingRejectedException || e is AuthenticationFailedException || e is ProtocolViolationException) {
                    link.fail(userMessage(e))
                    return
                }
                failures++
                link.recordProblem(userMessage(e), retrying = true)
                delay((RETRY_DELAY_MS * failures).coerceAtMost(MAX_RETRY_DELAY_MS))
                continue
            }
            // Next round after a local change or the poll interval, whichever comes first.
            withTimeoutOrNull(POLL_INTERVAL_MS) { localChanges.await() }
            delay(DEBOUNCE_MS)
        }
    }

    // endregion

    /** One complete session over [socket]: authenticate, exchange, close. */
    private suspend fun runSession(link: ActiveLink, socket: Socket, isServer: Boolean): Pair<HandshakeResult, TransferStats> {
        openResources.add(socket)
        socket.soTimeout = READ_TIMEOUT_MS
        val profile = deviceSettings.requireProfile()
        val local = LocalIdentity(deviceId = profile.deviceId, name = profile.linkName, role = profile.role)
        val channel = MessageChannel(socket, gson, clock, local.deviceId)
        try {
            link.setConnectingMessage("Checking the other phone…")
            val authenticator = SessionAuthenticator(local, pairingManager, ::awaitApproval, normalReadTimeoutMs = READ_TIMEOUT_MS)
            val handshake = if (isServer) authenticator.runAsServer(channel) else authenticator.runAsClient(channel)
            link.setConnectingMessage("Sharing menu and orders with ${handshake.peer.name}…")
            val stats = exchangeLock.withLock {
                link.syncing(true)
                try {
                    engine.exchange(channel, handshake, local, isClient = !isServer)
                } finally {
                    link.syncing(false)
                }
            }
            syncDao.markDeviceSynced(handshake.peer.deviceId, clock.millis())
            return handshake to stats
        } catch (e: Exception) {
            if (e !is CancellationException) channel.trySendError("LINK_FAILED", userMessage(e))
            throw e
        } finally {
            channel.close()
            openResources.remove(socket)
        }
    }

    /**
     * Shows the pairing code and waits for this user's answer. Cancelled (closing the prompt)
     * when the other phone answers "no" or leaves first.
     */
    private suspend fun awaitApproval(request: PairingRequest): Boolean = approvalLock.withLock {
        val deferred = CompletableDeferred<Boolean>()
        pendingApproval = deferred
        _approvalRequest.value = request
        currentLink?.publish()
        try {
            withTimeoutOrNull(PAIRING_APPROVAL_TIMEOUT_MS) { deferred.await() } ?: false
        } finally {
            pendingApproval = null
            _approvalRequest.value = null
            currentLink?.publish()
        }
    }

    private fun closeResources() {
        openResources.forEach { runCatching { it.close() } }
        openResources.clear()
    }

    private fun userMessage(e: Exception): String = when (e) {
        is TransferException -> e.message ?: "Link failed."
        is SocketTimeoutException -> "The other phone stopped responding. Keep both phones close."
        is IOException -> "The connection was lost."
        else -> e.message ?: "Link failed."
    }

    /** What one link knows about its peers, turned into a [LinkPhase] whenever it changes. */
    private inner class ActiveLink(private var connectingMessage: String) {
        private val peers = LinkedHashMap<String, LinkedPeer>()
        private var totals = TransferStats()
        private var warning: String? = null
        private var syncingSessions = 0
        private var reconnecting = false

        private val isCurrent: Boolean get() = currentLink === this

        fun recordSuccess(handshake: HandshakeResult, stats: TransferStats) = update {
            val previous = peers[handshake.peer.deviceId]
            peers[handshake.peer.deviceId] = LinkedPeer(
                identity = handshake.peer,
                lastSyncAt = clock.millis(),
                newlyPaired = handshake.newlyPaired || previous?.newlyPaired == true,
            )
            totals += stats
            warning = null
            reconnecting = false
        }

        /**
         * Hub only: clients sync every few seconds, so one that has not for [QUIET_PEER_MS] has
         * left (app closed, out of range). It shows up again on its next successful round.
         */
        fun dropQuietPeers() {
            val cutoff = clock.millis() - QUIET_PEER_MS
            if (synchronized(this) { peers.values.none { it.lastSyncAt < cutoff } }) return
            update {
                peers.values.removeAll { it.lastSyncAt < cutoff }
                if (peers.isEmpty()) connectingMessage = "Waiting for other phones to join…"
            }
        }

        /** [retrying]: this phone tries again itself (client); otherwise another phone failed to link (hub). */
        fun recordProblem(message: String, retrying: Boolean) = update {
            when {
                peers.isNotEmpty() -> {
                    warning = if (retrying) "Reconnecting… $message" else message
                    reconnecting = retrying
                }
                retrying -> connectingMessage = "Retrying… $message"
                else -> connectingMessage = "Waiting for other phones to join. Last attempt: $message"
            }
        }

        fun setConnectingMessage(message: String) = update { connectingMessage = message }

        fun syncing(active: Boolean) = update { syncingSessions += if (active) 1 else -1 }

        fun fail(message: String) {
            if (isCurrent) _phase.value = LinkPhase.Failed(message)
        }

        fun publish() = update {}

        private fun update(change: () -> Unit) = synchronized(this) {
            change()
            if (!isCurrent) return@synchronized
            val request = _approvalRequest.value
            _phase.value = when {
                peers.isNotEmpty() -> LinkPhase.Live(peers.values.toList(), syncingSessions > 0, totals, warning, reconnecting)
                request != null -> LinkPhase.AwaitingApproval(request)
                else -> LinkPhase.Connecting(connectingMessage)
            }
        }
    }

    private companion object {
        const val ACCEPT_POLL_MS = 1_000

        /** A client syncs every few seconds; silent this long, it is no longer counted as linked. */
        const val QUIET_PEER_MS = 15_000L
        const val BIND_ATTEMPTS = 5
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val READ_TIMEOUT_MS = 20_000
        const val PAIRING_APPROVAL_TIMEOUT_MS = 120_000L

        /** How often a client checks for changes made on the other phone. */
        const val POLL_INTERVAL_MS = 3_000L

        /** Groups bursts of local edits (several dishes added quickly) into one round. */
        const val DEBOUNCE_MS = 250L
        const val RETRY_DELAY_MS = 2_000L
        const val MAX_RETRY_DELAY_MS = 10_000L
        const val REHOST_DELAY_MS = 3_000L
    }
}
