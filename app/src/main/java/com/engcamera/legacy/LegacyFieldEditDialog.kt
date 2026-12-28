package com.engcamera.legacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * 现场项目字段填写弹窗（对齐老项目 CameraActivity.showFieldEditDialog + AutoComplete 交互）：
 * - 地点 / 备注 / 当前水印的自定义项目字段逐条填写；
 * - 所有从后台获取的字段统一用可搜索下拉补全控件：点开即出候选、输入即后台模糊搜索、
 *   支持自定义输入、带一键删除/清空按钮；
 * - 站点 / 段落按当前「项目名称」级联；
 * - 必填项来自后台 project_field/list 的 required 标记，与拍照拦截共用同一集合。
 */
@Composable
fun LegacyFieldEditDialog(
    onDismiss: () -> Unit,
    onOpenEditor: () -> Unit,
) {
    val snap = remember { LegacyWatermarkBridge.snapshotForEdit() }
    val project by LegacyWatermarkBridge.projectContext.collectAsState()
    var address by remember { mutableStateOf(snap.address) }
    var remark by remember { mutableStateOf(snap.remark) }
    var fields by remember {
        mutableStateOf(snap.customFields.map { row ->
            listOf(row.getOrElse(0) { "" }, row.getOrElse(1) { "" }, row.getOrElse(2) { "" })
        })
    }
    var tip by remember { mutableStateOf<String?>(null) }

    // 当前项目名称：优先取弹窗内实时填写值，站点/段落按此级联
    val currentProjectName = fields.firstOrNull { it[0] == "项目名称" }
        ?.getOrElse(1) { "" }.orEmpty().ifBlank { project.projectName }

    fun setFieldValue(index: Int, value: String) {
        val row = fields[index]
        fields = fields.toMutableList().also { list ->
            list[index] = listOf(row[0], value, row.getOrElse(2) { "" })
        }
    }

    fun save() {
        val missing = project.requiredFields.firstOrNull { req ->
            fields.none { it[0] == req && it[1].trim().isNotEmpty() }
        }
        LegacyWatermarkBridge.saveFieldEdit(address, remark, fields)
        tip = if (missing != null) "已保存，但必填项「$missing」尚未填写，拍照前需补齐" else "已保存现场字段"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Column {
                Text("现场项目字段", fontWeight = FontWeight.Bold)
                Text(
                    if (project.projectName.isNotBlank()) "当前项目：${project.projectName}" else "当前为个人模式（无后台必填项）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (project.requiredFields.isNotEmpty()) {
                    Text(
                        "必填项：${project.requiredFields.joinToString("、")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFFB4AB),
                    )
                }
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("地点 / 备注", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("地点（可手动修改）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        if (address.isNotEmpty()) {
                            IconButton(onClick = { address = "" }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "删除地点",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                )
                if (snap.template == com.sy.camera.widget.WatermarkView.TPL_TIME ||
                    snap.template == com.sy.camera.widget.WatermarkView.TPL_DATE
                ) {
                    OutlinedTextField(
                        value = remark,
                        onValueChange = { remark = it },
                        label = { Text("备注（会显示在水印上）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (remark.isNotEmpty()) {
                                IconButton(onClick = { remark = "" }, modifier = Modifier.size(28.dp)) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "删除备注",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                    )
                }
                if (fields.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("项目字段（可搜索获取或自定义填写）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    fields.forEachIndexed { index, row ->
                        val label = row[0]
                        val required = label in project.requiredFields
                        val isSite = label.contains("站点") || label.contains("段落")
                        val hint = if (isSite) "按项目联动，可搜索选择" else "可搜索选择，也可手动填写"
                        BackendSuggestField(
                            value = row[1],
                            onValueChange = { setFieldValue(index, it) },
                            label = (if (required) "* " else "") + label,
                            hint = hint,
                            required = required,
                            loadOptions = { kw ->
                                LegacyWatermarkBridge.fieldOptions(
                                    label = label,
                                    keyword = kw,
                                    projectName = currentProjectName,
                                )
                            },
                            onSelectionCommitted = { chosen ->
                                // 项目名称变化时清空下游站点/段落，避免选了新项目还留着旧站点
                                if (label == "项目名称" && chosen != row[1]) {
                                    fields = fields.mapIndexed { i, r ->
                                        if (r[0].contains("站点") || r[0].contains("段落")) {
                                            listOf(r[0], "", r.getOrElse(2) { "" })
                                        } else r
                                    }
                                }
                            },
                        )
                    }
                }
                if (tip != null) {
                    Text(
                        tip!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }) { Text("保存") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onOpenEditor() }) { Text("更多模板") }
                TextButton(onClick = onDismiss) { Text("完成") }
            }
        },
    )
}
