/*
 * The Triple-DES variant QQ Music encrypts QRC lyrics with, ported to Kotlin from
 * Lyricify Lyrics Helper (Lyricify.Lyrics.Helper/Decrypter/Qrc/DESHelper.cs and Decrypter.cs),
 * https://github.com/WXRIW/Lyricify-Lyrics-Helper
 *
 * Copyright 2023 XY Wang, WXRIW
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Changes: translated from C# to Kotlin; encryption kept only for tests; errors return null.
 */
package com.spindle.vinyl.lyrics

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException

/**
 *  QQ Music's QRC lyrics come as hex: Triple-DES (EDE, a fixed key) over zlib-deflated UTF-8 text.
 *  The DES is not the standard one (it reads its 32-bit words little-endian, and two S-box entries
 *  differ), so javax.crypto can't do it: this is QQ's own, as every QRC reader carries it.
 */
internal object QrcCipher {
    private val KEY = "!@#)(*\$%123ZXC!@!@#)(NHL".toByteArray(Charsets.US_ASCII)
    private const val ENCRYPT = 1
    private const val DECRYPT = 0
    /** Lyrics are a few KB; anything this big is not lyrics */
    private const val MAX_TEXT_BYTES = 2 shl 20

    /** The text inside [hex], or null when it isn't QRC this can read. */
    fun decrypt(hex: String): String? {
        val data = fromHex(hex.trim()) ?: return null
        if (data.isEmpty() || data.size % 8 != 0) return null
        val schedule = tripleSchedule(DECRYPT)
        val plain = ByteArray(data.size)
        val block = ByteArray(8)
        val out = ByteArray(8)
        for (i in data.indices step 8) {
            System.arraycopy(data, i, block, 0, 8)
            tripleCrypt(block, out, schedule)
            System.arraycopy(out, 0, plain, i, 8)
        }
        return try {
            InflaterInputStream(ByteArrayInputStream(plain)).use { input ->
                val sink = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                    if (sink.size() > MAX_TEXT_BYTES) return null
                }
                sink.toString(Charsets.UTF_8.name()).removePrefix("﻿")
            }
        } catch (e: ZipException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    /** The inverse of [decrypt] (tests build their samples with it). */
    fun encrypt(text: String): String {
        val z = ByteArrayOutputStream()
        DeflaterOutputStream(z, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        val raw = z.toByteArray()
        val data = raw.copyOf((raw.size + 7) / 8 * 8)
        val schedule = tripleSchedule(ENCRYPT)
        val sb = StringBuilder(data.size * 2)
        val block = ByteArray(8)
        val out = ByteArray(8)
        for (i in data.indices step 8) {
            System.arraycopy(data, i, block, 0, 8)
            tripleCrypt(block, out, schedule)
            for (b in out) sb.append("%02X".format(b.toInt() and 0xff))
        }
        return sb.toString()
    }

    private fun fromHex(s: String): ByteArray? {
        if (s.length % 2 != 0) return null
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(s[2 * i], 16)
            val lo = Character.digit(s[2 * i + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    // ---- QQ's DES ----

    private fun bitnum(a: ByteArray, off: Int, b: Int, c: Int): Int =
        (((a[off + b / 32 * 4 + 3 - b % 32 / 8].toInt() and 0xff) ushr (7 - (b % 8))) and 0x01) shl c

    private fun bitnumIntR(a: Int, b: Int, c: Int): Int = ((a ushr (31 - b)) and 0x00000001) shl c

    private fun bitnumIntL(a: Int, b: Int, c: Int): Int = ((a shl b) and 0x80000000.toInt()) ushr c

    private fun sboxBit(a: Int): Int = (a and 0x20) or ((a and 0x1f) shr 1) or ((a and 0x01) shl 4)

    private val SBOX1 = intArrayOf(
        14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7,
        0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8,
        4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0,
        15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13,
    )
    private val SBOX2 = intArrayOf(
        15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10,
        3, 13, 4, 7, 15, 2, 8, 15, 12, 0, 1, 10, 6, 9, 11, 5,
        0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15,
        13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9,
    )
    private val SBOX3 = intArrayOf(
        10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8,
        13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1,
        13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7,
        1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12,
    )
    private val SBOX4 = intArrayOf(
        7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15,
        13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9,
        10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4,
        3, 15, 0, 6, 10, 10, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14,
    )
    private val SBOX5 = intArrayOf(
        2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9,
        14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6,
        4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14,
        11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3,
    )
    private val SBOX6 = intArrayOf(
        12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11,
        10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8,
        9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6,
        4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13,
    )
    private val SBOX7 = intArrayOf(
        4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1,
        13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6,
        1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2,
        6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12,
    )
    private val SBOX8 = intArrayOf(
        13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7,
        1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2,
        7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8,
        2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11,
    )

    private val KEY_RND_SHIFT = intArrayOf(1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1)
    private val KEY_PERM_C = intArrayOf(56, 48, 40, 32, 24, 16, 8, 0, 57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18, 10, 2, 59, 51, 43, 35)
    private val KEY_PERM_D = intArrayOf(62, 54, 46, 38, 30, 22, 14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 60, 52, 44, 36, 28, 20, 12, 4, 27, 19, 11, 3)
    private val KEY_COMPRESSION = intArrayOf(
        13, 16, 10, 23, 0, 4, 2, 27, 14, 5, 20, 9, 22, 18, 11, 3, 25, 7, 15, 6, 26, 19, 12, 1,
        40, 51, 30, 36, 46, 54, 29, 39, 50, 44, 32, 47, 43, 48, 38, 55, 33, 52, 45, 41, 49, 35, 28, 31,
    )

    /** The 16 round keys (6 bytes each) for the 8-byte key at [key]+[off] */
    private fun keySchedule(key: ByteArray, off: Int, mode: Int): Array<ByteArray> {
        val schedule = Array(16) { ByteArray(6) }
        var c = 0
        var d = 0
        run {
            var j = 31
            for (i in 0 until 28) { c = c or bitnum(key, off, KEY_PERM_C[i], j); j-- }
        }
        run {
            var j = 31
            for (i in 0 until 28) { d = d or bitnum(key, off, KEY_PERM_D[i], j); j-- }
        }
        for (i in 0 until 16) {
            val s = KEY_RND_SHIFT[i]
            c = ((c shl s) or (c ushr (28 - s))) and 0xfffffff0.toInt()
            d = ((d shl s) or (d ushr (28 - s))) and 0xfffffff0.toInt()
            val gen = if (mode == DECRYPT) 15 - i else i
            val k = schedule[gen]
            for (j in 0 until 24) k[j / 8] = (k[j / 8].toInt() or bitnumIntR(c, KEY_COMPRESSION[j], 7 - (j % 8))).toByte()
            for (j in 24 until 48) k[j / 8] = (k[j / 8].toInt() or bitnumIntR(d, KEY_COMPRESSION[j] - 27, 7 - (j % 8))).toByte()
        }
        return schedule
    }

    private fun ip(state: IntArray, input: ByteArray) {
        var s0 = 0
        var s1 = 0
        //Columns of the 8x8 bit matrix, odd bits into the first word and even into the second
        val order = intArrayOf(57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3, 61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7)
        for ((n, b) in order.withIndex()) {
            s0 = s0 or bitnum(input, 0, b, 31 - n)
            s1 = s1 or bitnum(input, 0, b - 1, 31 - n)
        }
        state[0] = s0
        state[1] = s1
    }

    private fun invIp(state: IntArray, out: ByteArray) {
        //Output byte for bit row r (0..7): QQ's layout puts row 0 in byte 3, row 4 in byte 7
        val byteOf = intArrayOf(3, 2, 1, 0, 7, 6, 5, 4)
        for (r in 0 until 8) {
            val b = 7 - r
            out[byteOf[r]] = (
                bitnumIntR(state[1], b, 7) or bitnumIntR(state[0], b, 6) or
                    bitnumIntR(state[1], b + 8, 5) or bitnumIntR(state[0], b + 8, 4) or
                    bitnumIntR(state[1], b + 16, 3) or bitnumIntR(state[0], b + 16, 2) or
                    bitnumIntR(state[1], b + 24, 1) or bitnumIntR(state[0], b + 24, 0)
                ).toByte()
        }
    }

    private fun f(stateIn: Int, key: ByteArray): Int {
        val state = stateIn
        val t1 = bitnumIntL(state, 31, 0) or ((state and 0xf0000000.toInt()) ushr 1) or bitnumIntL(state, 4, 5) or
            bitnumIntL(state, 3, 6) or ((state and 0x0f000000) ushr 3) or bitnumIntL(state, 8, 11) or
            bitnumIntL(state, 7, 12) or ((state and 0x00f00000) ushr 5) or bitnumIntL(state, 12, 17) or
            bitnumIntL(state, 11, 18) or ((state and 0x000f0000) ushr 7) or bitnumIntL(state, 16, 23)
        val t2 = bitnumIntL(state, 15, 0) or ((state and 0x0000f000) shl 15) or bitnumIntL(state, 20, 5) or
            bitnumIntL(state, 19, 6) or ((state and 0x00000f00) shl 13) or bitnumIntL(state, 24, 11) or
            bitnumIntL(state, 23, 12) or ((state and 0x000000f0) shl 11) or bitnumIntL(state, 28, 17) or
            bitnumIntL(state, 27, 18) or ((state and 0x0000000f) shl 9) or bitnumIntL(state, 0, 23)
        val l0 = ((t1 ushr 24) and 0xff) xor (key[0].toInt() and 0xff)
        val l1 = ((t1 ushr 16) and 0xff) xor (key[1].toInt() and 0xff)
        val l2 = ((t1 ushr 8) and 0xff) xor (key[2].toInt() and 0xff)
        val l3 = ((t2 ushr 24) and 0xff) xor (key[3].toInt() and 0xff)
        val l4 = ((t2 ushr 16) and 0xff) xor (key[4].toInt() and 0xff)
        val l5 = ((t2 ushr 8) and 0xff) xor (key[5].toInt() and 0xff)
        val s = (SBOX1[sboxBit(l0 ushr 2)] shl 28) or
            (SBOX2[sboxBit(((l0 and 0x03) shl 4) or (l1 ushr 4))] shl 24) or
            (SBOX3[sboxBit(((l1 and 0x0f) shl 2) or (l2 ushr 6))] shl 20) or
            (SBOX4[sboxBit(l2 and 0x3f)] shl 16) or
            (SBOX5[sboxBit(l3 ushr 2)] shl 12) or
            (SBOX6[sboxBit(((l3 and 0x03) shl 4) or (l4 ushr 4))] shl 8) or
            (SBOX7[sboxBit(((l4 and 0x0f) shl 2) or (l5 ushr 6))] shl 4) or
            SBOX8[sboxBit(l5 and 0x3f)]
        return bitnumIntL(s, 15, 0) or bitnumIntL(s, 6, 1) or bitnumIntL(s, 19, 2) or
            bitnumIntL(s, 20, 3) or bitnumIntL(s, 28, 4) or bitnumIntL(s, 11, 5) or
            bitnumIntL(s, 27, 6) or bitnumIntL(s, 16, 7) or bitnumIntL(s, 0, 8) or
            bitnumIntL(s, 14, 9) or bitnumIntL(s, 22, 10) or bitnumIntL(s, 25, 11) or
            bitnumIntL(s, 4, 12) or bitnumIntL(s, 17, 13) or bitnumIntL(s, 30, 14) or
            bitnumIntL(s, 9, 15) or bitnumIntL(s, 1, 16) or bitnumIntL(s, 7, 17) or
            bitnumIntL(s, 23, 18) or bitnumIntL(s, 13, 19) or bitnumIntL(s, 31, 20) or
            bitnumIntL(s, 26, 21) or bitnumIntL(s, 2, 22) or bitnumIntL(s, 8, 23) or
            bitnumIntL(s, 18, 24) or bitnumIntL(s, 12, 25) or bitnumIntL(s, 29, 26) or
            bitnumIntL(s, 5, 27) or bitnumIntL(s, 21, 28) or bitnumIntL(s, 10, 29) or
            bitnumIntL(s, 3, 30) or bitnumIntL(s, 24, 31)
    }

    private fun crypt(input: ByteArray, output: ByteArray, key: Array<ByteArray>) {
        val state = IntArray(2)
        ip(state, input)
        for (idx in 0 until 15) {
            val t = state[1]
            state[1] = f(state[1], key[idx]) xor state[0]
            state[0] = t
        }
        state[0] = f(state[1], key[15]) xor state[0]
        invIp(state, output)
    }

    private fun tripleSchedule(mode: Int): Array<Array<ByteArray>> =
        if (mode == ENCRYPT) arrayOf(keySchedule(KEY, 0, ENCRYPT), keySchedule(KEY, 8, DECRYPT), keySchedule(KEY, 16, ENCRYPT))
        else arrayOf(keySchedule(KEY, 16, DECRYPT), keySchedule(KEY, 8, ENCRYPT), keySchedule(KEY, 0, DECRYPT))

    private fun tripleCrypt(input: ByteArray, output: ByteArray, schedule: Array<Array<ByteArray>>) {
        val tmp = ByteArray(8)
        crypt(input, tmp, schedule[0])
        val tmp2 = ByteArray(8)
        crypt(tmp, tmp2, schedule[1])
        crypt(tmp2, output, schedule[2])
    }
}
