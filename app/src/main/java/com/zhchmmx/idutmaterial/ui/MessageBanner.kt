package com.zhchmmx.idutmaterial.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.webkit.CookieManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.GalleryBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 消息页 banner：直接用 Material 3 的 HorizontalCenteredHeroCarousel 本体。
 *
 * 数据来自学校 getGallery 接口；翻页、吸附全部用控件默认行为，
 * 不做自动轮播、不额外加指示器。点击打开学校配的链接。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolBanner(
    banners: List<GalleryBanner>,
    onBannerClick: (GalleryBanner) -> Unit
) {
    if (banners.isEmpty()) return

    val state = rememberCarouselState { banners.size }
    HorizontalCenteredHeroCarousel(
        state = state,
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp),
        contentPadding = PaddingValues(horizontal = 20.dp)
    ) { index ->
        val banner = banners[index]
        BannerItem(banner = banner, onClick = { onBannerClick(banner) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CarouselItemScope.BannerItem(
    banner: GalleryBanner,
    onClick: () -> Unit
) {
    // maskClip 是 Carousel 自带的裁切 API，让圆角跟着卡片尺寸变化走。
    BannerImage(
        url = banner.picUri,
        contentDescription = banner.title,
        modifier = Modifier
            .fillMaxSize()
            .maskClip(MaterialTheme.shapes.extraLarge)
            .clickable(enabled = banner.url.isNotBlank(), onClick = onClick)
    )
}

/** banner 图片内存缓存：翻页来回滑不重复下载。 */
private val bannerImageCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

@Composable
private fun BannerImage(url: String, contentDescription: String?, modifier: Modifier = Modifier) {
    var bitmap by remember(url) { mutableStateOf(bannerImageCache.get(url)) }
    LaunchedEffect(url) {
        if (bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 8_000
                connection.readTimeout = 12_000
                CookieManager.getInstance().getCookie(url)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { connection.setRequestProperty("Cookie", it) }
                connection.inputStream.use { BitmapFactory.decodeStream(it) }
                    ?.also { bannerImageCache.put(url, it) }
            }.getOrNull()
        }
        bitmap = loaded
    }
    val image = bitmap ?: return
    Image(
        bitmap = image.asImageBitmap(),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}
