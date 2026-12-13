package com.spindle.vinyl.ui.player

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.Playlists
import com.spindle.vinyl.core.QueueEntry
import com.spindle.vinyl.core.SavedPlaylist
import com.spindle.vinyl.playlists.PlaylistMessages
import com.spindle.vinyl.playlists.PlaylistStore
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.glass.glassBorder
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.rememberRemoteImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class LibraryTab { Queue, Playlists }

/**
 *  Where the library sheet was left, kept by the view model while it is closed: it opens on the
 *  same tab, scrolled to the same place. The queue only while the same song plays; after that it
 *  opens at the song playing again.
 */
class LibraryMemory {
    internal var tab by mutableStateOf<LibraryTab?>(null)
    internal var queueAt = 0 to 0
    internal var queueActive: Long? = null
    internal var playlistsAt = 0 to 0
}

private fun LazyListState.at() = firstVisibleItemIndex to firstVisibleItemScrollOffset

/**
 *  The list fades out at an edge where there is more of it to scroll to, by as much as is hidden
 *  there up to [EDGE_FADE]: at rest at the top, the first row is whole
 */
private fun Modifier.scrollFade(list: LazyListState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = EDGE_FADE.toPx()
        val info = list.layoutInfo
        val top = if (list.firstVisibleItemIndex > 0) fade else minOf(list.firstVisibleItemScrollOffset.toFloat(), fade)
        val last = info.visibleItemsInfo.lastOrNull()
        val bottom = when {
            last == null -> 0f
            last.index < info.totalItemsCount - 1 -> fade
            else -> (last.offset + last.size - info.viewportEndOffset + info.afterContentPadding).toFloat().coerceIn(0f, fade)
        }
        if (top <= 0f && bottom <= 0f) return@drawWithContent
        val h = size.height
        drawRect(
            Brush.verticalGradient(
                0f to (if (top > 0f) Color.Transparent else Color.Black),
                (top / h).coerceIn(0f, 0.5f) to Color.Black,
                (1f - bottom / h).coerceIn(0.5f, 1f) to Color.Black,
                1f to (if (bottom > 0f) Color.Transparent else Color.Black),
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private val EDGE_FADE = 28.dp

/** A line under a list that says what an action is doing, or how it went. */
private data class Status(
    val text: String,
    val busy: Boolean = false,
    val error: Boolean = false,
    val action: String? = null,
    val onAction: (() -> Unit)? = null,
)

private const val SWITCH_TIMEOUT_MS = 4_000L

/** A queue tap in progress and what it led to; kept by the sheet so it outlives a queue that blinks out, or a tab change */
private class QueueSwitch {
    var pending by mutableStateOf<Long?>(null)
    var status by mutableStateOf<Status?>(null)
    var job: Job? = null
}

/** The sheet behind the queue button: the player's "up next" and the playlists saved in Spindle. */
@Composable
fun ColumnScope.LibrarySheet(np: NowPlaying?, playlists: List<SavedPlaylist>, vm: SpindleViewModel, haptics: Haptics, onClose: () -> Unit) {
    val memory = vm.libraryMemory
    val tab = memory.tab ?: if (np?.queue != null) LibraryTab.Queue else LibraryTab.Playlists
    val switch = remember { QueueSwitch() }
    val scope = rememberCoroutineScope()
    //Names and covers that couldn't be looked up when they were saved
    LaunchedEffect(Unit) { vm.fillPlaylistInfo() }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabChip(stringResource(R.string.ui_library_queue), tab == LibraryTab.Queue) { haptics.segment(); memory.tab = LibraryTab.Queue }
        TabChip(stringResource(R.string.ui_library_playlists), tab == LibraryTab.Playlists) { haptics.segment(); memory.tab = LibraryTab.Playlists }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { haptics.click(); onClose() }) {
            Icon(Icons.Rounded.Close, stringResource(R.string.ui_cd_close), tint = LocalAmbient.current.contentVariant)
        }
    }
    when (tab) {
        LibraryTab.Queue -> QueueTab(np, haptics, switch, scope, memory, onShowPlaylists = { memory.tab = LibraryTab.Playlists })
        LibraryTab.Playlists -> PlaylistsTab(playlists, vm, haptics, memory)
    }
    //The sheet already clears the navigation bar: lift it by the rest of the keyboard
    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime.exclude(WindowInsets.navigationBars)))
}

