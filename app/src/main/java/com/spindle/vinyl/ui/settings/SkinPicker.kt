package com.spindle.vinyl.ui.settings

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spindle.vinyl.core.DiscStyle
import com.spindle.vinyl.core.Skin
import com.spindle.vinyl.ui.player.SkinRoom
import com.spindle.vinyl.ui.theme.LocalAmbient
import com.spindle.vinyl.ui.theme.PaletteColors
import com.spindle.vinyl.ui.theme.PreviewTheme
import com.spindle.vinyl.ui.theme.look
import com.spindle.vinyl.ui.theme.title
import com.spindle.vinyl.ui.theme.typographyFor
import com.spindle.vinyl.ui.turntable.DeckScene
import com.spindle.vinyl.ui.turntable.WoodTexture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.spindle.vinyl.ui.util.Haptics

/** What the previews show: the song playing now, on the user's own record */
class PreviewRecord(
    val art: Bitmap?,
    val artImage: ImageBitmap?,
    val artKey: String?,
    val palette: PaletteColors,
    val style: DiscStyle,
    val label: Float,
    /** The real platter's angle, so the chosen look's record turns with the music */
    val angle: () -> Float,
)

/**
 *  Every skin as a small, real scene: its room, plinth, tonearm and the current record, drawn by
 *  the same code as the player in that skin's colours and type. Three to a row.
 */
@Composable
fun SkinPicker(selected: Skin, record: PreviewRecord, albumDark: Boolean, haptics: Haptics, onSelect: (Skin) -> Unit) {
    //Grow the walnut now, so choosing Walnut shows wood at once
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { WoodTexture.obtain() } }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp)
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Skin.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { skin ->
                    SkinCard(
                        skin = skin,
                        selected = skin == selected,
                        record = record,
                        albumDark = albumDark,
                        onClick = {
                            if (skin != selected) {
                                haptics.segment()
                                onSelect(skin)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SkinCard(skin: Skin, selected: Boolean, record: PreviewRecord, albumDark: Boolean, onClick: () -> Unit, modifier: Modifier) {
    //The app's own accent marks the choice, whatever the card looks like
    val app = LocalAmbient.current
    val ring by animateFloatAsState(if (selected) 1f else 0f, label = "skinRing")
    val shape = RoundedCornerShape(20.dp)
    val name = stringResource(skin.title)
    Box(
        modifier
            .aspectRatio(0.78f)
            //Each card is a whole scene (room, plinth, wood, arm, record): rasterised once into a
            //layer, scrolling Settings only moves six textures instead of redrawing six turntables
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .clip(shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
    ) {
        PreviewTheme(skin.look(albumDark), record.palette) {
            val ambient = LocalAmbient.current
            //Painted with the skin's base first, as the app's window is
            Box(Modifier.matchParentSize().background(ambient.base))
            SkinRoom(skin, record.art, record.artKey, strength = 1f, drifting = false, modifier = Modifier.matchParentSize())
            DeckScene(
                //Only the chosen one turns: one live record is enough to show it's real
                angle = if (selected) record.angle else { { 24f } },
                style = record.style,
                art = record.artImage,
                artKey = record.artKey,
                label = { record.label },
                armRoom = { 1f },
                arm = { 0.3f },
                lift = { 0f },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(start = 6.dp, end = 6.dp, top = 8.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f),
            )
            //The name in the skin's own type, on a little shade so it reads on any room
            Text(
                name,
                style = typographyFor(skin).labelLarge,
                color = ambient.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .drawWithCache {
                        val shade = Brush.verticalGradient(listOf(Color.Transparent, ambient.base.copy(alpha = 0.7f)))
                        onDrawBehind { drawRect(shade) }
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(app.accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = app.onAccent, modifier = Modifier.size(16.dp))
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .border((1 + 1.5f * ring).dp, if (selected) app.accent else app.content.copy(alpha = 0.14f), shape)
        )
    }
}
