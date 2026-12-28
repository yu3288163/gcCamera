package com.engcamera.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.backend.CloudTemplate

@Composable
fun TemplatePanel(s: WorkspaceState, vm: WorkspaceViewModel) {
    if (!s.loggedIn) return NotLoggedIn()
    var showPublic by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var config by remember { mutableStateOf("") }
    var applyPublic by remember { mutableStateOf(false) }
    var presetInfo by remember { mutableStateOf("") }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            SectionCard("云端模板", "我的模板与公共模板同步自后台") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !showPublic,
                        onClick = { showPublic = false },
                        label = { Text("我的模板 ${s.myTemplates.size}") },
                    )
                    FilterChip(
                        selected = showPublic,
                        onClick = { showPublic = true },
                        label = { Text("公共模板 ${s.publicTemplates.size}") },
                    )
                    TextButton(onClick = { vm.loadTemplates() }) { Text("同步") }
                }
                Spacer(Modifier.height(8.dp))
                val list = if (showPublic) s.publicTemplates else s.myTemplates
                if (list.isEmpty()) {
                    Text("暂无模板", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    list.forEach { t: CloudTemplate ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.templateName, fontWeight = FontWeight.Medium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(t.category.ifBlank { null }, "ID ${t.id}").joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!showPublic) {
                                TextButton(onClick = { vm.applyPublicTemplate(t.id) }) { Text("申请公开") }
                                TextButton(onClick = { vm.deleteTemplate(t.id) }) { Text("删除") }
                            }
                        }
                    }
                }
            }
        }
        item {
            SectionCard("新建云端模板", "模板配置为 JSON 字符串，可粘贴已有模板配置") {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("模板名称") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = config, onValueChange = { config = it },
                    label = { Text("模板配置 JSON") }, minLines = 3, maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = applyPublic,
                        onClick = { applyPublic = !applyPublic },
                        label = { Text("申请公开") },
                    )
                    Button(
                        onClick = { vm.createTemplate(name.trim(), config.trim(), applyPublic); name = ""; config = "" },
                        enabled = name.isNotBlank() && config.isNotBlank(),
                    ) { Text("上传保存") }
                }
            }
        }
        item {
            SectionCard("水印外观与预置模板", "从后台同步水印样式与预置模板目录") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.loadWatermarkStyle() }) { Text("读取水印外观") }
                    TextButton(onClick = {
                        vm.launch {
                            vm.backendPresetInfo { info -> presetInfo = info }
                        }
                    }) { Text("同步预置模板") }
                }
                if (presetInfo.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(presetInfo, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
