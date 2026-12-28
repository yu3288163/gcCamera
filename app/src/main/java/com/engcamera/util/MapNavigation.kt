package com.engcamera.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.sy.camera.utils.CoordTransform
import java.util.Locale

/**
 * 导航到拍照位置（对齐老项目 ImageViewerActivity.onNavClicked）：
 * 优先已装高德/百度/腾讯 App → 标准 geo: → 高德网页兜底 → 复制链接。
 * 后台素材坐标为 WGS-84，调起国内地图前按坐标系转换，避免位置偏移。
 */
object MapNavigation {

    fun open(context: Context, latStr: String?, lngStr: String?, address: String?) {
        val wgsLat = latStr?.trim()?.toDoubleOrNull() ?: 0.0
        val wgsLng = lngStr?.trim()?.toDoubleOrNull() ?: 0.0
        if (wgsLat == 0.0 && wgsLng == 0.0) {
            Toast.makeText(context, "该素材没有拍照坐标", Toast.LENGTH_SHORT).show()
            return
        }
        val name = if (!address.isNullOrBlank()) address else "拍照位置 $wgsLat,$wgsLng"
        val gcj = CoordTransform.wgs84ToGcj02(wgsLat, wgsLng)
        val bd = CoordTransform.wgs84ToBd09(wgsLat, wgsLng)
        if (tryStart(context, amapUri(gcj[0], gcj[1], name))) return
        if (tryStart(context, baiduUri(bd[0], bd[1], name))) return
        if (tryStart(context, qqmapUri(gcj[0], gcj[1], name))) return
        if (tryStart(context, geoUri(gcj[0], gcj[1], name))) return

        val web = amapWebUri(gcj[1], gcj[0], name) // 网页端经度在前
        val chooser = Intent.createChooser(
            Intent(Intent.ACTION_VIEW, Uri.parse(web)),
            "选择地图或浏览器打开导航",
        )
        runCatching { context.startActivity(chooser) }.onFailure {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("导航链接", web))
            Toast.makeText(context, "已复制导航链接，请粘贴到浏览器打开", Toast.LENGTH_LONG).show()
        }
    }

    private fun tryStart(context: Context, intent: Intent?): Boolean {
        if (intent == null) return false
        return runCatching {
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else false
        }.getOrDefault(false)
    }

    private fun amapUri(lat: Double, lng: Double, name: String): Intent {
        val uri = String.format(
            Locale.US,
            "androidamap://route?sourceApplication=webapp&dev=0&t=0&dlat=%.6f&dlon=%.6f&dname=%s",
            lat, lng, Uri.encode(name),
        )
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri))
    }

    private fun baiduUri(lat: Double, lng: Double, name: String): Intent {
        val uri = String.format(
            Locale.US,
            "baidumap://map/direction?origin=latlng:0,0|name:当前位置&destination=latlng:%.6f,%.6f|name:%s&mode=driving&coord_type=bd09ll",
            lat, lng, Uri.encode(name),
        )
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri))
    }

    private fun qqmapUri(lat: Double, lng: Double, name: String): Intent {
        val uri = String.format(
            Locale.US,
            "qqmap://map/routeplan?type=drive&from=当前位置&fromcoord=0,0&to=%s&tocoord=%.6f,%.6f&coord_type=gcj02",
            Uri.encode(name), lat, lng,
        )
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri))
    }

    private fun geoUri(lat: Double, lng: Double, name: String): Intent {
        val uri = String.format(Locale.US, "geo:0,0?q=%.6f,%.6f(%s)", lat, lng, Uri.encode(name))
        return Intent(Intent.ACTION_VIEW, Uri.parse(uri))
    }

    private fun amapWebUri(lng: Double, lat: Double, name: String): String = String.format(
        Locale.US,
        "https://uri.amap.com/marker?position=%.6f,%.6f&name=%s&coordinate=gaode&callnative=1&src=sycamera",
        lng, lat, Uri.encode(name),
    )
}
