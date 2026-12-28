package com.engcamera.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import com.engcamera.backend.UploadTask
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 账号页内的同步相关设置：原「同步」标签已移除，统一由顶栏「同步」按钮一键同步 */
@Composable
internal fun SyncSections(s: WorkspaceState, vm: WorkspaceViewModel) {
    val tasks = s.uploadTasks
    val pending = tasks.count { it.status == "pending" || it.status == "failed" }
    val done = tasks.count { it.status == "done" }
    var code by remember { mutableStateOf("") }
    SectionCard(
        "拍照上传规则",
        "团队模式下拍照自动使用该团队水印并直接上传；个人模式由下方开关控制",
    ) {
        Text(
            "当前团队：${if (s.currentTeamId > 0) "#${s.currentTeamId}（拍照直传）" else "个人模式"}",
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.setSyncEnabled(!s.syncEnabled) }) {
                Text(if (s.syncEnabled) "个人拍照同步：已开启" else "个人拍照同步：已关闭")
            }
        }
    }
    SectionCard("防伪码验真", "输入照片水印上的 16 位防伪码，向后台核验 HMAC 与上报记录") {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("防伪码") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { vm.queryAntifake(code) }) { Text("查询验真") }
        if (s.antifakeResult.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(s.antifakeResult, style = MaterialTheme.typography.bodySmall)
        }
    }
    SectionCard(
        "素材同步",
        "拍摄后离线缓存的图片可一键续传至后台；后台按文件 MD5 去重，不会重复入库",
    ) {
        Text(
            "待同步 $pending 项 · 已同步 $done 项",
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.processUploads() }) { Text("立即同步") }
            TextButton(onClick = { vm.retryUploads() }) { Text("重试失败") }
            TextButton(onClick = { vm.refreshUploads() }) { Text("刷新") }
        }
    }
    tasks.forEach { t -> UploadTaskRow(t) }
}

@Composable
private fun UploadTaskRow(t: UploadTask) {
    SectionCard(
        title = File(t.wmPath).name.ifBlank { "上传任务" },
        subtitle = buildList {
            t.address.takeIf { it.isNotBlank() }?.let { add(it) }
            t.source.takeIf { it.isNotBlank() }?.let { add("来源 $it") }
            add("尝试 ${t.attempts} 次")
            runCatching {
                SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(t.createdAt))
            }.getOrNull()?.let { add(it) }
        }.joinToString(" · "),
        trailing = {
            val label = when (t.status) {
                "done" -> "已完成"
                "failed" -> "失败"
                "uploading" -> "上传中"
                else -> "待同步"
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = when (t.status) {
                    "done" -> MaterialTheme.colorScheme.primary
                    "failed" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
    ) {
        Text(
            "团队 ${t.teamId} · 项目 ${t.projectId} · 类型 ${t.mediaType}" +
                if (t.originPath.isNotBlank()) " · 含原图" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (t.waterInfo.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                t.waterInfo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
