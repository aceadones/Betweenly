package com.nextlayer.betweenly.ui

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pixel tools for one layer: flood fill, a soft blur brush and a smudge brush.
 * Everything works on a small rectangle so a stroke never touches the whole page.
 *
 * DATA-FLOW: none. Pure pixel maths on bitmaps already in memory.
 */
internal object DrawPixelOps {
    /**
     * Flood fill from ([x], [y]) over [src] (a flat copy of what is on screen, [side] x [side]).
     * Returns the painted mask and its bounds, or null when nothing would change.
     * [tolerance] is how far a colour may differ and still count as the same area.
     */
    fun floodMask(src: IntArray, side: Int, x: Int, y: Int, tolerance: Int): FillMask? {
        if (x !in 0 until side || y !in 0 until side) return null
        val target = src[y * side + x]
        val seen = ByteArray(side * side)
        val stack = IntArray(side * 8)
        var sp = 0
        var minX = x
        var maxX = x
        var minY = y
        var maxY = y
        var count = 0
        fun push(px: Int, py: Int) {
            if (sp + 2 > stack.size) return
            stack[sp++] = px
            stack[sp++] = py
        }
        push(x, y)
        while (sp > 0) {
            val py = stack[--sp]
            val px0 = stack[--sp]
            var lx = px0
            // Walk left to the edge of this run.
            while (lx >= 0 && seen[py * side + lx].toInt() == 0 && close(src[py * side + lx], target, tolerance)) lx--
            lx++
            var rx = lx
            var spanUp = false
            var spanDown = false
            while (rx < side && seen[py * side + rx].toInt() == 0 && close(src[py * side + rx], target, tolerance)) {
                seen[py * side + rx] = 1
                count++
                if (py > 0) {
                    val ok = seen[(py - 1) * side + rx].toInt() == 0 && close(src[(py - 1) * side + rx], target, tolerance)
                    if (ok && !spanUp) {
                        push(rx, py - 1)
                        spanUp = true
                    } else if (!ok) {
                        spanUp = false
                    }
                }
                if (py < side - 1) {
                    val ok = seen[(py + 1) * side + rx].toInt() == 0 && close(src[(py + 1) * side + rx], target, tolerance)
                    if (ok && !spanDown) {
                        push(rx, py + 1)
                        spanDown = true
                    } else if (!ok) {
                        spanDown = false
                    }
                }
                rx++
            }
            if (rx > lx) {
                minX = min(minX, lx)
                maxX = max(maxX, rx - 1)
                minY = min(minY, py)
                maxY = max(maxY, py)
            }
        }
        if (count == 0) return null
        return FillMask(seen, Rect(minX, minY, maxX + 1, maxY + 1))
    }

    class FillMask(val seen: ByteArray, val bounds: Rect)

    /**
     * Paints [color] at [opacity] into [layer] wherever [mask] is set, plus one pixel around it so the
     * soft edge of a drawn line does not leave a pale ring. Returns the rectangle that changed.
     */
    fun applyFill(layer: Bitmap, mask: FillMask, side: Int, color: Int, opacity: Float): Rect {
        val grow = 1
        val rect = Rect(
            max(0, mask.bounds.left - grow),
            max(0, mask.bounds.top - grow),
            min(side, mask.bounds.right + grow),
            min(side, mask.bounds.bottom + grow),
        )
        val w = rect.width()
        val h = rect.height()
        val px = IntArray(w * h)
        layer.getPixels(px, 0, w, rect.left, rect.top, w, h)
        val seen = mask.seen
        for (j in 0 until h) {
            val gy = rect.top + j
            for (i in 0 until w) {
                val gx = rect.left + i
                var hit = seen[gy * side + gx].toInt() != 0
                if (!hit) {
                    // Next to a filled pixel: part of the soft edge.
                    hit = (gx > 0 && seen[gy * side + gx - 1].toInt() != 0) ||
                        (gx < side - 1 && seen[gy * side + gx + 1].toInt() != 0) ||
                        (gy > 0 && seen[(gy - 1) * side + gx].toInt() != 0) ||
                        (gy < side - 1 && seen[(gy + 1) * side + gx].toInt() != 0)
                }
                if (hit) px[j * w + i] = over(px[j * w + i], color, opacity)
            }
        }
        layer.setPixels(px, 0, w, rect.left, rect.top, w, h)
        return rect
    }