@Composable
private fun TabChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val ambient = LocalAmbient.current
    val shape = RoundedCornerShape(50)
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) ambient.onAccent else ambient.content,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) ambient.accent else ambient.content.copy(alpha = 0.08f))
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

// ---- Up next ----------------------------------------------------------------------------------

@Composable
private fun ColumnScope.QueueTab(np: NowPlaying?, haptics: Haptics, switch: QueueSwitch, scope: CoroutineScope, memory: LibraryMemory, onShowPlaylists: () -> Unit) {
    val ambient = LocalAmbient.current
    val context = LocalContext.current
    val queue = np?.queue
    if (np == null || queue == null) {
        Message(
            if (np == null) stringResource(R.string.ui_queue_idle) else stringResource(R.string.ui_queue_none, np.source.label),
            action = stringResource(R.string.ui_queue_show_playlists),
            onAction = onShowPlaylists,
        )
        StatusLine(switch.status)
        return
    }
    val app = np.source.label
    val list = rememberLazyListState()
    //Where it was left while the same song plays; otherwise at the song playing, one before it in view
    LaunchedEffect(Unit) {
        if (memory.queueActive == queue.activeId) {
            list.scrollToItem(memory.queueAt.first, memory.queueAt.second)
        } else {
            val at = queue.items.indexOfFirst { it.id == queue.activeId }
            if (at > 0) list.scrollToItem(at - 1)
        }
    }
    val active by rememberUpdatedState(queue.activeId)
    DisposableEffect(list) {
        onDispose {
            memory.queueAt = list.at()
            memory.queueActive = active
        }
    }

    fun play(item: QueueEntry) {
        val name = item.title.ifBlank { item.subtitle }
        if (item.id == queue.activeId) {
            //Already playing; while another song is on its way, a tap here must not count as that switch
            haptics.tick()
            if (switch.pending == null) {
                switch.job?.cancel()
                switch.status = Status(context.getString(R.string.ui_queue_already, name))
                switch.job = scope.launch {
                    delay(2_000)
                    switch.status = null
                }
            }
            return
        }
        haptics.click()
        val before = np.track.key
        switch.pending = item.id
        switch.status = Status(context.getString(R.string.ui_queue_switching, name), busy = true)
        switch.job?.cancel()
        switch.job = scope.launch {
            PlayerHub.commands.skipToQueueItem(item.id)
            //Done when the player says this item is playing, or (players that don't say) when the song changed to it
            val switched = withTimeoutOrNull(SWITCH_TIMEOUT_MS) {
                PlayerHub.state.first { s ->
                    val n = s.nowPlaying ?: return@first false
                    n.queue?.activeId == item.id || (n.track.key != before && n.track.title.trim().equals(item.title, ignoreCase = true))
                }
            } != null
            switch.pending = null
            if (switched) {
                haptics.confirm()
                switch.status = Status(context.getString(R.string.ui_queue_switched, name))
                delay(2_500)
            } else {
                switch.status = Status(context.getString(R.string.ui_queue_failed, app, name), error = true)
                delay(8_000)
            }
            switch.status = null
        }
    }

    Text(
        listOfNotNull(queue.title ?: stringResource(R.string.ui_library_queue), app).distinct().joinToString(" · ").uppercase(),
        style = Eyebrow,
        color = ambient.contentVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
    )
    LazyColumn(
        state = list,
        modifier = Modifier.weight(1f, fill = false).scrollFade(list),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(queue.items, key = { it.id }) { item ->
            QueueRow(
                item = item,
                active = item.id == queue.activeId,
                playing = np.playback.isPlaying,
                pending = switch.pending == item.id,
                onClick = { play(item) },
            )
        }
    }
    StatusLine(switch.status)
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun QueueRow(item: QueueEntry, active: Boolean, playing: Boolean, pending: Boolean, onClick: () -> Unit) {
    val ambient = LocalAmbient.current
    val now = stringResource(R.string.ui_queue_now)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (active) ambient.accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = active; if (active) stateDescription = now }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Thumb(item.art, item.artUri, Icons.Rounded.MusicNote, 46.dp)
        Column(Modifier.weight(1f)) {
            Text(
                item.title.ifBlank { stringResource(R.string.ui_unknown_title) },
                style = MaterialTheme.typography.bodyLarge,
                color = if (active) ambient.accent else ambient.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Text(item.subtitle, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        when {
            pending -> CircularProgressIndicator(color = ambient.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            active && playing -> EqualizerBars(ambient.accent, Modifier.size(18.dp))
        }
    }
}

// ---- Saved playlists --------------------------------------------------------------------------

@Composable
private fun ColumnScope.PlaylistsTab(playlists: List<SavedPlaylist>, vm: SpindleViewModel, haptics: Haptics, memory: LibraryMemory) {
    val list = rememberLazyListState(memory.playlistsAt.first, memory.playlistsAt.second)
    DisposableEffect(list) { onDispose { memory.playlistsAt = list.at() } }
    val ambient = LocalAmbient.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<Status?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }

    fun show(s: Status, forMs: Long) {
        job?.cancel()
        status = s
        job = scope.launch {
            delay(forMs)
            status = null
        }
    }

    fun open(p: SavedPlaylist, page: Boolean) {
        haptics.click()
        val name = PlaylistMessages.name(context, p)
        when (PlaylistStore.open(context, p, page)) {
            PlaylistStore.Launch.YouTubeMusic -> show(Status(context.getString(R.string.ui_playlist_opening, name)), 4_000)
            PlaylistStore.Launch.OtherApp -> show(Status(context.getString(R.string.ui_playlist_opened_other, name)), 6_000)
            PlaylistStore.Launch.Failed -> show(Status(context.getString(R.string.ui_playlist_open_failed, name), error = true), 6_000)
        }
    }

    fun add(text: String) {
        if (adding || text.isBlank()) return
        haptics.click()
        adding = true
        job?.cancel()
        status = Status(context.getString(R.string.ui_playlist_adding), busy = true)
        vm.addPlaylist(text) { r ->
            adding = false
            val ok = r is PlaylistStore.AddResult.Added
            if (ok) {
                haptics.confirm()
                link = ""
            }
            show(Status(PlaylistMessages.added(context, r), error = !ok && r !is PlaylistStore.AddResult.AlreadySaved), if (ok) 3_000 else 6_000)
        }
    }

    LazyColumn(
        state = list,
        modifier = Modifier.weight(1f, fill = false).scrollFade(list),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (playlists.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.ui_playlist_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = ambient.content,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
        }
        itemsIndexed(playlists, key = { _, p -> "pl:" + p.id }) { i, p ->
            if (renaming == p.id) {
                RenameField(
                    initial = if (p.renamed) p.title else "",
                    placeholder = PlaylistMessages.name(context, p),
                    onDone = { vm.renamePlaylist(p.id, it); renaming = null },
                    onCancel = { renaming = null },
                )
            } else {
                PlaylistRow(
                    p = p,
                    name = PlaylistMessages.name(context, p),
                    first = i == 0,
                    last = i == playlists.lastIndex,
                    haptics = haptics,
                    onPlay = { open(p, page = false) },
                    onOpenPage = { open(p, page = true) },
                    onRename = { renaming = p.id },
                    onMove = { vm.movePlaylist(p.id, it) },
                    onRemove = {
                        vm.removePlaylist(p.id)
                        show(
                            Status(
                                context.getString(R.string.ui_playlist_removed, PlaylistMessages.name(context, p)),
                                action = context.getString(R.string.ui_undo),
                                onAction = { vm.restorePlaylist(p, i); status = null },
                            ),
                            6_000,
                        )
                    },
                )
            }
        }
        item(key = "add") {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinkField(
                    value = link,
                    onValue = { link = it },
                    busy = adding,
                    onPaste = {
                        val clip = clipboardText(context)
                        if (clip.isNullOrBlank()) show(Status(context.getString(R.string.ui_clipboard_empty), error = true), 3_000)
                        else {
                            link = clip.trim()
                            add(link)
                        }
                    },
                    onAdd = { add(link) },
                )
                if (playlists.none { it.id == Playlists.LIKED }) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ambient.content.copy(alpha = 0.08f))
                            .clickable(role = Role.Button, enabled = !adding) { add(Playlists.LIKED) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Favorite, null, tint = ambient.accent, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.ui_playlist_add_liked), style = MaterialTheme.typography.labelLarge, color = ambient.content)
                    }
                }
                Text(
                    stringResource(R.string.ui_playlist_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = ambient.contentVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
    StatusLine(status)
    Spacer(Modifier.height(12.dp))
}

private fun clipboardText(context: Context): String? = try {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
} catch (_: Exception) {
    null
}

@Composable
private fun PlaylistRow(
    p: SavedPlaylist,
    name: String,
    first: Boolean,
    last: Boolean,
    haptics: Haptics,
    onPlay: () -> Unit,
    onOpenPage: () -> Unit,
    onRename: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val ambient = LocalAmbient.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onPlay)
            .padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Thumb(null, p.thumbnail, if (p.id == Playlists.LIKED) Icons.Rounded.Favorite else Icons.AutoMirrored.Rounded.QueueMusic, 48.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = ambient.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.ui_playlist_source), style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant, maxLines = 1)
        }
        Box {
            IconButton(onClick = { haptics.click(); menu = true }) {
                Icon(Icons.Rounded.MoreVert, stringResource(R.string.ui_cd_more), tint = ambient.contentVariant)
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(16.dp)) {
                MenuItem(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.ui_playlist_open_page)) { menu = false; onOpenPage() }
                MenuItem(Icons.Rounded.Edit, stringResource(R.string.ui_playlist_rename)) { menu = false; onRename() }
                if (!first) MenuItem(Icons.Rounded.ArrowUpward, stringResource(R.string.ui_playlist_move_up)) { menu = false; haptics.tick(); onMove(-1) }
                if (!last) MenuItem(Icons.Rounded.ArrowDownward, stringResource(R.string.ui_playlist_move_down)) { menu = false; haptics.tick(); onMove(1) }
                MenuItem(Icons.Rounded.Delete, stringResource(R.string.ui_playlist_delete)) { menu = false; haptics.longPress(); onRemove() }
            }
        }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, text: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

