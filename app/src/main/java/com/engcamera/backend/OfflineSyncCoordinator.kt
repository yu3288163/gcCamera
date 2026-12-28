package com.engcamera.backend

import android.app.Application
import com.engcamera.EngCameraApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 网络恢复自动续传协调器。
 *
 * 网络链路恢复 ≠ 后台可达（例如连上无外网的 Wi-Fi），因此：
 * 1. 先 auth/userInfo 确认 token 仍有效（401/402 由 ApiClient 统一清登录态与快照）；
 * 2. 续传离线防伪票据与图片队列（含安全交底批次自动收尾）；
 * 3. 广播刷新事件，让相机页/工作台静默更新团队与字典缓存；
 * 4. 仍有待传任务时按 15s / 60s / 300s 退避重试，避免高频空转。
 */
object OfflineSyncCoordinator {
    private val _refreshEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val refreshEvents: SharedFlow<Unit> = _refreshEvents

    private val BACKOFF_MS = longArrayOf(0L, 15_000L, 60_000L, 300_000L)
    @Volatile private var syncing = false
    @Volatile private var lastAttemptAt = 0L

    private fun container(app: Application) = (app as? EngCameraApp)?.container

    fun start(app: Application, scope: CoroutineScope) {
        scope.launch {
            ApiClient.networkEvents.collect { ev ->
                if (ev is NetworkEvent.Online) schedule(app, scope, 0)
            }
        }
        if (ApiClient.isLoggedIn() && ApiClient.isOnline) schedule(app, scope, 0)
    }

    private fun schedule(app: Application, scope: CoroutineScope, attempt: Int) {
        if (attempt > 0 && attempt >= BACKOFF_MS.size) return
        val delayMs = BACKOFF_MS[attempt]
        if (delayMs == 0L && !ApiClient.isOnline) return
        if (delayMs == 0L && System.currentTimeMillis() - lastAttemptAt < 3_000L) return
        scope.launch(Dispatchers.IO) {
            if (delayMs > 0L) delay(delayMs)
            val pendingBefore = runCatching {
                container(app)?.uploadQueue?.pendingCount() ?: 0
            }.getOrDefault(0)
            val ok = syncOnce(app)
            if (ok && ApiClient.isLoggedIn() && ApiClient.isOnline &&
                runCatching { container(app)?.uploadQueue?.pendingCount() ?: 0 }.getOrDefault(0) > 0
            ) {
                schedule(app, scope, attempt + 1)
            } else if (!ok && ApiClient.isLoggedIn() && ApiClient.isOnline && pendingBefore > 0) {
                schedule(app, scope, (attempt + 1).coerceAtMost(BACKOFF_MS.size - 1))
            }
        }
    }

    /** 执行一次完整续传；返回是否至少完成了 token 校验 */
    suspend fun syncOnce(app: Application): Boolean = withContext(Dispatchers.IO) {
        if (!ApiClient.isLoggedIn() || !ApiClient.isOnline || syncing) return@withContext false
        syncing = true
        lastAttemptAt = System.currentTimeMillis()
        try {
            val container = (app as? EngCameraApp)?.container ?: return@withContext false
            val user = runCatching { container.backend.userInfo().getOrThrow() }.getOrNull()
                ?: return@withContext false
            OfflineCache.saveProfile(app, user)
            runCatching { container.antiFakeQueue.process(container.backend) }
            runCatching { container.uploadQueue.process(container.backend) }
            _refreshEvents.tryEmit(Unit)
            true
        } finally {
            syncing = false
        }
    }
}
