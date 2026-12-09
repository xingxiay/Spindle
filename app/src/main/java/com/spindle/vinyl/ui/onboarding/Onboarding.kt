package com.spindle.vinyl.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Subject
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.BackgroundAccess
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.floating.OverlayPermission
import com.spindle.vinyl.ui.glass.Behind
import com.spindle.vinyl.ui.glass.GlassCard
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.settings.PillButton
import com.spindle.vinyl.ui.settings.openNotificationSettings
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.turntable.SpinDriver
import com.spindle.vinyl.ui.turntable.SpinEngine
import com.spindle.vinyl.ui.turntable.VinylDisc
import com.spindle.vinyl.ui.util.Haptics
import kotlinx.coroutines.delay

/** The guide's pages, in order. Only [Access] has to be done to go on. */
private enum class Page { Welcome, Access, Notify, Background, Extras }

/** What the guide shows live: each tick follows the system's state when the user comes back. */
data class OnboardingState(
    val access: Boolean,
    val notificationsAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val overlayAllowed: Boolean,
)

/**
 *  First run: a record turning slowly over the ambient glow, and a guide a page at a time: what
 *  Spindle does, notification access (the one thing required: Next waits for it, and the guide
 *  moves on by itself once it is on), notifications for the pinned card, keeping it running in the
 *  background (battery optimisation and the maker's auto-launch switch), and the optional extras.
 *  The player comes only with the last page's button ([onFinish]), not as soon as access is on.
 *
 *  [returning]: the guide was finished before and access has since been turned off: it opens at
 *  the access page, and the player comes back as soon as access does.
 */
@Composable
fun OnboardingScreen(
    state: OnboardingState,
    returning: Boolean,
    canAskNotifications: () -> Boolean,
    haptics: Haptics,
    onRequestNotifications: () -> Unit,
    onFinish: () -> Unit,
) {
    //A private platter: the onboarding record never touches the real one's angle
    val engine = remember { SpinEngine(initialAngle = 0f, publish = false) }
    SpinDriver(engine, targetSpeed = 48f, inertia = true)
    var index by rememberSaveable { mutableIntStateOf(if (returning) Page.Access.ordinal else 0) }
    val page = Page.entries[index]
    //Back from Settings with access on: on to the next page by itself, after a beat to see the tick
    LaunchedEffect(state.access, page) {
        if (state.access && page == Page.Access) {
            delay(900)
            index = Page.Notify.ordinal
        }
    }
    val canGoOn = page != Page.Access || state.access
    val go: (Int) -> Unit = { to ->
        haptics.click()
        if (to >= Page.entries.size) onFinish() else index = to.coerceAtLeast(0)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        if (wide) {
            Row(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(0.85f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Record(engine, Modifier.widthIn(max = 420.dp).aspectRatio(1f).padding(12.dp))
                }
                Column(Modifier.weight(1.15f).fillMaxHeight().padding(horizontal = 12.dp)) {
                    Pages(page, state, canAskNotifications, haptics, onRequestNotifications, centered = false, modifier = Modifier.weight(1f))
                    NavBar(index, canGoOn, go)
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                //Big on the welcome page, then out of the way of the steps
                val size by animateDpAsState(if (page == Page.Welcome) 240.dp else 112.dp, tween(500), label = "record")
                Record(engine, Modifier.size(size).padding(top = 8.dp))
                Spacer(Modifier.height(12.dp))
                Pages(
                    page, state, canAskNotifications, haptics, onRequestNotifications, centered = page == Page.Welcome,
                    modifier = Modifier.weight(1f).widthIn(max = 560.dp),
                )
                Box(Modifier.widthIn(max = 560.dp)) { NavBar(index, canGoOn, go) }
            }
        }
    }
}

@Composable
private fun Pages(
    page: Page,
    state: OnboardingState,
    canAskNotifications: () -> Boolean,
    haptics: Haptics,
    onRequestNotifications: () -> Unit,
    centered: Boolean,
    modifier: Modifier,
) {
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            (slideInHorizontally(tween(380)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(380)))
                .togetherWith(slideOutHorizontally(tween(260)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(200)))
        },
        modifier = modifier,
        label = "page",
    ) { p ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (p) {
                Page.Welcome -> WelcomePage(centered)
                Page.Access -> AccessPage(state.access, haptics)
                Page.Notify -> NotifyPage(state.notificationsAllowed, canAskNotifications, haptics, onRequestNotifications)
                Page.Background -> {
                    Heading(stringResource(R.string.ui_page_background_title), stringResource(R.string.ui_page_background_body))
                    BackgroundSteps(state.batteryUnrestricted, haptics)
                }
                Page.Extras -> ExtrasPage(state.overlayAllowed, haptics)
            }
        }
    }
}

// ------------------------------------------------------------------ pages

