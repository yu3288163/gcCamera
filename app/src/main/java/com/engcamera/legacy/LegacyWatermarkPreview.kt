package com.engcamera.legacy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.engcamera.data.DynamicValues
import com.sy.camera.widget.WatermarkView

/**
 * 相机取景层使用老项目 WatermarkView 实时预览水印。
 * 点击水印卡片由 WatermarkView.hitWatermark 判定后 performClick()，
 * 打开 engCamera 水印编辑器（带预览模板库与字段开关）；卡片拖动、空白对焦、
 * 双指捏合缩放通过 CameraGestureSink 转发到 engCamera 相机控制。
 */
@Composable
fun LegacyWatermarkPreview(
    dynamic: DynamicValues,
    modifier: Modifier = Modifier,
    onFieldEdit: () -> Unit = {},
    onWatermarkDown: () -> Unit = {},
    onFocus: (Float, Float) -> Unit = { _, _ -> },
    onPinchZoom: (Float) -> Unit = {},
) {
    val fieldEdit by rememberUpdatedState(onFieldEdit)
    val watermarkDown by rememberUpdatedState(onWatermarkDown)
    val focus by rememberUpdatedState(onFocus)
    val pinch by rememberUpdatedState(onPinchZoom)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WatermarkView(ctx).apply {
                isClickable = true
                isFocusable = false
                setOnClickListener { fieldEdit() }
                setCameraGestureSink(object : WatermarkView.CameraGestureSink {
                    override fun onPinchZoom(factor: Float) = pinch(factor)
                    override fun onTapFocus(x: Float, y: Float) = focus(x, y)
                })
                LegacyWatermarkBridge.register(this)
            }
        },
        update = {
            // 地址/经纬度/天气由 CameraViewModel 每秒从定位源统一同步（传原始地址），
            // 这里只保证预览秒针刷新，避免重复调用 setAddress 造成「·」累积。
            LegacyWatermarkBridge.refreshTime()
        },
    )
    DisposableEffect(Unit) {
        onDispose { LegacyWatermarkBridge.register(null) }
    }
}
