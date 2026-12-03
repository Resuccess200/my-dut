package com.zhchmmx.idutmaterial.ui.theme

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.data.Appearance
import com.zhchmmx.idutmaterial.data.AppearanceStore
import com.zhchmmx.idutmaterial.data.BackgroundStyle
import com.zhchmmx.idutmaterial.data.PatternStyle
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 主界面背景。只铺在首页/消息/服务/我的这一层，内页不铺。
 */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val context = LocalContext.current
    val appearance = AppearanceStore.state(context).value
    // 必须自己铺一层不透明底色：底下的 Scaffold 是透明的，而窗口背景来自 XML 主题，
    // 系统暗色时会解析成深色。图片没盖满屏幕时就会露出这层"黑底"。
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        BackgroundLayer(appearance)
        content()
    }
}

@Composable
internal fun BackgroundLayer(
    appearance: Appearance,
    modifier: Modifier = Modifier.fillMaxSize(),
    interactive: Boolean = false,
    onOffsetChange: ((Float, Float) -> Unit)? = null
) {
    if (appearance.style == BackgroundStyle.NONE) return
    val alpha = (appearance.opacity / 100f).coerceIn(0f, 1f)
    if (alpha <= 0f) return

    when (appearance.style) {
        BackgroundStyle.IMAGE -> ImageLayer(appearance, alpha, modifier, interactive, onOffsetChange)
        BackgroundStyle.PATTERN -> PatternLayer(appearance, alpha, modifier)
        BackgroundStyle.NONE -> Unit
    }
}

@Composable
private fun PatternLayer(appearance: Appearance, alpha: Float, modifier: Modifier) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    val resources = LocalContext.current.resources
    val magnolia = remember {
        BitmapFactory.decodeResource(resources, R.drawable.pattern_magnolia).asImageBitmap()
    }
    val emblem = remember {
        BitmapFactory.decodeResource(resources, R.drawable.pattern_dut).asImageBitmap()
    }
    Canvas(modifier = modifier) {
        when (appearance.pattern) {
            PatternStyle.MAGNOLIA -> drawCornerArt(
                image = magnolia,
                tint = tint,
                alpha = alpha * 0.85f,
                widthFraction = 0.72f,
                rightOverflow = 0.03f,
                topOverflow = 0.14f
            )

            PatternStyle.DUT -> drawCornerArt(
                image = emblem,
                tint = tint,
                alpha = alpha * 0.85f,
                widthFraction = 0.40f,
                rightOverflow = 0.08f,
                topOverflow = 0.16f
            )
        }
    }
}

private fun DrawScope.drawCornerArt(
    image: ImageBitmap,
    tint: Color,
    alpha: Float,
    widthFraction: Float,
    rightOverflow: Float,
    topOverflow: Float
) {
    val targetWidth = size.width * widthFraction
    val targetHeight = targetWidth * image.height / image.width
    val left = size.width - targetWidth * (1f - rightOverflow)
    val top = -targetHeight * topOverflow
    drawImage(
        image = image,
        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
        dstSize = IntSize(targetWidth.roundToInt(), targetHeight.roundToInt()),
        alpha = alpha,
        colorFilter = ColorFilter.tint(tint)
    )
}

@Composable
private fun ImageLayer(
    appearance: Appearance,
    alpha: Float,
    modifier: Modifier,
    interactive: Boolean,
    onOffsetChange: ((Float, Float) -> Unit)?
) {
    val path = appearance.imagePath ?: return
    val bitmap = remember(path) {
        runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
    } ?: return

    BoxWithConstraints(modifier = modifier) {
        val boxWidth = constraints.maxWidth.toFloat()
        val boxHeight = constraints.maxHeight.toFloat()
        val imageWidth = bitmap.width.toFloat()
        val imageHeight = bitmap.height.toFloat()
        if (boxWidth <= 0f || boxHeight <= 0f || imageWidth <= 0f || imageHeight <= 0f) {
            return@BoxWithConstraints
        }

        // 1.0 表示"整张图刚好铺进屏幕"，用户可以自己缩放、自己挪位置，
        // 图比屏幕小或者被拖出屏幕一半都允许，空出来的地方就是主题背景。
        val fitScale = min(boxWidth / imageWidth, boxHeight / imageHeight)
        val scale = fitScale * appearance.imageScale
        val drawWidth = imageWidth * scale
        val drawHeight = imageHeight * scale

        var offsetX by remember(appearance.imageOffsetX) { mutableStateOf(appearance.imageOffsetX) }
        var offsetY by remember(appearance.imageOffsetY) { mutableStateOf(appearance.imageOffsetY) }

        val dragModifier = if (interactive && onOffsetChange != null) {
            Modifier.pointerInput(boxWidth, boxHeight) {
                detectDragGestures(
                    onDragEnd = { onOffsetChange(offsetX, offsetY) }
                ) { change, amount ->
                    change.consume()
                    // 偏移按屏幕尺寸记比例，换设备尺寸也不会跑位
                    offsetX = (offsetX + amount.x / boxWidth).coerceIn(-3f, 3f)
                    offsetY = (offsetY + amount.y / boxHeight).coerceIn(-3f, 3f)
                }
            }
        } else {
            Modifier
        }

        val blurModifier = if (appearance.blurRadius > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.blur(appearance.blurRadius.dp)
        } else {
            Modifier
        }

        Canvas(modifier = Modifier.fillMaxSize().then(blurModifier).then(dragModifier)) {
            val left = (size.width - drawWidth) / 2f + offsetX * size.width
            val top = (size.height - drawHeight) / 2f + offsetY * size.height
            drawImage(
                image = bitmap,
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(drawWidth.roundToInt(), drawHeight.roundToInt()),
                alpha = alpha
            )
        }
    }
}
