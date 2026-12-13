package com.spindle.vinyl.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WidthWide
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import com.spindle.vinyl.ui.player.GlassSheet
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ChineseScript
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.ui.SpindleViewModel
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.LocalEffects
import com.spindle.vinyl.ui.glass.LocalHaze
import com.spindle.vinyl.ui.glass.SETTINGS_KEY
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.glass.blockTouches
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.glass.glassBorder
import com.spindle.vinyl.ui.glass.scrollEdgeBlur
import com.spindle.vinyl.ui.glass.settingsEffects
import com.spindle.vinyl.ui.lyrics.lyricsSourceName
import com.spindle.vinyl.ui.player.GlassIconButton
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.title
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.rememberHaptics
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.hazeSource

/**
 *  Settings as a full-height sheet of thick frosted glass over the (receding) player, pulled
 *  down to close like the other sheets, with a progressive blur under the title so the list
 *  scrolls away beneath it.
 *
 *  Two levels: a home page (a search field over the list of categories, or the matching options
 *  while something is typed) and one page per [SettingsCategory]. Back goes up a level (or clears
 *  the search), then closes. Closed, it remembers where it was ([SettingsMemory]) and opens there
 *  again; opening it from App info or the Quick Settings tile starts from the home page.
 */
@Composable
fun SettingsPage(
    visible: Boolean,
    onClose: () -> Unit,
    vm: SpindleViewModel,
    settings: Settings,
    state: PlayerState,
    notificationsAllowed: Boolean,
    onRequestNotifications: () -> Unit,
) {
    val memory = vm.settingsMemory
    //Asked for from outside (open or not): back to the home page. Before anything reads the page,
    //so it opens there rather than flicking over from where it was left
    if (vm.settingsHomeRequests != memory.seenHomeRequests) {
        memory.seenHomeRequests = vm.settingsHomeRequests
        memory.goHome()
    }
    var widgets by rememberSaveable { mutableStateOf(false) }
    CompositionLocalProvider(LocalEffects provides settingsEffects(LocalEffects.current)) {
        val haptics = rememberHaptics(settings.haptics)
        GlassSheet(visible = visible, onDismiss = onClose, behind = Behind.Everything, thickness = Thickness.Thick, fullHeight = true, padded = false) {
            val haze = LocalHaze.current
            val focusManager = LocalFocusManager.current
            var page by memory::page
            var query by memory::query
            //The search result picked: its page scrolls to it and lights it up
            var reveal by remember { mutableStateOf<SettingItem?>(null) }
            BackHandler(visible) {
                when {
                    page != null -> {
                        page = null
                        reveal = null
                    }
                    query.isNotEmpty() -> query = ""
                    else -> onClose()
                }
            }
            //The sheet starts under the status bar, with its handle: nothing to clear at the top
            val top = 0.dp
            val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val deps = SettingsDeps(vm, settings, state, notificationsAllowed, onRequestNotifications, haptics) { widgets = true }
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            //Kept out here (and while closed): back from a page lands where the list was left
            val homeScroll = memory.homeScroll
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .underTitle()
                        //Only blur needs the list recorded as a source; Smooth has none
                        .then(if (LocalEffects.current != Effects.Smooth) Modifier.hazeSource(haze, zIndex = 3f, key = SETTINGS_KEY) else Modifier)
                ) {
                    AnimatedContent(
                        targetState = page,
                        transitionSpec = {
                            //Into a category: in from the end; back home: out towards it
                            val dir = if (rtl) -1 else 1
                            val forward = targetState != null
                            val sign = if (forward) dir else -dir
                            (slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 420f)) { sign * it / 3 } + fadeIn(tween(200)))
                                .togetherWith(slideOutHorizontally(tween(200)) { -sign * it / 6 } + fadeOut(tween(160)))
                        },
                        label = "settingsPage",
                    ) { p ->
                        if (p == null) {
                            HomePage(deps, homeScroll, query, top, bottom, onQuery = { query = it }) { category, item ->
                                focusManager.clearFocus()
                                haptics.click()
                                reveal = item
                                page = category
                            }
                        } else {
                            val scroll = rememberScrollState(memory.pageScrolls[p] ?: 0)
                            DisposableEffect(p) { onDispose { memory.pageScrolls[p] = scroll.value } }
                            val focus = remember { SettingsFocus() }
                            RevealSetting(focus, scroll, reveal?.takeIf { it.category == p }) { reveal = null }
                            PageColumn(scroll, top, bottom, Modifier.settingsFocusRoot(focus)) {
                                CompositionLocalProvider(LocalSettingsFocus provides focus) {
                                    SettingsCategoryContent(p, deps)
                                }
                            }
                        }
                    }
                }
                TitleBar(page, haptics, onBack = { page = null; reveal = null }, onClose = { haptics.click(); onClose() })
            }
        }
        //Over the whole screen, not inside the sheet
        WidgetGallerySheet(visible = visible && widgets, haptics = haptics, onDismiss = { widgets = false })
    }
}

