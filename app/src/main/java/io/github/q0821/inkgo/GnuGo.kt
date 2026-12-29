package io.github.q0821.inkgo

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** GNU Go runs as a local process. GTP coordinates skip I and count from the bottom. */
class GnuGo(libraryDir: String) {
    private val binary = File(libraryDir, "libgnugo.so")
    @Volatile private var process: Process? = null

    fun stop() { process?.destroyForcibly() }

    // Each turn has its own process so that undo/review cannot desynchronise the engine.
    // Output is redirected to a private file instead of a pipe: a long replay can fill a pipe.
    fun move(record: Record, cache: File, level: Int): Int {
        val output = File.createTempFile("gtp", ".txt", cache)
        try {
            val child = ProcessBuilder(binary.path, "--mode", "gtp", "--chinese-rules",
                "--never-resign", "--level", level.toString(), "--cache-size", "8")
                .redirectOutput(output).redirectError(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
            process = child
            child.outputStream.bufferedWriter().use { input ->
                input.write("boardsize ${record.size}\nclear_board\nkomi ${komiFor(record.handicap)}\n")
                if (record.handicap > 0) {
                    val stones = handicapStones(record.size, record.handicap)
                        .joinToString(" ") { coordinate(it, record.size) }
                    input.write("set_free_handicap $stones\n")
                }
                record.moves.forEachIndexed { i, p ->
                    val color = if (colorAt(record.handicap, i) == 1) "black" else "white"
                    val coord = if (p < 0) "pass" else coordinate(p, record.size)
                    input.write("play $color $coord\n")
                }
                input.write("1 genmove ${if (record.playWhite) "black" else "white"}\nquit\n")
            }
            if (!child.waitFor(25, TimeUnit.SECONDS)) throw IOException("GNU Go timeout")
            val result = output.useLines { lines ->
                lines.firstOrNull { it.startsWith("=1 ") || it.startsWith('?') }
            } ?: throw IOException("Missing move")
            if (!result.startsWith("=1 ")) throw IOException("Invalid move history")
            val token = result.substring(3).trim().uppercase()
            if (token == "PASS") return -1
            val x = "ABCDEFGHJKLMNOPQRST".indexOf(token.firstOrNull() ?: throw IOException("Empty move"))
            val y = record.size - (token.drop(1).toIntOrNull() ?: throw IOException("Bad coordinate"))
            if (x !in 0 until record.size || y !in 0 until record.size) throw IOException("Outside board")
            return y * record.size + x
        } finally {
            stop()
            process = null
            output.delete()
        }
    }
}
