package com.spindle.vinyl.ui.settings

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.spindle.vinyl.R
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.player.BufferingRing
import com.spindle.vinyl.ui.player.GlassSheet
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.turntable.VinylDisc
import com.spindle.vinyl.ui.util.Haptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/** How long a launcher gets to show its add-widget prompt before we assume it silently ignored us */
private const val PROMPT_TIMEOUT_MS = 2_500L

/** Our widgets, best first; any we don't know go last */
private val PREFERRED = listOf("VinylWidgetReceiver", "TurntableWidgetReceiver", "RecordWidgetReceiver", "BarWidgetReceiver")

@Immutable
private data class WidgetOption(
    val provider: ComponentName,
    val label: String,
    val description: String?,
    val preview: ImageBitmap?,
    /** Default size in home screen cells, when the provider says */
    val cells: Pair<Int, Int>?,
)

private sealed interface PinFlow {
    data object Idle : PinFlow
    /** Asked the launcher; waiting for its prompt to come back with an answer */
    data class Waiting(val option: WidgetOption) : PinFlow
    data class Added(val option: WidgetOption) : PinFlow
    /** Pinning isn't possible or didn't happen: walk the user through it */
    data class Manual(val option: WidgetOption?, val reason: Reason) : PinFlow

    enum class Reason { Unsupported, NoResponse, Returned }
}

/**
 *  Every widget we provide, with its preview, to add to the home screen. Asking the launcher to
 *  pin one is tried first; when the launcher can't, says nothing (ColorOS just ignores the
 *  request) or the user comes back without it, the sheet shows how to add it by hand instead,
 *  so a tap always leads somewhere.
 */
@Composable
fun WidgetGallerySheet(visible: Boolean, haptics: Haptics, onDismiss: () -> Unit) {
    GlassSheet(visible = visible, onDismiss = onDismiss, behind = Behind.All) {
        WidgetGallery(haptics, onDone = onDismiss)
    }
}

@Composable
private fun ColumnScope.WidgetGallery(haptics: Haptics, onDone: () -> Unit) {
    val context = LocalContext.current
    val ambient = LocalAmbient.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val options by produceState<List<WidgetOption>?>(null) {
        value = withContext(Dispatchers.IO) { loadWidgets(context) }
    }
    var flow by remember { mutableStateOf<PinFlow>(PinFlow.Idle) }
    val scroll = rememberScrollState()

    //The launcher's answer: a widget was placed
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val option = when (val f = flow) {
                    is PinFlow.Waiting -> f.option
                    is PinFlow.Manual -> f.option
                    else -> null
                }
                if (option != null) flow = PinFlow.Added(option)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(pinnedAction(context)), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(flow) {
        when (val f = flow) {
            is PinFlow.Waiting -> {
                //A prompt takes the screen (we stop being resumed); a launcher that ignores the request doesn't
                var leftUs = false
                val watch = launch { lifecycle.currentStateFlow.collect { if (!it.isAtLeast(Lifecycle.State.RESUMED)) leftUs = true } }
                delay(PROMPT_TIMEOUT_MS)
                watch.cancel()
                if (!leftUs) {
                    flow = PinFlow.Manual(f.option, PinFlow.Reason.NoResponse)
                } else {
                    //Back from the prompt without a widget (cancelled, or the callback never came)
                    lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                    delay(900)
                    flow = PinFlow.Manual(f.option, PinFlow.Reason.Returned)
                }
            }
            is PinFlow.Added -> {
                haptics.confirm()
                delay(1_600)
                onDone()
            }
            is PinFlow.Manual -> scroll.animateScrollTo(0)
            PinFlow.Idle -> Unit
        }
    }

    fun add(option: WidgetOption) {
        haptics.click()
        flow = if (requestPin(context, option.provider)) PinFlow.Waiting(option) else PinFlow.Manual(option, PinFlow.Reason.Unsupported)
    }

    Text(
        stringResource(R.string.ui_widgets_sheet_title).uppercase(),
        style = Eyebrow,
        color = ambient.contentVariant,
        modifier = Modifier
            .padding(start = 8.dp)
            .semantics { heading() },
    )
    Text(
        stringResource(R.string.ui_widgets_sheet_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = ambient.contentVariant,
        modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 10.dp),
    )
    Column(
        Modifier
            .verticalScroll(scroll)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val manual = flow as? PinFlow.Manual
        AnimatedVisibility(manual != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            //Keep the last steps while folding away
            val shown = remember { mutableStateOf(manual) }
            if (manual != null) shown.value = manual
            shown.value?.let { m ->
                ManualSteps(
                    m,
                    onHome = { haptics.click(); goHome(context) },
                    onRetry = m.option?.takeIf { m.reason != PinFlow.Reason.Unsupported }?.let { o -> { add(o) } },
                    onClose = { haptics.click(); flow = PinFlow.Idle },
                )
            }
        }
        val list = options
        when {
            list == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                BufferingRing(ambient.accent, Modifier.size(36.dp))
            }
            list.isEmpty() -> Text(
                stringResource(R.string.ui_widgets_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = ambient.contentVariant,
                modifier = Modifier.padding(8.dp),
            )
            else -> list.forEach { option -> WidgetCard(option, flow, onAdd = { add(option) }) }
        }
    }
}

