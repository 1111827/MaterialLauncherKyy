package com.kyy.launcher

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Выделение рисунка значка, перенесённое из CherryPick Icons (IconBitmapProcessor и AutoGlyphTone, GPL-3.0):
 * преобладающий цвет считается плашкой и убирается, а рисунок сохраняет внутренние детали.
 * [tint] == null — свои цвета (обычный вид), иначе рельеф этим цветом (прозрачные и тонированные).
 */
internal fun extractGlyph(source: Bitmap, tint: Int?): Pair<Bitmap, Int> {
    val src = if (source.config == Bitmap.Config.ARGB_8888) source else source.copy(Bitmap.Config.ARGB_8888, false)
    val w = src.width
    val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)

    fun key(p: Int) = ((p ushr 19 and 31) shl 10) or ((p ushr 11 and 31) shl 5) or (p ushr 3 and 31)
    val buckets = IntArray(32768)
    var opaque = 0
    for (p in px) if (p ushr 24 >= 180) { buckets[key(p)]++; opaque++ }
    var top = 0
    for (i in buckets.indices) if (buckets[i] > buckets[top]) top = i
    var r = 0L
    var g = 0L
    var b = 0L
    var n = 0
    for (p in px) if (p ushr 24 >= 180 && key(p) == top) {
        r += p ushr 16 and 255; g += p ushr 8 and 255; b += p and 255; n++
    }
    val bg = if (n == 0) intArrayOf(0, 0, 0) else intArrayOf((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    fun distance(p: Int): Float {
        val dr = (p ushr 16 and 255) - bg[0]
        val dg = (p ushr 8 and 255) - bg[1]
        val db = (p and 255) - bg[2]
        return sqrt((dr * dr + dg * dg + db * db).toFloat())
    }
    var far = 0f
    for (p in px) if (p ushr 24 >= 180) far = max(far, distance(p))

    // Фото и иллюстрации без плашки остаются картинкой, сквозь которую видно стекло
    val flat = opaque >= 50 && n >= opaque * 0.10f && far >= 25f
    val glyph = if (!flat) px else {
        val threshold = max(16f, far * 0.08f)
        IntArray(px.size) { i ->
            val p = px[i]
            val d = distance(p)
            if (p ushr 24 == 0 || d <= threshold) 0 else {
                val t = ((d - threshold) / (far - threshold).coerceAtLeast(1f)).coerceIn(0f, 1f)
                fun channel(shift: Int, plate: Int): Int {
                    val c = p ushr shift and 255
                    return if (t > 0.15f) ((c - (1f - t) * plate) / t).toInt().coerceIn(0, 255) else c
                }
                val a = (t * (p ushr 24)).toInt().coerceIn(0, 255)
                (a shl 24) or (channel(16, bg[0]) shl 16) or (channel(8, bg[1]) shl 8) or channel(0, bg[2])
            }
        }
    }
    // Бывает, что самый частый цвет — не плашка, а крупный рисунок на ней (щит у Т-Банка): тогда плашка
    // оставалась бы на значке светлым квадратом. Проверяем по краю и в этом случае берём плашку от краёв.
    if (tint != null) markWithoutPlate(px, w, h, bg)?.let {
        val plate = (0xFF shl 24) or (bg[0] shl 16) or (bg[1] shl 8) or bg[2]
        return Bitmap.createBitmap(relief(it, tint, translucent = false), w, h, Bitmap.Config.ARGB_8888) to plate
    }
    val out = if (tint == null) {
        if (flat) glyph else IntArray(glyph.size) { i -> (((glyph[i] ushr 24) * 160 / 255) shl 24) or (glyph[i] and 0xFFFFFF) }
    } else relief(glyph, tint, translucent = !flat)
    val plate = (0xFF shl 24) or (bg[0] shl 16) or (bg[1] shl 8) or bg[2]
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888) to plate
}

/**
 * null — найденный цвет [bg] действительно плашка (лежит по краю значка), обычная обработка годится.
 * Иначе плашкой считается всё, что плавно тянется от краёв (в том числе градиент), а рисунок становится
 * белым силуэтом: основной цвет — сплошной, детали другого цвета внутри него — прорези.
 */
