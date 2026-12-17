package io.github.evora.unpedsapp

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.torproject.jni.TorService

/**
 * Avvia Tor dentro l'app (nessuna app esterna) e ne espone lo stato.
 * Più parti dell'app possono usarlo insieme: Tor si ferma quando l'ultima lo rilascia.
 */
object TorManager {

    sealed interface State {
        data object Off : State
        data class Starting(val progress: Int) : State
        data class Ready(val httpPort: Int, val socksPort: Int) : State
        data class Error(val timeout: Boolean) : State
    }

    private const val START_TIMEOUT_MS = 180_000L

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var appContext: Context
    private var service: TorService? = null
    private var bound = false
    private var users = 0
    private var pollJob: Job? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as? TorService.LocalBinder)?.service
            startPolling()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            pollJob?.cancel()
            _state.value = State.Error(timeout = false)
        }
    }

    @Synchronized
    fun acquire(context: Context) {
        appContext = context.applicationContext
        users++
        if (!bound) bind()
    }

    @Synchronized
    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) unbind()
    }

    @Synchronized
    fun restart() {
        if (!::appContext.isInitialized) return
        unbind()
        if (users > 0) bind()
    }

    suspend fun awaitReady(timeoutMs: Long): State.Ready? =
        withTimeoutOrNull(timeoutMs) { state.filterIsInstance<State.Ready>().first() }

    /** Chiede a Tor nuovi circuiti: i prossimi collegamenti usciranno da un altro nodo. */
    suspend fun newIdentity(): Boolean = withContext(Dispatchers.IO) {
        val control = service?.torControlConnection ?: return@withContext false
        runCatching { control.signal("NEWNYM") }.isSuccess
    }

    private fun bind() {
        _state.value = State.Starting(0)
        bound = appContext.bindService(
            Intent(appContext, TorService::class.java),
            connection,
            Context.BIND_AUTO_CREATE
        )
        if (!bound) _state.value = State.Error(timeout = false)
    }

    private fun unbind() {
        pollJob?.cancel()
        pollJob = null
        if (bound) {
            runCatching { appContext.unbindService(connection) }
            bound = false
        }
        service = null
        _state.value = State.Off
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            val started = System.currentTimeMillis()
            while (isActive) {
                val s = service ?: break
                val httpPort = s.httpTunnelPort
                val circuit = runCatching { s.getInfo("status/circuit-established") }
                    .getOrNull()?.trim() == "1"
                val current = _state.value
                if (httpPort > 0 && circuit) {
                    if (current !is State.Ready || current.httpPort != httpPort) {
                        _state.value = State.Ready(httpPort, s.socksPort)
                    }
                    delay(5_000)
                    continue
                }
                if (current !is State.Ready) {
                    if (System.currentTimeMillis() - started > START_TIMEOUT_MS) {
                        _state.value = State.Error(timeout = true)
                        break
                    }
                    _state.value = State.Starting(bootstrapProgress(s))
                }
                delay(500)
            }
        }
    }

    private fun bootstrapProgress(s: TorService): Int {
        val info = runCatching { s.getInfo("status/bootstrap-phase") }.getOrNull() ?: return 0
        return Regex("PROGRESS=(\\d+)").find(info)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
