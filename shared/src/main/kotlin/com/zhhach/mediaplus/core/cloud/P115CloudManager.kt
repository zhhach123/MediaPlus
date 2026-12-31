package com.zhhach.mediaplus.core.cloud

import com.zhhach.mediaplus.core.network.HttpClient
import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.feature.movie.model.MagnetUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class P115QrApp(val appId: String, val label: String) {
    ALIPAY_MINI("alipaymini", "支付宝"),
    WECHAT_MINI("wechatmini", "微信"),
    TV("tv", "TV 端"),
    ANDROID("qandroid", "115 App"),
    WEB("web", "网页端")
}

data class P115QrSession(
    val uid: String,
    val time: Long,
    val sign: String,
    val appId: String,
    val pngBytes: ByteArray
)

sealed interface P115QrPollResult {
    data object Waiting : P115QrPollResult
    data object Scanned : P115QrPollResult
    data class Confirmed(val account: P115AccountState) : P115QrPollResult
    data object Expired : P115QrPollResult
    data object Cancelled : P115QrPollResult
    data class Error(val message: String) : P115QrPollResult
}

data class P115AccountState(
    val isLoggedIn: Boolean = false,
    val userId: String = "",
    val userName: String = "",
    val spaceRemain: String = "",
    val targetFolder: String = DEFAULT_TARGET_FOLDER
) {
    companion object {
        const val DEFAULT_TARGET_FOLDER = "/MediaPlus"
    }
}

data class P115DirItem(
    val cid: String,
    val name: String
)

data class P115OfflineTask(
    val infoHash: String,
    val name: String,
    val sizeBytes: Long,
    val percentDone: Float,
    val status: Int,
    val addTime: Long
) {
    val statusLabel: String
        get() = when {
            status == 2 || percentDone >= 100f -> "秒存完成"
            status == 1 -> "离线中 ${percentDone.toInt()}%"
            status == -1 -> "离线失败"
            else -> "排队中"
        }
}

data class P115SubmitResult(
    val success: Boolean,
    val alreadyExists: Boolean = false,
    val authExpired: Boolean = false,
    val message: String,
    val targetFolder: String = ""
)

class P115AuthExpiredException(message: String) : IOException(message)

/**
 * Native 115 Cloud Drive client ported from Cue's p115 protocol:
 * - QR code login (alipaymini / wechatmini / tv / qandroid / web)
 * - Account verification & quota inspection
 * - Directory browsing & creation
 * - Direct magnet offline ("秒存") submission without external CloudDrive2 middleware
 */
class P115CloudManager(private val prefs: KeyValueStore) {

