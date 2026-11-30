package com.zhchmmx.idutmaterial

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.Diagnosable
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.HomeShortcutStore
import com.zhchmmx.idutmaterial.data.OfficialAppEntry
import com.zhchmmx.idutmaterial.data.OfficialAppRepository
import com.zhchmmx.idutmaterial.data.OfficialAppResult
import com.zhchmmx.idutmaterial.data.OfficialServiceStore
import com.zhchmmx.idutmaterial.data.SessionRefresher
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.ui.AllServicesScreen
import com.zhchmmx.idutmaterial.ui.AllServicesUiState
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import kotlinx.coroutines.launch
import android.net.Uri

/**
 * 独立于 ModuleCatalog 的“全部服务”页。
 *
 * 这里只负责展示学校服务端下发的原始列表；不做去重、不排序、
 * 不把条目映射到本地原生模块。点击后统一走 WebActivity。
 */
class AllServicesActivity : ComponentActivity(), Diagnosable {

    private var state by mutableStateOf<AllServicesUiState>(AllServicesUiState.Loading)
    private var addedIds by mutableStateOf<Set<String>>(emptySet())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addedIds = OfficialServiceStore.addedIds(this)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AllServicesScreen(
                        state = state,
                        addedIds = addedIds,
                        onBack = { finish() },
                        onRefresh = { load(force = true) },
                        onOpenEntry = { openEntry(it) },
                        onAddEntry = { addEntry(it) },
                        onRemoveEntry = { removeEntry(it) },
                        onLogin = {
                            startActivity(Intent(this@AllServicesActivity, LoginActivity::class.java))
                        }
                    )
                }
            }
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        val current = state
        if (current is AllServicesUiState.Failure &&
            current.needLogin &&
            AuthManager.isLoggedIn(this)
        ) {
            load(force = true)
        }
    }

    private fun load(force: Boolean = false) {
        state = AllServicesUiState.Loading
        lifecycleScope.launch {
            // 列表和点开的服务都靠 whistlekey 鉴权，先按官方规则把 skey 续新。
            SessionRefresher.ensureSkey(this@AllServicesActivity)
            AuthManager.injectSession(this@AllServicesActivity)
            state = when (val result = OfficialAppRepository.load(this@AllServicesActivity, force)) {
                is OfficialAppResult.Ok -> AllServicesUiState.Content(
                    entries = result.entries,
                    fromCache = result.fromCache,
                    savedAt = result.savedAt
                )

                is OfficialAppResult.Failure -> AllServicesUiState.Failure(
                    message = result.message,
                    needLogin = result.needLogin
                )
            }
        }
    }

    private fun removeEntry(entry: OfficialAppEntry) {
        val id = OfficialServiceStore.idFor(entry)
        val removed = OfficialServiceStore.remove(this, id)
        if (removed) {
            HomeShortcutStore.save(
                this,
                HomeShortcutStore.load(this) - id
            )
        }
        addedIds = OfficialServiceStore.addedIds(this)
        Toast.makeText(
            this,
            if (removed) "已从服务列表移除" else "它不在服务列表里",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun addEntry(entry: OfficialAppEntry) {
        val raw = entry.url.trim()
        if (!raw.startsWith("http")) {
            Toast.makeText(
                this,
                "这个原版服务没有提供网页地址，不能加入服务列表。",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val added = OfficialServiceStore.add(this, entry)
        addedIds = OfficialServiceStore.addedIds(this)
        Toast.makeText(
            this,
            if (added) {
                "已加入服务列表，可在首页的常用服务编辑里添加到首页。"
            } else {
                "这个服务已经在服务列表里了。"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun diagBlock(): String = buildString {
        appendLine("列表来源：" + when (val st = state) {
            is AllServicesUiState.Content -> if (st.fromCache) "缓存" else "刚拉取"
            is AllServicesUiState.Failure -> "失败：${st.message}"
            else -> "加载中"
        })
        append("最近打开：${Diagnostics.lastEntry(this@AllServicesActivity) ?: "无"}")
    }

    private fun openEntry(entry: OfficialAppEntry) {
        val raw = entry.url.trim()
        if (!raw.startsWith("http")) {
            Toast.makeText(
                this,
                "这个原版服务没有提供网页地址，当前版本暂不支持打开。",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        AuthManager.injectSession(this)
        val url = SportsPlatform.officialUrl(
            raw = raw,
            type = entry.type,
            verify = AuthManager.verify(this)
        )
        Diagnostics.recordEntry(this, entry.name, entry.type, url, entry.openWith)
        // 官方 InnerBrowser 会给所有 WebView 加 weishao 标记；
        // 这里也统一加上，避免轻应用把当前客户端当成普通浏览器。
        openWeb(
            context = this,
            url = url,
            title = entry.name.ifBlank { "原版服务" },
            desktop = false,
            weishao = true
        )
    }
}
