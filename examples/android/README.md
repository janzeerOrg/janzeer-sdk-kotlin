# Janzeer Android Sample App

A small, strictly read-only Jetpack Compose Android sample demonstrating `org.janzeer:janzeer-sdk-client` from Maven Central on Android (`minSdk 26`, Kotlin + Material 3).

- **Read-only by design:** holds no private keys, generates no wallet, and sends no transactions.
- **Standalone Gradle build:** pulls `org.janzeer:janzeer-sdk-client:0.1.15` directly from Maven Central (no local path dependency).
- **Minimal permissions:** declares only `android.permission.INTERNET` and optional runtime `android.permission.CAMERA` (requested only when you tap **Scan QR**; `android.hardware.camera` is marked `required="false"`).
- **Mainnet out of the box:** defaults to `https://onion.janzeer.org` and can be pointed at any node (including a local dev node at `http://10.0.2.2:7019` on an emulator) via the top-right settings icon.

---

## Build and Run

Prerequisites: JDK 17 and Android SDK Platform 35 (`ANDROID_HOME` configured).

```bash
cd examples/android

# Build the debug APK
./gradlew :app:assembleDebug

# Run JVM unit tests (address validation, QR URI parsing, REST client via MockWebServer)
./gradlew :app:testDebugUnitTest

# Install on a connected Android phone or running emulator
./gradlew :app:installDebug
```

On Windows PowerShell, use `.\gradlew.bat` in place of `./gradlew`.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

---

## What Each Screen Calls in the SDK

All blocking SDK calls run off the main thread (`Dispatchers.IO` or the SDK's `suspend` extensions) over a single shared `OkHttpClient` connection pool (`docs/android.md`). Network failures (`NetworkException`, `NotSynchronizedException`, `RateLimitedException`, `ApiException`) surface a clear message with a Retry / Reconnect action.

### Persistent Top Live Block Bar (visible on all screens)

| Feature | SDK Entry Points |
|---|---|
| Open WebSocket connection with automatic reconnect & exponential backoff | `JanzeerRpcWs.connect(url, httpClient, reconnect = true, onEvent = ...)` |
| Immediate initial chain tip on connect | `ws.getTip()` (`BlockView.height`) |
| Live finalized block height stream | `ws.newBlocksFlow(NewBlocksParams(fromHeight = tip.height + 1))` |

The WebSocket collector lives in an activity-scoped `JanzeerViewModel`, so the subscription and latest block height survive screen rotation intact. When returning from background, `MainActivity.onStart()` checks the stream and triggers immediate recovery if the OS closed the socket while suspended.

### 1. Explorer Screen (`LookupScreen.kt`)

| Action | SDK Entry Points |
|---|---|
| Validate pasted or QR-scanned address (shape + EIP-55 checksum) | `Address.isValid(input)`, `Address.normalize(input)`, `Address.toChecksum(canonical)` |
| Fetch spendable JNZ balance off the main thread | `JanzeerClient(nodeUrl, httpClient).balanceAsync(canonical)` |
| Format balances, transfer amounts, and fees without floating-point loss | `Amounts.formatJnz(amount, group = true)` |
| Fetch recent transfers involving the address | `client.transfers.list(TxListQuery(address = canonical, page = 0, size = 20))` |

### 2. Receive Screen (`ReceiveScreen.kt`)

| Action | SDK Entry Points |
|---|---|
| Validate pasted address & format in EIP-55 display casing | `Address.isValid(input)`, `Address.normalize(input)`, `Address.toChecksum(canonical)` |
| Render scannable QR code locally | Local ZXing `QRCodeWriter` over the validated EIP-55 checksum address (no network call) |

### 3. Live Blocks Screen (`LiveChainScreen.kt`)

| Action | SDK Entry Points |
|---|---|
| Subscribe to finalized blocks & inspect connection lifecycle | `JanzeerRpcWs.connect(...)`, `WsEvent` (`Open`, `Closed`, `Error`, `Resubscribed`), `ws.getTip()`, `ws.newBlocksFlow(NewBlocksParams(...))` |
| Render each finalized block (height, hash, producer, tx count, timestamp) | `BlockView` |
