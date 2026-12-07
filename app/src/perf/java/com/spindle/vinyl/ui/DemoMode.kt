package com.spindle.vinyl.ui

import android.content.Context
import android.content.Intent
import com.spindle.vinyl.core.Effects
import com.spindle.vinyl.core.SettingsOverride
import com.spindle.vinyl.core.Skin

/**
 *  The perf build's measuring hook: `--es effects Quality|Balanced|Smooth|Auto` and
 *  `--es skin Album|Noir|Walnut|Ivory|Aurora|Neon` draw the screen with those settings until the
 *  process ends or the next launch without them. The saved settings are never written.
 */
@Suppress("UNUSED_PARAMETER")
object DemoMode {
    fun handle(context: Context, intent: Intent?) {
        val effects = intent?.getStringExtra("effects")?.let { n -> Effects.entries.firstOrNull { it.name.equals(n, ignoreCase = true) } }
        val skin = intent?.getStringExtra("skin")?.let { n -> Skin.entries.firstOrNull { it.name.equals(n, ignoreCase = true) } }
        SettingsOverride.transform = if (effects == null && skin == null) null else { s ->
            s.copy(effects = effects ?: s.effects, skin = skin ?: s.skin)
        }
    }

    fun handleBurnIn(context: Context, intent: Intent?) {}
}
