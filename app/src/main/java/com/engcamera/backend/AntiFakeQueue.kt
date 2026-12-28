package com.engcamera.backend

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 防伪票据离线队列。
 *
 * 未登录/断网拍照时先落盘保存防伪码，等登录且有网络后自动上报
 * `/api/v1/antifake/report`，保证不登录拍摄的照片也能在后台验真。
 */
class AntiFakeQueue(private val context: Context) {
    private val queueFile get() = File(context.filesDir, "antifake_queue.json")
    private val mutex = Mutex()

    suspend fun pendingCount(): Int = mutex.withLock { readLocked().length() }

    suspend fun enqueue(body: JSONObject) = mutex.withLock {
        val code = body.optString("code", "")
        if (code.isBlank()) return@withLock
        val list = readLocked()
        for (i in 0 until list.length()) {
            if (list.optJSONObject(i)?.optString("code") == code) return@withLock
        }
        list.put(body)
        writeLocked(list)
    }

    suspend fun remove(code: String) = mutex.withLock {
        if (code.isBlank()) return@withLock
        val list = readLocked()
        val remain = JSONArray()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            if (o.optString("code") != code) remain.put(o)
        }
        writeLocked(remain)
    }

    /** 登录后逐条上报；网络失败保留，票据过期(401/402)时保留剩余待重新登录后续传 */
    suspend fun process(repo: BackendRepository): Int = withContext(Dispatchers.IO) {
        if (!ApiClient.isLoggedIn()) return@withContext 0
        val list = mutex.withLock { readLocked() }
        if (list.length() == 0) return@withContext 0
        val remain = JSONArray()
        var success = 0
        var stoppedByAuth = false
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val result = runCatching { repo.antifakeReport(item).getOrThrow() }
            if (result.isSuccess) {
                success++
            } else {
                remain.put(item)
                if (!ApiClient.isLoggedIn()) {
                    stoppedByAuth = true
                    for (j in i + 1 until list.length()) list.optJSONObject(j)?.let { remain.put(it) }
                    break
                }
            }
        }
        if (success > 0 || stoppedByAuth) mutex.withLock { writeLocked(remain) }
        success
    }

    private fun readLocked(): JSONArray = runCatching {
        if (!queueFile.isFile) JSONArray()
        else JSONArray(queueFile.readText())
    }.getOrDefault(JSONArray())

    private fun writeLocked(list: JSONArray) {
        runCatching {
            queueFile.writeText(list.toString())
        }
    }
}
