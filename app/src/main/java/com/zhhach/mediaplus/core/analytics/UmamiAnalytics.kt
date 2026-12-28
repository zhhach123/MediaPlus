package com.zhhach.mediaplus.core.analytics

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.zhhach.mediaplus.BuildConfig
import com.zhhach.mediaplus.core.network.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, privacy-friendly anonymous usage analytics via Umami Cloud.
 *
 * - Generates a random local UUID per install (no hardware IDs, no PII, no search/watch history).
 * - Reports only anonymous app launch version & top-level tab usage so the developer can observe
 *   active device counts, DAU/MAU, Android OS breakdown, and version adoption.
 * - Can be turned off anytime in Settings.
 */
class UmamiAnalytics(private val appContext: Context) {

    companion object {
        private const val ENDPOINT = "https://gateway.umami.is/api/send"
        private const val WEBSITE_ID = "57668451-02d5-455b-b224-902be984adb3"
        private const val HOSTNAME = "mediaplus.app"

        private const val PREFS_NAME = "mediaplus_analytics"
        private const val KEY_ENABLED = "analytics_enabled"
        private const val KEY_INSTALL_ID = "anonymous_install_id"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val launchTracked = AtomicBoolean(false)
    private val trackedTabs = ConcurrentHashMap.newKeySet<String>()

    private val client by lazy {
        HttpClient.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, enabled) }
    }

    /**
     * Tracks a single anonymous app launch per process lifetime.
     */
    fun trackAppLaunch() {
        if (!isEnabled()) return
        if (!launchTracked.compareAndSet(false, true)) return
        val versionName = BuildConfig.VERSION_NAME
        val versionCode = BuildConfig.VERSION_CODE
        sendPageView(
            url = "/app/v$versionName",
            title = "MediaPlus v$versionName (Build $versionCode)"
        )
    }

    /**
     * Tracks top-level module tab visit at most once per process session to conserve quota.
     */
    fun trackTabOncePerSession(tabKey: String) {
        if (!isEnabled()) return
        val normalized = tabKey.trim().lowercase(Locale.ROOT)
        if (normalized.isBlank() || !trackedTabs.add(normalized)) return
        sendPageView(
            url = "/tab/$normalized",
            title = "Tab: $normalized"
        )
    }

    private fun getOrCreateInstallId(): String {
        val existing = prefs.getString(KEY_INSTALL_ID, null)?.trim().orEmpty()
        if (existing.isNotBlank()) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit { putString(KEY_INSTALL_ID, generated) }
        return generated
    }

    private fun buildUserAgent(): String {
        val androidVer = Build.VERSION.RELEASE?.ifBlank { "14" } ?: "14"
        val model = Build.MODEL?.replace(Regex("[()\\r\\n;]"), "")?.ifBlank { "Android" } ?: "Android"
        return "Mozilla/5.0 (Linux; Android $androidVer; $model) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    private fun getScreenString(): String {
        val dm = appContext.resources.displayMetrics
        return "${dm.widthPixels}x${dm.heightPixels}"
    }

    private fun sendPageView(
        url: String,
        title: String
    ) {
        scope.launch {
            runCatching {
                val installId = getOrCreateInstallId()
                val language = Locale.getDefault().toLanguageTag().ifBlank { "zh-CN" }
                val bodyJson = buildJsonObject {
                    put("type", "event")
                    put("payload", buildJsonObject {
                        put("website", WEBSITE_ID)
                        put("hostname", HOSTNAME)
                        put("language", language)
                        put("screen", getScreenString())
                        put("title", title)
                        put("url", url)
                        put("id", installId)
                    })
                }.toString()

                val request = Request.Builder()
                    .url(ENDPOINT)
                    .header("User-Agent", buildUserAgent())
                    .header("Content-Type", "application/json")
                    .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                client.newCall(request).execute().use { /* fire-and-forget */ }
            }
        }
    }
}