/** Title bar: the page's name and the way back, over the list fading out beneath it */
@Composable
private fun TitleBar(page: SettingsCategory?, haptics: Haptics, onBack: () -> Unit, onClose: () -> Unit) {
    val ambient = LocalAmbient.current
    Row(
        Modifier
            .fillMaxWidth()
            //No band behind it: the list fades out on its way under it instead (see underTitle)
            .padding(bottom = 22.dp)
            .blockTouches()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(start = if (page != null) 12.dp else 24.dp, end = 12.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (page != null) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.ui_cd_back), onClick = { haptics.click(); onBack() }, behind = Behind.Everything)
            Spacer(Modifier.width(10.dp))
        }
        Crossfade(page, Modifier.weight(1f), animationSpec = tween(180), label = "settingsTitle") { p ->
            Text(
                stringResource(p?.title ?: R.string.ui_settings_title),
                style = MaterialTheme.typography.headlineMedium,
                color = ambient.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
        }
        GlassIconButton(Icons.Rounded.Close, stringResource(R.string.ui_cd_close), onClick = onClose, behind = Behind.Everything)
    }
}

/** Where a page's list starts: under the title bar */
private val TITLE_ROOM = 76.dp

/**
 *  The list fades out as it scrolls up under the title bar: gone by the title, whole again where
 *  the list starts, so the title needs nothing drawn behind it
 */
private fun Modifier.underTitle(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val clear = (TITLE_ROOM - 22.dp).toPx()
        val whole = TITLE_ROOM.toPx()
        drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = clear, endY = whole), blendMode = BlendMode.DstIn)
    }

/** One page's scrolling list: under the title bar, at most 640 dp wide, clear of the system bars */
@Composable
private fun PageColumn(scroll: ScrollState, top: Dp, bottom: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(top = top + TITLE_ROOM, bottom = bottom + 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .then(modifier),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** The page's content column: what row positions are measured against */
private fun Modifier.settingsFocusRoot(focus: SettingsFocus): Modifier = onPlaced { focus.content = it }

/** The home page: search, then the categories or what matches the search */
@Composable
private fun HomePage(
    d: SettingsDeps,
    scroll: ScrollState,
    query: String,
    top: Dp,
    bottom: Dp,
    onQuery: (String) -> Unit,
    onOpen: (SettingsCategory, SettingItem?) -> Unit,
) {
    PageColumn(scroll, top, bottom) {
        SearchField(query, onQuery)
        if (query.isBlank()) {
            CATEGORY_GROUPS.forEach { group ->
                Card {
                    group.forEachIndexed { i, category ->
                        if (i > 0) Divider()
                        CategoryRow(category, categorySummary(category, d)) { onOpen(category, null) }
                    }
                }
            }
        } else {
            SearchResults(query) { item -> onOpen(item.category, item) }
        }
        //Room to scroll the last results above the keyboard
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}

/** The home page's cards: related categories together */
private val CATEGORY_GROUPS = listOf(
    listOf(SettingsCategory.Look, SettingsCategory.Turntable),
    listOf(SettingsCategory.Lyrics, SettingsCategory.Floating),
    listOf(SettingsCategory.Surfaces, SettingsCategory.Players),
    listOf(SettingsCategory.System, SettingsCategory.About),
)

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val ambient = LocalAmbient.current
    val focusManager = LocalFocusManager.current
    val hint = stringResource(R.string.ui_search_hint)
    val shape = RoundedCornerShape(50)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ambient.content),
        cursorBrush = SolidColor(ambient.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = Modifier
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
                Icon(Icons.Rounded.Search, null, tint = ambient.contentVariant, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                    if (query.isEmpty()) {
                        Text(hint, style = MaterialTheme.typography.bodyLarge, color = ambient.contentVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    val clear = stringResource(R.string.ui_cd_clear_search)
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { onQuery("") }
                            .semantics { contentDescription = clear },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, null, tint = ambient.contentVariant, modifier = Modifier.size(20.dp))
                    }
                } else {
                    Spacer(Modifier.width(10.dp))
                }
            }
        },
    )
}