    companion object {
        const val PREFS_NAME = "p115_cloud_prefs"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_SPACE_REMAIN = "space_remain"
        private const val KEY_TARGET_FOLDER = "target_folder"

        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val REFERER = "https://115.com/"

        private val AUTH_ERROR_CODES = setOf(99, 990001, 990002, 990009)
        private const val SIGN_TTL_MS = 5 * 60 * 1000L
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client by lazy {
        HttpClient.client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var cachedSign: Triple<String, Long, Long>? = null // (sign, serverTime, fetchedAtMs)

    private val _accountState = MutableStateFlow(loadSavedAccountState())
    val accountState: StateFlow<P115AccountState> = _accountState.asStateFlow()

    private fun loadSavedAccountState(): P115AccountState {
        val cookie = prefs.getString(KEY_COOKIE, "").orEmpty().trim()
        val folder = normalizePath(
            prefs.getString(KEY_TARGET_FOLDER, P115AccountState.DEFAULT_TARGET_FOLDER).orEmpty()
        )
        return P115AccountState(
            isLoggedIn = cookie.isNotBlank(),
            userId = prefs.getString(KEY_USER_ID, "").orEmpty(),
            userName = prefs.getString(KEY_USER_NAME, "").orEmpty(),
            spaceRemain = prefs.getString(KEY_SPACE_REMAIN, "").orEmpty(),
            targetFolder = folder
        )
    }

    fun isLoggedIn(): Boolean = _accountState.value.isLoggedIn

    fun getTargetFolder(): String = _accountState.value.targetFolder

    fun setTargetFolder(path: String) {
        val normalized = normalizePath(path)
        prefs.edit { putString(KEY_TARGET_FOLDER, normalized) }
        _accountState.value = _accountState.value.copy(targetFolder = normalized)
    }

    fun logout() {
        cachedSign = null
        prefs.edit {
            remove(KEY_COOKIE)
            remove(KEY_USER_ID)
            remove(KEY_USER_NAME)
            remove(KEY_SPACE_REMAIN)
        }
        _accountState.value = loadSavedAccountState()
    }

    // ==================== QR Login Flow ====================

    suspend fun qrStart(app: P115QrApp = P115QrApp.ALIPAY_MINI): P115QrSession = withContext(Dispatchers.IO) {
        val tokenUrl = "https://qrcodeapi.115.com/api/1.0/${app.appId}/1.0/token"
        val tokenJson = getJson(tokenUrl, includeCookie = false)
        val data = tokenJson["data"] as? JsonObject
            ?: throw IOException("获取 115 二维码令牌失败：${tokenJson["error"].asStr().ifBlank { "响应异常" }}")
        val uid = data["uid"].asStr()
        val time = data["time"].asLong()
        val sign = data["sign"].asStr()
        if (uid.isBlank() || sign.isBlank()) {
            throw IOException("115 二维码令牌缺少必要字段")
        }

        val qrUrl = "https://qrcodeapi.115.com/api/1.0/${app.appId}/1.0/qrcode".toHttpUrl()
            .newBuilder()
            .addQueryParameter("uid", uid)
            .build()
        val req = Request.Builder()
            .url(qrUrl)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .get()
            .build()
        val pngBytes = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("拉取二维码图片失败 (HTTP ${resp.code})")
            resp.body.bytes()
        }
        if (pngBytes.size < 8 || pngBytes[0] != 0x89.toByte() || pngBytes[1] != 0x50.toByte()) {
            throw IOException("115 返回的二维码格式异常")
        }

        P115QrSession(
            uid = uid,
            time = time,
            sign = sign,
            appId = app.appId,
            pngBytes = pngBytes
        )
    }

    suspend fun qrPoll(session: P115QrSession): P115QrPollResult = withContext(Dispatchers.IO) {
        runCatching {
            val statusUrl = "https://qrcodeapi.115.com/get/status/".toHttpUrl()
                .newBuilder()
                .addQueryParameter("uid", session.uid)
                .addQueryParameter("time", session.time.toString())
                .addQueryParameter("sign", session.sign)
                .addQueryParameter("_", System.currentTimeMillis().toString())
                .build()
                .toString()

            val root = getJson(statusUrl, includeCookie = false)
            val data = root["data"] as? JsonObject
            val code = data?.get("status").asInt(default = -999)
            val stateFlag = root["state"].asInt(default = 1)

            when {
                code == 0 -> P115QrPollResult.Waiting
                code == 1 -> P115QrPollResult.Scanned
                code == 2 -> {
                    val account = exchangeQrLogin(session)
                    P115QrPollResult.Confirmed(account)
                }
                code == -1 || stateFlag == 0 -> P115QrPollResult.Expired
                code == -2 -> P115QrPollResult.Cancelled
                else -> P115QrPollResult.Waiting
            }
        }.getOrElse { err ->
            P115QrPollResult.Error(err.localizedMessage ?: "轮询二维码状态失败")
        }
    }

    private suspend fun exchangeQrLogin(session: P115QrSession): P115AccountState {
        val url = "https://passportapi.115.com/app/1.0/${session.appId}/1.0/login/qrcode"
        val body = FormBody.Builder()
            .add("account", session.uid)
            .add("app", session.appId)
            .build()
        val root = postFormJson(url, body, includeCookie = false)
        val data = root["data"] as? JsonObject
            ?: throw IOException("确认登录失败：${root["error"].asStr().ifBlank { "未返回凭证" }}")
        val cookieObj = data["cookie"] as? JsonObject
            ?: throw IOException("登录响应中缺少 Cookie")
        val cookieStr = cookieObj.entries
            .mapNotNull { (k, v) ->
                val value = v.asStr().trim()
                if (k.isNotBlank() && value.isNotBlank()) "$k=$value" else null
            }
            .joinToString("; ")
        if (cookieStr.isBlank()) {
            throw IOException("获取到的 115 Cookie 为空")
        }

        val userId = data["user_id"].asStr().ifBlank { extractUidFromCookie(cookieStr) }
        val userName = data["user_name"].asStr()
        saveCredentials(cookie = cookieStr, userId = userId, userName = userName, spaceRemain = "")

        // Enrich with quota & latest nickname
        return runCatching { refreshAccountInfo() }.getOrDefault(_accountState.value)
    }

    suspend fun loginWithCookie(rawCookie: String): P115AccountState = withContext(Dispatchers.IO) {
        val cleaned = rawCookie.trim().replace("\n", " ").replace("\r", "")
        if (!cleaned.contains("UID=", ignoreCase = true) || !cleaned.contains("CID=", ignoreCase = true)) {
            throw IllegalArgumentException("Cookie 需至少包含 UID、CID、SEID 字段")
        }
        val previous = loadSavedAccountState()
        val oldCookie = prefs.getString(KEY_COOKIE, "").orEmpty()
        saveCredentials(cookie = cleaned, userId = extractUidFromCookie(cleaned), userName = "", spaceRemain = "")
        try {
            refreshAccountInfo()
        } catch (err: Throwable) {
            // Rollback on invalid cookie
            if (oldCookie.isNotBlank()) {
                saveCredentials(oldCookie, previous.userId, previous.userName, previous.spaceRemain)
            } else {
                logout()
            }
            throw err
        }
    }

    // ==================== Account & Quota ====================

    suspend fun refreshAccountInfo(): P115AccountState = withContext(Dispatchers.IO) {
        ensureLoggedIn()
        val root = getJson("https://my.115.com/?ct=ajax&ac=nav", includeCookie = true)
        val state = root["state"].asBoolOrNull()
        val errNo = root["errNo"].asInt(0).takeIf { it != 0 } ?: root["errno"].asInt(0)
        if (state == false || errNo in AUTH_ERROR_CODES) {
            logout()
            throw P115AuthExpiredException("115 登录已过期，请重新扫码绑定")
        }
        val data = root["data"] as? JsonObject ?: throw IOException("读取 115 账号信息失败")
        val userName = data["user_name"].asStr().ifBlank { _accountState.value.userName }
        val userId = data["user_id"].asStr()
            .ifBlank { extractUidFromCookie(currentCookie()) }
            .ifBlank { _accountState.value.userId }
        val spaceRemain = (data["space_info"] as? JsonObject)
            ?.let { it["all_remain"] as? JsonObject }
            ?.get("size_format").asStr()

        saveCredentials(
            cookie = currentCookie(),
            userId = userId,
            userName = userName,
            spaceRemain = spaceRemain
        )
        _accountState.value
    }

    // ==================== Directory Operations ====================

    suspend fun listDirs(cid: String = "0"): List<P115DirItem> = withContext(Dispatchers.IO) {
        ensureLoggedIn()
        val url = "https://webapi.115.com/files".toHttpUrl()
            .newBuilder()
            .addQueryParameter("aid", "1")
            .addQueryParameter("cid", cid.ifBlank { "0" })
            .addQueryParameter("o", "user_ptime")
            .addQueryParameter("asc", "0")
            .addQueryParameter("offset", "0")
            .addQueryParameter("show_dir", "1")
            .addQueryParameter("limit", "300")
            .addQueryParameter("snap", "0")
            .addQueryParameter("natsort", "1")
            .addQueryParameter("record_open_time", "0")
            .addQueryParameter("format", "json")
            .build()
            .toString()

        val root = getJson(url, includeCookie = true)
        checkAuthError(root)
        val arr = root["data"] as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            // Directories have cid and no fid
            val hasFid = obj["fid"].asStr().isNotBlank()
            val dirCid = obj["cid"].asStr()
            val name = obj["n"].asStr().trim()
            if (!hasFid && dirCid.isNotBlank() && name.isNotBlank()) {
                P115DirItem(cid = dirCid, name = name)
            } else null
        }
    }

