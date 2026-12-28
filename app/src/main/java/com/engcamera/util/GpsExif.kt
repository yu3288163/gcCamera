package com.engcamera.util

import android.content.Context
import android.net.Uri
import androidx.exifinterface.media.ExifInterface

/**
 * 照片 EXIF GPS 写入：与水印「显示经纬度」开关完全独立。
 *
 * 无论用户是否在水印上显示经纬度，拍照保存的本地照片与上传缓存的 JPEG 都写入当前定位坐标；
 * 关掉开关只是隐藏水印上的经纬度文字，不改变图片自带的 GPS 数据。
 */
object GpsExif {
    @Volatile
    private var provider: (() -> Pair<Double, Double>?)? = null

    fun setProvider(p: (() -> Pair<Double, Double>?)?) {
        provider = p
    }

    fun current(): Pair<Double, Double>? = runCatching {
        provider?.invoke()
    }.getOrNull()?.takeIf { (lat, lng) ->
        lat.isFinite() && lng.isFinite() &&
            lat in -90.0..90.0 && lng in -180.0..180.0 &&
            !(lat == 0.0 && lng == 0.0)
    }

    /** 给 MediaStore / SAF 的 Uri 写入 EXIF GPS（不重压缩像素，画质无损） */
    fun stamp(context: Context, uri: Uri) {
        val point = current() ?: return
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { fd ->
                val exif = ExifInterface(fd.fileDescriptor)
                apply(exif, point)
                exif.saveAttributes()
            }
        }
    }

    /** 给私有目录缓存文件写入 EXIF GPS（上传用） */
    fun stamp(filePath: String) {
        val point = current() ?: return
        runCatching {
            val exif = ExifInterface(filePath)
            apply(exif, point)
            exif.saveAttributes()
        }
    }

    private fun apply(exif: ExifInterface, p: Pair<Double, Double>) {
        val (lat, lng) = p
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, toDms(lat))
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, if (lat >= 0) "N" else "S")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, toDms(lng))
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, if (lng >= 0) "E" else "W")
    }

    /** 十进制度 → EXIF 有理数度/分/秒（如 "26/1,34/1,12345/1000"） */
    private fun toDms(value: Double): String {
        val abs = kotlin.math.abs(value)
        val deg = abs.toInt()
        val minFloat = (abs - deg) * 60.0
        val min = minFloat.toInt()
        val secThousandths = ((minFloat - min) * 60.0 * 1000.0).toLong()
        return "$deg/1,$min/1,$secThousandths/1000"
    }
}
