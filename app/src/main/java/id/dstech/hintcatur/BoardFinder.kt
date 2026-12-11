package id.dstech.hintcatur

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.abs

/**
 * Mencari papan catur di screenshot secara otomatis: kotak persegi yang
 * terbagi 8x8 dengan dua warna bergantian. Warna tiap kotak diambil dari
 * pojok-pojoknya (biasanya tidak tertutup bidak), lalu dinilai seberapa
 * "papan catur" polanya.
 */
object BoardFinder {

    private const val W = 240 // lebar gambar kecil untuk pencarian cepat

    fun find(full: Bitmap): Rect? {
        val scale = full.width.toFloat() / W
        val h = (full.height / scale).toInt()
        val small = Bitmap.createScaledBitmap(full, W, h, true)
        val px = IntArray(W * h); small.getPixels(px, 0, W, 0, 0, W, h)

        var best = -1f; var bx = 0; var by = 0; var bs = 0
        fun scan(sFrom: Int, sTo: Int, xFrom: Int, xTo: Int, yFrom: Int, yTo: Int, step: Int) {
            var s = sFrom
            while (s <= sTo) {
                var y = yFrom.coerceAtLeast(0)
                while (y + s <= h && y <= yTo) {
                    var x = xFrom.coerceAtLeast(0)
                    while (x + s <= W && x <= xTo) {
                        val sc = score(px, h, x, y, s)
                        // sedikit lebih suka kotak besar (papan utuh, bukan sebagian)
                        val v = sc + s * 0.02f
                        if (sc > 0 && v > best) { best = v; bx = x; by = y; bs = s }
                        x += step
                    }
                    y += step
                }
                s += step
            }
        }
        // Tahap kasar: papan minimal 45% lebar layar
        scan((W * 0.45).toInt(), W, 0, W, 0, h, 3)
        if (best <= 0) return null
        // Tahap halus di sekitar hasil terbaik
        val (cx, cy, cs) = Triple(bx, by, bs)
        scan(cs - 4, minOf(W, cs + 4), cx - 4, cx + 4, cy - 4, cy + 4, 1)

        return Rect(
            (bx * scale).toInt(), (by * scale).toInt(),
            ((bx + bs) * scale).toInt(), ((by + bs) * scale).toInt()
        )
    }

    private fun dist(a: Int, b: Int): Int =
        abs(((a shr 16) and 255) - ((b shr 16) and 255)) +
        abs(((a shr 8) and 255) - ((b shr 8) and 255)) +
        abs((a and 255) - (b and 255))

    /** Warna wakil satu kotak: "median" dari 4 titik dekat pojok. */
    private fun cellColor(px: IntArray, h: Int, x: Float, y: Float, c: Float): Int {
        val o1 = 0.12f * c; val o2 = 0.88f * c
        val p = intArrayOf(
            px[(y + o1).toInt().coerceIn(0, h - 1) * W + (x + o1).toInt().coerceIn(0, W - 1)],
            px[(y + o1).toInt().coerceIn(0, h - 1) * W + (x + o2).toInt().coerceIn(0, W - 1)],
            px[(y + o2).toInt().coerceIn(0, h - 1) * W + (x + o1).toInt().coerceIn(0, W - 1)],
            px[(y + o2).toInt().coerceIn(0, h - 1) * W + (x + o2).toInt().coerceIn(0, W - 1)]
        )
        // pilih titik dengan jarak total terkecil ke titik lain (tahan label koordinat)
        var bi = 0; var bd = Int.MAX_VALUE
        for (i in 0..3) {
            var d = 0; for (j in 0..3) d += dist(p[i], p[j])
            if (d < bd) { bd = d; bi = i }
        }
        return p[bi]
    }

    private val tmpA = IntArray(32)
    private val tmpB = IntArray(32)

    private fun score(px: IntArray, h: Int, x: Int, y: Int, s: Int): Float {
        val c = s / 8f
        var na = 0; var nb = 0
        for (r in 0..7) for (k in 0..7) {
            val col = cellColor(px, h, x + k * c, y + r * c, c)
            if ((r + k) % 2 == 0) tmpA[na++] = col else tmpB[nb++] = col
        }
        val ma = medoid(tmpA); val mb = medoid(tmpB)
        val contrast = dist(ma, mb)
        if (contrast < 40) return -1f
        // hitung kotak yang cocok dengan warnanya sendiri (boleh beberapa ter-highlight)
        var good = 0; var spread = 0
        for (i in 0 until 32) {
            val da = dist(tmpA[i], ma); val db = dist(tmpB[i], mb)
            if (da < contrast / 3) good++
            if (db < contrast / 3) good++
            spread += minOf(da, 60) + minOf(db, 60)
        }
        if (good < 56) return -1f
        return contrast + good * 2f - spread / 16f
    }

    private fun medoid(a: IntArray): Int {
        // perkiraan cepat: median per kanal
        val r = IntArray(32) { (a[it] shr 16) and 255 }.sorted()[16]
        val g = IntArray(32) { (a[it] shr 8) and 255 }.sorted()[16]
        val b = IntArray(32) { a[it] and 255 }.sorted()[16]
        return (r shl 16) or (g shl 8) or b
    }
}