    suspend fun createDir(parentCid: String, name: String): String = withContext(Dispatchers.IO) {
        ensureLoggedIn()
        val trimmed = name.trim()
        if (trimmed.isBlank()) throw IllegalArgumentException("文件夹名不能为空")
        val form = FormBody.Builder()
            .add("pid", parentCid.ifBlank { "0" })
            .add("cname", trimmed)
            .build()
        val root = postFormJson("https://webapi.115.com/files/add", form, includeCookie = true)
        checkAuthError(root)
        val cid = root["cid"].asStr().ifBlank {
            (root["data"] as? JsonObject)?.get("cid").asStr()
        }
        if (cid.isNotBlank()) return@withContext cid
        // If already exists, look it up in parent directory
        val existing = listDirs(parentCid).firstOrNull { it.name == trimmed }
        existing?.cid ?: throw IOException(root["error"].asStr().ifBlank { "创建文件夹失败" })
    }

    suspend fun ensureFolderPath(path: String): String = withContext(Dispatchers.IO) {
        val parts = normalizePath(path).split("/").filter { it.isNotBlank() }
        var cid = "0"
        for (part in parts) {
            val dirs = listDirs(cid)
            val matched = dirs.firstOrNull { it.name == part }
            cid = matched?.cid ?: createDir(cid, part)
        }
        cid
    }

