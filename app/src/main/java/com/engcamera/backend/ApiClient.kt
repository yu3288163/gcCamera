package com.engcamera.backend

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 后台统一响应：{"code":200,"msg":"success","data":...,"count":...}
 * 注意旧后台的 data 既可能是 JSONObject，也可能是 JSONArray（team/my、media/list、
 * team/members、safety/my、safety/options、project/list 等列表接口均直接返回数组），
 * 必须分别保存，否则所有数组型接口都会被解析成空列表。
 */
data class ApiResponse(
    val code: Int,
    val msg: String,
    val data: JSONObject? = null,
    val dataArray: JSONArray? = null,
    val count: Int? = null,
    /** 安全交底等接口用 total 而不是 count */
    val total: Int? = null,
) {
    val totalCount: Int get() = count ?: total ?: 0
}

/** 会话失效事件（401 过期 / 402 被挤下线） */
sealed class SessionEvent {
    data class Expired(val msg: String) : SessionEvent()
    data class Kicked(val msg: String) : SessionEvent()
}

/** 网络状态变化事件（离线 → 在线时触发自动续传） */
sealed class NetworkEvent {
    object Online : NetworkEvent()
    object Offline : NetworkEvent()
}

/** 当前无网络链路：快速失败，避免每个离线请求都等 15s 连接超时 */
class OfflineException(message: String = "当前无网络连接") : Exception(message)

/**
 * 旧版后台 HTTP 客户端（api/v1 系列接口）。
 * 与旧项目 ApiClient 保持完全一致：Authorization 头直接放 token，业务 code=200 为成功，
 * 401/402 清理本地登录态并广播事件，由 UI 强制回到登录页。
 */
object ApiClient {
    /** 内置线路：下标 0 为出厂默认，登录页可切换 */
    val BUILTIN_BASE_URLS = arrayOf(
        "http://1668868.xyz:8086",
        "https://testxhcj.lsxxy6.de5.net",
        "http://10.186.186.125:8086",
    )
    val BUILTIN_LABELS = arrayOf("主线路", "备用", "组网")
    /** 历史内网地址：老版本升级后自动迁移到新默认线路，避免旧机残留内网地址 */
    private val LEGACY_INTRANET_URLS = setOf("http://10.196.196.125:8086")

