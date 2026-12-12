package org.janzeer.sample.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.janzeer.sdk.client.ApiException
import org.janzeer.sdk.client.JanzeerClient
import org.janzeer.sdk.client.JanzeerException
import org.janzeer.sdk.client.NetworkException
import org.janzeer.sdk.client.NotSynchronizedException
import org.janzeer.sdk.client.Page
import org.janzeer.sdk.client.RateLimitedException
import org.janzeer.sdk.client.TransferTx
import org.janzeer.sdk.client.TxListQuery
import org.janzeer.sdk.client.coroutines.balanceAsync
import org.janzeer.sdk.crypto.Address
import org.janzeer.sdk.rpc.BlockView
import org.janzeer.sdk.rpc.JanzeerRpcWs
import org.janzeer.sdk.rpc.NewBlocksParams
import org.janzeer.sdk.rpc.WsEvent
import org.janzeer.sdk.rpc.newBlocksFlow
import java.io.Closeable
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

const val DEFAULT_MAINNET_NODE_URL = "https://onion.janzeer.org"

sealed interface AddressValidationResult {
    data class Valid(
        val canonical: String,
        val checksum: String,
    ) : AddressValidationResult

    data class Invalid(val reason: String) : AddressValidationResult
}

data class AccountOverview(
    val canonicalAddress: String,
    val checksumAddress: String,
    val balance: BigDecimal,
    val transfersPage: Page<TransferTx>,
)

sealed interface LiveConnectionState {
    data object Connecting : LiveConnectionState
    data object Connected : LiveConnectionState
    data class Reconnecting(val reason: String) : LiveConnectionState
    data class Unreachable(val message: String) : LiveConnectionState
}

/**
 * Pure read-only gateway over `org.janzeer:janzeer-sdk-client`.
 *
 * Shares a single underlying [OkHttpClient] connection pool & dispatcher across REST and WebSocket
 * clients (see `docs/android.md`) and never generates, stores, or signs with private keys.
 */
