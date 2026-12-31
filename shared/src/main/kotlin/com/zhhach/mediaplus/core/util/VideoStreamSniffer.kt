package com.zhhach.mediaplus.core.util

import com.zhhach.mediaplus.core.network.HttpClient
import java.io.IOException

interface VideoStreamSniffer {
    suspend fun sniffMediaUrl(
        pageUrl: String,
        regexPattern: String = "\\.mp4|\\.m3u8|video|playurl|hls",
        timeoutMs: Long = 12_000L,
        userAgent: String = HttpClient.DEFAULT_USER_AGENT
    ): String

    fun destroy() {}
}

object NoOpVideoStreamSniffer : VideoStreamSniffer {
    override suspend fun sniffMediaUrl(
        pageUrl: String,
        regexPattern: String,
        timeoutMs: Long,
        userAgent: String
    ): String {
        throw IOException("PC 端暂不支持 WebView 嗅探该线路，请切换至其他直连动漫源（如 嘶哩嘶哩 / 稀饭 / 叽哔 / Girigiri / NT动漫）")
    }
}
