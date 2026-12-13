package com.spindle.vinyl.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class QrcCipherTest {
    @Test
    fun roundTrip() {
        val text = "<?xml version=\"1.0\"?><Lyric_1 LyricContent=\"[1000,2000]la(1000,500)la(1500,500)\"/>"
        assertEquals(text, QrcCipher.decrypt(QrcCipher.encrypt(text)))
    }

    @Test
    fun notQrc() {
        assertNull(QrcCipher.decrypt("zz"))
        assertNull(QrcCipher.decrypt("0011"))
        assertNull(QrcCipher.decrypt("00112233445566778899AABBCCDDEEFF"))
    }

    /** A real answer from QQ Music, when one is given (QRC_SAMPLE=path to its hex): prints only its shape */
    @Test
    fun liveSample() {
        val path = System.getenv("QRC_SAMPLE") ?: return
        val text = QrcCipher.decrypt(File(path).readText())
        assertNotNull(text)
        val masked = text!!.take(400).replace(Regex("[^\\[\\]()<>=\"0-9,.:/ \\n_A-Za-z]"), "X").replace(Regex("[A-Za-z]{2,}"), { m -> if (m.value in setOf("xml", "version", "encoding", "QrcInfos", "QrcHeadInfo", "LyricInfo", "LyricCount", "LyricType", "LyricContent", "Lyric", "SaveTime", "Version")) m.value else "w" })
        println("QRC_SAMPLE decrypted, ${text.length} chars:\n$masked")
    }
}
