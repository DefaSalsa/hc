package id.dstech.hintcatur

import android.graphics.Bitmap
import android.graphics.Rect
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Mengenali bidak dengan mencocokkan tiap kotak ke "template" yang diambil
 * dari posisi awal saat kalibrasi (nearest-neighbour). Ringan dan tanpa ML,
 * bekerja untuk tema papan/bidak apa pun asal dikalibrasi dulu.
 */
class BoardReader(private val store: File) {

    private class Tpl(val label: Char, val f: FloatArray)
    private val templates = mutableListOf<Tpl>()
    val calibrated get() = templates.isNotEmpty()

    init { load() }

    // Posisi awal, baris 0 = rank 8
    private val start = arrayOf(
        "rnbqkbnr", "pppppppp", "........", "........",
        "........", "........", "PPPPPPPP", "RNBQKBNR"
    )

    private fun cell(bmp: Bitmap, area: Rect, row: Int, col: Int): FloatArray {
        val w = area.width() / 8f; val h = area.height() / 8f
        val x0 = (area.left + col * w).toInt(); val y0 = (area.top + row * h).toInt()
        val sq = Bitmap.createBitmap(bmp, x0, y0, w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
        val n = 24
        val s = Bitmap.createScaledBitmap(sq, n, n, true)
        val px = IntArray(n * n); s.getPixels(px, 0, n, 0, 0, n, n)
        val g = FloatArray(n * n) {
            val c = px[it]
            (((c shr 16) and 255) * 0.3f + ((c shr 8) and 255) * 0.59f + (c and 255) * 0.11f) / 255f
        }
        // Latar kotak = rata-rata piksel tepi (mengurangi pengaruh warna kotak / highlight)
        var bg = 0f; var cnt = 0
        for (i in 0 until n) for (j in 0 until n) if (i == 0 || j == 0 || i == n - 1 || j == n - 1) { bg += g[i * n + j]; cnt++ }
        bg /= cnt
        return FloatArray(n * n * 2) { if (it < n * n) g[it] - bg else g[it - n * n] * 0.35f }
    }

    /** row/col dihitung di layar; whiteBottom menentukan arah papan. */
    private fun toBoard(r: Int, c: Int, whiteBottom: Boolean) =
        if (whiteBottom) r to c else (7 - r) to (7 - c)

    fun calibrate(bmp: Bitmap, area: Rect, whiteBottom: Boolean) {
        templates.clear()
        for (r in 0..7) for (c in 0..7) {
            val (br, bc) = toBoard(r, c, whiteBottom)
            templates += Tpl(start[br][bc], cell(bmp, area, r, c))
        }
        save()
    }

    /** Mengembalikan susunan papan 8x8 (baris 0 = rank 8). */
    fun read(bmp: Bitmap, area: Rect, whiteBottom: Boolean): Array<CharArray> {
        val board = Array(8) { CharArray(8) { '.' } }
        for (r in 0..7) for (c in 0..7) {
            val f = cell(bmp, area, r, c)
            var best = '.'; var bd = Float.MAX_VALUE
            for (t in templates) {
                var d = 0f
                for (i in f.indices) { val x = f[i] - t.f[i]; d += x * x }
                if (d < bd) { bd = d; best = t.label }
            }
            val (br, bc) = toBoard(r, c, whiteBottom)
            board[br][bc] = best
        }
        return board
    }

    fun toFen(b: Array<CharArray>, whiteToMove: Boolean): String {
        val rows = b.joinToString("/") { row ->
            val sb = StringBuilder(); var e = 0
            for (ch in row) if (ch == '.') e++ else { if (e > 0) sb.append(e); e = 0; sb.append(ch) }
            if (e > 0) sb.append(e); sb.toString()
        }
        var castle = ""
        if (b[7][4] == 'K') { if (b[7][7] == 'R') castle += "K"; if (b[7][0] == 'R') castle += "Q" }
        if (b[0][4] == 'k') { if (b[0][7] == 'r') castle += "k"; if (b[0][0] == 'r') castle += "q" }
        if (castle.isEmpty()) castle = "-"
        return "$rows ${if (whiteToMove) "w" else "b"} $castle - 0 1"
    }

    private fun save() {
        DataOutputStream(store.outputStream().buffered()).use { o ->
            o.writeInt(templates.size)
            for (t in templates) { o.writeChar(t.label.code); o.writeInt(t.f.size); t.f.forEach { o.writeFloat(it) } }
        }
    }

    private fun load() {
        if (!store.exists()) return
        runCatching {
            DataInputStream(store.inputStream().buffered()).use { i ->
                repeat(i.readInt()) {
                    val l = i.readChar(); val n = i.readInt()
                    templates += Tpl(l, FloatArray(n) { i.readFloat() })
                }
            }
        }.onFailure { templates.clear() }
    }
}
