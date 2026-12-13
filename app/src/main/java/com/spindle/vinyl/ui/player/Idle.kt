package com.spindle.vinyl.ui.player

import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.ui.glass.LocalEffects
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.R
import com.spindle.vinyl.ui.SpindleViewModel.Reconnect
import com.spindle.vinyl.ui.color
import com.spindle.vinyl.ui.message
import com.spindle.vinyl.ui.glass.liquidGlass
import com.spindle.vinyl.ui.glass.frosted
import com.spindle.vinyl.ui.glass.GROW_ON_PRESS
import com.spindle.vinyl.ui.glass.Thickness
import com.spindle.vinyl.ui.theme.Eyebrow
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.util.Haptics
import com.spindle.vinyl.ui.util.MusicApp
import com.spindle.vinyl.ui.util.Packages
import com.spindle.vinyl.ui.util.rememberAppIcon

/** Nothing playing: say so, offer to resume the last player, or open one. [reconnect]: how a reconnect (started by Resume) is going. */
@Composable
fun IdlePanel(
    connected: Boolean,
    reconnect: Reconnect,
    apps: List<MusicApp>,
    haptics: Haptics,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
) {
    val ambient = LocalAmbient.current
    val context = LocalContext.current
    Column(modifier, horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
        Text(
            stringResource(R.string.ui_nothing_playing),
            style = MaterialTheme.typography.headlineSmall,
            color = ambient.content,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )
        val status = reconnect.message()
        Text(
            stringResource(status ?: if (connected) R.string.ui_nothing_playing_hint else R.string.ui_connecting),
            style = MaterialTheme.typography.bodyMedium,
            color = if (status != null) reconnect.color() else ambient.contentVariant,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(20.dp))
        val interaction = remember { MutableInteractionSource() }
        val grows = LocalEffects.current == Effects.Quality
        Row(
            Modifier
                .height(60.dp)
                .liquidGlass(30.dp, body = { ambient.accent.copy(alpha = 0.22f) }, interactionSource = interaction)
                //Liquid glass (Quality) answers the press by growing; a ripple elsewhere
                .then(if (grows) Modifier else Modifier.clip(RoundedCornerShape(30.dp)))
                .clickable(interaction, if (grows) null else ripple(), role = Role.Button) { haptics.confirm(); onResume() }
                .padding(horizontal = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.PlayArrow, null, tint = ambient.content, modifier = Modifier.size(28.dp))
            Text(stringResource(R.string.ui_resume), style = MaterialTheme.typography.titleMedium, color = ambient.content)
        }
        if (apps.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            Text(
                stringResource(R.string.ui_open_music_app).uppercase(),
                style = Eyebrow,
                color = ambient.contentVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            LazyRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, if (centered && apps.size <= 4) Alignment.CenterHorizontally else Alignment.Start),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                items(apps, key = { it.packageName }) { app ->
                    AppTile(app) {
                        haptics.click()
                        Packages.launch(context, app.packageName)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppTile(app: MusicApp, onClick: () -> Unit) {
    val ambient = LocalAmbient.current
    val icon = rememberAppIcon(app.packageName)
    val interaction = remember { MutableInteractionSource() }
    val grows = LocalEffects.current == Effects.Quality
    Column(
        Modifier
            .width(84.dp)
            .frosted(RoundedCornerShape(22.dp), thickness = Thickness.UltraThin, interactionSource = interaction, grow = GROW_ON_PRESS)
            .then(if (grows) Modifier else Modifier.clip(RoundedCornerShape(22.dp)))
            .clickable(interaction, if (grows) null else ripple(), role = Role.Button, onClickLabel = app.label, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) Image(icon, null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
        else Icon(Icons.Rounded.MusicNote, null, tint = ambient.content, modifier = Modifier.size(44.dp))
        Text(
            app.label,
            style = MaterialTheme.typography.labelMedium,
            color = ambient.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
