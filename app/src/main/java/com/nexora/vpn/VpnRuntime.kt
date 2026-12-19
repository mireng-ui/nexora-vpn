package com.nexora.vpn

import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class Phase { Idle, Connecting, Connected, Disconnecting }

data class VpnUiState(
    val phase: Phase = Phase.Idle,
    val seconds: Long = 0,
    val downloaded: Long = 0,
    val uploaded: Long = 0,
    val error: String? = null
)

/** Общее состояние между интерфейсом и сервисом (оба живут в одном процессе). */
object VpnRuntime {

    @Volatile
    var pendingConfig: String? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(VpnUiState())
    val state: StateFlow<VpnUiState> = _state.asStateFlow()

    private var ticker: Job? = null

    fun setConnecting() {
        _state.value = VpnUiState(phase = Phase.Connecting)
    }

    fun setConnected() {
        val uid = Process.myUid()
        val baseRx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0)
        val baseTx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0)
        val started = SystemClock.elapsedRealtime()

        _state.value = VpnUiState(phase = Phase.Connected)

        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val rx = (TrafficStats.getUidRxBytes(uid) - baseRx).coerceAtLeast(0)
                val tx = (TrafficStats.getUidTxBytes(uid) - baseTx).coerceAtLeast(0)
                _state.update {
                    it.copy(
                        downloaded = rx,
                        uploaded = tx,
                        seconds = (SystemClock.elapsedRealtime() - started) / 1000
                    )
                }
                delay(1000)
            }
        }
    }

    fun setDisconnecting() {
        _state.update { it.copy(phase = Phase.Disconnecting) }
    }

    fun setIdle(error: String? = null) {
        ticker?.cancel()
        ticker = null
        _state.value = VpnUiState(phase = Phase.Idle, error = error)
    }

    fun fail(message: String) = setIdle(message)
}
