package com.engcamera.backend

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 后台版本 APK 下载与安装（兼容主/备多个下载地址与相对路径） */
object Updater {
    suspend fun downloadAndInstall(context: Context, version: AppVersionInfo): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val urls = (version.apkUrls + version.apkUrl).map { ApiClient.fixMediaUrl(it) }
                    .filter { it.startsWith("http") }.distinct()
                if (urls.isEmpty()) error("后台未提供有效的 APK 下载地址")
                val dir = File(context.cacheDir, "apk").apply { mkdirs() }
                val apk = File(dir, "engcamera-${version.versionCode}.apk")
                var lastError: Throwable? = null
                for (raw in urls) {
                    try {
                        download(raw, apk)
                        if (apk.length() > 1024) {
                            lastError = null
                            break
                        }
                        error("下载文件为空")
                    } catch (t: Throwable) {
                        lastError = t
                        apk.delete()
                    }
                }
                if (lastError != null) throw lastError
                install(context, apk)
            }
        }

    private fun download(url: String, target: File) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            conn.inputStream.use { input ->
                target.outputStream().use { out -> input.copyTo(out) }
            }
        } finally {
            conn.disconnect()
        }
    }

    fun install(context: Context, apk: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
