package com.spindle.vinyl.core

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 *  Every field of [Settings] must survive being saved and loaded. A setting added without its
 *  line in [SettingsCodec.write] or [SettingsCodec.read] silently resets itself; this fails instead.
 */
class SettingsCodecTest {
    private val defaults = Settings()

    /** The values of [s] in constructor order (component1()..componentN()). */
    private fun values(s: Settings): List<Any?> =
        generateSequence(1) { it + 1 }
            .map { n -> Settings::class.java.methods.firstOrNull { it.name == "component$n" } }
            .takeWhile { it != null }
            .map { it!!.invoke(s) }
            .toList()

    private fun build(values: List<Any?>): Settings {
        val ctor = Settings::class.java.constructors.single { it.parameterCount == values.size }
        return ctor.newInstance(*values.toTypedArray()) as Settings
    }

    /** A valid value that differs from [v]: one the loader won't clamp or reject. */
    private fun other(v: Any?): Any = when (v) {
        is Boolean -> !v
        //Inside both 0..1 and the floating text size's range, whichever this field is
        is Float -> if (v > 1f) (if (v == 22f) 24f else 22f) else (if (v == 0.25f) 0.75f else 0.25f)
        is Enum<*> -> v.javaClass.enumConstants!!.first { it != v }
        is String -> if (v == "ja") "ko" else "ja"
        is Set<*> -> setOf("com.example.player")
        else -> error("SettingsCodecTest doesn't know how to vary a ${v?.javaClass}: teach it")
    }

    private fun roundTrip(s: Settings): Settings {
        val prefs = mutablePreferencesOf()
        SettingsCodec.write(prefs, s)
        return SettingsCodec.read(prefs)
    }

    @Test
    fun emptyPreferencesAreTheDefaults() {
        assertEquals(defaults, SettingsCodec.read(mutablePreferencesOf()))
    }

    @Test
    fun defaultsSurvive() {
        assertEquals(defaults, roundTrip(defaults))
    }

    @Test
    fun everyFieldSurvivesOnItsOwn() {
        val base = values(defaults)
        assertEquals("component methods found for every constructor parameter", Settings::class.java.declaredFields.count { !it.isSynthetic && !java.lang.reflect.Modifier.isStatic(it.modifiers) }, base.size)
        for (i in base.indices) {
            val changed = build(base.toMutableList().also { it[i] = other(it[i]) })
            assertNotEquals("field #${i + 1} was varied", defaults, changed)
            assertEquals("field #${i + 1} (${values(changed)[i]}) is saved and loaded", changed, roundTrip(changed))
        }
    }

    @Test
    fun allFieldsSurviveTogether() {
        val changed = build(values(defaults).map(::other))
        assertEquals(changed, roundTrip(changed))
    }
}
