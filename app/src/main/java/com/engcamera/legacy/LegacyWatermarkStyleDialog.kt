package com.engcamera.legacy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.sy.camera.widget.WatermarkView

/**
 * 原项目「水印外观」设置页（字体大小 / 背景透明度 / 背景尺寸 / 时间显示方式 / 背景色），
 * 按当前模板独立保存到 camera_prefs，与老项目 WatermarkStyleActivity 完全同源。
 */
@Composable
fun LegacyWatermarkStyleDialog(onDismiss: () -> Unit) {
    val init = remember { LegacyWatermarkBridge.currentStyle() }
    var fontPct by remember { mutableFloatStateOf(init.fontScale * 100f) }
    var alpha255 by remember { mutableIntStateOf(init.bgAlpha) }
    var sizePct by remember { mutableFloatStateOf(init.bgSizeScale * 100f) }
    var bgColor by remember { mutableIntStateOf(init.bgColor) }
    var titleColor by remember { mutableIntStateOf(init.titleBgColor) }
    var timeMode by remember { mutableIntStateOf(init.timeMode) }
    var revision by remember { mutableIntStateOf(0) }

    fun commit() {
        LegacyWatermarkBridge.applyStyle(
            fontScale = fontPct / 100f,
            bgAlpha = alpha255,
            bgSizeScale = sizePct / 100f,
            bgColor = bgColor,
            titleBgColor = titleColor,
            timeMode = timeMode,
        )
        revision++
    }

    val previewW = with(LocalDensity.current) { 320.dp.toPx() }.toInt().coerceAtLeast(1)
    val previewH = with(LocalDensity.current) { 200.dp.toPx() }.toInt().coerceAtLeast(1)
    val preview = remember(revision, previewW, previewH) {
        LegacyWatermarkBridge.stylePreview(previewW, previewH)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Column {
                Text("水印外观", fontWeight = FontWeight.Bold)
                Text(
                    "当前模板：${init.templateName}（仅调节本机显示效果，不改团队模板字段）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                // 实时预览
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF8B92A2)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (preview != null) {
                        Image(
                            bitmap = preview.asImageBitmap(),
                            contentDescription = "水印外观预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                Text("字体大小：${fontPct.toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = fontPct, onValueChange = { fontPct = it; commit() }, valueRange = 50f..300f)
                Text(
                    "背景不透明度：约 ${(alpha255 * 100f / 255f).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(value = alpha255.toFloat(), onValueChange = { alpha255 = it.toInt(); commit() }, valueRange = 0f..255f)
                if (alpha255 < WatermarkView.LOW_ALPHA_THRESHOLD) {
                    Text(
                        "低于 10% 不透明度时，卡片自动切换为白字加粗浮字样式",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text("背景尺寸：${sizePct.toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = sizePct, onValueChange = { sizePct = it; commit() }, valueRange = 50f..300f)

                if (init.template != WatermarkView.TPL_SAFETY) {
                    Spacer(Modifier.height(6.dp))
                    Text("时间显示方式", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("日期+时间", "仅日期", "仅时间").forEachIndexed { idx, label ->
                            FilterChip(
                                selected = timeMode == idx,
                                onClick = { timeMode = idx; commit() },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("卡片背景色", style = MaterialTheme.typography.labelMedium)
                ColorRow(bgColor) { bgColor = it; commit() }
                Spacer(Modifier.height(6.dp))
                Text("标题栏背景色", style = MaterialTheme.typography.labelMedium)
                ColorRow(titleColor) { titleColor = it; commit() }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
        dismissButton = {
            TextButton(onClick = {
                LegacyWatermarkBridge.resetStyle()
                val s = LegacyWatermarkBridge.currentStyle()
                fontPct = s.fontScale * 100f
                alpha255 = s.bgAlpha
                sizePct = s.bgSizeScale * 100f
                bgColor = s.bgColor
                titleColor = s.titleBgColor
                timeMode = s.timeMode
                revision++
            }) { Text("恢复默认") }
        },
    )
}

@Composable
private fun ColorRow(current: Int, onPick: (Int) -> Unit) {
    val colors = listOf(
        -1 to "默认",
        0xFFFFFF to "白色",
        0x1E40AF to "深蓝",
        0x0F766E to "墨绿",
        0xB45309 to "棕色",
        0x1F2937 to "深灰",
        0xDC2626 to "红色",
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        colors.forEach { (c, label) ->
            FilterChip(
                selected = (current < 0 && c < 0) || (current >= 0 && c >= 0 && current == c),
                onClick = { onPick(c) },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (c < 0) Color(0xFF2563EB) else Color((0xFF000000L or c.toLong()).toInt())),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                },
            )
        }
    }
}