@Composable
private fun WidgetCard(option: WidgetOption, flow: PinFlow, onAdd: () -> Unit) {
    val ambient = LocalAmbient.current
    val shape = RoundedCornerShape(22.dp)
    val addLabel = stringResource(R.string.ui_cd_widget_add, option.label)
    val waiting = flow is PinFlow.Waiting && flow.option == option
    val added = flow is PinFlow.Added && flow.option == option
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ambient.content.copy(alpha = if (ambient.dark) 0.06f else 0.05f))
            .border(1.dp, ambient.content.copy(alpha = 0.1f), shape)
            .clickable(interactionSource = null, indication = ripple(), role = Role.Button, onClickLabel = addLabel, onClick = onAdd)
            .padding(12.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ambient.content.copy(alpha = 0.05f)),
            contentAlignment = Alignment.Center,
        ) {
            if (option.preview != null) {
                Image(option.preview, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(10.dp))
            } else {
                //No preview from the system: a little record says what it is
                VinylDisc(
                    angle = { 20f },
                    style = DiscStyle.Classic,
                    art = null,
                    artKey = null,
                    platter = false,
                    labelText = stringResource(R.string.ui_label_brand),
                    modifier = Modifier.fillMaxHeight().aspectRatio(1f).padding(14.dp),
                )
            }
        }
        Row(Modifier.padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(option.label, style = MaterialTheme.typography.titleMedium, color = ambient.content)
                option.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant)
                }
                option.cells?.let { (w, h) ->
                    Text(
                        stringResource(R.string.ui_widget_size, w, h),
                        style = MaterialTheme.typography.labelMedium,
                        color = ambient.contentVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            AnimatedContent(
                targetState = when {
                    added -> 2
                    waiting -> 1
                    else -> 0
                },
                transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(150))) },
                label = "pinState",
            ) { st ->
                when (st) {
                    2 -> Icon(Icons.Rounded.CheckCircle, stringResource(R.string.ui_widget_added), tint = ambient.accent, modifier = Modifier.size(32.dp))
                    1 -> BufferingRing(ambient.accent, Modifier.size(28.dp))
                    else -> Row(
                        Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(ambient.accent)
                            .padding(start = 10.dp, end = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = ambient.onAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.ui_widget_add), style = MaterialTheme.typography.labelLarge, color = ambient.onAccent)
                    }
                }
            }
        }
        AnimatedVisibility(waiting || added) {
            Text(
                stringResource(if (added) R.string.ui_widget_added else R.string.ui_widget_waiting),
                style = MaterialTheme.typography.bodyMedium,
                color = if (added) ambient.accent else ambient.contentVariant,
                modifier = Modifier
                    .padding(start = 4.dp, top = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Adding a widget by hand, in this launcher's words where we know them */
@Composable
private fun ManualSteps(flow: PinFlow.Manual, onHome: () -> Unit, onRetry: (() -> Unit)?, onClose: () -> Unit) {
    val ambient = LocalAmbient.current
    val widgetName = flow.option?.label ?: stringResource(R.string.app_name)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(ambient.accent.copy(alpha = if (ambient.dark) 0.16f else 0.1f))
            .border(1.dp, ambient.accent.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            stringResource(R.string.ui_widget_manual_title),
            style = MaterialTheme.typography.titleMedium,
            color = ambient.content,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(
                when (flow.reason) {
                    PinFlow.Reason.Unsupported -> R.string.ui_widget_manual_unsupported
                    PinFlow.Reason.NoResponse -> R.string.ui_widget_manual_no_response
                    PinFlow.Reason.Returned -> R.string.ui_widget_manual_returned
                }
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = ambient.contentVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        listOf(
            stringResource(R.string.ui_widget_step_1),
            stringResource(R.string.ui_widget_step_2),
            stringResource(R.string.ui_widget_step_3, widgetName),
            stringResource(R.string.ui_widget_step_4),
        ).forEachIndexed { i, step ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .size(24.dp)
                        .background(ambient.accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = ambient.onAccent, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.width(12.dp))
                Text(step, style = MaterialTheme.typography.bodyLarge, color = ambient.content, modifier = Modifier.padding(top = 1.dp))
            }
        }
        if (isColorOs()) {
            Row(
                Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ambient.content.copy(alpha = 0.07f))
                    .padding(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Rounded.Info, null, tint = ambient.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.ui_widget_coloros), style = MaterialTheme.typography.bodyMedium, color = ambient.content)
            }
        }
        FlowRow(
            Modifier.padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillButton(stringResource(R.string.ui_widget_go_home), onHome)
            if (onRetry != null) GhostButton(stringResource(R.string.ui_try_again), onRetry)
            GhostButton(stringResource(R.string.ui_widget_got_it), onClose)
        }
    }
}

@Composable
private fun GhostButton(text: String, onClick: () -> Unit) {
    val ambient = LocalAmbient.current
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = ambient.content,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .border(1.dp, ambient.content.copy(alpha = 0.3f), RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    )
}

/** OPPO, OnePlus and realme phones run ColorOS, whose launcher calls widgets "插件" and hides them behind a pinch */
private fun isColorOs(): Boolean {
    val names = setOf("oppo", "oneplus", "realme")
    return Build.MANUFACTURER.lowercase() in names || Build.BRAND.lowercase() in names
}

private fun pinnedAction(context: Context) = "${context.packageName}.ui.WIDGET_PINNED"

/** Asks the launcher to pin [provider]; false when it can't even be asked. */
private fun requestPin(context: Context, provider: ComponentName): Boolean {
    val manager = AppWidgetManager.getInstance(context) ?: return false
    if (!manager.isRequestPinAppWidgetSupported) return false
    //Mutable: the launcher adds the new widget's id. Explicit (our package), as Android 14+ requires.
    val callback = PendingIntent.getBroadcast(
        context, 0,
        Intent(pinnedAction(context)).setPackage(context.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )
    return try {
        manager.requestPinAppWidget(provider, null, callback)
    } catch (_: Exception) {
        false
    }
}

private fun goHome(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

/** Our widget providers as the system lists them, with labels and previews (off the main thread) */
private fun loadWidgets(context: Context): List<WidgetOption> {
    val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
    val infos = try {
        manager.getInstalledProvidersForPackage(context.packageName, null)
    } catch (_: Exception) {
        emptyList()
    }
    val density = context.resources.displayMetrics.densityDpi
    return infos
        .sortedBy { info -> PREFERRED.indexOf(info.provider.className.substringAfterLast('.')).let { if (it < 0) PREFERRED.size else it } }
        .map { info ->
            val label = try {
                info.loadLabel(context.packageManager)
            } catch (_: Exception) {
                null
            } ?: info.provider.className.substringAfterLast('.')
            val preview = try {
                info.loadPreviewImage(context, density)?.toImage()
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    info.loadDescription(context)?.toString()
                } catch (_: Exception) {
                    null
                }
            } else null
            val cells = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
                info.targetCellWidth to info.targetCellHeight
            } else null
            WidgetOption(info.provider, label, description, preview, cells)
        }
}

private fun Drawable.toImage(): ImageBitmap {
    val w = intrinsicWidth.takeIf { it > 0 } ?: 640
    val h = intrinsicHeight.takeIf { it > 0 } ?: 320
    val scale = min(1f, 720f / max(w, h))
    return toBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1)).asImageBitmap()
}