    // ==================== Offline Magnet Submission (秒存) ====================

    suspend fun submitMagnet(
        magnetUri: String,
        targetPath: String = getTargetFolder()
    ): P115SubmitResult = withContext(Dispatchers.IO) {
        if (!isLoggedIn()) {
            return@withContext P115SubmitResult(
                success = false,
                authExpired = true,
                message = "请先扫码绑定 115 网盘账号"
            )
        }
        try {
            val normalizedFolder = normalizePath(targetPath)
            val canonicalMagnet = canonicalizeMagnet(magnetUri)
            if (canonicalMagnet.isBlank()) {
                return@withContext P115SubmitResult(
                    success = false,
                    message = "磁力链接格式无效"
                )
            }

            val wpCid = ensureFolderPath(normalizedFolder)
            val (sign, serverTime) = getOfflineSign()
            val uid = resolveUid()

            val form = FormBody.Builder()
                .add("url", canonicalMagnet)
                .add("wp_path_id", wpCid)
                .add("uid", uid)
                .add("sign", sign)
                .add("time", serverTime.toString())
                .build()

            val root = postFormJson(
                "https://115.com/web/lixian/?ct=lixian&ac=add_task_url",
                form,
                includeCookie = true
            )
            checkAuthError(root)

            val state = root["state"].asBoolOrNull() == true
            val errCode = root["errcode"].asInt(0).takeIf { it != 0 } ?: root["errno"].asInt(0)
            val errMsg = root["error_msg"].asStr().ifBlank { root["error"].asStr() }

            when {
                state -> P115SubmitResult(
                    success = true,
                    alreadyExists = false,
                    message = "已提交 115 离线秒存 → $normalizedFolder",
                    targetFolder = normalizedFolder
                )
                errCode == 10008 -> P115SubmitResult(
                    success = true,
                    alreadyExists = true,
                    message = "该资源已在 115 离线任务中（$normalizedFolder）",
                    targetFolder = normalizedFolder
                )
                else -> P115SubmitResult(
                    success = false,
                    message = errMsg.ifBlank { "115 离线提交失败 (err=$errCode)" },
                    targetFolder = normalizedFolder
                )
            }
        } catch (authErr: P115AuthExpiredException) {
            P115SubmitResult(
                success = false,
                authExpired = true,
                message = authErr.message ?: "115 登录已过期，请重新扫码"
            )
        } catch (err: Throwable) {
            P115SubmitResult(
                success = false,
                message = "115 秒存失败：${err.localizedMessage ?: "网络异常"}"
            )
        }
    }