/** A cover: the bitmap the player gave, else one fetched from [uri], else [fallback] on a tint. */
@Composable
private fun Thumb(bitmap: Bitmap?, uri: String?, fallback: ImageVector, size: Dp) {
    val ambient = LocalAmbient.current
    val fetched = if (bitmap == null) rememberRemoteImage(uri) else null
    val shown = bitmap ?: fetched
    val shape = RoundedCornerShape(12.dp)
    if (shown != null) {
        val image = remember(shown) { shown.asImageBitmap() }
        Image(image, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(shape))
    } else {
        Box(Modifier.size(size).clip(shape).background(ambient.content.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            Icon(fallback, null, tint = ambient.contentVariant, modifier = Modifier.size(size * 0.5f))
        }
    }
}

/** The text field look of the settings search: a glass pill */
@Composable
private fun PillField(
    value: String,
    onValue: (String) -> Unit,
    hint: String,
    leading: ImageVector,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit,
) {
    val ambient = LocalAmbient.current
    val shape = RoundedCornerShape(50)
    BasicTextField(
        value = value,
        onValueChange = onValue,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ambient.content),
        cursorBrush = SolidColor(ambient.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = hint },
        decorationBox = { field ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(shape)
                    .background(if (ambient.dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.55f))
                    .glassBorder(shape, ambient)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(leading, null, tint = ambient.contentVariant, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                    if (value.isEmpty()) {
                        Text(hint, style = MaterialTheme.typography.bodyLarge, color = ambient.contentVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    field()
                }
                trailing()
            }
        },
    )
}

@Composable
private fun LinkField(value: String, onValue: (String) -> Unit, busy: Boolean, onPaste: () -> Unit, onAdd: () -> Unit) {
    val focus = LocalFocusManager.current
    PillField(
        value = value,
        onValue = onValue,
        hint = stringResource(R.string.ui_playlist_link_hint),
        leading = Icons.Rounded.Link,
        onDone = { focus.clearFocus(); onAdd() },
    ) {
        when {
            busy -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LocalAmbient.current.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            }
            value.isBlank() -> FieldButton(Icons.Rounded.ContentPaste, stringResource(R.string.ui_playlist_paste), onPaste)
            else -> FieldButton(Icons.Rounded.Add, stringResource(R.string.ui_playlist_add)) { focus.clearFocus(); onAdd() }
        }
    }
}

