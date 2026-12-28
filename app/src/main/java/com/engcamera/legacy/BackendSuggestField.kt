package com.engcamera.legacy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * 统一「从后台获取候选」的输入框（对齐老项目 SafetyFormActivity / CameraActivity 的 AutoComplete 行为）：
 * - 点击或聚焦即展开后台候选下拉；输入关键字 320ms 防抖向后台模糊搜索补全；
 * - 允许任意自定义输入（不在候选里也能直接用），不强制只能点选；
 * - 有内容时显示「删除/清空」按钮，一键清空并重新展开全部候选，方便改选；
 * - 候选下拉就地展开在输入框下方（与原项目 NoLoopAutoComplete 一致），不会被 Dialog / ScrollView 裁剪。
 */
@Composable
fun BackendSuggestField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    hint: String = "可搜索选择，也可手动填写",
    required: Boolean = false,
    loadOptions: suspend (String) -> List<String>,
    modifier: Modifier = Modifier,
    maxDropdownHeight: Dp = 200.dp,
    onSelectionCommitted: (String) -> Unit = {},
) {
    val currentLoader = rememberUpdatedState(loadOptions)
    val currentCommitted = rememberUpdatedState(onSelectionCommitted)
    var expanded by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf<List<String>>(emptyList()) }
    var keyword by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var requestSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(expanded, keyword) {
        if (!expanded) return@LaunchedEffect
        // 首次展开立即给出全量候选；手动输入时防抖后再向后台搜索，避免逐字请求
        if (keyword.isNotEmpty()) delay(320L)
        val seq = ++requestSeq
        searching = true
        val result = runCatching { currentLoader.value(keyword.trim()) }.getOrDefault(emptyList())
        if (seq == requestSeq) {
            options = result
            searching = false
        }
    }

    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = { v ->
                onValueChange(v)
                keyword = v
                expanded = true
            },
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (required) {
                        Text("*", color = Color(0xFFFF8A80), fontSize = 12.sp)
                    }
                    Text(
                        label,
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            placeholder = { Text(hint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            singleLine = false,
            maxLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focus ->
                    if (focus.isFocused && !expanded) {
                        keyword = ""
                        expanded = true
                    }
                },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (value.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                onValueChange("")
                                currentCommitted.value("")
                                keyword = ""
                                expanded = true
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "删除内容",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (expanded) {
                                expanded = false
                            } else {
                                keyword = ""
                                expanded = true
                            }
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            if (expanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                            contentDescription = if (expanded) "收起选项" else "展开选项",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
        )

        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxDropdownHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 2.dp),
                ) {
                    if (searching) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp)
                            Text("正在搜索候选项…", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    options.forEach { opt ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onValueChange(opt)
                                    currentCommitted.value(opt)
                                    keyword = ""
                                    expanded = false
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                opt,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (opt == value) {
                                Text(
                                    "已选",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (!searching) {
                        if (options.isEmpty()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { expanded = false }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                            ) {
                                Text(
                                    if (value.isBlank()) "暂无候选项，可直接手动填写"
                                    else "未找到匹配项，可直接使用「$value」",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else if (value.isNotBlank() && value !in options) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        currentCommitted.value(value)
                                        keyword = ""
                                        expanded = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                            ) {
                                Text(
                                    "直接使用自定义内容「$value」",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
