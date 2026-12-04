package com.zhchmmx.idutmaterial.ui

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhchmmx.idutmaterial.data.AccentColor
import com.zhchmmx.idutmaterial.data.Appearance
import com.zhchmmx.idutmaterial.data.AppearanceStore
import com.zhchmmx.idutmaterial.data.BackgroundImageStore
import com.zhchmmx.idutmaterial.data.BackgroundStyle
import com.zhchmmx.idutmaterial.data.PatternStyle
import com.zhchmmx.idutmaterial.data.ThemeMode
import com.zhchmmx.idutmaterial.ui.theme.BackgroundLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页的「外观」分组：主题、强调色、背景。 */
@Composable
fun AppearanceSettings(context: Context) {
    // 订阅全局状态，改完立即刷新
    val current = AppearanceStore.state(context).value

    var saving by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            saving = true
            val path = withContext(Dispatchers.IO) { BackgroundImageStore.save(context, uri) }
            saving = false
            if (path != null) {
                AppearanceStore.update(context) {
                    it.copy(
                        imagePath = path,
                        style = BackgroundStyle.IMAGE,
                        imageScale = 1f,
                        imageOffsetX = 0f,
                        imageOffsetY = 0f
                    )
                }
                editorOpen = true
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {

            Text("主题", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = current.mode == mode,
                        onClick = { AppearanceStore.update(context) { it.copy(mode = mode) } },
                        label = { Text(mode.label, fontSize = 12.sp) }
                    )
                }
            }

            Text("强调色", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AccentColor.entries.forEach { accent ->
                    AccentSwatch(
                        accent = accent,
                        color = if (accent == AccentColor.CUSTOM) {
                            Color(current.customAccent)
                        } else {
                            Color(accent.argb)
                        },
                        selected = current.accent == accent,
                        onClick = {
                            if (accent == AccentColor.CUSTOM) {
                                pickerOpen = true
                            } else {
                                AppearanceStore.update(context) { it.copy(accent = accent) }
                            }
                        }
                    )
                }
            }

            Text("背景", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackgroundStyle.entries.forEach { style ->
                    FilterChip(
                        selected = current.style == style,
                        onClick = { AppearanceStore.update(context) { it.copy(style = style) } },
                        label = { Text(style.label, fontSize = 12.sp) }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        RoundedCornerShape(16.dp)
                    )
            ) {
                BackgroundLayer(appearance = current)
                Text(
                    "预览",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                )
            }

            if (current.style == BackgroundStyle.PATTERN) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PatternStyle.entries.forEach { pattern ->
                        FilterChip(
                            selected = current.pattern == pattern,
                            onClick = { AppearanceStore.update(context) { it.copy(pattern = pattern) } },
                            label = { Text(pattern.label, fontSize = 12.sp) }
                        )
                    }
                }
            }

            if (current.style == BackgroundStyle.IMAGE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !saving
                    ) {
                        Text(if (current.imagePath == null) "选择图片" else "换一张")
                    }
                    if (current.imagePath != null) {
                        TextButton(onClick = { editorOpen = true }) { Text("调整位置") }
                        TextButton(
                            onClick = {
                                BackgroundImageStore.clear(context)
                                AppearanceStore.update(context) {
                                    it.copy(imagePath = null, style = BackgroundStyle.PATTERN)
                                }
                            }
                        ) {
                            Text("移除")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        when {
                            saving -> "正在处理…"
                            current.imagePath == null -> "还没有选图"
                            else -> "进全屏预览里调位置"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (current.style != BackgroundStyle.NONE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "不透明度 ${current.opacity}%",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Slider(
                    value = current.opacity.toFloat(),
                    onValueChange = { value ->
                        AppearanceStore.update(context) { it.copy(opacity = value.toInt()) }
                    },
                    valueRange = 0f..100f
                )

                if (current.style == BackgroundStyle.IMAGE) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Text(
                            "模糊 ${current.blurRadius}dp（0 为不模糊）",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = current.blurRadius.toFloat(),
                            onValueChange = { value ->
                                AppearanceStore.update(context) { it.copy(blurRadius = value.toInt()) }
                            },
                            valueRange = 0f..30f
                        )
                    }
                }
            }

            TextButton(
                onClick = {
                    AppearanceStore.update(context) {
                        Appearance(
                            imagePath = it.imagePath,
                            mode = it.mode
                        )
                    }
                }
            ) {
                Text("恢复默认外观")
            }
        }
    }

    ImageEditorHost(context, editorOpen) { editorOpen = false }

    if (pickerOpen) {
        AccentColorPickerDialog(
            initial = Color(current.customAccent),
            onDismiss = { pickerOpen = false },
            onConfirm = { argb ->
                AppearanceStore.update(context) {
                    it.copy(accent = AccentColor.CUSTOM, customAccent = argb)
                }
                pickerOpen = false
            }
        )
    }
}

@Composable
private fun ImageEditorHost(context: Context, open: Boolean, onClose: () -> Unit) {
    val current = AppearanceStore.state(context).value
    val path = current.imagePath ?: return
    if (!open) return
    BackgroundImageEditor(
        imagePath = path,
        initialScale = current.imageScale,
        initialOffsetX = current.imageOffsetX,
        initialOffsetY = current.imageOffsetY,
        initialBlur = current.blurRadius,
        opacity = current.opacity,
        onCancel = onClose,
        onSave = { scale, x, y, blur ->
            AppearanceStore.update(context) {
                it.copy(
                    imageScale = scale,
                    imageOffsetX = x,
                    imageOffsetY = y,
                    blurRadius = blur,
                    style = BackgroundStyle.IMAGE
                )
            }
            onClose()
        }
    )
}

@Composable
private fun AccentSwatch(
    accent: AccentColor,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val wallpaperColor = remember(context) { readWallpaperColor(context) }
    val border = if (selected) 2.dp else 1.dp
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (accent == AccentColor.WALLPAPER) {
                        Brush.linearGradient(listOf(wallpaperColor, wallpaperColor))
                    } else {
                        Brush.linearGradient(listOf(color, color))
                    }
                )
                .border(border, borderColor, CircleShape)
                .clickable(onClick = onClick)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            accent.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 取系统壁纸的主色，取不到再退回动态取色的主色。 */
private fun readWallpaperColor(context: Context): Color {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        val fromWallpaper = runCatching {
            val colors = WallpaperManager.getInstance(context)
                .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            val primary = colors?.primaryColor ?: return@runCatching null
            Color(primary.toArgb())
        }.getOrNull()
        if (fromWallpaper != null) return fromWallpaper
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { dynamicLightColorScheme(context).primary }.getOrNull()?.let { return it }
    }
    return Color(0xFF0056A6)
}
