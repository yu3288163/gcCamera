package com.engcamera.update

import android.content.Context
import com.engcamera.backend.ApiClient
import com.engcamera.backend.AppVersionInfo
import com.engcamera.backend.BackendRepository
import com.engcamera.backend.LegacyPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 远程最新版本信息（保留 version/url 字段兼容既有更新提示） */
data class UpdateInfo(
    val version: String,
    val url: String,
    val versionCode: Int = 0,
    val apkUrls: List<String> = emptyList(),
    val releaseNote: String = "",
    val isForce: Boolean = false,
) {
    companion object {
        fun from(info: AppVersionInfo) = UpdateInfo(
            version = info.versionName.ifBlank { "v${info.versionCode}" },
            url = info.apkUrl,
            versionCode = info.versionCode,
            apkUrls = info.apkUrls,
            releaseNote = info.releaseNote,
            isForce = info.isForce,
        )
    }
}

/**
 * 版本更新检查：走后台 /api/v1/version/check?version_code=xxx（取代 GitHub Release）。
 * 每天最多联网核对一次，结果缓存在旧版 SharedPreferences——同一天再次启动直接用缓存；
 * 联网失败不写入"已检查"标记，下次启动自动重试。
 */
object UpdateChecker {
    private const val DAY_KEY = "update_last_check_day"
    private const val VERSION_KEY = "update_latest_version"
    private const val URL_KEY = "update_latest_url"
    private const val CODE_KEY = "update_latest_code"
    private const val NOTE_KEY = "update_latest_note"
    private const val FORCE_KEY = "update_latest_force"
    private const val URLS_KEY = "update_latest_urls"

    private fun currentCode(context: Context): Int = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionCode
    }.getOrDefault(0)

    fun cached(context: Context): UpdateInfo? {
        val code = LegacyPrefs.getInt(context, CODE_KEY)
        if (code <= currentCode(context)) return null
        return UpdateInfo(
            version = LegacyPrefs.getString(context, VERSION_KEY),
            url = LegacyPrefs.getString(context, URL_KEY),
            versionCode = code,
            apkUrls = LegacyPrefs.getString(context, URLS_KEY).split("\n").filter { it.isNotBlank() },
            releaseNote = LegacyPrefs.getString(context, NOTE_KEY),
            isForce = LegacyPrefs.getBoolean(context, FORCE_KEY),
        )
    }

    suspend fun checkIfNeeded(context: Context, currentVersion: String): UpdateInfo? {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (LegacyPrefs.getString(context, DAY_KEY) == today) return cached(context)

        val latest = withContext(Dispatchers.IO) {
            ApiClient.init(context)
            BackendRepository(context).checkVersion().getOrNull()
        } ?: return cached(context)

        LegacyPrefs.putString(context, DAY_KEY, today)
        if (latest != null && latest.versionCode > currentCode(context)) {
            LegacyPrefs.putString(context, VERSION_KEY, latest.versionName)
            LegacyPrefs.putString(context, URL_KEY, latest.apkUrl)
            LegacyPrefs.putInt(context, CODE_KEY, latest.versionCode)
            LegacyPrefs.putString(context, NOTE_KEY, latest.releaseNote)
            LegacyPrefs.putBoolean(context, FORCE_KEY, latest.isForce)
            LegacyPrefs.putString(context, URLS_KEY, latest.apkUrls.joinToString("\n"))
            return UpdateInfo.from(latest)
        }
        LegacyPrefs.remove(context, CODE_KEY)
        return null
    }

    fun isNewer(latest: String, current: String): Boolean {
        val a = numbers(latest)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size, 1)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun numbers(v: String): List<Long> =
        Regex("\\d+").findAll(v).mapNotNull { it.value.toLongOrNull() }.toList()
}
