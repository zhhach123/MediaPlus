package com.zhhach.mediaplus.core.util

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.zhhach.mediaplus.core.network.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeoutException

/**
 * Headless WebView sniffer inspired by Animius's WebViewUtil.
 * Intercepts media stream URLs (.m3u8 / .mp4 / etc.) triggered by embedded player pages.
 */
class WebViewSniffer(private val appContext: Context) {

    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun sniffMediaUrl(
        pageUrl: String,
        regexPattern: String = "\\.mp4|\\.m3u8|video|playurl|hls",
        timeoutMs: Long = 12_000L,
        userAgent: String = HttpClient.DEFAULT_USER_AGENT
    ): String = withContext(Dispatchers.Main) {
        destroy()
        val regex = regexPattern.toRegex(RegexOption.IGNORE_CASE)
        var matchedUrl: String? = null
        val blockedExtensions = listOf(".css", ".ts", ".mp3", ".m4a", ".gif", ".jpg", ".jpeg", ".png", ".webp", ".woff")
        val emptyResponse = WebResourceResponse(
            "text/html",
            "utf-8",
            ByteArrayInputStream(ByteArray(0))
        )

        val wv = WebView(appContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.userAgentString = userAgent
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return null
                    if (matchedUrl == null && regex.containsMatchIn(reqUrl)) {
                        matchedUrl = reqUrl
                    }
                    return if (blockedExtensions.any { reqUrl.contains(it, ignoreCase = true) }) {
                        emptyResponse
                    } else {
                        null
                    }
                }

                override fun onLoadResource(view: WebView?, url: String?) {
                    super.onLoadResource(view, url)
                    if (url != null && matchedUrl == null && regex.containsMatchIn(url)) {
                        matchedUrl = url
                    }
                }
            }
        }
        webView = wv
        wv.loadUrl(pageUrl)

        try {
            withTimeout(timeoutMs) {
                while (matchedUrl == null) {
                    delay(120)
                }
            }
            matchedUrl ?: throw TimeoutException("未嗅探到有效视频流地址")
        } catch (_: TimeoutCancellationException) {
            throw TimeoutException("嗅探视频播放地址超时，请切换线路或动漫源重试")
        } finally {
            destroy()
        }
    }

    fun destroy() {
        webView?.let { wv ->
            wv.stopLoading()
            wv.clearCache(true)
            wv.destroy()
        }
        webView = null
    }
}