    /** A soft circle of blur centred on ([cx], [cy]). Returns the rectangle that changed, or null. */
    fun blurDisc(bmp: Bitmap, cx: Int, cy: Int, radius: Int, strength: Float): Rect? {
        val r = radius.coerceAtLeast(3)
        val x0 = max(0, cx - r)
        val y0 = max(0, cy - r)
        val x1 = min(bmp.width, cx + r + 1)
        val y1 = min(bmp.height, cy + r + 1)
        val w = x1 - x0
        val h = y1 - y0
        if (w < 3 || h < 3) return null
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, x0, y0, w, h)
        val n = w * h
        val a = FloatArray(n)
        val rr = FloatArray(n)
        val gg = FloatArray(n)
        val bb = FloatArray(n)
        for (i in 0 until n) {
            val c = px[i]
            val al = (c ushr 24) / 255f
            a[i] = al
            rr[i] = ((c shr 16) and 0xFF) / 255f * al
            gg[i] = ((c shr 8) and 0xFF) / 255f * al
            bb[i] = (c and 0xFF) / 255f * al
        }
        val k = max(1, (r * 0.2f).toInt())
        val ba = boxBlur(a, w, h, k)
        val br = boxBlur(rr, w, h, k)
        val bg = boxBlur(gg, w, h, k)
        val bbl = boxBlur(bb, w, h, k)
        for (j in 0 until h) {
            for (i in 0 until w) {
                val d = hypot((x0 + i - cx).toFloat(), (y0 + j - cy).toFloat()) / r
                if (d >= 1f) continue
                val fall = if (d < 0.55f) 1f else (1f - (d - 0.55f) / 0.45f)
                val wgt = (fall * strength).coerceIn(0f, 1f)
                val idx = j * w + i
                val na = a[idx] + (ba[idx] - a[idx]) * wgt
                val nr = rr[idx] + (br[idx] - rr[idx]) * wgt
                val ng = gg[idx] + (bg[idx] - gg[idx]) * wgt
                val nb = bb[idx] + (bbl[idx] - bb[idx]) * wgt
                px[idx] = unpremul(na, nr, ng, nb)
            }
        }
        bmp.setPixels(px, 0, w, x0, y0, w, h)
        return Rect(x0, y0, x1, y1)
    }

    /**
     * Carries colour along a stroke like a finger through wet paint. [carry] holds the colour picked up so
     * far (premultiplied, [diameter] x [diameter], four floats per pixel). Call once per step.
     */
    class SmudgeState(val diameter: Int) {
        val carry = FloatArray(diameter * diameter * 4)
        var primed = false
    }

    fun smudgeStep(bmp: Bitmap, state: SmudgeState, cx: Int, cy: Int, strength: Float): Rect? {
        val d = state.diameter
        val r = d / 2
        val x0 = cx - r
        val y0 = cy - r
        val gx0 = max(0, x0)
        val gy0 = max(0, y0)
        val gx1 = min(bmp.width, x0 + d)
        val gy1 = min(bmp.height, y0 + d)
        val w = gx1 - gx0
        val h = gy1 - gy0
        if (w < 2 || h < 2) return null
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, gx0, gy0, w, h)
        val carry = state.carry
        for (j in 0 until h) {
            for (i in 0 until w) {
                val ci = ((gy0 + j - y0) * d + (gx0 + i - x0)) * 4
                val c = px[j * w + i]
                val al = (c ushr 24) / 255f
                val pa = al
                val pr = ((c shr 16) and 0xFF) / 255f * al
                val pg = ((c shr 8) and 0xFF) / 255f * al
                val pb = (c and 0xFF) / 255f * al
                if (!state.primed) {
                    carry[ci] = pa
                    carry[ci + 1] = pr
                    carry[ci + 2] = pg
                    carry[ci + 3] = pb
                    continue
                }
                val dist = hypot((gx0 + i - cx).toFloat(), (gy0 + j - cy).toFloat()) / r
                if (dist >= 1f) continue
                val fall = if (dist < 0.5f) 1f else (1f - (dist - 0.5f) / 0.5f)
                val wgt = (fall * strength).coerceIn(0f, 1f)
                val na = pa + (carry[ci] - pa) * wgt
                val nr = pr + (carry[ci + 1] - pr) * wgt
                val ng = pg + (carry[ci + 2] - pg) * wgt
                val nb = pb + (carry[ci + 3] - pb) * wgt
                px[j * w + i] = unpremul(na, nr, ng, nb)
                // The finger picks up a little of what it just crossed.
                val pick = 0.18f * fall
                carry[ci] += (pa - carry[ci]) * pick
                carry[ci + 1] += (pr - carry[ci + 1]) * pick
                carry[ci + 2] += (pg - carry[ci + 2]) * pick
                carry[ci + 3] += (pb - carry[ci + 3]) * pick
            }
        }
        if (!state.primed) {
            state.primed = true
            return null
        }
        bmp.setPixels(px, 0, w, gx0, gy0, w, h)
        return Rect(gx0, gy0, gx1, gy1)
    }

    /** True when the whole layer has no visible pixel. */
    fun isEmpty(bmp: Bitmap): Boolean {
        if (bmp.isRecycled) return true
        val w = bmp.width
        val row = IntArray(w)
        for (y in 0 until bmp.height) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (c in row) if ((c ushr 24) != 0) return false
        }
        return true
    }

    private fun close(a: Int, b: Int, tol: Int): Boolean {
        if (a == b) return true
        val da = abs8((a ushr 24) - (b ushr 24))
        val dr = abs8(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
        val dg = abs8(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
        val db = abs8((a and 0xFF) - (b and 0xFF))
        return da <= tol && dr <= tol && dg <= tol && db <= tol
    }

    private fun abs8(v: Int) = if (v < 0) -v else v

    /** [src] colour at [alpha] over [dst], both not premultiplied. */
    private fun over(dst: Int, src: Int, alpha: Float): Int {
        val sa = ((src ushr 24) / 255f) * alpha
        val da = (dst ushr 24) / 255f
        val oa = sa + da * (1f - sa)
        if (oa <= 0f) return 0
        fun ch(shift: Int): Int {
            val s = ((src shr shift) and 0xFF) / 255f
            val d = ((dst shr shift) and 0xFF) / 255f
            val o = (s * sa + d * da * (1f - sa)) / oa
            return (o * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
        val ia = (oa * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (ia shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun unpremul(a: Float, r: Float, g: Float, b: Float): Int {
        if (a <= 0.001f) return 0
        val ia = (a * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ir = (r / a * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ig = (g / a * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ib = (b / a * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (ia shl 24) or (ir shl 16) or (ig shl 8) or ib
    }

    /** Two passes (across, then down) of a running-sum box blur. */
    private fun boxBlur(src: FloatArray, w: Int, h: Int, k: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        val span = (2 * k + 1).toFloat()
        for (y in 0 until h) {
            var sum = 0f
            val row = y * w
            for (i in -k..k) sum += src[row + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / span
                sum += src[row + (x + k + 1).coerceIn(0, w - 1)] - src[row + (x - k).coerceIn(0, w - 1)]
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (i in -k..k) sum += tmp[i.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / span
                sum += tmp[(y + k + 1).coerceIn(0, h - 1) * w + x] - tmp[(y - k).coerceIn(0, h - 1) * w + x]
            }
        }
        return out
    }
}