@Composable
private fun WelcomePage(centered: Boolean) {
    val ambient = LocalAmbient.current
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
        Text(stringResource(R.string.ui_onboarding_eyebrow).uppercase(), style = Eyebrow, color = ambient.accent, textAlign = align)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.ui_onboarding_title),
            style = MaterialTheme.typography.headlineMedium,
            color = ambient.content,
            textAlign = align,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.ui_onboarding_body), style = MaterialTheme.typography.bodyLarge, color = ambient.contentVariant, textAlign = align)
    }
    GlassCard(Modifier.fillMaxWidth(), behind = Behind.Backdrop, thickness = Thickness.UltraThin) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Feature(Icons.Rounded.Album, R.string.ui_feature_vinyl_title, R.string.ui_feature_vinyl_body)
            Feature(Icons.AutoMirrored.Rounded.Subject, R.string.ui_feature_lyrics_title, R.string.ui_feature_lyrics_body)
            Feature(Icons.Rounded.PictureInPicture, R.string.ui_feature_floating_title, R.string.ui_feature_floating_body)
            Feature(Icons.Rounded.Widgets, R.string.ui_feature_surfaces_title, R.string.ui_feature_surfaces_body)
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: Int, body: Int) {
    val ambient = LocalAmbient.current
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(36.dp).background(ambient.accent.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = ambient.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = ambient.content)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun AccessPage(access: Boolean, haptics: Haptics) {
    val context = LocalContext.current
    val ambient = LocalAmbient.current
    Heading(stringResource(R.string.ui_page_access_title), stringResource(R.string.ui_page_access_body))
    Step(
        done = access,
        title = stringResource(R.string.ui_step_access_title),
        body = stringResource(R.string.ui_step_access_body),
        action = stringResource(R.string.ui_step_access_action),
    ) {
        haptics.click()
        ListenerAccess.openSettings(context)
    }
    if (!access) {
        GlassCard(Modifier.fillMaxWidth(), behind = Behind.Backdrop, thickness = Thickness.UltraThin) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.AutoMirrored.Rounded.HelpOutline, null, tint = ambient.content, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ui_help_title), style = MaterialTheme.typography.titleMedium, color = ambient.content)
                    Text(stringResource(R.string.ui_help_body), style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.height(10.dp))
                    PillButton(stringResource(R.string.ui_help_action)) {
                        haptics.click()
                        ListenerAccess.openAppInfo(context)
                    }
                }
            }
        }
    }
    Note(Icons.Rounded.Lock, stringResource(R.string.ui_privacy))
}

@Composable
private fun NotifyPage(allowed: Boolean, canAsk: () -> Boolean, haptics: Haptics, onRequest: () -> Unit) {
    val context = LocalContext.current
    Heading(stringResource(R.string.ui_page_notify_title), stringResource(R.string.ui_page_notify_body))
    Step(
        done = allowed,
        title = stringResource(R.string.ui_step_notify_title),
        body = stringResource(R.string.ui_step_notify_body),
        action = stringResource(R.string.ui_step_notify_action),
    ) {
        haptics.click()
        if (canAsk()) onRequest() else openNotificationSettings(context)
    }
}

/**
 *  Battery optimisation (with a live tick) and the maker's auto-launch page (which apps can't
 *  read: the steps for this maker, and a plain note that it can't be checked). Also in Settings.
 */
@Composable
fun BackgroundSteps(batteryUnrestricted: Boolean, haptics: Haptics) {
    val context = LocalContext.current
    val vendor = remember { BackgroundAccess.vendor() }
    Step(
        done = batteryUnrestricted,
        title = stringResource(R.string.ui_battery_title),
        body = stringResource(R.string.ui_battery_body),
        action = stringResource(R.string.ui_battery_action),
        doneText = stringResource(R.string.ui_battery_done),
        icon = Icons.Rounded.BatteryChargingFull,
    ) {
        haptics.click()
        BackgroundAccess.requestIgnoreBatteryOptimizations(context)
    }
    val body = when (vendor) {
        BackgroundAccess.Vendor.Huawei -> R.string.ui_autostart_body_huawei
        BackgroundAccess.Vendor.Oppo -> R.string.ui_autostart_body_oppo
        BackgroundAccess.Vendor.Xiaomi -> R.string.ui_autostart_body_xiaomi
        BackgroundAccess.Vendor.Vivo -> R.string.ui_autostart_body_vivo
        BackgroundAccess.Vendor.Samsung -> R.string.ui_autostart_body_samsung
        BackgroundAccess.Vendor.Other -> R.string.ui_autostart_body_other
    }
    Step(
        done = false,
        title = stringResource(R.string.ui_autostart_title),
        body = stringResource(body),
        action = stringResource(if (vendor == BackgroundAccess.Vendor.Other) R.string.ui_autostart_action_info else R.string.ui_autostart_action),
        note = stringResource(R.string.ui_autostart_note),
        icon = Icons.Rounded.RestartAlt,
    ) {
        haptics.click()
        BackgroundAccess.openAutostart(context)
    }
    Note(Icons.Rounded.Lock, stringResource(R.string.ui_recents_tip))
}