/** A row that opens a page or a result: icon, title, a line under it, and a chevron */
@Composable
private fun NavRow(icon: ImageVector, title: String, subtitle: String?, subtitleLines: Int = 1, onClick: () -> Unit) {
    val ambient = LocalAmbient.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(interactionSource = null, indication = ripple(), role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .background(ambient.accent.copy(alpha = if (ambient.dark) 0.22f else 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = ambient.content, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ambient.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, maxLines = subtitleLines, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ambient.contentVariant, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun CategoryRow(category: SettingsCategory, summary: String, onOpen: () -> Unit) {
    NavRow(category.icon, stringResource(category.title), summary, onClick = onOpen)
}

/** The options matching [query], grouped under their categories, the best match's first */
@Composable
private fun SearchResults(query: String, onOpen: (SettingItem) -> Unit) {
    val context = LocalContext.current
    val ambient = LocalAmbient.current
    val config = LocalConfiguration.current
    val entries = remember(config) {
        SettingItem.entries.map { item ->
            SettingsSearch.Entry(item, context.getString(item.title), item.desc?.let(context::getString).orEmpty())
        }
    }
    val results = remember(query, entries) { SettingsSearch.search(query, entries) }
    if (results.isEmpty()) {
        Text(
            stringResource(R.string.ui_search_empty, query.trim()),
            style = MaterialTheme.typography.bodyLarge,
            color = ambient.contentVariant,
            modifier = Modifier.padding(start = 10.dp, top = 14.dp, end = 10.dp),
        )
        return
    }
    results.groupBy { it.category }.forEach { (category, items) ->
        Section(stringResource(category.title))
        Card {
            items.forEachIndexed { i, item ->
                if (i > 0) Divider()
                NavRow(item.icon, stringResource(item.title), item.desc?.let { stringResource(it) }, subtitleLines = 2) { onOpen(item) }
            }
        }
    }
}

/** A line about a category's current values, for its row on the home page */
@Composable
private fun categorySummary(category: SettingsCategory, d: SettingsDeps): String {
    val s = d.s
    val sep = " · "
    return when (category) {
        SettingsCategory.Look -> stringResource(s.skin.title) + sep + stringResource(s.effects.label)
        SettingsCategory.Turntable -> stringResource(R.string.ui_label_rpm, s.rpm.label) + sep + stringResource(
            when (s.discStyle) {
                DiscStyle.Classic -> R.string.ui_disc_classic
                DiscStyle.Tinted -> R.string.ui_disc_tinted
                DiscStyle.Clear -> R.string.ui_disc_clear
            }
        )
        SettingsCategory.Lyrics -> if (!s.lyricsEnabled) stringResource(R.string.ui_summary_off) else {
            s.enabledLyricsSources.map { lyricsSourceName(it) }.joinToString(" › ") + sep + stringResource(
                when {
                    !s.translateToChinese -> R.string.ui_summary_no_translation
                    s.chineseScript == ChineseScript.Hant -> R.string.ui_summary_hant
                    else -> R.string.ui_summary_hans
                }
            )
        }
        SettingsCategory.Floating -> when {
            !s.floatingLyrics || !s.lyricsEnabled -> stringResource(R.string.ui_summary_off)
            s.floatingLocked -> stringResource(R.string.ui_summary_on) + sep + stringResource(R.string.ui_summary_locked)
            else -> stringResource(R.string.ui_summary_on)
        }
        SettingsCategory.Surfaces -> stringResource(if (s.pinNotification) R.string.ui_summary_card_on else R.string.ui_summary_card_off)
        SettingsCategory.Players -> if (s.ignoredPackages.isEmpty()) stringResource(R.string.ui_summary_none_hidden)
        else stringResource(R.string.ui_summary_hidden, s.ignoredPackages.size)
        SettingsCategory.System -> {
            val granted by d.vm.accessGranted.collectAsStateWithLifecycle()
            stringResource(
                when {
                    !granted -> R.string.ui_access_off
                    d.state.listenerConnected -> R.string.ui_access_connected
                    else -> R.string.ui_access_waiting
                }
            )
        }
        SettingsCategory.About -> stringResource(R.string.ui_version, rememberAppVersion())
    }
}

private val SettingsCategory.icon: ImageVector
    get() = when (this) {
        SettingsCategory.Look -> Icons.Rounded.Palette
        SettingsCategory.Turntable -> Icons.Rounded.Album
        SettingsCategory.Lyrics -> Icons.Rounded.Lyrics
        SettingsCategory.Floating -> Icons.Rounded.PictureInPictureAlt
        SettingsCategory.Surfaces -> Icons.Rounded.Widgets
        SettingsCategory.Players -> Icons.Rounded.Apps
        SettingsCategory.System -> Icons.Rounded.Security
        SettingsCategory.About -> Icons.Rounded.Info
    }

/** The option's own icon, as its page shows it */
private val SettingItem.icon: ImageVector
    get() = when (this) {
        SettingItem.Theme -> Icons.Rounded.Palette
        SettingItem.ThemeMode -> Icons.Rounded.BrightnessMedium
        SettingItem.Ambient -> Icons.Rounded.Lightbulb
        SettingItem.Effects -> Icons.Rounded.Bolt
        SettingItem.Speed -> Icons.Rounded.Speed
        SettingItem.Record -> Icons.Rounded.Album
        SettingItem.CoverSize -> Icons.Rounded.PhotoSizeSelectLarge
        SettingItem.Inertia -> Icons.Rounded.Gesture
        SettingItem.Tonearm -> Icons.Rounded.Straighten
        SettingItem.RecordDrag -> Icons.Rounded.TouchApp
        SettingItem.ShowLyrics -> Icons.Rounded.Lyrics
        SettingItem.Sources -> Icons.Rounded.SwapVert
        SettingItem.Translate -> Icons.Rounded.Translate
        SettingItem.Script -> Icons.Rounded.TextFields
        SettingItem.StageSize -> Icons.Rounded.FormatSize
        SettingItem.StageLines -> Icons.Rounded.ViewAgenda
        SettingItem.FloatingLyrics -> Icons.Rounded.PictureInPictureAlt
        SettingItem.FloatingLock -> Icons.Rounded.Lock
        SettingItem.FloatingLines -> Icons.Rounded.ViewAgenda
        SettingItem.FloatingSize -> Icons.Rounded.FormatSize
        SettingItem.FloatingWidth -> Icons.Rounded.WidthWide
        SettingItem.FloatingColor -> Icons.Rounded.FormatColorText
        SettingItem.FloatingBackground -> Icons.Rounded.Opacity
        SettingItem.PinCard -> Icons.Rounded.PushPin
        SettingItem.SpinSurfaces -> Icons.Rounded.Autorenew
        SettingItem.Widget -> Icons.Rounded.Widgets
        SettingItem.HiddenApps -> Icons.Rounded.Visibility
        SettingItem.Access -> Icons.Rounded.NotificationsActive
        SettingItem.Background -> Icons.Rounded.BatteryChargingFull
        SettingItem.KeepScreenOn -> Icons.Rounded.LightMode
        SettingItem.Oled -> Icons.Rounded.Shield
        SettingItem.Haptics -> Icons.Rounded.Vibration
        SettingItem.About -> Icons.Rounded.Info
    }

fun openNotificationSettings(context: Context) {
    val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}
