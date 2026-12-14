package com.headswap.desk
import java.io.ByteArrayOutputStream

object Hex {
    fun compact(b: ByteArray, max: Int = 256): String {
        val n = minOf(b.size, max)
        val sb = StringBuilder(n * 3)
        for (i in 0 until n) {
            if (i > 0) sb.append(' ')
            sb.append("%02X".format(b[i].toInt() and 0xFF))
        }
        if (b.size > n) sb.append(" ...(+${b.size - n})")
        return sb.toString()
    }

    /** Классический дамп 16 байт в строке, первые max байт. */
    fun dump(b: ByteArray, max: Int = 256): String {
        val n = minOf(b.size, max)
        val sb = StringBuilder()
        var o = 0
        while (o < n) {
            val l = minOf(16, n - o)
            sb.append("%04X  ".format(o))
            for (i in 0 until 16) {
                if (i < l) sb.append("%02X ".format(b[o + i].toInt() and 0xFF)) else sb.append("   ")
                if (i == 7) sb.append(' ')
            }
            sb.append(" |")
            for (i in 0 until l) {
                val c = b[o + i].toInt() and 0xFF
                sb.append(if (c in 0x20..0x7E) c.toChar() else '.')
            }
            sb.append('|')
            o += l
            if (o < n) sb.append('\n')
        }
        if (b.size > n) sb.append("\n... еще ${b.size - n} байт")
        return sb.toString()
    }
}

/** Работа с H.264 Annex-B. */
object AnnexB {
    private val SC4 = byteArrayOf(0, 0, 0, 1)

    /** Позиции стартовых кодов: (начало кода, длина кода 3 или 4). */
    private fun startCodes(d: ByteArray): List<IntArray> {
        val res = ArrayList<IntArray>()
        var i = 0
        while (i + 2 < d.size) {
            if (d[i].toInt() == 0 && d[i + 1].toInt() == 0) {
                if (d[i + 2].toInt() == 1) {
                    val s = if (i > 0 && d[i - 1].toInt() == 0 && (res.isEmpty() || res.last()[0] + res.last()[1] <= i - 1)) i - 1 else i
                    res.add(intArrayOf(s, i + 3 - s))
                    i += 3
                    continue
                }
            }
            i++
        }
        return res
    }

    /** Все стартовые коды приводятся к 4-байтным 00 00 00 01. Данные без стартовых кодов возвращаются как есть. */
    fun normalize(d: ByteArray): ByteArray {
        val sc = startCodes(d)
        if (sc.isEmpty() || sc.all { it[1] == 4 }) return d
        val out = ByteArrayOutputStream(d.size + sc.size)
        if (sc[0][0] > 0) out.write(d, 0, sc[0][0])
        for ((idx, s) in sc.withIndex()) {
            out.write(SC4)
            val from = s[0] + s[1]
            val to = if (idx + 1 < sc.size) sc[idx + 1][0] else d.size
            out.write(d, from, to - from)
        }
        return out.toByteArray()
    }

    /** NAL-типы (nal_unit_type) в порядке следования. */
    fun nalTypes(d: ByteArray): List<Int> {
        val res = ArrayList<Int>()
        for (s in startCodes(d)) {
            val p = s[0] + s[1]
            if (p < d.size) res.add(d[p].toInt() and 0x1F)
        }
        return res
    }

    fun startsWithSps(d: ByteArray) = nalTypes(d).firstOrNull() == 7

    /**
     * Минимальный level_idc H.264 для кадра w x h при 30 fps по MaxFS: 31 до 720p (3600 MB), 40 до 8192 MB (1080p),
     * 42 до 8704 MB (2240x976 = 8540), 50 до 22080 MB (2560x1440 = 14400), выше 51.
     */
    fun levelFor(w: Int, h: Int): Int {
        val mb = ((w + 15) / 16) * ((h + 15) / 16)
        return when {
            mb <= 3600 -> 31
            mb <= 8192 -> 40
            mb <= 8704 -> 42
            mb <= 22080 -> 50
            else -> 51
        }
    }

    /**
     * Подпись SPS Exynos (c2.exynos: Baseline, constraints 0x00, level_idc 52) старые ГУ CarLife не декодируют,
     * экран остаётся чёрным (Desay G6S, Samsung A55). Приводим к подписи c2.qti: constraint_set0 = 1, level по размеру.
     * Трогаем только SPS с level_idc > 41 (для наших размеров это ошибочная подпись), остальные отдаём как есть.
     * Байты profile/constraints/level идут сразу за заголовком NAL, эмуляционных 0x03 перед ними нет, а новые значения
     * (constraints 0x80, level >= 31) пару 00 00 не образуют. Возвращает исходный массив, если менять нечего.
     */
    fun fixSps(d: ByteArray, w: Int, h: Int): ByteArray {
        var out = d
        for (s in startCodes(d)) {
            val p = s[0] + s[1]
            if (p + 3 >= d.size || (d[p].toInt() and 0x1F) != 7) continue
            val profile = d[p + 1].toInt() and 0xFF
            val level = d[p + 3].toInt() and 0xFF
            if (level <= 41) continue
            val cons = if (profile == 66) (d[p + 2].toInt() or 0x80).toByte() else d[p + 2]
            val lvl = levelFor(w, h).toByte()
            // c2.qti на 2240x976 уже пишет 0x80/42: копия без изменений ломала поиск отличий в withFixedSps
            if (cons == d[p + 2] && lvl == d[p + 3]) continue
            if (out === d) out = d.copyOf()
            out[p + 2] = cons
            out[p + 3] = lvl
        }
        return out
    }

    fun glue(a: ByteArray, b: ByteArray): ByteArray {
        val r = ByteArray(a.size + b.size)
        System.arraycopy(a, 0, r, 0, a.size)
        System.arraycopy(b, 0, r, a.size, b.size)
        return r
    }
}
