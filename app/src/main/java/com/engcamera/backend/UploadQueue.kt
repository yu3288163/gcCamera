package com.engcamera.backend

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * 离线/失败上传队列（与旧版 files/upload_queue.json 格式兼容）。
 * 拍照后先把图片字节缓存到私有目录再入队，断网或退出 App 后可续传；
 * 后台按 file_md5 去重，重传不会产生重复素材。
 */
class UploadQueue(private val context: Context) {
    /** 队列与图片缓存按「账号 + 线路」隔离，换账号不会把旧账号照片传到新账号 */
    private fun accountKey(): String = OfflineCache.accountKey(context).ifBlank { "anon" }
    private val queueFile get() = File(context.filesDir, "upload_queue_${accountKey()}.json")
    private val cacheDir
        get() = File(File(context.filesDir, "upload_cache"), accountKey()).apply { mkdirs() }
    private val mutex = Mutex()
    private val processing = AtomicBoolean(false)
    /** 登录态下队列启动时顺带续传离线防伪票据 */
    var onBeforeProcess: (suspend (BackendRepository) -> Unit)? = null

    init {
        migrateLegacy()
    }

    /** 一次性迁移旧版全局 upload_queue.json 到当前账号槽，原文件保留为 .bak */
    @Synchronized
    private fun migrateLegacy() {
        val key = runCatching { OfflineCache.accountKey(context) }.getOrDefault("")
        if (key.isBlank()) return
        val legacy = File(context.filesDir, "upload_queue.json")
        if (!legacy.isFile) return
        val target = File(context.filesDir, "upload_queue_$key.json")
        if (target.isFile) return
        runCatching {
            val arr = JSONArray(legacy.readText(Charsets.UTF_8))
            val newCache = File(File(context.filesDir, "upload_cache"), key).apply { mkdirs() }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                for (field in arrayOf("wmPath", "originPath")) {
                    val p = o.optString(field, "")
                    if (p.isBlank()) continue
                    val old = File(p)
                    if (!old.isFile) continue
                    val dest = File(newCache, old.name)
                    val moved = runCatching { old.renameTo(dest) }.getOrDefault(false)
                    if (!moved) runCatching { old.copyTo(dest, overwrite = true); old.delete() }
                    o.put(field, dest.absolutePath)
                }
            }
            target.writeText(arr.toString(), Charsets.UTF_8)
            legacy.renameTo(File(context.filesDir, "upload_queue.json.bak"))
        }
    }

    suspend fun all(): List<UploadTask> = mutex.withLock { readLocked() }

    suspend fun pendingCount(): Int = all().count { it.status == "pending" || it.status == "failed" }

    suspend fun enqueue(task: UploadTask): List<UploadTask> = mutex.withLock {
        val list = readLocked().toMutableList()
        list.add(task)
        writeLocked(list)
        list
    }

    suspend fun retryAll(): List<UploadTask> = mutex.withLock {
        val list = readLocked().map { it.copy(status = "pending") }
        writeLocked(list)
        list
    }

    suspend fun clearFinished(): List<UploadTask> = mutex.withLock {
        val list = readLocked().filterNot { it.status == "done" }
        writeLocked(list)
        list
    }

    /** 串行处理队列（单飞防重入）；返回本轮成功上传数 */
    suspend fun process(repo: BackendRepository): Int = withContext(Dispatchers.IO) {
        if (!ApiClient.isLoggedIn() || accountKey() == "anon") return@withContext 0
        if (!processing.compareAndSet(false, true)) return@withContext 0
        try {
            runCatching { onBeforeProcess?.invoke(repo) }
            processLocked(repo)
        } finally {
            processing.set(false)
        }
    }

    private suspend fun processLocked(repo: BackendRepository): Int {
        var success = 0
        var list = all().toMutableList()
        for (i in list.indices) {
            val task = list[i]
            if (task.status == "done" || task.status == "uploading") continue
            val wm = File(task.wmPath)
            if (!wm.isFile) {
                list[i] = task.copy(status = "failed", attempts = task.attempts + 1)
                continue
            }
            list[i] = task.copy(status = "uploading")
            save(list)
            val fields = buildMap {
                put("team_id", task.teamId.toString())
                put("project_id", task.projectId.toString())
                put("media_type", task.mediaType.toString())
                put("water_info", task.waterInfo)
                put("address", task.address)
                put("lng", task.lng)
                put("lat", task.lat)
                put("weather", task.weather)
                if (task.source.isNotBlank()) put("source", task.source)
            }
            val origin = File(task.originPath).takeIf { it.isFile }
            val result = runCatching {
                repo.uploadMedia(
                    fileName = "WM_${System.currentTimeMillis()}.jpg",
                    bytes = wm.readBytes(),
                    fields = fields,
                    originFileName = origin?.name,
                    originBytes = origin?.readBytes(),
                ).getOrThrow()
            }
            if (result.isSuccess) {
                val media = result.getOrThrow()
                wm.delete()
                origin?.delete()
                list[i] = task.copy(status = "done", mediaId = media.id, attempts = task.attempts + 1)
                success++
            } else {
                list[i] = task.copy(status = "failed", attempts = task.attempts + 1)
            }
            save(list)
        }
        if (success > 0) {
            val batches = list.filter { it.source == "safety" && it.safetyBatchId.isNotBlank() }
                .map { it.safetyBatchId }.distinct()
            for (bid in batches) maybeFinishSafetyBatch(repo, bid)
        }
        return success
    }

    /**
     * 安全交底批次全部上传成功后自动调 safety/create（对齐老项目 SafetyBatchManager）：
     * 断网时照片留在队列里，联网续传完毕即自动生成交底单，不丢批次。
     */
    private suspend fun maybeFinishSafetyBatch(repo: BackendRepository, batchId: String) {
        val found = com.engcamera.workspace.SafetyBatchStore.find(context, batchId) ?: return
        val (header, ids) = found
        val matching = all().filter { it.safetyBatchId == batchId && it.id in ids }
        if (matching.isEmpty() || matching.size != ids.size) return
        if (matching.any { it.status != "done" || it.mediaId <= 0 }) return
        val photos = matching.map {
            JSONObject().put("media_id", it.mediaId).put("sub_type", it.safetySubType)
        }
        val created = runCatching { repo.safetyCreate(header, photos).getOrThrow() }.getOrNull() ?: return
        com.engcamera.workspace.SafetyBatchStore.remove(context, batchId)
        mutex.withLock {
            writeLocked(readLocked().filterNot { it.safetyBatchId == batchId })
        }
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(
                context, "安全交底已提交（编号 $created）", android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    /** 缓存一张待上传图片，返回私有路径 */
    fun cacheBytes(name: String, bytes: ByteArray): String {
        val f = File(cacheDir, "${System.currentTimeMillis()}_${name.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
        f.writeBytes(bytes)
        return f.absolutePath
    }

    /**
     * 缓存待上传 JPEG（对齐老项目 UploadQueue.cacheBitmap 的 95 高画质）：
     * 仅当长边超过 [maxEdge] 才等比缩小，按 [quality] 编码；若仍超过 [maxBytes]
     * 最多降到 90，不再牺牲清晰度（用户反馈下载后模糊，放宽压缩参数）。
     */
    fun cacheBitmap(
        prefix: String,
        bitmap: Bitmap,
        quality: Int = 95,
        maxEdge: Int = 4096,
        maxBytes: Int = 8_000_000,
    ): String? = runCatching {
        val w = bitmap.width
        val h = bitmap.height
        val scale = if (maxOf(w, h) > maxEdge) maxEdge.toFloat() / maxOf(w, h) else 1f
        val out = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (w * scale).roundToInt().coerceAtLeast(1),
                (h * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        } else bitmap
        try {
            val bos = ByteArrayOutputStream()
            var q = quality
            while (true) {
                bos.reset()
                if (!out.compress(Bitmap.CompressFormat.JPEG, q, bos)) return@runCatching null
                if (bos.size() <= maxBytes || q <= 90) break
                q -= 5
            }
            val path = cacheBytes("${prefix}_${System.nanoTime()}.jpg", bos.toByteArray())
            // 上传图片同样始终带 EXIF GPS，不受水印经纬度显示开关影响
            com.engcamera.util.GpsExif.stamp(path)
            path
        } finally {
            if (out !== bitmap) out.recycle()
        }
    }.getOrNull()

    /** 入队并立即尝试上传（团队拍照直传 / 同步开关拍照上传共用） */
    suspend fun enqueueAndProcess(task: UploadTask, repo: BackendRepository): Int {
        enqueue(task)
        return process(repo)
    }

    private suspend fun save(list: List<UploadTask>) = mutex.withLock { writeLocked(list) }

    private fun readLocked(): List<UploadTask> {
        if (!queueFile.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(queueFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map(UploadTask::from)
        }.getOrDefault(emptyList())
    }

    private fun writeLocked(list: List<UploadTask>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        queueFile.writeText(arr.toString(), Charsets.UTF_8)
    }
}
