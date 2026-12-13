package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.zhchmmx.idutmaterial.compat.LocalContext
import com.zhchmmx.idutmaterial.compat.toast
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.CampusModule
import com.zhchmmx.idutmaterial.data.HomeShortcutStore
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.ModuleCategory
import com.zhchmmx.idutmaterial.data.ModuleOrigin
import com.zhchmmx.idutmaterial.data.OfficialServiceStore

@Composable
fun ServicesScreen(
    refreshKey: Int,
    onOpenModule: (CampusModule) -> Unit,
    onRemoveOfficial: (CampusModule) -> Unit,
    onOpenAllServices: () -> Unit
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val allModules = remember(refreshKey) {
        ModuleCatalog.modules + OfficialServiceStore.load(context)
    }

    val filtered = remember(query, allModules) {
        if (query.isBlank()) allModules
        else allModules.filter {
            it.name.contains(query, ignoreCase = true) ||
                it.description.contains(query, ignoreCase = true) ||
                it.note?.contains(query, ignoreCase = true) == true
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "服务",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${allModules.size} 个校园服务入口",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "长按任意服务可以加到首页",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onOpenAllServices) {
                    Icon(
                        imageVector = Icons.Outlined.Apps,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("全部服务")
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                placeholder = { Text("搜索服务，如课表、玉兰卡") },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = null)
                }
            )
        }

        if (filtered.isEmpty()) {
            item {
                Text(
                    text = "没有匹配的服务，换个关键词试试。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        ModuleCategory.values().forEach { category ->
            val categoryItems = filtered.filter { it.category == category }
            if (categoryItems.isNotEmpty()) {
                item {
                    SectionTitle(text = category.label)
                }
                items(categoryItems, key = { "${it.origin}-${it.id}" }) { module ->
                    EntryRow(
                        module = module,
                        onClick = { onOpenModule(module) },
                        // 只有原版条目能删；自建服务永远不出现删除按钮。
                        onRemove = if (module.origin == ModuleOrigin.OFFICIAL) {
                            { onRemoveOfficial(module) }
                        } else {
                            null
                        },
                        // 长按直接加进首页，不用再绕到编辑面板里勾。
                        onLongClick = {
                            val current = HomeShortcutStore.load(context)
                            if (module.id in current) {
                                toast(context, "「${module.name}」已经在首页了")
                            } else {
                                HomeShortcutStore.save(context, current + module.id)
                                toast(context, "已把「${module.name}」加到首页")
                            }
                        }
                    )
                }
            }
        }
    }
}
