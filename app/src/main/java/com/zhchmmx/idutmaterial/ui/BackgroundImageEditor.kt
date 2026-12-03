package com.zhchmmx.idutmaterial.ui

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 全屏背景图编辑器：单指拖动、双指缩放，可调模糊，还能叠一层首页骨架看最终效果。
 */
@Composable
fun BackgroundImageEditor(
    imagePath: String,
    initialScale: Float,
    initialOffsetX: Float,
    initialOffsetY: Float,
    initialBlur: Int,
    opacity: Int,
    onCancel: () -> Unit,
    onSave: (scale: Float, offsetX: Float, offsetY: Float, blur: Int) -> Unit
) {
    val bitmap = remember(imagePath) {
        runCatching { BitmapFactory.decodeFile(imagePath)?.asImageBitmap() }.getOrNull()
    } ?: return

    var scale by remember { mutableStateOf(initialScale) }
    var offsetX by remember { mutableStateOf(initialOffsetX) }
    var offsetY by remember { mutableStateOf(initialOffsetY) }
    var blurRadius by remember { mutableStateOf(initialBlur.toFloat()) }
    var showMock by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(bitmap) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(0.3f, 3f)
                            offsetX = (offsetX + pan.x / size.width).coerceIn(-3f, 3f)
                            offsetY = (offsetY + pan.y / size.height).coerceIn(-3f, 3f)
                        }
                    }
            ) {
                // 预览模式按真实不透明度显示，方便看清最终效果；编辑模式全不透明，方便对位
                val drawAlpha = if (showMock) (opacity / 100f).coerceIn(0f, 1f) else 1f
                val blurModifier =
                    if (blurRadius > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(blurRadius.dp)
                    } else {
                        Modifier
                    }

                Canvas(modifier = Modifier.fillMaxSize().then(blurModifier)) {
                    val imageWidth = bitmap.width.toFloat()
                    val imageHeight = bitmap.height.toFloat()
                    val fit = min(size.width / imageWidth, size.height / imageHeight)
                    val drawWidth = imageWidth * fit * scale
                    val drawHeight = imageHeight * fit * scale
                    val left = (size.width - drawWidth) / 2f + offsetX * size.width
                    val top = (size.height - drawHeight) / 2f + offsetY * size.height
                    drawImage(
                        image = bitmap,
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize(drawWidth.roundToInt(), drawHeight.roundToInt()),
                        alpha = drawAlpha
                    )
                }

                if (showMock) {
                    HomeSkeleton()
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onCancel) { Text("取消") }
                    Spacer(Modifier.weight(1f))
                    Text("调整背景", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onSave(scale, offsetX, offsetY, blurRadius.toInt()) }) {
                        Text("保存")
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Text(
                        "模糊 ${blurRadius.toInt()}dp",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = blurRadius,
                        onValueChange = { blurRadius = it },
                        valueRange = 0f..30f
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("界面预览", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (showMock) "单指拖动、双指缩放" else "直接拖动调整位置",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        }) { Text("复位") }
                        Switch(checked = showMock, onCheckedChange = { showMock = it })
                    }
                }
            }
        }
    }
}

/** 仿首页骨架，用来判断背景在真实界面里的观感。 */
@Composable
private fun HomeSkeleton() {
    val card = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f)
    val line = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SkeletonBar(0.34f, 20.dp, line)
                SkeletonBar(0.22f, 12.dp, line.copy(alpha = 0.6f))
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(card)
            )
        }
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(128.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(card)
                .border(1.dp, line.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(4) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(62.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(card)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(card)
        )
        Spacer(Modifier.weight(1f))
        Box(Modifier.height(76.dp))
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        verticalAlignment = Alignment.Bottom
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(4) { index ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        Modifier
                            .width(42.dp)
                            .height(24.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (index == 0) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.95f)
                                } else {
                                    line.copy(alpha = 0.25f)
                                }
                            )
                    )
                    Box(
                        Modifier
                            .width(22.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(line.copy(alpha = 0.5f))
                    )
                }
            }
        }
    }
}

@Composable
private fun SkeletonBar(fraction: Float, height: androidx.compose.ui.unit.Dp, color: Color) {
    Box(
        Modifier
            .fillMaxWidth(fraction)
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(color)
    )
}
