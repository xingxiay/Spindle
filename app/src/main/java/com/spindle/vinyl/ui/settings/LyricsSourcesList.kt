package com.spindle.vinyl.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.spindle.vinyl.R
import com.spindle.vinyl.core.LyricsSourceId
import com.spindle.vinyl.core.SourcePref
import com.spindle.vinyl.ui.lyrics.lyricsSourceName
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import kotlinx.coroutines.launch

/** What each source is good for, under its name */
private val LyricsSourceId.blurb: Int
    get() = when (this) {
        LyricsSourceId.Lrclib -> R.string.ui_source_lrclib_desc
        LyricsSourceId.Netease -> R.string.ui_source_netease_desc
        LyricsSourceId.QQMusic, LyricsSourceId.Kugou -> R.string.ui_source_chinese_translation_desc
        LyricsSourceId.LyricsOvh -> R.string.ui_source_lyricsovh_desc
    }

/** The list as it stands on screen: ahead of the settings while an item is dragged, and until the drop is saved */
private class ReorderState(initial: List<SourcePref>) {
    var order by mutableStateOf(initial)
    var dragged by mutableStateOf<LyricsSourceId?>(null)
    var dragY by mutableFloatStateOf(0f)
    val heights = HashMap<LyricsSourceId, Int>()
    /** Neighbours sliding into the place they were swapped to */
    private val shifts = HashMap<LyricsSourceId, Animatable<Float, AnimationVector1D>>()

    fun shiftOf(id: LyricsSourceId) = shifts.getOrPut(id) { Animatable(0f) }
}

/**
 *  The lyrics sources in the order they are asked, each with its switch. Drag one by its handle,
 *  or long-press it anywhere, to move it; it ticks as it passes another. Accessibility services get
 *  "Move up" / "Move down" actions instead. The last source on can't be switched off. A new order
 *  is saved when the item is dropped, not on every step.
 */
