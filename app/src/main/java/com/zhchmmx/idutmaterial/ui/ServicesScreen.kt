package com.zhchmmx.idutmaterial.ui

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.CampusModule
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.ModuleCategory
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
                items(categoryItems, key = { it.id }) { module ->
                    EntryRow(
                        module = module,
                        onClick = { onOpenModule(module) },
                        onRemove = if (module.isOfficial) {
                            { onRemoveOfficial(module) }
                        } else {
                            null
                        }
                    )
                }
            }
        }
    }
}