@Composable
private fun ExtrasPage(overlayAllowed: Boolean, haptics: Haptics) {
    val context = LocalContext.current
    Heading(stringResource(R.string.ui_page_extras_title), stringResource(R.string.ui_page_extras_body))
    Step(
        done = overlayAllowed,
        title = stringResource(R.string.ui_extra_overlay_title),
        body = stringResource(R.string.ui_extra_overlay_body),
        action = stringResource(R.string.ui_extra_overlay_action),
        doneText = stringResource(R.string.ui_extra_overlay_done),
        icon = Icons.Rounded.PictureInPicture,
    ) {
        haptics.click()
        OverlayPermission.openSettings(context)
    }
    Step(
        done = false,
        title = stringResource(R.string.ui_extra_widget_title),
        body = stringResource(R.string.ui_extra_widget_body),
        action = null,
        icon = Icons.Rounded.Widgets,
    ) {}
}

// ------------------------------------------------------------------ parts

@Composable
private fun Heading(title: String, body: String) {
    val ambient = LocalAmbient.current
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = ambient.content, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = ambient.contentVariant)
    }
}

@Composable
private fun Note(icon: ImageVector, text: String) {
    val ambient = LocalAmbient.current
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = ambient.contentVariant, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant)
    }
}

/**
 *  One thing to do, with a tick once it's done. [icon] stands in the circle until then (none: a
 *  dot); [action] null: nothing to press, just information. [note] goes under the button.
 */
@Composable
private fun Step(
    done: Boolean,
    title: String,
    body: String,
    action: String?,
    doneText: String? = null,
    note: String? = null,
    icon: ImageVector? = null,
    onAction: () -> Unit,
) {
    val ambient = LocalAmbient.current
    GlassCard(Modifier.fillMaxWidth(), behind = Behind.Backdrop, thickness = Thickness.Thin) {
        Row(verticalAlignment = Alignment.Top) {
            AnimatedContent(
                targetState = done,
                transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.6f)).togetherWith(fadeOut()) },
                label = "stepDone",
            ) { isDone ->
                Box(
                    Modifier
                        .size(32.dp)
                        .background(if (isDone) ambient.accent else ambient.content.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isDone -> Icon(Icons.Rounded.Check, stringResource(R.string.ui_cd_done), tint = ambient.onAccent, modifier = Modifier.size(20.dp))
                        icon != null -> Icon(icon, null, tint = ambient.content, modifier = Modifier.size(18.dp))
                        else -> Box(Modifier.size(8.dp).background(ambient.content, CircleShape))
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = ambient.content)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, modifier = Modifier.padding(top = 2.dp))
                if (done) {
                    Text(
                        doneText ?: stringResource(R.string.ui_step_done),
                        style = MaterialTheme.typography.labelLarge,
                        color = ambient.accent,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else if (action != null) {
                    Spacer(Modifier.height(12.dp))
                    PillButton(action, onAction)
                }
                if (note != null) {
                    Text(note, style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant.copy(alpha = 0.8f), modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
    }
}

/** Back, where we are (dots), and Next / Start listening; Next waits on the access page until access is on. */
@Composable
private fun NavBar(index: Int, canGoOn: Boolean, go: (Int) -> Unit) {
    val ambient = LocalAmbient.current
    val last = index == Page.entries.lastIndex
    val progress = stringResource(R.string.ui_onboarding_progress, index + 1, Page.entries.size)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (!canGoOn) {
            Text(
                stringResource(R.string.ui_onboarding_need_access),
                style = MaterialTheme.typography.bodySmall,
                color = ambient.contentVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (index > 0) NavButton(stringResource(R.string.ui_onboarding_back), filled = false, enabled = true) { go(index - 1) }
            }
            Row(
                Modifier.semantics { contentDescription = progress },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in Page.entries.indices) {
                    val w by animateDpAsState(if (i == index) 18.dp else 6.dp, label = "dot")
                    Box(
                        Modifier
                            .height(6.dp)
                            .width(w)
                            .background(if (i <= index) ambient.accent else ambient.content.copy(alpha = 0.2f), RoundedCornerShape(50))
                    )
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                NavButton(
                    stringResource(if (last) R.string.ui_onboarding_start else R.string.ui_onboarding_next),
                    filled = true,
                    enabled = canGoOn,
                ) { go(index + 1) }
            }
        }
    }
}

@Composable
private fun NavButton(text: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ambient = LocalAmbient.current
    val bg = when {
        !filled -> ambient.content.copy(alpha = 0.08f)
        enabled -> ambient.accent
        else -> ambient.content.copy(alpha = 0.12f)
    }
    val fg = when {
        !filled -> ambient.content
        enabled -> ambient.onAccent
        else -> ambient.content.copy(alpha = 0.4f)
    }
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = fg,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    )
}

@Composable
private fun Record(engine: SpinEngine, modifier: Modifier) {
    VinylDisc(
        angle = { engine.angle },
        style = DiscStyle.Classic,
        art = null,
        artKey = null,
        labelText = stringResource(R.string.ui_label_brand),
        labelSubText = stringResource(R.string.ui_label_rpm, "33⅓"),
        modifier = modifier,
    )
}
