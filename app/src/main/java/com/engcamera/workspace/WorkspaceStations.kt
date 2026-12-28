package com.engcamera.workspace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.backend.BaseStation
import com.engcamera.util.MapNavigation

/** 坐标脱敏：仅保留整数与两位小数，其后打码；搜索/导航/定位仍使用真实坐标 */
internal fun maskCoord(value: String): String {
    val s = value.trim()
    val dot = s.indexOf('.')
    if (dot < 0) return "$s****"
    val frac = s.substring(dot + 1).take(2).padEnd(2, '0')
    return s.substring(0, dot + 1) + frac + "****"
}

/** 工作台「基站」页：搜索基站坐标、天地图定位、一键打开地图导航 */
@Composable
fun StationPanel(s: WorkspaceState, vm: WorkspaceViewModel, onLocate: (BaseStation) -> Unit) {
    if (!s.loggedIn) return NotLoggedIn()
    val context = LocalContext.current
    val kw = s.stationKeyword.trim()
    val filtered = if (kw.isBlank()) {
        s.stations
    } else {
        s.stations.filter {
            it.name.contains(kw, ignoreCase = true) ||
                it.remark.contains(kw, ignoreCase = true) ||
                it.longitude.contains(kw) ||
                it.latitude.contains(kw)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = s.stationKeyword,
                onValueChange = vm::setStationKeyword,
                placeholder = { Text("搜索基站名称、备注或坐标") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                trailingIcon = {
                    if (s.stationKeyword.isNotEmpty()) {
                        IconButton(onClick = { vm.setStationKeyword("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空")
                        }
                    }
                },
            )
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = { vm.loadStations(force = true) }, enabled = !s.stationLoading) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新基站数据")
            }
        }
        if (s.stationLoading) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("正在加载基站数据…", style = MaterialTheme.typography.labelMedium)
            }
        }
        if (s.stationError.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    s.stationError,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.loadStations(force = true) }) { Text("重试") }
            }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "共 ${s.stations.size} 个基站" + if (kw.isNotBlank()) " · 匹配 ${filtered.size} 条" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(filtered, key = { it.id }) { st ->
                StationRow(st, context, onLocate)
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun StationRow(
    st: BaseStation,
    context: Context,
    onLocate: (BaseStation) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                st.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "经度 ${maskCoord(st.longitude)}  ·  纬度 ${maskCoord(st.latitude)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (st.remark.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    st.remark,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onLocate(st) },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("定位", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { MapNavigation.open(context, st.latitude, st.longitude, st.name) },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Text("导航", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = {
                        val text = "${st.longitude},${st.latitude}"
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("基站坐标", text))
                        Toast.makeText(context, "已复制真实坐标", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) {
                    Text("复制坐标", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
