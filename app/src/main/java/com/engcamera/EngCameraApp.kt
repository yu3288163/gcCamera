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
        container = AppContainer(this)
        com.sy.camera.CameraApp.setContext(this)
        com.engcamera.backend.ApiClient.init(this)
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
        // 登录态自检：本地残留 token 时后台校验一次；401/402 由 ApiClient 统一清
        // token / cur_team_id / backend_teams_cache，避免「未登录却按团队模式拦截模板」。
        if (com.engcamera.backend.ApiClient.isLoggedIn()) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { com.engcamera.backend.ApiClient.get("auth/userInfo") }
                // 登录态有效时续传未登录拍照保存的离线防伪票据
                runCatching { container.antiFakeQueue.process(container.backend) }
            }
        }
    }
}
