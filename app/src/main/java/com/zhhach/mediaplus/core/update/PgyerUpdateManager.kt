package com.zhhach.mediaplus.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import com.zhhach.mediaplus.BuildConfig
import com.zhhach.mediaplus.core.network.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * 蒲公英 (https://www.pgyer.com/) 更新配置。
 * 密钥在编译时从根目录被 Git 忽略的 `secrets.properties`（或环境变量）注入到 BuildConfig，
 * 源码仓库中不保留任何明文密钥。
 */
object PgyerUpdateConfig {
    val DEFAULT_API_KEY: String = BuildConfig.PGYER_API_KEY
    val DEFAULT_APP_KEY: String = BuildConfig.PGYER_APP_KEY
}

data class PgyerUpdateInfo(
    val hasNewVersion: Boolean,
    val versionName: String,
    val versionCode: Long,
    val updateDescription: String,
    val downloadUrl: String,
    val landingPageUrl: String,
    val fileSizeBytes: Long,
    val needForceUpdate: Boolean
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val info: PgyerUpdateInfo) : UpdateUiState
    data class Downloading(
        val info: PgyerUpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class ReadyToInstall(val info: PgyerUpdateInfo, val apkFile: File) : UpdateUiState
    data class UpToDate(val currentVersionName: String, val currentVersionCode: Long) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

/**
 * Built-in APK self-updater backed by Pgyer API v2 (https://www.pgyer.com/apiv2/app/check).
 * No custom backend server required.
 */
class PgyerUpdateManager(private val appContext: Context) {

    companion object {
        private const val CHECK_URL = "https://www.pgyer.com/apiv2/app/check"
        private const val PREFS_NAME = "pgyer_update_prefs"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_APP_KEY = "app_key"
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    fun getApiKey(): String =
        prefs.getString(KEY_API_KEY, "")?.takeIf { it.isNotBlank() } ?: PgyerUpdateConfig.DEFAULT_API_KEY

    fun getAppKey(): String =
        prefs.getString(KEY_APP_KEY, "")?.takeIf { it.isNotBlank() } ?: PgyerUpdateConfig.DEFAULT_APP_KEY

    fun isConfigured(): Boolean = getApiKey().isNotBlank() && getAppKey().isNotBlank()

    fun saveConfig(apiKey: String, appKey: String) {
        prefs.edit {
            putString(KEY_API_KEY, apiKey.trim())
            putString(KEY_APP_KEY, appKey.trim())
        }
    }

    fun getCurrentVersionInfo(): Pair<String, Long> {
        val pkgInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val versionName = pkgInfo.versionName ?: "1.0"
        val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
        return versionName to versionCode
    }

    /**
     * Checks Pgyer for a newer APK build.
     * When [silent] is true (e.g., on app startup), stays Idle if already up-to-date or on error.
     */
    suspend fun checkForUpdate(silent: Boolean = false) {
        val apiKey = getApiKey()
        val appKey = getAppKey()
        if (apiKey.isBlank() || appKey.isBlank()) {
            if (!silent) {
                _state.value = UpdateUiState.Error("尚未配置蒲公英 API Key 或 App Key，请先点击下方配置。")
            }
            return
        }

        val (currentVersionName, currentVersionCode) = getCurrentVersionInfo()
        if (!silent) {
            _state.value = UpdateUiState.Checking
        }

        runCatching {
            val responseText = HttpClient.postForm(
                url = CHECK_URL,
                params = mapOf(
                    "_api_key" to apiKey,
                    "appKey" to appKey,
                    "buildVersion" to currentVersionName
                )
            )
            val root = json.parseToJsonElement(responseText).jsonObject
            val code = root["code"].asIntOrNull() ?: -1
            if (code != 0) {
                throw IOException(root["message"].asStr().ifBlank { "蒲公英接口返回错误 (code=$code)" })
            }
            val data = root["data"] as? JsonObject ?: throw IOException("蒲公英返回数据为空")

            val remoteVersionName = data["buildVersion"].asStr()
            val remoteVersionCode = data["buildVersionNo"].asLongOrZero()
            val pgyerFlag = data["buildHaveNewVersion"].asBoolOrFalse()
            val hasNew = if (remoteVersionCode > 0L) {
                remoteVersionCode > currentVersionCode || (remoteVersionCode == currentVersionCode && pgyerFlag && remoteVersionName != currentVersionName)
            } else {
                pgyerFlag
            }

            PgyerUpdateInfo(
                hasNewVersion = hasNew,
                versionName = remoteVersionName.ifBlank { "新版本" },
                versionCode = remoteVersionCode,
                updateDescription = data["buildUpdateDescription"].asStr().ifBlank { "常规优化与问题修复" },
                downloadUrl = data["downloadURL"].asStr(),
                landingPageUrl = data["appURl"].asStr().ifBlank {
                    val shortcut = data["buildShortcutUrl"].asStr()
                    if (shortcut.isNotBlank()) "https://www.pgyer.com/$shortcut" else ""
                },
                fileSizeBytes = data["buildFileSize"].asLongOrZero(),
                needForceUpdate = data["needForceUpdate"].asBoolOrFalse()
            )
        }.onSuccess { info ->
            if (info.hasNewVersion) {
                _state.value = UpdateUiState.Available(info)
            } else if (!silent) {
                _state.value = UpdateUiState.UpToDate(currentVersionName, currentVersionCode)
            }
        }.onFailure { err ->
            if (!silent) {
                _state.value = UpdateUiState.Error("检查更新失败: ${err.localizedMessage ?: "网络异常"}")
            }
        }
    }

    /**
     * Downloads the APK from Pgyer's signed downloadURL into app cache with live progress updates.
     */
    suspend fun downloadApk(info: PgyerUpdateInfo) {
        if (info.downloadUrl.isBlank()) {
            _state.value = UpdateUiState.Error("蒲公英未返回有效直链，请使用浏览器打开安装页下载。")
            return
        }
        _state.value = UpdateUiState.Downloading(info, 0L, info.fileSizeBytes)
        withContext(Dispatchers.IO) {
            runCatching {
                val updatesDir = File(appContext.cacheDir, "updates").apply {
                    if (!exists()) mkdirs()
                    // Clean up stale apks
                    listFiles()?.forEach { it.delete() }
                }
                val targetFile = File(updatesDir, "MediaPlus_${info.versionName}_${info.versionCode}.apk")
                val request = Request.Builder()
                    .url(info.downloadUrl)
                    .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                    .build()

                HttpClient.client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("下载失败 (HTTP ${response.code})，若链接已过期请重新检查更新")
                    }
                    val body = response.body
                    val total = body.contentLength().takeIf { it > 0L } ?: info.fileSizeBytes
                    var downloaded = 0L
                    var lastEmit = 0L

                    body.byteStream().use { input ->
                        targetFile.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L || downloaded == total) {
                                    lastEmit = now
                                    _state.update {
                                        UpdateUiState.Downloading(info, downloaded, total)
                                    }
                                }
                            }
                        }
                    }
                }
                targetFile
            }.onSuccess { apkFile ->
                _state.value = UpdateUiState.ReadyToInstall(info, apkFile)
            }.onFailure { err ->
                _state.value = UpdateUiState.Error(
                    "APK 下载失败: ${err.localizedMessage ?: "网络中断"}。也可点击使用浏览器打开蒲公英页面安装。"
                )
            }
        }
    }

    fun canInstallPackages(): Boolean = appContext.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val candidates = listOf(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri()
            ),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:${context.packageName}".toUri()
            ),
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching { context.startActivity(intent) }.isSuccess
            if (launched) return
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!canInstallPackages()) {
            openInstallPermissionSettings(context)
            return false
        }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse { false }
    }

    fun dismiss() {
        _state.value = UpdateUiState.Idle
    }

    private fun JsonElement?.asStr(): String = (this as? JsonPrimitive)?.contentOrNull ?: ""
    private fun JsonElement?.asIntOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull
    private fun JsonElement?.asLongOrZero(): Long =
        (this as? JsonPrimitive)?.longOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L

    private fun JsonElement?.asBoolOrFalse(): Boolean =
        (this as? JsonPrimitive)?.booleanOrNull
            ?: ((this as? JsonPrimitive)?.contentOrNull.equals("true", true) || (this as? JsonPrimitive)?.contentOrNull == "1")
}
