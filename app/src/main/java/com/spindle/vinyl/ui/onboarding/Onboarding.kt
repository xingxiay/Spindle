package com.spindle.vinyl.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.ListenerAccess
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

/**
 *  First run: a record turning slowly over the ambient glow, and the two permissions the app
 *  needs, each with a live tick. The app moves on to the player by itself once access is on.
 */
@Composable
fun OnboardingScreen(
    notificationsAllowed: Boolean,
    canAskNotifications: () -> Boolean,
    haptics: Haptics,
    onRequestNotifications: () -> Unit,
) {
    //A private platter: the onboarding record never touches the real one's angle
    val engine = remember { SpinEngine(initialAngle = 0f, publish = false) }
    SpinDriver(engine, targetSpeed = 48f, inertia = true)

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
                Box(Modifier.weight(0.9f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Record(engine, Modifier.aspectRatio(1f).padding(12.dp))
                }
                Column(
                    Modifier
                        .weight(1.1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Headline(centered = false)
                    Steps(notificationsAllowed, canAskNotifications, haptics, onRequestNotifications)
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Record(engine, Modifier.widthIn(max = 300.dp).fillMaxWidth(0.72f).aspectRatio(1f).padding(top = 12.dp))
                Spacer(Modifier.height(4.dp))
                Headline(centered = true)
                Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Steps(notificationsAllowed, canAskNotifications, haptics, onRequestNotifications)
                }
            }
        }
    }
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

@Composable
private fun Headline(centered: Boolean) {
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
}

@Composable
private fun Steps(notificationsAllowed: Boolean, canAskNotifications: () -> Boolean, haptics: Haptics, onRequestNotifications: () -> Unit) {
    val context = LocalContext.current
    val ambient = LocalAmbient.current
    Step(
        number = 1,
        done = false,
        title = stringResource(R.string.ui_step_access_title),
        body = stringResource(R.string.ui_step_access_body),
        action = stringResource(R.string.ui_step_access_action),
    ) {
        haptics.click()
        ListenerAccess.openSettings(context)
    }
    Step(
        number = 2,
        done = notificationsAllowed,
        title = stringResource(R.string.ui_step_notify_title),
        body = stringResource(R.string.ui_step_notify_body),
        action = stringResource(R.string.ui_step_notify_action),
    ) {
        haptics.click()
        if (canAskNotifications()) onRequestNotifications() else openNotificationSettings(context)
    }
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
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Lock, null, tint = ambient.contentVariant, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.ui_privacy), style = MaterialTheme.typography.bodySmall, color = ambient.contentVariant)
    }
}

@Composable
private fun Step(number: Int, done: Boolean, title: String, body: String, action: String, onAction: () -> Unit) {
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
                    if (isDone) Icon(Icons.Rounded.Check, stringResource(R.string.ui_cd_done), tint = ambient.onAccent, modifier = Modifier.size(20.dp))
                    else Text(number.toString(), style = MaterialTheme.typography.labelLarge, color = ambient.content)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = ambient.content)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = ambient.contentVariant, modifier = Modifier.padding(top = 2.dp))
                if (!done) {
                    Spacer(Modifier.height(12.dp))
                    PillButton(action, onAction)
                } else {
                    Text(
                        stringResource(R.string.ui_step_done),
                        style = MaterialTheme.typography.labelLarge,
                        color = ambient.accent,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}
