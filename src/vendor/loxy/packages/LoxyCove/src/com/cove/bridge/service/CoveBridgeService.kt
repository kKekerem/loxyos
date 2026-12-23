package com.cove.bridge.service

import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import com.cove.bridge.R
import com.cove.bridge.data.ActiveTransferBanner
import com.cove.bridge.data.CovePrefs
import com.cove.bridge.data.CoveStateStore
import com.cove.bridge.data.LinkState
import com.cove.bridge.data.PcFeedItem
import com.cove.bridge.data.PcMediaInfo
import com.cove.bridge.data.PcPowerState
import com.cove.bridge.near.NearStation
import com.cove.bridge.network.BleDiscovery
import com.cove.bridge.network.CoveClient
import com.cove.bridge.network.LanDiscovery
import com.cove.bridge.network.PairResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

class CoveBridgeService : Service() {
    companion object {
        @Volatile
        var activeInstance: CoveBridgeService? = null
            private set

        fun start(context: Context) {
            // Cove's process is persistent, so the service needs no notification of its own to stay
            runCatching { context.startService(Intent(context, CoveBridgeService::class.java)) }
        }

        fun sendFromBridge(type: String, payload: JSONObject): Boolean =
            activeInstance?.client?.send(type, payload) == true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: CovePrefs
    private lateinit var poster: NotificationPoster
    lateinit var client: CoveClient
        private set
    private lateinit var telemetry: DeviceTelemetryMonitor
    private lateinit var phoneMedia: PhoneMediaMonitor
    private var reconnectJob: Job? = null
    // Loxy (item 221): the clipboard follows to the PC from any app
    private lateinit var pano: LoxyPano
    private lateinit var wake: LinkWake
    // Loxy (item 289.1): phones around can send files to this one
    private var near: NearStation? = null
    @Volatile
    private var activeHost: String = ""
    @Volatile
    private var activePort: Int = 47831

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        prefs = CovePrefs(applicationContext)
        poster = NotificationPoster(applicationContext)
        client = CoveClient(applicationContext, prefs)
        telemetry = DeviceTelemetryMonitor(applicationContext) { type, payload -> client.send(type, payload) }
        phoneMedia = PhoneMediaMonitor(applicationContext) { type, payload -> client.send(type, payload) }

        poster.ensureChannels()
        pano = LoxyPano(applicationContext) { sendClipboardText(it) }
        pano.start()
        wake = LinkWake(applicationContext).also { it.start() }
        near = NearStation(applicationContext).also { it.start() }
        startReconnectLoop()
        // Loxy (item 185): the notch island follows Cove's state through the connection notification's extras;
        // StateFlow conflates, so at most ~4 re-posts a second however fast the state moves
        scope.launch {
            CoveStateStore.state
                .map { LoxyAda.anahtar(it) }
                .distinctUntilChanged()
                .collect {
                    // the shade and the island hear of the computer while there is one
                    val s = CoveStateStore.state.value
                    if (s.linkState == LinkState.Connected || s.activeTransfer != null) poster.link(s) else poster.unlink()
                    delay(250)
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!client.isConnected) wake.ring()
        return START_STICKY
    }

    override fun onDestroy() {
        near?.stop()
        wake.stop()
        poster.unlink()
        pano.stop()
        telemetry.stop()
        phoneMedia.stop()
        BleDiscovery.stopAdvertising(applicationContext)
        client.disconnect()
        scope.cancel()
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun triggerReconnectNow() = wake.ring()

    suspend fun pairWithPc(host: String, port: Int, pin: String = ""): PairResult {
        val result = client.requestPairing(host, port, pin)
        if (result.approved) {
            CoveStateStore.setPcPower(CoveStateStore.state.value.pcPower.copy(pcName = result.pcName))
            triggerReconnectNow()
        }
        return result
    }

    /** Cove knows no computer after this; the one there has to ask again. */
    fun forgetPc() {
        prefs.clearPairing()
        prefs.pcHost = ""
        activeHost = ""
        client.disconnect()
        CoveStateStore.setLink(LinkState.Disconnected, "", "")
        triggerReconnectNow()
    }

    suspend fun uploadFilesToPc(uris: List<Uri>, onStep: ((String, Float) -> Unit)? = null): Result<Int> {
        val token = prefs.authToken
        if (token.isBlank()) return Result.failure(IllegalStateException("Önce PC ile eşleştirme yapmalısın"))
        val host = resolveReachableHost() ?: return Result.failure(IllegalStateException("PC'ye ulaşılamadı"))
        val batchId = UUID.randomUUID().toString().replace("-", "").take(10)
        var sentCount = 0

        uris.forEachIndexed { idx, uri ->
            val res = client.uploadUriToPc(host, activePort, token, uri, batchId, idx, uris.size) { sent, total ->
                val pct = if (total > 0) (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                val detail = "${poster.formatBytes(sent)} / ${poster.formatBytes(total)}"
                CoveStateStore.setTransfer(ActiveTransferBanner("PC'ye gönderiliyor (${idx + 1}/${uris.size})", "up", pct, detail))
                onStep?.invoke(detail, pct)
            }
            if (res.isFailure) {
                CoveStateStore.setTransfer(null)
                return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Aktarım hatası"))
            }
            sentCount++
        }
        CoveStateStore.setTransfer(null)
        return Result.success(sentCount)
    }

    fun onMediaNotificationHint() {
        phoneMedia.refreshActiveSession(forceEmit = true)
    }

    fun pushPhoneMediaToPc(): Boolean {
        val payload = phoneMedia.buildHandoffPayloadFromActive() ?: return false
        phoneMedia.executeControl("pause", null)
        return client.send("media_handoff", payload)
    }

    fun sendPcMediaCommand(command: String, positionMs: Long? = null): Boolean =
        client.send("media_control", JSONObject().apply {
            put("targetDevice", "pc")
            put("command", command)
            if (positionMs != null) put("positionMs", positionMs)
        })

    fun bringPcMediaToPhone(media: PcMediaInfo) {
        sendPcMediaCommand("pause")
        phoneMedia.launchHandoffOnPhone(JSONObject().apply {
            put("sourceApp", media.sourceApp)
            put("title", media.title)
            put("artist", media.artist)
            put("album", media.album)
            put("positionMs", media.positionMs)
            if (!media.mediaUri.isNullOrBlank()) put("mediaUri", media.mediaUri)
        })
    }

    fun sendClipboardText(text: String): Boolean =
        text.isNotBlank() && client.send("clipboard_sync", JSONObject().apply {
            put("text", text)
            put("timestampMs", System.currentTimeMillis())
        })

    fun sendQuickNoteToPc(text: String): Boolean =
        text.isNotBlank() && client.send("notification_posted", JSONObject().apply {
            put("key", "note_${System.currentTimeMillis()}")
            put("packageName", packageName)
            put("appName", prefs.deviceName)
            put("title", "Telefondan Not")
            put("text", text)
            put("timestampMs", System.currentTimeMillis())
            put("canReply", false)
        })

    suspend fun scanForPcsNow() {
        LanDiscovery.discoverPcs(applicationContext, 2200).forEach { CoveStateStore.addOrUpdateDiscoveredPc(it) }
    }

    private suspend fun resolveReachableHost(): String? {
        if (activeHost.isNotBlank() && client.isConnected) return activeHost
        val discovered = LanDiscovery.discoverPcs(applicationContext, 1800)
        val wifiTarget = discovered.firstOrNull { !it.isUsb }
        if (wifiTarget != null) { activeHost = wifiTarget.host; activePort = wifiTarget.port; return activeHost }
        if (prefs.pcHost.isNotBlank() && LanDiscovery.probeHost(prefs.pcHost, prefs.pcPort) != null) {
            activeHost = prefs.pcHost; activePort = prefs.pcPort; return activeHost
        }
        val usbTarget = discovered.firstOrNull { it.isUsb }
        if (usbTarget != null) { activeHost = usbTarget.host; activePort = usbTarget.port; return activeHost }
        return null
    }

    private fun startReconnectLoop() {
        reconnectJob = scope.launch {
            while (isActive) {
                if (client.isConnected) { wake.sleep(); continue }

                val token = prefs.authToken
                if (token.isBlank()) {
                    CoveStateStore.setLink(LinkState.Disconnected, "", "", null)
                    announce()
                    wake.sleep()
                    continue
                }
                announce()
                CoveStateStore.setLink(LinkState.Discovering)
                // the last place first: one short question instead of a search
                val last = prefs.pcHost.takeIf { it.isNotBlank() && it != "127.0.0.1" }?.let { LanDiscovery.probeHost(it, prefs.pcPort) }
                val target = last ?: run {
                    val discovered = LanDiscovery.discoverPcs(applicationContext, 2000)
                    discovered.forEach { CoveStateStore.addOrUpdateDiscoveredPc(it) }
                    // Prefer Wi-Fi / Hotspot (discovered via BLE or UDP) first, then USB fallback
                    discovered.firstOrNull { it.viaBluetooth && !it.isUsb }
                        ?: discovered.firstOrNull { !it.isUsb }
                        ?: discovered.firstOrNull()
                }
                if (target == null) {
                    CoveStateStore.setLink(LinkState.Disconnected, "", "", null)
                    wake.rest()
                    continue
                }

                activeHost = target.host
                activePort = target.port
                val transport = when {
                    target.isUsb -> "USB"
                    target.viaBluetooth -> "Bluetooth + Wi-Fi"
                    else -> "Wi-Fi"
                }
                CoveStateStore.setLink(LinkState.Connecting, target.host, transport)
                val done = CompletableDeferred<Unit>()
                client.connectWebSocket(
                    host = target.host,
                    port = target.port,
                    token = token,
                    onOpen = {
                        CoveNotificationListener.clearIconCache()
                        CoveStateStore.setLink(LinkState.Connected, target.host, transport)
                        announce()
                        telemetry.start()
                        phoneMedia.start()
                        sendHelloAndTelemetry()
                        phoneMedia.refreshActiveSession(forceEmit = true)
                        done.complete(Unit)
                    },
                    onMessage = { type, payload -> handlePcMessage(type, payload) },
                    onClosed = { err ->
                        telemetry.stop()
                        phoneMedia.stop()
                        CoveStateStore.setLink(LinkState.Disconnected, target.host, transport, err)
                        // a link that broke is looked for at once; one that never opened waits its turn
                        if (!done.complete(Unit)) wake.ring()
                    }
                )
                withTimeoutOrNull(12_000) { done.await() }
                if (!client.isConnected) wake.rest()
            }
        }
    }

    /** The computer sees this phone over Bluetooth only while there is something to find it for. */
    private fun announce() {
        val wanted = !client.isConnected && wake.screenOn && (prefs.authToken.isNotBlank() || wake.page)
        if (wanted) BleDiscovery.startAdvertisingPhone(applicationContext, prefs.deviceId) else BleDiscovery.stopAdvertising(applicationContext)
    }

    /** Cove's page came to the screen or left it. */
    fun page(open: Boolean) {
        wake.page = open
    }

    private fun sendHelloAndTelemetry() {
        val t = telemetry.buildCurrentTelemetryPayload()
        client.send("hello", JSONObject().apply {
            put("deviceId", prefs.deviceId)
            put("deviceName", prefs.deviceName)
            put("androidVersion", Build.VERSION.RELEASE)
            put("batteryLevel", t.optInt("batteryLevel", -1))
            put("isCharging", t.optBoolean("isCharging", false))
            put("ringerMode", t.optString("ringerMode", "normal"))
        })
        client.send("telemetry", t)
    }

    private fun handlePcMessage(type: String, payload: JSONObject) {
        when (type) {
            "hello_ack", "pc_status" -> {
                val pcName = payload.optString("pcName", prefs.pcName).ifBlank { "PC" }
                prefs.pcName = pcName
                CoveStateStore.setPcPower(
                    PcPowerState(
                        pcName = pcName,
                        hasBattery = payload.optBoolean("hasBattery", false),
                        batteryLevel = payload.optInt("batteryLevel", 100),
                        isCharging = payload.optBoolean("isCharging", true)
                    )
                )
            }
            "pc_media_state" -> {
                val title = payload.optString("title").trim()
                if (title.isBlank()) {
                    CoveStateStore.setPcMedia(null)
                } else {
                    CoveStateStore.setPcMedia(
                        PcMediaInfo(
                            sourceApp = payload.optString("sourceApp", "PC"),
                            title = title,
                            artist = payload.optString("artist", ""),
                            album = payload.optString("album", ""),
                            isPlaying = payload.optBoolean("isPlaying", false),
                            positionMs = payload.optLong("positionMs", 0),
                            durationMs = payload.optLong("durationMs", 0),
                            mediaUri = payload.optString("mediaUri").ifBlank { null },
                            artworkBase64 = payload.optString("artworkBase64").ifBlank { null },
                            artworkHash = payload.optString("artworkHash").ifBlank { null }
                        )
                    )
                }
            }
            "media_control" -> {
                val cmd = payload.optString("command")
                val pos = if (payload.has("positionMs") && !payload.isNull("positionMs")) payload.optLong("positionMs") else null
                phoneMedia.executeControl(cmd, pos)
            }
            "media_handoff" -> phoneMedia.launchHandoffOnPhone(payload)
            "notification_reply" -> {
                val key = payload.optString("key")
                val reqId = payload.optString("requestId")
                val (ok, err) = CoveNotificationListener.replyToNotification(key, payload.optString("text"))
                client.send("notification_reply_result", JSONObject().apply {
                    put("key", key); put("requestId", reqId); put("success", ok)
                    if (err != null) put("error", err)
                })
            }
            "notification_action" -> CoveNotificationListener.triggerAction(payload.optString("key"), payload.optInt("actionIndex", 0))
            "notification_dismiss" -> CoveNotificationListener.dismissNotification(payload.optString("key"))
            "file_offer" -> handleIncomingPcFileOffer(payload)
            "pc_notification" -> {
                val title = payload.optString("title", prefs.pcName)
                val text = payload.optString("text")
                if (text.isNotBlank()) {
                    CoveStateStore.pushFeedItem(PcFeedItem("note_${System.currentTimeMillis()}", "note", title, text, rawText = text))
                    poster.postPcNote(title, text)
                }
            }
            "clipboard_sync" -> {
                val text = payload.optString("text")
                if (text.isNotBlank()) {
                    pano.fromPc(text)
                    runCatching {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Cove PC", text))
                    }
                    CoveStateStore.pushFeedItem(PcFeedItem("clip_${System.currentTimeMillis()}", "clipboard", getString(R.string.clip_came), text, rawText = text))
                    poster.postClipboard(text)
                }
            }
            "ping_phone" -> poster.findPhone()
            "ping" -> client.send("pong", JSONObject().apply { put("ts", payload.optLong("ts", 0)) })
        }
    }

    private fun handleIncomingPcFileOffer(payload: JSONObject) {
        val transferId = payload.optString("transferId")
        val fileName = payload.optString("fileName", "dosya")
        val mimeType = payload.optString("mimeType", "application/octet-stream")
        val sizeBytes = payload.optLong("sizeBytes", 0)
        val token = prefs.authToken
        val host = activeHost.ifBlank { prefs.pcHost }
        if (transferId.isBlank() || token.isBlank() || host.isBlank()) return

        scope.launch {
            CoveStateStore.setTransfer(ActiveTransferBanner(fileName, "down", 0.05f, "PC'den indiriliyor..."))
            val res = client.downloadFileFromPc(host, activePort, token, transferId, fileName, mimeType, sizeBytes) { got, total ->
                val pct = if (total > 0) (got.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                CoveStateStore.setTransfer(ActiveTransferBanner(fileName, "down", pct, "${poster.formatBytes(got)} / ${poster.formatBytes(total)}"))
            }
            CoveStateStore.setTransfer(null)

            val file = res.getOrNull()
            client.send("transfer_ack", JSONObject().apply { put("transferId", transferId); put("success", file != null) })
            if (file != null) {
                CoveStateStore.pushFeedItem(PcFeedItem(file.transferId, "file", file.fileName, "${poster.formatBytes(file.sizeBytes)} · Downloads/Cove", file = file))
                poster.postReceivedFile(file)
            }
        }
    }
}
