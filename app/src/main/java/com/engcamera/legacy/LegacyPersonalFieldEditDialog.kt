package com.engcamera.legacy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.engcamera.ui.theme.EngBlue

/**
 * 个人拍照模式点击水印卡弹出的「修改水印字段」弹窗（对齐老项目
 * CameraActivity.showFieldEditDialog / showPresetFieldEditDialog）：
 * - 纯本地个人水印：地点 / 备注 / 当前模板的自定义字段；
 * - 不出现团队项目字段、不显示「获取」按钮、不校验后台必填项；
 * - 顶部嵌真实水印卡预览，与相机取景、成片同源；
 * - 预置模板：编辑 F_TEXT 文本槽位 + 增删用户自定义字段行；
 * - 经典模板：逐条编辑当前自定义字段值。
 */
@Composable
fun LegacyPersonalFieldEditDialog(
    onDismiss: () -> Unit,
    onOpenEditor: () -> Unit,
) {
    val snap = remember { LegacyWatermarkBridge.snapshotForEdit() }
    var address by remember { mutableStateOf(snap.address) }
    var remark by remember { mutableStateOf(snap.remark) }
    var fields by remember {
        mutableStateOf(snap.customFields.map { row ->
            listOf(row.getOrElse(0) { "" }, row.getOrElse(1) { "" }, row.getOrElse(2) { "" })
        })
    }
    var slotValues by remember { mutableStateOf(snap.presetSlotValues.toMutableMap()) }
    var extraFields by remember {
        mutableStateOf(snap.extraFields.toMutableList())
    }

    val isPreset = snap.preset != null
    val density = LocalDensity.current
    val previewW = with(density) { 320.dp.toPx() }.toInt().coerceAtLeast(1)
    val previewH = with(density) { 130.dp.toPx() }.toInt().coerceAtLeast(1)
    val preview = remember(previewW, previewH) {
        LegacyWatermarkBridge.stylePreview(previewW, previewH)
    }

    fun save() {
        if (isPreset) {
            LegacyWatermarkBridge.savePresetFieldEdit(
                address = address,
                slotValues = slotValues.filterValues { it.isNotBlank() },
                extraFields = extraFields.filter { it.first.isNotBlank() },
            )
        } else {
            LegacyWatermarkBridge.saveFieldEdit(address, remark, fields)
        }
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 12.dp,
        ) {
            Column {
                // 顶部标题栏 + 模板胶囊 + 关闭
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("修改水印字段", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                "当前模板：${snap.templateName}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // 真实水印卡预览（与相机取景、成片同源）
                if (preview != null) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .height(126.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF8B92A2)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = preview.asImageBitmap(),
                            contentDescription = "当前水印预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SectionLabel("地点 / 备注")
                    SoftField(
                        value = address,
                        onValueChange = { address = it },
                        label = "地点（可手动修改）",
                    )
                    if (!isPreset && (snap.template == com.sy.camera.widget.WatermarkView.TPL_TIME ||
                        snap.template == com.sy.camera.widget.WatermarkView.TPL_DATE)
                    ) {
                        SoftField(
                            value = remark,
                            onValueChange = { remark = it },
                            label = "备注（会显示在水印上）",
                        )
                    }

                    if (isPreset) {
                        if (snap.presetTextSlots.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            SectionLabel("模板文字字段")
                            snap.presetTextSlots.forEach { (slot, field) ->
                                SoftField(
                                    value = slotValues[slot].orEmpty(),
                                    onValueChange = { v ->
                                        slotValues = slotValues.toMutableMap().also { it[slot] = v }
                                    },
                                    label = field.label.ifBlank { "文字" },
                                    placeholder = field.def.ifBlank { "点击填写 ${field.label}" },
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        SectionLabel("自定义字段")
                        extraFields.forEachIndexed { index, (label, value) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SoftField(
                                    value = label,
                                    onValueChange = { v ->
                                        extraFields = extraFields.toMutableList().also { list ->
                                            list[index] = v to value
                                        }
                                    },
                                    label = "字段名",
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                SoftField(
                                    value = value,
                                    onValueChange = { v ->
                                        extraFields = extraFields.toMutableList().also { list ->
                                            list[index] = label to v
                                        }
                                    },
                                    label = "内容",
                                    modifier = Modifier.weight(1.15f),
                                )
                                IconButton(
                                    onClick = {
                                        extraFields = extraFields.toMutableList().also { it.removeAt(index) }
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除字段",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = {
                                extraFields = extraFields.toMutableList().also { it.add("" to "") }
                            },
                        ) { Text("＋ 添加字段") }
                    } else if (fields.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        SectionLabel("自定义字段")
                        fields.forEachIndexed { index, row ->
                            val label = row[0]
                            SoftField(
                                value = row[1],
                                onValueChange = { v ->
                                    fields = fields.toMutableList().also { list ->
                                        list[index] = listOf(label, v, row.getOrElse(2) { "" })
                                    }
                                },
                                label = label.ifBlank { "字段值" },
                                placeholder = "点击填写 $label",
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onOpenEditor() }) { Text("更多模板") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { save() }, shape = RoundedCornerShape(12.dp)) {
                        Text("保存")
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 3.dp, height = 14.dp)
                .clip(CircleShape)
                .background(EngBlue),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SoftField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier.fillMaxWidth(),
    ) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
            placeholder = if (placeholder.isNotBlank()) {
                { Text(placeholder, style = MaterialTheme.typography.bodySmall) }
            } else null,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                cursorColor = MaterialTheme.colorScheme.primary,
                focusedLabelColor = MaterialTheme.colorScheme.primary,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