class JanzeerRepository(
    sharedHttpClient: OkHttpClient? = null,
) : Closeable {

    private val ownsHttp: Boolean = sharedHttpClient == null

    private val restHttpClient: OkHttpClient = sharedHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * Shares the exact same dispatcher and connection pool as [restHttpClient], with no overall
     * call timeout and a 20 s WebSocket keepalive ping.
     */
    private val wsHttpClient: OkHttpClient = restHttpClient.newBuilder()
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    suspend fun fetchAccountOverview(
        nodeUrl: String,
        rawAddress: String,
        pageSize: Int = 20,
    ): AccountOverview {
        val validation = validateAddress(rawAddress)
        require(validation is AddressValidationResult.Valid) {
            (validation as AddressValidationResult.Invalid).reason
        }
        val cleanUrl = normalizeNodeUrl(nodeUrl)
        val client = JanzeerClient(cleanUrl, restHttpClient)
        val balance = client.balanceAsync(validation.canonical)
        val transfers = withContext(Dispatchers.IO) {
            client.transfers.list(
                TxListQuery(
                    address = validation.canonical,
                    page = 0,
                    size = pageSize,
                ),
            )
        }
        return AccountOverview(
            canonicalAddress = validation.canonical,
            checksumAddress = validation.checksum,
            balance = balance,
            transfersPage = transfers,
        )
    }

    /**
     * Streams live finalized blocks over the SDK's WebSocket client (`JanzeerRpcWs` +
     * `newBlocksFlow`). Emits the current tip immediately upon connecting, then streams each new
     * block as it finalizes. Automatically reconnects and resumes from the last observed height.
     */
    fun streamLiveBlocks(
        nodeUrl: String,
        onStatus: (LiveConnectionState) -> Unit,
    ): Flow<BlockView> = flow {
        val cleanUrl = normalizeNodeUrl(nodeUrl)
        var lastSeenHeight: Long? = null
        var retryDelayMs = 2_000L

        while (true) {
            onStatus(
                if (lastSeenHeight == null) {
                    LiveConnectionState.Connecting
                } else {
                    LiveConnectionState.Reconnecting("Reconnecting to node...")
                },
            )
            var ws: JanzeerRpcWs? = null
            try {
                ws = JanzeerRpcWs.connect(
                    url = cleanUrl,
                    httpClient = wsHttpClient,
                    reconnect = true,
                    reconnectDelayMs = 1_500,
                    connectTimeoutMs = 10_000,
                    onEvent = { event ->
                        when (event) {
                            WsEvent.Open -> onStatus(LiveConnectionState.Connected)
                            is WsEvent.Resubscribed -> onStatus(LiveConnectionState.Connected)
                            is WsEvent.Closed -> {
                                if (event.willReconnect) {
                                    onStatus(LiveConnectionState.Reconnecting("Connection dropped, reconnecting..."))
                                } else {
                                    onStatus(LiveConnectionState.Unreachable("WebSocket closed"))
                                }
                            }
                            is WsEvent.Error -> {
                                onStatus(
                                    LiveConnectionState.Reconnecting(
                                        formatFriendlyError(event.error, cleanUrl),
                                    ),
                                )
                            }
                        }
                    },
                )
                retryDelayMs = 2_000L
                onStatus(LiveConnectionState.Connected)

                val fromHeight = if (lastSeenHeight == null) {
                    val tip = ws.getTip()
                    lastSeenHeight = tip.height
                    emit(tip)
                    tip.height + 1
                } else {
                    lastSeenHeight!! + 1
                }

                ws.newBlocksFlow(NewBlocksParams(fromHeight = fromHeight)).collect { block ->
                    if (lastSeenHeight == null || block.height > lastSeenHeight!!) {
                        lastSeenHeight = block.height
                        emit(block)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                onStatus(LiveConnectionState.Unreachable(formatFriendlyError(t, cleanUrl)))
                delay(retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(15_000L)
            } finally {
                try {
                    ws?.close()
                } catch (_: Throwable) {
                    // Closing a half-open socket during cancellation can safely be ignored.
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        if (ownsHttp) {
            restHttpClient.dispatcher.executorService.shutdown()
            restHttpClient.connectionPool.evictAll()
        }
    }

    companion object {
        private val HEX_ADDRESS_RE = Regex("^0x[0-9a-fA-F]{40}$")

        fun normalizeNodeUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return trimmed.ifEmpty { DEFAULT_MAINNET_NODE_URL }
        }

        /**
         * Strips optional `janzeer:` URI schemes or query suffixes from scanned QR payloads.
         */
        fun extractAddressFromScan(raw: String): String {
            var s = raw.trim()
            if (s.startsWith("janzeer:", ignoreCase = true)) {
                s = s.substring("janzeer:".length)
            }
            val queryIdx = s.indexOf('?')
            if (queryIdx >= 0) {
                s = s.substring(0, queryIdx)
            }
            return s.trim()
        }

        /**
         * Validates shape and EIP-55 checksum using `org.janzeer.sdk.crypto.Address`.
         */
        fun validateAddress(raw: String): AddressValidationResult {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                return AddressValidationResult.Invalid("Enter or scan a Janzeer address.")
            }
            if (!HEX_ADDRESS_RE.matches(trimmed)) {
                return AddressValidationResult.Invalid(
                    "Invalid format. Expected 0x followed by 40 hex characters.",
                )
            }
            if (!Address.isValid(trimmed)) {
                return AddressValidationResult.Invalid(
                    "Invalid EIP-55 checksum. Check the letter casing or paste lowercase.",
                )
            }
            val canonical = Address.normalize(trimmed)
            val checksum = Address.toChecksum(canonical)
            return AddressValidationResult.Valid(canonical = canonical, checksum = checksum)
        }

        fun formatFriendlyError(error: Throwable, nodeUrl: String): String = when (error) {
            is NetworkException -> "Cannot reach node at $nodeUrl. Check your connection or node URL."
            is NotSynchronizedException -> "Node at $nodeUrl is still synchronizing. Try again shortly."
            is RateLimitedException -> "Rate limited by node. Please wait a moment and retry."
            is ApiException -> "Node returned HTTP ${error.status}: ${error.message ?: "request failed"}"
            is JanzeerException -> error.message ?: "Janzeer node error."
            else -> "Unable to contact $nodeUrl (${error.message ?: error.javaClass.simpleName})."
        }
    }
}