@Composable
private fun RenameField(initial: String, placeholder: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.padding(vertical = 4.dp)) {
        PillField(
            value = text,
            onValue = { text = it },
            hint = placeholder,
            leading = Icons.Rounded.Edit,
            onDone = { onDone(text) },
            modifier = Modifier.focusRequester(focus),
        ) {
            FieldButton(Icons.Rounded.Close, stringResource(R.string.ui_cd_cancel), onCancel)
            FieldButton(Icons.Rounded.Check, stringResource(R.string.ui_cd_done)) { onDone(text) }
        }
        Text(
            stringResource(R.string.ui_playlist_rename_hint),
            style = MaterialTheme.typography.bodySmall,
            color = LocalAmbient.current.contentVariant,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp),
        )
    }
}

@Composable
private fun FieldButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = LocalAmbient.current.accent, modifier = Modifier.size(22.dp))
    }
}

// ---- Shared -----------------------------------------------------------------------------------

@Composable
private fun StatusLine(status: Status?) {
    val ambient = LocalAmbient.current
    //Keeps the last text while it folds away
    val last = remember { mutableStateOf(status) }
    if (status != null) last.value = status
    AnimatedVisibility(status != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val s = last.value ?: return@AnimatedVisibility
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (s.error) ambient.content.copy(alpha = 0.1f) else ambient.accent.copy(alpha = 0.14f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                s.busy -> CircularProgressIndicator(color = ambient.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                s.error -> Icon(Icons.Rounded.ErrorOutline, null, tint = ambient.content, modifier = Modifier.size(20.dp))
                else -> Icon(Icons.Rounded.Check, null, tint = ambient.accent, modifier = Modifier.size(20.dp))
            }
            Text(s.text, style = MaterialTheme.typography.bodyMedium, color = ambient.content, modifier = Modifier.weight(1f))
            if (s.action != null && s.onAction != null) {
                Text(
                    s.action,
                    style = MaterialTheme.typography.labelLarge,
                    color = ambient.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClick = s.onAction)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun Message(text: String, action: String, onAction: () -> Unit) {
    val ambient = LocalAmbient.current
    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = ambient.content)
        Text(
            action,
            style = MaterialTheme.typography.labelLarge,
            color = ambient.onAccent,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(ambient.accent)
                .clickable(role = Role.Button, onClick = onAction)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Spacer(Modifier.height(8.dp))
    }
}
