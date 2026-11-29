package com.zhchmmx.idutmaterial.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import com.zhchmmx.idutmaterial.data.CampusModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

private val iconCache = object : LruCache<String, Bitmap>(48) {}
private val failedIcons = Collections.synchronizedSet(HashSet<String>())

/**
 * 官方服务图标是服务端下发的图片地址。这里做一个很小的内存缓存，
 * 不引入额外图片库；加载失败时回退到本地 Material 图标。
 */
@Composable
fun RemoteServiceIcon(
    iconUrl: String?,
    fallback: ImageVector,
    size: Dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = iconUrl) {
        value = iconUrl?.let { loadIcon(it) }
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
        )
    } else {
        Icon(
            imageVector = fallback,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier.size(size)
        )
    }
}

@Composable
fun ModuleIcon(
    module: CampusModule,
    size: Dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    RemoteServiceIcon(
        iconUrl = module.iconUrl,
        fallback = module.icon,
        size = size,
        tint = tint,
        contentDescription = module.name,
        modifier = modifier
    )
}

private suspend fun loadIcon(url: String): Bitmap? = withContext(Dispatchers.IO) {
    synchronized(iconCache) { iconCache.get(url) }?.let { return@withContext it }
    if (url in failedIcons) return@withContext null
    var connection: HttpURLConnection? = null
    try {
        connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyDUT")
        }
        if (connection.responseCode !in 200..299) {
            failedIcons.add(url)
            return@withContext null
        }
        val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
        if (bitmap == null) {
            failedIcons.add(url)
            return@withContext null
        }
        synchronized(iconCache) { iconCache.put(url, bitmap) }
        bitmap
    } catch (_: Exception) {
        failedIcons.add(url)
        null
    } finally {
        connection?.disconnect()
    }
}
