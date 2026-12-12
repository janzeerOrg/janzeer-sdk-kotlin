package org.janzeer.sample.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.janzeer.sample.data.DEFAULT_MAINNET_NODE_URL
import org.janzeer.sample.data.LiveConnectionState
import org.janzeer.sample.ui.screens.LiveChainScreen
import org.janzeer.sample.ui.screens.LookupScreen
import org.janzeer.sample.ui.screens.QrScannerDialog
import org.janzeer.sample.ui.screens.ReceiveScreen
import org.janzeer.sample.ui.screens.formatHeight
import org.janzeer.sample.ui.theme.ErrorRed
import org.janzeer.sample.ui.theme.LiveGreen
import org.janzeer.sample.ui.theme.WarnAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JanzeerApp(viewModel: JanzeerViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var showScanner by remember { mutableStateOf(false) }
    var showNodeDialog by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            showScanner = true
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Camera permission denied. Paste an address instead.")
            }
        }
    }

    fun requestQrScan() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Janzeer",
                                fontWeight = FontWeight.Bold,
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = "READ-ONLY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showNodeDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Configure node URL",
                            )
                        }
                    },
                )
                LiveBlockHeightBar(
                    uiState = uiState,
                    onClick = {
                        if (uiState.liveConnection is LiveConnectionState.Unreachable) {
                            viewModel.reconnectLiveStream()
                        } else {
                            viewModel.selectTab(AppTab.LIVE_CHAIN)
                        }
                    },
                )
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = uiState.selectedTab == AppTab.LOOKUP,
                    onClick = { viewModel.selectTab(AppTab.LOOKUP) },
                    icon = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = null) },
                    label = { Text(AppTab.LOOKUP.label) },
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == AppTab.RECEIVE,
                    onClick = { viewModel.selectTab(AppTab.RECEIVE) },
                    icon = { Icon(Icons.Default.QrCode2, contentDescription = null) },
                    label = { Text(AppTab.RECEIVE.label) },
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == AppTab.LIVE_CHAIN,
                    onClick = { viewModel.selectTab(AppTab.LIVE_CHAIN) },
                    icon = { Icon(Icons.Default.Sensors, contentDescription = null) },
                    label = { Text(AppTab.LIVE_CHAIN.label) },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (uiState.selectedTab) {
                AppTab.LOOKUP -> LookupScreen(
                    uiState = uiState,
                    onAddressChange = viewModel::updateAddressInput,
                    onLookup = viewModel::lookupAddress,
                    onRequestScan = ::requestQrScan,
                    onOpenReceive = { viewModel.selectTab(AppTab.RECEIVE) },
                )
                AppTab.RECEIVE -> ReceiveScreen(
                    uiState = uiState,
                    onReceiveInputChange = viewModel::updateReceiveInput,
                    onCopied = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                )
                AppTab.LIVE_CHAIN -> LiveChainScreen(
                    uiState = uiState,
                    onReconnect = viewModel::reconnectLiveStream,
                )
            }
        }
    }

    if (showScanner) {
        QrScannerDialog(
            onScanned = { payload ->
                showScanner = false
                viewModel.onAddressScanned(payload)
            },
            onDismiss = { showScanner = false },
        )
    }

    if (showNodeDialog) {
        NodeUrlDialog(
            currentUrl = uiState.nodeUrl,
            onSave = { newUrl ->
                showNodeDialog = false
                viewModel.updateNodeUrl(newUrl)
            },
            onDismiss = { showNodeDialog = false },
        )
    }
}

@Composable
private fun LiveBlockHeightBar(
    uiState: JanzeerUiState,
    onClick: () -> Unit,
) {
    val heightText = uiState.latestBlock?.let { "Block #${formatHeight(it.height)}" }
    val (dotColor, message) = when (val conn = uiState.liveConnection) {
        LiveConnectionState.Connecting -> WarnAmber to (heightText?.let { "$it · Connecting…" } ?: "Connecting to live blocks…")
        LiveConnectionState.Connected -> LiveGreen to (heightText?.let { "Live · $it" } ?: "Live · Connected")
        is LiveConnectionState.Reconnecting -> WarnAmber to (heightText?.let { "$it · Reconnecting…" } ?: "Reconnecting…")
        is LiveConnectionState.Unreachable -> ErrorRed to (heightText?.let { "$it · Unreachable (tap to retry)" } ?: "Node unreachable · Tap to retry")
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = uiState.nodeUrl.removePrefix("https://").removePrefix("http://"),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NodeUrlDialog(
    currentUrl: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(currentUrl) { mutableStateOf(currentUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Janzeer Node URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Defaults to Janzeer mainnet. On an emulator, a local node on the host is reachable at http://10.0.2.2:7019.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text("Node base URL") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { draft = DEFAULT_MAINNET_NODE_URL }) {
                    Text("Reset to Mainnet ($DEFAULT_MAINNET_NODE_URL)")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
