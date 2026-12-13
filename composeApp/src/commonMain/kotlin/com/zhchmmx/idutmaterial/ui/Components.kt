package com.zhchmmx.idutmaterial.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.CampusModule
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (action != null && onAction != null) {
            Text(
                text = action,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun ModuleTile(
    module: CampusModule,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ModuleIconBadge(module = module, containerSize = 44.dp)
            Spacer(Modifier.size(8.dp))
            Text(
                text = module.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ModuleGrid(
    modules: List<CampusModule>,
    onOpen: (CampusModule) -> Unit,
    columns: Int = 4,
    /** 编辑模式：只有开着才允许长按拖动，也才显示右上角的删除叉。 */
    editMode: Boolean = false,
    /** 拖动松手后提交新的顺序（按 id 给出完整顺序）。 */
    onReorder: ((List<String>) -> Unit)? = null,
    onRemove: ((String) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val byId = remember(modules) { modules.associateBy { it.id } }
    var previewIds by remember(modules) { mutableStateOf(modules.map { it.id }) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragPointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var dragWidth by remember { mutableStateOf(0f) }
    var gridOrigin by remember { mutableStateOf(Offset.Zero) }
    val slotBounds = remember { mutableStateMapOf<String, Rect>() }
    val shift = remember { mutableStateMapOf<String, Animatable<Offset, AnimationVector2D>>() }
    var snapshot by remember { mutableStateOf<Map<String, Offset>?>(null) }

    // 预览顺序变了之后，等这一帧布局完成就把快照清掉，
    // 否则之后无关的重新布局会被误当成一次位移再播一遍动画。
    LaunchedEffect(previewIds) {
        withFrameNanos { }
        snapshot = null
    }

    Box(modifier = Modifier.onGloballyPositioned { gridOrigin = it.boundsInRoot().topLeft }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            previewIds.chunked(columns).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowItems.forEach { id ->
                        val module = byId[id] ?: return@forEach
                        val dragging = draggingId == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .onGloballyPositioned { coords ->
                                    val rect = coords.boundsInRoot()
                                    slotBounds[id] = rect
                                    // 让位动画：从上一帧的位置滑到新位置。
                                    val snap = snapshot
                                    val prev = snap?.get(id)
                                    if (prev != null && prev != rect.topLeft) {
                                        val anim = shift.getOrPut(id) {
                                            Animatable(Offset.Zero, Offset.VectorConverter)
                                        }
                                        scope.launch {
                                            anim.snapTo(prev - rect.topLeft)
                                            anim.animateTo(Offset.Zero, tween(220))
                                        }
                                    }
                                }
                                .graphicsLayer {
                                    val offset = shift[id]?.value ?: Offset.Zero
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                                .then(
                                    if (!editMode || onReorder == null) Modifier
                                    else Modifier.pointerInput(id, editMode) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { local ->
                                                draggingId = id
                                                dragPointer = (slotBounds[id]?.topLeft ?: Offset.Zero) + local
                                                grab = local
                                                dragWidth = slotBounds[id]?.width ?: 0f
                                            },
                                            onDrag = { change, delta ->
                                                change.consume()
                                                dragPointer += delta
                                                val moving = draggingId ?: return@detectDragGesturesAfterLongPress
                                                val target = previewIds.firstOrNull { other ->
                                                    other != moving && slotBounds[other]?.contains(dragPointer) == true
                                                }
                                                if (target != null) {
                                                    val next = previewIds.toMutableList()
                                                    next.remove(moving)
                                                    val at = next.indexOf(target)
                                                    if (at >= 0) {
                                                        next.add(at, moving)
                                                        if (next != previewIds) {
                                                            snapshot = slotBounds.mapValues { it.value.topLeft }
                                                            previewIds = next
                                                        }
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                val committed = previewIds
                                                draggingId = null
                                                if (committed.map { it } != modules.map { it.id }) {
                                                    onReorder?.invoke(committed)
                                                }
                                            },
                                            onDragCancel = { draggingId = null }
                                        )
                                    }
                                )
                        ) {
                            // 被拎起来的那个只留一个看不见的占位，其他图标就是围着它让位。
                            if (dragging) {
                                ModuleTile(
                                    module = module,
                                    onClick = {},
                                    modifier = Modifier.fillMaxWidth().alpha(0f)
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    ModuleTile(
                                        module = module,
                                        onClick = { if (!editMode) onOpen(module) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (editMode && onRemove != null) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.errorContainer,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 6.dp, y = (-6).dp)
                                                .size(22.dp)
                                                .clickable { onRemove(module.id) }
                                        ) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = "从首页移除",
                                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // 跟着手指走的那一层：放大、带阴影，盖在所有格子上面。
        val movingId = draggingId
        val moving = movingId?.let { byId[it] }
        if (moving != null) {
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (dragPointer.x - grab.x - gridOrigin.x).roundToInt(),
                            (dragPointer.y - grab.y - gridOrigin.y).roundToInt()
                        )
                    }
                    .width(with(density) { dragWidth.toDp() })
                    .graphicsLayer {
                        scaleX = 1.08f
                        scaleY = 1.08f
                        shadowElevation = 14.dp.toPx()
                        shape = RoundedCornerShape(20.dp)
                    }
            ) {
                ModuleTile(
                    module = moving,
                    onClick = {},
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun EntryRow(
    module: CampusModule,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = null,
    /** 长按整行：服务列表用它一键加到首页。 */
    onLongClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModuleIconBadge(module = module, containerSize = 40.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = module.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (module.note != null) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = module.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = module.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onRemove != null) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "移出服务列表",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