private fun markWithoutPlate(px: IntArray, w: Int, h: Int, bg: IntArray): IntArray? {
    fun dist(a: Int, r: Int, g: Int, b: Int): Int {
        val dr = (a ushr 16 and 255) - r
        val dg = (a ushr 8 and 255) - g
        val db = (a and 255) - b
        return sqrt((dr * dr + dg * dg + db * db).toFloat()).toInt()
    }
    fun near(a: Int, c: Int) = dist(a, c ushr 16 and 255, c ushr 8 and 255, c and 255)

    val border = ArrayList<Int>()
    for (x in 0 until w) { border.add(x); border.add((h - 1) * w + x) }
    for (y in 1 until h - 1) { border.add(y * w); border.add(y * w + w - 1) }
    val solid = border.filter { px[it] ushr 24 >= 180 }
    if (solid.size < border.size / 2) return null
    if (solid.count { dist(px[it], bg[0], bg[1], bg[2]) < 48 } >= solid.size / 2) return null

    val plate = BooleanArray(px.size)
    val queue = IntArray(px.size)
    var tail = 0
    for (i in solid) if (!plate[i]) { plate[i] = true; queue[tail++] = i }
    var head = 0
    while (head < tail) {
        val i = queue[head++]
        val x = i % w
        fun visit(j: Int) {
            if (!plate[j] && near(px[j], px[i]) < 14) { plate[j] = true; queue[tail++] = j }
        }
        if (x > 0) visit(i - 1)
        if (x < w - 1) visit(i + 1)
        if (i >= w) visit(i - w)
        if (i < px.size - w) visit(i + w)
    }
    // залито слишком мало (пёстрая картинка) или почти всё (рисунка не осталось) — оставляем как было
    if (tail < px.size / 4 || tail > px.size * 95 / 100) return null

    // основной цвет рисунка
    fun key(p: Int) = ((p ushr 19 and 31) shl 10) or ((p ushr 11 and 31) shl 5) or (p ushr 3 and 31)
    val buckets = IntArray(32768)
    for (i in px.indices) if (!plate[i] && px[i] ushr 24 >= 180) buckets[key(px[i])]++
    var top = 0
    for (i in buckets.indices) if (buckets[i] > buckets[top]) top = i
    var main = 0
    for (i in px.indices) if (!plate[i] && px[i] ushr 24 >= 180 && key(px[i]) == top) { main = px[i]; break }

    return IntArray(px.size) { i ->
        if (plate[i]) 0 else {
            val k = 1f - ((near(px[i], main) - 30) / 60f).coerceIn(0f, 1f)
            ((k * (px[i] ushr 24)).toInt() shl 24) or 0xFFFFFF
        }
    }
}

/** Оттенки рисунка переходят в яркость одного цвета, чтобы он не превращался в сплошной силуэт. */
private fun relief(pixels: IntArray, tint: Int, translucent: Boolean): IntArray {
    val gray = IntArray(pixels.size) { i ->
        val p = pixels[i]
        (299 * (p ushr 16 and 255) + 587 * (p ushr 8 and 255) + 114 * (p and 255)) / 1000
    }
    val histogram = IntArray(256)
    var count = 0
    for (i in pixels.indices) if (pixels[i] ushr 24 >= 128) { histogram[gray[i]]++; count++ }
    fun percentile(fraction: Float): Int {
        val target = ceil(count * fraction.toDouble()).toInt().coerceAtLeast(1)
        var total = 0
        for (i in histogram.indices) {
            total += histogram[i]
            if (total >= target) return i
        }
        return 255
    }
    val low = percentile(0.02f)
    val high = percentile(0.98f)
    val span = (high - low).coerceAtLeast(1)
    return IntArray(pixels.size) { i ->
        val alpha = pixels[i] ushr 24
        if (alpha == 0) 0 else {
            val value = if (high - low < 20) 1f else ((gray[i] - low) / span.toFloat()).coerceIn(0f, 1f)
            val coverage = if (translucent) (alpha * (0.06f + 0.61f * value * value * (3f - 2f * value))).toInt() else alpha
            val k = 0.70f + 0.30f * value
            (coverage shl 24) or (((tint ushr 16 and 255) * k).toInt() shl 16) or
                (((tint ushr 8 and 255) * k).toInt() shl 8) or ((tint and 255) * k).toInt()
        }
    }
}
