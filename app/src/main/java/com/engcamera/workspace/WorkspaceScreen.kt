package com.engcamera.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.engcamera.backend.ApiClient
import com.engcamera.backend.TeamInfo

private enum class WorkspaceTab(val label: String, val icon: ImageVector) {
    ACCOUNT("账号", Icons.Default.Settings),
    TEAM("团队", Icons.Default.FolderShared),
    MEDIA("素材", Icons.Default.CheckCircle),
    SAFETY("安全交底", Icons.AutoMirrored.Filled.Assignment),
    STATION("基站", Icons.Default.LocationOn),
    /** 仅 is_super_admin=1 显示与操作 */
    SUPER("授权", Icons.Default.Settings),
}

/** 工作台入口：按 engCamera 主题重做的后台业务主页，不沿用旧项目 UI。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(onBack: () -> Unit) {
    val vm: WorkspaceViewModel = viewModel()
    val s by vm.state.collectAsState()
    var tab by remember { mutableStateOf(WorkspaceTab.ACCOUNT) }
    var mapStation by remember { mutableStateOf<com.engcamera.backend.BaseStation?>(null) }
    val visibleTabs = remember(s.user?.isSuperAdmin) {
        if (s.user?.isSuperAdmin == true) WorkspaceTab.entries.toList()
        else WorkspaceTab.entries.filter { it != WorkspaceTab.SUPER }
    }

    LaunchedEffect(s.user?.isSuperAdmin) {
        if (s.user?.isSuperAdmin != true && tab == WorkspaceTab.SUPER) tab = WorkspaceTab.ACCOUNT
    }

    LaunchedEffect(s.message) {
        if (s.message.isNotBlank()) {
            kotlinx.coroutines.delay(3200)
            vm.clearMessage()
        }
    }
    LaunchedEffect(tab) {
        if (tab == WorkspaceTab.STATION) vm.loadStations()
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("工作台", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                if (s.loggedIn) {
                                    "${s.user?.displayName ?: ""} · ${ApiClient.displayServerLabel(s.serverUrl)}"
                                } else {
                                    "未登录 · ${ApiClient.displayServerLabel(s.serverUrl)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // 同步按钮紧跟「工作台」标题，随时可见可点
                        if (s.loggedIn) {
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { vm.processUploads() },
                                enabled = !s.busy,
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                            ) {
                                Icon(
                                    Icons.Default.CloudSync,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("同步", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refreshAll() }, enabled = !s.busy) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .imePadding(),
        ) {
            if (s.busy) {
                LinearProgressCompat()
            }
            if (s.message.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        s.message,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            // 账号卡常驻顶部：登录状态与当前团队一目了然
            AccountHeader(s, vm)

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                visibleTabs.forEach { t ->
                    FilterChip(
                        selected = tab == t,
                        onClick = { tab = t },
                        label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = { Icon(t.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Box(Modifier.weight(1f)) {
                when (tab) {
                    WorkspaceTab.ACCOUNT -> AccountPanel(s, vm)
                    WorkspaceTab.TEAM -> TeamPanel(s, vm)
                    WorkspaceTab.MEDIA -> MediaPanel(s, vm)
                    WorkspaceTab.SAFETY -> SafetyPanel(s, vm)
                    WorkspaceTab.STATION -> StationPanel(s, vm, onLocate = { mapStation = it })
                    WorkspaceTab.SUPER -> SuperAdminPanel(s, vm)
                }
            }
        }
    }
    mapStation?.let { st ->
        StationMapScreen(st, onBack = { mapStation = null })
    }
    }
}

@Composable
private fun LinearProgressCompat() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(MaterialTheme.colorScheme.primaryContainer),
    ) {
        CircularProgressIndicator(
            modifier = Modifier
                .size(14.dp)
                .align(Alignment.CenterEnd),
            strokeWidth = 2.dp,
        )
    }
}

@Composable
private fun AccountHeader(s: WorkspaceState, vm: WorkspaceViewModel) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (s.user?.displayName?.take(1) ?: "未"),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.user?.displayName ?: "登录以使用团队与同步",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (s.loggedIn) {
                        val team = s.teams.firstOrNull { it.teamId == s.currentTeamId }?.teamName
                        listOfNotNull(s.user?.phone, team).joinToString(" · ")
                    } else {
                        "支持离线拍照，登录后启用后台同步"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (s.loggedIn) {
                TextButton(onClick = { vm.logout() }) { Text("退出") }
            }
        }
    }
}

@Composable
internal fun SectionCard(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                trailing?.invoke()
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun AccountPanel(s: WorkspaceState, vm: WorkspaceViewModel) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (!s.loggedIn) {
            item { LoginCard(vm) }
        }
        item { ServerCard(s, vm) }
        if (s.loggedIn) {
            item { UpdateCard(s, vm) }
            item { ProfileCard(s, vm) }
            if (s.dashboard != null) {
                item { DashboardCard(s.dashboard!!) }
            }
            item { SyncSections(s, vm) }
        }
    }
}

@Composable
private fun LoginCard(vm: WorkspaceViewModel) {
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var registering by remember { mutableStateOf(false) }
    SectionCard("账号登录", "手机号 + 密码，无短信验证码") {
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it },
            label = { Text("手机号") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { if (registering) vm.register(phone, password) else vm.login(phone, password) },
                enabled = phone.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.weight(1f),
            ) { Text(if (registering) "注册并登录" else "登录") }
            TextButton(onClick = { registering = !registering }) {
                Text(if (registering) "已有账号" else "注册")
            }
        }
    }
}

@Composable
private fun ServerCard(s: WorkspaceState, vm: WorkspaceViewModel) {
    var editing by remember { mutableStateOf(s.serverUrl) }
    var showEditor by remember { mutableStateOf(false) }
    // 地址脱密：默认只显示「主线路 / 备用 / 自定义 · xx***.net」，不裸露完整 URL
    SectionCard("服务器地址", "当前线路：${ApiClient.displayServerLabel(s.serverUrl)} · 切换线路后需重新登录") {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ApiClient.BUILTIN_BASE_URLS.forEachIndexed { i, url ->
                FilterChip(
                    selected = s.serverUrl == url,
                    onClick = { editing = url; vm.setServer(url) },
                    label = { Text(ApiClient.BUILTIN_LABELS[i]) },
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                editing = s.serverUrl
                showEditor = !showEditor
            }) { Text(if (showEditor) "收起" else "修改地址") }
        }
        if (showEditor) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = editing,
                onValueChange = { editing = it },
                label = { Text("自定义后台地址（仅本机保存）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = { vm.setServer(editing); showEditor = false }) { Text("保存自定义地址") }
        }
    }
}

@Composable
private fun UpdateCard(s: WorkspaceState, vm: WorkspaceViewModel) {
    SectionCard(
        "版本更新",
        "后台发布新版本后可直接覆盖安装，无需卸载",
        trailing = { TextButton(onClick = { vm.checkUpdate() }) { Text("检查") } },
    ) {
        val u = s.update
        if (u != null) {
            Text("发现新版本 ${u.version}", fontWeight = FontWeight.SemiBold)
            if (u.releaseNote.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(u.releaseNote, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.applyUpdate() }) { Text("下载并安装") }
        } else {
            Text("当前已是最新版本", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ProfileCard(s: WorkspaceState, vm: WorkspaceViewModel) {
    var nickname by remember { mutableStateOf(s.user?.nickname ?: "") }
    SectionCard("个人资料", "修改昵称将同步到后台团队与安全交底") {
        OutlinedTextField(
            value = nickname,
            onValueChange = { nickname = it },
            label = { Text("昵称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { vm.updateProfile(nickname) },
            enabled = nickname.isNotBlank() && nickname != s.user?.nickname,
        ) { Text("保存昵称") }
    }
}

@Composable
private fun DashboardCard(d: com.engcamera.backend.DashboardInfo) {
    SectionCard("数据看板", "来自后台统计") {
        Text("今日上传：${d.myToday}    团队今日：${d.teamToday}", fontWeight = FontWeight.Medium)
        if (d.my7day.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "近 7 天：" + d.my7day.joinToString("  ") { "${it.value} ${it.id}" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        d.global?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                "全局：用户 ${it.optInt("user_count")} · 素材 ${it.optInt("media_count")} · 今日 ${it.optInt("today_upload")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TeamPanel(s: WorkspaceState, vm: WorkspaceViewModel) {
    if (!s.loggedIn) return NotLoggedIn()
    var teamName by remember { mutableStateOf("") }
    var joinId by remember { mutableStateOf("") }
    var memberPhone by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            SectionCard("我的团队", "点击切换当前团队，水印与素材随之切换") {
                if (s.teams.isEmpty()) {
                    Text("暂无团队，可在下方创建或加入", style = MaterialTheme.typography.bodySmall)
                } else {
                    s.teams.forEach { t: TeamInfo ->
                        val selected = t.teamId == s.currentTeamId
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                )
                                .clickable { vm.selectTeam(t.teamId) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.teamName,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    listOfNotNull(t.roleName.ifBlank { null }, "${t.memberCount} 人").joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selected) Text("当前", style = MaterialTheme.typography.labelSmall)
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        }
        item {
            SectionCard("创建 / 加入团队") {
                CompactField(
                    value = teamName, onValueChange = { teamName = it },
                    placeholder = "新团队名称", modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { vm.createTeam(teamName); teamName = "" },
                        enabled = teamName.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("创建") }
                    CompactField(
                        value = joinId, onValueChange = { joinId = it },
                        placeholder = "团队 ID", modifier = Modifier.weight(1f),
                        keyboardType = KeyboardType.Number,
                    )
                    TextButton(onClick = { joinId.toIntOrNull()?.let { vm.joinTeam(it) } }) { Text("加入") }
                }
            }
        }
        if (s.currentTeamId > 0) {
            item {
                SectionCard("团队成员（${s.members.size}）", "团队 ID：${s.currentTeamId}") {
                    s.members.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${m.nickname.ifBlank { m.phone }}  ${m.roleName}", fontWeight = FontWeight.Medium)
                                Text(m.phone, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { vm.removeTeamMember(s.currentTeamId, m.userId) }) {
                                Icon(Icons.Default.Delete, contentDescription = "移除成员", modifier = Modifier.size(18.dp))
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CompactField(
                            value = memberPhone, onValueChange = { memberPhone = it },
                            placeholder = "按手机号添加成员", modifier = Modifier.weight(1f),
                            keyboardType = KeyboardType.Phone,
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { vm.addTeamMember(s.currentTeamId, memberPhone); memberPhone = "" }) {
                            Text("添加")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.leaveTeam(s.currentTeamId) }) { Text("退出团队") }
                        TextButton(onClick = { vm.disbandTeam(s.currentTeamId) }) { Text("解散团队") }
                    }
                }
            }
        }
    }
}

/** 团队页紧凑输入框：40dp 圆角浅底、小字号、placeholder，替代笨重的浮动标签框 */
@Composable
private fun CompactField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier
            .height(40.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp),
        decorationBox = { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                inner()
            }
        },
    )
}

@Composable
internal fun NotLoggedIn() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("请先登录", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
