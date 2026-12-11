package id.dstech.hintcatur

import android.content.Context
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File

/** Stockfish berjalan sebagai proses terpisah (libstockfish.so di nativeLibraryDir). */
class Engine(context: Context) {
    private val proc: Process
    private val input: BufferedReader
    private val output: BufferedWriter
    private var last = ""

    init {
        val bin = File(context.applicationInfo.nativeLibraryDir, "libstockfish.so")
        require(bin.exists()) {
            "libstockfish.so tidak ada. Isi folder: " + (File(context.applicationInfo.nativeLibraryDir).list()?.joinToString() ?: "kosong")
        }
        proc = ProcessBuilder(bin.absolutePath).redirectErrorStream(true).start()
        input = proc.inputStream.bufferedReader()
        output = proc.outputStream.bufferedWriter()
        send("uci")
        waitFor("uciok")
        send("setoption name Threads value 2")
        send("isready"); waitFor("readyok")
    }

    private fun send(cmd: String) { output.write(cmd); output.newLine(); output.flush() }

    private fun waitFor(prefix: String): String {
        while (true) {
            val line = input.readLine()
                ?: error("Stockfish berhenti (exit ${runCatching { proc.waitFor() }.getOrNull()}). Output: $last")
            last = line
            if (line.startsWith(prefix)) return line
        }
    }

    /** Mengembalikan pasangan (langkah UCI terbaik, skor teks). */
    @Synchronized
    fun best(fen: String, ms: Int = 1200): Pair<String, String> {
        send("ucinewgame")
        send("position fen $fen")
        send("go movetime $ms")
        var score = ""
        while (true) {
            val line = input.readLine() ?: error("Engine berhenti")
            if (line.startsWith("info") && " score " in line) {
                val p = line.substringAfter(" score ").split(" ")
                score = if (p[0] == "mate") "mat dalam ${p[1]}" else "%.2f".format(p[1].toInt() / 100.0)
            }
            if (line.startsWith("bestmove")) return line.split(" ")[1] to score
        }
    }

    fun close() { runCatching { send("quit") }; proc.destroy() }
}