@Composable
internal fun LyricsSourcesList(sources: List<SourcePref>, enabled: Boolean, haptics: Haptics, onChange: (List<SourcePref>) -> Unit) {
    val ambient = LocalAmbient.current
    val scope = rememberCoroutineScope()
    val gap = with(LocalDensity.current) { 6.dp.toPx() }
    val st = remember { ReorderState(sources) }
    //Settings caught up (or changed elsewhere): follow them, unless an item is in the air
    LaunchedEffect(sources) { if (st.dragged == null) st.order = sources }
    val save by rememberUpdatedState(onChange)
    val saved by rememberUpdatedState(sources)
    val tick by rememberUpdatedState(haptics)

    fun swap(from: Int, to: Int) {
        val list = st.order.toMutableList()
        val moved = list.removeAt(from)
        list.add(to, moved)
        st.order = list
    }

    fun start(id: LyricsSourceId) {
        st.dragged = id
        st.dragY = 0f
    }

    fun drag(dy: Float) {
        val id = st.dragged ?: return
        st.dragY += dy
        var i = st.order.indexOfFirst { it.id == id }
        val mine = (st.heights[id] ?: 0) + gap
        while (i < st.order.lastIndex) {
            val next = st.order[i + 1].id
            val step = (st.heights[next] ?: break) + gap
            if (st.dragY < step / 2) break
            swap(i, i + 1)
            st.dragY -= step
            i++
            tick.tick()
            val s = st.shiftOf(next)
            scope.launch { s.snapTo(s.value + mine); s.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 600f)) }
        }
        while (i > 0) {
            val prev = st.order[i - 1].id
            val step = (st.heights[prev] ?: break) + gap
            if (st.dragY > -step / 2) break
            swap(i, i - 1)
            st.dragY += step
            i--
            tick.tick()
            val s = st.shiftOf(prev)
            scope.launch { s.snapTo(s.value - mine); s.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 600f)) }
        }
        //Not far past the ends
        if (i == 0) st.dragY = st.dragY.coerceAtLeast(-gap * 2)
        if (i == st.order.lastIndex) st.dragY = st.dragY.coerceAtMost(gap * 2)
    }

    fun end() {
        if (st.dragged == null) return
        if (st.order != saved) save(st.order)
        scope.launch {
            animate(st.dragY, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f)) { v, _ -> st.dragY = v }
            st.dragged = null
        }
    }

    fun move(from: Int, to: Int) {
        tick.segment()
        swap(from, to)
        save(st.order)
    }

    val fade by animateFloatAsState(if (enabled) 1f else 0.4f, label = "sourcesEnabled")
    val moveUp = stringResource(R.string.ui_move_up)
    val moveDown = stringResource(R.string.ui_move_down)
    val dragLabel = stringResource(R.string.ui_cd_drag_handle)
    Column(
        Modifier
            .padding(top = 8.dp)
            .graphicsLayer { alpha = fade },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val order = st.order
        val onCount = order.count { it.enabled }
        order.forEachIndexed { index, pref ->
            key(pref.id) {
                val id = pref.id
                val isDragged = st.dragged == id
                val lift by animateFloatAsState(if (isDragged) 1f else 0f, label = "sourceLift")
                val canToggle = enabled && (!pref.enabled || onCount > 1)
                val shift = st.shiftOf(id)
                Row(
                    Modifier
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragged) st.dragY else shift.value
                            val sc = 1f + 0.03f * lift
                            scaleX = sc
                            scaleY = sc
                            shadowElevation = 12.dp.toPx() * lift
                            shape = RoundedCornerShape(16.dp)
                            clip = true
                        }
                        .onSizeChanged { st.heights[id] = it.height }
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .background(
                            if (lift > 0f) ambient.glass.copy(alpha = 0.96f * lift) else Color.Transparent,
                            RoundedCornerShape(16.dp),
                        )
                        .background(ambient.content.copy(alpha = 0.05f), RoundedCornerShape(16.dp))
                        .then(
                            if (enabled) {
                                Modifier.pointerInput(id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { tick.longPress(); start(id) },
                                        onDragEnd = { end() },
                                        onDragCancel = { end() },
                                    ) { change, amount ->
                                        change.consume()
                                        drag(amount.y)
                                    }
                                }
                            } else Modifier
                        )
                        .toggleable(pref.enabled, enabled = canToggle, role = Role.Switch) { on ->
                            tick.toggle(on)
                            val list = st.order.map { if (it.id == id) it.copy(enabled = on) else it }
                            st.order = list
                            save(list)
                        }
                        .semantics {
                            if (enabled) {
                                customActions = buildList {
                                    if (index > 0) add(CustomAccessibilityAction(moveUp) { move(index, index - 1); true })
                                    if (index < order.lastIndex) add(CustomAccessibilityAction(moveDown) { move(index, index + 1); true })
                                }
                            }
                        }
                        .padding(end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    //The handle: drags at once, no long press needed
                    Box(
                        Modifier
                            .size(width = 44.dp, height = 48.dp)
                            .then(
                                if (enabled) {
                                    Modifier.pointerInput(id) {
                                        detectVerticalDragGestures(
                                            onDragStart = { tick.threshold(); start(id) },
                                            onDragEnd = { end() },
                                            onDragCancel = { end() },
                                        ) { change, dy ->
                                            change.consume()
                                            drag(dy)
                                        }
                                    }
                                } else Modifier
                            )
                            .semantics { this.contentDescription = dragLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.DragIndicator, null, tint = ambient.contentVariant, modifier = Modifier.size(22.dp))
                    }
                    //Its place in the order
                    Box(
                        Modifier
                            .size(24.dp)
                            .background(if (pref.enabled) ambient.accent else ambient.content.copy(alpha = 0.12f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (pref.enabled) ambient.onAccent else ambient.contentVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(lyricsSourceName(id), style = MaterialTheme.typography.titleMedium, color = ambient.content)
                        Text(stringResource(id.blurb), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant)
                        if (!id.official) {
                            Text(
                                stringResource(R.string.ui_source_unofficial),
                                style = MaterialTheme.typography.bodySmall,
                                color = ambient.contentVariant.copy(alpha = 0.8f),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = pref.enabled, onCheckedChange = null, enabled = canToggle, colors = switchColors())
                }
            }
        }
    }
}
