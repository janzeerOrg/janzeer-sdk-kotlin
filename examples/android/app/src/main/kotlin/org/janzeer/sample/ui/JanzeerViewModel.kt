package org.janzeer.sample.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.janzeer.sample.data.AccountOverview
import org.janzeer.sample.data.AddressValidationResult
import org.janzeer.sample.data.DEFAULT_MAINNET_NODE_URL
import org.janzeer.sample.data.JanzeerRepository
import org.janzeer.sample.data.LiveConnectionState
import org.janzeer.sdk.rpc.BlockView

enum class AppTab(val label: String) {
    LOOKUP("Explorer"),
    RECEIVE("Receive"),
    LIVE_CHAIN("Live Blocks"),
}

sealed interface LookupState {
    data object Idle : LookupState
    data object Loading : LookupState
    data class Loaded(val overview: AccountOverview) : LookupState
    data class Error(val message: String) : LookupState
}

data class JanzeerUiState(
    val selectedTab: AppTab = AppTab.LOOKUP,
    val nodeUrl: String = DEFAULT_MAINNET_NODE_URL,
    val addressInput: String = "",
    val addressValidationError: String? = null,
    val lookupState: LookupState = LookupState.Idle,
    val receiveInput: String = "",
    val receiveValidatedChecksum: String? = null,
    val receiveValidationError: String? = null,
    val liveConnection: LiveConnectionState = LiveConnectionState.Connecting,
    val latestBlock: BlockView? = null,
    val recentBlocks: List<BlockView> = emptyList(),
)

/**
 * Activity-scoped [ViewModel] so all UI state and the live `newBlocks` WebSocket subscription
 * survive screen rotation and backgrounding seamlessly.
 */
class JanzeerViewModel(
    private val repository: JanzeerRepository = JanzeerRepository(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(JanzeerUiState())
    val uiState: StateFlow<JanzeerUiState> = _uiState.asStateFlow()

    private var lookupJob: Job? = null
    private var liveBlocksJob: Job? = null

    init {
        startLiveBlocksStream()
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun updateAddressInput(value: String) {
        val trimmed = value.trim()
        val error = if (trimmed.isEmpty()) {
            null
        } else {
            when (val res = JanzeerRepository.validateAddress(trimmed)) {
                is AddressValidationResult.Valid -> null
                is AddressValidationResult.Invalid -> res.reason
            }
        }
        _uiState.update {
            it.copy(
                addressInput = value,
                addressValidationError = error,
            )
        }
    }

    fun onAddressScanned(rawPayload: String) {
        val extracted = JanzeerRepository.extractAddressFromScan(rawPayload)
        updateAddressInput(extracted)
        if (JanzeerRepository.validateAddress(extracted) is AddressValidationResult.Valid) {
            lookupAddress()
        }
    }

    fun lookupAddress() {
        val current = _uiState.value
        when (val validation = JanzeerRepository.validateAddress(current.addressInput)) {
            is AddressValidationResult.Invalid -> {
                _uiState.update { it.copy(addressValidationError = validation.reason) }
                return
            }
            is AddressValidationResult.Valid -> {
                _uiState.update {
                    it.copy(
                        addressInput = validation.checksum,
                        addressValidationError = null,
                        lookupState = LookupState.Loading,
                        receiveInput = validation.checksum,
                        receiveValidatedChecksum = validation.checksum,
                        receiveValidationError = null,
                    )
                }
                lookupJob?.cancel()
                val nodeUrl = current.nodeUrl
                lookupJob = viewModelScope.launch {
                    try {
                        val overview = repository.fetchAccountOverview(nodeUrl, validation.canonical)
                        _uiState.update { it.copy(lookupState = LookupState.Loaded(overview)) }
                    } catch (t: Throwable) {
                        val msg = JanzeerRepository.formatFriendlyError(t, nodeUrl)
                        _uiState.update { it.copy(lookupState = LookupState.Error(msg)) }
                    }
                }
            }
        }
    }

    fun updateReceiveInput(value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    receiveInput = value,
                    receiveValidatedChecksum = null,
                    receiveValidationError = null,
                )
            }
            return
        }
        when (val res = JanzeerRepository.validateAddress(trimmed)) {
            is AddressValidationResult.Valid -> {
                _uiState.update {
                    it.copy(
                        receiveInput = value,
                        receiveValidatedChecksum = res.checksum,
                        receiveValidationError = null,
                    )
                }
            }
            is AddressValidationResult.Invalid -> {
                _uiState.update {
                    it.copy(
                        receiveInput = value,
                        receiveValidatedChecksum = null,
                        receiveValidationError = res.reason,
                    )
                }
            }
        }
    }

    fun updateNodeUrl(newUrl: String) {
        val normalized = JanzeerRepository.normalizeNodeUrl(newUrl)
        if (normalized == _uiState.value.nodeUrl) return
        _uiState.update {
            it.copy(
                nodeUrl = normalized,
                latestBlock = null,
                recentBlocks = emptyList(),
                liveConnection = LiveConnectionState.Connecting,
            )
        }
        startLiveBlocksStream()
        if (_uiState.value.lookupState is LookupState.Loaded || _uiState.value.lookupState is LookupState.Error) {
            lookupAddress()
        }
    }

    fun reconnectLiveStream() {
        startLiveBlocksStream()
    }

    /**
     * Called from `MainActivity.onStart()` when the app returns from background.
     * Ensures the live stream recovers immediately if Android killed the socket while suspended,
     * without disturbing an already healthy subscription (e.g. during rotation).
     */
    fun onAppForegrounded() {
        val job = liveBlocksJob
        val state = _uiState.value.liveConnection
        if (job == null || !job.isActive || state is LiveConnectionState.Unreachable) {
            startLiveBlocksStream()
        }
    }

    private fun startLiveBlocksStream() {
        liveBlocksJob?.cancel()
        val nodeUrl = _uiState.value.nodeUrl
        liveBlocksJob = viewModelScope.launch {
            repository.streamLiveBlocks(
                nodeUrl = nodeUrl,
                onStatus = { status ->
                    _uiState.update { it.copy(liveConnection = status) }
                },
            ).collect { block ->
                _uiState.update { state ->
                    val updatedList = (listOf(block) + state.recentBlocks)
                        .distinctBy { it.height }
                        .sortedByDescending { it.height }
                        .take(MAX_RECENT_BLOCKS)
                    state.copy(
                        latestBlock = updatedList.firstOrNull() ?: block,
                        recentBlocks = updatedList,
                    )
                }
            }
        }
    }

    override fun onCleared() {
        lookupJob?.cancel()
        liveBlocksJob?.cancel()
        repository.close()
        super.onCleared()
    }

    companion object {
        private const val MAX_RECENT_BLOCKS = 25
    }
}