    private val _sessionEvents = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 4)
    val sessionEvents: SharedFlow<SessionEvent> = _sessionEvents

    private val _networkEvents = MutableSharedFlow<NetworkEvent>(extraBufferCapacity = 4)
    val networkEvents: SharedFlow<NetworkEvent> = _networkEvents

    @Volatile
    private var appContext: Context? = null

    /**
     * 后台是否真实可达 —— 唯一离线判定依据。
     * 不再使用系统 NET_CAPABILITY_INTERNET 判断：内网/专网/无外网校验的线路同样能连后台，
     * 而连着 Wi-Fi 却访问不了后台也不算在线。只有连续探测/请求传输失败才置 false。
     */
    @Volatile
    var isOnline: Boolean = true
        private set

    private const val TRANSPORT_FAIL_THRESHOLD = 2
    private val failStreak = AtomicInteger(0)
    private val probeBusy = AtomicBoolean(false)
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var probeJob: Job? = null

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        registerNetworkWatcher(app)
        startBackendProbe()
    }

    fun context(): Context = ctx()

    private fun ctx(): Context =
        appContext ?: error("ApiClient.init(context) must be called in Application.onCreate")

    /** 仅用于确认「系统已完全无任何网络链路」，不作为在线依据 */
    private fun hasLink(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            cm.activeNetwork != null
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }.getOrDefault(false)

    /** 系统网络变化只作为「立即重探后台」的触发信号，不直接改在线状态 */
    private fun registerNetworkWatcher(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = triggerProbe()
            override fun onLost(network: Network) {
                if (!hasLink(context)) {
                    failStreak.set(TRANSPORT_FAIL_THRESHOLD)
                    updateOnline(false)
                } else {
                    triggerProbe()
                }
            }
            override fun onUnavailable() = triggerProbe()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = triggerProbe()
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
            } else {
                @Suppress("DEPRECATION")
                cm.registerNetworkCallback(
                    NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build(),
                    callback,
                )
            }
        }
    }

    /** 周期性真实探测后台可达性；在线 20s 一次，失联 8s 一次以便尽快自愈 */
    private fun startBackendProbe() {
        probeJob?.cancel()
        probeJob = probeScope.launch {
            while (isActive) {
                probeOnce()
                delay(if (isOnline) 20_000L else 8_000L)
            }
        }
    }

    private fun triggerProbe() {
        probeScope.launch { probeOnce() }
    }

    /** 主动探测当前线路；绕过 isOnline 快速失败门，失联后靠它恢复 */
    private suspend fun probeOnce() {
        if (!probeBusy.compareAndSet(false, true)) return
        try {
            val api = if (isLoggedIn()) "auth/userInfo" else "version/check?version_code=107"
            val conn = open("GET", api, null)
            conn.connectTimeout = 4_000
            conn.readTimeout = 5_000
            try {
                parse(conn)
                onTransportSuccess()
            } finally {
                conn.disconnect()
            }
        } catch (e: ApiBizException) {
            // 拿到了后台业务响应（包括 401/402），说明后台本身可达
            onTransportSuccess()
        } catch (e: IOException) {
            onTransportFailure()
        } catch (e: Exception) {
            // 非传输异常（如响应体格式异常）：后台已有 HTTP 响应，仍算可达
            onTransportSuccess()
        } finally {
            probeBusy.set(false)
        }
    }

    private fun onTransportSuccess() {
        failStreak.set(0)
        updateOnline(true)
    }

    private fun onTransportFailure() {
        if (failStreak.incrementAndGet() >= TRANSPORT_FAIL_THRESHOLD) updateOnline(false)
    }

    private fun updateOnline(next: Boolean) {
        if (isOnline == next) return
        isOnline = next
        _networkEvents.tryEmit(if (next) NetworkEvent.Online else NetworkEvent.Offline)
    }

    fun token(): String = LegacyPrefs.getString(ctx(), "token")

    fun isLoggedIn(): Boolean = token().isNotBlank()

    fun normalizeBaseUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        var s = url.trim()
        while (s.endsWith("/")) s = s.dropLast(1)
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            val lower = s.lowercase(Locale.US)
            val ipOrLocal = lower.startsWith("localhost") ||
                Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?.*").matches(lower)
            s = (if (ipOrLocal) "http://" else "https://") + s
        }
        return s
    }

    fun getBaseUrl(): String {
        val saved = normalizeBaseUrl(LegacyPrefs.getString(ctx(), "server_url"))
        if (saved.isBlank()) return BUILTIN_BASE_URLS[0]
        if (saved in LEGACY_INTRANET_URLS) {
            setBaseUrl(BUILTIN_BASE_URLS[0])
            return BUILTIN_BASE_URLS[0]
        }
        return saved
    }

    fun setBaseUrl(url: String) {
        LegacyPrefs.putString(ctx(), "server_url", normalizeBaseUrl(url))
        failStreak.set(0)
        triggerProbe()
    }

    fun findBuiltinIndex(url: String): Int {
        val normalized = normalizeBaseUrl(url)
        return BUILTIN_BASE_URLS.indexOfFirst { it == normalized }
    }

    /** 线路脱密显示：内置线路显示「主线路 / 备用」，自定义线路只显示打码域名 */
    fun displayServerLabel(url: String): String {
        val idx = findBuiltinIndex(url)
        if (idx >= 0) return BUILTIN_LABELS[idx]
        val normalized = normalizeBaseUrl(url)
        if (normalized.isBlank()) return BUILTIN_LABELS[0]
        val host = runCatching { URL(normalized).host }.getOrDefault("")
        if (host.isBlank()) return "自定义线路"
        if (Regex("^\\d+(\\.\\d+){3}$").matches(host)) {
            val p = host.split(".")
            return "自定义 · ${p[0]}.${p[1]}.*.*"
        }
        val parts = host.split(".")
        val head = parts.firstOrNull().orEmpty().take(2).ifBlank { "x" }
        val tail = parts.lastOrNull().orEmpty()
        return "自定义 · $head***.$tail"
    }

    /** 把后台返回的相对 media_url 重写为当前选中域名的绝对地址 */
    fun fixMediaUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        if (url.startsWith("http")) {
            val hostEnd = url.indexOf('/', url.indexOf("://") + 3)
            if (hostEnd > 0) return getBaseUrl() + url.substring(hostEnd)
            return url
        }
        return getBaseUrl() + if (url.startsWith("/")) url else "/$url"
    }

    suspend fun get(api: String): Result<ApiResponse> = execute("GET", api, null, null)

    suspend fun post(api: String, params: JSONObject): Result<ApiResponse> =
        execute("POST", api, "application/json; charset=utf-8", params.toString().toByteArray(StandardCharsets.UTF_8))

    suspend fun upload(
        api: String,
        fields: Map<String, String> = emptyMap(),
        fileName: String,
        fileBytes: ByteArray,
        originFileName: String? = null,
        originBytes: ByteArray? = null,
    ): Result<ApiResponse> = withContext(Dispatchers.IO) {
        if (!isOnline) return@withContext Result.failure(OfflineException())
        val result = runCatching {
            val boundary = "----engcamera" + UUID.randomUUID().toString().replace("-", "")
            val body = buildMultipart(boundary, fields, fileName, fileBytes, originFileName, originBytes)
            val conn = open("POST", api, "multipart/form-data; boundary=$boundary")
            try {
                conn.doOutput = true
                conn.outputStream.use { it.write(body) }
                parse(conn)
            } finally {
                conn.disconnect()
            }
        }
        trackTransport(result)
    }

    private suspend fun execute(
        method: String,
        api: String,
        contentType: String?,
        body: ByteArray?,
    ): Result<ApiResponse> = withContext(Dispatchers.IO) {
        if (!isOnline) return@withContext Result.failure(OfflineException())
        val result = runCatching {
            val conn = open(method, api, contentType)
            try {
                if (body != null) {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body) }
                }
                parse(conn)
            } finally {
                conn.disconnect()
            }
        }
        trackTransport(result)
    }

    /** 业务失败（ApiBizException）说明后台有响应；仅传输层异常计入失联 */
    private fun <T> trackTransport(result: Result<T>): Result<T> {
        val err = result.exceptionOrNull()
        when {
            result.isSuccess -> onTransportSuccess()
            err is IOException -> onTransportFailure()
            err is ApiBizException -> onTransportSuccess()
        }
        return result
    }

    private fun open(method: String, api: String, contentType: String?): HttpURLConnection {
        val url = getBaseUrl() + "/api/v1/" + api
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        if (contentType != null) conn.setRequestProperty("Content-Type", contentType)
        val tok = token()
        if (tok.isNotBlank()) conn.setRequestProperty("Authorization", tok)
        return conn
    }

    private fun parse(conn: HttpURLConnection): ApiResponse {
        val code = conn.responseCode
        val stream: InputStream = (if (code == 200) conn.inputStream else conn.errorStream)
            ?: error("服务器无响应")
        val text = stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        val json = JSONObject(text)
        val bizCode = json.optInt("code")
        if (bizCode == 200) {
            val raw = json.opt("data")
            return ApiResponse(
                code = bizCode,
                msg = json.optString("msg", "success"),
                data = raw as? JSONObject,
                dataArray = raw as? JSONArray,
                count = if (json.has("count")) json.optInt("count") else null,
                total = if (json.has("total")) json.optInt("total") else null,
            )
        }
        val msg = json.optString("msg", "请求失败")
        if (bizCode == 401 || bizCode == 402) {
            // 先按当前账号清离线快照，再清 token（清 token 后 accountKey 会变空）
            OfflineCache.clearAccount(ctx())
            LegacyPrefs.remove(ctx(), "token")
            LegacyPrefs.remove(ctx(), "cur_team_id")
            LegacyPrefs.remove(ctx(), "backend_teams_cache")
            runCatching { com.engcamera.legacy.LegacyWatermarkBridge.clearTeamContext() }
            val event = if (bizCode == 402) SessionEvent.Kicked(msg) else SessionEvent.Expired(msg)
            _sessionEvents.tryEmit(event)
        }
        throw ApiBizException(bizCode, msg)
    }

    private fun buildMultipart(
        boundary: String,
        fields: Map<String, String>,
        fileName: String,
        fileBytes: ByteArray,
        originFileName: String?,
        originBytes: ByteArray?,
    ): ByteArray = java.io.ByteArrayOutputStream().use { out ->
        fun part(name: String, value: String) {
            out.write("--$boundary\r\n".toByteArray(StandardCharsets.UTF_8))
            out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
            out.write(value.toByteArray(StandardCharsets.UTF_8))
            out.write("\r\n".toByteArray(StandardCharsets.UTF_8))
        }
        fun filePart(name: String, nameOnDisk: String, mime: String, bytes: ByteArray) {
            out.write("--$boundary\r\n".toByteArray(StandardCharsets.UTF_8))
            out.write(
                ("Content-Disposition: form-data; name=\"$name\"; filename=\"$nameOnDisk\"\r\n" +
                    "Content-Type: $mime\r\n\r\n").toByteArray(StandardCharsets.UTF_8),
            )
            out.write(bytes)
            out.write("\r\n".toByteArray(StandardCharsets.UTF_8))
        }
        fields.forEach { (k, v) -> part(k, v) }
        val lower = fileName.lowercase(Locale.US)
        val mime = when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".3gp") || lower.endsWith(".webm") ->
                "video/mp4"
            else -> "image/jpeg"
        }
        filePart("file", fileName, mime, fileBytes)
        if (originBytes != null && originBytes.isNotEmpty() && !originFileName.isNullOrBlank()) {
            filePart("file_origin", originFileName, "image/jpeg", originBytes)
        }
        out.write("--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8))
        out.toByteArray()
    }
}

class ApiBizException(val bizCode: Int, message: String) : Exception(message)
