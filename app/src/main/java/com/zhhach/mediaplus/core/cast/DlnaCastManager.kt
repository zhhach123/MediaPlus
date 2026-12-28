package com.zhhach.mediaplus.core.cast

import android.content.Context
import android.net.wifi.WifiManager
import androidx.core.net.toUri
import com.zhhach.mediaplus.MediaPlusApp
import com.zhhach.mediaplus.core.network.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DlnaDevice(
    val id: String,
    val friendlyName: String,
    val manufacturer: String,
    val controlUrl: String,
    val serviceType: String,
    val location: String,
    val host: String
)

data class DlnaCastState(
    val isScanning: Boolean = false,
    val devices: List<DlnaDevice> = emptyList(),
    val activeDevice: DlnaDevice? = null,
    val isConnecting: Boolean = false,
    val isCasting: Boolean = false,
    val isPlaying: Boolean = false,
    val mediaTitle: String = "",
    val mediaUrl: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

/**
 * Pure-Kotlin DLNA / UPnP AVTransport:1 controller for casting videos to smart TVs
 * and TV boxes on the local Wi-Fi network without requiring Google Play Services.
 */
class DlnaCastManager(private val appContext: Context) {

    companion object {
        private const val SSDP_ADDRESS = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private const val SCAN_DURATION_MS = 3_500L
        private const val DEFAULT_AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
        private val XML_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()
        private val SEARCH_TARGETS = listOf(
            "urn:schemas-upnp-org:service:AVTransport:1",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "upnp:rootdevice"
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dlnaHttpClient by lazy {
        HttpClient.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val _state = MutableStateFlow(DlnaCastState())
    val state: StateFlow<DlnaCastState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var pollJob: Job? = null

    fun startDiscovery() {
        scanJob?.cancel()
        scanJob = scope.launch {
            _state.update {
                it.copy(
                    isScanning = true,
                    errorMessage = null,
                    statusMessage = "正在搜索同一 Wi-Fi 下的投屏设备..."
                )
            }

            val foundDevices = ConcurrentHashMap<String, DlnaDevice>()
            // Keep currently active device visible while rescanning
            _state.value.activeDevice?.let { active ->
                foundDevices[active.id] = active
            }
            val seenLocations = ConcurrentHashMap.newKeySet<String>()

            val wifiManager = appContext.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = runCatching {
                wifiManager?.createMulticastLock("mediaplus_dlna_lock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()

            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 350
                }
                val multicastAddr = InetAddress.getByName(SSDP_ADDRESS)

                fun sendSearches() {
                    SEARCH_TARGETS.forEach { st ->
                        val payload = buildMSearchPacket(st).toByteArray(Charsets.UTF_8)
                        val packet = DatagramPacket(payload, payload.size, multicastAddr, SSDP_PORT)
                        runCatching { socket.send(packet) }
                    }
                }

                sendSearches()
                val startTime = System.currentTimeMillis()
                var resent = false
                val buf = ByteArray(4096)

                while (isActive && System.currentTimeMillis() - startTime < SCAN_DURATION_MS) {
                    if (!resent && System.currentTimeMillis() - startTime > 700L) {
                        resent = true
                        sendSearches()
                    }
                    try {
                        val receivePacket = DatagramPacket(buf, buf.size)
                        socket.receive(receivePacket)
                        val responseText = String(receivePacket.data, 0, receivePacket.length, Charsets.UTF_8)
                        val location = extractLocationHeader(responseText) ?: continue
                        if (seenLocations.add(location)) {
                            launch {
                                val device = fetchDeviceDescription(location)
                                if (device != null) {
                                    foundDevices[device.id] = device
                                    val sorted = foundDevices.values.sortedBy { it.friendlyName.lowercase() }
                                    _state.update {
                                        it.copy(
                                            devices = sorted,
                                            statusMessage = "已发现 ${sorted.size} 台投屏设备"
                                        )
                                    }
                                }
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                        // Continue loop until SCAN_DURATION_MS elapses
                    }
                }
                // Brief grace period for in-flight XML fetches
                delay(400)
            } catch (e: Exception) {
                _state.update {
                    it.copy(errorMessage = "搜索设备失败: ${e.message ?: "请检查 Wi-Fi 连接"}")
                }
            } finally {
                runCatching { socket?.close() }
                runCatching {
                    if (multicastLock?.isHeld == true) {
                        multicastLock.release()
                    }
                }
                val finalDevices = foundDevices.values.sortedBy { it.friendlyName.lowercase() }
                _state.update {
                    it.copy(
                        isScanning = false,
                        devices = finalDevices,
                        statusMessage = if (finalDevices.isEmpty()) {
                            "未发现 DLNA 电视设备"
                        } else {
                            "已发现 ${finalDevices.size} 台投屏设备"
                        }
                    )
                }
            }
        }
    }

    fun castVideo(
        device: DlnaDevice,
        title: String,
        rawUrl: String,
        startPositionMs: Long = 0L
    ) {
        scope.launch {
            _state.update {
                it.copy(
                    isConnecting = true,
                    errorMessage = null,
                    statusMessage = "正在连接「${device.friendlyName}」..."
                )
            }
            try {
                val castableUrl = resolveCastableUrl(rawUrl)
                // Stop previous playback on target TV (best effort)
                runCatching {
                    sendSoapAction(device, "Stop", "<InstanceID>0</InstanceID>")
                }

                val didlMetadata = buildDidlLiteMetadata(title, castableUrl)
                val setUriBody = buildString {
                    append("<InstanceID>0</InstanceID>")
                    append("<CurrentURI>${escapeXml(castableUrl)}</CurrentURI>")
                    append("<CurrentURIMetaData>${escapeXml(didlMetadata)}</CurrentURIMetaData>")
                }

                try {
                    sendSoapAction(device, "SetAVTransportURI", setUriBody)
                } catch (_: Exception) {
                    // Some smart TVs reject DIDL-Lite metadata; retry with empty metadata
                    val fallbackBody = buildString {
                        append("<InstanceID>0</InstanceID>")
                        append("<CurrentURI>${escapeXml(castableUrl)}</CurrentURI>")
                        append("<CurrentURIMetaData></CurrentURIMetaData>")
                    }
                    sendSoapAction(device, "SetAVTransportURI", fallbackBody)
                }

                sendSoapAction(
                    device,
                    "Play",
                    "<InstanceID>0</InstanceID><Speed>1</Speed>"
                )

                _state.update {
                    it.copy(
                        activeDevice = device,
                        isConnecting = false,
                        isCasting = true,
                        isPlaying = true,
                        mediaTitle = title,
                        mediaUrl = castableUrl,
                        positionMs = startPositionMs.coerceAtLeast(0L),
                        durationMs = 0L,
                        statusMessage = "已投屏到「${device.friendlyName}」",
                        errorMessage = null
                    )
                }

                // Best-effort resume near current local playback position
                if (startPositionMs > 5_000L) {
                    launch {
                        delay(1_200L)
                        runCatching {
                            val formatted = formatDlnaTime(startPositionMs)
                            sendSoapAction(
                                device,
                                "Seek",
                                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$formatted</Target>"
                            )
                        }
                    }
                }

                startPositionPolling()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isConnecting = false,
                        errorMessage = "投屏失败: ${e.message ?: "电视无响应"}"
                    )
                }
            }
        }
    }

    fun play() {
        val device = _state.value.activeDevice ?: return
        scope.launch {
            runCatching {
                sendSoapAction(device, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
                _state.update { it.copy(isPlaying = true, errorMessage = null) }
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = "继续播放失败: ${e.message}") }
            }
        }
    }

    fun pause() {
        val device = _state.value.activeDevice ?: return
        scope.launch {
            runCatching {
                sendSoapAction(device, "Pause", "<InstanceID>0</InstanceID>")
                _state.update { it.copy(isPlaying = false, errorMessage = null) }
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = "暂停失败: ${e.message}") }
            }
        }
    }

    fun seekTo(targetMs: Long) {
        val device = _state.value.activeDevice ?: return
        val clamped = targetMs.coerceAtLeast(0L)
        scope.launch {
            runCatching {
                val formatted = formatDlnaTime(clamped)
                sendSoapAction(
                    device,
                    "Seek",
                    "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$formatted</Target>"
                )
                _state.update { it.copy(positionMs = clamped, errorMessage = null) }
            }.onFailure { e ->
                _state.update { it.copy(errorMessage = "调节进度失败: ${e.message}") }
            }
        }
    }

    fun seekBy(deltaMs: Long) {
        val current = _state.value
        val base = current.positionMs
        val maxDuration = current.durationMs
        val target = if (maxDuration > 0L) {
            (base + deltaMs).coerceIn(0L, maxDuration)
        } else {
            (base + deltaMs).coerceAtLeast(0L)
        }
        seekTo(target)
    }

    fun stopCasting() {
        pollJob?.cancel()
        pollJob = null
        val device = _state.value.activeDevice
        _state.update {
            it.copy(
                activeDevice = null,
                isConnecting = false,
                isCasting = false,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L,
                statusMessage = null,
                errorMessage = null
            )
        }
        if (device != null) {
            scope.launch {
                runCatching {
                    sendSoapAction(device, "Stop", "<InstanceID>0</InstanceID>")
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun release() {
        scanJob?.cancel()
        pollJob?.cancel()
        scope.cancel()
    }

    private fun startPositionPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                delay(2_000L)
                val device = _state.value.activeDevice ?: break
                if (!_state.value.isCasting) break
                runCatching {
                    val posXml = sendSoapAction(device, "GetPositionInfo", "<InstanceID>0</InstanceID>")
                    val posDoc = Jsoup.parse(posXml, "", Parser.xmlParser())
                    val relTime = posDoc.firstTagText("RelTime")
                    val trackDuration = posDoc.firstTagText("TrackDuration")
                    val posMs = parseDlnaTimeMs(relTime)
                    val durMs = parseDlnaTimeMs(trackDuration)

                    val transXml = runCatching {
                        sendSoapAction(device, "GetTransportInfo", "<InstanceID>0</InstanceID>")
                    }.getOrNull()
                    val transState = transXml?.let {
                        Jsoup.parse(it, "", Parser.xmlParser()).firstTagText("CurrentTransportState")
                    }

                    _state.update { current ->
                        if (!current.isCasting || current.activeDevice?.id != device.id) {
                            current
                        } else {
                            current.copy(
                                positionMs = posMs ?: current.positionMs,
                                durationMs = durMs ?: current.durationMs,
                                isPlaying = when (transState?.uppercase(Locale.US)) {
                                    "PLAYING", "TRANSITIONING" -> true
                                    "PAUSED_PLAYBACK", "STOPPED" -> false
                                    else -> current.isPlaying
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun resolveCastableUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("http://127.0.0.1:", ignoreCase = true) ||
            trimmed.startsWith("http://localhost:", ignoreCase = true)
        ) {
            val lanIp = findLocalIpv4Address()
                ?: throw IOException("未获取到局域网 Wi-Fi IP，请确认手机与电视连接在同一 Wi-Fi")
            return trimmed
                .replaceFirst("http://127.0.0.1:", "http://$lanIp:", ignoreCase = true)
                .replaceFirst("http://localhost:", "http://$lanIp:", ignoreCase = true)
        }
        if (trimmed.startsWith("file://", ignoreCase = true)) {
            val filePath = trimmed.toUri().path
                ?: throw IOException("无法解析本地视频路径")
            val file = File(filePath)
            if (!file.exists()) {
                throw IOException("本地视频文件不存在")
            }
            val lanIp = findLocalIpv4Address()
                ?: throw IOException("未获取到局域网 Wi-Fi IP，请确认手机与电视连接在同一 Wi-Fi")
            val localHttpUrl = MediaPlusApp.getInstance().torrentEngine.exposeLocalFileForCast(file)
            return localHttpUrl.replaceFirst("http://127.0.0.1:", "http://$lanIp:", ignoreCase = true)
        }
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            throw IOException("当前视频地址不支持 DLNA 投屏")
        }
        return trimmed
    }

    private suspend fun fetchDeviceDescription(location: String): DlnaDevice? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(location)
                .header("User-Agent", "Android/14 UPnP/1.1 MediaPlus/1.3")
                .build()
            val xml = dlnaHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                resp.body.string()
            }
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val avService = doc.allElements.firstOrNull { el ->
                el.localTagName().equals("service", ignoreCase = true) &&
                    el.firstTagText("serviceType")
                        ?.contains("AVTransport", ignoreCase = true) == true
            } ?: return@runCatching null

            val serviceType = avService.firstTagText("serviceType")?.trim()
                .orEmpty()
                .ifBlank { DEFAULT_AV_TRANSPORT }
            val rawControlUrl = avService.firstTagText("controlURL")?.trim()
                .orEmpty()
            if (rawControlUrl.isBlank()) return@runCatching null

            val urlBase = doc.firstTagText("URLBase")?.trim().orEmpty().ifBlank { location }
            val resolvedControlUrl = resolveRelativeUrl(urlBase, rawControlUrl) ?: return@runCatching null

            val uri = URI(location)
            val host = uri.host ?: location
            val friendlyName = doc.firstTagText("friendlyName")?.trim()
                .orEmpty()
                .ifBlank { host }
            val manufacturer = doc.firstTagText("manufacturer")?.trim().orEmpty()
            val udn = doc.firstTagText("UDN")?.trim().orEmpty().ifBlank { resolvedControlUrl }

            DlnaDevice(
                id = udn,
                friendlyName = friendlyName,
                manufacturer = manufacturer,
                controlUrl = resolvedControlUrl,
                serviceType = serviceType,
                location = location,
                host = host
            )
        }.getOrNull()
    }

    private fun sendSoapAction(device: DlnaDevice, action: String, innerXml: String): String {
        val soapEnvelope = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
            append("<s:Body>")
            append("<u:$action xmlns:u=\"${device.serviceType}\">")
            append(innerXml)
            append("</u:$action>")
            append("</s:Body>")
            append("</s:Envelope>")
        }
        val request = Request.Builder()
            .url(device.controlUrl)
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPACTION", "\"${device.serviceType}#$action\"")
            .header("Connection", "close")
            .post(soapEnvelope.toRequestBody(XML_MEDIA_TYPE))
            .build()

        dlnaHttpClient.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            return body
        }
    }

    private fun buildMSearchPacket(searchTarget: String): String {
        return buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: $searchTarget\r\n")
            append("USER-AGENT: Android/14 UPnP/1.1 MediaPlus/1.3\r\n")
            append("\r\n")
        }
    }

    private fun extractLocationHeader(ssdpResponse: String): String? {
        return ssdpResponse.lineSequence()
            .firstOrNull { it.trimStart().startsWith("LOCATION:", ignoreCase = true) }
            ?.substringAfter(":")
            ?.trim()
            ?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
    }

    private fun resolveRelativeUrl(baseUrl: String, relativeOrAbsolute: String): String? {
        return runCatching {
            val base = URI(baseUrl)
            base.resolve(relativeOrAbsolute).toString()
        }.getOrNull()
    }

    private fun buildDidlLiteMetadata(title: String, url: String): String {
        val safeTitle = escapeXml(title.ifBlank { "MediaPlus Video" })
        val safeUrl = escapeXml(url)
        val mime = guessDlnaMimeType(url)
        return buildString {
            append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
            append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
            append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
            append("<item id=\"0\" parentID=\"-1\" restricted=\"1\">")
            append("<dc:title>$safeTitle</dc:title>")
            append("<upnp:class>object.item.videoItem</upnp:class>")
            append("<res protocolInfo=\"http-get:*:$mime:*\">$safeUrl</res>")
            append("</item>")
            append("</DIDL-Lite>")
        }
    }

    private fun guessDlnaMimeType(url: String): String {
        val cleanPath = url.substringBefore("?").lowercase(Locale.US)
        return when {
            cleanPath.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            cleanPath.endsWith(".mp4") || cleanPath.endsWith(".m4v") -> "video/mp4"
            cleanPath.endsWith(".mkv") -> "video/x-matroska"
            cleanPath.endsWith(".ts") || cleanPath.endsWith(".m2ts") -> "video/mp2t"
            cleanPath.endsWith(".webm") -> "video/webm"
            cleanPath.endsWith(".flv") -> "video/x-flv"
            cleanPath.endsWith(".avi") -> "video/x-msvideo"
            else -> "video/mp4"
        }
    }

    private fun findLocalIpv4Address(): String? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }
            .getOrNull()
            .orEmpty()
        var fallback: String? = null
        for (ni in interfaces) {
            if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
            val name = ni.name.lowercase(Locale.US)
            val isWifiOrLan = name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap")
            val addresses = ni.inetAddresses?.toList().orEmpty()
            for (addr in addresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    val ip = addr.hostAddress ?: continue
                    if (isWifiOrLan) return ip
                    if (fallback == null) fallback = ip
                }
            }
        }
        return fallback
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun formatDlnaTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    private fun parseDlnaTimeMs(raw: String?): Long? {
        val text = raw?.trim()?.substringBefore(".") ?: return null
        if (text.isBlank() || text.equals("NOT_IMPLEMENTED", ignoreCase = true)) return null
        val parts = text.split(":")
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val s = parts[2].toLongOrNull() ?: return null
        return ((h * 3600L) + (m * 60L) + s) * 1000L
    }

    private fun Element.localTagName(): String = tagName().substringAfter(':')

    private fun Element.firstTagText(name: String): String? {
        return allElements.firstOrNull { it.localTagName().equals(name, ignoreCase = true) }?.text()
    }
}
