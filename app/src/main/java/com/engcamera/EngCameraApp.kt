package com.engcamera

import android.app.Application
import com.engcamera.data.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class EngCameraApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // ApiClient 必须先于 AppContainer 初始化：UploadQueue 迁移旧队列需要读取账号键
        com.engcamera.backend.ApiClient.init(this)
        container = AppContainer(this)
        com.sy.camera.CameraApp.setContext(this)
        // 默认全部显示经纬度（仅控制水印文字；照片 EXIF GPS 始终写入）
        com.engcamera.legacy.LegacyWatermarkBridge.ensureCoordsDefaultOn()
        // 品牌 logo 默认图标预热（渲染器是纯函数、拿不到 Context，必须提前光栅化）
        com.engcamera.util.BrandLogo.init(this)
        // 右下角品牌角标的导入图片存储（同上：渲染器拿不到 Context）
        com.engcamera.util.BrandBadgeImage.init(this)
        // 图片水印的导入图片存储（v0.6.63：同上契约，渲染器无 Context）
        com.engcamera.util.WatermarkImageStore.init(this)
        // 巡逻模板时间字体 Bahnschrift 预热（同上：渲染器拿不到 Context）
        com.engcamera.watermark.WatermarkRenderer.ensureFonts(this)
        // 登录态自检 + 离线快照/队列自动续传（网络恢复回调驱动，401/402 由 ApiClient 统一清登录态）
        com.engcamera.backend.OfflineSyncCoordinator.start(this, CoroutineScope(Dispatchers.IO))
    }
}
