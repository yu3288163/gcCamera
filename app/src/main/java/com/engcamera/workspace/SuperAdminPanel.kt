package com.engcamera.workspace

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.backend.SuperUser

/**
 * 手机端超管授权中心（1:1 对齐老项目 SuperAdminActivity）。
 * 仅 is_super_admin=1 的用户可进入与操作：用户启用/禁用、防伪查询授权、
 * 安全交底授权、数据看板授权、设为/取消超管（二次确认）、修改昵称。
 */
@Composable
fun SuperAdminPanel(s: WorkspaceState, vm: WorkspaceViewModel) {
    if (s.user?.isSuperAdmin != true) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("无权限：仅超管可进入", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    var keyword by remember { mutableStateOf(s.superKeyword) }
    var confirmSuper by remember { mutableStateOf<Pair<SuperUser, Boolean>?>(null) }
    var renameTarget by remember { mutableStateOf<SuperUser?>(null) }
    var renameInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.loadSuperUsers(s.superKeyword) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                label = { Text("搜索手机号 / 昵称") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { vm.loadSuperUsers(keyword) }) {
                Icon(Icons.Default.Search, contentDescription = "搜索")
            }
            IconButton(onClick = { vm.loadSuperUsers(keyword) }) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }
        Text(
            "共 ${s.superUsersTotal} 位用户 · 授权变更实时同步后台",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (s.superBusy) {
            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
        if (s.superUsers.isEmpty() && !s.superBusy) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无用户数据", style = MaterialTheme.typography.bodyMedium)
            }
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(s.superUsers, key = { it.id }) { u ->
                SuperUserCard(
                    user = u,
                    isMe = u.id == (s.user?.userId ?: 0),
                    onQuery = { vm.superSetQuery(u.id, if (it) 1 else 0) },
                    onSafety = { vm.superSetSafetyDisclosure(u.id, if (it) 1 else 0) },
                    onDashboard = { vm.superSetDashboard(u.id, if (it) 1 else 0) },
                    onSuper = { confirmSuper = u to it },
                    onStatus = { vm.superSetStatus(u.id, if (u.status == 1) 0 else 1) },
                    onRename = { renameTarget = u; renameInput = u.nickname },
                )
            }
        }
    }

    confirmSuper?.let { (u, willSet) ->
        val target = u.nickname.ifBlank { "用户#${u.id}" }
        AlertDialog(
            onDismissRequest = { confirmSuper = null },
            title = { Text("确认操作") },
            text = {
                Text("确定要将「$target」${if (willSet) "设为" else "取消"}超管吗？\n此操作将变更其最高管理权限，请谨慎操作。")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.superSetSuper(u.id, if (willSet) 1 else 0)
                    confirmSuper = null
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { confirmSuper = null }) { Text("取消") }
            },
        )
    }

    renameTarget?.let { u ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("修改昵称") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("新昵称（1-20字）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = renameInput.trim()
                    if (name.isNotBlank() && name.length <= 20) {
                        vm.superRename(u.id, name)
                        renameTarget = null
                    } else {
                        vm.toast("昵称需为 1-20 个字符")
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SuperUserCard(
    user: SuperUser,
    isMe: Boolean,
    onQuery: (Boolean) -> Unit,
    onSafety: (Boolean) -> Unit,
    onDashboard: (Boolean) -> Unit,
    onSuper: (Boolean) -> Unit,
    onStatus: () -> Unit,
    onRename: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (user.nickname.ifBlank { user.phone }.take(1)).uppercase(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            user.nickname.ifBlank { "未命名" } + if (isMe) "（我）" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.size(6.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (user.status == 1) ColorGreen else ColorGray)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                if (user.status == 1) "正常" else "禁用",
                                style = MaterialTheme.typography.labelSmall,
                                color = androidx.compose.ui.graphics.Color.White,
                            )
                        }
                        if (user.isSuperAdmin) {
                            Spacer(Modifier.size(4.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ColorBlue)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    "超管",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = androidx.compose.ui.graphics.Color.White,
                                )
                            }
                        }
                    }
                    Text(
                        listOfNotNull(user.phone.ifBlank { null }, user.createTime.ifBlank { null }.takeIf { it != "-" })
                            .joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow("防伪查询授权", user.canQueryAntifake, onQuery)
            SwitchRow("安全交底授权", user.canSafetyDisclosure, onSafety)
            SwitchRow("数据看板授权", user.canViewDashboard, onDashboard)
            SwitchRow("设为超管", user.isSuperAdmin, onSuper)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onStatus,
                    enabled = !isMe,
                    modifier = Modifier.weight(1f),
                ) { Text(if (user.status == 1) "禁用" else "启用") }
                TextButton(onClick = onRename, modifier = Modifier.weight(1f)) { Text("修改昵称") }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private val ColorGreen = androidx.compose.ui.graphics.Color(0xFF10B981)
private val ColorGray = androidx.compose.ui.graphics.Color(0xFF64748B)
private val ColorBlue = androidx.compose.ui.graphics.Color(0xFF3D7EEC)