    suspend fun listOfflineTasks(page: Int = 1): List<P115OfflineTask> = withContext(Dispatchers.IO) {
        ensureLoggedIn()
        val (sign, serverTime) = getOfflineSign()
        val uid = resolveUid()
        val form = FormBody.Builder()
            .add("page", page.coerceAtLeast(1).toString())
            .add("uid", uid)
            .add("sign", sign)
            .add("time", serverTime.toString())
            .build()
        val root = postFormJson(
            "https://115.com/web/lixian/?ct=lixian&ac=task_lists",
            form,
            includeCookie = true
        )
        checkAuthError(root)
        val tasks = root["tasks"] as? JsonArray ?: return@withContext emptyList()
        tasks.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"].asStr().trim()
            if (name.isBlank()) return@mapNotNull null
            P115OfflineTask(
                infoHash = obj["info_hash"].asStr(),
                name = name,
                sizeBytes = obj["size"].asLong(),
                percentDone = obj["percentDone"].asFloat(),
                status = obj["status"].asInt(),
                addTime = obj["add_time"].asLong()
            )
        }
    }

    // ==================== Internal Helpers ====================

    private fun getOfflineSign(): Pair<String, Long> {
        val cached = cachedSign
        val now = System.currentTimeMillis()
        if (cached != null && (now - cached.third) < SIGN_TTL_MS) {
            return cached.first to cached.second
        }
        val url = "https://115.com/?ct=offline&ac=space&_=$now"
        val root = getJson(url, includeCookie = true)
        checkAuthError(root)
        val sign = root["sign"].asStr()
        val serverTime = root["time"].asLong()
        if (sign.isBlank() || serverTime <= 0L) {
            throw IOException("获取 115 离线签名失败，请检查账号状态")
        }
        cachedSign = Triple(sign, serverTime, now)
        return sign to serverTime
    }

    private fun resolveUid(): String {
        return _accountState.value.userId
            .ifBlank { extractUidFromCookie(currentCookie()) }
    }

    private fun extractUidFromCookie(cookie: String): String {
        val m = Regex("""(?:^|;\s*)UID=([^_;\s]+)""").find(cookie)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun canonicalizeMagnet(raw: String): String {
        val trimmed = raw.trim()
        val hash = MagnetUtils.extractInfoHash(trimmed)
        if (hash.isNotBlank()) {
            return "magnet:?xt=urn:btih:$hash"
        }
        return if (trimmed.startsWith("magnet:?", ignoreCase = true) ||
            trimmed.startsWith("ed2k://", ignoreCase = true)
        ) trimmed else ""
    }

    private fun normalizePath(raw: String): String {
        val cleaned = raw.trim().replace("\\", "/")
        val parts = cleaned.split("/").filter { it.isNotBlank() }
        return if (parts.isEmpty()) "/" else "/" + parts.joinToString("/")
    }

    private fun currentCookie(): String = prefs.getString(KEY_COOKIE, "").orEmpty().trim()

    private fun ensureLoggedIn() {
        if (currentCookie().isBlank()) {
            throw P115AuthExpiredException("未绑定 115 网盘账号")
        }
    }

    private fun saveCredentials(
        cookie: String,
        userId: String,
        userName: String,
        spaceRemain: String
    ) {
        cachedSign = null
        prefs.edit {
            putString(KEY_COOKIE, cookie)
            putString(KEY_USER_ID, userId)
            putString(KEY_USER_NAME, userName)
            putString(KEY_SPACE_REMAIN, spaceRemain)
        }
        _accountState.value = loadSavedAccountState()
    }

    private fun checkAuthError(root: JsonObject) {
        val errCode = root["errcode"].asInt(0)
            .takeIf { it != 0 } ?: root["errno"].asInt(0)
            .takeIf { it != 0 } ?: root["errNo"].asInt(0)
        if (errCode in AUTH_ERROR_CODES) {
            logout()
            throw P115AuthExpiredException("115 登录凭证已失效，请重新扫码")
        }
    }

    private fun getJson(url: String, includeCookie: Boolean): JsonObject {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .header("Accept", "application/json, text/plain, */*")
            .get()
        if (includeCookie) {
            reqBuilder.header("Cookie", currentCookie())
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful) {
                throw IOException("115 接口返回 HTTP ${resp.code}")
            }
            return parseJsonObject(body)
        }
    }

    private fun postFormJson(url: String, formBody: FormBody, includeCookie: Boolean): JsonObject {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .header("Accept", "application/json, text/plain, */*")
            .post(formBody)
        if (includeCookie) {
            reqBuilder.header("Cookie", currentCookie())
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful) {
                throw IOException("115 接口返回 HTTP ${resp.code}")
            }
            return parseJsonObject(body)
        }
    }

    private fun parseJsonObject(body: String): JsonObject {
        val trimmed = body.trim()
        if (trimmed.isBlank()) throw IOException("115 返回空响应")
        return runCatching { json.parseToJsonElement(trimmed).jsonObject }
            .getOrElse { throw IOException("115 返回非 JSON 内容（可能需要重新登录）") }
    }

    private fun JsonElement?.asStr(): String =
        (this as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonElement?.asInt(default: Int = 0): Int =
        (this as? JsonPrimitive)?.intOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: default

    private fun JsonElement?.asLong(default: Long = 0L): Long =
        (this as? JsonPrimitive)?.longOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: default

    private fun JsonElement?.asFloat(default: Float = 0f): Float =
        (this as? JsonPrimitive)?.floatOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: default

    private fun JsonElement?.asBoolOrNull(): Boolean? =
        (this as? JsonPrimitive)?.booleanOrNull ?: when ((this as? JsonPrimitive)?.contentOrNull?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
}
